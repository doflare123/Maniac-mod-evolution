package org.example.maniacrevolution.stamina;

import org.example.maniacrevolution.character.maniac.Scp173Class;
import org.example.maniacrevolution.character.maniac.WardenClass;

/** Recovery rates are hundredths of a point per tick. The HUD uses ten normalized cells. */
public record StaminaProfile(int capacity, int drain, int walking, int standing,
                             int jump, int dash, int sprintBonusPercent) {
    public static final StaminaProfile DEFAULT = new StaminaProfile(1000, 2, 100, 115, 100, 200, 15);
    public static final StaminaProfile WARDEN = new StaminaProfile(480, 4, 300, 400, 48, 96, 75);
    public static final StaminaProfile MANIAC = new StaminaProfile(1000, 8, 300, 345, 100, 200, 32);
    public static final StaminaProfile STATUE = new StaminaProfile(1000, 8, 300, 345, 100, 200, 32);

    public static StaminaProfile maniac(int id) {
        return switch (id) {
            case WardenClass.SCOREBOARD_ID -> WARDEN;
            case Scp173Class.SCOREBOARD_ID -> STATUE;
            default -> MANIAC;
        };
    }

    public static StaminaProfile active(int phase, String team, int id) {
        if (!"maniac".equalsIgnoreCase(team)) return DEFAULT;
        return phase >= 1 && phase <= 3 ? maniac(id) : MANIAC;
    }

    public int normalized(int amount) { return amount * Stamina.MAX / capacity; }
    public double runSeconds() { return Math.ceil((double) capacity / drain) / 20; }
    public double walkSeconds() { return Math.ceil(100.0 * capacity / walking) / 20; }
    public double standSeconds() { return Math.ceil(100.0 * capacity / standing) / 20; }
}
