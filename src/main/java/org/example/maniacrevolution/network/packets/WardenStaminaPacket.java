package org.example.maniacrevolution.network.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Retains the old wire slot. Warden stamina now uses StaminaSyncPacket. */
public record WardenStaminaPacket(ResourceLocation dimension, long tick, int amount, int delay, boolean boosting, boolean exhausted) {
    public boolean valid() {
        return dimension != null && tick >= 0 && amount >= 0 && amount <= 300
                && delay >= 0 && delay <= 20 && (!boosting || amount > 0 && !exhausted);
    }
    public void encode(FriendlyByteBuf b) {
        b.writeResourceLocation(dimension); b.writeLong(tick); b.writeVarInt(amount); b.writeVarInt(delay);
        b.writeBoolean(boosting); b.writeBoolean(exhausted);
    }
    public static WardenStaminaPacket decode(FriendlyByteBuf b) {
        return new WardenStaminaPacket(b.readResourceLocation(), b.readLong(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readBoolean());
    }
    public void handle(Supplier<NetworkEvent.Context> context) {
        context.get().setPacketHandled(true);
    }
}
