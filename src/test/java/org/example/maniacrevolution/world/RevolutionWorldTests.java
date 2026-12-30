package org.example.maniacrevolution.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.WorldPresetTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.example.maniacrevolution.hack.ComputerBlockEntity;

@GameTestHolder("revolution_tests")
@PrefixGameTestTemplate(false)
public final class RevolutionWorldTests {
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
