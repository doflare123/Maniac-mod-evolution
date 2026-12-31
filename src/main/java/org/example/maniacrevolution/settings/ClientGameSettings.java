package org.example.maniacrevolution.settings;

public class ClientGameSettings {
    // Temporary overrides for rendering probes never overwrite the player's config.
    private static GraphicsMode graphicsOverride;

    public static GraphicsMode getGraphicsMode() {
        if (graphicsOverride != null) return graphicsOverride;
        return org.example.maniacrevolution.atmosphere.AtmosphereConfig.ENABLED.get()
                ? org.example.maniacrevolution.atmosphere.AtmosphereConfig.QUALITY.get() : GraphicsMode.OFF;
    }
    public static void setGraphicsMode(GraphicsMode mode) { graphicsOverride = mode; }
    public static void resetGraphicsMode() { graphicsOverride = null; }

    // ── Игра ──────────────────────────────────────────────────────────────
    private static int   hpBoost       = 0;
    private static int   maniacCount   = 1;
    private static int   gameTime      = 10;
    private static int   selectedMap   = 0;

    // ── Эксперименты ─────────────────────────────────────────────────────
    private static boolean threePerksEnabled = GameSettings.DEFAULT_THREE_PERKS_ENABLED;

    // ── Компьютеры ────────────────────────────────────────────────────────
    private static float hackPointsRequired   = 15.0f;
    private static float pointsPerPlayer      = 0.1f;
    private static int   maxBonusPlayers      = 4;
    private static float hackerRadius         = 1.7f;
    private static float supportRadius        = 3.0f;
    private static int   qteIntervalMin       = 3;
    private static int   qteIntervalMax       = 5;
    private static float qteSuccessBonus      = 0.4f;
    private static float qteCritBonus         = 0.6f;
    private static int   computersNeededForWin = 3;

    // ── Сеттер — Игра ─────────────────────────────────────────────────────
    public static void setSettings(int hp,
                                   int maniacs, int time, int map) {
        hpBoost       = hp;
        maniacCount   = maniacs;
        gameTime      = time;
        selectedMap   = map;
    }

    // ── Сеттер — Компьютеры ───────────────────────────────────────────────
    public static void setComputerSettings(float hackPtsReq, float ptsPlayer,
                                           int maxBonus, float hackerR, float supportR,
                                           int qteMin, int qteMax, float qteSuccess,
                                           float qteCrit, int computersNeeded) {
        hackPointsRequired   = hackPtsReq;
        pointsPerPlayer      = ptsPlayer;
        maxBonusPlayers      = maxBonus;
        hackerRadius         = hackerR;
        supportRadius        = supportR;
        qteIntervalMin       = qteMin;
        qteIntervalMax       = qteMax;
        qteSuccessBonus      = qteSuccess;
        qteCritBonus         = qteCrit;
        computersNeededForWin = computersNeeded;
    }

    public static void setExperimentSettings(boolean enableThreePerks) {
        threePerksEnabled = enableThreePerks;
    }

    // ── Геттеры — Игра ────────────────────────────────────────────────────
    public static int   getHpBoost()       { return hpBoost; }
    public static int   getManiacCount()   { return maniacCount; }
    public static int   getGameTime()      { return gameTime; }
    public static int   getSelectedMap()   { return selectedMap; }
    public static boolean isThreePerksEnabled() { return threePerksEnabled; }
    public static int getPerkLimit() {
        return threePerksEnabled
                ? GameSettings.EXPERIMENTAL_PERK_LIMIT
                : GameSettings.DEFAULT_PERK_LIMIT;
    }

    // ── Геттеры — Компьютеры ──────────────────────────────────────────────
    public static float getHackPointsRequired()    { return hackPointsRequired; }
    public static float getPointsPerPlayer()       { return pointsPerPlayer; }
    public static int   getMaxBonusPlayers()       { return maxBonusPlayers; }
    public static float getHackerRadius()          { return hackerRadius; }
    public static float getSupportRadius()         { return supportRadius; }
    public static int   getQteIntervalMin()        { return qteIntervalMin; }
    public static int   getQteIntervalMax()        { return qteIntervalMax; }
    public static float getQteSuccessBonus()       { return qteSuccessBonus; }
    public static float getQteCritBonus()          { return qteCritBonus; }
    public static int   getComputersNeededForWin() { return computersNeededForWin; }
}
