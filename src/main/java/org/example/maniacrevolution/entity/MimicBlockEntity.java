package org.example.maniacrevolution.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;

/** Keeps the old entity ID readable in existing worlds and drops any saved disguises. */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public class MimicBlockEntity extends Entity {
    public MimicBlockEntity(EntityType<?> type, Level level) {
        super(type, level);
    }

    @SubscribeEvent
    public static void dropLegacyDisguise(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof MimicBlockEntity) event.setCanceled(true);
    }

    @Override protected void defineSynchedData() {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
