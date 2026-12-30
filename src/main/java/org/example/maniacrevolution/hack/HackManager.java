package org.example.maniacrevolution.hack;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.downed.DownedCapability;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.SyncHackDataPacket;
import org.example.maniacrevolution.perk.perks.maniac.GrieferPerk;
import org.example.maniacrevolution.perk.perks.survivor.EmergencyOverclockPerk;
import org.example.maniacrevolution.sbersprout.SberSproutManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер взломов.
 *
 * Хранит состояние каждого активного взлома.
 * Вызывается из тик-ивента (каждые 20 тиков = 1 раз в секунду).
 *
 * Ключ — пара (computerId, blockPos) чтобы компьютеры с одним id
 * на разных картах имели ОБЩИЙ прогресс (по id), но каждый блок
 * отдельно отслеживает кто его взламывает.
 */
public class HackManager {

    private static HackManager INSTANCE;
    private static volatile boolean initialized = false;

    /** Прогресс взлома по computerId: id -> очки */
    private final Map<Integer, Float> hackProgress = new ConcurrentHashMap<>();

    /** Сколько компьютеров с данным id уже взломано */
    private final Map<Integer, Boolean> hackedComputers = new ConcurrentHashMap<>();

    /** Суммарное количество взломанных компьютеров (все id) */
    private int totalHacked = 0;

    /**
     * Активные сессии взлома: pos -> сессия.
     * Один блок — одна сессия.
     */
    private final Map<BlockPos, HackSession> activeSessions = new ConcurrentHashMap<>();

    // IDs are shared within one match. Only the selected arena participates.
    private net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> arena;

    public void beginRound(ServerLevel level) {
        arena = level.dimension();
        resetAll(level.getServer());
    }

    public void endRound(MinecraftServer server) {
        if (arena == null) return;
        resetAll(server);
        arena = null;
    }

    boolean accepts(ServerLevel level) {
        return arena == null || arena.equals(level.dimension());
    }

    private HackManager() {}

    public static HackManager get() {
        if (INSTANCE == null) INSTANCE = new HackManager();
        return INSTANCE;
    }

    public static boolean isInitialized() {
        return initialized;
    }

    /** Вызывается при старте сервера — сбрасываем состояние */
    public static void reset() {
        INSTANCE = new HackManager();
        initialized = false;
    }

    // ── Публичное API ─────────────────────────────────────────────────────────

    public java.util.Map<BlockPos, HackSession> getActiveSessions() {
        return java.util.Collections.unmodifiableMap(activeSessions);
    }

    // Заблокированные компьютеры: computerId -> время разблокировки (мс)
    private final Map<Integer, Long> blockedComputers = new ConcurrentHashMap<>();

    /** Блокирует компьютер на durationSec секунд */
    public void blockComputer(int computerId, int durationSec, net.minecraft.server.MinecraftServer server) {
        float progress = getLiveProgress(computerId);
        blockedComputers.put(computerId, System.currentTimeMillis() + durationSec * 1000L);
        for (var entry : activeSessions.entrySet()) {
            HackSession session = entry.getValue();
            if (session.computerId != computerId) continue;
            session.cancel();
            activeSessions.remove(entry.getKey(), session);
        }
        hackProgress.put(computerId, progress);
        if (server != null) {
            updateComputerDisplays(server, computerId, progress, isHacked(computerId));
            syncProgress(server);
        }
        setBlockedFlag(computerId, true, server);
        // Запланируем снятие флага — через отдельный тик
    }

    /** Проверяет заблокирован ли компьютер */
    public boolean isBlocked(int computerId) {
        Long until = blockedComputers.get(computerId);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            blockedComputers.remove(computerId);
            return false;
        }
        return true;
    }

    /** Возвращает computerId с наибольшим прогрессом (не взломанный и не заблокированный) */
    public int getMostProgressedComputer() {
        int bestId = -1;
        float bestProgress = 0f;
        Set<Integer> candidates = new HashSet<>(hackProgress.keySet());
        for (HackSession session : activeSessions.values()) candidates.add(session.computerId);
        for (int id : candidates) {
            float progress = getLiveProgress(id);
            if (Boolean.TRUE.equals(hackedComputers.get(id))) continue;
            if (isBlocked(id)) continue;
            if (progress > bestProgress || progress > 0f && progress == bestProgress && id < bestId) {
                bestProgress = progress;
                bestId = id;
            }
        }
        return bestId;
    }

    private void setBlockedFlag(int computerId, boolean blocked, net.minecraft.server.MinecraftServer server) {
        if (server == null) return;
        for (ComputerBlockEntity be : ComputerBlockEntity.loaded(server)) {
            if (be.getComputerId() == computerId) be.setBlocked(blocked);
        }
    }

    /**
     * Откатывает прогресс конкретного компьютера по позиции на rollbackPercent.
     * Возвращает true если откат был применён.
     */
    public boolean rollbackComputer(ServerPlayer player, BlockPos pos, float rollbackPercent) {
        if (player.getServer() == null) return false;

        if (!accepts(player.serverLevel()) || !player.serverLevel().hasChunkAt(pos)
                || !(player.serverLevel().getBlockEntity(pos) instanceof ComputerBlockEntity be)) return false;

        int computerId = be.getComputerId();
        if (Boolean.TRUE.equals(hackedComputers.get(computerId))) return false;

        float current = hackProgress.getOrDefault(computerId, 0f);
        if (current <= 0f) return false;

        float rollback = HackConfig.HACK_POINTS_REQUIRED * rollbackPercent;
        float newProgress = Math.max(0f, current - rollback);
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, current);
        hackProgress.put(computerId, newProgress);

        for (HackSession session : activeSessions.values()) {
            if (session.computerId == computerId) {
                session.currentPoints = newProgress;
                break;
            }
        }

        be.setHackProgress(newProgress / HackConfig.HACK_POINTS_REQUIRED);
        be.setChanged();
        return true;
    }

    /** Adds progress without attributing it to a player's SberSprout contribution. */
    public boolean addColorCardProgress(ServerPlayer player, BlockPos pos, float addPercent) {
        if (player.getServer() == null || !accepts(player.serverLevel())
                || !(player.serverLevel().getBlockEntity(pos) instanceof ComputerBlockEntity computer)
                || isHacked(computer.getComputerId()) || isBlocked(computer.getComputerId())) {
            return false;
        }
        int computerId = computer.getComputerId();
        float current = getLiveProgress(computerId);
        float updated = Math.min(HackConfig.HACK_POINTS_REQUIRED,
                current + HackConfig.HACK_POINTS_REQUIRED * addPercent);
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, updated);
        hackProgress.put(computerId, updated);

        if (updated >= HackConfig.HACK_POINTS_REQUIRED) {
            stopSessionsForComputer(computerId, false);
            updateComputerDisplays(player.getServer(), computerId, updated, true);
            onComputerHacked(player.getServer(), computerId, pos);
        } else {
            for (HackSession session : activeSessions.values()) {
                if (session.computerId == computerId) session.currentPoints = updated;
            }
            updateComputerDisplays(player.getServer(), computerId, updated, false);
        }
        syncProgress(player.getServer());
        return true;
    }

    /** Stops every active repair session, then removes progress. */
    public boolean rollbackColorCardProgress(ServerPlayer player, BlockPos pos,
                                             float rollbackPercent) {
        if (player.getServer() == null || !accepts(player.serverLevel())
                || !(player.serverLevel().getBlockEntity(pos) instanceof ComputerBlockEntity computer)
                || isHacked(computer.getComputerId())) {
            return false;
        }
        int computerId = computer.getComputerId();
        float current = getLiveProgress(computerId);
        if (current <= 0.0F) return false;

        stopSessionsForComputer(computerId, true);
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, current);
        float updated = Math.max(0.0F,
                current - HackConfig.HACK_POINTS_REQUIRED * rollbackPercent);
        hackProgress.put(computerId, updated);
        updateComputerDisplays(player.getServer(), computerId, updated, false);
        syncProgress(player.getServer());
        return true;
    }

    private void stopSessionsForComputer(int computerId, boolean notifyInterrupted) {
        List<BlockPos> stopped = new ArrayList<>();
        for (Map.Entry<BlockPos, HackSession> entry : activeSessions.entrySet()) {
            if (entry.getValue().computerId != computerId) continue;
            entry.getValue().interruptExternally(notifyInterrupted);
            stopped.add(entry.getKey());
        }
        stopped.forEach(activeSessions::remove);
    }

    private void updateComputerDisplays(MinecraftServer server, int computerId,
                                        float points, boolean hacked) {
        for (ComputerBlockEntity computer : ComputerBlockEntity.loaded(server)) {
            if (computer.getComputerId() == computerId) {
                computer.setHackProgress(points / HackConfig.HACK_POINTS_REQUIRED);
                computer.setHacked(hacked);
                computer.setChanged();
            }
        }
    }

    /**
     * Откатывает компьютер по его computerId (не по позиции).
     */
    public boolean rollbackComputerById(ServerPlayer player, int computerId, float rollbackPercent) {
        if (Boolean.TRUE.equals(hackedComputers.get(computerId))) return false;

        float current = getLiveProgress(computerId);
        if (current <= 0f) return false;

        float rollback = HackConfig.HACK_POINTS_REQUIRED * rollbackPercent;
        float newProgress = Math.max(0f, current - rollback);
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, current);
        hackProgress.put(computerId, newProgress);

        // Обновляем активную сессию
        for (HackSession session : activeSessions.values()) {
            if (session.computerId == computerId) {
                session.currentPoints = newProgress;
            }
        }

        // Обновляем BlockEntity
        if (player.getServer() != null) {
            updateComputerDisplays(player.getServer(), computerId, newProgress, false);
            syncProgress(player.getServer());
        }
        return true;
    }

    /**
     * Откатывает ближайший к игроку компьютер на rollbackPercent.
     * Использует rollbackComputer() внутри.
     */
    public boolean rollbackNearestComputer(ServerPlayer player, float rollbackPercent) {
        BlockPos nearest = null;
        double nearestDist = Double.MAX_VALUE;

        for (BlockPos pos : ComputerBlockEntity.getTrackedPositionsSnapshot(player.serverLevel())) {
            double dist = player.blockPosition().distSqr(pos);
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = pos;
            }
        }

        if (nearest == null) return false;
        return rollbackComputer(player, nearest, rollbackPercent);
    }

    /**
     * Игрок кликнул по компьютеру в adventure-режиме.
     * Если сессии нет — создаём. Если уже взломан — ничего.
     */
    public void onPlayerActivate(ServerPlayer player, BlockPos pos, int computerId) {
        if (!accepts(player.serverLevel()) || DownedCapability.isDowned(player)) return;
        if (org.example.maniacrevolution.engineer.EngineerManager.busy(player)) return;
        if (org.example.maniacrevolution.techies.TechiesManager.placing(player)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("Сначала завершите установку мины"), true);
            return;
        }
        // Уже взломан?
        if (Boolean.TRUE.equals(hackedComputers.get(computerId))) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.literal("§aКомпьютер уже взломан!"), true);
            return;
        }

        if (isBlocked(computerId)) {
            player.displayClientMessage(
                    Component.literal("§cКомпьютер заблокирован!"), true);
            return;
        }

        // Уже идёт сессия на этом блоке?
        if (activeSessions.containsKey(pos)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.literal("§eВзлом уже активен!"), true);
            return;
        }

        float currentProgress = hackProgress.getOrDefault(computerId, 0f);
        HackSession session = new HackSession(player, pos, computerId, currentProgress);
        activeSessions.put(pos, session);


        player.displayClientMessage(
                net.minecraft.network.chat.Component.literal("§6Взлом начат..."), true);
    }

    public void onPlayerDowned(ServerPlayer player) {
        Map<Integer, Float> interruptedProgress = new HashMap<>();
        for (HackSession session : activeSessions.values()) {
            if (session.hacker == player) {
                session.cancel();
                interruptedProgress.merge(session.computerId, session.currentPoints, Math::max);
                activeSessions.remove(session.pos, session);
            } else {
                session.removeSupporter(player);
            }
        }
        if (interruptedProgress.isEmpty()) return;

        MinecraftServer server = player.getServer();
        hackProgress.putAll(interruptedProgress);
        for (int computerId : interruptedProgress.keySet()) {
            updateComputerDisplays(server, computerId, getLiveProgress(computerId), isHacked(computerId));
        }
        syncProgress(server);
    }

    /**
     * Тик менеджера. Вызывать раз в секунду (каждые 20 тиков).
     */
    public void tick(MinecraftServer server) {
        for (var entry : blockedComputers.entrySet()) {
            if (System.currentTimeMillis() >= entry.getValue()) {
                setBlockedFlag(entry.getKey(), false, server);
            }
        }
        blockedComputers.entrySet().removeIf(e -> System.currentTimeMillis() >= e.getValue());

        List<BlockPos> toRemove = new ArrayList<>();

        for (Map.Entry<BlockPos, HackSession> entry : activeSessions.entrySet()) {
            BlockPos pos = entry.getKey();
            HackSession session = entry.getValue();

            boolean alive = session.tick(server);
            if (!alive) {
                toRemove.add(pos);
                // Сохраняем прогресс
                hackProgress.put(session.computerId, session.currentPoints);
            }
        }

        toRemove.forEach(activeSessions::remove);
    }

    /**
     * Вызывается из HackSession когда компьютер взломан.
     */
    void onComputerHacked(MinecraftServer server, int computerId, BlockPos pos) {
        if (Boolean.TRUE.equals(hackedComputers.get(computerId))) return;
        hackedComputers.put(computerId, true);
        hackProgress.put(computerId, HackConfig.HACK_POINTS_REQUIRED);
        totalHacked++;

        // Грифер
        GrieferPerk.onComputerHacked(server);

        // Функция датапака после каждого взлома
        executeCommand(server, "function " + HackConfig.DATAPACK_FUNCTION_ON_HACK);


        // Синхронизируем HUD клиентам
        syncProgress(server);

        // Достигли цели?
        if (totalHacked >= HackConfig.COMPUTERS_NEEDED_FOR_WIN) {
            for (String cmd : HackConfig.WIN_COMMANDS) {
                executeCommand(server, cmd);
            }
        }
    }

    // ── Команды сброса ────────────────────────────────────────────────────────

    /** Сбросить ВСЕ компьютеры и прогресс */
    public void resetAll(MinecraftServer server) {
        activeSessions.values().forEach(s -> {
            sendStopQTE(s.hacker);
            SberSproutManager.onHackSessionEnded(s.getSessionId());
        });
        activeSessions.clear();
        hackProgress.clear();
        hackedComputers.clear();
        blockedComputers.clear();
        totalHacked = 0;
        initialized = true;
        ComputerBlockEntity.resetTrackedBlockEntities(server);
        syncProgress(server);
    }

    /** Сбросить конкретный computerId */
    public void resetById(MinecraftServer server, int computerId) {
        hackProgress.remove(computerId);
        hackedComputers.remove(computerId);
        blockedComputers.remove(computerId);

        // Останавливаем активные сессии с этим id
        List<BlockPos> toStop = new ArrayList<>();
        for (Map.Entry<BlockPos, HackSession> e : activeSessions.entrySet()) {
            if (e.getValue().computerId == computerId) {
                sendStopQTE(e.getValue().hacker);
                SberSproutManager.onHackSessionEnded(e.getValue().getSessionId());
                toStop.add(e.getKey());
            }
        }
        toStop.forEach(activeSessions::remove);

        // Пересчитываем totalHacked
        totalHacked = (int) hackedComputers.values().stream().filter(v -> v).count();
        initialized = true;
        if (server != null) syncProgress(server);
    }

    // ── Геттеры ───────────────────────────────────────────────────────────────

    public float getProgress(int computerId) {
        return hackProgress.getOrDefault(computerId, 0f);
    }

    /**
     * Актуальный прогресс с учётом ещё не завершённой сессии взлома.
     * Сохранённая карта обновляется после завершения/прерывания сессии, поэтому
     * информационным интерфейсам нужен отдельный живой снимок.
     */
    public float getLiveProgress(int computerId) {
        float activeProgress = 0f;
        boolean hasActiveSession = false;
        for (HackSession session : activeSessions.values()) {
            if (session.computerId == computerId) {
                activeProgress = hasActiveSession
                        ? Math.max(activeProgress, session.currentPoints)
                        : session.currentPoints;
                hasActiveSession = true;
            }
        }
        return hasActiveSession
                ? activeProgress
                : hackProgress.getOrDefault(computerId, 0f);
    }

    public boolean isHacked(int computerId) {
        return Boolean.TRUE.equals(hackedComputers.get(computerId));
    }

    public int getTotalHacked() { return totalHacked; }

    public boolean hasActiveSession(BlockPos pos) {
        return activeSessions.containsKey(pos);
    }

    public HackSession getSessionForParticipant(ServerPlayer player) {
        if (player == null) return null;
        for (HackSession session : activeSessions.values()) {
            if (session.hasParticipant(player)) return session;
        }
        return null;
    }

    public HackSession getSession(UUID sessionId) {
        if (sessionId == null) return null;
        for (HackSession session : activeSessions.values()) {
            if (sessionId.equals(session.getSessionId())) return session;
        }
        return null;
    }

    public HackSession getOrStartSessionForSprout(ServerPlayer player, BlockPos pos,
                                                   int computerId) {
        if (!accepts(player.serverLevel()) || DownedCapability.isDowned(player)) return null;
        HackSession session = activeSessions.get(pos);
        if (session == null) {
            onPlayerActivate(player, pos, computerId);
            session = activeSessions.get(pos);
        }
        if (session != null) session.ensureParticipant(player);
        return session;
    }

    public float addSproutProgress(ServerPlayer player, UUID sessionId,
                                   float requestedPoints) {
        HackSession session = getSession(sessionId);
        if (session == null || !(player.level() instanceof ServerLevel level) || session.origin != level) return 0.0F;
        return session.addSproutPoints(level, requestedPoints);
    }

    public float removeSproutProgress(ServerPlayer player, UUID sessionId,
                                      float requestedPoints) {
        HackSession session = getSession(sessionId);
        if (session == null || !(player.level() instanceof ServerLevel level) || session.origin != level) return 0.0F;
        return session.removeSproutPoints(level, requestedPoints);
    }

    /** Проверяет, является ли игрок хакером или текущим помощником в активной сессии. */
    public boolean isParticipatingInActiveHack(ServerPlayer player) {
        if (player == null) return false;
        for (HackSession session : activeSessions.values()) {
            if (session.hasQTEParticipant(player)) return true;
        }
        return false;
    }

    // ── Утилиты ───────────────────────────────────────────────────────────────

    private void executeCommand(MinecraftServer server, String cmd) {
        try {
            ServerLevel level = arena == null ? server.overworld() : server.getLevel(arena);
            if (level != null) server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withLevel(level), cmd);
        } catch (Exception e) {
            Maniacrev.LOGGER.warn("[HackManager] Command error: {} -> {}", cmd, e.getMessage());
        }
    }

    static void sendStartQTE(ServerPlayer player) {
        boolean hasPerk = hasQuickReflexesPerk(player);
        org.example.maniacrevolution.network.ModNetworking.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new org.example.maniacrevolution.network.packets.StartQTEPacket(0, hasPerk));
    }

    /**
     * Проверяет наличие перка "quick_reflexes" у игрока.
     * Использует PlayerDataManager + PlayerData.getSelectedPerks().
     */
    private static boolean hasQuickReflexesPerk(ServerPlayer player) {
        try {
            org.example.maniacrevolution.data.PlayerData data =
                    org.example.maniacrevolution.data.PlayerDataManager.get(player);
            if (data == null) return false;
            for (org.example.maniacrevolution.perk.PerkInstance inst : data.getSelectedPerks()) {
                if ("quick_reflexes".equals(inst.getPerk().getId())) return true;
            }
        } catch (Exception e) {
            Maniacrev.LOGGER.warn("[HackManager] hasQuickReflexesPerk error: {}", e.getMessage());
        }
        return false;
    }

    static void sendStopQTE(ServerPlayer player) {
        if (player == null) return;
        org.example.maniacrevolution.network.ModNetworking.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new org.example.maniacrevolution.network.packets.StopQTEPacket());
    }

    /**
     * Добавляет QTE_SUCCESS_BONUS к сессии где этот игрок является хакером.
     * Вызывается из QTEKeyPressPacket при успешном QTE.
     */
    public void applyQTEBonus(net.minecraft.server.level.ServerPlayer player, boolean critical) {
        for (HackSession session : activeSessions.values()) {
            if (session.hasQTEParticipant(player)) {
                boolean emergencyOverclock = EmergencyOverclockPerk.isActive(player);
                float bonus = emergencyOverclock
                        ? EmergencyOverclockPerk.getQteBonusPoints(critical)
                        : critical ? HackConfig.QTE_CRIT_BONUS : HackConfig.QTE_SUCCESS_BONUS;
                float before = session.currentPoints;
                session.currentPoints = Math.min(before + bonus,
                        HackConfig.HACK_POINTS_REQUIRED);
                float actualBonus = session.currentPoints - before;
                org.example.maniacrevolution.engineer.EngineerManager.onProgress(session.computerId, before,
                        session.currentPoints, java.util.Map.of(player, actualBonus));
                org.example.maniacrevolution.stats.StatsManager.count(player, "qte_hack_bonus_points", actualBonus);
                if (actualBonus > 0.0F) {
                    SberSproutManager.onContribution(player, session, actualBonus);
                }
                Maniacrev.LOGGER.debug("[HackManager] QTE {}{} bonus +{} for {} -> {}",
                        critical ? "CRIT" : "normal",
                        emergencyOverclock ? " emergency-overclock" : "",
                        bonus,
                        player.getName().getString(),
                        session.currentPoints);
                return;
            }
        }
    }

    /** Снимает абсолютное количество очков за провал перегруженного QTE. */
    public boolean applyQTEPenalty(ServerPlayer player, float penalty) {
        if (player == null || penalty <= 0.0F) return false;
        for (HackSession session : activeSessions.values()) {
            if (session.hasQTEParticipant(player)) {
                org.example.maniacrevolution.engineer.EngineerManager.observeProgress(session.computerId, session.currentPoints);
                session.currentPoints = Math.max(0.0F, session.currentPoints - penalty);
                Maniacrev.LOGGER.debug("[HackManager] QTE emergency-overclock penalty -{} for {} -> {}",
                        penalty,
                        player.getName().getString(),
                        session.currentPoints);
                return true;
            }
        }
        return false;
    }

    /** Совместимость */
    public void applyQTEBonus(net.minecraft.server.level.ServerPlayer player) {
        applyQTEBonus(player, false);
    }

    /** Синхронизирует прогресс и цель взлома при входе и изменениях в матче. */
    public void syncToPlayer(ServerPlayer player) {
        ModNetworking.sendToPlayer(new SyncHackDataPacket(totalHacked, HackConfig.COMPUTERS_NEEDED_FOR_WIN), player);
    }

    public void syncProgress(MinecraftServer server) {
        server.getPlayerList().getPlayers().forEach(this::syncToPlayer);
    }

    public void onSettingsChanged(MinecraftServer server) {
        ComputerBlockEntity.syncTrackedBlockEntities(server);
        int phase = org.example.maniacrevolution.game.GameManager.getPhaseValue();
        if ((phase == 1 || phase == 2) && totalHacked >= HackConfig.COMPUTERS_NEEDED_FOR_WIN) {
            for (String command : HackConfig.WIN_COMMANDS) executeCommand(server, command);
        }
        syncProgress(server);
    }
}
