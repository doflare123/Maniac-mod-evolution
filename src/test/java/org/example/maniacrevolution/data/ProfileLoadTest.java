package org.example.maniacrevolution.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ListTag;
import org.example.maniacrevolution.perk.*;
import org.example.maniacrevolution.preset.PerkPreset;
import java.util.List;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.UUID;

public final class ProfileLoadTest {
    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("profile-load-test");
        var file = dir.resolve("playerdata.dat");
        var profiles = new HashMap<UUID, PlayerData>();
        try {
            if (PlayerDataManager.readProfiles(file, profiles) != null)
                throw new AssertionError("Expected first startup");
            var root = new CompoundTag();
            var players = new CompoundTag();
            var uuid = UUID.randomUUID();
            var profile = new CompoundTag();
            profile.putInt("coins", 42);
            players.put(uuid.toString(), profile);
            root.put("players", players);
            NbtIo.writeCompressed(root, file.toFile());
            PlayerDataManager.readProfiles(file, profiles);
            if (profiles.get(uuid).getCoins() != 42) throw new AssertionError("Lost profile balance");
            verifyIncrementalSave(file, uuid);
            verifyPreset();
            players.putString(UUID.randomUUID().toString(), "invalid");
            for (int i = 0; i < 3; i++) {
                if (i == 0) NbtIo.writeCompressed(root, file.toFile());
                if (i == 1) NbtIo.writeCompressed(new CompoundTag(), file.toFile());
                if (i == 2) Files.write(file, new byte[]{1, 2, 3});
                profiles.clear();
                var original = Files.readAllBytes(file);
                try {
                    PlayerDataManager.readProfiles(file, profiles);
                    throw new AssertionError("Accepted invalid profile file");
                } catch (IOException expected) {
                    if (!profiles.isEmpty() || !Arrays.equals(original, Files.readAllBytes(file)))
                        throw new AssertionError("Published partial profiles or changed original file");
                }
            }
        } finally {
            net.minecraft.Util.shutdownExecutors();
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    private static void verifyIncrementalSave(java.nio.file.Path file, UUID historical) throws IOException {
        PlayerDataManager.loadProfiles(file);
        var idle = PlayerDataManager.startSave(file);
        var id = UUID.randomUUID();
        var data = PlayerDataManager.getOrCreate(id);
        data.addCoins(3);
        var first = PlayerDataManager.startSave(file);
        data.addCoins(4);
        data.getCosmeticData().addPurchase("hat");
        var second = PlayerDataManager.startSave(file);
        if (first == idle || second == first || !second.join()) throw new AssertionError("Missing save");
        data.getCosmeticData().addPurchase("hat");
        if (PlayerDataManager.startSave(file) != second) throw new AssertionError("Redundant save");
        var saved = new HashMap<UUID, PlayerData>();
        PlayerDataManager.readProfiles(file, saved);
        if (saved.get(historical).getCoins() != 42 || saved.get(id).getCoins() != 7
                || !saved.get(id).getCosmeticData().hasPurchased("hat"))
            throw new AssertionError("Lost profile changes");
        PlayerDataManager.shutdown();
    }

    private static void verifyPreset() {
        PerkRegistry.register(new Perk(new Perk.Builder("common_test").team(PerkTeam.ALL)) {});
        PerkRegistry.register(new Perk(new Perk.Builder("maniac_test").team(PerkTeam.MANIAC)) {});
        CompoundTag tag = new CompoundTag();
        ListTag presets = new ListTag();
        presets.add(new PerkPreset("two", List.of("common_test", "maniac_test")).save());
        presets.add(new PerkPreset("obsolete", List.of("common_test", "missing")).save());
        tag.put("presets", presets);
        PlayerData data = PlayerData.load(UUID.randomUUID(), tag);
        if (!data.applyPreset(0, null, 2, PerkTeam.MANIAC)) throw new AssertionError("Valid preset");
        data.switchActivePerk();
        var active = data.getActivePerk();
        active.setCooldownRemaining(10);
        if (data.applyPreset(0, null, 1, PerkTeam.MANIAC)
                || data.applyPreset(0, null, 2, PerkTeam.SURVIVOR)
                || data.applyPreset(1, null, 2, PerkTeam.MANIAC)
                || data.getActivePerk() != active || active.getCooldownRemaining() != 10
                || data.getSelectedPerks().size() != 2) throw new AssertionError("Partial preset replacement");
    }
}
