package org.example.maniacrevolution.stats;

import java.util.LinkedHashMap;
import java.util.Map;

/** Match-local totals from the server's movement and Warden stamina pools. */
final class StaminaStats {
    private long movementTicks, movementPointsSum, sprintTicks, sprintSpent;
    private long stationaryRecovered, movingRecovered, movementDepletions;
    private long jumps, jumpSpent, dashes, dashSpent, dashTicks, attacksDodged;
    private long wardenTicks, wardenPointsSum, wardenBoostTicks, wardenSpent;
    private long wardenRecovered, wardenRecoveryDelayTicks, wardenDepletions;

    void movementTick(int before, int after, boolean stationary, boolean dashing) {
        movementTicks++;
        movementPointsSum += after;
        if (dashing) dashTicks++;
        if (after < before) {
            sprintTicks++;
            sprintSpent += before - after;
            if (after == 0) movementDepletions++;
        } else if (after > before) {
            if (stationary) stationaryRecovered += after - before;
            else movingRecovered += after - before;
        }
    }

    void movementSpend(int points, int remaining, boolean dash) {
        if (dash) {
            dashes++;
            dashSpent += points;
        } else {
            jumps++;
            jumpSpent += points;
        }
        if (remaining == 0) movementDepletions++;
    }

    void dodgeAttack() {
        attacksDodged++;
    }

    void wardenTick(int before, int after, boolean boosting, boolean recoveryDelayed) {
        wardenTicks++;
        wardenPointsSum += after;
        if (boosting) wardenBoostTicks++;
        if (recoveryDelayed) wardenRecoveryDelayTicks++;
        if (after < before) {
            wardenSpent += before - after;
            if (after == 0) wardenDepletions++;
        } else {
            wardenRecovered += after - before;
        }
    }

    Map<String, Map<String, Long>> snapshot() {
        Map<String, Map<String, Long>> pools = new LinkedHashMap<>();
        if (movementTicks > 0 || jumps > 0 || dashes > 0 || attacksDodged > 0) {
            pools.put("movement", Map.ofEntries(
                    Map.entry("tracked_ticks", movementTicks), Map.entry("points_sum", movementPointsSum),
                    Map.entry("sprint_ticks", sprintTicks), Map.entry("sprint_spent_points", sprintSpent),
                    Map.entry("stationary_recovered_points", stationaryRecovered),
                    Map.entry("moving_recovered_points", movingRecovered), Map.entry("depletions", movementDepletions),
                    Map.entry("jumps", jumps), Map.entry("jump_spent_points", jumpSpent),
                    Map.entry("dashes", dashes), Map.entry("dash_spent_points", dashSpent),
                    Map.entry("dash_ticks", dashTicks), Map.entry("attacks_dodged", attacksDodged)));
        }
        if (wardenTicks > 0) {
            pools.put("warden", Map.of(
                    "tracked_ticks", wardenTicks, "points_sum", wardenPointsSum, "boost_ticks", wardenBoostTicks,
                    "spent_points", wardenSpent, "recovered_points", wardenRecovered,
                    "recovery_delay_ticks", wardenRecoveryDelayTicks, "depletions", wardenDepletions));
        }
        return pools;
    }
}
