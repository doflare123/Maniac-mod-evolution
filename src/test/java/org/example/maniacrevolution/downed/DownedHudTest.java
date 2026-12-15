package org.example.maniacrevolution.downed;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class DownedHudTest {
    public static void main(String[] args) {
        UUID viewer = new UUID(0, 1), near = new UUID(0, 2), far = new UUID(0, 3);
        for (int elapsed : new int[]{100, 101}) {
            DownedData data = new DownedData();
            data.setDownedTicksElapsed(elapsed);
            data.setReviverUUID(viewer);
            int updates = 0;
            for (int tick = 1; tick <= 120; tick++) {
                data.tickDeathTimer();
                if (DownedHudTargets.periodic(tick)) updates++;
            }
            check(updates == 12 && data.getDownedTicksElapsed() == elapsed, "paused cadence");
            data.cancelRevive();
            data.tickDeathTimer();
            check(data.getDownedTicksElapsed() == elapsed + 1, "resume");
        }

        var first = new DownedHudTargets();
        first.ally(viewer, far, false, 64);
        check(targets(first, false).equals(List.of(far)), "inclusive radius");
        first.ally(viewer, near, false, 4);
        first.ally(viewer, far, false, 25);
        check(targets(first, false).equals(List.of(near)), "nearest wins");
        check(targets(first, true).isEmpty(), "no per-tick spectator updates");

        var helping = new DownedHudTargets();
        helping.ally(viewer, far, true, 9);
        helping.ally(viewer, near, false, 1);
        check(targets(helping, true).equals(List.of(far)), "active revive wins");
        var clears = new ArrayList<UUID>();
        helping.removedFrom(first, clears::add);
        check(clears.isEmpty(), "no clear when switching targets");
        helping.self(viewer);
        helping.ally(viewer, near, true, 1);
        check(targets(helping, false).equals(List.of(viewer)), "self wins");

        var outside = new DownedHudTargets();
        outside.ally(viewer, near, false, 64.01);
        outside.ally(far, near, false, 100);
        outside.removedFrom(first, clears::add);
        new DownedHudTargets().removedFrom(outside, clears::add);
        check(clears.equals(List.of(viewer)), "clear once and only for a previous viewer");
    }

    private static List<UUID> targets(DownedHudTargets selection, boolean helpersOnly) {
        var ids = new ArrayList<UUID>();
        selection.forEach(helpersOnly, (viewer, target) -> ids.add(target.id()));
        return ids;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
