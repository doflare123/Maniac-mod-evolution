package org.example.maniacrevolution.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import org.example.maniacrevolution.Maniacrev;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipInputStream;

/** Seed a new Revolution preset before the server opens any region files. */
@Mod.EventBusSubscriber(modid = Maniacrev.MODID)
public final class RevolutionWorld {
    private static final List<String> ARENAS = List.of("mansion", "polis", "castle", "pizzeria", "fort");
    private static final String PACK = "file/maniacpack";
    private static final String MARKER = "data/maniacrev_revolution_v1";
    private static final String JOINED = "maniacrevLobbyVisited";
    private static final BlockPos SPAWN = new BlockPos(-379, 43, -19);
    private static final BlockPos PARKOUR_ENTRY = new BlockPos(-378, 44, -15);
    private static final BlockPos PARKOUR_EXIT = new BlockPos(-417, 44, 24);
    private static final BlockPos PARKOUR_FINISH = new BlockPos(-416, 69, 43);

    private RevolutionWorld() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void parkourButton(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || player.serverLevel() != player.server.overworld() || event.getHand() != InteractionHand.MAIN_HAND) return;
        BlockPos pos = event.getPos();
        boolean finish = pos.equals(PARKOUR_FINISH);
        boolean exit = pos.equals(PARKOUR_EXIT);
        if (!finish && !exit && !pos.equals(PARKOUR_ENTRY)) return;
        var level = player.serverLevel();
        var button = level.getBlockState(pos);
        if (!button.is(Blocks.STONE_BUTTON) || button.getValue(BlockStateProperties.POWERED)
                || !Files.isRegularFile(player.server.getWorldPath(LevelResource.ROOT).resolve(MARKER))) return;
        // Earlier saves still have their original teleport and reward circuit.
        if (level.getBlockState(exit ? pos.north(2) : pos.south(2)).is(Blocks.COMMAND_BLOCK)) return;
        if (finish) {
            player.server.getCommands().performPrefixedCommand(
                    player.server.createCommandSourceStack().withEntity(player).withSuppressedOutput(),
                    "maniacrev addmoney @s 50");
        }
        player.teleportTo(level, exit ? -377.5 : -416.5, 43, exit ? -18.5 : 25.5, 0, 0);
    }

    @SubscribeEvent
    public static void beforeLevels(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        var data = server.getWorldData().overworldData();
        if (data.isInitialized()) return;
        // The preset name is not saved by vanilla. Its five stems exist only in this preset.
        var stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        for (String id : ARENAS) {
            if (!stems.containsKey(new ResourceLocation(Maniacrev.MODID, id))) return;
        }
        Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        if (Files.exists(root.resolve(MARKER))) return;
        try {
            install(root);
            Files.writeString(root.resolve(MARKER), "1", StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot initialize the Maniac Revolution world at " + root, e);
        }
        // Skip the vanilla spawn search: the roof and the void are both unsafe.
        data.setSpawn(SPAWN, 0.0F);
        data.setInitialized(true);
        data.setDayTime(13000L);
        GameRules rules = server.getWorldData().getGameRules();
        rules.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, null);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, null);
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, null);
        for (var key : List.of(GameRules.RULE_DAYLIGHT, GameRules.RULE_WEATHER_CYCLE,
                GameRules.RULE_DOMOBSPAWNING, GameRules.RULE_DOMOBLOOT, GameRules.RULE_DOFIRETICK,
                GameRules.RULE_MOBGRIEFING, GameRules.RULE_DOBLOCKDROPS, GameRules.RULE_COMMANDBLOCKOUTPUT)) {
            rules.getRule(key).set(false, null);
        }
    }

    static void install(Path root) throws IOException {
        var stream = RevolutionWorld.class.getResourceAsStream("/maniacrev/world.zip");
        if (stream == null) throw new IOException("Missing world template");
        try (ZipInputStream zip = new ZipInputStream(stream)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root) || entry.isDirectory()) throw new IOException(entry.getName());
                Files.createDirectories(target.getParent());
                Files.copy(zip, target);
            }
        }
    }

    @SubscribeEvent
    public static void enablePack(ServerStartingEvent event) {
        MinecraftServer server = event.getServer();
        if (!Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve(MARKER))) return;
        // Initial resource discovery preceded creation of the world's datapacks folder.
        var packs = server.getPackRepository();
        if (packs.getSelectedIds().contains(PACK)
                || server.getWorldData().getDataConfiguration().dataPacks().getDisabled().contains(PACK)) return;
        var selected = new ArrayList<>(packs.getSelectedIds());
        packs.reload();
        if (!packs.isAvailable(PACK)) throw new IllegalStateException("Missing Maniac Revolution datapack");
        selected.add(PACK);
        server.reloadResources(selected).join();
        Maniacrev.LOGGER.info("Maniac Revolution lobby and five arenas initialized");
    }

    @SubscribeEvent
    public static void firstJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.server;
        if (!Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve(MARKER))) return;
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.getBoolean(JOINED)) return;
        player.teleportTo(server.overworld(), SPAWN.getX() + 0.5, SPAWN.getY(), SPAWN.getZ() + 0.5, 0, 0);
        persisted.putBoolean(JOINED, true);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
}
