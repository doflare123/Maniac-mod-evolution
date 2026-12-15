package org.example.maniacrevolution.downed;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** One HUD slot per viewer. A replacement must never be followed by a clear. */
final class DownedHudTargets {
    record Target(UUID id, boolean assisting, double distanceSquared) {
        private Target preferred(Target other) {
            if (assisting != other.assisting) return assisting ? this : other;
            if (distanceSquared != other.distanceSquared) return distanceSquared < other.distanceSquared ? this : other;
            return id.compareTo(other.id) <= 0 ? this : other;
        }
    }

    private final Map<UUID, Target> selected = new HashMap<>();

    static boolean periodic(int serverTick) {
        return serverTick % 10 == 0;
    }

    void self(UUID player) {
        selected.put(player, new Target(player, false, 0));
    }

    void ally(UUID viewer, UUID target, boolean assisting, double distanceSquared) {
        if (distanceSquared > 64) return;
        selected.merge(viewer, new Target(target, assisting, distanceSquared),
                (current, candidate) -> current.id.equals(viewer) ? current : current.preferred(candidate));
    }

    void removedFrom(DownedHudTargets previous, Consumer<UUID> clear) {
        for (UUID viewer : previous.selected.keySet()) {
            if (!selected.containsKey(viewer)) clear.accept(viewer);
        }
    }

    void forEach(boolean helpersOnly, java.util.function.BiConsumer<UUID, Target> send) {
        selected.forEach((viewer, target) -> {
            if (!helpersOnly || target.assisting) send.accept(viewer, target);
        });
    }
}
