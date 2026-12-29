package org.example.maniacrevolution.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.capability.FurySwipesCapabilityProvider;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.engineer.EngineerManager;
import org.example.maniacrevolution.forester.ForesterManager;
import org.example.maniacrevolution.game.PlacedDevices;
import org.example.maniacrevolution.stamina.StaminaManager;
import org.example.maniacrevolution.techies.TechiesManager;
import org.example.maniacrevolution.util.SaltTracker;

import java.util.Collection;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class ManiacRevCommands {

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("maniacrev")
                        .requires(src -> src.hasPermission(2)) // OP уровень 2 — работает из командных блоков

                        .then(Commands.literal("stamina").requires(src -> src.hasPermission(2))
                                .then(Commands.literal("restore_all").executes(ctx -> {
                                    var players = ctx.getSource().getServer().getPlayerList().getPlayers();
                                    players.forEach(StaminaManager::restore);
                                    int count = players.size();
                                    ctx.getSource().sendSuccess(() -> Component.literal("Стамина восстановлена у игроков: " + count), true);
                                    return count;
                                })))
                        .then(Commands.literal("clear_devices").requires(src -> src.hasPermission(2))
                                .executes(ctx -> clearDevices(ctx.getSource())))

                        // maniacrev reset class <targets>
                        .then(Commands.literal("reset")
                                .then(Commands.literal("class")
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(ctx -> resetClass(ctx,
                                                        EntityArgument.getPlayers(ctx, "targets")))
                                        )
                                )

                                // maniacrev reset furystacks <targets>
                                .then(Commands.literal("furystacks")
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(ctx -> resetFuryStacks(ctx,
                                                        EntityArgument.getPlayers(ctx, "targets")))
                                        )
                                )

                                // maniacrev reset all <targets>
                                .then(Commands.literal("all")
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(ctx -> resetAll(ctx,
                                                        EntityArgument.getPlayers(ctx, "targets")))
                                        )
                                )
                        )
        );
    }

    private static int clearDevices(CommandSourceStack source) {
        var server = source.getServer();
        ForesterManager.clearTraps(server);
        EngineerManager.clearDevices(server);
        TechiesManager.clear(server);
        for (var level : server.getAllLevels()) {
            SaltTracker.get(level).clearAllSalt(level);
            PlacedDevices.get(level).clear(level);
        }
        ShamanCommands.clearTotems(server);
        source.sendSuccess(() -> Component.literal("Капканы, баррикады, звуковые панели, мины, соль и тотемы убраны."), true);
        return 1;
    }

    // ── Сброс класса (скорборд + клиентские данные) ───────────────────────────

    private static int resetClass(CommandContext<CommandSourceStack> ctx,
                                  Collection<ServerPlayer> players) {
        int count = 0;
        for (ServerPlayer player : players) {
            PlayerDataManager.clearSelectedClasses(player);
            count++;
        }

        if (count == 1) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aСброшен класс игрока §f" + players.iterator().next().getName().getString()
            ), true);
        } else {
            final int finalCount = count;
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aСброшен класс у §f" + finalCount + " §aигроков"
            ), true);
        }

        return count;
    }

    // ── Сброс стаков Fury Swipes ──────────────────────────────────────────────

    private static int resetFuryStacks(CommandContext<CommandSourceStack> ctx,
                                       Collection<ServerPlayer> players) {
        int count = 0;
        for (ServerPlayer player : players) {
            var cap = FurySwipesCapabilityProvider.get(player);
            if (cap != null) {
                cap.clearStacks();
                cap.syncToClient(player);

                // Уведомляем остальных игроков об обнулении стаков
                player.level().players().forEach(p -> {
                    if (p instanceof ServerPlayer other && !other.getUUID().equals(player.getUUID())) {
                        ModNetworking.CHANNEL.send(
                                PacketDistributor.PLAYER.with(() -> other),
                                new org.example.maniacrevolution.network.packets
                                        .SyncFurySwipesTargetPacket(player.getUUID(), java.util.List.of())
                        );
                    }
                });
            }
            count++;
        }

        if (count == 1) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aСброшены стаки Fury Swipes у §f" + players.iterator().next().getName().getString()
            ), true);
        } else {
            final int finalCount = count;
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aСброшены стаки Fury Swipes у §f" + finalCount + " §aигроков"
            ), true);
        }

        return count;
    }

    // ── Сброс всего ───────────────────────────────────────────────────────────

    private static int resetAll(CommandContext<CommandSourceStack> ctx,
                                Collection<ServerPlayer> players) {
        // Вызываем оба сброса без дублирования сообщений
        for (ServerPlayer player : players) {
            PlayerDataManager.clearSelectedClasses(player);

            var cap = FurySwipesCapabilityProvider.get(player);
            if (cap != null) {
                cap.clearStacks();
                cap.syncToClient(player);

                player.level().players().forEach(p -> {
                    if (p instanceof ServerPlayer other && !other.getUUID().equals(player.getUUID())) {
                        ModNetworking.CHANNEL.send(
                                PacketDistributor.PLAYER.with(() -> other),
                                new org.example.maniacrevolution.network.packets
                                        .SyncFurySwipesTargetPacket(player.getUUID(), java.util.List.of())
                        );
                    }
                });
            }
        }

        int count = players.size();
        if (count == 1) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aПолный сброс данных игрока §f" + players.iterator().next().getName().getString()
            ), true);
        } else {
            final int finalCount = count;
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "§aПолный сброс данных §f" + finalCount + " §aигроков"
            ), true);
        }

        return count;
    }

}
