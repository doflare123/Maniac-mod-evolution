package org.example.maniacrevolution.perk.mimic;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.downed.DownedCapability;
import org.example.maniacrevolution.network.ModNetworking;
import org.example.maniacrevolution.network.packets.MimicFormPacket;
import org.example.maniacrevolution.perk.perks.survivor.MimicPerk;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public final class MimicForm {
    private static final Map<ServerPlayer, ActiveForm> SERVER_FORMS = new IdentityHashMap<>();
    private static final Map<Player, MimicDisguise> CLIENT_FORMS = new IdentityHashMap<>();

    private MimicForm() {}

    @Nullable
    public static MimicDisguise get(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return CLIENT_FORMS.get(player);
        ActiveForm form = SERVER_FORMS.get(serverPlayer);
        return form == null ? null : form.disguise;
    }

    public static boolean isActive(UUID playerId) {
        return SERVER_FORMS.keySet().stream().anyMatch(player -> player.getUUID().equals(playerId));
    }

    public static void start(ServerPlayer player, MimicDisguise disguise, int durationTicks) {
        ActiveForm form = new ActiveForm(disguise, player.level().getGameTime() + durationTicks);
        rememberStandingPosition(player, form);
        SERVER_FORMS.put(player, form);
        player.refreshDimensions();
        sync(player, disguise);
    }

    public static void end(ServerPlayer player) {
        ActiveForm form = clear(player);
        if (form == null) return;
        sync(player, null);
        if (!player.isAlive() || player.isSpectator()) return;

        restoreSpace(player, form.lastStandingPosition);
        player.displayClientMessage(Component.translatable("message.maniacrev.mimic.ended")
                .withStyle(ChatFormatting.GRAY), true);
    }

    @Nullable
    private static ActiveForm clear(ServerPlayer player) {
        ActiveForm form = SERVER_FORMS.remove(player);
        if (form != null) player.refreshDimensions();
        return form;
    }

    private static void sync(ServerPlayer player, @Nullable MimicDisguise disguise) {
        ModNetworking.sendToTrackingPlayer(new MimicFormPacket(player.getId(), disguise), player);
    }

    public static void setClientForm(Player player, @Nullable MimicDisguise disguise) {
        MimicDisguise previous = disguise == null ? CLIENT_FORMS.remove(player) : CLIENT_FORMS.put(player, disguise);
        if (!Objects.equals(previous, disguise)) player.refreshDimensions();
    }

    public static void clearClientForms() {
        CLIENT_FORMS.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void resize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player player)) return;
        MimicDisguise disguise = get(player);
        if (disguise == null) return;

        var dimensions = disguise.dimensions();
        event.setNewSize(dimensions);
        event.setNewEyeHeight(dimensions.height * 0.9f);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        ActiveForm form = SERVER_FORMS.get(player);
        if (form == null) return;

        if (player.level().getGameTime() >= form.endTick || !player.isAlive() || player.isPassenger()
                || player.gameMode.getGameModeForPlayer() != GameType.ADVENTURE || DownedCapability.isDowned(player)
                || PlayerDataManager.get(player).getSelectedPerks().stream().noneMatch(perk -> perk.getPerk() instanceof MimicPerk)) {
            end(player);
        } else {
            rememberStandingPosition(player, form);
        }
    }

    @SubscribeEvent
    public static void startTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            MimicDisguise disguise = get(target);
            if (disguise != null) ModNetworking.sendToPlayer(new MimicFormPacket(target.getId(), disguise), viewer);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void die(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) end(player);
    }

    @SubscribeEvent
    public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && clear(player) != null) sync(player, null);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void stopServer(ServerStoppedEvent event) {
        SERVER_FORMS.clear();
    }

    private static void rememberStandingPosition(ServerPlayer player, ActiveForm form) {
        Vec3 position = player.position();
        if (fits(player, Pose.STANDING, position)) form.lastStandingPosition = position;
    }

    private static void restoreSpace(ServerPlayer player, @Nullable Vec3 lastStandingPosition) {
        if (player.level().noCollision(player, player.getBoundingBox())) return;
        if (player.getForcedPose() == null) {
            for (Pose pose : new Pose[] {Pose.STANDING, Pose.CROUCHING, Pose.SWIMMING}) {
                if (fits(player, pose, player.position())) {
                    player.setPose(pose);
                    return;
                }
            }
        }
        if (lastStandingPosition != null && fits(player, player.getPose(), lastStandingPosition)) {
            player.teleportTo(lastStandingPosition.x, lastStandingPosition.y, lastStandingPosition.z);
        }
    }

    private static boolean fits(ServerPlayer player, Pose pose, Vec3 position) {
        return player.level().noCollision(player, player.getDimensions(pose).makeBoundingBox(position));
    }

    private static final class ActiveForm {
        private final MimicDisguise disguise;
        private final long endTick;
        @Nullable private Vec3 lastStandingPosition;

        private ActiveForm(MimicDisguise disguise, long endTick) {
            this.disguise = disguise;
            this.endTick = endTick;
        }
    }
}
