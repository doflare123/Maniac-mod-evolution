package org.example.maniacrevolution.hack;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class HackTickHandler {

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        org.example.maniacrevolution.command.ApplySettingsCommand.applySettings(event.getServer(), true);
        HackManager.get().resetAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.getServer().getTickCount() % 20 == 0) {
            HackManager.get().tick(event.getServer());
        }
    }
}
