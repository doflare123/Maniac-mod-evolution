package org.example.maniacrevolution.stamina;

public final class Stamina {
    public static final int CELLS = 10;
    // Survivor walking recovery restores one point per tick.
    public static final int CELL = 5 * 20;
    public static final int MAX = CELLS * CELL;
    private int amount;
    private int recoveryRemainder, drainRemainder;
    private StaminaProfile lastProfile;

    public Stamina(int amount) {
        this.amount = Math.max(0, Math.min(MAX, amount));
    }

    public void restore() {
        amount = MAX;
        drainRemainder = recoveryRemainder = 0;
    }

    public int amount() {
        return amount;
    }

    public void tick(boolean sprinting, boolean recovering, boolean stationary) {
        tick(sprinting, recovering, stationary, StaminaProfile.DEFAULT);
    }

    // Keep the shared 1000-point save, HUD and statistics scale, carrying fractional ticks exactly.
    void tick(boolean sprinting, boolean recovering, boolean stationary, StaminaProfile profile) {
        if (lastProfile != profile) {
            lastProfile = profile;
            drainRemainder = recoveryRemainder = 0;
        }
        if (sprinting) {
            int drain = drainRemainder + MAX * profile.drain();
            amount = Math.max(0, amount - drain / profile.capacity());
            drainRemainder = amount > 0 ? drain % profile.capacity() : 0;
        } else if (recovering && amount < MAX) {
            int recovery = recoveryRemainder + MAX * (stationary ? profile.standing() : profile.walking());
            int scale = 100 * profile.capacity();
            amount = Math.min(MAX, amount + recovery / scale);
            recoveryRemainder = amount < MAX ? recovery % scale : 0;
            if (amount == MAX) drainRemainder = 0;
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
