package org.example.maniacrevolution.stamina;

import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.StaminaSyncPacket;
import org.example.maniacrevolution.stats.StatsManager;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.game.GameManager;
import org.example.maniacrevolution.warden.WardenMovementManager;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public final class StaminaManager {
    private static final String SAVE_KEY = "maniacrev:stamina";
    private static final int SYNC_INTERVAL = 4;
    private static final int RESYNC_INTERVAL = 20;
    private static final double STATIONARY_DISTANCE_SQR = 1.0E-6;
    private static final AttributeModifier SPRINT_SPEED = new AttributeModifier(
            UUID.fromString("08dcc550-f355-45e2-907b-aa645586132f"), "Maniac Revolution sprint speed",
            StaminaProfile.DEFAULT.sprintBonusPercent() / 100.0, AttributeModifier.Operation.MULTIPLY_TOTAL);
    private static final UUID MANIAC_SPRINT_SPEED = UUID.fromString("95ba13cb-564d-4ed8-9d99-0c1c04b34d06");
    private static final Map<ServerPlayer, State> STATES = new HashMap<>();

    private static final class State {
        final Stamina stamina;
        Vec3 lastPosition;
        int lastSent = -1;
        int lastSync;

        State(ServerPlayer player) {
            stamina = new Stamina(savedAmount(player));
            lastPosition = player.position();
        }
    }

    private StaminaManager() {}

    public static boolean canSprint(ServerPlayer player) {
        return !StaminaMovement.usesStamina(player) || state(player).stamina.amount() > 0;
    }

    public static boolean canJump(ServerPlayer player) {
        return !StaminaMovement.usesStamina(player) || state(player).stamina.amount() >= jumpCost(player);
    }

    public static boolean tryJump(ServerPlayer player) {
        if (!StaminaMovement.usesStamina(player)) return true;
        return !DashMovement.isMoving(player) && spend(player, jumpCost(player), false);
    }

    static boolean tryDash(ServerPlayer player) {
        return spend(player, dashCost(player), true);
    }

    public static void restore(ServerPlayer player) {
        State state = state(player);
        state.stamina.restore();
        store(player, state);
        sync(player, state, false);
    }

    public static int amount(ServerPlayer player) {
        State state = STATES.get(player);
        return state == null ? savedAmount(player) : state.stamina.amount();
    }

    private static int jumpCost(ServerPlayer player) {
        var profile = profile(player);
        return profile.normalized(profile.jump());
    }

    private static int dashCost(ServerPlayer player) {
        var profile = profile(player);
        return profile.normalized(profile.dash());
    }

    public static boolean canAffordDash(ServerPlayer player) {
        return state(player).stamina.amount() >= dashCost(player);
    }

    public static void notifyDenied(ServerPlayer player) {
        sync(player, state(player), true);
    }

    private static boolean spend(ServerPlayer player, int points, boolean dash) {
        State state = state(player);
        if (!state.stamina.spend(points)) {
            if (points > 0) sync(player, state, true);
            return false;
        }
        store(player, state);
        sync(player, state, false);
        StatsManager.movementStaminaSpend(player, points, state.stamina.amount(), dash);
        return true;
    }

    public static void updateSprintSpeed(ServerPlayer player) {
        updateSprintSpeed(player, profile(player));
    }

    private static StaminaProfile profile(ServerPlayer player) {
        var team = player.getTeam();
        if (team == null || !"maniac".equalsIgnoreCase(team.getName())) return StaminaProfile.DEFAULT;
        return StaminaProfile.active(GameManager.getPhaseValue(), team.getName(),
                PlayerDataManager.getSelectedClass(player, CharacterType.MANIAC));
    }

    private static void updateSprintSpeed(ServerPlayer player, StaminaProfile profile) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        boolean sprint = profile != StaminaProfile.WARDEN && player.isSprinting() && !player.isCrouching()
                && StaminaMovement.usesStamina(player) && canSprint(player);
        boolean survivor = sprint && profile == StaminaProfile.DEFAULT;
        if (!survivor && speed.hasModifier(SPRINT_SPEED)) speed.removeModifier(SPRINT_SPEED);
        if (survivor && !speed.hasModifier(SPRINT_SPEED)) speed.addTransientModifier(SPRINT_SPEED);
        var current = speed.getModifier(MANIAC_SPRINT_SPEED);
        double bonus = sprint && !survivor ? profile.sprintBonusPercent() / 100.0 : 0;
        if (current != null && current.getAmount() == bonus) return;
        if (current != null) speed.removeModifier(MANIAC_SPRINT_SPEED);
        if (bonus != 0) speed.addTransientModifier(new AttributeModifier(MANIAC_SPRINT_SPEED,
                "Maniac sprint speed", bonus, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        State state = state(player);
        Vec3 position = player.position();
        double moved = position.subtract(state.lastPosition).horizontalDistanceSqr();
        boolean stationary = moved <= STATIONARY_DISTANCE_SQR;
        state.lastPosition = position;
        int previous = state.stamina.amount();
        var profile = profile(player);
        if (StaminaMovement.usesStamina(player)) {
            boolean dashing = DashMovement.isMoving(player);
            if (!dashing) {
                boolean sprinting = player.isSprinting() && !player.isCrouching() && previous > 0;
                if (profile == StaminaProfile.WARDEN) sprinting = sprinting && !stationary && moved < 4 && WardenMovementManager.canBoost(player);
                state.stamina.tick(sprinting, player.onGround(), stationary, profile);
            }
            if (player.isSprinting() && (state.stamina.amount() == 0 || previous == 0)) player.setSprinting(false);
            if (previous != state.stamina.amount()) store(player, state);
            StatsManager.movementStaminaTick(player, previous, state.stamina.amount(), stationary, dashing);
        }
        updateSprintSpeed(player, profile);
        int amount = state.stamina.amount();
        int sinceSync = player.tickCount - state.lastSync;
        if (state.lastSent < 0 || sinceSync >= RESYNC_INTERVAL || amount != state.lastSent
                && (amount == 0 || amount == Stamina.MAX || sinceSync >= SYNC_INTERVAL)) {
            sync(player, state, false);
        }
    }

    @SubscribeEvent
    public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) state(player).lastSent = -1;
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        STATES.remove(event.getOriginal());
        var oldData = event.getOriginal().getPersistentData();
        if (!event.isWasDeath() && oldData.contains(SAVE_KEY, Tag.TAG_INT)) {
            event.getEntity().getPersistentData().putInt(SAVE_KEY, oldData.getInt(SAVE_KEY));
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        STATES.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        STATES.clear();
    }

    private static State state(ServerPlayer player) {
        return STATES.computeIfAbsent(player, State::new);
    }

    private static int savedAmount(ServerPlayer player) {
        var data = player.getPersistentData();
        if (!data.contains(SAVE_KEY, Tag.TAG_INT)) return Stamina.MAX;
        return Math.max(0, Math.min(Stamina.MAX, data.getInt(SAVE_KEY)));
    }

    private static void store(ServerPlayer player, State state) {
        player.getPersistentData().putInt(SAVE_KEY, state.stamina.amount());
    }

    private static void sync(ServerPlayer player, State state, boolean denied) {
        if (player.connection == null) return;
        state.lastSync = player.tickCount;
        state.lastSent = state.stamina.amount();
        ModNetworking.sendToPlayer(new StaminaSyncPacket(player.getId(), state.lastSent, denied), player);
    }
}
