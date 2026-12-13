package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Cache lifetime, incremental invalidation and deterministic row geometry without a running client. */
public final class AtmosphereLightIndexTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        cacheChecks();
        groupingChecks();
        movementChecks();
        System.out.println("Atmosphere light index checks passed");
    }

    private static void movementChecks() {
        // A full shader of previously visible lamps precedes a newly entered room.
        List<Integer> lamps = new ArrayList<>();
        for (int i = 0; i < 96; i++) lamps.add(i);
        AtmosphereLightIndex.prioritizeNearest(lamps, Comparator.comparingInt(x -> Math.abs(x - 95)), 32);
        for (int i = 0; i < 32; i++) check(lamps.get(i) == 95 - i, "Nearby lamps must bypass stale slots");
        for (int i = 32; i < 96; i++) check(lamps.get(i) == i - 32, "Keep remaining sector order");
        AtmosphereLightIndex.prioritizeNearest(lamps, Comparator.naturalOrder(), 32);
        check(lamps.get(0) == 0 && new HashSet<>(lamps).size() == 96, "Reversing direction preserves all lamps");
    }

    private static void cacheChecks() {
        var index = new AtmosphereLightIndex();
        Object section = new Object();
        long a = SectionPos.asLong(0, 12, 0), b = SectionPos.asLong(1, 12, 0);
        check(index.get(a) == null, "An unscanned section has no fallback");
        var first = index.refresh(a, section, List.of(emitter(0, 200, 0, Blocks.GLOWSTONE.defaultBlockState(), 15, 0xFFFFFF)));
        check(index.get(a).isCurrent(section) && index.get(a).groups == first, "Clean entries reuse their groups");
        index.refresh(b, section, List.of());
        check(index.get(b).isCurrent(section) && index.get(b).groups.isEmpty(), "Empty entries remain current");
        check(index.scans() == 2, "Empty sections are cached too");
        index.invalidate(new BlockPos(0, 200, 0));
        check(!index.get(a).isCurrent(section) && index.get(a).groups == first, "A dirty section keeps its last groups until refreshed");
        check(!index.get(a).isCurrent(new Object()) && index.get(a).groups == first, "A replacement can use the same section's fallback");
        check(index.get(b).isCurrent(section) && index.get(b).groups.isEmpty(), "Unrelated sections keep their own results");
        index.refresh(a, section, List.of());
        check(index.get(a).isCurrent(section) && index.get(a).groups.isEmpty(), "Refresh publishes the new groups");
        check(index.scans() == 3, "A block edit rebuilds only its section");
        Object replacement = new Object();
        check(!index.get(a).isCurrent(replacement), "A replacement section is stale even without a block edit");
        index.refresh(a, replacement, List.of());
        check(index.scans() == 4, "Replacement after chunk unload must revalidate metadata");
        index.invalidate(new ChunkPos(1, 0));
        check(!index.get(b).isCurrent(section) && index.get(a).isCurrent(replacement), "Only the replaced chunk is invalidated");
        index.refresh(b, section, List.of());
        check(index.scans() == 5, "Full chunk packet invalidates an existing section object");
        index.clear();
        for (int x = 0; x < AtmosphereLightIndex.MAX_SECTIONS; x++)
            index.refresh(SectionPos.asLong(x, 12, 0), section, List.of());
        check(index.get(a).isCurrent(section), "Recent entry vanished");
        index.refresh(SectionPos.asLong(AtmosphereLightIndex.MAX_SECTIONS, 12, 0), section, List.of());
        check(index.size() == AtmosphereLightIndex.MAX_SECTIONS, "Cache memory must remain bounded");
        check(index.get(a).isCurrent(section), "LRU evicted the recently used section");
        check(index.get(b) == null, "LRU must evict the least recently used section");
        index.clear();
        check(index.size() == 0 && index.scans() == 0, "World change releases all metadata");
    }

    private static void groupingChecks() {
        var glow = Blocks.GLOWSTONE.defaultBlockState();
        List<AtmosphereLightIndex.Emitter> row = new ArrayList<>();
        for (int x = -4; x < 4; x++) row.add(emitter(x, 200, 0, glow, 15, 0xFFFFFF));
        var groups = AtmosphereLightIndex.group(row);
        check(groups.size() == 2 && groups.stream().allMatch(g -> g.members().size() == 4), "Eight adjacent lamps use two slots");
        check(groups.get(0).extent().x == 1.5 && groups.get(0).extent().y == 0, "Row retains its axis and length");
        Collections.shuffle(row, new Random(7));
        check(groups.equals(AtmosphereLightIndex.group(row)), "Camera-independent groups must not depend on scan order");
        Set<BlockPos> members = new HashSet<>();
        groups.forEach(g -> g.members().forEach(e -> check(members.add(e.block()), "Lamp counted twice")));
        check(members.size() == row.size(), "Grouping must preserve every lamp");
        var separated = AtmosphereLightIndex.group(List.of(
                emitter(0, 200, 0, glow, 15, 0xFFFFFF), emitter(2, 200, 0, glow, 15, 0xFFFFFF)));
        check(separated.size() == 2, "Do not merge across a gap/wall");
        var colors = AtmosphereLightIndex.group(List.of(
                emitter(0, 200, 0, glow, 15, 0xFFFFFF), emitter(1, 200, 0, glow, 15, 0xFF0000),
                emitter(2, 200, 0, glow, 14, 0xFF0000), emitter(3, 200, 0, Blocks.SEA_LANTERN.defaultBlockState(), 14, 0xFF0000)));
        check(colors.size() == 4, "Different colors, emissions or block states stay independent");
        var vertical = AtmosphereLightIndex.group(List.of(
                emitter(0, 200, 0, glow, 15, 0xFFFFFF), emitter(0, 201, 0, glow, 15, 0xFFFFFF)));
        check(vertical.size() == 1 && vertical.get(0).extent().y == .5, "Vertical rows are supported");
        var boundary = AtmosphereLightIndex.group(List.of(
                emitter(15, 200, 0, glow, 15, 0xFFFFFF), emitter(16, 200, 0, glow, 15, 0xFFFFFF)));
        check(boundary.size() == 2, "Stable row boundaries align with sections");
    }

    private static AtmosphereLightIndex.Emitter emitter(int x, int y, int z, BlockState state, int emission, int color) {
        var block = new BlockPos(x, y, z);
        return new AtmosphereLightIndex.Emitter(block, AtmosphereLightPalette.position(block, state), emission, color, state);
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
