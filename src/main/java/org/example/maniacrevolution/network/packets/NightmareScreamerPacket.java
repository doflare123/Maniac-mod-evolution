package org.example.maniacrevolution.network.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.example.maniacrevolution.client.NightmareScreamerClientHandler;

import java.util.function.Supplier;

public class NightmareScreamerPacket {
    private final int durationTicks;

    public NightmareScreamerPacket(int durationTicks) {
        this.durationTicks = durationTicks;
    }

    public static void encode(NightmareScreamerPacket packet, FriendlyByteBuf buf) {
        buf.writeVarInt(packet.durationTicks);
    }

    public static NightmareScreamerPacket decode(FriendlyByteBuf buf) {
        return new NightmareScreamerPacket(buf.readVarInt());
    }

    public static void handle(NightmareScreamerPacket packet, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> NightmareScreamerClientHandler.play(packet.durationTicks));
    }
}
