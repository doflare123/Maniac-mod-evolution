package org.example.maniacrevolution.testutil;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.example.maniacrevolution.character.CharacterType;

/** Fixtures may deliberately select duplicate classes without invoking selection policy or network sync. */
public final class TestClasses {
    private TestClasses() {}

    public static void setManiacClass(ServerPlayer player, int classId) {
        var scoreboard = player.getScoreboard();
        String name = CharacterType.MANIAC.getScoreboardName();
        var objective = scoreboard.getObjective(name);
        if (objective == null) {
            objective = scoreboard.addObjective(name, ObjectiveCriteria.DUMMY,
                    Component.literal(name), ObjectiveCriteria.RenderType.INTEGER);
        }
        scoreboard.getOrCreatePlayerScore(player.getScoreboardName(), objective).setScore(classId);
    }
}
