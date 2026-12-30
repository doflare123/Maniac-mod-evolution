package org.example.maniacrevolution.warden;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.downed.DownedCapability;
import org.example.maniacrevolution.downed.DownedState;
import org.example.maniacrevolution.effect.ModEffects;
import org.example.maniacrevolution.event.PenaltySlotManager;
import org.example.maniacrevolution.stamina.DashMovement;
import org.example.maniacrevolution.stamina.StaminaManager;
import org.example.maniacrevolution.stamina.StaminaProfile;
import org.example.maniacrevolution.stamina.StaminaMovement;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public final class WardenMovementManager {
    private static final UUID SPRINT_CORRECTION = UUID.fromString("3d32c03f-2050-45ae-bafd-b7e5eb707049");
    private WardenMovementManager() {}

    public static boolean canBoost(ServerPlayer player) {
        var downed = DownedCapability.get(player);
        return StaminaMovement.usesStamina(player) && player.isSprinting() && !player.isCrouching()
                && (downed == null || downed.getState() != DownedState.DOWNED)
                && !PenaltySlotManager.isInPenaltySlot(player);
    }

    /** Preserve the native sprint flag/controls, but cancel its additional 30% multiplier. */
    public static void compensateSprint(Player player) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        boolean needed = player.isSprinting()
                && (player.hasEffect(ModEffects.WARDEN_WEIGHT.get()) || player.hasEffect(ModEffects.WARDEN_BURST.get()));
        if (needed && speed.getModifier(SPRINT_CORRECTION) == null)
            speed.addTransientModifier(new AttributeModifier(SPRINT_CORRECTION, "Warden native sprint compensation",
                    1.0 / 1.3 - 1, AttributeModifier.Operation.MULTIPLY_TOTAL));
        else if (!needed) speed.removeModifier(SPRINT_CORRECTION);
    }
    @SubscribeEvent public static void beforeMove(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) compensateSprint(player);
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        if (WardenCombatManager.active(player)) {
            setPace(player, canBoost(player) && StaminaManager.canSprint(player) && !DashMovement.isMoving(player));
        } else {
            // Clear class effects when leaving a match or loading a saved player.
            player.removeEffect(ModEffects.WARDEN_WEIGHT.get());
            player.removeEffect(ModEffects.WARDEN_BURST.get());
        }
        compensateSprint(player);
    }

    private static void setPace(ServerPlayer player, boolean boost) {
        var wanted = boost ? ModEffects.WARDEN_BURST.get() : ModEffects.WARDEN_WEIGHT.get();
        var other = boost ? ModEffects.WARDEN_WEIGHT.get() : ModEffects.WARDEN_BURST.get();
        player.removeEffect(other);
        int amplifier = boost ? StaminaProfile.WARDEN.sprintBonusPercent() - 1 : 9;
        var current = player.getEffect(wanted);
        if (current != null && current.isInfiniteDuration() && current.getAmplifier() == amplifier && !current.isVisible() && current.showIcon()) return;
        player.removeEffect(wanted);
        player.addEffect(new MobEffectInstance(wanted, -1, amplifier, false, false, true));
    }
}
