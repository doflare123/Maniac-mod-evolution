package org.example.maniacrevolution.stats;

import org.example.maniacrevolution.stamina.Stamina;

public final class StatsMetricsTest {
    public static void main(String[] args) {
        StatsMetrics metrics = new StatsMetrics();
        metrics.add("damage", 2); metrics.add("damage", 3);
        metrics.add("bad", Double.NaN); metrics.add("bad", -1);
        if (metrics.snapshot().get("damage") != 5 || metrics.snapshot().containsKey("bad")) throw new AssertionError("Invalid aggregate");
        for (int i = 0; i < 5000; i++) metrics.add("source_" + i, 1);
        if (metrics.snapshot().size() > 96) throw new AssertionError("Unbounded counters");
        var copy = metrics.snapshot(); copy.put("damage", 0.0);
        if (metrics.snapshot().get("damage") != 5) throw new AssertionError("Snapshot shares mutable storage");
        movementStamina();
        System.out.println("StatsMetrics: counters, invalid input, bounds and snapshot isolation passed");
    }

    private static void movementStamina() {
        var stats = new StaminaStats();
        if (!stats.snapshot().isEmpty()) throw new AssertionError("Unobserved pools must be absent");
        var stamina = new Stamina(1);
        stamina.tick(true, true, false);
        stats.movementTick(1, stamina.amount(), false, false);
        for (int i = 0; i < 20; i++) {
            int before = stamina.amount();
            stamina.tick(false, true, true);
            stats.movementTick(before, stamina.amount(), true, false);
        }
        stats.movementTick(stamina.amount(), stamina.amount(), false, true);
        stats.movementSpend(Stamina.CELL, 0, false);
        stats.movementSpend(2 * Stamina.CELL, 100, true);
        stats.dodgeAttack();
        var pools = stats.snapshot();
        var movement = pools.get("movement");
        if (pools.containsKey("warden") || movement.get("tracked_ticks") != 22 || movement.get("sprint_spent_points") != 1
                || movement.get("stationary_recovered_points") != 23 || movement.get("moving_recovered_points") != 0
                || movement.get("depletions") != 2 || movement.get("jump_spent_points") != Stamina.CELL
                || movement.get("dash_spent_points") != 2 * Stamina.CELL || movement.get("dash_ticks") != 1
                || movement.get("attacks_dodged") != 1) {
            throw new AssertionError("Wrong movement stamina totals: " + movement);
        }
    }

}
