package org.example.maniacrevolution.helsing;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.data.ClientPlayerData;
import org.example.maniacrevolution.effect.ModEffects;
import org.example.maniacrevolution.keybind.ModKeybinds;
import org.joml.Vector3f;
import java.util.*;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class HelsingClient {
    private static HelsingStatePacket snapshot;
    private static ClientLevel world;
    private static long received;
    private static MobEffectInstance protection;
    private static final Map<Integer, HelsingSeal> SEALS = new HashMap<>();
    private static final net.minecraft.client.model.HumanoidModel.ArmPose CAST_POSE =
            net.minecraft.client.model.HumanoidModel.ArmPose.create("MANIACREV_HELSING_CAST", false, (model, entity, arm) -> {
                float tick = castTick(entity.getId(), Minecraft.getInstance().getFrameTime());
                if (tick < 0) return;
                boolean right = arm == net.minecraft.world.entity.HumanoidArm.RIGHT;
                float[] rotation = HelsingGesture.rotation(right ? "right_arm" : "left_arm", tick / 20F);
                var part = right ? model.rightArm : model.leftArm;
                part.xRot = (float) Math.toRadians(rotation[0]);
                part.yRot = (float) Math.toRadians(rotation[1]);
                part.zRot = (float) Math.toRadians(rotation[2]);
            });
    public static void receive(HelsingStatePacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (world != mc.level) clear();
        world = mc.level; received = world.getGameTime(); snapshot = packet;
        int ticks = HelsingManager.isSurvivor(mc.player) ? packet.shields().getOrDefault(mc.player.getId(), 0) : 0;
        if (ticks == 0) protection = null;
        else if (protection == null || ticks > protection.getDuration() + 5)
            protection = new MobEffectInstance(ModEffects.HELSING_PROTECTION.get(), ticks, 0, false, false, true);
        SEALS.keySet().retainAll(packet.shields().keySet());
    }
    private static boolean fresh() {
        Minecraft mc = Minecraft.getInstance();
        return snapshot != null && mc.level == world && world != null && world.getGameTime() - received <= 20;
    }
    public static MobEffectInstance getDisplayedProtection(Player player) {
        if (fresh() && protection != null && player == Minecraft.getInstance().player && HelsingManager.isSurvivor(player))
            return protection;
        return null;
    }
    public static float castTick(int id, float partial) {
        if (!fresh()) return -1;
        Integer remaining = snapshot.gestures().get(id);
        if (remaining == null) return -1;
        float tick = HelsingManager.GESTURE_TICKS - remaining + (world.getGameTime() - received) + partial;
        return tick >= HelsingManager.GESTURE_TICKS ? -1 : tick;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) { clear(); return; }
        while (ModKeybinds.HELSING_SWITCH_BOLT.consumeClick()) {
            if (mc.screen == null && !mc.player.isUsingItem() && HelsingManager.isSurvivor(mc.player)
                    && ClientPlayerData.isSurvivorClass(HelsingConfig.CLASS_ID)) {
                var hand = mc.player.getMainHandItem().getItem() instanceof HelsingCrossbowItem ? net.minecraft.world.InteractionHand.MAIN_HAND
                        : mc.player.getOffhandItem().getItem() instanceof HelsingCrossbowItem ? net.minecraft.world.InteractionHand.OFF_HAND : null;
                if (hand != null) mc.setScreen(new HelsingBoltWheelScreen(hand));
            }
        }
        if (mc.level != world) { clear(); return; }
        if (!fresh()) { protection = null; SEALS.clear(); return; }
        if (protection != null && !protection.tick(mc.player, () -> {})) protection = null;
        if (HelsingManager.isSurvivor(mc.player) && world.getGameTime() % 4 == 0) {
            snapshot.shields().forEach((id, ticks) -> {
                var entity = world.getEntity(id);
                if (entity == null || ticks <= world.getGameTime() - received) return;
                double angle = world.getGameTime() * 0.16;
                world.addParticle(new DustParticleOptions(new Vector3f(0.8F, 0.05F, 0.15F), 0.8F),
                        entity.getX() + Math.cos(angle) * 0.45, entity.getY() + 1, entity.getZ() + Math.sin(angle) * 0.45, 0, 0.015, 0);
            });
        }
    }
    private static Player visiblePrey(Minecraft mc, float partial) {
        if (!fresh() || snapshot.prey() < 0 || mc.options.hideGui || mc.player == null
                || !HelsingManager.isSurvivor(mc.player) || !ClientPlayerData.isSurvivorClass(HelsingConfig.CLASS_ID)
                || !(world.getEntity(snapshot.prey()) instanceof Player prey) || !HelsingManager.isManiac(prey)
                || prey.isInvisible()) return null;

        // Test the rendered silhouette every frame, independently of server memory and packet cadence.
        Vec3 eye = mc.player.getEyePosition(partial);
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 look = mc.options.getCameraType().isFirstPerson()
                ? new Vec3(camera.getLookVector()) : mc.player.getLookAngle();
        var box = prey.getBoundingBox().move(prey.getPosition(partial).subtract(prey.position()));
        Vec3 to = box.getCenter().subtract(eye);
        if (look.dot(to.normalize()) <= 0.985
                && box.inflate(0.15).clip(eye, eye.add(look.scale(to.length() + 1))).isEmpty()) return null;
        return mc.player.hasLineOfSight(prey) ? prey : null;
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        if (!fresh() || snapshot.resource() >= 0 || visiblePrey(Minecraft.getInstance(), event.getPartialTick()) == null) return;
        float elapsed = Math.min(5, world.getGameTime() - received + event.getPartialTick());
        HelsingStudyRenderer.progress(event.getGuiGraphics(), (snapshot.held() + elapsed) / snapshot.studyTicks());
    }

    @SubscribeEvent public static void renderStudy(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !fresh() || snapshot.resource() < 0) return;
        Player prey = visiblePrey(Minecraft.getInstance(), event.getPartialTick());
        if (prey != null) HelsingStudyRenderer.render(event, prey, snapshot);
    }

    @SubscribeEvent public static void highlight(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !fresh() || mc.player == null
                || !HelsingManager.isSurvivor(mc.player) || !ClientPlayerData.isSurvivorClass(HelsingConfig.CLASS_ID)
                || !(mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getItem() instanceof HelsingHatItem)) return;
        var ally = world.getEntity(snapshot.ally()); if (ally == null) return;
        PoseStack pose = event.getPoseStack(); Vec3 camera = event.getCamera().getPosition();
        pose.pushPose(); pose.translate(-camera.x, -camera.y, -camera.z);
        LevelRenderer.renderLineBox(pose, mc.renderBuffers().bufferSource().getBuffer(RenderType.lines()), ally.getBoundingBox().inflate(0.07), 1, 0.76F, 0.28F, 0.9F);
        pose.popPose();
    }
    @SubscribeEvent public static void beforePlayer(RenderPlayerEvent.Pre event) {
        if (castTick(event.getEntity().getId(), event.getPartialTick()) < 0) return;
        var m = event.getRenderer().getModel();
        // Forge applies these inside setupAnim, before skin, armor and held items are rendered.
        m.rightArmPose = CAST_POSE;
        m.leftArmPose = CAST_POSE;
    }
    @SubscribeEvent public static void afterPlayer(RenderPlayerEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!fresh() || mc.player == null || !HelsingManager.isSurvivor(mc.player) || !snapshot.shields().containsKey(event.getEntity().getId())
                || snapshot.shields().get(event.getEntity().getId()) <= world.getGameTime() - received) return;
        HelsingSeal seal = SEALS.computeIfAbsent(event.getEntity().getId(), id -> new HelsingSeal());
        seal.render(event.getPoseStack(), event.getMultiBufferSource(), event.getEntity(), event.getPartialTick());
    }
    @SubscribeEvent public static void hand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance(); if (mc.player == null) return;
        float tick = castTick(mc.player.getId(), event.getPartialTick()); if (tick < 0) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof PlayerRenderer renderer)) return;
        event.setCanceled(true);
        PoseStack pose = event.getPoseStack(); pose.pushPose();
        boolean right = (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) == (mc.player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT);
        float[] rotation = HelsingGesture.rotation(right ? "right_arm" : "left_arm", tick / 20F);
        pose.translate(right ? -0.15 : 0.15, -0.15, -0.25);
        pose.mulPose(Axis.XP.rotationDegrees(rotation[0] * 0.30F));
        pose.mulPose(Axis.ZP.rotationDegrees(rotation[2] * 0.6F));
        if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), mc.player);
        else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), mc.player);
        pose.popPose();
    }
    private static void clear() { snapshot = null; world = null; protection = null; SEALS.clear(); }
    private HelsingClient() {}
}
