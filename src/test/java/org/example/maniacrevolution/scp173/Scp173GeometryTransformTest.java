package org.example.maniacrevolution.scp173;

import net.minecraft.world.phys.Vec3;

final class Scp173GeometryTransformTest {
    static void run() {
        var feet = new Vec3(123.25, -14.75, -93.5);
        int samples = 0;
        for (float yaw : new float[]{0, 90, 179}) for (float swim : new float[]{0, 0.5f, 1})
            for (float pitch : new float[]{-90, 30, 90}) for (boolean water : new boolean[]{false, true}) {
                var world = Scp173Geometry.worldSurface(feet, yaw, swim, pitch, water);
                if (world.points().size() != Scp173Geometry.surface().size()) throw new AssertionError("surface sample count changed");
                var center = feet.add(0, Scp173Geometry.swimCenter(swim), 0);
                for (int i = 0; i < world.points().size(); i++) {
                    var expected = Scp173Geometry.worldPoint(Scp173Geometry.surface().get(i), feet, yaw, swim, pitch, water);
                    var actual = world.points().get(i);
                    if (actual.distanceToSqr(expected) > 1e-18) throw new AssertionError("batched pose differs from the original transform");
                    var b = world.bounds();
                    if (actual.x < b.minX || actual.x > b.maxX || actual.y < b.minY || actual.y > b.maxY
                            || actual.z < b.minZ || actual.z > b.maxZ) throw new AssertionError("model bounds excluded a sample");
                    if (actual.distanceTo(center) > Scp173Geometry.RADIUS + 1e-8) throw new AssertionError("range bound excluded a posed sample");
                    samples++;
                }
            }
        System.out.println("SCP-173 geometry: " + samples + " posed samples match the original transform and conservative bounds.");
    }
}
