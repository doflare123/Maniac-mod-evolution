package org.example.maniacrevolution.scp173.client;

import org.example.maniacrevolution.network.packets.Scp173StatusPacket;
import org.example.maniacrevolution.scp173.Scp173AbilityState;
import org.example.maniacrevolution.scp173.Scp173StatusSync;

/** Interpolated bars only; ability gates and timer deadlines keep using authoritative packets. */
public final class Scp173HudState {
    private Scp173StatusPacket target;
    private double meterFrom, pressureFrom, tensionFrom, momentumFrom;

    public void accept(Scp173StatusPacket next) {
        if (target == null || !target.dimension().equals(next.dimension()) || next.tick() < target.tick()
                || target.statue() != next.statue() || target.blinkEnabled() != next.blinkEnabled()) {
            meterFrom = next.meter(); pressureFrom = next.pressure();
            tensionFrom = next.tension(); momentumFrom = next.momentum();
        } else {
            meterFrom = meter(next.tick()); pressureFrom = pressure(next.tick());
            tensionFrom = tension(next.tick()); momentumFrom = momentum(next.tick());
            if (next.blink() > 0 && Scp173StatusSync.blinkChanged(target, next)) meterFrom = next.meter();
            if (next.tension() < target.tension() || next.tension() >= Scp173AbilityState.TENSION_TICKS) tensionFrom = next.tension();
            if (next.momentum() == 0 || next.momentum() >= Scp173AbilityState.MOMENTUM_TICKS) momentumFrom = next.momentum();
        }
        target = next;
    }

    private double blend(double from, double to, double tick) {
        double progress = Math.max(0, Math.min(1, (tick - target.tick()) / Scp173StatusSync.CORRECTION_INTERVAL));
        return from + (to - from) * progress;
    }
    public double meter(double tick) { return target == null ? 1 : blend(meterFrom, target.meter(), tick); }
    public double pressure(double tick) { return target == null ? 0 : blend(pressureFrom, target.pressure(), tick); }
    public double tension(double tick) { return target == null ? 0 : blend(tensionFrom, target.tension(), tick); }
    public double momentum(double tick) { return target == null ? 0 : blend(momentumFrom, target.momentum(), tick); }
    public void reset() { target = null; meterFrom = pressureFrom = tensionFrom = momentumFrom = 0; }
}
