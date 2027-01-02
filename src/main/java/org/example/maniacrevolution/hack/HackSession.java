package org.example.maniacrevolution.hack;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.example.maniacrevolution.character.survivor.ScientistClass;
import org.example.maniacrevolution.downed.DownedCapability;
import org.example.maniacrevolution.perk.perks.survivor.AltruistExePerk;
import org.example.maniacrevolution.perk.perks.survivor.DutchHelmPerk;
import org.example.maniacrevolution.perk.perks.survivor.IdealychPerk;
import org.example.maniacrevolution.perk.perks.survivor.EmergencyOverclockPerk;
import org.example.maniacrevolution.dodepovich.DodepovichCasinoManager;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.ClientParticleEffectPacket;
import org.example.maniacrevolution.sbersprout.SberSproutManager;

import java.util.*;


/**
 * Одна активная сессия взлома.
 * Создаётся когда игрок кликает по компьютеру.
 * Уничтожается когда взлом завершён, прерван, или хакер вышел из радиуса.
 */
public class HackSession {

    final ServerPlayer hacker;
    final ServerLevel origin;
    final BlockPos pos;
    final int computerId;
    float currentPoints;

    /** Тик-счётчик для QTE (в тиках, не в секундах) */
    private int ticksSinceLastQTE = 0;
    private int nextQTEIntervalTicks;

    private boolean finished = false;
    private final UUID sessionId = UUID.randomUUID();

    private static final Random RANDOM = new Random();
    private static final String SURVIVORS_TEAM = "survivors";

    HackSession(ServerPlayer hacker, BlockPos pos, int computerId, float startPoints) {
        this.hacker = hacker;
        this.origin = hacker.serverLevel();
        this.pos = pos;
        this.computerId = computerId;
        this.currentPoints = startPoints;
        this.nextQTEIntervalTicks = randomQTEInterval();
        this.currentQTEPlayers.add(hacker); // ← хакер всегда в списке
        org.example.maniacrevolution.stats.StatsManager.count(hacker, "hack_sessions_started", 1);
        SberSproutManager.onParticipantJoined(hacker, this);
    }

    /** Публичный геттер участников сессии (хакер + саппортеры) */
    public List<ServerPlayer> getAllParticipants() {
        List<ServerPlayer> result = new ArrayList<>();
        result.add(hacker);
        if (hacker.serverLevel() == origin) result.addAll(getSupporters(origin));
        return result;
    }

    public BlockPos getPos() { return pos; }
    public ServerPlayer getHacker() { return hacker; }

    /**
     * Тик сессии. Вызывается раз в секунду (20 тиков) из HackManager.tick().
     * Возвращает false если сессию нужно удалить.
     */
    boolean tick(MinecraftServer server) {
        if (finished) return false;

        ServerLevel level = (ServerLevel) hacker.level();

        if (level != origin || !level.hasChunkAt(pos) || !hacker.isAlive() || hacker.hasDisconnected() || DownedCapability.isDowned(hacker)) {
            cancel();
            return false;
        }

        double hackerDist = hacker.position().distanceTo(
                new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
        if (hackerDist > HackConfig.HACKER_RADIUS) {
            hacker.displayClientMessage(
                    net.minecraft.network.chat.Component.literal("§cВзлом прерван: покинул зону!"), true);
            cancel();
            return false;
        }

        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.STONE_BUTTON_CLICK_ON,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.18F, 1.6F);
        List<ServerPlayer> supporters = getSupporters(level);

        // Новые саппортеры — сразу даём им QTE
        for (ServerPlayer sp : supporters) {
            if (!currentQTEPlayers.contains(sp)) {
                HackManager.sendStartQTE(sp);
                currentQTEPlayers.add(sp);
                SberSproutManager.onParticipantJoined(sp, this);
            }
        }

        // Саппортеры вышедшие из зоны — останавливаем QTE
        for (ServerPlayer sp : List.copyOf(currentQTEPlayers)) {
            if (sp != hacker && !supporters.contains(sp)) removeSupporter(sp);
        }

        Map<ServerPlayer, Float> contributions = calcPoints(supporters);
        float requestedPoints = 0.0F;
        for (float contribution : contributions.values()) {
            requestedPoints += contribution;
        }
        float actualPoints = Math.min(requestedPoints,
                Math.max(0.0F, HackConfig.HACK_POINTS_REQUIRED - currentPoints));
        float contributionScale = requestedPoints <= 0.0F
                ? 0.0F
                : actualPoints / requestedPoints;
        currentPoints += actualPoints;

        Map<ServerPlayer, Float> actualContributions = new LinkedHashMap<>();
        contributions.forEach((player, points) -> actualContributions.put(player, points * contributionScale));
        org.example.maniacrevolution.engineer.EngineerManager.onProgress(computerId,
                currentPoints - actualPoints, currentPoints, actualContributions);

        for (Map.Entry<ServerPlayer, Float> entry : contributions.entrySet()) {
            float actualContribution = entry.getValue() * contributionScale;
            if (actualContribution > 0.0F) {
                org.example.maniacrevolution.stats.StatsManager.count(entry.getKey(), "hack_points_contributed", actualContribution);
                org.example.maniacrevolution.stats.StatsManager.count(entry.getKey(), entry.getKey() == hacker ? "hacking_seconds" : "hack_support_seconds", 1);
                SberSproutManager.onContribution(entry.getKey(), this, actualContribution);
            }
        }

        updateBlockDisplay(level);

        ticksSinceLastQTE += 20;
        nextQTEIntervalTicks = Math.max(HackConfig.QTE_INTERVAL_MIN_SECONDS * 20,
                Math.min(HackConfig.QTE_INTERVAL_MAX_SECONDS * 20, nextQTEIntervalTicks));
        spawnRadiusParticles(level);

        // Периодический триггер QTE — переотправляем всем кто уже в списке
        if (ticksSinceLastQTE >= nextQTEIntervalTicks) {
            ticksSinceLastQTE = 0;
            nextQTEIntervalTicks = randomQTEInterval();
            triggerQTE(); // теперь без аргументов
        }

        if (currentPoints >= HackConfig.HACK_POINTS_REQUIRED) {
            onHackComplete(server, level);
            return false;
        }

        return true;
    }

    // ── Подсчёт очков ─────────────────────────────────────────────────────────

    private Map<ServerPlayer, Float> calcPoints(List<ServerPlayer> supporters) {
        Map<ServerPlayer, Float> contributions = new LinkedHashMap<>();
        int count = 0;

        // Все участники = хакер + саппортеры
        List<ServerPlayer> allParticipants = new ArrayList<>(supporters);
        allParticipants.add(0, hacker);

        // Находим ПЕРВОГО владельца DutchHelmPerk среди участников
        ServerPlayer dutchOwner = null;
        for (ServerPlayer sp : allParticipants) {
            if (DutchHelmPerk.hasThisPerk(sp)) {
                dutchOwner = sp;
                break;
            }
        }

        for (ServerPlayer sp : allParticipants) {
            if (sp != hacker && count >= HackConfig.MAX_BONUS_PLAYERS) break;

            // Аварийный разгон заменяет обычный вклад владельца ставкой на QTE.
            if (EmergencyOverclockPerk.isActive(sp)) {
                if (sp != hacker) count++;
                continue;
            }

            float points = HackConfig.POINTS_PER_PLAYER_PER_SECOND;
            if (isScientist(sp)) {
                points *= ScientistClass.HACK_SPEED_MULTIPLIER;
            }

            // Голландский Штурвал — только у одного владельца, считает всех кроме себя
            if (sp == dutchOwner) {
                int others = allParticipants.size() - 1;
                points *= (1f + others * DutchHelmPerk.BONUS_PER_PLAYER);
            }

            // Альтруист.exe
            if (AltruistExePerk.hasActiveBonus(sp)) {
                points *= (1f + AltruistExePerk.HACK_BONUS);
            }

            // Идеалыч
            points *= IdealychPerk.getHackMultiplier(sp);

            if (DodepovichCasinoManager.hasActiveJackpot(sp)) {
                points *= 1.3f;
            }

            contributions.put(sp, points);
            if (sp != hacker) count++;
        }

        return contributions;
    }

    /** Игроки в радиусе поддержки (team survivors, adventure, кроме самого хакера) */
    private List<ServerPlayer> getSupporters(ServerLevel level) {
        Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        List<ServerPlayer> result = new ArrayList<>();
        double r2 = HackConfig.SUPPORT_RADIUS * HackConfig.SUPPORT_RADIUS;
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (p == hacker) continue;
            if (DownedCapability.isDowned(p)) continue;
            if (org.example.maniacrevolution.techies.TechiesManager.placing(p)) continue;
            if (org.example.maniacrevolution.engineer.EngineerManager.busy(p)) continue;
            if (p.level() != level) continue;
            if (!isSurvivorAdventure(p)) continue;
            if (p.position().distanceToSqr(center) <= r2) result.add(p);
        }
        return result;
    }

    private static boolean isSurvivorAdventure(ServerPlayer p) {
        if (p.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) return false;
        var team = p.getTeam();
        return team != null && SURVIVORS_TEAM.equalsIgnoreCase(team.getName());
    }

    private static boolean isScientist(ServerPlayer p) {
        var sb = p.getServer().getScoreboard();
        var obj = sb.getObjective(HackConfig.SURVIVOR_CLASS_OBJECTIVE);
        if (obj == null) return false;
        return sb.getOrCreatePlayerScore(p.getScoreboardName(), obj)
                .getScore() == ScientistClass.SCOREBOARD_ID;
    }

    // ── QTE ───────────────────────────────────────────────────────────────────

    private final List<ServerPlayer> currentQTEPlayers = new ArrayList<>();

    boolean hasQTEParticipant(ServerPlayer player) {
        if (DownedCapability.isDowned(player)) return false;
        for (ServerPlayer sp : currentQTEPlayers) {
            if (sp.getUUID().equals(player.getUUID())) return true;
        }
        return false;
    }

    private void triggerQTE() {
        for (ServerPlayer sp : currentQTEPlayers) {
            HackManager.sendStartQTE(sp);
        }
    }

    private static int randomQTEInterval() {
        int min = HackConfig.QTE_INTERVAL_MIN_SECONDS * 20;
        int max = HackConfig.QTE_INTERVAL_MAX_SECONDS * 20;
        return min + RANDOM.nextInt(max - min + 1);
    }

    // ── Партиклы ──────────────────────────────────────────────────────────────

    private void spawnRadiusParticles(ServerLevel level) {
        Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
        ClientParticleEffectPacket packet = ClientParticleEffectPacket.hackRadius(
                center, (float) HackConfig.SUPPORT_RADIUS, (float) HackConfig.HACKER_RADIUS);
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(center) <= 64.0 * 64.0) {
                ModNetworking.sendToPlayer(packet, viewer);
            }
        }
    }

    // ── Завершение ────────────────────────────────────────────────────────────

    private void stopAllQTE() {
        HackManager.sendStopQTE(hacker);
        for (ServerPlayer sp : currentQTEPlayers) {
            if (sp != hacker) HackManager.sendStopQTE(sp);
        }
        currentQTEPlayers.clear();
    }

    private void onHackComplete(MinecraftServer server, ServerLevel level) {
        org.example.maniacrevolution.stats.StatsManager.count(hacker, "computers_completed_as_hacker", 1);
        org.example.maniacrevolution.stats.StatsManager.event("computer_completed", hacker, null, Map.of("computerId", computerId));
        finished = true;
        IdealychPerk.resetStacks(hacker);
        currentPoints = HackConfig.HACK_POINTS_REQUIRED;
        updateBlockDisplay(level);

        stopAllQTE(); // ← вместо одиночного sendStopQTE(hacker)
        SberSproutManager.onHackSessionEnded(sessionId);

        hacker.displayClientMessage(
                net.minecraft.network.chat.Component.literal("§a✔ Компьютер взломан!"), true);

        HackManager.get().onComputerHacked(server, computerId, pos);
    }

    void cancel() {
        org.example.maniacrevolution.stats.StatsManager.count(hacker, "hack_sessions_interrupted", 1);
        finished = true;
        IdealychPerk.resetStacks(hacker);
        stopAllQTE(); // ← вместо одиночного sendStopQTE(hacker)
        SberSproutManager.onHackSessionEnded(sessionId);
        hacker.displayClientMessage(
                net.minecraft.network.chat.Component.literal("§cВзлом прерван."), true);
    }

    /** Обновляем BlockEntity для рендеринга прогресса */
    private void updateBlockDisplay(ServerLevel level) {
        if (level.getBlockEntity(pos) instanceof ComputerBlockEntity be) {
            be.setHackProgress(currentPoints / HackConfig.HACK_POINTS_REQUIRED);
            be.setHacked(currentPoints >= HackConfig.HACK_POINTS_REQUIRED);
            be.setChanged();
        }
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public int getComputerId() {
        return computerId;
    }

    public float getCurrentPoints() {
        return currentPoints;
    }

    public boolean isFinished() {
        return finished;
    }

    public boolean hasParticipant(ServerPlayer player) {
        return hasQTEParticipant(player);
    }

    public void ensureParticipant(ServerPlayer player) {
        if (DownedCapability.isDowned(player) || hasQTEParticipant(player)) return;
        currentQTEPlayers.add(player);
        HackManager.sendStartQTE(player);
        SberSproutManager.onParticipantJoined(player, this);
    }

    void removeSupporter(ServerPlayer player) {
        if (currentQTEPlayers.remove(player)) {
            HackManager.sendStopQTE(player);
            SberSproutManager.onParticipantLeft(player, sessionId);
        }
    }

    float addSproutPoints(ServerLevel level, float requestedPoints) {
        if (finished || requestedPoints <= 0.0F) return 0.0F;
        float actual = Math.min(requestedPoints,
                Math.max(0.0F, HackConfig.HACK_POINTS_REQUIRED - currentPoints));
        currentPoints += actual;
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, currentPoints);
        updateBlockDisplay(level);
        return actual;
    }

    float removeSproutPoints(ServerLevel level, float requestedPoints) {
        if (finished || requestedPoints <= 0.0F) return 0.0F;
        float actual = Math.min(requestedPoints, Math.max(0.0F, currentPoints));
        org.example.maniacrevolution.engineer.EngineerManager.observeProgress(computerId, currentPoints);
        currentPoints -= actual;
        updateBlockDisplay(level);
        return actual;
    }

    void interruptExternally(boolean notifyHacker) {
        if (finished) return;
        finished = true;
        IdealychPerk.resetStacks(hacker);
        stopAllQTE();
        SberSproutManager.onHackSessionEnded(sessionId);
        if (notifyHacker) {
            hacker.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.maniacrev.color_roulette.repair_interrupted"), true);
        }
    }
}
