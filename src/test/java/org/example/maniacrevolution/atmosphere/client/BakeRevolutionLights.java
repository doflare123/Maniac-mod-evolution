package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/** Read all template chunks, including unvisited sections, without opening the save for writing. */
public final class BakeRevolutionLights {
    private record Material(boolean solid, int light) {}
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
            return new Material(closed, lit ? 0x0FFFFFFF : 0);
        }
        var state = tag.getString("Name").equals(id)
                ? NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag)
                : Blocks.SEA_LANTERN.defaultBlockState();
        int strength = state.getLightEmission();
        return new Material(state.canOcclude() && state.isSolid(),
                strength == 0 ? 0 : (strength << 24) | AtmosphereLightPalette.color(state));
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
        // Power decays by 26 per block from at most 255. Include one dark border voxel.
        BlockPos origin = new BlockPos(xs.getMin() - 10, ys.getMin() - 10, zs.getMin() - 10);
        int width = xs.getMax() - xs.getMin() + 21, depth = zs.getMax() - zs.getMin() + 21;
        int height = (ys.getMax() - ys.getMin() + 21 + 11) / 12 * 12;
        var work = new BakedLightVolume.Workspace(width, height, depth);
        boolean[] solid = new boolean[work.power.length];
        int[] rgb = new int[solid.length], pixels = new int[solid.length];
        List<Integer> lamps = new ArrayList<>();
        for (Section s : sections) for (int i = 0; i < 4096; i++) {
            int x = s.x + (i & 15) - origin.getX(), y = s.y + (i >> 8) - origin.getY();
            int z = s.z + ((i >> 4) & 15) - origin.getZ();
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= depth) continue;
            int index = x + width * (z + y * depth);
            Material m = s.at(i);
            solid[index] = m.solid;
            rgb[index] = m.light;
            if (m.light != 0) lamps.add(index);
        }
        if (lamps.size() != xs.getCount()) throw new IOException("Clipped emitter");
        for (int shift = 0; shift <= 16; shift += 8)
            BakedLightVolume.propagate(solid, rgb, lamps, pixels, shift, work);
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
