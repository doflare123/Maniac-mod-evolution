package org.example.maniacrevolution.combat;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import static org.example.maniacrevolution.testutil.TestClasses.setManiacClass;
import org.example.maniacrevolution.network.packets.Scp173InputPacket;
import org.example.maniacrevolution.network.packets.WardenCombatInputPacket;
import org.example.maniacrevolution.scp173.Scp173AbilityState;
import org.example.maniacrevolution.scp173.Scp173GameplayManager;
import org.example.maniacrevolution.scp173.Scp173Manager;
import org.example.maniacrevolution.warden.WardenCombatCycle;
import org.example.maniacrevolution.warden.WardenCombatManager;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class MeleeCooldownGameTests {
    private enum Outcome { AIR, OUT_OF_RANGE, WALL, HIT, INVULNERABLE, CANCELLED_ATTACK, MINE }

    @GameTest(template = "scp173_empty", batch = "melee_cooldowns", timeoutTicks = 40)
    public static void bothManiacsOnlyGetShortRecoveryForCleanMisses(GameTestHelper h) {
        for (int classId : new int[]{9, 13}) {
            for (Outcome outcome : Outcome.values()) {
                try (var s = new Scenario(h, classId)) {
                    String label = "class " + classId + ", " + outcome + ": ";
                    switch (outcome) {
                        case AIR -> s.victim.setPos(s.attacker.position().add(8, 0, 0));
                        case OUT_OF_RANGE -> s.victim.setPos(s.attacker.position().add(0, 0, 5));
                        case WALL -> s.wall(Blocks.STONE);
                        case INVULNERABLE -> s.victim.setInvulnerable(true);
                        default -> { }
                    }
                    Consumer<AttackEntityEvent> cancel = event -> {
                        if (outcome == Outcome.CANCELLED_ATTACK && event.getEntity() == s.attacker) event.setCanceled(true);
                    };
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, AttackEntityEvent.class, cancel);
                    try {
                        if (classId == 13) h.assertTrue(!Scp173Manager.held(s.attacker), label + "survivor looks away");
                        if (outcome == Outcome.MINE) {
                            h.assertTrue(s.mineAttack(), label + "mine strike is accepted");
                        } else {
                            s.strike();
                        }
                        boolean miss = outcome == Outcome.AIR || outcome == Outcome.OUT_OF_RANGE || outcome == Outcome.WALL;
                        int expected = miss ? 30 : 100;
                        long now = h.getLevel().getGameTime();
                        h.assertTrue(s.cooldown(now) == expected, label + "server selects the correct recovery");
                        h.assertTrue(s.cooldown(now + expected - 1) == 1 && s.cooldown(now + expected) == 0,
                                label + "recovery expires at the exact tick boundary");
                        h.assertTrue(outcome == Outcome.HIT ? s.victim.getHealth() < 20 : s.victim.getHealth() == 20,
                                label + "only the successful body strike deals damage");

                        s.wall(Blocks.AIR);
                        s.victim.setPos(s.attacker.position().add(0, 0, 2));
                        s.victim.invulnerableTime = 0;
                        float health = s.victim.getHealth();
                        s.strike();
                        h.assertTrue(s.cooldown(now) == expected && s.victim.getHealth() == health,
                                label + "repeated input during recovery cannot strike a newly available target");
                    } finally {
                        MinecraftForge.EVENT_BUS.unregister(cancel);
                    }
                }
            }
        }
        h.succeed();
    }

    private static final class Scenario implements AutoCloseable {
        final GameTestHelper h;
        final int classId;
        final Score phase;
        final int oldPhase;
        final FakePlayer attacker, victim;

        Scenario(GameTestHelper h, int classId) {
            this.h = h;
            this.classId = classId;
            var board = h.getLevel().getScoreboard();
            var objective = board.getObjective("phaseGame");
            if (objective == null) objective = board.addObjective("phaseGame", ObjectiveCriteria.DUMMY,
                    Component.literal("phase"), ObjectiveCriteria.RenderType.INTEGER);
            phase = board.getOrCreatePlayerScore("game", objective);
            oldPhase = phase.getScore();
            phase.setScore(1);
            wall(Blocks.AIR);
            attacker = player("maniac", 2);
            victim = player("survivors", 4);
            setManiacClass(attacker, classId);
        }

        private FakePlayer player(String teamName, int z) {
            var p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(),
                    "mc_" + UUID.randomUUID().toString().substring(0, 8))) {
                @Override public boolean isInvulnerableTo(DamageSource source) { return isInvulnerable(); }
                @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player target) { return true; }
            };
            p.setGameMode(GameType.SURVIVAL);
            var pos = h.absolutePos(new BlockPos(2, 2, z));
            p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            p.setYRot(0);
            p.setXRot(0);
            p.setNoGravity(true);
            var board = h.getLevel().getScoreboard();
            var team = board.getPlayerTeam(teamName);
            if (team == null) team = board.addPlayerTeam(teamName);
            board.addPlayerToTeam(p.getScoreboardName(), team);
            h.getLevel().addNewPlayer(p);
            // Opt into actual native damage instead of the new-player spawn grace period.
            net.minecraftforge.fml.util.ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class, p, 0, "f_8921_");
            return p;
        }

        void wall(net.minecraft.world.level.block.Block block) {
            h.setBlock(2, 2, 3, block);
            h.setBlock(2, 3, 3, block);
        }

        void strike() {
            if (classId == 9) WardenCombatManager.input(attacker,
                    new WardenCombatInputPacket(WardenCombatInputPacket.Action.MELEE, 0));
            else Scp173GameplayManager.input(attacker, Scp173InputPacket.Action.MELEE);
        }

        boolean mineAttack() {
            return classId == 9 ? WardenCombatManager.tryMineAttack(attacker) : Scp173GameplayManager.tryMineAttack(attacker);
        }

        private Map<?, ?> sessions() {
            try {
                var manager = classId == 9 ? WardenCombatManager.class : Scp173GameplayManager.class;
                var field = manager.getDeclaredField(classId == 9 ? "SESSIONS" : "STATUES");
                field.setAccessible(true);
                return (Map<?, ?>) field.get(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        int cooldown(long tick) {
            var session = sessions().get(attacker.getUUID());
            h.assertTrue(session != null, "accepted input creates server combat state");
            try {
                if (classId == 9) {
                    var method = session.getClass().getDeclaredMethod("cycle");
                    method.setAccessible(true);
                    return ((WardenCombatCycle) method.invoke(session)).meleeCooldown(tick);
                }
                var field = session.getClass().getDeclaredField("state");
                field.setAccessible(true);
                return ((Scp173AbilityState) field.get(session)).meleeCooldown(tick);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        @Override public void close() {
            if (classId == 13) Scp173GameplayManager.logout(new PlayerEvent.PlayerLoggedOutEvent(attacker));
            else sessions().remove(attacker.getUUID());
            for (var p : new FakePlayer[]{attacker, victim}) {
                h.getLevel().getScoreboard().removePlayerFromTeam(p.getScoreboardName());
                p.discard();
            }
            wall(Blocks.AIR);
            phase.setScore(oldPhase);
        }
    }
}
