package org.example.maniacrevolution.scp173;

import org.example.maniacrevolution.network.packets.Scp173StatusPacket;

/** Immediate gameplay transitions plus bounded corrections for continuously changing counters. */
public final class Scp173StatusSync {
    public static final int CORRECTION_INTERVAL = 5;
    private Scp173StatusSync() {}

    public static boolean active(Scp173StatusPacket state) {
        return state.statue() || state.blinkEnabled() || state.blink() > 0 || state.blackout() > 0;
    }

    public static boolean shouldSend(Scp173StatusPacket previous, Scp173StatusPacket next) {
        if (previous == null || !next.dimension().equals(previous.dimension()) || next.tick() < previous.tick()) return true;
        if (active(next) != active(previous)) return true;
        if (!active(next)) return false;
        if (next.statue() != previous.statue() || next.blinkEnabled() != previous.blinkEnabled()
                || next.held() != previous.held() || blinkChanged(previous, next)
                || timerChanged(previous.tick(), previous.blackout(), next.tick(), next.blackout())
                || timerChanged(previous.tick(), previous.melee(), next.tick(), next.melee())
                || timerChanged(previous.tick(), previous.impact(), next.tick(), next.impact())
                || timerChanged(previous.tick(), previous.lightDuration(), next.tick(), next.lightDuration())
                || (next.light() <= 1.0e-8) != (previous.light() <= 1.0e-8)
                || (next.cost() <= 0) != (previous.cost() <= 0)
                || (next.tension() >= Scp173AbilityState.TENSION_TICKS) != (previous.tension() >= Scp173AbilityState.TENSION_TICKS)
                || next.tension() < previous.tension()
                || (next.momentum() == 0) != (previous.momentum() == 0)
                || (next.momentum() >= Scp173AbilityState.MOMENTUM_TICKS) != (previous.momentum() >= Scp173AbilityState.MOMENTUM_TICKS)) return true;
        return next.tick() - previous.tick() >= CORRECTION_INTERVAL;
    }

    public static boolean blinkChanged(Scp173StatusPacket previous, Scp173StatusPacket next) {
        return timerChanged(previous.tick(), previous.blink(), next.tick(), next.blink())
                || next.blink() > 0 && next.blinkDuration() != previous.blinkDuration();
    }

    private static boolean timerChanged(long previousTick, int previousRemaining, long tick, int remaining) {
        if ((remaining > 0) != (previousRemaining > 0)) return true;
        return remaining > 0 && tick + remaining != previousTick + previousRemaining;
    }
}
