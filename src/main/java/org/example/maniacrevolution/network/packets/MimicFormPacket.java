package org.example.maniacrevolution.network.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.example.maniacrevolution.client.renderer.MimicBlockRenderer;
import org.example.maniacrevolution.perk.mimic.MimicDisguise;

import javax.annotation.Nullable;
import java.util.function.Supplier;

public record MimicFormPacket(int playerId, @Nullable MimicDisguise disguise) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(playerId);
        buffer.writeBoolean(disguise != null);
        if (disguise == null) return;

        buffer.writeVarInt(Block.getId(disguise.state()));
        AABB bounds = disguise.bounds();
        buffer.writeDouble(bounds.minX).writeDouble(bounds.minY).writeDouble(bounds.minZ);
        buffer.writeDouble(bounds.maxX).writeDouble(bounds.maxY).writeDouble(bounds.maxZ);
    }

    public static MimicFormPacket decode(FriendlyByteBuf buffer) {
        int playerId = buffer.readVarInt();
        if (!buffer.readBoolean()) return new MimicFormPacket(playerId, null);

        var state = Block.stateById(buffer.readVarInt());
        var bounds = new AABB(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        return new MimicFormPacket(playerId, new MimicDisguise(state, bounds));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MimicBlockRenderer.sync(this));
        context.get().setPacketHandled(true);
    }
}
