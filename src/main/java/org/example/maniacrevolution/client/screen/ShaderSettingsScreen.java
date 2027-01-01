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
import org.example.maniacrevolution.client.gui.SettingsToggle;
import org.example.maniacrevolution.gui.GuideTheme;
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

    private static final int LINE = 11;
    private static final int HEADER = 40;
    private static final int FOOTER = 34;
    private final boolean veil = AtmosphereClient.supportsVeilGraphics();
    private int left, top, panelWidth, panelHeight, qualityHeight;
    private SettingsToggle lighting;

    private static Component modeLabel(GraphicsMode mode, String suffix) {
        return label("mode." + mode.name().toLowerCase(Locale.ROOT) + "." + suffix);
    }

    private int lines(Component text) {
        return font.split(text, panelWidth - 40).size();
    }

    @Override
    protected void init() {
        panelWidth = Math.min(veil ? 390 : 342, width - 18);
        left = (width - panelWidth) / 2;
        // Reserve the tallest description so the controls stay still while switching modes.
        int bodyHeight;
        if (veil) {
            int rows = 0;
            for (GraphicsMode mode : GraphicsMode.values()) {
                rows = Math.max(rows, lines(modeLabel(mode, "description")));
            }
            qualityHeight = 53 + rows * LINE;
            int lightRows = Math.max(lines(label("warning")), lines(label("baked_info")));
            bodyHeight = qualityHeight + 5 + 36 + lightRows * LINE;
        } else {
            bodyHeight = 30 + lines(label("requires_veil")) * LINE;
        }
        panelHeight = HEADER + 8 + bodyHeight + 8 + FOOTER;
        top = (height - panelHeight) / 2;
        int y = top + HEADER + 8;
        if (veil) {
            lighting = new SettingsToggle(left + panelWidth - 80, y + qualityHeight + 11,
                    label("baking"), baked, (toggle, value) -> baked = value);
            lighting.active = quality.enabled();
            GraphicsMode[] modes = GraphicsMode.values();
            int span = panelWidth - 40 + 4;
            for (int i = 0; i < modes.length; i++) {
                GraphicsMode mode = modes[i];
                int x = left + 20 + i * span / modes.length;
                int next = left + 20 + (i + 1) * span / modes.length;
                addRenderableWidget(new Button(x, y + 20, next - x - 4, 20, modeLabel(mode, "name"),
                        button -> {
                            quality = mode;
                            lighting.active = mode.enabled();
                        }, ignored -> modeLabel(mode, "name").copy()) {
                    @Override
                    public void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float delta) {
                        boolean selected = quality == mode;
                        GuideTheme.drawButton(gui, font, getX(), getY(), getWidth(), getHeight(),
                                getMessage().getString(), selected || isHoveredOrFocused()
                                        ? GuideTheme.TEAL : GuideTheme.BORDER_SOFT, isHoveredOrFocused(), selected);
                    }
                });
            }
            addRenderableWidget(lighting);
        }
        addRenderableWidget(new Button(left + panelWidth - 104, top + panelHeight - 27, 94, 20,
                Component.translatable("gui.done"), button -> onClose(), ignored -> Component.translatable("gui.done")) {
            @Override
            public void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float delta) {
                GuideTheme.drawButton(gui, font, getX(), getY(), getWidth(), getHeight(),
                        getMessage().getString(), GuideTheme.GREEN, isHoveredOrFocused(), true);
            }
        });
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float delta) {
        renderBackground(gui);
        int right = left + panelWidth;
        int bottom = top + panelHeight;
        int footer = bottom - FOOTER;
        gui.fill(left - 4, top + 4, right + 4, bottom + 6, 0x66000000);
        gui.fill(left, top, right, bottom, GuideTheme.PANEL);
        gui.fill(left, top, right, top + HEADER, GuideTheme.HEADER);
        gui.renderOutline(left, top, panelWidth, panelHeight, GuideTheme.BORDER);
        gui.fill(left + 1, top + 1, right - 1, top + 3, GuideTheme.TEAL);
        gui.renderOutline(left + 10, top + 9, 24, 24, GuideTheme.TEAL);
        gui.drawCenteredString(font, "MR", left + 22, top + 17, GuideTheme.TEXT);
        gui.drawString(font, title, left + 42, top + 11, GuideTheme.TEXT, false);
        gui.drawString(font, label("local"), left + 42, top + 23, GuideTheme.TEXT_MUTED, false);
        String edition = veil ? "Veil" : "No Veil";
        gui.drawString(font, edition, right - 12 - font.width(edition), top + 17, GuideTheme.TEAL, false);

        int y = top + HEADER + 8;
        if (veil) {
            GuideTheme.drawCard(gui, left + 10, y, panelWidth - 20, qualityHeight, GuideTheme.BORDER_SOFT, false);
            gui.drawString(font, label("quality"), left + 20, y + 7, GuideTheme.TEXT, false);
            paragraph(gui, modeLabel(quality, "description"), y + 46, GuideTheme.TEXT_SECONDARY);

            y += qualityHeight + 5;
            boolean warn = quality.enabled() && !baked;
            GuideTheme.drawCard(gui, left + 10, y, panelWidth - 20, footer - 8 - y,
                    warn ? GuideTheme.GOLD : GuideTheme.BORDER_SOFT, false);
            gui.drawString(font, label("baking"), left + 20, y + 13,
                    quality.enabled() ? GuideTheme.TEXT : GuideTheme.TEXT_MUTED, false);
            if (quality.enabled()) {
                paragraph(gui, label(baked ? "baked_info" : "warning"), y + 30,
                        warn ? GuideTheme.GOLD : GuideTheme.TEXT_SECONDARY);
            } else {
                paragraph(gui, label("inactive"), y + 30, GuideTheme.TEXT_MUTED);
            }
        } else {
            GuideTheme.drawCard(gui, left + 10, y, panelWidth - 20, footer - 8 - y, GuideTheme.TEAL, false);
            gui.drawString(font, label("classic"), left + 20, y + 8, GuideTheme.TEXT, false);
            paragraph(gui, label("requires_veil"), y + 22, GuideTheme.TEXT_SECONDARY);
        }
        gui.fill(left + 1, footer, right - 1, footer + 1, GuideTheme.BORDER_SOFT);
        gui.drawString(font, label("range"), left + 12, footer + 13, GuideTheme.TEXT_SECONDARY, false);
        super.render(gui, mouseX, mouseY, delta);
    }

    private void paragraph(GuiGraphics gui, Component text, int y, int color) {
        for (var line : font.split(text, panelWidth - 40)) {
            gui.drawString(font, line, left + 20, y, color, false);
            y += LINE;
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
