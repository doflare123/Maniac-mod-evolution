package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Cache lifetime, incremental invalidation and deterministic row geometry without a running client. */
public final class AtmosphereLightIndexTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        cacheChecks();
        groupingChecks();
        movementChecks();
        visibilityChecks();
        bakedChecks();
        System.out.println("Atmosphere light index checks passed");
    }

    private static void bakedChecks() {
        int side = BakedLightVolume.SIZE, plane = side * side;
        var work = new BakedLightVolume.Workspace();
        int[] rgb = new int[BakedLightVolume.CELLS];
        boolean[] solid = new boolean[rgb.length];
        int previous = -1;
        for (int x : new int[]{48, 32}) {
            int lamp = 47 * plane + 35 * side + x;
            Arrays.fill(solid, false);
            for (int y = 0; y < side; y++) for (int z = 0; z < side; z++)
                solid[y * plane + z * side + x + 1] = true;
            solid[lamp] = true;
            rgb[lamp] = 15 << 24 | 0xFF0000;
            int[] pixels = new int[rgb.length];
            BakedLightVolume.propagate(solid, rgb, List.of(lamp), pixels, 16, work);
            int uv = (47 / 12 * side + 35) * side * 12 + 47 % 12 * side + x;
            check(pixels[uv] == 255 && pixels[uv - 1] > 0, "Solid red lamp radiates into air");
            check(pixels[uv + 2] == 0, "Wall stops baked light");
            check(pixels[uv - 10] == 0, "Bake has bounded reach");
            check(previous < 0 || previous == pixels[uv - 3], "Moving the volume preserves world-space intensity");
            previous = pixels[uv - 3];
            solid[lamp + 1] = false;
            BakedLightVolume.propagate(solid, rgb, List.of(lamp), pixels, 16, work);
            check(pixels[uv + 2] > 0, "Opening a door restores propagation");
        }
    }

    private static void visibilityChecks() {
        var fade = new AtmosphereLightIndex.VisibilityFade();
        for (int i = 0; i < 4; i++) {
            check(fade.tick(true, i != 0), "Visible light gets a slot");
            check(fade.value(.5F) == (i + .5F) / 4, "Continuous visibility ramp");
        }
        check(fade.tick(false, true) && fade.value(1) == 1, "Ignore a single occlusion miss");
        check(fade.tick(true, true) && fade.value(0) == 1, "No flash on reacquisition");
        for (int i = 0; i < 5; i++) check(fade.tick(false, true), "Keep slot through final fade frame");
        check(!fade.tick(false, true), "Release occluded light");
        fade.tick(true, true);
        check(fade.tick(true, false) && fade.value(0) == 0, "Eviction resets stale power");
    }

    private static void movementChecks() {
        var eye = new Vec3(-0.5, 64, 8);
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, -1, 4, 0) == 0, "Containing section");
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, 0, 4, 0) == .25, "Across a chunk border");
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, -1, 2, 0) == 256, "Below the player");
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, -1, 7, 0) == 48 * 48, "Upper face in range");
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, -1, 8, 0) == 64 * 64, "Upper face outside range");
        check(AtmosphereLightIndex.sectionDistanceSquared(eye, 2, 6, 3) > 56 * 56, "Exclude cube corners");
        // A full shader of previously visible lamps precedes a newly entered room.
        List<Integer> lamps = new ArrayList<>();
        for (int i = 0; i < 96; i++) lamps.add(i);
        AtmosphereLightIndex.prioritizeNearest(lamps, Comparator.comparingInt(x -> Math.abs(x - 95)), 32);
        for (int i = 0; i < 32; i++) check(lamps.get(i) == 95 - i, "Nearby lamps must bypass stale slots");
        for (int i = 32; i < 96; i++) check(lamps.get(i) == i - 32, "Keep remaining sector order");
        AtmosphereLightIndex.prioritizeNearest(lamps, Comparator.naturalOrder(), 32);
        check(lamps.get(0) == 0 && new HashSet<>(lamps).size() == 96, "Reversing direction preserves all lamps");
        Vec3 forward = AtmosphereLightIndex.lookAhead(Vec3.ZERO, new Vec3(.25, 0, 0));
        check(forward.x == 2.5, "Predict half a second of walking");
        check(AtmosphereLightIndex.lookAhead(Vec3.ZERO, new Vec3(0, -1, 0)).y == -6, "Bound vertical prediction");
        check(AtmosphereLightIndex.lookAhead(eye, eye).equals(Vec3.ZERO), "Stationary player");
        check(AtmosphereLightIndex.lookAhead(Vec3.ZERO, eye).equals(Vec3.ZERO), "Ignore teleports");
        AtmosphereLightIndex.prioritizeRoute(lamps, Comparator.naturalOrder(), Comparator.reverseOrder(), 32, 16);
        for (int i = 0; i < 32; i++) check(lamps.get(i) == i, "Keep closest lights");
        for (int i = 0; i < 16; i++) check(lamps.get(32 + i) == 95 - i, "Promote route beyond 64 slots");
        AtmosphereLightIndex.prioritizeRoute(lamps, Comparator.reverseOrder(), Comparator.naturalOrder(), 32, 16);
        check(lamps.get(32) == 0 && new HashSet<>(lamps).size() == 96, "Reverse without losing reserves");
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
