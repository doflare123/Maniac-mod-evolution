package org.example.maniacrevolution.stamina.mixin;

import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.example.maniacrevolution.event.ItemDropEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public abstract class PlayerDropMixin {
    @Inject(method = {"drop(Z)Z", "m_182294_(Z)Z"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void maniacrev$blockHotbarDrop(boolean wholeStack, CallbackInfoReturnable<Boolean> ci) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!ItemDropEvents.blocksManualDrop(player)) return;

        // Клиент уже убрал предмет из руки. Восстанавливаем выбранный слот по индексу инвентаря.
        var inventory = player.getInventory();
        player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, inventory.selected, inventory.getSelected()));
        ci.setReturnValue(false);
    }
}

@Mixin(AbstractContainerMenu.class)
abstract class MenuDropMixin {
    @Inject(method = {"clicked", "m_150399_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void maniacrev$blockMenuDrop(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        boolean outsideClick = type == ClickType.PICKUP && slot == AbstractContainerMenu.SLOT_CLICKED_OUTSIDE;
        if ((type == ClickType.THROW || outsideClick) && player instanceof ServerPlayer serverPlayer
                && ItemDropEvents.blocksManualDrop(serverPlayer)) {
            ci.cancel();
        }
    }
}
