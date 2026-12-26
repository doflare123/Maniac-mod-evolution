package org.example.maniacrevolution.techies;

/** Pure boundaries shared by production and regression checks. */
public final class TechiesRules {
    private static final double PLACEMENT_MOVEMENT_TOLERANCE = 0.2;

    private TechiesRules() {}
    public static boolean reversible(long elapsed) { return elapsed >= 0 && elapsed < 4; }
    public static boolean spaced(double squaredDistance) { return squaredDistance >= 4; }
    public static float drain(float mana) { return Math.max(0, Math.min(15, mana)); }
    /** Measures displacement from the start of mine placement. */
    public static boolean moved(double squaredDistance) {
        return squaredDistance > PLACEMENT_MOVEMENT_TOLERANCE * PLACEMENT_MOVEMENT_TOLERANCE;
    }
    public static boolean active(boolean alive, boolean gameMode, int phase, int id, String team) {
        return alive && gameMode && phase >= 1 && phase <= 3
                && id == org.example.maniacrevolution.character.survivor.TechiesClass.SCOREBOARD_ID && "survivors".equals(team);
    }
}
