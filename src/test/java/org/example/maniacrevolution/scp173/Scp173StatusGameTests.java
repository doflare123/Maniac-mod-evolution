package org.example.maniacrevolution.scp173;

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
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.Maniacrev;
import static org.example.maniacrevolution.testutil.TestClasses.setManiacClass;
import org.example.maniacrevolution.mana.ManaProvider;
import org.example.maniacrevolution.network.packets.Scp173InputPacket.Action;
import org.example.maniacrevolution.network.packets.Scp173StatusPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Count and decode actual outbound status payloads, rather than a diagnostic counter. */
@GameTestHolder("scp173_status_tests")
@PrefixGameTestTemplate(false)
public final class Scp173StatusGameTests {
    @GameTest(template = "scp173_empty", batch = "scp173_status", timeoutTicks = 40)
    public static void idleLobbyIsQuietAndConnectionChangesGetFreshSnapshots(GameTestHelper h) {
        try (var s = new Scenario(h, 0)) {
            for (int i = 0; i < 20; i++) s.player("sync_idle_" + i, "survivors", 2, 2);
            s.update();
            for (int tick = 0; tick < 200; tick++) s.update();
            h.assertTrue(s.connected.stream().allMatch(p -> ((Client) p).packets.size() == 1),
                    "twenty idle clients each receive exactly one initial status payload");
            var old = (Client) s.connected.get(0);
            old.discard();
            var replacement = new Client(h.getLevel(), old.getGameProfile());
            replacement.setGameMode(GameType.SURVIVAL);
            s.everyone.add(replacement);
            s.connected.set(0, replacement);
            s.update();
            h.assertTrue(replacement.packets.size() == 1, "replacement player with the same UUID receives initial state");
            s.update();
            h.assertTrue(replacement.packets.size() == 1, "replacement connection also becomes quiet");
            Scp173GameplayManager.logout(new PlayerEvent.PlayerLoggedOutEvent(replacement));
            s.update();
            h.assertTrue(replacement.packets.size() == 2, "logout invalidates the last-sent cache");
            s.connected.remove(replacement);
            s.update();
            s.connected.add(replacement);
            s.update();
            h.assertTrue(replacement.packets.size() == 3, "missing players are pruned even without a logout callback");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "scp173_status", timeoutTicks = 40)
    public static void inputHoldAndMatchEndTransitionsBypassThrottling(GameTestHelper h) {
        try (var s = new Scenario(h, 1)) {
            var statue = s.player("sync_statue", "maniac", 2, 8);
            var observer = s.player("sync_observer", "survivors", 2, 2);
            setManiacClass(statue, 13);
            statue.getCapability(ManaProvider.MANA).ifPresent(mana -> mana.setMana(100));
            s.update();
            h.assertTrue(statue.last().statue() && statue.last().held() && observer.last().blinkEnabled(),
                    "initial payload contains the active statue and observer roles");
            s.clearPackets();
            s.update();
            h.assertTrue(statue.packets.isEmpty() && observer.packets.isEmpty(), "continuous counter changes do not resend within the interval");

            observer.setYRot(180);
            s.update();
            h.assertTrue(statue.packets.size() == 1 && !statue.last().held(), "gaze release is delivered immediately");
            s.clearPackets();
            Scp173GameplayManager.input(observer, Action.BLINK);
            h.assertTrue(observer.packets.size() == 1 && observer.last().blink() == 10,
                    "accepted manual blink is sent directly from the input handler");
            Scp173GameplayManager.input(observer, Action.BLINK);
            h.assertTrue(observer.packets.size() == 1, "repeated blink input cannot create duplicate status traffic");
            s.clearPackets();
            Scp173GameplayManager.input(statue, Action.LIGHT);
            h.assertTrue(statue.packets.size() == 1 && statue.last().lightDuration() == 60,
                    "light ability activation is sent immediately");
            s.update();
            h.assertTrue(observer.packets.size() == 1 && observer.last().blackout() == 60,
                    "global darkness transition is delivered without waiting for the correction interval");
            h.assertTrue(statue.packets.size() == 1, "regular update does not duplicate the immediate ability packet");

            s.clearPackets();
            s.phase.setScore(0);
            s.update();
            h.assertTrue(statue.packets.size() == 1 && !Scp173StatusSync.active(statue.last())
                    && observer.packets.size() == 1 && !Scp173StatusSync.active(observer.last()),
                    "match end sends one explicit reset to both roles");
            for (int tick = 0; tick < 20; tick++) s.update();
            h.assertTrue(statue.packets.size() == 1 && observer.packets.size() == 1,
                    "inactive clients receive no repeated reset packets");
            h.succeed();
        }
    }

    private static final class Client extends FakePlayer {
        final List<Scp173StatusPacket> packets = new ArrayList<>();
        Client(ServerLevel level, GameProfile profile) {
            super(level, profile);
            // Forge's PLAYER distributor writes directly to Connection, whereas vanilla
            // sends through ServerGamePacketListenerImpl. Capture both outgoing paths.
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
                // Status packet ID from the checked protocol-40 registration snapshot.
                if (data.readVarInt() == 107) packets.add(Scp173StatusPacket.decode(data));
            } finally {
                data.release();
            }
        }
        Scp173StatusPacket last() { return packets.get(packets.size() - 1); }
    }

    private static final class Scenario implements AutoCloseable {
        final GameTestHelper h;
        final List<ServerPlayer> connected = new ArrayList<>();
        final List<Client> everyone = new ArrayList<>();
        final Score phase;
        final int oldPhase;
        Scenario(GameTestHelper h, int phaseValue) {
            this.h = h;
            Scp173GameplayManager.update(List.of());
            var board = h.getLevel().getScoreboard();
            var objective = board.getObjective("phaseGame");
            if (objective == null) objective = board.addObjective("phaseGame", ObjectiveCriteria.DUMMY,
                    Component.literal("phase"), ObjectiveCriteria.RenderType.INTEGER);
            phase = board.getOrCreatePlayerScore("game", objective);
            oldPhase = phase.getScore();
            phase.setScore(phaseValue);
        }
        Client player(String name, String teamName, int x, int z) {
            var p = new Client(h.getLevel(), new GameProfile(UUID.randomUUID(), name));
            p.setGameMode(GameType.SURVIVAL);
            var pos = h.absolutePos(new BlockPos(x, 2, z));
            p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            p.setYRot(0);
            p.setXRot(0);
            var board = h.getLevel().getScoreboard();
            var team = board.getPlayerTeam(teamName);
            if (team == null) team = board.addPlayerTeam(teamName);
            board.addPlayerToTeam(p.getScoreboardName(), team);
            h.getLevel().addNewPlayer(p);
            connected.add(p);
            everyone.add(p);
            return p;
        }
        void update() { Scp173GameplayManager.update(connected); }
        void clearPackets() { everyone.forEach(p -> p.packets.clear()); }
        @Override public void close() {
            Scp173GameplayManager.update(List.of());
            phase.setScore(oldPhase);
            for (var p : everyone) {
                h.getLevel().getScoreboard().removePlayerFromTeam(p.getScoreboardName());
                p.discard();
            }
        }
    }
}
