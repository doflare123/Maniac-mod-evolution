package org.example.maniacrevolution.hack;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class HackPerkGameTests {
    @GameTest(template = "scp173_empty", batch = "hack_perks", timeoutTicks = 40)
    public static void perksUseLiveProgressAndBlockEverySession(GameTestHelper h) {
        HackManager.reset();
        HackManager manager = HackManager.get();
        var hacker = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "hack_perk_test"));
        hacker.setGameMode(GameType.SURVIVAL);
        float required = HackConfig.HACK_POINTS_REQUIRED;
        try {
            var first = computer(h, 2, 101);
            var second = computer(h, 3, 102);
            var duplicate = computer(h, 4, 101);
            for (var computer : new ComputerBlockEntity[]{first, second, duplicate}) {
                manager.onPlayerActivate(hacker, computer.getBlockPos(), computer.getComputerId());
            }
            var a = manager.getActiveSessions().get(first.getBlockPos());
            var b = manager.getActiveSessions().get(second.getBlockPos());
            var copy = manager.getActiveSessions().get(duplicate.getBlockPos());
            h.assertTrue(a != null && b != null && copy != null, "sessions started");
            a.currentPoints = required * 0.9f;
            b.currentPoints = required * 0.6f;
            copy.currentPoints = required * 0.7f;
            h.assertTrue(manager.getProgress(101) == 0f, "saved progress deliberately lags the live session");
            h.assertTrue(manager.getMostProgressedComputer() == 101, "live 90 percent beats live 60 percent");

            h.assertTrue(manager.rollbackComputerById(hacker, 101, 0.5f), "breaker applies to an unsaved session");
            near(h, a.currentPoints, required * 0.4f, "90 percent becomes 40 percent");
            near(h, copy.currentPoints, a.currentPoints, "every session receives the rollback");
            h.assertTrue(!a.isFinished() && !copy.isFinished(), "breaker allows hacking to continue");
            near(h, first.getHackProgress(), 0.4f, "first display updated");
            near(h, duplicate.getHackProgress(), 0.4f, "duplicate display updated");
            h.assertTrue(manager.getMostProgressedComputer() == 102, "selection changes after rollback");

            a.currentPoints = b.currentPoints;
            h.assertTrue(manager.getMostProgressedComputer() == 101, "equal progress chooses the smaller ID");
            manager.blockComputer(101, 30, h.getLevel().getServer());
            h.assertTrue(a.isFinished() && copy.isFinished(), "blocking immediately closes every session of the ID");
            h.assertTrue(!manager.hasActiveSession(first.getBlockPos())
                    && !manager.hasActiveSession(duplicate.getBlockPos()), "blocked sessions removed");
            near(h, manager.getProgress(101), required * 0.6f, "blocking saves the latest earned progress");
            h.assertTrue(first.isBlocked() && duplicate.isBlocked(), "all displays show the block");
            manager.onPlayerActivate(hacker, first.getBlockPos(), 101);
            h.assertTrue(!manager.hasActiveSession(first.getBlockPos()), "blocked computer cannot restart");
            h.assertTrue(manager.getMostProgressedComputer() == 102, "blocked computers are excluded");

            manager.rollbackComputerById(hacker, 102, 1f);
            h.assertTrue(manager.getMostProgressedComputer() == -1, "zero progress is not a target");
            h.succeed();
        } finally {
            for (var session : manager.getActiveSessions().values()) session.cancel();
            HackManager.reset();
            hacker.discard();
        }
    }

    private static ComputerBlockEntity computer(GameTestHelper h, int x, int id) {
        var relative = new BlockPos(x, 2, 2);
        h.setBlock(relative, ModHackRegistry.COMPUTER_BLOCK.get());
        var computer = (ComputerBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(relative));
        computer.setComputerId(id);
        return computer;
    }

    private static void near(GameTestHelper h, float actual, float expected, String message) {
        h.assertTrue(Math.abs(actual - expected) < 0.0001f, message);
    }
}
