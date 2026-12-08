package org.example.maniacrevolution.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.SelectiveGlowPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps viewer-specific glowing entirely outside vanilla entity metadata.
 * Packets are sent only when a viewer starts or stops seeing a target glow.
 */
@Mod.EventBusSubscriber(modid = org.example.maniacrevolution.Maniacrev.MODID)
public final class SelectiveGlowingEffect {
    private static final Map<UUID, TargetGlow> TARGETS = new HashMap<>();
    private static final String DEFAULT_SOURCE = "default";

    private SelectiveGlowingEffect() {
    }

    public static void addGlowing(Entity target, ServerPlayer viewer, int durationTicks) {
        addGlowing(target, viewer, durationTicks, DEFAULT_SOURCE);
    }

    /** Independent leases keep a passive from cancelling another ability's outline. */
    public static void addGlowing(Entity target, ServerPlayer viewer, int durationTicks, String source) {
        if (target == null || viewer == null || target.level().isClientSide() || durationTicks <= 0) {
            return;
        }

        TargetGlow state = TARGETS.get(target.getUUID());
        if (state == null || state.target != target) {
            if (state != null) {
                disableForAll(state);
            }
            state = new TargetGlow(target);
            TARGETS.put(target.getUUID(), state);
        }

        long expiresAt = viewer.server.getTickCount() + (long) durationTicks;
        var sources = state.viewers.get(viewer.getUUID());
        boolean newlyVisible = sources == null;
        if (newlyVisible) {
            sources = new HashMap<>();
            state.viewers.put(viewer.getUUID(), sources);
        }
        sources.put(source, expiresAt);
        if (newlyVisible) {
            send(target, viewer, true);
        }
    }

    public static void addGlowing(Entity target, List<ServerPlayer> viewers, int durationTicks) {
        for (ServerPlayer viewer : viewers) {
            addGlowing(target, viewer, durationTicks);
        }
    }

    public static void addGlowingMultiple(List<? extends Entity> targets, ServerPlayer viewer, int durationTicks) {
        for (Entity target : targets) {
            addGlowing(target, viewer, durationTicks);
        }
    }

    public static void removeGlowing(Entity target, ServerPlayer viewer) {
        removeGlowing(target, viewer, DEFAULT_SOURCE);
    }

    public static void removeGlowing(Entity target, ServerPlayer viewer, String source) {
        if (target == null || viewer == null) {
            return;
        }

        TargetGlow state = TARGETS.get(target.getUUID());
        var sources = state == null ? null : state.viewers.get(viewer.getUUID());
        if (sources == null || sources.remove(source) == null || !sources.isEmpty()) {
            return;
        }

        state.viewers.remove(viewer.getUUID());
        send(state.target, viewer, false);
        if (state.viewers.isEmpty()) {
            TARGETS.remove(target.getUUID());
        }
    }

    public static void removeAllGlowing(Entity target) {
        if (target == null || target.level().isClientSide()) {
            return;
        }

        TargetGlow state = TARGETS.remove(target.getUUID());
        if (state != null) {
            disableForAll(state);
        }
    }

    public static boolean isGlowing(Entity target, ServerPlayer viewer) {
        if (target == null || viewer == null) {
            return false;
        }

        TargetGlow state = TARGETS.get(target.getUUID());
        var sources = state == null ? null : state.viewers.get(viewer.getUUID());
        return sources != null && sources.values().stream().anyMatch(expiry -> viewer.server.getTickCount() < expiry);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || TARGETS.isEmpty()) {
            return;
        }

        long currentTick = event.getServer().getTickCount();
        Iterator<Map.Entry<UUID, TargetGlow>> targets = TARGETS.entrySet().iterator();
        while (targets.hasNext()) {
            TargetGlow state = targets.next().getValue();
            if (state.target.isRemoved()) {
                disableForAll(state);
                targets.remove();
                continue;
            }

            Iterator<Map.Entry<UUID, Map<String, Long>>> viewers = state.viewers.entrySet().iterator();
            while (viewers.hasNext()) {
                var viewerEntry = viewers.next();
                ServerPlayer viewer = event.getServer().getPlayerList().getPlayer(viewerEntry.getKey());
                if (viewer == null) {
                    viewers.remove();
                } else {
                    viewerEntry.getValue().values().removeIf(expiry -> currentTick >= expiry);
                    if (viewerEntry.getValue().isEmpty()) {
                        send(state.target, viewer, false);
                        viewers.remove();
                    }
                }
            }

            if (state.viewers.isEmpty()) {
                targets.remove();
            }
        }
    }

    public static void onPlayerLogout(ServerPlayer player) {
        removeAllGlowing(player);

        Iterator<Map.Entry<UUID, TargetGlow>> targets = TARGETS.entrySet().iterator();
        while (targets.hasNext()) {
            TargetGlow state = targets.next().getValue();
            state.viewers.remove(player.getUUID());
            if (state.viewers.isEmpty()) {
                targets.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TARGETS.clear();
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        TargetGlow state = TARGETS.get(event.getTarget().getUUID());
        if (state != null && isGlowing(state.target, viewer)) {
            send(state.target, viewer, true);
        }
    }

    private static void disableForAll(TargetGlow state) {
        if (state.target.getServer() == null) {
            return;
        }

        for (UUID viewerId : new ArrayList<>(state.viewers.keySet())) {
            ServerPlayer viewer = state.target.getServer().getPlayerList().getPlayer(viewerId);
            if (viewer != null) {
                send(state.target, viewer, false);
            }
        }
    }

    private static void send(Entity target, ServerPlayer viewer, boolean enabled) {
        ModNetworking.sendToPlayer(new SelectiveGlowPacket(target, enabled), viewer);
    }

    private static final class TargetGlow {
        private final Entity target;
        private final Map<UUID, Map<String, Long>> viewers = new HashMap<>();

        private TargetGlow(Entity target) {
            this.target = target;
        }
    }
}
