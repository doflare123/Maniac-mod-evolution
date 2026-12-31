package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/** Read all template chunks, including unvisited sections, without opening the save for writing. */
public final class BakeRevolutionLights {
    private record Material(boolean solid, int light, Vec3 offset, boolean diffuser) {}
    private record Section(int x, int y, int z, Material[] palette, long[] data) {
        Material at(int i) {
            if (palette.length == 1) return palette[0];
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.length - 1));
            int perLong = 64 / bits;
            return palette[(int)(data[i / perLong] >>> (i % perLong * bits)) & ((1 << bits) - 1)];
        }
    }

    private static Material material(CompoundTag tag) {
        String id = tag.getString("Name");
        if (id.equals("securitycraft:reinforced_sea_lantern")) id = "minecraft:sea_lantern";
        if (!id.startsWith("minecraft:")) {
            // The dev registry lacks the optional door and security mods.
            boolean closed = id.endsWith("door") && !tag.getCompound("Properties").getString("open").equals("true");
            boolean lit = id.equals("securitycraft:motion_activated_light")
                    && tag.getCompound("Properties").getString("lit").equals("true");
            return new Material(closed, lit ? 0x0FFFFFFF : 0, Vec3.ZERO,
                    id.equals("securitycraft:reinforced_white_stained_glass"));
        }
        var state = tag.getString("Name").equals(id)
                ? NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag)
                : Blocks.SEA_LANTERN.defaultBlockState();
        int strength = state.is(Blocks.LIGHT) ? 0 : state.getLightEmission();
        return new Material(state.canOcclude() && state.isSolid(),
                strength == 0 ? 0 : (strength << 24) | AtmosphereLightPalette.color(state),
                strength == 0 ? Vec3.ZERO : AtmosphereLightPalette.position(BlockPos.ZERO, state).subtract(.5, .5, .5),
                state.is(Blocks.WHITE_STAINED_GLASS));
    }

    private static int readRegion(byte[] bytes, List<Section> sections) throws IOException {
        var region = ByteBuffer.wrap(bytes);
        int chunks = 0;
        for (int i = 0; i < 1024; i++) {
            int offset = (region.getInt(i * 4) >>> 8) * 4096;
            if (offset == 0) continue;
            if (bytes[offset + 4] != 2) throw new IOException("Expected a deflated template chunk");
            var payload = new ByteArrayInputStream(bytes, offset + 5, region.getInt(offset) - 1);
            try (var input = new DataInputStream(new InflaterInputStream(payload))) {
                var chunk = NbtIo.read(input);
                for (Tag entry : chunk.getList("sections", Tag.TAG_COMPOUND)) {
                    var section = (CompoundTag) entry;
                    var states = section.getCompound("block_states");
                    var palette = states.getList("palette", Tag.TAG_COMPOUND);
                    if (palette.isEmpty()) continue;
                    Material[] materials = new Material[palette.size()];
                    for (int j = 0; j < materials.length; j++) materials[j] = material(palette.getCompound(j));
                    sections.add(new Section(chunk.getInt("xPos") * 16, section.getByte("Y") * 16,
                            chunk.getInt("zPos") * 16, materials, states.getLongArray("data")));
                }
                chunks++;
            }
        }
        return chunks;
    }

    private static void bake(ZipFile template, String arena, Path output) throws IOException {
        List<Section> sections = new ArrayList<>();
        int chunks = 0;
        for (var entry : Collections.list(template.entries())) {
            if (!entry.getName().startsWith("dimensions/maniacrev/" + arena + "/region/") || !entry.getName().endsWith(".mca")) continue;
            try (var stream = template.getInputStream(entry)) {
                chunks += readRegion(stream.readAllBytes(), sections);
            }
        }
        IntSummaryStatistics xs = new IntSummaryStatistics(), ys = new IntSummaryStatistics(), zs = new IntSummaryStatistics();
        for (Section s : sections) for (int i = 0; i < 4096; i++) {
            if (s.at(i).light == 0) continue;
            xs.accept(s.x + (i & 15));
            ys.accept(s.y + (i >> 8));
            zs.accept(s.z + ((i >> 4) & 15));
        }
        if (xs.getCount() == 0) throw new IOException("No emitters in " + arena);
        // Maximum point-light radius is 9.25 blocks, plus the flame offset.
        BlockPos origin = new BlockPos(xs.getMin() - 10, ys.getMin() - 10, zs.getMin() - 10);
        int width = xs.getMax() - xs.getMin() + 21, depth = zs.getMax() - zs.getMin() + 21;
        int height = (ys.getMax() - ys.getMin() + 21 + 11) / 12 * 12;
        boolean[] solid = new boolean[width * height * depth];
        BitSet diffusers = new BitSet(solid.length);
        int[] pixels = new int[solid.length];
        Map<Integer, Material> lamps = new LinkedHashMap<>();
        for (Section s : sections) for (int i = 0; i < 4096; i++) {
            int x = s.x + (i & 15) - origin.getX(), y = s.y + (i >> 8) - origin.getY();
            int z = s.z + ((i >> 4) & 15) - origin.getZ();
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= depth) continue;
            int index = x + width * (z + y * depth);
            Material m = s.at(i);
            solid[index] = m.solid;
            if (m.diffuser) diffusers.set(index);
            if (m.light != 0) lamps.put(index, m);
        }
        if (lamps.size() != xs.getCount()) throw new IOException("Clipped emitter");
        lamps.forEach((index, lamp) -> illuminate(index, lamp, solid, width, depth, pixels,
                arena.equals("pizzeria") && diffusers.get(index - width * depth)));
        // The closely spaced ceiling rows in the dining hall overlap. Reduce the
        // combined field after accumulation so even saturated cells are dimmed.
        if (arena.equals("pizzeria")) {
            for (int i = 0; i < pixels.length; i++) {
                int rgb = pixels[i];
                pixels[i] = rgb - ((rgb & 0xFCFCFC) >>> 2);
            }
        }
        try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(
                Files.newOutputStream(output.resolve(arena + ".light.gz")))))) {
            out.writeInt(0x4D524C01);
            out.writeLong(origin.asLong());
            out.writeInt(width); out.writeInt(height); out.writeInt(depth);
            out.writeInt(lamps.size());
            for (int pixel : pixels) out.writeInt(pixel);
        }
        System.out.printf("%s: %d chunks, %d lights, %dx%dx%d, %d lit voxels%n", arena, chunks,
                lamps.size(), width, height, depth, Arrays.stream(pixels).filter(p -> p != 0).count());
    }

    // Same radial response as lightFalloff in atmosphere_lighting.glsl. Accumulate in
    // atlas order (ABGR), with visibility determined once against the template.
    private static void illuminate(int source, Material lamp, boolean[] solid, int w, int d, int[] pixels,
                                   boolean recessed) {
        int strength = lamp.light >>> 24;
        double radius = 4 + strength * .35;
        int reach = (int)Math.ceil(radius);
        for (int y = -reach; y <= reach; y++) for (int z = -reach; z <= reach; z++)
            for (int x = -reach; x <= reach; x++) {
                double dx = x - lamp.offset.x, dy = y - lamp.offset.y, dz = z - lamp.offset.z;
                double r2 = dx * dx + dy * dy + dz * dz;
                double edge = 1 - r2 / (radius * radius);
                if (edge <= 0) continue;
                int target = source + x + w * (z + y * d);
                if (source != target && (solid[target] || blocked(source, target, solid, w, d, dx, dy, dz))) continue;
                double energy = strength / 15.0 * edge * edge / (1 + .30 * r2);
                int beam = 0;
                // A recessed bank projects the footprint of its glass openings.
                // Keep a weak skirt, but avoid bridging adjacent banks in the fog.
                if (recessed && y < 0) {
                    double lateral2 = dx * dx + dz * dz;
                    energy *= .22 + .78 * Math.exp(-lateral2 / (.55 + .045 * dy * dy));
                    // Store the narrow shaft separately from diffuse light. Overlapping
                    // beams form one opening and must not multiply the glow.
                    if (x == 0 && z == 0)
                        beam = (int)Math.round(255 * Math.exp(-.32 * Math.pow(Math.max(0, -dy - 1.65), 2)));
                }
                int layer = target / (w * d);
                int texel = target % w + layer % 12 * w + (target / w % d + layer / 12 * d) * w * 12;
                int old = pixels[texel], color = 0;
                for (int shift = 0; shift <= 16; shift += 8) {
                    int added = (int)Math.round((lamp.light >> (16 - shift) & 255) * energy);
                    color |= Math.min(255, (old >> shift & 255) + added) << shift;
                }
                pixels[texel] = color | (Math.max(beam, old >>> 24) << 24);
            }
    }

    // Walk from the target voxel center to the flame, excluding the lamp's own solid block.
    private static boolean blocked(int source, int cell, boolean[] solid, int w, int d,
                                   double dx, double dy, double dz) {
        double sx = 1 / Math.abs(dx), sy = 1 / Math.abs(dy), sz = 1 / Math.abs(dz);
        double tx = sx * .5, ty = sy * .5, tz = sz * .5;
        while (cell != source) {
            double next = Math.min(tx, Math.min(ty, tz));
            if (tx == next) { cell += dx > 0 ? -1 : 1; tx += sx; }
            if (ty == next) { cell += dy > 0 ? -w * d : w * d; ty += sy; }
            if (tz == next) { cell += dz > 0 ? -w : w; tz += sz; }
            if (cell != source && solid[cell]) return true;
        }
        return false;
    }

    public static void main(String[] args) throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var output = Path.of("src/main/resources/maniacrev/lighting");
        Files.createDirectories(output);
        try (var zip = new ZipFile("src/main/resources/maniacrev/world.zip")) {
            for (String id : List.of("mansion", "pizzeria", "fort")) bake(zip, id, output);
        }
    }
}
