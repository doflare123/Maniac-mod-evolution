package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;

/** World-aligned light volume. Only copied block palettes reach the worker thread. */
final class BakedLightVolume {
    // At most eight blocks of motion before recentering, then 28 of fog and ten of propagation.
    static final int SIZE = 96, PLANE = SIZE * SIZE, CELLS = SIZE * PLANE;
    private record Section(int offset, PalettedContainer<BlockState> blocks) {}
    private record Bake(BlockPos origin, int[] pixels, int lamps, Workspace workspace) {}
    // One worker per volume. Keep the flood queues across channels and rebakes.
    static final class Workspace {
        final int width, depth;
        final int[] queue, pending;
        final byte[] power, marks;

        Workspace() { this(SIZE, SIZE, SIZE); }
        Workspace(int width, int height, int depth) {
            this.width = width;
            this.depth = depth;
            int cells = Math.multiplyExact(width * depth, height);
            queue = new int[cells];
            pending = new int[cells];
            power = new byte[cells];
            marks = new byte[cells];
        }
    }
    private Workspace workspace;
    private CompletableFuture<Bake> job;
    private BlockPos origin, requested;
    private DynamicTexture texture;
    private boolean dirty = true;
    private int cooldown, lamps;
    private BlockPos size = new BlockPos(SIZE, SIZE, SIZE);
    private CompletableFuture<Arena> loading;
    private boolean staticMap;

    record Arena(BlockPos origin, BlockPos size, int lamps, int[] pixels) {}

    static Arena readArena(String name) {
        String path = "/maniacrev/lighting/" + name + ".light.gz";
        try (var stream = BakedLightVolume.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(stream)))) {
                if (in.readInt() != 0x4D524C01) throw new IOException("Bad light map version");
                BlockPos origin = BlockPos.of(in.readLong());
                int w = in.readInt(), h = in.readInt(), d = in.readInt(), count = in.readInt();
                if (w < 1 || h < 1 || d < 1 || w > 340 || h > 192 || d > 340 || h % 12 != 0 || count < 1)
                    throw new IOException("Invalid light map dimensions");
                int[] pixels = new int[w * h * d];
                for (int i = 0; i < pixels.length; i++) pixels[i] = in.readInt();
                if (in.read() != -1) throw new IOException("Trailing light data");
                return new Arena(origin, new BlockPos(w, h, d), count, pixels);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(path, e);
        }
    }

    // Cleared by the client level-change hook. A camera move never replaces a static atlas.
    boolean useArena(ResourceLocation dimension) {
        String name = dimension.getPath();
        if (!dimension.getNamespace().equals("maniacrev")
                || !(name.equals("mansion") || name.equals("pizzeria") || name.equals("fort"))) return false;
        if (!staticMap) {
            staticMap = true;
            loading = CompletableFuture.supplyAsync(() -> readArena(name));
        }
        if (loading != null && loading.isDone()) {
            Arena arena = loading.join();
            loading = null;
            size = arena.size;
            publish(new Bake(arena.origin, arena.pixels, arena.lamps, null));
        }
        return true;
    }

    void invalidate(int x, int z) {
        if (requested != null && x >= requested.getX() && x < requested.getX() + SIZE
                && z >= requested.getZ() && z < requested.getZ() + SIZE) dirty = true;
    }

    void clear() {
        if (texture != null) texture.close();
        texture = null;
        staticMap = false;
        loading = null;
        size = new BlockPos(SIZE, SIZE, SIZE);
        job = null;
        workspace = null;
        origin = requested = null;
        dirty = true;
        lamps = cooldown = 0;
    }

    private static int base(double v) {
        return ((int) Math.floor((v + 8) / 16) - 3) * 16;
    }

    void tick(ClientLevel level, Vec3 eye) {
        if (job != null) {
            if (!job.isDone()) return;
            Bake ready = job.join();
            workspace = ready.workspace;
            job = null;
            if (eye.distanceToSqr(ready.origin.getX() + SIZE / 2, ready.origin.getY() + SIZE / 2,
                    ready.origin.getZ() + SIZE / 2) < 32 * 32) publish(ready);
        }
        if (cooldown > 0) { cooldown--; return; }
        BlockPos next = new BlockPos(base(eye.x), base(eye.y), base(eye.z));
        if (!dirty && next.equals(origin)) return;
        List<Section> sections = new ArrayList<>();
        for (int x = 0; x < SIZE; x += 16) for (int z = 0; z < SIZE; z += 16) {
            var chunk = level.getChunkSource().getChunkNow((next.getX() + x) >> 4, (next.getZ() + z) >> 4);
            if (chunk == null) continue;
            for (int y = 0; y < SIZE; y += 16) {
                int height = next.getY() + y;
                if (level.isOutsideBuildHeight(height)) continue;
                var section = chunk.getSection(level.getSectionIndex(height));
                if (!section.hasOnlyAir())
                    sections.add(new Section(x + SIZE * z + PLANE * y, section.getStates().copy()));
            }
        }
        requested = next;
        dirty = false;
        cooldown = 4;
        Workspace reuse = workspace;
        job = CompletableFuture.supplyAsync(() -> bake(next, sections, reuse));
    }

    private static Bake bake(BlockPos origin, List<Section> sections, Workspace reuse) {
        Workspace work = reuse == null ? new Workspace() : reuse;
        boolean[] solid = new boolean[CELLS];
        int[] rgb = new int[CELLS];
        List<Integer> emitters = new ArrayList<>();
        for (Section section : sections) {
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.blocks.get(x, y, z);
                if (state.isAir() || state.is(Blocks.LIGHT)) continue;
                int i = section.offset + x + SIZE * z + PLANE * y;
                solid[i] = state.canOcclude() && state.isSolid();
                int emission = state.getLightEmission();
                if (emission > 0) {
                    emitters.add(i);
                    rgb[i] = (emission << 24) | AtmosphereLightPalette.color(state);
                }
            }
        }
        int[] pixels = new int[CELLS];
        // Propagate strongest incident energy per channel. A solid emitter may radiate outwards.
        for (int shift = 0; shift <= 16; shift += 8)
            propagate(solid, rgb, emitters, pixels, shift, work);
        return new Bake(origin, pixels, emitters.size(), work);
    }

    static void propagate(boolean[] solid, int[] rgb, List<Integer> emitters, int[] pixels, int shift, Workspace work) {
        int width = work.width, depth = work.depth, plane = width * depth;
        int[] offsets = {1, -1, width, -width, plane, -plane};
        byte[] power = work.power, marks = work.marks;
        Arrays.fill(power, (byte) 0);
        Arrays.fill(marks, (byte) 0);
        int[] queue = work.queue, pending = work.pending;
        int tail = 0;
        for (int i : emitters) {
            int strength = rgb[i] >>> 24;
            double channel = ((rgb[i] >> shift) & 255) / 255.0;
            power[i] = (byte) Math.round(255 * Math.sqrt(channel * strength / 15.0));
            if (power[i] != 0) queue[tail++] = i;
        }
        // Each wave advances one block. Deduplicate cells so dense fixtures stay bounded.
        for (int wave = 1; tail > 0; wave++) {
            int count = 0;
            for (int k = 0; k < tail; k++) {
                int i = queue[k], next = (power[i] & 255) - 26;
                if (next <= 0) continue;
                for (int offset : offsets) {
                    int j = i + offset;
                    if (j < 0 || j >= power.length || solid[j] || (power[j] & 255) >= next) continue;
                    if (Math.abs(offset) == 1 && i / width != j / width
                            || Math.abs(offset) == width && i / plane != j / plane) continue;
                    power[j] = (byte) next;
                    if (marks[j] != wave) {
                        pending[count++] = j;
                        marks[j] = (byte) wave;
                    }
                }
            }
            int[] swap = queue; queue = pending; pending = swap;
            tail = count;
        }
        for (int i = 0; i < power.length; i++) {
            if (power[i] == 0) continue;
            int y = i / plane;
            int u = i % width + (y % 12) * width, v = i / width % depth + (y / 12) * depth;
            int value = power[i] & 255;
            pixels[u + v * width * 12] |= (value * value / 255) << (16 - shift);
        }
    }

    private void publish(Bake bake) {
        if (texture == null) texture = new DynamicTexture(size.getX() * 12, size.getZ() * (size.getY() / 12), false);
        var image = texture.getPixels();
        if (image.getWidth() * image.getHeight() != bake.pixels.length)
            throw new IllegalStateException("Light atlas dimensions do not match baked volume");
        for (int i = 0; i < bake.pixels.length; i++)
            image.setPixelRGBA(i % image.getWidth(), i / image.getWidth(), bake.pixels[i]);
        texture.upload();
        texture.setFilter(true, false);
        origin = bake.origin;
        lamps = bake.lamps;
    }

    int lamps() { return lamps; }
    int textureId() { return texture == null ? 0 : texture.getId(); }
    BlockPos origin() { return origin; }
    BlockPos size() { return size; }
}
