package org.example.maniacrevolution.stamina;

public final class Stamina {
    public static final int CELLS = 10;
    // Survivor walking recovery restores one point per tick.
    public static final int CELL = 5 * 20;
    public static final int MAX = CELLS * CELL;
    static final int SPRINT_DRAIN = 2;
    static final int MANIAC_SPRINT_DRAIN = 8;
    static final int WARDEN_SPRINT_DRAIN = MAX / (5 * 20);
    private static final int RECOVERY_SCALE = 100;
    private static final int STATIONARY_RECOVERY_BONUS = 15;

    private int amount;
    private int recoveryRemainder;

    public Stamina(int amount) {
        this.amount = Math.max(0, Math.min(MAX, amount));
    }

    public void restore() {
        amount = MAX;
        recoveryRemainder = 0;
    }

    public int amount() {
        return amount;
    }

    public void tick(boolean sprinting, boolean recovering, boolean stationary) {
        tick(sprinting, recovering, stationary, SPRINT_DRAIN);
    }

    void tick(boolean sprinting, boolean recovering, boolean stationary, int sprintDrain) {
        tick(sprinting, recovering, stationary, sprintDrain, 1);
    }

    void tick(boolean sprinting, boolean recovering, boolean stationary, int sprintDrain, int recoveryRate) {
        if (sprinting) {
            amount = Math.max(0, amount - sprintDrain);
        } else if (recovering && amount < MAX) {
            int recovery = recoveryRemainder + recoveryRate * (RECOVERY_SCALE + (stationary ? STATIONARY_RECOVERY_BONUS : 0));
            amount = Math.min(MAX, amount + recovery / RECOVERY_SCALE);
            recoveryRemainder = amount < MAX ? recovery % RECOVERY_SCALE : 0;
        }
    }

    public boolean spendJump() {
        return spend(CELL);
    }

    public boolean spend(int points) {
        if (points <= 0 || amount < points) return false;
        amount -= points;
        return true;
    }
}
