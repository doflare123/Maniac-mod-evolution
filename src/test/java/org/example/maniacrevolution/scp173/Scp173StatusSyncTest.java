package org.example.maniacrevolution.scp173;

import net.minecraft.resources.ResourceLocation;
import org.example.maniacrevolution.network.packets.Scp173StatusPacket;
import org.example.maniacrevolution.scp173.client.Scp173HudState;

/** Packet policy and visual interpolation without a game window. */
public final class Scp173StatusSyncTest {
    private static int checks;
    public static void run() {
        var off = idle(100).packet();
        check(Scp173StatusSync.shouldSend(null, off), "initial inactive snapshot");
        check(!Scp173StatusSync.shouldSend(off, idle(1300).packet()), "idle timestamps do not cause packets");
        var on = new State(100).packet();
        check(Scp173StatusSync.shouldSend(off, on), "observer activation is immediate");
        check(Scp173StatusSync.shouldSend(on, off), "deactivation is immediate");
        check(!Scp173StatusSync.shouldSend(on, new State(104).packet())
                && Scp173StatusSync.shouldSend(on, new State(105).packet()), "active correction is every five ticks");

        Scp173StatusPacket[] sent = new Scp173StatusPacket[20];
        int lobbyPackets = 0;
        for (int tick = 0; tick < 1200; tick++) for (int player = 0; player < sent.length; player++) {
            var next = idle(tick).packet();
            if (Scp173StatusSync.shouldSend(sent[player], next)) { sent[player] = next; lobbyPackets++; }
        }
        check(lobbyPackets == 20, "twenty idle players receive only twenty initial packets in a minute");
        Scp173StatusPacket last = null;
        int corrections = 0;
        for (int tick = 0; tick < 1200; tick++) {
            var next = new State(tick).packet();
            if (Scp173StatusSync.shouldSend(last, next)) { last = next; corrections++; }
        }
        check(corrections == 240, "steady active state is corrected four times per second");

        var base = statue(100);
        var changed = statue(101);
        changed.meter = 0.6; changed.pressure = 0.8; changed.tension++; changed.momentum--;
        changed.light--; changed.cost -= 0.01f;
        check(!Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "continuous counters do not bypass the interval");
        changed.tick = 105;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "latest counters are delivered at the interval");
        changed = statue(101); changed.held = true;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "hold starts immediately");
        base.held = true; changed.held = false;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "hold releases immediately");

        var blink = new State(101); blink.blink = 10;
        check(Scp173StatusSync.shouldSend(on, blink.packet()), "blink starts immediately");
        var tickingBlink = new State(102); tickingBlink.blink = 9;
        check(!Scp173StatusSync.shouldSend(blink.packet(), tickingBlink.packet()), "same blink deadline is not resent each tick");
        tickingBlink.blink = 10;
        check(Scp173StatusSync.shouldSend(blink.packet(), tickingBlink.packet()), "a refreshed blink deadline is immediate");
        check(Scp173StatusSync.shouldSend(blink.packet(), new State(111).packet()), "blink ends immediately");
        var forced = idle(101); forced.blink = 16; forced.duration = 16;
        check(Scp173StatusSync.active(forced.packet()) && Scp173StatusSync.shouldSend(off, forced.packet()), "forced downed blink counts as active");
        check(Scp173StatusSync.shouldSend(forced.packet(), idle(117).packet()), "forced downed blink receives a final reset");

        for (int timer = 0; timer < 4; timer++) {
            var start = statue(101);
            setTimer(start, timer, 30);
            var next = statue(102);
            setTimer(next, timer, 29);
            check(Scp173StatusSync.shouldSend(statue(100).packet(), start.packet()), "effect/cooldown onset is immediate");
            check(!Scp173StatusSync.shouldSend(start.packet(), next.packet()), "unchanged effect deadline is throttled");
            var ending = statue(130);
            setTimer(ending, timer, 1);
            check(Scp173StatusSync.shouldSend(ending.packet(), statue(131).packet()), "effect/cooldown end is immediate");
        }
        base = statue(100); base.light = 1;
        changed = statue(101); changed.light = 0;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "light cooldown readiness is immediate");
        base = statue(100); changed = statue(101); changed.cost = 0;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "free light threshold is immediate");
        base.tension = 199; changed = statue(101); changed.tension = 200;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "tension readiness is immediate");
        base.tension = 200; changed.tension = 0;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "spent tension is immediate");
        base = statue(100); changed = statue(101); changed.momentum = 160;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "maximum momentum is immediate");
        changed.momentum = 0;
        check(Scp173StatusSync.shouldSend(base.packet(), changed.packet()), "empty momentum is immediate");
        var dimension = idle(101); dimension.dimension = new ResourceLocation("minecraft", "the_nether");
        check(Scp173StatusSync.shouldSend(off, dimension.packet()), "new dimension gets an initial snapshot even while inactive");
        check(Scp173StatusSync.shouldSend(off, idle(90).packet()), "clock remap forces a fresh snapshot");

        var hud = new Scp173HudState();
        var first = new State(100); first.meter = 1; first.pressure = 0;
        hud.accept(first.packet());
        var next = new State(105); next.meter = 0.5; next.pressure = 0.2;
        hud.accept(next.packet());
        near(hud.meter(105), 1, "meter does not jump on ordinary correction");
        near(hud.meter(107.5), 0.75, "meter interpolates between corrections");
        near(hud.pressure(107.5), 0.1, "pressure interpolates between corrections");
        near(hud.meter(120), 0.5, "interpolation stops at the authoritative target");
        next = new State(106); next.blink = 10; next.meter = 1;
        hud.accept(next.packet());
        near(hud.meter(106), 1, "blink refills the meter immediately");
        hud.accept(statue(110).packet());
        next = statue(115); next.tension = 25; next.momentum = 35;
        hud.accept(next.packet());
        near(hud.tension(117.5), 22.5, "tension bar moves smoothly");
        near(hud.momentum(117.5), 32.5, "momentum bar moves smoothly");
        next = statue(116); next.tension = 200; next.momentum = 160;
        hud.accept(next.packet());
        near(hud.tension(116), 200, "ready tension is never visually delayed");
        near(hud.momentum(116), 160, "full momentum is never visually delayed");
        next = statue(117); next.tension = 0; next.momentum = 0;
        hud.accept(next.packet());
        near(hud.tension(117), 0, "spent tension clears immediately");
        near(hud.momentum(117), 0, "empty momentum clears immediately");
        hud.reset();
        near(hud.meter(1000), 1, "disconnect resets the meter");
        near(hud.tension(1000), 0, "disconnect resets statue charge");
        System.out.println("SCP-173 status sync: " + checks + " checks passed.");
    }

    private static void setTimer(State state, int timer, int value) {
        switch (timer) {
            case 0 -> state.blackout = value;
            case 1 -> state.melee = value;
            case 2 -> state.impact = value;
            case 3 -> state.lightDuration = value;
            default -> throw new AssertionError();
        }
    }
    private static State idle(long tick) { var s = new State(tick); s.observer = false; return s; }
    private static State statue(long tick) {
        var s = idle(tick); s.statue = true; s.light = 200; s.cost = 8; s.tension = 20; s.momentum = 30; return s;
    }
    private static final class State {
        ResourceLocation dimension = new ResourceLocation("minecraft", "overworld");
        long tick;
        boolean observer = true, statue, held;
        int blink, duration = 10, blackout, melee, impact, lightDuration, tension, momentum;
        double meter = 0.8, pressure = 0.2, light;
        float cost = 10;
        State(long tick) { this.tick = tick; }
        Scp173StatusPacket packet() {
            return new Scp173StatusPacket(dimension, tick, observer, blink, duration, meter, pressure, blackout,
                    statue, held, melee, light, cost, impact, lightDuration, tension, momentum);
        }
    }
    private static void near(double actual, double expected, String message) { check(Math.abs(actual - expected) < 1e-8, message); }
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
