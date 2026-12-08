package org.example.maniacrevolution.hook;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.effect.ModEffects;
import org.example.maniacrevolution.entity.HookDeployment;
import org.example.maniacrevolution.entity.HookEntity;
import org.example.maniacrevolution.entity.HookTrajectory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class HookDeliveryGameTests {
    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void targetMustArriveBeforeCaptureFinishes(GameTestHelper h) {
        try (var s = new Scenario(h, true)) {
            s.hook.setPos(s.owner.position().add(0, 0.8, 0));
            s.hook.tick();
            h.assertTrue(!s.hook.isRemoved(), "the hook reaching the owner cannot finish a distant capture");
            h.assertTrue(s.hook.position().distanceToSqr(s.target.getBoundingBox().getCenter()) < 1e-8,
                    "the returning head and chain stay attached to the real target position");
            for (int tick = 0; tick < 30 && !s.hook.isRemoved(); tick++) {
                s.target.move(MoverType.SELF, s.target.getDeltaMovement());
                s.hook.tick();
            }
            s.assertReleased();
            h.assertTrue(s.target.distanceToSqr(s.owner) < 2, "target actually arrived beside the owner");
            var slow = s.target.getEffect(ModEffects.SLOWDOWN.get());
            h.assertTrue(slow != null && slow.getAmplifier() == 19 && slow.getDuration() == 20,
                    "only successful delivery grants the existing one-second, twenty-percent slowdown");
            h.assertTrue(s.feedback.isEmpty(), "successful delivery does not report a blocked pull");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void obstacleStopsDeliveryWithoutTeleportOrSuccessSlowdown(GameTestHelper h) {
        try (var s = new Scenario(h, true)) {
            // The target went behind cover after being hooked. Native movement must collide.
            for (int x = 0; x < 5; x++) for (int y = 0; y < 7; y++) h.setBlock(x, y, 6, Blocks.STONE);
            for (int tick = 0; tick < 80 && !s.hook.isRemoved(); tick++) {
                s.hook.tick();
                if (!s.hook.isRemoved()) s.target.move(MoverType.SELF, s.target.getDeltaMovement());
            }
            s.assertReleased();
            Vec3 wallCenter = Vec3.atCenterOf(h.absolutePos(new BlockPos(2, 2, 6)));
            h.assertTrue(s.target.position().subtract(wallCenter).dot(s.forward) >= 0.8 - 1e-5,
                    "the target stays on its side of the solid wall");
            h.assertTrue(s.target.distanceToSqr(s.owner) >= 2 && !s.target.hasEffect(ModEffects.SLOWDOWN.get()),
                    "blocked delivery never counts as success or applies the arrival slowdown");
            h.assertTrue(s.feedback.size() == 1, "the owner receives one distinct failed-pull message");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void nearbyTargetAcrossAPaneIsNotASuccessfulDelivery(GameTestHelper h) {
        try (var s = new Scenario(h, true)) {
            s.target.setPos(s.owner.position().add(s.forward.scale(1.4)));
            h.setBlock(2, 2, 3, Blocks.GLASS_PANE);
            h.setBlock(2, 3, 3, Blocks.GLASS_PANE);
            s.hook.tick();
            h.assertTrue(s.target.distanceToSqr(s.owner) < 2 && !s.hook.isRemoved(),
                    "proximity across a physical barrier is not successful arrival");
            for (int tick = 0; tick < 20; tick++) s.hook.tick();
            s.assertReleased();
            h.assertTrue(!s.target.hasEffect(ModEffects.SLOWDOWN.get()) && s.feedback.size() == 1,
                    "blocked close-range capture expires without the success slowdown");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void oneSecondStallWindowResetsWhenTheTargetMakesProgress(GameTestHelper h) {
        try (var s = new Scenario(h, true)) {
            s.hook.tick(); // First pull establishes a distance baseline.
            for (int tick = 0; tick < 15; tick++) s.hook.tick();
            h.assertTrue(!s.hook.isRemoved(), "a short obstruction does not release the target early");
            s.target.move(MoverType.SELF, s.forward.scale(-0.1));
            s.hook.tick();
            for (int tick = 0; tick < 19; tick++) {
                s.hook.tick();
                h.assertTrue(!s.hook.isRemoved(), "meaningful progress starts a new full stall grace period");
            }
            s.hook.tick();
            s.assertReleased();
            h.assertTrue(!s.target.hasEffect(ModEffects.SLOWDOWN.get()) && s.feedback.size() == 1,
                    "twenty ticks without further approach release the capture without a success reward");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void gradualProgressStillRespectsTheOverallReturnLimit(GameTestHelper h) {
        try (var s = new Scenario(h, true)) {
            s.owner.setPos(s.owner.position().add(s.forward.scale(-40)));
            for (int tick = 0; tick < 200; tick++) {
                s.hook.tick();
                h.assertTrue(!s.hook.isRemoved(), "continuing approach does not trigger the obstruction timeout");
                s.target.move(MoverType.SELF, s.forward.scale(-0.06));
            }
            s.hook.tick();
            s.assertReleased();
            h.assertTrue(!s.target.hasEffect(ModEffects.SLOWDOWN.get()) && s.feedback.isEmpty(),
                    "the existing overall timeout is not a successful delivery or a stalled-pull report");
            h.succeed();
        }
    }

    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void emptyReturnAndLostParticipantsCleanUpWithoutSuccessEffects(GameTestHelper h) {
        for (int mode = 0; mode < 3; mode++) {
            try (var s = new Scenario(h, mode != 0)) {
                if (mode == 1) s.target.setHealth(0);
                if (mode == 2) s.owner.setHealth(0);
                for (int tick = 0; tick < 80 && !s.hook.isRemoved(); tick++) s.hook.tick();
                s.assertReleased();
                h.assertTrue(!s.target.hasEffect(ModEffects.SLOWDOWN.get()) && s.feedback.isEmpty(),
                        "missed hooks, dead targets and dead owners do not report delivery or an obstruction");
            }
        }
        h.succeed();
    }

    private static final class Scenario implements AutoCloseable {
        final GameTestHelper h;
        final List<String> feedback = new ArrayList<>();
        final FakePlayer owner, target;
        final Vec3 forward;
        final ItemStack stack = new ItemStack(ModItems.HOOK.get());
        final HookEntity hook;
        final float cooldown;

        Scenario(GameTestHelper h, boolean capture) {
            this.h = h;
            owner = player("maniac", 2, true);
            target = player("survivors", 10, false);
            // absolutePos follows the GameTest rotation; world +Z need not point at the target.
            forward = target.position().subtract(owner.position()).normalize();
            float yaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
            owner.setYRot(yaw);
            owner.setYHeadRot(yaw);
            owner.yHeadRotO = yaw;
            owner.yBodyRot = yaw;
            owner.yRotO = yaw;
            target.setYRot(yaw);
            target.setYHeadRot(yaw);
            if (!capture) target.setPos(target.position().add(forward.cross(new Vec3(0, 1, 0)).scale(8)));
            stack.getOrCreateTag().putString("sentinel", "keep");
            owner.getInventory().setItem(0, stack);
            owner.getCooldowns().addCooldown(ModItems.HOOK.get(), 500);
            for (int tick = 0; tick < 100; tick++) owner.getCooldowns().tick();
            cooldown = owner.getCooldowns().getCooldownPercent(ModItems.HOOK.get(), 0);
            hook = new HookEntity(h.getLevel(), owner);
            try {
                h.getLevel().addFreshEntity(hook);
                HookDeployment.launched(owner, stack, hook);
                h.assertTrue(HookDeployment.hasActiveHook(owner) && HookDeployment.isDeployed(stack, h.getLevel()),
                        "flight owns the deployed item before return");
                String lastTrace = "none";
                for (int tick = 0; tick < 8 && !hook.isReturning(); tick++) {
                    var hit = HookTrajectory.trace(hook, owner, hook.position(), hook.position().add(hook.getDeltaMovement()));
                    lastTrace = hit instanceof net.minecraft.world.phys.BlockHitResult block
                            ? block.getType()+" "+block.getBlockPos()+" "+h.getLevel().getBlockState(block.getBlockPos())
                            : hit.getType()+" "+hit.getLocation();
                    hook.tick();
                }
                h.assertTrue(hook.isReturning() && !hook.isRemoved(), "cast entered its return phase");
                var tag = new CompoundTag();
                hook.addAdditionalSaveData(tag);
                h.assertTrue(capture ? tag.hasUUID("HookedEntity") && target.getUUID().equals(tag.getUUID("HookedEntity")) : !tag.hasUUID("HookedEntity"),
                        "fixture captured the intended target or missed cleanly: capture="+capture+", trace="+lastTrace
                                +", head="+hook.position()+", target="+target.position());
                feedback.clear();
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        private FakePlayer player(String teamName, int z, boolean collectFeedback) {
            var p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(),
                    "hd_" + UUID.randomUUID().toString().substring(0, 8))) {
                @Override public boolean isInvulnerableTo(DamageSource source) { return false; }
                @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player target) { return true; }
                @Override public void displayClientMessage(Component message, boolean actionbar) {
                    if (collectFeedback) feedback.add(message.getString());
                }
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
            net.minecraftforge.fml.util.ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class, p, 0, "f_8921_");
            return p;
        }

        void assertReleased() {
            h.assertTrue(hook.isRemoved() && !HookDeployment.hasActiveHook(owner)
                    && !HookDeployment.isDeployed(stack, h.getLevel()), "return clears the entity and deployed-item state");
            h.assertTrue(stack.hasTag() && "keep".equals(stack.getTag().getString("sentinel")),
                    "return preserves unrelated item metadata");
            h.assertTrue(Math.abs(owner.getCooldowns().getCooldownPercent(ModItems.HOOK.get(), 0) - cooldown) < 1e-6,
                    "return does not restart or shorten the existing item cooldown");
        }

        @Override public void close() {
            if (!hook.isRemoved()) hook.discard();
            for (var p : new FakePlayer[]{owner, target}) {
                h.getLevel().getScoreboard().removePlayerFromTeam(p.getScoreboardName());
                p.discard();
            }
        }
    }
}
