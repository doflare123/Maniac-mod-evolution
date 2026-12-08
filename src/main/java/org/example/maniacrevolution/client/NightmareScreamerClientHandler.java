package org.example.maniacrevolution.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.example.maniacrevolution.nightmare.ClientNightmareData;
import org.example.maniacrevolution.sound.ModSounds;

public final class NightmareScreamerClientHandler {
    private NightmareScreamerClientHandler() {}

    public static void play(int durationTicks) {
        ClientNightmareData.showScreamer(durationTicks);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.playSound(ModSounds.SCREAM_AUDIO.get(), 1.0F, 1.0F);
        }
    }
}
