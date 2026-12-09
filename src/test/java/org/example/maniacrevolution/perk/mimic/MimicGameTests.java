package org.example.maniacrevolution.perk.mimic;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.network.packets.MimicFormPacket;
import org.example.maniacrevolution.perk.perks.survivor.MimicPerk;

import java.util.UUID;

@GameTestHolder("maniacrev")
@PrefixGameTestTemplate(false)
public final class MimicGameTests {
    @GameTest(template = "scp173_empty", batch = "mimic", timeoutTicks = 120)
    public static void copiesNearbySlabAndExpires(GameTestHelper helper) {
        for (int x = 6; x <= 10; x++) {
            for (int z = 6; z <= 10; z++) helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
        }
        var topSlab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        helper.setBlock(new BlockPos(9, 3, 8), topSlab);
        var player = playerAt(helper, new BlockPos(8, 3, 8));
        var perk = new MimicPerk();
        helper.assertTrue(PlayerDataManager.get(player).selectPerk(perk, player), "Mimic can be equipped");
        helper.assertTrue(perk.meetsActivationCondition(player), "There is a suitable nearby block");

        perk.onActivate(player);
        var disguise = MimicForm.get(player);
        helper.assertTrue(disguise != null && disguise.state() == topSlab,
                "Nearby exposed slab wins over the floor and keeps its block state");
        helper.assertTrue(player.getBbHeight() == 0.5 && player.getBbWidth() == 1,
                "The actual player bounds match the slab");
        helper.assertTrue(!player.hasEffect(MobEffects.INVISIBILITY) && !player.hasEffect(MobEffects.DAMAGE_RESISTANCE),
                "The disguise does not add combat status effects");

        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var packet = new MimicFormPacket(player.getId(), disguise);
            packet.encode(buffer);
            helper.assertTrue(packet.equals(MimicFormPacket.decode(buffer)), "The client receives the exact state and bounds");
        } finally {
            buffer.release();
        }

        var tick = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player);
        helper.runAfterDelay(99, () -> {
            MimicForm.tick(tick);
            helper.assertTrue(MimicForm.get(player) == disguise, "The disguise is still active after 99 ticks");
        });
        helper.runAfterDelay(100, () -> {
            MimicForm.tick(tick);
            helper.assertTrue(MimicForm.get(player) == null, "The disguise expires after 100 ticks");
            helper.assertTrue(player.getBoundingBox().equals(player.getDimensions(Pose.STANDING).makeBoundingBox(player.position())),
                    "Expiry restores the normal player bounds");
            PlayerDataManager.get(player).clearPerks(player);
            player.discard();
            helper.succeed();
        });
    }

    @GameTest(template = "scp173_empty", batch = "mimic")
    public static void preservesDifferentHorizontalSizes(GameTestHelper helper) {
        var player = playerAt(helper, new BlockPos(8, 3, 8));
        var trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true);
        var bounds = trapdoor.getCollisionShape(helper.getLevel(), player.blockPosition()).bounds();
        var disguise = new MimicDisguise(trapdoor, bounds);
        try {
            MimicForm.start(player, disguise, 100);
            player.setPose(Pose.CROUCHING);
            player.setPos(player.getX() + 1, player.getY(), player.getZ());
            var actual = player.getBoundingBox();
            helper.assertTrue(actual.getXsize() == bounds.getXsize() && actual.getZsize() == bounds.getZsize()
                            && actual.getYsize() == bounds.getYsize() && actual.getXsize() != actual.getZsize(),
                    "Movement and pose changes keep the thin side of the block's hitbox");
            helper.succeed();
        } finally {
            MimicForm.end(player);
            player.discard();
        }
    }

    private static FakePlayer playerAt(GameTestHelper helper, BlockPos relative) {
        var player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "mimic_test"));
        player.setGameMode(GameType.ADVENTURE);
        var feet = Vec3.atBottomCenterOf(helper.absolutePos(relative));
        player.setPos(feet.x, feet.y, feet.z);
        return player;
    }
}
