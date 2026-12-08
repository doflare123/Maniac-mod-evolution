package org.example.maniacrevolution.scp173;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractGlassBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

public final class Scp173Vision {
    private record Pose(Vec3 feet, float yaw, float swim, float pitch, boolean water) {
        static Pose of(ServerPlayer statue) {
            float swim = statue.getSwimAmount(1);
            boolean water = swim > 0 && statue.isInWater();
            return new Pose(statue.position(), statue.getYRot(), swim, water ? statue.getXRot() : 0, water);
        }
    }
    private record Surface(Pose pose, Scp173Geometry.WorldSurface world) {}
    private record Pair(ServerPlayer observer, ServerPlayer statue) {}
    private record Probe(Level level, Vec3 eye, float yaw, float pitch, double range, Pose pose,
                         boolean visible, int computations) {
        boolean matches(ServerPlayer observer, Vec3 eye, double range, Pose pose) {
            return level == observer.level() && this.eye.equals(eye) && yaw == observer.getYRot()
                    && pitch == observer.getXRot() && this.range == range && this.pose.equals(pose);
        }
    }
    // Values retain only geometry, never their weak player keys or a level.
    private static final Map<ServerPlayer, Surface> SURFACES = new WeakHashMap<>();
    private static Update current;

    static final class Update implements AutoCloseable {
        private final Update previous;
        private final Map<Pair, Probe> probes = new HashMap<>();
        private int transforms;
        private Update(Update previous) { this.previous = previous; }
        int computations(ServerPlayer observer, ServerPlayer statue) {
            var probe = probes.get(new Pair(observer, statue));
            return probe == null ? 0 : probe.computations;
        }
        int transformedModels() { return transforms; }
        @Override public void close() { current = previous; }
    }
    static Update beginUpdate() { current = new Update(current); return current; }
    static void forget(ServerPlayer player) { SURFACES.remove(player); }
    static void clear() { SURFACES.clear(); }
    private Scp173Vision() {}

    public static boolean sees(ServerPlayer observer, ServerPlayer statue) {
        if (observer.level() != statue.level()) return false;
        Vec3 eye = observer.getEyePosition();
        double range = Scp173GameplayManager.sightRange(observer);
        Pose pose = Pose.of(statue);
        Pair pair = current == null ? null : new Pair(observer, statue);
        Probe cached = current == null ? null : current.probes.get(pair);
        if (cached != null && cached.matches(observer, eye, range, pose)) return cached.visible;
        boolean visible = sees(observer, eye, range, statue, pose);
        if (current != null) current.probes.put(pair, new Probe(observer.level(), eye, observer.getYRot(),
                observer.getXRot(), range, pose, visible, cached == null ? 1 : cached.computations + 1));
        return visible;
    }

    private static boolean sees(ServerPlayer observer, Vec3 eye, double range, ServerPlayer statue, Pose pose) {
        // The entire posed model fits in this sphere, including arms and the swimming tilt.
        double reach = range + Scp173Geometry.RADIUS + 1.0e-6;
        double dy = pose.feet.y + Scp173Geometry.swimCenter(pose.swim) - eye.y;
        double dx = pose.feet.x - eye.x, dz = pose.feet.z - eye.z;
        if (dx * dx + dy * dy + dz * dz > reach * reach) return false;
        Surface surface = SURFACES.get(statue);
        if (surface == null || !surface.pose.equals(pose)) {
            surface = new Surface(pose, Scp173Geometry.worldSurface(pose.feet, pose.yaw, pose.swim, pose.pitch, pose.water));
            SURFACES.put(statue, surface);
            if (current != null) current.transforms++;
        }
        var bounds = surface.world.bounds();
        dx = Math.max(Math.max(bounds.minX - eye.x, 0), eye.x - bounds.maxX);
        dy = Math.max(Math.max(bounds.minY - eye.y, 0), eye.y - bounds.maxY);
        dz = Math.max(Math.max(bounds.minZ - eye.z, 0), eye.z - bounds.maxZ);
        if (dx * dx + dy * dy + dz * dz > range * range + 1.0e-6) return false;
        float yaw = observer.getYRot(), pitch = observer.getXRot();
        for (Vec3 point : surface.world.points()) {
            if (Scp173Rules.inView(point.x - eye.x, point.y - eye.y, point.z - eye.z, yaw, pitch, range)
                    && clear(observer, eye, point)) return true;
        }
        return false;
    }

    static boolean clear(ServerPlayer observer, Vec3 eye, Vec3 point) {
        // Vanilla visual shapes retain holes in slabs, stairs, fences etc. Collision alone is
        // not opacity: explicitly pass glass blocks and panes, and ignore fluids like vanilla sight.
        return BlockGetter.traverseBlocks(eye, point, observer, (player, pos) -> {
            var level = player.level();
            if (!level.hasChunkAt(pos)) return Boolean.FALSE;
            var state = level.getBlockState(pos);
            if (state.getBlock() instanceof AbstractGlassBlock || state.getBlock() instanceof StainedGlassPaneBlock
                    || state.is(Blocks.GLASS_PANE) || state.is(Blocks.TINTED_GLASS)) return null;
            var shape = state.getVisualShape(level, pos, CollisionContext.of(player));
            return shape.clip(eye, point, pos) == null ? null : Boolean.FALSE;
        }, player -> Boolean.TRUE);
    }
}
