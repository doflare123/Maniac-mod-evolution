package org.example.maniacrevolution.settings;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import org.example.maniacrevolution.client.screen.ShaderSettingsScreen;

/** Exercise the inventory settings without saving over the player's preferences. */
public final class SettingsGraphicsProbe {
    private SettingsGraphicsProbe() {}

    public static void run() {
        var mc = Minecraft.getInstance();
        ClientGameSettings.setGraphicsMode(GraphicsMode.NORMAL);
        try {
            var screen = new ShaderSettingsScreen(null);
            screen.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            var quality = (Button) screen.children().get(0);
            var lighting = (Button) screen.children().get(1);
            String initial = quality.getMessage().getString();
            quality.onPress();
            quality.onPress();
            if (lighting.active) throw new AssertionError("OFF must disable lighting controls");
            quality.onPress();
            if (!lighting.active) throw new AssertionError("LIGHT must enable lighting controls");
            quality.onPress();
            if (!initial.equals(quality.getMessage().getString())) throw new AssertionError("Quality cycle");
            String previous = lighting.getMessage().getString();
            lighting.onPress();
            if (previous.equals(lighting.getMessage().getString())) throw new AssertionError("Lighting toggle");
        } finally {
            ClientGameSettings.resetGraphicsMode();
        }
    }
}
