package org.example.maniacrevolution.warden.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.warden.WardenMovementManager;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, value = Dist.CLIENT)
public final class WardenMovementClient {
    private WardenMovementClient() {}

    @SubscribeEvent public static void beforeMove(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() == Minecraft.getInstance().player)
            WardenMovementManager.compensateSprint((LocalPlayer) event.getEntity());
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player != null) WardenMovementManager.compensateSprint(mc.player);
    }
}
