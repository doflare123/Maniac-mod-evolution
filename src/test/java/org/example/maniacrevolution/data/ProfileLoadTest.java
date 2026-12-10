package org.example.maniacrevolution.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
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
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }
}
