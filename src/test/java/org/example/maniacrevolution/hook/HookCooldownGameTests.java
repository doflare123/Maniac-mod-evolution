package org.example.maniacrevolution.hook;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.ModItems;
import org.example.maniacrevolution.item.HookItem;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class HookCooldownGameTests {
    @GameTest(template = "scp173_empty", batch = "hook", timeoutTicks = 40)
    public static void nativeCooldownKeepsProgressDuringHelsingPause(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "hook_cooldown"));
        var hook = (HookItem) ModItems.HOOK.get();
        h.assertTrue(hook.getMaxCooldownSeconds() == 25, "Merged balance remains 25 seconds");
        checkTimer(h, player.getCooldowns(), () -> HookItem.pauseCooldown(player, 250));
        // The client uses base ItemCooldowns, while the server uses ServerItemCooldowns.
        var clientTimer = new ItemCooldowns();
        checkTimer(h, clientTimer, () -> ((HookItem.PausableCooldown) clientTimer).maniacrev$pauseHookCooldown());
        h.succeed();
    }

    private static void checkTimer(GameTestHelper h, ItemCooldowns timer, Runnable pause) {
        var hook = ModItems.HOOK.get();
        timer.addCooldown(hook, 25 * 20);
        for (int i = 0; i < 300; i++) timer.tick();
        timer.addCooldown(Items.STONE, 40);
        float progress = timer.getCooldownPercent(hook, 0);
        h.assertTrue(Math.abs(progress - 0.4f) < 0.00001f, "Ten seconds remain before the freeze");
        for (int i = 0; i < 80; i++) {
            pause.run();
            timer.tick();
            h.assertTrue(Math.abs(timer.getCooldownPercent(hook, 0) - progress) < 0.00001f,
                    "Freeze preserves remaining time and the HUD fraction");
        }
        h.assertTrue(!timer.isOnCooldown(Items.STONE), "Unrelated item cooldowns continue normally");
        for (int i = 0; i < 199; i++) timer.tick();
        h.assertTrue(timer.isOnCooldown(hook), "Cooldown cannot finish early after thawing");
        pause.run();
        timer.tick();
        h.assertTrue(timer.isOnCooldown(hook), "The last cooldown tick can also be frozen");
        timer.tick();
        h.assertTrue(!timer.isOnCooldown(hook), "Cooldown finishes exactly after its remaining ticks");
        pause.run();
        timer.tick();
        h.assertTrue(!timer.isOnCooldown(hook), "Freezing a ready hook does not restart its cooldown");
    }
}
