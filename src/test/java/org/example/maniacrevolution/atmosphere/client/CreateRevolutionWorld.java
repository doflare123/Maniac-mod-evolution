package org.example.maniacrevolution.atmosphere.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.client.ClientCommandHandler;
import org.example.maniacrevolution.settings.ClientGameSettings;
import org.example.maniacrevolution.settings.GraphicsMode;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;

import java.nio.file.Files;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class CreateRevolutionWorld {
    private static final String NAME = "Maniac Revolution";
    private static boolean started, done;
    private static final boolean CHECK = Boolean.getBoolean("maniacrev.checkArenaLights");
    private record Visit(String id, double x, int y, double z, int lamps, float yaw, String frame) {}
    private static final Visit[] ROUTE = {
            new Visit("mansion", -217.5, 41, -8.5, 907, 180, "mansion"),
            new Visit("mansion", -253.5, 41, -15.5, 907, -90, "mansion-hall"),
            new Visit("pizzeria", -494.5, 44, -7.5, 1267, 180, "pizzeria"),
            new Visit("fort", -241.5, 50, 151.5, 1760, 180, "fort"),
            new Visit("fort", -250.5, 51, 158.5, 1760, 90, "fort-lamp")
    };
    private static int visit, frames;
    private static boolean sent;
    private static boolean reference;

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (!Boolean.getBoolean("maniacrev.createRevolution") || event.phase != TickEvent.Phase.END || done) return;
        var mc = Minecraft.getInstance();
        if (!started) {
            if (mc.screen == null || mc.getOverlay() != null) return;
            started = true;
            String folder = CHECK ? "arena-check-" + System.currentTimeMillis() : NAME;
            if (Files.exists(mc.gameDirectory.toPath().resolve("saves").resolve(folder)))
                throw new IllegalStateException("Output save already exists");
            mc.options.pauseOnLostFocus = false;
            mc.createWorldOpenFlows().createFreshLevel(folder,
                    new LevelSettings(NAME, GameType.SURVIVAL, false, Difficulty.NORMAL, true,
                            new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(WorldOptions.randomSeed(), false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET)
                            .getOptional(new ResourceLocation("maniacrev", "revolution")).orElseThrow().createWorldDimensions());
            return;
        }
        if (mc.player == null || mc.player.tickCount < 15 || mc.getSingleplayerServer() == null) return;
        if (CHECK) {
            try { visitArena(mc); }
            catch (Exception | AssertionError error) {
                Maniacrev.LOGGER.error("Arena lighting check FAILED", error);
                done = true;
                mc.stop();
            }
            return;
        }
        done = true;
        var server = mc.getSingleplayerServer();
        if (!server.getPackRepository().getSelectedIds().contains("file/maniacpack"))
            throw new IllegalStateException("Revolution pack was not loaded");
        Maniacrev.LOGGER.info("Revolution save created: {} at {}", server.levelKeys(), mc.player.position());
        mc.stop();
    }

    private static void visitArena(Minecraft mc) throws Exception {
        var target = ROUTE[visit];
        var key = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("maniacrev", target.id));
        if (!sent) {
            if (visit == 0) {
                mc.getWindow().setWidth(960);
                mc.getWindow().setHeight(540);
                mc.resizeDisplay();
            }
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                player.setInvulnerable(true);
                player.setNoGravity(true);
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(server.getLevel(key), target.x, target.y, target.z, target.yaw, 0);
            }).get(20, java.util.concurrent.TimeUnit.SECONDS);
            sent = true;
            return;
        }
        if (!mc.level.dimension().equals(key)) return;
        if (mc.screen != null) mc.setScreen(null);
        mc.options.hideGui = true;
        ClientGameSettings.setGraphicsMode(GraphicsMode.HEAVY);
        if (++frames == 5) ClientCommandHandler.runCommand("mrvisual preview survivor");
        if (frames < 70) return;
        if (reference) {
            if (AtmosphereLights.sourceCount() == 0 || AtmosphereLights.bakedTextureId() != 0)
                throw new AssertionError("Dynamic reference unavailable");
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                image.writeToFile(mc.gameDirectory.toPath().resolve(target.frame + "-dynamic.png"));
            }
            Maniacrev.LOGGER.info("Dynamic reference {} with {} active groups: {}", target.frame,
                    AtmosphereLights.sourceCount(), AtmosphereLights.selectedKeys());
            System.clearProperty("maniacrev.atmosphere.dynamicArenas");
            AtmosphereLights.clear();
            reference = false;
            advance(mc);
            return;
        }
        if (AtmosphereClient.profile() == org.example.maniacrevolution.atmosphere.AtmosphereRules.Profile.OFF
                || AtmosphereLights.groupCount() != target.lamps || AtmosphereLights.sourceCount() != 0)
            throw new AssertionError(target.id + " unexpected lights " + AtmosphereLights.groupCount());
        if (visit == 0 || !ROUTE[visit - 1].id.equals(target.id)) verifyAtlas(target.id);
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(target.frame + ".png"));
        }
        Maniacrev.LOGGER.info("Arena lighting PASSED {} with {} emitters", target.id, target.lamps);
        if (target.id.equals("pizzeria")) {
            System.setProperty("maniacrev.atmosphere.dynamicArenas", "true");
            AtmosphereLights.clear();
            reference = true;
            frames = 0;
            return;
        }
        advance(mc);
    }

    private static void advance(Minecraft mc) {
        sent = false;
        frames = 0;
        if (++visit == ROUTE.length) {
            done = true;
            mc.stop();
        }
    }

    private static void verifyAtlas(String id) {
        var arena = BakedLightVolume.readArena(id);
        int width = arena.size().getX() * 12;
        int previous = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        try (var image = new com.mojang.blaze3d.platform.NativeImage(width, arena.pixels().length / width, false)) {
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(AtmosphereLights.bakedTextureId());
            image.downloadTexture(0, false);
            for (int i = 0; i < arena.pixels().length; i++) {
                if (image.getPixelRGBA(i % width, i / width) != arena.pixels()[i])
                    throw new AssertionError(id + " GPU light atlas mismatch at " + i);
            }
        } finally {
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(previous);
        }
    }
}
