package org.example.maniacrevolution;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import org.example.maniacrevolution.potion.ModPotions;

import java.util.Comparator;

public final class ModCreativeTabs {
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Maniacrev.MODID);

    static {
        TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.maniacrev.main"))
                .icon(() -> ModItems.SHOP_TOKEN.get().getDefaultInstance())
                .displayItems((parameters, output) -> {
                    ForgeRegistries.ITEMS.getEntries().stream()
                            .filter(entry -> Maniacrev.MODID.equals(entry.getKey().location().getNamespace()))
                            .sorted(Comparator.comparing(entry -> entry.getKey().location().getPath()))
                            .forEach(entry -> output.accept(entry.getValue()));

                    for (var registeredPotion : ModPotions.POTIONS.getEntries()) {
                        var potion = registeredPotion.get();
                        output.accept(PotionUtils.setPotion(Items.POTION.getDefaultInstance(), potion));
                        output.accept(PotionUtils.setPotion(Items.SPLASH_POTION.getDefaultInstance(), potion));
                    }
                })
                .build());
    }

    private ModCreativeTabs() {}

    public static void register(IEventBus eventBus) {
        TABS.register(eventBus);
    }
}
