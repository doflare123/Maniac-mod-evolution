package org.example.maniacrevolution.scp173;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import org.example.maniacrevolution.warden.WardenCombatGeometry;
import java.util.Optional;

/** Same eye ray on client and server; nearest body and solid blocks occlude the strike. */
public final class Scp173CombatGeometry {
    private Scp173CombatGeometry() {}
    // At arm's length the eye ray can pass above a crouched player or beside an overlapping body.
    static Optional<Vec3> contact(AABB box, Vec3 start, Vec3 end) {
        var hit = WardenCombatGeometry.contact(box, start, end, 0.15);
        if (hit.isPresent()) return hit;
        Vec3 closest = new Vec3(Mth.clamp(start.x, box.minX, box.maxX),
                Mth.clamp(start.y, box.minY, box.maxY), Mth.clamp(start.z, box.minZ, box.maxZ));
        Vec3 toward = box.getCenter().subtract(start);
        Vec3 look = end.subtract(start).normalize();
        double forward = look.x * toward.x + look.z * toward.z;
        if (closest.distanceToSqr(start) > 0.75 * 0.75 || forward <= 0
                || forward * forward < 0.5 * toward.horizontalDistanceSqr()) return Optional.empty();
        return Optional.of(closest);
    }

    public static LivingEntity target(Player player) {
        var start = player.getEyePosition();
        var end = start.add(player.getLookAngle().scale(player.getEntityReach()));
        LivingEntity nearest = null; double distance = start.distanceToSqr(end);
        for (var entity : player.level().getEntitiesOfClass(LivingEntity.class, new AABB(start, end).inflate(0.75),
                e -> e != player && e.isAlive() && e.isPickable())) {
            var contact = contact(entity.getBoundingBox(), start, end);
            if (contact.isPresent() && start.distanceToSqr(contact.get()) <= distance
                    && WardenCombatGeometry.unobstructed(contact.get(), player.level().clip(new ClipContext(
                    start, contact.get(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation())) {
                distance = start.distanceToSqr(contact.get()); nearest = entity;
            }
        }
        if (nearest instanceof Player target && (target.isCreative() || target.isSpectator()
                || target.getTeam() == null || !"survivors".equals(target.getTeam().getName()))) return null;
        return nearest;
    }
}
