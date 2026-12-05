package org.example.maniacrevolution.scp173;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.example.maniacrevolution.stamina.DashMovement;
import org.example.maniacrevolution.stamina.StaminaManager;

/** Gate decoded vanilla movement before the vanilla listener. No reflection or mixin mappings. */
public final class Scp173MovementGate extends ChannelInboundHandlerAdapter {
    private static final String NAME = "maniacrev_scp173_movement";
    private static final ThreadLocal<JumpBaseline> PACKET_JUMP = new ThreadLocal<>();
    private final ServerGamePacketListenerImpl listener;
    private Scp173MovementGate(ServerGamePacketListenerImpl listener) { this.listener = listener; }

    public static void install(ServerGamePacketListenerImpl listener) {
        var channel = listener.connection.channel();
        channel.eventLoop().execute(() -> {
            if (channel.isActive() && channel.pipeline().get(NAME) == null)
                channel.pipeline().addBefore("packet_handler", NAME, new Scp173MovementGate(listener));
        });
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
        if (!(message instanceof ServerboundMovePlayerPacket || message instanceof ServerboundMoveVehiclePacket
                || message instanceof ServerboundPlayerInputPacket || isSprintCommand(message))) {
            super.channelRead(ctx, message);
            return;
        }
        // Match vanilla's main-thread enqueue. Never inspect players/worlds on Netty's thread.
        listener.player.getServer().execute(() -> {
            if (!listener.connection.isConnected()) return;
            if (message instanceof ServerboundPlayerCommandPacket sprint) {
                var player = listener.player;
                if (sprint.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) {
                    if (DashMovement.isMoving(player)) return;
                    if (!StaminaManager.canSprint(player)) {
                        StaminaManager.notifyDenied(player);
                        return;
                    }
                }
                listener.handlePlayerCommand(sprint);
                StaminaManager.updateSprintSpeed(player);
                return;
            }
            // listener survives respawn; the player instance does not.
            Object accepted = filter(listener.player, message);
            if (accepted == null) return;
            // Call on the server thread directly: fireChannelRead here would bounce back to
            // Netty and enqueue again, letting later ability packets overtake this movement.
            // The vanilla listener still owns validation, accounting and teleport acknowledgements.
            if (accepted instanceof ServerboundMovePlayerPacket move) handleMove(listener, move);
            else if (accepted instanceof ServerboundPlayerInputPacket input) listener.handlePlayerInput(input);
            else if (accepted instanceof ServerboundMoveVehiclePacket vehicle) listener.handleMoveVehicle(vehicle);
        });
    }

    private static boolean isSprintCommand(Object message) {
        return message instanceof ServerboundPlayerCommandPacket command
                && (command.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING
                || command.getAction() == ServerboundPlayerCommandPacket.Action.STOP_SPRINTING);
    }

    static void handleMove(ServerGamePacketListenerImpl listener, ServerboundMovePlayerPacket move) {
        var p = listener.player;
        boolean serverPhysics = Scp173Manager.held(p);
        boolean mayfly = p.getAbilities().mayfly;
        // Held packets report the current server position, not a client falling delta. Mark
        // this validation as server-owned so vanilla does not mistake it for illegal hovering.
        // This flag is never sent to the client and is restored before any subsequent packet.
        if (serverPhysics) p.getAbilities().mayfly = true;
        // Client positions already implement an ordinary free jump. Vanilla also deposits a
        // server-side sprint kick and upward jump velocity, which would later look like a perk
        // impulse when taking ownership of physics. Remove ONLY that deposit at the jump hook.
        boolean ordinaryJump = Scp173Manager.active(p) && p.onGround() && !move.isOnGround()
                && move.getY(p.getY()) > p.getY();
        if (ordinaryJump) PACKET_JUMP.set(new JumpBaseline(p, p.getDeltaMovement()));
        var before = p.position();
        try {
            listener.handleMovePlayer(move);
            if (!serverPhysics && move.hasPosition()) Scp173GameplayManager.recordMovement(p, before);
        }
        finally {
            if (ordinaryJump) PACKET_JUMP.remove();
            if (serverPhysics) p.getAbilities().mayfly = mayfly;
        }
    }

    static void packetJump(net.minecraft.world.entity.LivingEntity entity) {
        var baseline = PACKET_JUMP.get();
        if (baseline != null && baseline.player == entity) entity.setDeltaMovement(baseline.velocity);
    }

    private record JumpBaseline(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.phys.Vec3 velocity) {}

    static Object filter(net.minecraft.server.level.ServerPlayer p, Object message) {
        if (message instanceof ServerboundMovePlayerPacket move && (!Double.isFinite(move.getX(p.getX()))
                || !Double.isFinite(move.getY(p.getY())) || !Double.isFinite(move.getZ(p.getZ()))
                || !Float.isFinite(move.getYRot(p.getYRot())) || !Float.isFinite(move.getXRot(p.getXRot()))))
            return message; // Vanilla rejects invalid movement before a mod cooldown can issue a correction.
        if (message instanceof ServerboundMovePlayerPacket && DashMovement.isMoving(p)) return null;
        boolean jumpBlocked = org.example.maniacrevolution.util.PlayerModeUtil.isSurvivalOrAdventure(p)
                && p.hasEffect(org.example.maniacrevolution.effect.ModEffects.JUMP_COOLDOWN.get());
        boolean jumpDeniedByStamina = message instanceof ServerboundMovePlayerPacket && !StaminaManager.canJump(p);
        if ((Scp173Manager.active(p) || jumpBlocked || jumpDeniedByStamina)
                && !Scp173Manager.held(p) && message instanceof ServerboundMovePlayerPacket move
                && p.onGround() && move.getY(p.getY()) > p.getY() + 1.0e-6 && p.getDeltaMovement().y <= 0
                && !p.onClimbable() && !p.isInWaterOrBubble() && !p.isInLava()) {
            var shifted = p.getBoundingBox().move(move.getX(p.getX()) - p.getX(), move.getY(p.getY()) - p.getY(),
                    move.getZ(p.getZ()) - p.getZ());
            // Stepping onto a supported block is not a jump. A forged onGround flag must not
            // bypass the cooldown for rising into unsupported space; external upward velocity is exempt.
            boolean supported = !p.level().noCollision(p, shifted.move(0, -0.05, 0));
            if (!supported && (jumpBlocked || jumpDeniedByStamina || !Scp173GameplayManager.permitClientJump(p))) {
                if (jumpDeniedByStamina && !jumpBlocked) StaminaManager.notifyDenied(p);
                p.connection.teleport(p.getX(), p.getY(), p.getZ(), move.getYRot(p.getYRot()), move.getXRot(p.getXRot()));
                return null;
            }
        }
        if (!Scp173Manager.held(p)) return message;
        if (message instanceof ServerboundMoveVehiclePacket) return null;
        if (message instanceof ServerboundMovePlayerPacket)
            return new ServerboundMovePlayerPacket.PosRot(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.onGround());
        return new ServerboundPlayerInputPacket(0, 0, false, false);
    }
}
