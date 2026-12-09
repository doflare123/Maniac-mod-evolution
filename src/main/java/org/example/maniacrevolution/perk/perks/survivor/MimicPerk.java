package org.example.maniacrevolution.perk.perks.survivor;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.example.maniacrevolution.downed.DownedCapability;
import org.example.maniacrevolution.perk.Perk;
import org.example.maniacrevolution.perk.PerkPhase;
import org.example.maniacrevolution.perk.PerkTeam;
import org.example.maniacrevolution.perk.PerkType;
import org.example.maniacrevolution.perk.mimic.MimicDisguise;
import org.example.maniacrevolution.perk.mimic.MimicForm;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class MimicPerk extends Perk {
    private static final int DURATION_SECONDS = 5;
    private static final int SCAN_RADIUS = 2;

    public MimicPerk() {
        super(new Builder("mimic")
                .type(PerkType.ACTIVE)
                .team(PerkTeam.SURVIVOR)
                .phases(PerkPhase.ANY)
                .manaCost(15f)
                .cooldown(90));
    }

    @Override
    public Component getDescription() {
        return Component.translatable("perk.maniacrev.mimic.desc", SCAN_RADIUS, DURATION_SECONDS);
    }

    @Override
    public boolean meetsActivationCondition(ServerPlayer player) {
        return player.isAlive() && !player.isPassenger() && !DownedCapability.isDowned(player)
                && MimicForm.get(player) == null && findDisguise(player) != null;
    }

    @Override
    public Component getConditionNotMetMessage(ServerPlayer player) {
        return Component.translatable("message.maniacrev.mimic.unavailable");
    }

    @Override
    public void onActivate(ServerPlayer player) {
        MimicDisguise disguise = findDisguise(player);
        if (disguise != null) MimicForm.start(player, disguise, DURATION_SECONDS * 20);
    }

    @Override
    public void removePassiveEffect(ServerPlayer player) {
        forceEndMimic(player);
    }

    @Nullable
    private static MimicDisguise findDisguise(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        Map<MimicDisguise, Double> scores = new LinkedHashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SCAN_RADIUS, -SCAN_RADIUS, -SCAN_RADIUS),
                center.offset(SCAN_RADIUS, SCAN_RADIUS, SCAN_RADIUS))) {
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.getRenderShape() != RenderShape.MODEL || state.hasBlockEntity()
                    || state.hasOffsetFunction() || !state.getFluidState().isEmpty()) continue;

            var boxes = state.getCollisionShape(level, pos).toAabbs();
            // Игрок может иметь только один прямоугольный хитбокс.
            if (boxes.size() != 1) continue;
            MimicDisguise disguise = new MimicDisguise(state, boxes.get(0));
            if (!level.noCollision(player, disguise.boxAt(player.position()))) continue;

            int exposure = exposureScore(level, pos, state, center.getY());
            if (exposure == 0) continue;
            double distanceWeight = 1.0 + pos.distToCenterSqr(player.getX(), player.getY() + 0.5, player.getZ());
            scores.merge(disguise, exposure / (distanceWeight * distanceWeight), Double::sum);
        }
        return scores.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    private static int exposureScore(ServerLevel level, BlockPos pos, BlockState state, int playerY) {
        int exposure = 0;
        for (Direction direction : Direction.values()) {
            if (direction == Direction.DOWN && pos.getY() <= playerY) continue;
            BlockPos neighborPos = pos.relative(direction);
            if (!level.hasChunkAt(neighborPos)) continue;
            BlockState neighbor = level.getBlockState(neighborPos);
            if (!state.skipRendering(neighbor, direction)
                    && !neighbor.isFaceSturdy(level, neighborPos, direction.getOpposite())) {
                exposure += direction.getAxis().isHorizontal() ? 2 : 1;
            }
        }
        return exposure;
    }

    public static boolean isPlayerMimicking(UUID playerId) {
        return MimicForm.isActive(playerId);
    }

    public static void forceEndMimic(ServerPlayer player) {
        MimicForm.end(player);
    }
}
