package org.example.maniacrevolution.stamina.mixin;

import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.item.HookItem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ItemCooldowns.class)
public abstract class HookCooldownsMixin implements HookItem.PausableCooldown {
    @Shadow(aliases = "f_41515_", remap = false) @Final
    private Map<Item, ?> cooldowns;

    @Override
    public void maniacrev$pauseHookCooldown() {
        Object entry = cooldowns.get(ModItems.HOOK.get());
        if (entry != null) ((HookItem.PausableCooldown) entry).maniacrev$pauseHookCooldown();
    }
}

@Mixin(targets = "net.minecraft.world.item.ItemCooldowns$CooldownInstance")
abstract class HookCooldownEntryMixin implements HookItem.PausableCooldown {
    @Shadow(aliases = "f_41533_", remap = false) @Final @Mutable
    int startTime;
    @Shadow(aliases = "f_41534_", remap = false) @Final @Mutable
    int endTime;

    @Override
    public void maniacrev$pauseHookCooldown() {
        startTime++;
        endTime++;
    }
}
