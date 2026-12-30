package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.*;

/** Session-local section index. Entries retain metadata, never unloaded chunks or sections. */
final class AtmosphereLightIndex {
    static final int MAX_SECTIONS = 2048;
    static final int MAX_ROW = 4;

    /** A single failed sight test at a doorway must not switch a whole fixture off. */
    static final class VisibilityFade {
        private static final int STEPS = 4;
        private int previous, current;
        private boolean missed;

        boolean tick(boolean visible, boolean retained) {
            if (!retained) current = 0;
            previous = current;
            if (visible) current = Math.min(STEPS, current + 1);
            else if (missed) current = Math.max(0, current - 1);
            missed = !visible;
            return previous > 0 || current > 0;
        }

        float value(float partialTick) {
            return (previous + (current - previous) * Math.max(0, Math.min(1, partialTick))) / STEPS;
        }
    }

    record Emitter(BlockPos block, Vec3 position, int emission, int color, BlockState state) {}

    record Group(List<Emitter> members, Vec3 position, Vec3 extent, int emission, int color) {
        BlockPos key() { return members.get(0).block; }
        float radius() { return 4 + emission * .35F; }
        double reach() { return radius() + extent.length(); }
        boolean contains(BlockPos block) { return members.stream().anyMatch(member -> member.block.equals(block)); }
    }

    static final class Entry {
        private final WeakReference<Object> section;
        final List<Group> groups;
        private boolean dirty;

        Entry(Object section, List<Group> groups) {
            this.section = new WeakReference<>(section);
            this.groups = groups;
        }

        boolean isCurrent(Object section) { return !dirty && this.section.get() == section; }
    }

    private final Map<Long, Entry> sections = new LinkedHashMap<>(256, .75F, true);
    private long scans;

    Entry get(long key) { return sections.get(key); }

    List<Group> refresh(long key, Object section, List<Emitter> emitters) {
        List<Group> groups = emitters.isEmpty() ? List.of() : group(emitters);
        scans++;
        sections.put(key, new Entry(section, groups));
        if (sections.size() > MAX_SECTIONS) sections.remove(sections.keySet().iterator().next());
        return groups;
    }

    void invalidate(BlockPos block) {
        Entry entry = sections.get(SectionPos.asLong(block));
        if (entry != null) entry.dirty = true;
    }

    void invalidate(ChunkPos chunk) {
        for (var entry : sections.entrySet()) {
            if (SectionPos.x(entry.getKey()) == chunk.x && SectionPos.z(entry.getKey()) == chunk.z)
                entry.getValue().dirty = true;
        }
    }

    void clear() { sections.clear(); scans = 0; }
    int size() { return sections.size(); }
    long scans() { return scans; }

    /** Distance to the closest point of the section, including faces across chunk borders. */
    static double sectionDistanceSquared(Vec3 eye, int cx, int sy, int cz) {
        double x = Math.max(0, Math.abs(eye.x - ((cx << 4) + 8)) - 8);
        double y = Math.max(0, Math.abs(eye.y - ((sy << 4) + 8)) - 8);
        double z = Math.max(0, Math.abs(eye.z - ((cz << 4) + 8)) - 8);
        return x * x + y * y + z * z;
    }

    /** Project half a second of travel. Ignore teleports and tiny position corrections. */
    static Vec3 lookAhead(Vec3 previous, Vec3 current) {
        if (previous == null) return Vec3.ZERO;
        Vec3 step = current.subtract(previous);
        double speed = step.length();
        return speed < .015 || speed > 2 ? Vec3.ZERO : step.scale(Math.min(10, 6 / speed));
    }

    static <T> void prioritizeRoute(List<T> candidates, Comparator<T> near, Comparator<T> ahead,
                                   int nearCount, int routeCount) {
        prioritizeNearest(candidates, near, nearCount);
        if (ahead != null && candidates.size() > nearCount)
            prioritizeNearest(candidates.subList(nearCount, candidates.size()), ahead, routeCount);
    }

    /** Give nearby lights first choice of slots, preserving sector order for the remaining candidates. */
    static <T> void prioritizeNearest(List<T> candidates, Comparator<T> priority, int limit) {
        if (candidates.size() <= limit) {
            candidates.sort(priority);
            return;
        }
        List<T> nearest = candidates.stream().sorted(priority).limit(limit).toList();
        Set<T> promoted = new HashSet<>(nearest);
        candidates.removeIf(promoted::contains);
        candidates.addAll(0, nearest);
    }

    /** World-aligned four-block cells keep rows stable when the camera or scan boundary moves. */
    static List<Group> group(List<Emitter> emitters) {
        Map<BlockPos, Emitter> remaining = new HashMap<>();
        for (Emitter emitter : emitters) remaining.put(emitter.block, emitter);
        List<Emitter> ordered = new ArrayList<>(emitters);
        ordered.sort(Comparator.comparingInt((Emitter e) -> e.block.getX())
                .thenComparingInt(e -> e.block.getY()).thenComparingInt(e -> e.block.getZ()));
        List<Group> groups = new ArrayList<>();
        for (Emitter first : ordered) {
            if (!remaining.containsKey(first.block)) continue;
            List<Emitter> longest = List.of(first);
            for (Direction direction : new Direction[]{Direction.EAST, Direction.UP, Direction.SOUTH}) {
                List<Emitter> row = new ArrayList<>();
                row.add(first);
                for (int step = 1; step < MAX_ROW; step++) {
                    BlockPos block = first.block.relative(direction, step);
                    if ((block.getX() >> 2) != (first.block.getX() >> 2)
                            || (block.getY() >> 2) != (first.block.getY() >> 2)
                            || (block.getZ() >> 2) != (first.block.getZ() >> 2)) break;
                    Emitter next = remaining.get(block);
                    if (next == null || next.state != first.state || next.emission != first.emission
                            || next.color != first.color) break;
                    row.add(next);
                }
                if (row.size() > longest.size()) longest = row;
            }
            for (Emitter member : longest) remaining.remove(member.block);
            Vec3 last = longest.get(longest.size() - 1).position;
            Vec3 extent = last.subtract(first.position).scale(.5);
            groups.add(new Group(List.copyOf(longest), first.position.add(extent), extent, first.emission, first.color));
        }
        return List.copyOf(groups);
    }
}
