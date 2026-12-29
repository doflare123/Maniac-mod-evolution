package org.example.maniacrevolution.stats;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;

/**
 * Отправляет уведомление о сборе статистики при входе игрока в мир.
 */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class StatsNotifyHandler {

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        // Небольшая задержка чтобы сообщение появилось после стандартных join-сообщений
        player.getServer().execute(() -> sendNotice(player));
    }

    private static void sendNotice(ServerPlayer player) {
        player.sendSystemMessage(Component.literal(
                "§e§l[Maniacrev] §r§7Чтобы улучшать баланс карты, мы собираем статистику матчей. " +
                        "Учитываем состав команд, классы, перки, урон, смерти, помощь союзникам, взломы, QTE и исход матча."));
        player.sendSystemMessage(Component.literal(
                "§7В статистике у каждого игрока есть временный номер на один матч. Имя и UUID не отправляются."));

        player.sendSystemMessage(
                Component.literal("§7Чтобы отказаться от сбора статистики, выполните команду ")
                        .append(Component.literal("§c/maniacrev offsendstats")
                                .setStyle(Style.EMPTY.withClickEvent(
                                        new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                                                "/maniacrev offsendstats")))));
    }
}
