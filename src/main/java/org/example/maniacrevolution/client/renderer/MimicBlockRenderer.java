package org.example.maniacrevolution.client.renderer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.RenderTypeHelper;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.network.packets.MimicFormPacket;
import org.example.maniacrevolution.perk.mimic.MimicForm;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class MimicBlockRenderer {
    private MimicBlockRenderer() {}

    public static void sync(MimicFormPacket packet) {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(packet.playerId()) instanceof Player player) {
            MimicForm.setClientForm(player, packet.disguise());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void renderPlayer(RenderPlayerEvent.Pre event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || !player.isAlive() || player.isSpectator()) return;
        var disguise = MimicForm.get(player);
        if (disguise == null) return;

        event.setCanceled(true);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && player.isInvisibleTo(minecraft.player)) return;

        var blockRenderer = minecraft.getBlockRenderer();
        var state = disguise.state();
        var model = blockRenderer.getBlockModel(state);
        var pos = player.blockPosition();
        long seed = state.getSeed(BlockPos.ZERO);
        var random = RandomSource.create(seed);
        var offset = disguise.modelOffset().subtract(event.getRenderer().getRenderOffset(player, event.getPartialTick()));
        var stack = event.getPoseStack();
        stack.pushPose();
        stack.translate(offset.x, offset.y, offset.z);
        for (var layer : model.getRenderTypes(state, random, ModelData.EMPTY)) {
            var buffer = event.getMultiBufferSource().getBuffer(RenderTypeHelper.getMovingBlockRenderType(layer));
            blockRenderer.getModelRenderer().tesselateBlock(player.level(), model, state, pos, stack, buffer,
                    false, random, seed, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, layer);
        }
        stack.popPose();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void renderHand(RenderHandEvent event) {
        Player player = Minecraft.getInstance().player;
        if (player != null && MimicForm.get(player) != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof Player player) {
            MimicForm.setClientForm(player, null);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) MimicForm.clearClientForms();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MimicForm.clearClientForms();
    }
}
