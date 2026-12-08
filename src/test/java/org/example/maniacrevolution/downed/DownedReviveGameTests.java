package org.example.maniacrevolution.downed;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.util.ManiacDamageAttribution;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class DownedReviveGameTests {
    @GameTest(template = "scp173_empty", batch = "downed_revive", timeoutTicks = 40)
    public static void damageResetsNormalAndMedicRevivesAndResumesDeathTimer(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            s.start(s.otherHelper, s.otherTarget, 17);
            for (int classId : new int[]{0, 5}) {
                s.survivorClass(s.helper).setScore(classId);
                int required = classId == 5 ? DownedData.MEDIC_REVIVE_TICKS : DownedData.NORMAL_REVIVE_TICKS;
                s.start(s.helper, s.target, required - 1);
                DownedData data = DownedCapability.get(s.target);
                h.assertTrue(data.getRequiredReviveTicks() == required, "normal/medic duration is unchanged");
                int elapsed = data.getDownedTicksElapsed();
                s.hit(s.helper.damageSources().playerAttack(s.maniac), 2);
                h.assertTrue(s.helper.getHealth() < 20, "maniac attack deals real damage");
                s.assertInterrupted();
                h.assertTrue(data.getDownedTicksElapsed() == elapsed, "interruption preserves the remaining lifetime");
                s.tickTarget();
                h.assertTrue(data.getDownedTicksElapsed() == elapsed + 1, "death timer resumes on the next tick");
                h.assertTrue(data.getState() == DownedState.DOWNED, "nearly finished rescue did not complete");
                DownedData other = DownedCapability.get(s.otherTarget);
                h.assertTrue(s.otherHelper.getUUID().equals(other.getReviverUUID())
                        && other.getReviveProgressTicks() == 17, "another helper's rescue is unaffected");

                s.start(s.helper, s.target, 0);
                s.tickTarget();
                h.assertTrue(s.helper.getUUID().equals(data.getReviverUUID()) && data.getReviveProgressTicks() == 1,
                        "holding interact can immediately restart from zero");
                h.assertTrue(data.getDownedTicksElapsed() == elapsed + 1, "a new rescue pauses the timer again");
            }
            s.hit(s.helper.damageSources().playerAttack(s.maniac), 100);
            s.assertInterrupted();
            h.assertTrue(DownedCapability.isDowned(s.helper), "a knockdown hit also interrupts the helper's rescue");
            MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(s.helper, InteractionHand.MAIN_HAND, s.target));
            s.assertInterrupted();

            DownedData targetData = DownedCapability.get(s.target);
            targetData.setReviverUUID(s.helper.getUUID());
            targetData.setReviveProgressTicks(25);
            targetData.setLastReviveInteractTick(h.getLevel().getServer().getTickCount());
            int elapsed = targetData.getDownedTicksElapsed();
            s.tickTarget();
            s.assertInterrupted();
            h.assertTrue(targetData.getDownedTicksElapsed() == elapsed + 1,
                    "a stale rescue by an incapacitated helper is cancelled instead of pausing the death timer");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "downed_revive", timeoutTicks = 40)
    public static void environmentalFriendlyCancelledAndZeroDamageKeepRescue(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            s.start(s.helper, s.target, 25);
            s.hit(s.helper.damageSources().fall(), 1);
            h.assertTrue(s.helper.getHealth() < 20, "fall damage reaches the native damage path");
            s.assertProgress(25, "fall damage does not interrupt");
            s.hit(s.helper.damageSources().playerAttack(s.otherHelper), 1);
            h.assertTrue(s.helper.getHealth() < 20, "friendly damage reaches the native damage path");
            s.assertProgress(25, "survivor damage does not interrupt");

            MinecraftForge.EVENT_BUS.post(new LivingDamageEvent(s.helper,
                    s.helper.damageSources().playerAttack(s.maniac), 0));
            s.assertProgress(25, "zero final damage does not interrupt");

            Consumer<LivingDamageEvent> cancel = event -> {
                if (event.getEntity() == s.helper) event.setCanceled(true);
            };
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LivingDamageEvent.class, cancel);
            try {
                s.hit(s.helper.damageSources().playerAttack(s.maniac), 2);
                h.assertTrue(s.helper.getHealth() == 20, "cancelled final damage does not reduce health");
                s.assertProgress(25, "cancelled damage does not interrupt");
            } finally {
                MinecraftForge.EVENT_BUS.unregister(cancel);
            }
            s.helper.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20, 4));
            s.hit(s.helper.damageSources().playerAttack(s.maniac), 2);
            h.assertTrue(s.helper.getHealth() == 20, "fully resisted damage does not reduce health");
            s.assertProgress(25, "fully resisted damage does not interrupt");
            s.helper.removeEffect(MobEffects.DAMAGE_RESISTANCE);

            DownedEventHandler.SYSTEM_ENABLED = false;
            s.hit(s.helper.damageSources().playerAttack(s.maniac), 2);
            s.assertProgress(25, "disabled downed system does not interrupt");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "downed_revive", timeoutTicks = 40)
    public static void projectileAndAttributedPeriodicDamageInterrupt(GameTestHelper h) {
        try (var s = new Scenario(h)) {
            s.start(s.helper, s.target, 25);
            var projectile = new Snowball(h.getLevel(), s.maniac);
            try {
                s.hit(s.helper.damageSources().thrown(projectile, s.maniac), 0.5f);
                s.assertInterrupted();
            } finally {
                projectile.discard();
            }

            s.start(s.helper, s.target, 25);
            s.prepareDamage();
            ManiacDamageAttribution.hurtWithSource(s.helper, s.maniac.getUUID(), () -> {
                boolean damaged = s.helper.hurt(s.helper.damageSources().magic(), 1);
                h.assertTrue(ManiacDamageAttribution.peekResponsibleManiac(s.helper, s.helper.damageSources().magic()) == s.maniac,
                        "interrupting a rescue does not consume damage attribution needed by other handlers");
                return damaged;
            });
            s.assertInterrupted();
            s.start(s.helper, s.target, 25);
            s.hit(s.helper.damageSources().magic(), 1);
            s.assertProgress(25, "unattributed magic after the scoped hit does not interrupt");

            s.target.invulnerableTime = 0;
            s.target.hurt(s.target.damageSources().playerAttack(s.maniac), 1);
            s.assertProgress(25, "blocked damage to the downed target does not interrupt its helper");
            h.succeed();
        }
    }

    private static final class Scenario implements AutoCloseable {
        final GameTestHelper h;
        final List<ServerPlayer> players = new ArrayList<>();
        final List<ServerPlayer> online;
        final Map<UUID, ServerPlayer> byId;
        final Score phase;
        final int oldPhase;
        final boolean wasEnabled = DownedEventHandler.SYSTEM_ENABLED;
        final FakePlayer helper, target, maniac, otherHelper, otherTarget;

        @SuppressWarnings("unchecked")
        Scenario(GameTestHelper h) {
            this.h = h;
            var list = h.getLevel().getServer().getPlayerList();
            // FakePlayers normally exist only in the level. Register fixture identities so
            // production online-player scans, attribution and revive UUID lookups all run.
            try {
                var playersField = PlayerList.class.getDeclaredField("players");
                var idsField = PlayerList.class.getDeclaredField("playersByUUID");
                playersField.setAccessible(true);
                idsField.setAccessible(true);
                online = (List<ServerPlayer>) playersField.get(list);
                byId = (Map<UUID, ServerPlayer>) idsField.get(list);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            var board = h.getLevel().getScoreboard();
            var objective = board.getObjective("phaseGame");
            if (objective == null) objective = board.addObjective("phaseGame", ObjectiveCriteria.DUMMY,
                    Component.literal("phase"), ObjectiveCriteria.RenderType.INTEGER);
            phase = board.getOrCreatePlayerScore("game", objective);
            oldPhase = phase.getScore();
            phase.setScore(1);
            DownedEventHandler.SYSTEM_ENABLED = true;
            helper = player("survivors");
            target = player("survivors");
            maniac = player("maniac");
            otherHelper = player("survivors");
            otherTarget = player("survivors");
            for (var p : List.of(target, otherTarget)) {
                DownedData data = DownedCapability.get(p);
                h.assertTrue(data != null, "downed capability is attached");
                data.setState(DownedState.DOWNED);
                data.setDownedTicksElapsed(17);
                p.setHealth(1);
            }
        }

        private FakePlayer player(String teamName) {
            var p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(),
                    "dr_" + UUID.randomUUID().toString().substring(0, 8))) {
                @Override public boolean isInvulnerableTo(DamageSource source) { return false; }
                @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player target) { return true; }
                @Override public void die(DamageSource source) {
                    // FakePlayer's empty die() otherwise skips the Forge death hook
                    // used by the real ServerPlayer to enter the downed state.
                    if (!net.minecraftforge.common.ForgeHooks.onLivingDeath(this, source)) super.die(source);
                }
            };
            p.setGameMode(GameType.ADVENTURE);
            try {
                // New ServerPlayers have an additional spawn grace period, independent
                // of FakePlayer.isInvulnerableTo and the ordinary hurt cooldown.
                var grace = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
                grace.setAccessible(true);
                grace.setInt(p, 0);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            var at = h.absolutePos(new BlockPos(2, 2, 2));
            p.setPos(at.getX() + 0.4 * players.size(), at.getY(), at.getZ() + 0.5);
            p.setNoGravity(true);
            var board = h.getLevel().getScoreboard();
            var team = board.getPlayerTeam(teamName);
            if (team == null) team = board.addPlayerTeam(teamName);
            board.addPlayerToTeam(p.getScoreboardName(), team);
            h.getLevel().addNewPlayer(p);
            online.add(p);
            byId.put(p.getUUID(), p);
            players.add(p);
            return p;
        }

        Score survivorClass(ServerPlayer p) {
            var board = h.getLevel().getScoreboard();
            var objective = board.getObjective("SurvivorClass");
            if (objective == null) objective = board.addObjective("SurvivorClass", ObjectiveCriteria.DUMMY,
                    Component.literal("class"), ObjectiveCriteria.RenderType.INTEGER);
            return board.getOrCreatePlayerScore(p.getScoreboardName(), objective);
        }

        void start(ServerPlayer reviver, ServerPlayer downed, int progress) {
            DownedData data = DownedCapability.get(downed);
            data.cancelRevive();
            MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(reviver, InteractionHand.MAIN_HAND, downed));
            h.assertTrue(reviver.getUUID().equals(data.getReviverUUID()), "ally interaction starts a rescue");
            data.setReviveProgressTicks(progress);
        }

        void prepareDamage() {
            helper.invulnerableTime = 0;
            helper.setHealth(20);
        }

        void hit(DamageSource source, float damage) {
            prepareDamage();
            helper.hurt(source, damage);
        }

        void tickTarget() {
            DownedEventHandler.onPlayerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, target));
        }

        void assertInterrupted() {
            DownedData data = DownedCapability.get(target);
            h.assertTrue(data.getReviverUUID() == null && data.getReviveProgressTicks() == 0
                    && data.getLastReviveInteractTick() == -1, "rescue identity, progress and held-click timestamp are reset");
        }

        void assertProgress(int progress, String message) {
            DownedData data = DownedCapability.get(target);
            h.assertTrue(helper.getUUID().equals(data.getReviverUUID()) && data.getReviveProgressTicks() == progress, message);
        }

        @Override public void close() {
            for (var p : players) {
                DownedEventHandler.resetForMatch(p);
                online.remove(p);
                byId.remove(p.getUUID());
                h.getLevel().getScoreboard().removePlayerFromTeam(p.getScoreboardName());
                p.discard();
            }
            phase.setScore(oldPhase);
            DownedEventHandler.SYSTEM_ENABLED = wasEnabled;
        }
    }
}
