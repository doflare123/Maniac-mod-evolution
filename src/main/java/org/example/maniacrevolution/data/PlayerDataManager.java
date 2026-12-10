package org.example.maniacrevolution.data;

import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.character.UniqueManiacSelection;
import org.example.maniacrevolution.game.GameManager;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.SyncPlayerClassPacket;
import org.example.maniacrevolution.network.packets.SyncRemotePlayerClassPacket;
import org.example.maniacrevolution.network.packets.SyncPlayerDataPacket;
import org.example.maniacrevolution.perk.PerkPhase;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerDataManager {
    private static final Map<UUID, PlayerData> PLAYER_DATA = new ConcurrentHashMap<>();
    private static MinecraftServer server;
    private static final Map<UUID, SyncPlayerDataPacket> LAST_SYNC = new HashMap<>();
    private static final Map<UUID, SelectedClasses> LAST_CLASSES = new HashMap<>();
    private static final int SAVE_INTERVAL = 20 * 60;
    // The server thread owns the live data. The I/O worker receives a detached NBT snapshot.
    private static final Set<UUID> dirtyProfiles = new HashSet<>();
    private static CompoundTag snapshot;
    private static CompletableFuture<Boolean> saveTask;
    private static boolean saveRequested;

    // ФИКС: Счётчик для периодической синхронизации кулдаунов
    private static int syncTickCounter = 0;
    private static final int SYNC_INTERVAL = 10; // Каждые 10 тиков (0.5 сек)

    public static PlayerData getOrCreate(UUID uuid) {
        return PLAYER_DATA.computeIfAbsent(uuid, id -> {
            PlayerData data = new PlayerData(id);
            data.trackChanges(dirtyProfiles::add);
            dirtyProfiles.add(id);
            return data;
        });
    }

    public static PlayerData get(ServerPlayer player) {
        return getOrCreate(player.getUUID());
    }

    public static void syncToClient(ServerPlayer player) {
        PlayerData data = get(player);
        sendSnapshot(player, new SyncPlayerDataPacket(data));
    }

    private static void sendSnapshot(ServerPlayer player, SyncPlayerDataPacket snapshot) {
        ModNetworking.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                snapshot
        );
        LAST_SYNC.put(player.getUUID(), snapshot);
    }

    public static void syncClassToClient(ServerPlayer player) {
        syncClasses(player, true);
    }

    private record SelectedClasses(int survivor, int maniac) {}

    private static void syncClasses(ServerPlayer player, boolean force) {
        SelectedClasses current = new SelectedClasses(getSelectedClass(player, CharacterType.SURVIVOR),
                getSelectedClass(player, CharacterType.MANIAC));
        SelectedClasses previous = LAST_CLASSES.put(player.getUUID(), current);
        if (force || previous == null || previous.survivor() != current.survivor()) {
            ModNetworking.sendToPlayer(new SyncPlayerClassPacket(CharacterType.SURVIVOR, current.survivor()), player);
        }
        if (force || previous == null || previous.maniac() != current.maniac()) {
            ModNetworking.sendToPlayer(new SyncPlayerClassPacket(CharacterType.MANIAC, current.maniac()), player);
        }
        if (previous == null || previous.maniac() != current.maniac()) {
            ModNetworking.sendToAllPlayers(new SyncRemotePlayerClassPacket(player.getUUID(), current.maniac()));
        }
    }

    public static boolean setSelectedClass(ServerPlayer player, CharacterType type, int classId) {
        if (type == CharacterType.MANIAC && !UniqueManiacSelection.allow(player, classId)) return false;
        writeClassScore(player, type, classId);
        syncClassToClient(player);
        return true;
    }

    private static void writeClassScore(ServerPlayer player, CharacterType type, int classId) {
        Scoreboard scoreboard = player.getScoreboard();
        String objectiveName = type.getScoreboardName();
        Objective objective = scoreboard.getObjective(objectiveName);
        if (objective == null) {
            objective = scoreboard.addObjective(objectiveName, ObjectiveCriteria.DUMMY,
                    Component.literal(objectiveName), ObjectiveCriteria.RenderType.INTEGER);
        }
        scoreboard.getOrCreatePlayerScore(player.getScoreboardName(), objective).setScore(classId);
    }

    public static void clearSelectedClasses(ServerPlayer player) {
        Scoreboard scoreboard = player.getScoreboard();
        String name = player.getScoreboardName();
        for (CharacterType type : CharacterType.values()) {
            Objective objective = scoreboard.getObjective(type.getScoreboardName());
            if (objective != null && scoreboard.hasPlayerScore(name, objective)) {
                scoreboard.resetPlayerScore(name, objective);
            }
        }
        syncClassToClient(player);
    }

    public static int getSelectedClass(ServerPlayer player, CharacterType type) {
        Scoreboard scoreboard = player.getScoreboard();
        Objective objective = scoreboard.getObjective(type.getScoreboardName());
        String name = player.getScoreboardName();
        if (objective == null || !scoreboard.hasPlayerScore(name, objective)) return -1;
        int score = scoreboard.getOrCreatePlayerScore(name, objective).getScore();
        return score > 0 ? score : -1;
    }

    public static boolean isSelectedClass(ServerPlayer player, CharacterType type, int classId) {
        return getSelectedClass(player, type) == classId;
    }

    public static void syncToAll() {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            syncToClient(player);
            syncClassToClient(player);
        }
    }

    public static void endRound(MinecraftServer server) {
        PLAYER_DATA.forEach((uuid, data) -> data.endRound(server.getPlayerList().getPlayer(uuid)));
    }

    private static void syncAllPlayerClassesTo(ServerPlayer receiver) {
        if (server == null) return;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player == receiver) continue;
            ModNetworking.sendToPlayer(new SyncRemotePlayerClassPacket(
                    player.getUUID(),
                    getSelectedClass(player, CharacterType.MANIAC)
            ), receiver);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PlayerData data = getOrCreate(player.getUUID());
            data.trimPerksToLimit(player);
            migrateLegacyClasses(player, data);
            syncToClient(player);
            syncClassToClient(player);
            syncAllPlayerClassesTo(player);
        }
    }

    private static void migrateLegacyClasses(ServerPlayer player, PlayerData data) {
        Scoreboard scoreboard = player.getServer().getScoreboard();
        for (CharacterType type : CharacterType.values()) {
            int classId = data.takeLegacyClass(type);
            if (classId <= 0) continue;
            Objective objective = scoreboard.getObjective(type.getScoreboardName());
            if (objective == null || !scoreboard.hasPlayerScore(player.getScoreboardName(), objective)) {
                writeClassScore(player, type, classId);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PlayerData data = PLAYER_DATA.get(player.getUUID());
            if (data != null) {
                data.onDisconnect(player);
            }
            LAST_SYNC.remove(player.getUUID());
            LAST_CLASSES.remove(player.getUUID());
            saveRequested = true;
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (server == null) return;

        int gamePhase = GameManager.getPhaseValue();

        // ФИКС: Увеличиваем счётчик и проверяем нужна ли синхронизация
        syncTickCounter++;
        boolean shouldSync = syncTickCounter >= SYNC_INTERVAL;
        if (shouldSync) {
            syncTickCounter = 0;
        }

        PerkPhase currentPhase = PerkPhase.fromScoreboardValue(gamePhase);

        // Тикаем перки всех игроков
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerData data = PLAYER_DATA.get(player.getUUID());
            if (data != null) {
                // Тикаем перки только если игра идёт
                if (currentPhase != null && gamePhase != 0) {
                    data.tick(player, currentPhase);
                }

                if (shouldSync) {
                    syncClasses(player, false);
                    SyncPlayerDataPacket snapshot = SyncPlayerDataPacket.periodicUpdate(data, LAST_SYNC.get(player.getUUID()));
                    if (snapshot != null) {
                        sendSnapshot(player, snapshot);
                    }
                }
            }
        }
        if (server.getTickCount() % SAVE_INTERVAL == 0) saveRequested = true;
        if (saveRequested && saveTask.isDone()) startSave(getDataFile(server));
    }

    public static void load(MinecraftServer srv) {
        // Saving is enabled only after the entire profile file was read successfully.
        server = null;
        loadProfiles(getDataFile(srv));
        server = srv;
    }

    static void loadProfiles(Path file) {
        PLAYER_DATA.clear();
        LAST_SYNC.clear();
        LAST_CLASSES.clear();
        syncTickCounter = 0;
        saveRequested = false;
        dirtyProfiles.clear();
        saveTask = CompletableFuture.completedFuture(true);

        try {
            snapshot = readProfiles(file, PLAYER_DATA);
            if (snapshot == null) {
                snapshot = new CompoundTag();
                snapshot.put("players", new CompoundTag());
            }
            PLAYER_DATA.values().forEach(data -> data.trackChanges(dirtyProfiles::add));
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot load player profiles from " + file
                    + ". Restore the file from backup before restarting the server.", e);
        }
    }

    static CompoundTag readProfiles(Path file, Map<UUID, PlayerData> profiles) throws IOException {
        if (Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return null;
        CompoundTag root = NbtIo.readCompressed(file.toFile());
        if (!root.contains("players", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            throw new IOException("Missing or invalid players compound");
        }
        CompoundTag players = root.getCompound("players");
        Map<UUID, PlayerData> loaded = new HashMap<>();
        for (String key : List.copyOf(players.getAllKeys())) {
            UUID uuid = UUID.fromString(key);
            if (!uuid.toString().equalsIgnoreCase(key) || loaded.containsKey(uuid)
                    || !players.contains(key, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                throw new IOException("Invalid or duplicate player profile: " + key);
            }
            loaded.put(uuid, PlayerData.load(uuid, players.getCompound(key)));
            if (!key.equals(uuid.toString())) {
                if (players.contains(uuid.toString())) throw new IOException("Duplicate profile: " + key);
                players.put(uuid.toString(), players.getCompound(key));
                players.remove(key);
            }
        }
        profiles.putAll(loaded);
        return root;
    }

    static CompletableFuture<Boolean> startSave(Path file) {
        saveRequested = false;
        boolean previousSaved = saveTask.join();
        if (dirtyProfiles.isEmpty() && previousSaved) return saveTask;
        // The previous writer has finished. Only now may the server update this NBT tree.
        CompoundTag root = snapshot;
        CompoundTag players = root.getCompound("players");
        for (UUID id : dirtyProfiles) players.put(id.toString(), PLAYER_DATA.get(id).save());
        dirtyProfiles.clear();

        saveTask = CompletableFuture.supplyAsync(() -> writeSnapshot(file, root), Util.ioPool());
        return saveTask;
    }

    public static void saveAndWait(MinecraftServer srv) {
        if (server != srv) return;
        startSave(getDataFile(srv)).join();
    }

    private static boolean writeSnapshot(Path file, CompoundTag root) {
        Path temporary = null;
        try {
            Files.createDirectories(file.getParent());
            temporary = Files.createTempFile(file.getParent(), "playerdata-", ".tmp");
            NbtIo.writeCompressed(root, temporary.toFile());
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException | RuntimeException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            Maniacrev.LOGGER.error("Failed to save player data to {}", file, e);
            return false;
        }
    }

    /** Release only after the final save and player logout handlers have completed. */
    public static void shutdown() {
        server = null;
        PLAYER_DATA.clear();
        LAST_SYNC.clear();
        LAST_CLASSES.clear();
        syncTickCounter = 0;
        saveTask = null;
        snapshot = null;
        dirtyProfiles.clear();
        saveRequested = false;
    }

    private static Path getDataFile(MinecraftServer srv) {
        return srv.getWorldPath(LevelResource.ROOT).resolve("maniacrev").resolve("playerdata.dat");
    }
}
