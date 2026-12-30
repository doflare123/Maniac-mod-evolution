package org.example.maniacrevolution.game;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.colorroulette.ColorRouletteManager;
import org.example.maniacrevolution.data.PlayerData;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.necromancer.NecromancerResurrection;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.GameStatePacket;
import org.example.maniacrevolution.nightmare.NightmareConfig;
import org.example.maniacrevolution.perk.PerkPhase;
import org.example.maniacrevolution.stats.StatsManager;
import org.example.maniacrevolution.util.SelectiveGlowingEffect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public class GameManager {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static MinecraftServer server;

    // Таймер
    private static int maxGameTime = 10 * 60 * 20; // 10 минут в тиках
    private static int currentTime = 0;
    private static boolean timerRunning = false;
    private static boolean maniacGlowing = false;
    private static final Set<UUID> maniacPhaseGlowTargets = new HashSet<>();

    // Название scoreboard objective для фазы
    private static final String PHASE_OBJECTIVE = "phaseGame";

    // Константы
    private static final int GLOWING_THRESHOLD = 2400;
    private static final int GLOWING_DURATION = 2500;
    private static final String MANIAC_TEAM_NAME = "maniac";
    private static final String SURVIVORS_TEAM_NAME = "survivors";

    public static void init(MinecraftServer server) {
        GameManager.server = server;
        ensureObjectiveExists();
    }

    public static void resetToLobbyOnStartup() {
        // A restart ends the round. Match services and active sessions are in memory.
        Scoreboard scoreboard = server.getScoreboard();
        scoreboard.getOrCreatePlayerScore("game", scoreboard.getObjective(PHASE_OBJECTIVE)).setScore(0);
        currentTime = 0;
        timerRunning = false;
    }

    public static void shutdown() {
        server = null;
        timerRunning = false;
        currentTime = 0;
        maxGameTime = 10 * 60 * 20;
        maniacGlowing = false;
        maniacPhaseGlowTargets.clear();
    }

    private static void ensureObjectiveExists() {
        if (server == null) return;
        Scoreboard scoreboard = server.getScoreboard();
        if (scoreboard.getObjective(PHASE_OBJECTIVE) == null) {
            scoreboard.addObjective(PHASE_OBJECTIVE, ObjectiveCriteria.DUMMY,
                    Component.literal("Game Phase"), ObjectiveCriteria.RenderType.INTEGER);
        }
    }

    // === Фазы игры ===

    public static int getPhaseValue() {
        if (server == null) return 0;
        Scoreboard scoreboard = server.getScoreboard();
        Objective obj = scoreboard.getObjective(PHASE_OBJECTIVE);
        if (obj == null) return 0;

        Score score = scoreboard.getOrCreatePlayerScore("game", obj);
        return score.getScore();
    }

    public static void setPhase(int phase) {
        if (server == null) return;

        int oldPhase = getPhaseValue();
        if (oldPhase == phase) return;

        // Проверка правил перехода фаз
        if (phase == 2 && oldPhase != 1) {
            Maniacrev.LOGGER.warn("Cannot set phase to 2 (midgame) from phase {}", oldPhase);
            return;
        }

        if (phase == 0 && oldPhase != 0) StatsManager.onGameStopped(server);

        Scoreboard scoreboard = server.getScoreboard();
        ensureObjectiveExists();
        Objective obj = scoreboard.getObjective(PHASE_OBJECTIVE);
        Score score = scoreboard.getOrCreatePlayerScore("game", obj);
        score.setScore(phase);

        if (phase == 0) {
            org.example.maniacrevolution.hack.HackManager.get().endRound(server);
            ColorRouletteManager.clearLobbyState(server);
            PlayerDataManager.endRound(server);
        }

        // Оповещаем всех игроков
        if (phase != 3) {
            clearManiacPhaseGlowing();
            maniacGlowing = false;
        }

        PerkPhase newPhase = PerkPhase.fromScoreboardValue(phase);
        if (newPhase != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                player.playNotifySound(Maniacrev.PHASE_CHANGE_SOUND.get(), SoundSource.MASTER, 0.5f, 1.0f);

                PlayerData data = PlayerDataManager.get(player);
                data.onPhaseChange(player, newPhase);
            }
        } else {
            NecromancerResurrection.clearPending(server);
        }

        syncGameState();
        Maniacrev.LOGGER.info("Game phase changed from {} to {}", oldPhase, phase);
    }

    public static PerkPhase getCurrentPhase() {
        return PerkPhase.fromScoreboardValue(getPhaseValue());
    }

    // === Таймер ===

    public static void startTimer() {
        // Resume a configured or paused timer instead of discarding its value.
        // A timer with no time left starts a fresh countdown from the configured maximum.
        if (currentTime <= 0) {
            currentTime = maxGameTime;
        }
        timerRunning = true;
        maniacGlowing = false;
        clearManiacPhaseGlowing();
        syncGameState();
        LOGGER.info("Timer started: {} seconds", currentTime / 20);
    }

    public static void stopTimer() {
        timerRunning = false;
        syncGameState();
    }

    public static void setMaxTime(int seconds) {
        maxGameTime = seconds * 20;
        LOGGER.info("Max game time set to {} seconds", seconds);
    }

    public static void applyConfiguredDuration(int seconds) {
        boolean durationChanged = getMaxTimeSeconds() != seconds;
        setMaxTime(seconds);
        if (durationChanged || !timerRunning) setTime(seconds);
        else syncGameState();
    }

    public static void startNewRoundTimer(int seconds) {
        setMaxTime(seconds);
        setTime(seconds);
        startTimer();
    }

    public static void addTime(int seconds) {
        currentTime += seconds * 20;
        if (currentTime < 0) currentTime = 0;
        syncGameState();
    }

    public static void setTime(int seconds) {
        currentTime = seconds * 20;
        syncGameState();
    }

    public static int getCurrentTimeSeconds() {
        return currentTime / 20;
    }

    public static int getMaxTimeSeconds() {
        return maxGameTime / 20;
    }

    public static boolean isTimerRunning() {
        return timerRunning;
    }

    // === Команды игры ===

    public static void startGame(CommandSourceStack source) {
        if (server == null) return;
        if (!org.example.maniacrevolution.character.UniqueManiacSelection.validateMatch(server)) return;
        NecromancerResurrection.clearPending(server);
        org.example.maniacrevolution.techies.TechiesManager.resetMatch(server);
        org.example.maniacrevolution.engineer.EngineerManager.resetMatch(server);

        org.example.maniacrevolution.hack.HackManager.get().beginRound(source.getLevel());

        // A new match always starts from the saved menu settings, even if a
        // datapack or a previous round left a paused countdown behind.
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            org.example.maniacrevolution.downed.DownedEventHandler.resetForMatch(player);
        }
        org.example.maniacrevolution.command.ApplySettingsCommand.applySettings(server, true, false);
        setPhase(1);
        startNewRoundTimer(org.example.maniacrevolution.settings.GameSettings.get(server).getGameTime() * 60);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerData data = PlayerDataManager.get(player);
            data.onGameStart(player);
        }
        org.example.maniacrevolution.command.HpBoostCommand.applyHpBoost(server);
        giveAwakeningNeedles();
        StatsManager.onGameStarted(server);

        source.sendSuccess(() -> Component.literal("§aИгра началась!"), true);
        Maniacrev.LOGGER.info("Game started by {}", source.getTextName());
    }

    private static void giveAwakeningNeedles() {
        if (server == null) return;

        List<ServerPlayer> survivors = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isActiveSurvivor(player)) {
                removeAwakeningNeedles(player);
                survivors.add(player);
            }
        }

        if (survivors.isEmpty()) {
            Maniacrev.LOGGER.info("No active survivors found for awakening needle distribution");
            return;
        }

        if (!hasActiveKeeperManiac(server)) {
            Maniacrev.LOGGER.info("No active Keeper of Nightmares found, skipped awakening needle distribution");
            return;
        }

        Collections.shuffle(survivors);
        int needlesToGive = (survivors.size() + 2) / 3;
        for (int i = 0; i < needlesToGive; i++) {
            ServerPlayer player = survivors.get(i);
            ItemStack needle = new ItemStack(ModItems.AWAKENING_NEEDLE.get());
            if (!player.getInventory().add(needle)) {
                player.drop(needle, false);
            }
            player.displayClientMessage(Component.literal("§bВы получили иглу пробуждения"), true);
        }

        Maniacrev.LOGGER.info("Distributed {} awakening needle(s) among {} active survivor(s)",
                needlesToGive, survivors.size());
    }

    private static boolean isActiveSurvivor(ServerPlayer player) {
        PlayerTeam team = (PlayerTeam) player.getTeam();
        if (team == null || !SURVIVORS_TEAM_NAME.equalsIgnoreCase(team.getName())) {
            return false;
        }

        GameType mode = player.gameMode.getGameModeForPlayer();
        return mode == GameType.ADVENTURE || mode == GameType.SURVIVAL;
    }

    public static boolean hasActiveKeeperManiac(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!isInManiacTeam(player)) {
                continue;
            }

            GameType mode = player.gameMode.getGameModeForPlayer();
            if (mode != GameType.ADVENTURE && mode != GameType.SURVIVAL) {
                continue;
            }

            if (PlayerDataManager.isSelectedClass(player, CharacterType.MANIAC, NightmareConfig.KEEPER_CLASS_ID)) {
                return true;
            }
        }
        return false;
    }

    private static void removeAwakeningNeedles(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(ModItems.AWAKENING_NEEDLE.get())) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
            }
        }
    }

    public static void stopGame(CommandSourceStack source) {
        if (server != null) StatsManager.onGameStopped(server);
        org.example.maniacrevolution.techies.TechiesManager.resetMatch(source.getServer());
        org.example.maniacrevolution.engineer.EngineerManager.resetMatch(source.getServer());
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                org.example.maniacrevolution.downed.DownedEventHandler.resetForMatch(player);
            }
        }
        setPhase(0);
        currentTime = 0;
        stopTimer();
        maniacGlowing = false;
        clearManiacPhaseGlowing();
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PlayerData data = PlayerDataManager.get(player);
                data.clearPerks(player);
            }
        }

        source.sendSuccess(() -> Component.literal("§cИгра остановлена!"), true);
    }

    // === Тик ===

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!timerRunning || server == null) return;

        currentTime--;

        // Проверка на половину времени -> переход в мидгейм
        if (currentTime == maxGameTime / 2 && getPhaseValue() == 1) {
            setPhase(2);
            server.getPlayerList().broadcastSystemMessage(
                    Component.literal("§6Начинается мидгейм!"), false
            );
        }

        // Phase 3 outline for maniacs. Packet-based, not saved as a player effect.
        if (currentTime <= GLOWING_THRESHOLD && getPhaseValue() == 3 && !maniacGlowing) {
            applyManiacPhaseGlowing();
            maniacGlowing = true;

            Maniacrev.LOGGER.info("Applied phase outline to maniacs (time remaining: {} seconds)", currentTime / 20);
        }

        if (currentTime <= 0) {
            currentTime = 0;
            timerRunning = false;
            maniacGlowing = false;
            clearManiacPhaseGlowing();

            server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(),
                    "function maniac:game/time_end"
            );

            Maniacrev.LOGGER.info("Timer ended, called maniac:game/time_end");
        }

        // Синхронизируем каждую секунду
        if (currentTime % 20 == 0) {
            syncGameState();
        }
    }

    // === Phase outline ===

    private static void applyManiacPhaseGlowing() {
        if (server == null) return;

        int glowingCount = 0;
        List<ServerPlayer> viewers = server.getPlayerList().getPlayers();

        for (ServerPlayer player : viewers) {
            if (isInManiacTeam(player)) {
                SelectiveGlowingEffect.addGlowing(player, viewers, GLOWING_DURATION);
                maniacPhaseGlowTargets.add(player.getUUID());
                glowingCount++;
            }
        }

        Maniacrev.LOGGER.info("Applied phase outline to {} maniac(s)", glowingCount);
    }

    private static void clearManiacPhaseGlowing() {
        if (server == null || maniacPhaseGlowTargets.isEmpty()) return;

        for (UUID playerId : new HashSet<>(maniacPhaseGlowTargets)) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null) {
                SelectiveGlowingEffect.removeAllGlowing(player);
            }
        }
        maniacPhaseGlowTargets.clear();
    }

    private static boolean isInManiacTeam(ServerPlayer player) {
        PlayerTeam team = (PlayerTeam) player.getTeam();
        return team != null && MANIAC_TEAM_NAME.equalsIgnoreCase(team.getName());
    }

    // === Синхронизация ===

    public static void syncGameState() {
        if (server == null) return;

        ModNetworking.CHANNEL.send(PacketDistributor.ALL.noArg(), statePacket());
    }

    public static void syncToPlayer(ServerPlayer player) {
        ModNetworking.sendToPlayer(statePacket(), player);
    }

    private static GameStatePacket statePacket() {
        return new GameStatePacket(getPhaseValue(), currentTime, maxGameTime, timerRunning);
    }
}
