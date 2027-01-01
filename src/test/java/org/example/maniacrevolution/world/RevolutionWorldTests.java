package org.example.maniacrevolution.world;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.WorldPresetTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.data.PlayerDataManager;
import org.example.maniacrevolution.hack.ComputerBlockEntity;

import java.util.UUID;

@GameTestHolder("revolution_tests")
@PrefixGameTestTemplate(false)
public final class RevolutionWorldTests {
    private static void press(FakePlayer player, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        RevolutionWorld.parkourButton(new PlayerInteractEvent.RightClickBlock(
                player, InteractionHand.MAIN_HAND, pos, hit));
    }

    @GameTest(template = "scp173_empty", timeoutTicks = 100)
    public static void newWorld(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var lobby = server.overworld();
        var preset = new ResourceLocation("maniacrev", "revolution");
        var presets = server.registryAccess().registryOrThrow(Registries.WORLD_PRESET);
        var key = ResourceKey.create(Registries.WORLD_PRESET, preset);
        helper.assertTrue(presets.getHolderOrThrow(key).is(WorldPresetTags.NORMAL),
                "Missing Revolution preset from the normal world type menu");
        helper.assertTrue(server.getPackRepository().getSelectedIds().contains("file/maniacpack"),
                "Missing gameplay datapack");
        helper.assertTrue(lobby.getBlockState(new BlockPos(-340, 46, 64)).is(Blocks.WHITE_STAINED_GLASS),
                "Missing lobby wall");
        helper.assertTrue(lobby.getBlockState(new BlockPos(-379, 62, 27)).is(Blocks.LIGHT_BLUE_STAINED_GLASS),
                "Missing survivor lobby floor");
        for (BlockPos button : new BlockPos[]{new BlockPos(-378, 44, -15), new BlockPos(-417, 44, 24),
                new BlockPos(-416, 69, 43)}) {
            helper.assertTrue(lobby.getBlockState(button).is(Blocks.STONE_BUTTON), "Missing parkour button " + button);
        }
        helper.assertTrue(lobby.getBlockState(new BlockPos(-417, 42, 25)).is(Blocks.CHERRY_PLANKS),
                "Missing parkour landing");
        var player = new FakePlayer(lobby, new GameProfile(UUID.randomUUID(), "ParkourTest")) {
            // Forge's fake network handler ignores all same-level teleport packets.
            @Override
            public void teleportTo(ServerLevel target, double x, double y, double z, float yaw, float pitch) {
                helper.assertTrue(target == lobby, "Parkour left the overworld");
                setPos(x, y, z);
            }
        };
        player.setPos(-378, 43, -19);
        press(player, new BlockPos(-378, 44, -15));
        helper.assertTrue(player.blockPosition().equals(new BlockPos(-417, 43, 25)), "Parkour entry failed");
        player.setPos(-416, 68, 42);
        int coins = PlayerDataManager.get(player).getCoins();
        press(player, new BlockPos(-416, 69, 43));
        helper.assertTrue(player.blockPosition().equals(new BlockPos(-417, 43, 25))
                && PlayerDataManager.get(player).getCoins() == coins + 50, "Parkour finish failed");
        press(player, new BlockPos(-417, 44, 24));
        helper.assertTrue(player.blockPosition().equals(new BlockPos(-378, 43, -19)), "Lobby return failed");
        helper.assertTrue(lobby.getBlockState(new BlockPos(-378, 44, -13)).isAir()
                && lobby.getBlockState(new BlockPos(-312, 44, -35)).isAir()
                && lobby.getBlockState(new BlockPos(-404, 43, -19)).isAir(), "Old lobby rooms or wiring left behind");
        helper.assertTrue(lobby.getBlockState(new BlockPos(100, 0, 100)).isAir(), "Overworld is not empty");
        helper.assertTrue(server.getScoreboard().getPlayerTeam("survivors") != null, "Missing teams");
        helper.assertTrue(server.getFunctions().get(new ResourceLocation("maniac", "arenas/arrivals")).isPresent(),
                "Match functions not enabled");
        for (String id : new String[]{"mansion", "pizzeria", "polis", "castle", "fort"}) {
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, new ResourceLocation("maniacrev", id)));
            helper.assertTrue(level != null, "Missing arena " + id);
        }
        var mansion = server.getLevel(ResourceKey.create(Registries.DIMENSION, new ResourceLocation("maniacrev", "mansion")));
        helper.assertTrue(mansion.getBlockEntity(new BlockPos(-253, 26, -28)) instanceof ComputerBlockEntity pc
                && pc.getComputerId() == 1, "Missing mansion computer");
        helper.succeed();
    }
}
