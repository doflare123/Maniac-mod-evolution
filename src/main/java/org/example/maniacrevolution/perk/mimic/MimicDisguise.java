package org.example.maniacrevolution.perk.mimic;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public record MimicDisguise(BlockState state, AABB bounds) {
    public Vec3 modelOffset() {
        Vec3 center = bounds.getCenter();
        return new Vec3(-center.x, -bounds.minY, -center.z);
    }

    public AABB boxAt(Vec3 feet) {
        return bounds.move(modelOffset()).move(feet);
    }

    public EntityDimensions dimensions() {
        AABB centeredBounds = boxAt(Vec3.ZERO);
        return new EntityDimensions((float) Math.max(bounds.getXsize(), bounds.getZsize()),
                (float) bounds.getYsize(), true) {
            @Override
            public AABB makeBoundingBox(double x, double y, double z) {
                return centeredBounds.move(x, y, z);
            }
        };
    }
}
