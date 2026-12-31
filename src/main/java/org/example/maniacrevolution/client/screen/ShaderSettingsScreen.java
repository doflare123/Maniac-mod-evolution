package org.example.maniacrevolution.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.atmosphere.AtmosphereConfig;
import org.example.maniacrevolution.atmosphere.client.AtmosphereClient;
import org.example.maniacrevolution.settings.ClientGameSettings;
import org.example.maniacrevolution.settings.GraphicsMode;

import java.util.Locale;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class ShaderSettingsScreen extends Screen {
    private final Screen parent;
    private GraphicsMode quality = ClientGameSettings.getGraphicsMode();
    private boolean baked = AtmosphereConfig.BAKED_LIGHTS.get();

    public ShaderSettingsScreen(Screen parent) {
        super(label("title"));
        this.parent = parent;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.maniacrev.settings.graphics." + key, args);
    }

    @SubscribeEvent
    public static void inventory(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen inventory)) return;
        // The recipe book can shift the inventory without reinitializing the screen.
        Button settings = new Button(inventory.getGuiLeft() + 130, inventory.getGuiTop() + 61,
                20, 18, Component.literal("⚙"),
                button -> Minecraft.getInstance().setScreen(new ShaderSettingsScreen(inventory)),
                ignored -> label("title").copy()) {
            @Override
            public void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float delta) {
                setX(inventory.getGuiLeft() + 130);
                super.renderWidget(gui, mouseX, mouseY, delta);
            }
        };
        settings.setTooltip(Tooltip.create(label("title")));
        event.addListener(settings);
    }

    private Component modeLabel(String suffix) {
        return label("mode." + quality.name().toLowerCase(Locale.ROOT) + "." + suffix);
    }

    private Component lightingLabel() {
        return label(baked ? "baked" : "dynamic");
    }

    @Override
    protected void init() {
        int x = width / 2 - 110;
        int y = height / 2;
        if (AtmosphereClient.supportsVeilGraphics()) {
            Button lights = Button.builder(lightingLabel(), button -> {
                baked = !baked;
                button.setMessage(lightingLabel());
            }).bounds(x, y, 220, 20).build();
            lights.active = quality.enabled();
            addRenderableWidget(Button.builder(label("quality", modeLabel("name")), button -> {
                quality = quality == GraphicsMode.HEAVY ? GraphicsMode.OFF : quality.step(1);
                button.setMessage(label("quality", modeLabel("name")));
                lights.active = quality.enabled();
            }).bounds(x, y - 64, 220, 20).build());
            addRenderableWidget(lights);
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(x, y + 68, 220, 20).build());
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float delta) {
        renderBackground(gui);
        int y = height / 2;
        gui.fill(width / 2 - 150, y - 102, width / 2 + 150, y + 100, 0xEB10151C);
        gui.drawCenteredString(font, title, width / 2, y - 87, 0xFF92DBBC);
        if (AtmosphereClient.supportsVeilGraphics()) {
            paragraph(gui, modeLabel("description"), y - 37, 0xFFE0E7EE);
            if (quality.enabled()) {
                paragraph(gui, label(baked ? "baked_info" : "warning"), y + 27,
                        baked ? 0xFFE0E7EE : 0xFFFFCB79);
            }
        } else {
            paragraph(gui, label("requires_veil"), y - 31, 0xFFE0E7EE);
        }
        super.render(gui, mouseX, mouseY, delta);
    }

    private void paragraph(GuiGraphics gui, Component text, int y, int color) {
        for (var line : font.split(text, 276)) {
            gui.drawCenteredString(font, line, width / 2, y, color);
            y += font.lineHeight + 1;
        }
    }

    @Override
    public void onClose() {
        if (AtmosphereClient.supportsVeilGraphics()) {
            AtmosphereConfig.QUALITY.set(quality);
            AtmosphereConfig.ENABLED.set(quality.enabled());
            AtmosphereConfig.BAKED_LIGHTS.set(baked);
            AtmosphereConfig.SPEC.save();
            AtmosphereClient.resetLocalOverride();
        }
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
