package org.example.maniacrevolution.effect;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.entity.BloodMarkerEntity;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Эффект "Открытая рана"
 * Заставляет жертву оставлять кровавый след на земле в виде облаков частиц
 */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public class OpenWoundEffect extends MobEffect {

    private static final int PARTICLE_SPAWN_INTERVAL = 30;
    // Храним последние позиции следов для каждой сущности
    private static final Map<LivingEntity, BlockPos> lastTrailPositions = new WeakHashMap<>();

    public OpenWoundEffect() {
        super(MobEffectCategory.HARMFUL, 0x8B0000); // Темно-красный цвет
    }

    @Override
    public void applyEffectTick(LivingEntity entity, int amplifier) {
        if (entity.level().isClientSide) return;

        // Получаем текущую длительность эффекта
        int duration = entity.getEffect(this) != null ?
                entity.getEffect(this).getDuration() : 0;

        // Вычисляем, сколько тиков прошло с начала эффекта
        int totalDuration = 200; // 10 секунд
        int ticksSinceStart = totalDuration - duration;

        if (ticksSinceStart % PARTICLE_SPAWN_INTERVAL == 0) {
            createBloodTrail(entity);
        }
    }

    /**
     * Создаёт кровавый след на земле, используя BloodMarkerEntity
     */
    private void createBloodTrail(LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel serverLevel)) return;

        Vec3 pos = entity.position();
        BlockPos blockPos = entity.blockPosition();

        // Проверяем, не создавали ли мы недавно след на этой позиции
        BlockPos lastPos = lastTrailPositions.get(entity);
        if (lastPos != null && lastPos.equals(blockPos)) {
            return; // Не спавним следы на той же позиции
        }

        // Находим поверхность под игроком
        BlockPos groundPos = findGroundPosition(entity, blockPos);
        if (groundPos == null) return;

        double groundY = groundPos.getY() + 1.02; // Чуть выше поверхности блока

        // Создаём маркер крови на земле
        BloodMarkerEntity marker = new BloodMarkerEntity(
                serverLevel,
                pos.x,
                groundY,
                pos.z
        );

        // Спавним маркер в мир
        if (serverLevel.addFreshEntity(marker)) {
            lastTrailPositions.put(entity, blockPos);
        }
    }

    /**
     * Находит позицию земли под сущностью
     */
    private BlockPos findGroundPosition(LivingEntity entity, BlockPos startPos) {
        // Проверяем блоки вниз до 5 блоков
        for (int i = 0; i <= 5; i++) {
            BlockPos checkPos = startPos.below(i);
            BlockState state = entity.level().getBlockState(checkPos);

            // Если нашли твердый блок
            if (!state.isAir() && state.isSolid()) {
                return checkPos;
            }
        }
        return null; // Не нашли землю
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        // Вызывается каждый тик
        return true;
    }

    @Override
    public boolean isInstantenous() {
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffectRemoved(MobEffectEvent.Remove event) {
        if (!event.getEntity().level().isClientSide() && event.getEffect() == ModEffects.OPEN_WOUND.get()) {
            lastTrailPositions.remove(event.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffectExpired(MobEffectEvent.Expired event) {
        var effect = event.getEffectInstance();
        if (!event.getEntity().level().isClientSide() && effect != null && effect.getEffect() == ModEffects.OPEN_WOUND.get()) {
            lastTrailPositions.remove(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity entity) {
            lastTrailPositions.remove(entity);
        }
    }
}
