package org.example.maniacrevolution.downed;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.example.maniacrevolution.effect.ModEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Team;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.data.PlayerData;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.game.GameManager;
import org.example.maniacrevolution.hack.HackManager;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.perk.Perk;
import org.example.maniacrevolution.perk.PerkInstance;
import org.example.maniacrevolution.perk.PerkPhase;
import org.example.maniacrevolution.perk.PerkTeam;
import org.example.maniacrevolution.perk.perks.maniac.BouquetToTheOtherSidePerk;
import org.example.maniacrevolution.perk.perks.maniac.GoNextPerk;
import org.example.maniacrevolution.util.ManiacDamageAttribution;
import org.example.maniacrevolution.util.PlayerModeUtil;

import java.util.*;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public class DownedEventHandler {

    /**
     * Глобальный флаг — если false, система лежания полностью отключена.
     * Команда /maniacrev downed system enable/disable
     */
    public static boolean SYSTEM_ENABLED = true;

    /**
     * UUID лежачего → UUID его невидимого ArmorStand-маунта.
     * ArmorStand фиксирует позицию и даёт нормальный хитбокс на уровне тела.
     */
    private static final Map<UUID, UUID> DOWNED_STANDS = new HashMap<>();
    private static DownedHudTargets hudTargets = new DownedHudTargets();
    private static boolean hudDirty;


    // ══════════════════════════════════════════════════════════════════════
    // 0. БЛОКИРОВКА УРОНА И АТАКИ ДЛЯ ЛЕЖАЧЕГО
    // ══════════════════════════════════════════════════════════════════════

    /** Лежачий игрок не может атаковать */
    @SubscribeEvent
    public static void onAttack(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DownedData data = DownedCapability.get(player);
        if (data == null) return;
        if (data.getState() == DownedState.DOWNED) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DownedData data = DownedCapability.get(player);
        if (data == null) return;
        // В состоянии DOWNED весь входящий урон блокируем.
        // killDowned() переводит state в ALIVE перед ударом — поэтому он не блокируется.
        if (data.getState() == DownedState.DOWNED) {
            event.setCanceled(true);
        }
    }

    /** Only final, positive damage from a maniac interrupts an ally revive. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onReviverDamaged(LivingDamageEvent event) {
        if (!SYSTEM_ENABLED || event.isCanceled() || !(event.getAmount() > 0)
                || !(event.getEntity() instanceof ServerPlayer helper)
                || !PlayerModeUtil.isSurvivalOrAdventure(helper)
                || PerkTeam.fromPlayer(helper) != PerkTeam.SURVIVOR) return;

        ServerPlayer maniac = ManiacDamageAttribution.peekResponsibleManiac(helper, event.getSource());
        if (maniac == null || PerkTeam.fromPlayer(maniac) != PerkTeam.MANIAC) return;
        if (helper.getServer() == null) return;

        boolean interrupted = false;
        for (ServerPlayer target : helper.getServer().getPlayerList().getPlayers()) {
            if (target == helper) continue;
            DownedData data = DownedCapability.get(target);
            if (data == null || data.getState() != DownedState.DOWNED
                    || !helper.getUUID().equals(data.getReviverUUID())) continue;

            data.cancelRevive();
            hudDirty = true;
            interrupted = true;
        }
        if (interrupted) {
            helper.displayClientMessage(Component.literal("§cПодъём прерван: получен урон от маньяка!"), true);
        }
    }

    // Страховка на случай если урон каким-то образом прошёл
    @SubscribeEvent
    public static void onDownedPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DownedData data = DownedCapability.get(player);
        if (data == null) return;
        if (data.getState() == DownedState.DOWNED) {
            event.setCanceled(true);
            player.setHealth(1.0f);
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // 1. ПЕРЕХВАТ СМЕРТИ (первый нокаут)
    // ══════════════════════════════════════════════════════════════════════

    private static void checkAllDowned(net.minecraft.server.MinecraftServer server, Team survivorTeam) {
        if (server == null) return;

        List<ServerPlayer> standingSurvivors = new ArrayList<>();
        List<ServerPlayer> downedSurvivors = new ArrayList<>();
        boolean hasReadySelfRevive = false;

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator()) continue;
            Team t = p.getTeam();
            if (t == null || !t.getName().equals(survivorTeam.getName())) continue;

            DownedData d = DownedCapability.get(p);
            if (d != null && d.getState() == DownedState.DOWNED) {
                downedSurvivors.add(p);
                if (hasReadySelfRevive(p)) {
                    hasReadySelfRevive = true;
                }
            } else {
                standingSurvivors.add(p);
            }
        }

        // Если стоящих не осталось и никто из лежащих не может самоподняться — завершаем игру
        if (!downedSurvivors.isEmpty() && standingSurvivors.isEmpty() && !hasReadySelfRevive) {
            server.getPlayerList().broadcastSystemMessage(
                    Component.literal("§4Все выжившие упали! Никто не выжил."), false);
            endGameForSurvivors(server, survivorTeam);
        }
    }

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!SYSTEM_ENABLED) return;

        DownedData data = DownedCapability.get(player);
        if (data == null) return;

        // Уже использовал шанс — смерть фатальна
        if (data.hasUsedSecondChance()) return;
        // Уже лежит — не вмешиваемся (страховка)
        if (data.getState() == DownedState.DOWNED) return;

        // Только игроки из команды survivors могут лечь
        Team team = player.getTeam();
        if (team == null || !team.getName().equalsIgnoreCase("survivors")) return;

        ServerPlayer responsibleManiac = ManiacDamageAttribution.resolveResponsibleManiac(
                player,
                event.getSource()
        );

        event.setCanceled(true);

        // Return the body before downed effects and the all-survivors check.
        org.example.maniacrevolution.nightmare.NightmareManager.getInstance().onPlayerDeath(player);

        data.resetDownedModifiers();
        if (responsibleManiac != null) {
            BouquetToTheOtherSidePerk.applyToNextKnockdown(
                    responsibleManiac,
                    player,
                    data
            );
        }

        data.setState(DownedState.DOWNED);
        hudDirty = true;
        data.setBodyYaw(player.getYRot());
        HackManager.get().onPlayerDowned(player);
        org.example.maniacrevolution.stats.StatsManager.knockdown(player, responsibleManiac);
        data.setDownedTicksElapsed(0);
        data.cancelRevive();
        data.setUsedSecondChance(true);

        player.setHealth(1.0f);
        enterDownedPose(player);
        applyDownedEffects(player);
        spawnDownedStand(player);

        broadcastMessage(player,
                "§c☠ " + player.getName().getString()
                        + " §cупал! Помогите ему в течение §e"
                        + data.getDownedTimeoutTicks() / 20 + " сек§c!");
        Maniacrev.LOGGER.info("[Downed] {} -> DOWNED", player.getName().getString());

        if (responsibleManiac != null) {
            GoNextPerk.tryTrigger(responsibleManiac, player);
        }

        // НОВОЕ: проверяем — если теперь все лежат, всех убиваем
        checkAllDowned(player.getServer(), team);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 2. ТИК — таймер, заморозка, тащение, прогресс подъёма
    // ══════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer player)) return;

        DownedData data = DownedCapability.get(player);
        if (data == null) return;
        if (GameManager.getPhaseValue() == 0 && data.getState() != DownedState.ALIVE) {
            resetForMatch(player);
            return;
        }

        if (data.getState() == DownedState.DOWNED) {
            tickDowned(player, data);
        } else if (data.getState() == DownedState.WEAKENED) {
            tickWeakened(player, data);
        }
    }

    private static void tickDowned(ServerPlayer player, DownedData data) {
        // ── Обновляем эффекты каждые 10 тиков ────────────────────────────
        if (DownedHudTargets.periodic(player.serverLevel().getServer().getTickCount())) {
            spawnDownedParticles(player);
            applyDownedEffects(player);
        }

        // ── Полная заморозка: обнуляем velocity каждый тик ───────────────
        // Y оставляем только если падает вниз (гравитация) — чтобы не левитировал
        double vy = player.getDeltaMovement().y;
        player.setDeltaMovement(0, Math.min(vy, 0), 0);

        // ── Тиковый прогресс подъёма ─────────────────────────────────────
        if (data.getReviverUUID() != null) {
            long serverTick = player.getServer() != null ? player.getServer().getTickCount() : 0;
            long lastClick = data.getLastReviveInteractTick();

            if (lastClick >= 0 && serverTick - lastClick > 5) {
                // Хелпер отпустил ПКМ — сбрасываем прогресс
                UUID reviverUUID = data.getReviverUUID();
                data.cancelRevive();
                hudDirty = true;
                ServerPlayer reviver = (ServerPlayer) player.getServer().getPlayerList().getPlayer(reviverUUID);
                if (reviver != null) {
                    reviver.displayClientMessage(Component.literal("§cПодъём прерван!"), true);
                }
            } else {
                // Хелпер удерживает ПКМ — накапливаем прогресс каждый тик
                ServerPlayer reviver = (ServerPlayer) player.getServer().getPlayerList().getPlayer(data.getReviverUUID());
                if (reviver != null && reviver.isAlive() && !DownedCapability.isDowned(reviver)
                        && reviver.level() == player.level() && areSameTeam(reviver, player)
                        && reviver.distanceToSqr(player) <= 9.0) {
                    data.incrementReviveProgress();

                    if (data.getReviveProgressTicks() >= data.getRequiredReviveTicks()) {
                        revivePlayer(player, data, reviver);
                        return;
                    }
                } else {
                    // Отошёл или больше не может поднимать — сбрасываем
                    data.cancelRevive();
                    hudDirty = true;
                }
            }
        }

        // ── Таймер — стоит на паузе пока кто-то поднимает ──────────────
        data.tickDeathTimer();

        if (data.getDownedTicksElapsed() >= data.getDownedTimeoutTicks()) {
            killDowned(player, data);
        }
    }



    private static void tickWeakened(ServerPlayer player, DownedData data) {
        if (data.getDownedTicksElapsed() % 10 == 0) {
            applyWeakenedEffects(player);
        }
        data.incrementDownedTicks();
    }

    // ══════════════════════════════════════════════════════════════════════
    // 3. ПКМ ПО ЛЕЖАЧЕМУ — только союзник может поднять
    // ══════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onPlayerInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer helper)) return;
        if (!helper.isAlive() || DownedCapability.isDowned(helper)) return;
        if (!(event.getTarget() instanceof ServerPlayer target)) return;

        DownedData targetData = DownedCapability.get(target);
        if (targetData == null) return;
        if (targetData.getState() != DownedState.DOWNED) return;

        // Только союзники могут взаимодействовать с лежачим
        if (!areSameTeam(helper, target)) return;

        event.setCanceled(true);
        handleAllyRevive(helper, target, targetData);
    }

    /**
     * Возвращает нужное количество тиков для подъёма.
     * Обычный союзник: 6 сек (120 тиков).
     * Медик (команда survivors + SurvivorClass=5): 3 сек (60 тиков).
     */
    private static int getReviveTicks(ServerPlayer helper) {
        Team team = helper.getTeam();
        if (team != null && team.getName().equalsIgnoreCase("survivors")) {
            net.minecraft.world.scores.Objective obj = helper.getScoreboard()
                    .getObjective("SurvivorClass");
            if (obj != null) {
                net.minecraft.world.scores.Score score = helper.getScoreboard()
                        .getOrCreatePlayerScore(helper.getScoreboardName(), obj);
                if (score.getScore() == 5) {
                    return DownedData.MEDIC_REVIVE_TICKS;
                }
            }
        }
        return DownedData.NORMAL_REVIVE_TICKS;
    }

    private static void handleAllyRevive(ServerPlayer helper, ServerPlayer target, DownedData targetData) {
        // Если другой союзник уже поднимает — сбрасываем его прогресс
        if (targetData.getReviverUUID() != null
                && !targetData.getReviverUUID().equals(helper.getUUID())) {
            targetData.cancelRevive();
        }

        // Регистрируем хелпера — прогресс будет накапливаться в tickDowned каждый тик
        if (targetData.getReviverUUID() == null) {
            targetData.setReviverUUID(helper.getUUID());
            hudDirty = true;
            targetData.setReviveProgressTicks(0);
            targetData.setRequiredReviveTicks(getReviveTicks(helper));
        }

        // Обновляем тик последнего клика — пока удерживает ПКМ, тик обновляется
        targetData.setLastReviveInteractTick(
                target.getServer() != null ? target.getServer().getTickCount() : 0);
    }



    // ══════════════════════════════════════════════════════════════════════
    // ══════════════════════════════════════════════════════════════════════
    // 4. РЕСПАУН — копируем Capability
    // ══════════════════════════════════════════════════════════════════════

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target
                && DownedCapability.isDowned(target)) {
            ModNetworking.sendToPlayer(downedPose(target), viewer);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && DownedCapability.isDowned(player)) {
            enterDownedPose(player);
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer) hudDirty = true;
        if (event.getEntity() instanceof ServerPlayer player && DownedCapability.isDowned(player)) {
            enterDownedPose(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;

        Player original = event.getOriginal();
        Player newPlayer = event.getEntity();

        original.reviveCaps();
        try {
            DownedData oldData = DownedCapability.get(original);
            DownedData newData = DownedCapability.get(newPlayer);
            if (oldData != null && newData != null) {
                newData.deserializeNBT(oldData.serializeNBT());
            }
        } finally {
            original.invalidateCaps();
        }

        // Убираем ArmorStand если он остался
        removeStandForPlayer(original.getUUID());
    }

    // ══════════════════════════════════════════════════════════════════════
    // ПУБЛИЧНЫЕ МЕТОДЫ (для DownedCommand)
    // ══════════════════════════════════════════════════════════════════════

    public static void removeDownedEffectsPublic(ServerPlayer player) {
        removeDownedEffects(player);
    }

    public static void instantRevive(ServerPlayer target) {
        DownedData data = DownedCapability.get(target);
        if (data == null || data.getState() != DownedState.DOWNED) return;

        // Командный подъём — полное восстановление без штрафа к HP
        data.cancelRevive();
        data.setState(DownedState.WEAKENED);
        data.setDownedTicksElapsed(0);
        data.resetDownedModifiers();

        removeDownedEffects(target);
        removeStandForPlayer(target.getUUID());
        clearHudForNearby(target);

        // Восстанавливаем полное здоровье (без урезания)
        AttributeInstance maxHp = target.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) {
            target.setHealth((float) maxHp.getValue());
        }

        target.displayClientMessage(
                Component.literal("§aВы были подняты командой! §eПолное здоровье восстановлено."), false);
        broadcastMessage(target, "§a✚ " + target.getName().getString() + " §aбыл поднят командой!");
        Maniacrev.LOGGER.info("[Downed] {} поднят командой (полное HP)", target.getName().getString());
    }

    public static void resetPlayer(ServerPlayer player) {
        resetForMatch(player);
        player.displayClientMessage(
                Component.literal("§aВаш статус «лежания» был сброшен. Вы снова можете упасть."),
                false
        );
        Maniacrev.LOGGER.info("[Downed] {} сброшен -> ALIVE", player.getName().getString());
    }

    public static void resetForMatch(ServerPlayer player) {
        DownedData data = DownedCapability.get(player);
        if (data != null) {
            if (data.getState() == DownedState.DOWNED) {
                removeDownedEffects(player);
                removeStandForPlayer(player.getUUID());
            } else if (data.getState() == DownedState.WEAKENED) {
                restoreMaxHp(player);
                removeWeakenedEffects(player);
            }
            data.fullReset();
        }
        player.setForcedPose(null);
        player.setPose(Pose.STANDING);
        clearHudForNearby(player);
    }

    // ══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ
    // ══════════════════════════════════════════════════════════════════════

    private static void revivePlayer(ServerPlayer target, DownedData data, ServerPlayer helper) {
        org.example.maniacrevolution.stats.StatsManager.revive(target, helper);
        data.cancelRevive();
        data.setState(DownedState.WEAKENED);
        data.setDownedTicksElapsed(0);
        data.resetDownedModifiers();

        removeDownedEffects(target);
        removeStandForPlayer(target.getUUID());
        clearHudForNearby(target);

        // Сохраняем оригинальный макс HP и урезаем вдвое
        AttributeInstance maxHp = target.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) {
            data.setOriginalMaxHp(maxHp.getBaseValue()); // запоминаем для восстановления
            double newMax = Math.max(2.0, maxHp.getBaseValue() / 2.0);
            maxHp.setBaseValue(newMax);
            // Ставим полное HP от нового урезанного максимума
            target.setHealth((float) newMax);
        }

        applyWeakenedEffects(target);

        if (helper != null) {
            helper.displayClientMessage(
                    Component.literal("§aВы подняли §e" + target.getName().getString() + "§a!"), false);
        }
        target.displayClientMessage(
                Component.literal("§eВас подняли! §cСледующий нокаут §4фатален§c. HP урезаны вдвое!"), false);

        broadcastMessage(target, "§a✚ " + target.getName().getString() +
                " §aбыл поднят" +
                (helper != null ? " игроком §e" + helper.getName().getString() : "") + "§a!");

        Maniacrev.LOGGER.info("[Downed] {} -> WEAKENED, макс HP: {}",
                target.getName().getString(),
                target.getAttribute(Attributes.MAX_HEALTH).getValue());
    }

    public static void killDowned(ServerPlayer player, DownedData data) {
        data.setState(DownedState.ALIVE);
        data.setDownedTicksElapsed(0);
        data.resetDownedModifiers();
        data.cancelRevive();
        removeDownedEffects(player);
        removeStandForPlayer(player.getUUID());
        clearHudForNearby(player);

        player.hurt(player.level().damageSources().magic(), Float.MAX_VALUE);

        broadcastMessage(player, "§4✝ " + player.getName().getString() + " §4не был поднят и погиб.");
        Maniacrev.LOGGER.info("[Downed] {} умер (таймаут)", player.getName().getString());
    }

    // ── ArmorStand — невидимый маркер для нормального хитбокса ───────────

    /**
     * Спавним невидимый ArmorStand без гравитации под лежачим игроком.
     * Он не мешает взаимодействию, но делает хитбокс на уровне тела (0.5 блока).
     * Игроки взаимодействуют с ним через EntityInteract → мы перехватываем
     * и переадресуем на игрока.
     *
     * На самом деле хитбокс для взаимодействия с лежачим игроком при CROUCHING
     * составляет ~1.5 блока — этого достаточно. ArmorStand здесь не нужен,
     * убираем его из spawn и оставляем только CROUCHING позу.
     */
    private static void spawnDownedStand(ServerPlayer player) {
        // Удаляем старый стенд если был
        removeStandForPlayer(player.getUUID());
        // Для 1.20.1 CROUCHING даёт хитбокс 1.5 блока — достаточно для ПКМ
        // ArmorStand оставляем как запасной вариант если потребуется
    }

    private static void updateStandPosition(ServerPlayer player) {
        // Резерв для будущего использования
    }

    private static void removeStandForPlayer(UUID playerUUID) {
        DOWNED_STANDS.remove(playerUUID);
    }

    // ── Визуальные индикаторы ────────────────────────────────────────────────

    private static void spawnDownedParticles(ServerPlayer downed) {
        // Частицы у ног — видны всем рядом
        net.minecraft.server.level.ServerLevel level =
                (net.minecraft.server.level.ServerLevel) downed.level();
        double x = downed.getX(), y = downed.getY(), z = downed.getZ();
        level.sendParticles(ParticleTypes.HEART, x, y + 0.5, z, 1, 0.3, 0.1, 0.3, 0);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, x, y + 0.15, z, 2, 0.2, 0.05, 0.2, 0);
    }

    /** Reconcile all viewers after player ticks, including self-revives and deaths. */
    public static void clearHudForNearby(ServerPlayer downed) {
        if (downed.getServer() != null) hudDirty = true;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer) hudDirty = true;
    }

    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        hudTargets = new DownedHudTargets();
        hudDirty = false;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = event.getServer();
        var players = server.getPlayerList();
        boolean refresh = hudDirty || DownedHudTargets.periodic(server.getTickCount());
        if (refresh) {
            hudDirty = false;
            DownedHudTargets next = new DownedHudTargets();
            for (ServerPlayer target : players.getPlayers()) {
                DownedData data = DownedCapability.get(target);
                if (data == null || data.getState() != DownedState.DOWNED || !target.isAlive()) continue;
                next.self(target.getUUID());
                for (ServerPlayer viewer : target.serverLevel().getEntitiesOfClass(ServerPlayer.class,
                        target.getBoundingBox().inflate(8))) {
                    if (viewer == target || !viewer.isAlive() || DownedCapability.isDowned(viewer)
                            || !areSameTeam(viewer, target)) continue;
                    next.ally(viewer.getUUID(), target.getUUID(), viewer.getUUID().equals(data.getReviverUUID()),
                            viewer.distanceToSqr(target));
                }
            }
            next.removedFrom(hudTargets, id -> {
                ServerPlayer viewer = players.getPlayer(id);
                if (viewer != null) ModNetworking.sendToPlayer(DownedHudPacket.clear(), viewer);
            });
            hudTargets = next;
        }

        // Only the active helper needs per-tick progress between regular updates.
        hudTargets.forEach(!refresh, (id, selected) -> {
            ServerPlayer viewer = players.getPlayer(id);
            ServerPlayer target = players.getPlayer(selected.id());
            if (viewer == null || target == null || viewer.level() != target.level()) return;
            DownedData data = DownedCapability.get(target);
            if (data == null || data.getState() != DownedState.DOWNED) return;
            boolean self = viewer == target;
            ModNetworking.sendToPlayer(new DownedHudPacket(
                    self ? DownedHudPacket.ROLE_SELF : DownedHudPacket.ROLE_ALLY,
                    target.getName().getString(), data.getDownedTimeoutTicks() - data.getDownedTicksElapsed(),
                    self || selected.assisting() ? data.getReviveProgress() : 0f,
                    data.getReviverUUID() != null), viewer);
        });
    }

    // ── Эффекты ───────────────────────────────────────────────────────────

    private static DownedPosePacket downedPose(ServerPlayer player) {
        DownedData data = DownedCapability.get(player);
        // Older saved knockdowns have no facing recorded.
        if (!Float.isFinite(data.getBodyYaw())) data.setBodyYaw(player.getYRot());
        return new DownedPosePacket(player.getId(), data.getBodyYaw());
    }

    private static void enterDownedPose(ServerPlayer player) {
        player.stopFallFlying();
        player.setForcedPose(Pose.SWIMMING);
        player.setPose(Pose.SWIMMING);
        ModNetworking.sendToTrackingPlayer(downedPose(player), player);
    }

    private static void applyDownedEffects(ServerPlayer player) {
        // Замедление 100% блокирует ходьбу
        player.addEffect(new MobEffectInstance(ModEffects.SLOWDOWN.get(), 40, 99, false, false));
        // JUMP_BOOST 128 (signed -128) — невозможность прыгнуть
        player.addEffect(new MobEffectInstance(MobEffects.JUMP, 40, 128, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 400, 0, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 255, false, false));
        player.setForcedPose(Pose.SWIMMING);
    }

    private static void removeDownedEffects(ServerPlayer player) {
        player.removeEffect(ModEffects.SLOWDOWN.get());
        player.removeEffect(MobEffects.JUMP);
        player.removeEffect(MobEffects.BLINDNESS);
        player.removeEffect(MobEffects.WEAKNESS);
        player.setForcedPose(null);
        player.setPose(Pose.STANDING);
        ModNetworking.sendToTrackingPlayer(new DownedPosePacket(player.getId(), Float.NaN), player);
    }

    private static void applyWeakenedEffects(ServerPlayer player) {
        // Слабость после подъёма убрана
    }

    private static void removeWeakenedEffects(ServerPlayer player) {
        player.removeEffect(MobEffects.WEAKNESS);
    }

    private static void restoreMaxHp(ServerPlayer player) {
        DownedData data = DownedCapability.get(player);
        AttributeInstance maxHp = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp == null) return;
        // Всегда восстанавливаем базовые 20 HP (ванильный дефолт)
        maxHp.setBaseValue(20.0);
        if (data != null) data.setOriginalMaxHp(-1);
    }

    // ── Утилиты ───────────────────────────────────────────────────────────

    private static boolean areSameTeam(Player a, Player b) {
        Team teamA = a.getTeam();
        Team teamB = b.getTeam();
        if (teamA == null || teamB == null) return false;
        return teamA.getName().equals(teamB.getName());
    }

    private static void broadcastMessage(ServerPlayer player, String text) {
        if (player.getServer() == null) return;
        player.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal(text), false);
    }

    private static void sendTeamMessage(ServerPlayer source, Team team, String text) {
        if (source.getServer() == null || team == null) return;

        Component message = Component.literal(text);
        for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
            Team playerTeam = player.getTeam();
            if (playerTeam != null && playerTeam.getName().equals(team.getName())) {
                player.sendSystemMessage(message);
            }
        }
    }

    private static void endGameForSurvivors(net.minecraft.server.MinecraftServer server, Team survivorTeam) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Team team = player.getTeam();
            if (team == null || !team.getName().equals(survivorTeam.getName())) {
                continue;
            }

            DownedData data = DownedCapability.get(player);
            if (data != null) {
                data.cancelRevive();
            }

            resetForMatch(player);
            player.setGameMode(GameType.SPECTATOR);
        }

        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput().withMaximumPermission(4),
                "function maniac:game/game_end"
        );
    }

    private static boolean hasReadySelfRevive(ServerPlayer player) {
        PlayerData data = PlayerDataManager.get(player);
        if (data == null) return false;

        PerkPhase phase = GameManager.getCurrentPhase();

        for (PerkInstance perkInstance : data.getSelectedPerks()) {
            Perk perk = perkInstance.getPerk();
            if (!"independence".equals(perk.getId())) continue;
            if (perkInstance.isOnCooldown()) continue;
            if (phase != null && !perk.isActiveInPhase(phase)) continue;
            if (!perk.hasMana(player)) continue;
            if (!perk.meetsActivationCondition(player)) continue;
            return true;
        }

        return false;
    }
}
