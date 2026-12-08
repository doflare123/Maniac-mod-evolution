package org.example.maniacrevolution.death;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.game.GameManager;
import org.example.maniacrevolution.util.PlayerModeUtil;
import org.example.maniacrevolution.util.SelectiveGlowingEffect;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Working Days: only Death sees wounded survivors, including through walls. */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public final class DeathSenseManager {
    public static final double RANGE = 7;
    private static final String SOURCE = "maniacrev:death_working_days";
    private static final Map<ServerPlayer, Set<ServerPlayer>> VISIBLE = new HashMap<>();

    private DeathSenseManager() {}

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) update(event.getServer().getPlayerList().getPlayers());
    }

    static void update(List<ServerPlayer> players) {
        int phase = GameManager.getPhaseValue();
        Map<ServerPlayer, Set<ServerPlayer>> next = new HashMap<>();
        if (phase >= 1 && phase <= 3) {
            for (ServerPlayer viewer : players) {
                if (!eligible(viewer, "maniac") || PlayerDataManager.getSelectedClass(viewer, CharacterType.MANIAC) != 10) continue;
                Set<ServerPlayer> targets = new HashSet<>();
                for (ServerPlayer target : players) {
                    if (target != viewer && eligible(target, "survivors") && target.level() == viewer.level()
                            && target.getHealth() < target.getMaxHealth() * 0.5f
                            && viewer.distanceToSqr(target) <= RANGE * RANGE) {
                        targets.add(target);
                    }
                }
                if (!targets.isEmpty()) next.put(viewer, targets);
            }
        }
        VISIBLE.forEach((viewer, targets) -> {
            Set<ServerPlayer> remaining = next.getOrDefault(viewer, Set.of());
            for (ServerPlayer target : targets) {
                if (!remaining.contains(target)) SelectiveGlowingEffect.removeGlowing(target, viewer, SOURCE);
            }
        });
        // Remove old player instances before adding replacements with the same UUID.
        next.forEach((viewer, targets) -> {
            for (ServerPlayer target : targets) {
                // Refresh the lease without resending an unchanged outline every tick.
                SelectiveGlowingEffect.addGlowing(target, viewer, 2, SOURCE);
            }
        });
        VISIBLE.clear();
        VISIBLE.putAll(next);
    }

    private static boolean eligible(ServerPlayer player, String team) {
        return player.isAlive() && !player.isRemoved() && PlayerModeUtil.isSurvivalOrAdventure(player)
                && player.getTeam() != null && team.equals(player.getTeam().getName());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var ownTargets = VISIBLE.remove(player);
        if (ownTargets != null) {
            for (var target : ownTargets) SelectiveGlowingEffect.removeGlowing(target, player, SOURCE);
        }
        VISIBLE.forEach((viewer, targets) -> {
            if (targets.remove(player)) SelectiveGlowingEffect.removeGlowing(player, viewer, SOURCE);
        });
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        VISIBLE.clear();
    }
}
