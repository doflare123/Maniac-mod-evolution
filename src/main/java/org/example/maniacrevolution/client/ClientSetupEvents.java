package org.example.maniacrevolution.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.entity.HookDeployment;
import org.example.maniacrevolution.client.renderer.HookRenderer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.block.entity.ModBlockEntities;
import org.example.maniacrevolution.client.renderer.MimicBlockRenderer;
import org.example.maniacrevolution.client.renderer.Agent47TabletItemRenderer;
import org.example.maniacrevolution.client.renderer.NetherSwapProjectileRenderer;
import org.example.maniacrevolution.client.renderer.NightmareCocoonRenderer;
import org.example.maniacrevolution.client.renderer.PlagueOrbRenderer;
import org.example.maniacrevolution.client.renderer.RoseColoredGlassesItemRenderer;
import org.example.maniacrevolution.client.renderer.PinkOrchidIllusionRenderer;
import org.example.maniacrevolution.entity.ModEntities;
import org.example.maniacrevolution.hack.ModHackRegistry;
import org.example.maniacrevolution.hack.client.ComputerBlockRenderer;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientSetupEvents {

    @SubscribeEvent
    public static void setupHookItemProperties(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ItemProperties.register(ModItems.HOOK.get(),
                new ResourceLocation(Maniacrev.MODID, "deployed"), (stack, level, entity, seed) ->
                        HookDeployment.isDeployed(stack, level != null ? level : Minecraft.getInstance().level) ? 1 : 0));
    }

    @SubscribeEvent
    public static void onRegisterAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(Agent47TabletItemRenderer.BASE_MODEL);
        event.register(RoseColoredGlassesItemRenderer.INVENTORY_MODEL);
        event.register(HookRenderer.HEAD_MODEL);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.FORESTER_TRAP.get(), context -> new org.example.maniacrevolution.forester.ForesterTrapRenderer());
        event.registerEntityRenderer(ModEntities.PEPPER_CANISTER.get(), context -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context, .7F, false));
        event.registerEntityRenderer(ModEntities.MIMIC_BLOCK.get(), MimicBlockRenderer::new);
        event.registerEntityRenderer(ModEntities.PLAGUE_ORB.get(), PlagueOrbRenderer::new);
        event.registerEntityRenderer(ModEntities.RAGE_BEE.get(),
                ctx -> new net.minecraft.client.renderer.entity.BeeRenderer(ctx));

        event.registerEntityRenderer(ModEntities.BONG_CLOUD.get(),
                context -> new net.minecraft.client.renderer.entity.NoopRenderer<>(context));

        event.registerEntityRenderer(ModEntities.NETHER_SWAP_PROJECTILE.get(),
                NetherSwapProjectileRenderer::new);

        event.registerEntityRenderer(ModEntities.FEAR_CHASER.get(),
                context -> new net.minecraft.client.renderer.entity.NoopRenderer<>(context));

        event.registerEntityRenderer(ModEntities.PINK_ORCHID_ILLUSION.get(),
                PinkOrchidIllusionRenderer::new);

        event.registerBlockEntityRenderer(ModBlockEntities.NIGHTMARE_COCOON.get(),
                context -> new NightmareCocoonRenderer());

        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
                ModHackRegistry.COMPUTER_BLOCK_ENTITY.get(),
                ComputerBlockRenderer::new);
    }

}
