package org.example.maniacrevolution.settings;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import org.example.maniacrevolution.client.gui.SettingsToggle;
import org.example.maniacrevolution.client.screen.ShaderSettingsScreen;

/** Exercise the inventory settings without saving over the player's preferences. */
public final class SettingsGraphicsProbe {
    private SettingsGraphicsProbe() {}

    public static void run() {
        var mc = Minecraft.getInstance();
        ClientGameSettings.setGraphicsMode(GraphicsMode.NORMAL);
        try {
            for (int width : new int[]{320, 480}) {
                var screen = new ShaderSettingsScreen(null);
                screen.init(mc, width, 240);
                var lighting = (SettingsToggle) screen.children().get(4);
                for (GraphicsMode mode : GraphicsMode.values()) {
                    var choice = (Button) screen.children().get(mode.ordinal());
                    if (choice.getY() < 0 || mc.font.width(choice.getMessage()) > choice.getWidth() - 4) {
                        throw new AssertionError("Quality button does not fit: " + mode);
                    }
                    choice.onPress();
                    if (lighting.active != mode.enabled()) throw new AssertionError("Lighting state: " + mode);
                }
                boolean previous = lighting.getValue();
                lighting.onPress();
                if (previous == lighting.getValue()) throw new AssertionError("Lighting toggle");
                var done = (Button) screen.children().get(5);
                if (done.getY() + done.getHeight() > 240) throw new AssertionError("Footer clipped");
            }
        } finally {
            ClientGameSettings.resetGraphicsMode();
        }
    }
}
