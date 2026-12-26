package org.example.maniacrevolution.stamina.mixin;

import java.lang.reflect.Field;
import java.util.Map;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.item.HookItem;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemCooldowns.class)
public abstract class HookCooldownsMixin implements HookItem.PausableCooldown {
    @Shadow(aliases = "f_41515_", remap = false) @Final
    private Map<Item, ?> cooldowns;

    @Unique private static volatile Field maniacrev$startTime;
    @Unique private static Field maniacrev$endTime;

    @Override
    public void maniacrev$pauseHookCooldown() {
        Object entry = cooldowns.get(ModItems.HOOK.get());
        if (entry == null) return;

        if (maniacrev$startTime == null) {
            maniacrev$resolveCooldownFields(entry.getClass());
        }
        try {
            maniacrev$startTime.setInt(entry, maniacrev$startTime.getInt(entry) + 1);
            maniacrev$endTime.setInt(entry, maniacrev$endTime.getInt(entry) + 1);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Cannot pause the hook cooldown", exception);
        }
    }

    @Unique
    private static synchronized void maniacrev$resolveCooldownFields(Class<?> type) {
        if (maniacrev$startTime != null) return;

        // The development and production names differ, and these fields cannot be aliased by Mixin.
        maniacrev$endTime = ObfuscationReflectionHelper.findField(type, "f_41534_");
        maniacrev$startTime = ObfuscationReflectionHelper.findField(type, "f_41533_");
    }
}
