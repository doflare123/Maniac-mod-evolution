package org.example.maniacrevolution.death;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.Maniacrev;
import static org.example.maniacrevolution.testutil.TestClasses.setManiacClass;
import org.example.maniacrevolution.network.packets.SelectiveGlowPacket;
import org.example.maniacrevolution.util.SelectiveGlowingEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("death_sense_tests")
@PrefixGameTestTemplate(false)
public final class DeathSenseGameTests {
    @GameTest(template = "scp173_empty", batch = "death_sense", timeoutTicks = 40)
    public static void healthThresholdUsesCurrentMaximumAndOutlineIsPrivate(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            var death = s.player("death_health", "maniac");
            var target = s.player("death_wounded", "survivors");
            var bystander = s.player("death_bystander", "survivors");
            setManiacClass(death, 10);
            target.setPos(death.position().add(0, 0, 4));
            h.setBlock(new BlockPos(2, 2, 4), Blocks.STONE);
            h.setBlock(new BlockPos(2, 3, 4), Blocks.STONE);
            target.setHealth(10);
            s.update();
            s.glow(target, death, false, "exactly half of 20 HP is not wounded enough");
            target.setHealth(9.9f);
            s.update();
            s.glow(target, death, true, "less than half is visible through a wall");
            h.assertTrue(death.packets.size() == 1 && death.packets.get(0).enabled(), "one enable packet goes to Death");
            h.assertTrue(target.packets.isEmpty() && bystander.packets.isEmpty(), "no outline packet goes to other players");
            h.assertTrue(!target.hasEffect(MobEffects.GLOWING) && !target.isCurrentlyGlowing(), "no public glowing effect or metadata");
            for (int i = 0; i < 50; i++) s.update();
            h.assertTrue(death.packets.size() == 1, "steady passive does not spam packets");

            var max = target.getAttribute(Attributes.MAX_HEALTH);
            max.addTransientModifier(new AttributeModifier(UUID.randomUUID(), "revive health penalty", -10,
                    AttributeModifier.Operation.ADDITION));
            h.assertTrue(target.getMaxHealth() == 10, "revived maximum is 10 HP");
            target.setHealth(6);
            s.update();
            s.glow(target, death, false, "6 HP out of 10 is above half despite being below 10");
            target.setHealth(5);
            s.update();
            s.glow(target, death, false, "5 out of 10 is exactly half");
            target.setHealth(4.9f);
            s.update();
            s.glow(target, death, true, "below 5 out of 10 is visible");
            target.setHealth(5);
            s.update();
            s.glow(target, death, false, "healing to half immediately removes the passive");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "death_sense", timeoutTicks = 40)
    public static void rangeRolesModesDimensionsAndLifecycleRestrictDetection(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            var death = s.player("death_roles", "maniac");
            var target = s.player("death_range", "survivors");
            setManiacClass(death, 10);
            target.setHealth(1);
            target.setPos(death.position().add(0, 0, 7));
            s.update();
            s.glow(target, death, true, "7 block boundary is inclusive");
            target.setPos(death.position().add(0, 0, 7.01));
            s.update();
            s.glow(target, death, false, "outside the radius is hidden");
            target.setPos(death.position().add(0, 0, 2));
            for (var mode : new GameType[]{GameType.CREATIVE, GameType.SPECTATOR}) {
                target.setGameMode(mode);
                s.update();
                s.glow(target, death, false, "creative and spectator targets are excluded");
                target.setGameMode(GameType.SURVIVAL);
                death.setGameMode(mode);
                s.update();
                s.glow(target, death, false, "creative and spectator Death cannot detect");
                death.setGameMode(GameType.SURVIVAL);
            }
            target.setGameMode(GameType.ADVENTURE);
            s.update();
            s.glow(target, death, true, "adventure target is eligible");
            s.team(target, "maniac");
            s.update();
            s.glow(target, death, false, "maniacs are not targets");
            s.team(target, "survivors");
            s.team(death, "survivors");
            s.update();
            s.glow(target, death, false, "selected Death class on a survivor does not activate the passive");
            s.team(death, "maniac");
            setManiacClass(death, 9);
            s.update();
            s.glow(target, death, false, "other maniac classes cannot detect");
            setManiacClass(death, 10);
            for (int phase : new int[]{1, 2, 3, 0, 4}) {
                s.phase.setScore(phase);
                s.update();
                s.glow(target, death, phase >= 1 && phase <= 3, "passive follows active match phases");
            }
            s.phase.setScore(1);
            var elsewhere = s.player("death_other_world", "survivors", h.getLevel().getServer().getLevel(Level.NETHER));
            elsewhere.setPos(death.position());
            elsewhere.setHealth(1);
            s.update();
            s.glow(elsewhere, death, false, "matching coordinates in another dimension stay hidden");
            s.glow(target, death, true, "same dimension target remains visible");
            DeathSenseManager.logout(new PlayerEvent.PlayerLoggedOutEvent(death));
            s.glow(target, death, false, "viewer logout clears the passive");
            s.update();
            DeathSenseManager.logout(new PlayerEvent.PlayerLoggedOutEvent(target));
            s.glow(target, death, false, "target logout clears the passive");
            target.setHealth(0);
            s.update();
            s.glow(target, death, false, "dead players are not detected");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "death_sense", timeoutTicks = 40)
    public static void passiveAndOtherOutlineSourcesDoNotCancelEachOther(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            var death = s.player("death_sources", "maniac");
            var target = s.player("death_source_target", "survivors");
            setManiacClass(death, 10);
            target.setHealth(2);
            SelectiveGlowingEffect.addGlowing(target, death, 200);
            s.update();
            target.setHealth(20);
            s.update();
            s.glow(target, death, true, "healing removes only the passive, preserving an existing ability");
            h.assertTrue(death.packets.size() == 1, "removing one of two sources sends no disable packet");
            SelectiveGlowingEffect.removeGlowing(target, death);
            s.glow(target, death, false, "last source removal disables the outline");
            target.setHealth(2);
            s.update();
            SelectiveGlowingEffect.addGlowing(target, death, 200);
            SelectiveGlowingEffect.removeGlowing(target, death);
            s.glow(target, death, true, "removing a normal ability preserves the passive");
            s.phase.setScore(0);
            s.update();
            s.glow(target, death, false, "match end removes the final passive source");
            s.phase.setScore(1);
            s.update();
            var replacement = new Client(h.getLevel(), target.getGameProfile());
            replacement.setGameMode(GameType.SURVIVAL);
            replacement.setPos(target.position());
            replacement.setHealth(2);
            s.players.remove(target);
            s.players.add(replacement);
            s.update();
            s.glow(replacement, death, true, "respawned target with the same UUID is visible on the first update");
            s.players.add(target); // Also clean up the discarded test instance.
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "death_sense_tick", timeoutTicks = 60)
    public static void realServerTicksRefreshAndExpireIndependentSources(GameTestHelper h) {
        var s = new Scenario(h);
        try {
            var death = s.player("death_tick", "maniac");
            var target = s.player("death_tick_target", "survivors");
            setManiacClass(death, 10);
            target.setHealth(2);
            s.connect(death);
            s.connect(target);
            s.update();
            SelectiveGlowingEffect.addGlowing(target, death, 1);
            h.runAfterDelay(5, () -> {
                try {
                    s.glow(target, death, true, "expired generic source does not cancel the refreshed passive");
                    h.assertTrue(death.packets.size() == 1, "real ticks keep the active outline without duplicate packets");
                    target.setHealth(20);
                    h.runAfterDelay(3, () -> {
                        try {
                            s.glow(target, death, false, "real tick handler removes a healed target");
                            h.assertTrue(death.packets.size() == 2 && !death.packets.get(1).enabled(), "one disable packet after healing");
                            h.succeed();
                        } finally {
                            s.close();
                        }
                    });
                } catch (RuntimeException | Error failure) {
                    s.close();
                    throw failure;
                }
            });
        } catch (RuntimeException | Error failure) {
            s.close();
            throw failure;
        }
    }

    private static final class Client extends FakePlayer {
        final List<SelectiveGlowPacket> packets = new ArrayList<>();

        Client(ServerLevel level, String name) {
            this(level, new GameProfile(UUID.randomUUID(), name));
        }

        Client(ServerLevel level, GameProfile profile) {
            super(level, profile);
            var network = new Connection(PacketFlow.SERVERBOUND) {
                @Override public void send(Packet<?> packet) { capture(packet); }
            };
            connection = new ServerGamePacketListenerImpl(level.getServer(), network, this) {
                @Override public void send(Packet<?> packet) { capture(packet); }
            };
        }

        private void capture(Packet<?> packet) {
            if (!(packet instanceof ClientboundCustomPayloadPacket payload)
                    || !payload.getIdentifier().equals(Maniacrev.loc("main"))) return;
            var data = new FriendlyByteBuf(payload.getData().copy());
            try {
                // Existing protocol-40 registration, unchanged by the passive.
                if (data.readVarInt() == 76) packets.add(SelectiveGlowPacket.decode(data));
            } finally {
                data.release();
            }
        }
    }

    private static final class Scenario implements AutoCloseable {
        final GameTestHelper h;
        final List<ServerPlayer> players = new ArrayList<>();
        final List<ServerPlayer> online;
        final Map<UUID, ServerPlayer> byId;
        final Score phase;
        final int oldPhase;

        @SuppressWarnings("unchecked")
        Scenario(GameTestHelper h) {
            this.h = h;
            try {
                var list = h.getLevel().getServer().getPlayerList();
                var playersField = PlayerList.class.getDeclaredField("players");
                var idsField = PlayerList.class.getDeclaredField("playersByUUID");
                playersField.setAccessible(true);
                idsField.setAccessible(true);
                online = (List<ServerPlayer>) playersField.get(list);
                byId = (Map<UUID, ServerPlayer>) idsField.get(list);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            DeathSenseManager.update(List.of());
            var board = h.getLevel().getScoreboard();
            var objective = board.getObjective("phaseGame");
            if (objective == null) objective = board.addObjective("phaseGame", ObjectiveCriteria.DUMMY,
                    Component.literal("phase"), ObjectiveCriteria.RenderType.INTEGER);
            phase = board.getOrCreatePlayerScore("game", objective);
            oldPhase = phase.getScore();
            phase.setScore(1);
        }

        Client player(String name, String teamName) { return player(name, teamName, h.getLevel()); }

        Client player(String name, String teamName, ServerLevel level) {
            var player = new Client(level, name);
            player.setGameMode(GameType.SURVIVAL);
            var pos = h.absolutePos(new BlockPos(2, 2, 2));
            player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            player.setNoGravity(true);
            team(player, teamName);
            players.add(player);
            return player;
        }

        void team(ServerPlayer player, String name) {
            var board = player.getScoreboard();
            var team = board.getPlayerTeam(name);
            if (team == null) team = board.addPlayerTeam(name);
            board.addPlayerToTeam(player.getScoreboardName(), team);
        }

        void update() { DeathSenseManager.update(players); }

        void connect(ServerPlayer player) {
            online.add(player);
            byId.put(player.getUUID(), player);
        }

        void glow(ServerPlayer target, ServerPlayer viewer, boolean expected, String message) {
            h.assertTrue(SelectiveGlowingEffect.isGlowing(target, viewer) == expected, message);
        }

        @Override public void close() {
            DeathSenseManager.update(List.of());
            phase.setScore(oldPhase);
            for (var player : players) {
                SelectiveGlowingEffect.onPlayerLogout(player);
                online.remove(player);
                byId.remove(player.getUUID());
                player.getScoreboard().removePlayerFromTeam(player.getScoreboardName());
                player.discard();
            }
        }
    }
}
