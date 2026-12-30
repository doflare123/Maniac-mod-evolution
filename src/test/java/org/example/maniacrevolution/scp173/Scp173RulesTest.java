package org.example.maniacrevolution.scp173;

/** Run with verifyScp173; no game window or live server required. */
public final class Scp173RulesTest {
    private static int checks;
    public static void main(String[] args) {
        check(Scp173Rules.active(true, true, 1, 13, "maniac"), "active class");
        check(!Scp173Rules.active(true, true, 0, 13, "maniac"), "lobby");
        check(!Scp173Rules.active(true, true, 4, 13, "maniac"), "after match");
        check(!Scp173Rules.active(true, false, 1, 13, "maniac"), "creative/spectator statue");
        check(!Scp173Rules.active(true, true, 1, 9, "maniac"), "Warden unaffected");
        check(!Scp173Rules.active(true, true, 1, 13, "survivors"), "team change");
        check(!Scp173Rules.active(false, true, 1, 13, "maniac"), "dead statue");
        check(Scp173Rules.observer(true, true, false, "survivors"), "living survivor");
        check(!Scp173Rules.observer(true, true, true, "survivors"), "downed");
        check(!Scp173Rules.observer(false, true, false, "survivors"), "dead");
        check(!Scp173Rules.observer(true, false, false, "survivors"), "spectator/creative");
        check(!Scp173Rules.observer(true, true, false, "maniac"), "maniac observer");
        check(!Scp173Rules.observer(true, true, false, null), "no team");
        check(view(0, 0, 20, 0, 0), "20-block boundary");
        check(!view(0, 0, 20.001, 0, 0), "outside range");
        check(!view(0, 0, -2, 0, 0), "behind head, regardless of camera");
        check(view(-2, 0, 0, 90, 0), "Minecraft yaw convention");
        check(view(0, 2, 0, 0, -90), "looking straight up");
        check(!view(0, 2, 0, 0, 0), "above vertical FOV");
        check(view(0, 0, 2, 360, 0), "yaw wrapping");
        for (double yaw : new double[]{-179, 0, 179}) {
            for (double pitch : new double[]{-35, 0, 35}) {
                check(atAngles(yaw + 60, pitch + 40, yaw, pitch), "rectangular corner inside");
                check(atAngles(yaw - 60, pitch - 40, yaw, pitch), "opposite corner inside");
                check(!atAngles(yaw + 60.01, pitch, yaw, pitch), "outside horizontal edge");
                check(!atAngles(yaw, pitch + 40.01, yaw, pitch), "outside vertical edge");
            }
        }
        check(!view(Double.NaN, 0, 0, 0, 0), "NaN rejected");
        check(!view(0, 0, 1, Double.POSITIVE_INFINITY, 0), "infinite rotation rejected");
        var eye = new net.minecraft.world.phys.Vec3(0, 1.62, 0);
        var corner = new net.minecraft.world.phys.AABB(0.3, 0, 0.17, 0.9, 1.5, 0.77);
        check(Scp173CombatGeometry.contact(corner, eye, eye.add(3, 0, 0)).isPresent(), "close crouched target by wall");
        check(Scp173CombatGeometry.contact(corner, eye, eye.add(-3, 0, 0)).isEmpty(), "no backward melee");
        check(Scp173CombatGeometry.contact(corner.move(1, 0, 0), eye, eye.add(3, 0, 0)).isEmpty(), "close assist limited to contact");
        var blink = new Scp173BlinkState();
        for (int tick = 1; tick < 200; tick++) blink.tick(tick, false);
        check(blink.remaining(199) == 0, "baseline has not expired before ten seconds");
        blink.tick(200, false);
        check(blink.remaining(200) == 10 && blink.remaining(209) == 1 && blink.remaining(210) == 0, "automatic blink is half a second");
        check(!blink.blink(201), "spam cannot extend a current blink");
        var pressure = new Scp173BlinkState();
        for (int tick = 1; tick <= 500; tick++) pressure.tick(tick, true);
        check(Math.abs(pressure.pressure() - 1) < 1e-9, "25 seconds to maximum pressure");
        pressure.forceBlink(500);
        for (int tick = 501; tick <= 608; tick++) pressure.tick(tick, true);
        check(pressure.remaining(608) == 0, "99 ticks at full pressure");
        pressure.tick(609, true);
        check(pressure.remaining(609) == 10, "five seconds at full pressure");
        for (int tick = 610; tick < 1110; tick++) pressure.tick(tick, false);
        check(pressure.pressure() < 1e-8, "25 seconds to recover pressure");
        var first = new Scp173BlinkState(); var second = new Scp173BlinkState();
        first.blink(10); second.blink(12);
        check(first.remaining(19) > 0 && second.remaining(19) > 0 && first.remaining(20) == 0, "only overlapping blink windows release both observers");
        var ability = new Scp173AbilityState();
        check(ability.lightReady() && ability.cost() == 10, "light ready initially at ten mana");
        for (int tick = 0; tick < 100; tick++) ability.tick(2);
        check(Math.abs(ability.observation() - 130) < 1e-7, "two observers add 30 percent discount rate");
        double saved = ability.observation(); ability.tick(0);
        check(ability.observation() == saved, "discount persists without observers");
        for (int tick = 0; tick < 1100; tick++) ability.tick(1);
        check(ability.cost() == 0, "full discount costs zero mana");
        ability.usedLight();
        check(!ability.lightReady() && ability.cost() == 10, "successful activation resets discount and starts cooldown");
        for (int tick = 0; tick < 100; tick++) ability.tick(2);
        check(Math.abs(ability.lightCooldown() - 3460) < 1e-7, "cooldown runs at 1.4 independently of 1.3 discount rate");
        check(ability.melee(0) && !ability.melee(99) && ability.melee(100), "five-second strike cooldown");
        ability.changeClock(60, 1000);
        check(ability.meleeCooldown(1000) == 140
                && ability.cost() < 10, "dimension clock remap preserves cooldown and discount");
        var miss = new Scp173AbilityState();
        miss.missedMelee(10);
        check(miss.meleeCooldown(10) == 0 && miss.melee(10), "miss result cannot create a strike from idle");
        miss.missedMelee(10);
        check(miss.meleeCooldown(10) == 30 && miss.meleeCooldown(39) == 1
                && !miss.melee(39) && miss.melee(40), "clean miss recovers at exactly 1.5 seconds");
        miss.missedMelee(10);
        check(miss.meleeCooldown(40) == 100, "stale miss cannot shorten a later strike");
        var remappedMiss = new Scp173AbilityState();
        remappedMiss.melee(10);
        remappedMiss.missedMelee(10);
        remappedMiss.changeClock(20, 1000);
        check(remappedMiss.meleeCooldown(1000) == 20 && remappedMiss.meleeCooldown(1020) == 0,
                "dimension clock remap preserves short recovery");
        var charge = new Scp173AbilityState();
        check(charge.movementBonus() == 0.5 && !charge.useTension(), "initial speed and empty tension");
        for (int tick = 0; tick < 159; tick++) charge.tick(3);
        check(charge.tension() == 159 && charge.movementBonus() < 1.0, "watchers charge once per tick");
        charge.tick(1);
        check(charge.movementBonus() == 0.5, "watching never increases speed");
        for (int tick = 0; tick < 39; tick++) charge.tick(1);
        check(charge.tension() == 199 && !charge.useTension(), "cannot spend partial tension");
        for (int tick = 0; tick < 100; tick++) charge.tick(0);
        check(charge.tension() == 199 && charge.movementBonus() == 0.5, "tension survives idle time");
        check(charge.tick(1) && !charge.tick(1), "ready cue fires once at 200 watched ticks");
        check(charge.useTension() && charge.tension() == 0 && !charge.useTension()
                && charge.movementBonus() == 0.5, "activation consumes only tension");
        for (int tick = 0; tick < 39; tick++) charge.tick(0);
        check(charge.movementBonus() == 0.5 && charge.momentum() == 0, "constant speed after release");
        var forced = new Scp173BlinkState();
        forced.blink(10);
        forced.forceBlink(15);
        check(forced.remaining(15) == 10 && forced.forcedBlinking(24) && !forced.forcedBlinking(25),
                "forced blink synchronizes a survivor already blinking");
        check(Scp173AbilityState.tensionBlinkTicks(0) == 10 && Scp173AbilityState.tensionBlinkTicks(1) == 10,
                "zero or one observer keeps the half-second tension blink");
        for (int count : new int[]{2, 3, 20}) {
            check(Scp173AbilityState.tensionBlinkTicks(count) == 16, "multiple observers get a 0.8-second tension blink");
        }
        forced.forceBlink(30, Scp173AbilityState.tensionBlinkTicks(2));
        check(forced.duration() == 16 && forced.remaining(30) == 16 && forced.remaining(40) == 6,
                "enhanced tension lasts beyond the old half-second deadline");
        check(forced.forcedBlinking(45) && !forced.forcedBlinking(46) && forced.remaining(46) == 0,
                "enhanced tension ends after exactly sixteen ticks");
        check(!forced.blink(40) && forced.duration() == 16, "manual input cannot shorten the forced window");
        check(forced.blink(46) && forced.duration() == 10 && forced.remaining(46) == 10,
                "the next ordinary blink returns to half a second");
        check(Math.abs(Scp173Rules.darknessRange(1, 0) - 3) < 1e-8, "darkness pulse minimum three");
        check(Math.abs(Scp173Rules.darknessRange(1, 40) - 20) < 1e-8, "darkness pulse returns to twenty");
        check(Scp173Rules.darknessRange(0.5, 0) == 11.5, "darkness factor interpolates range");
        check(!Scp173Rules.inView(0, 0, 3.01, 0, 0, 3) && Scp173Rules.inView(0, 0, 3, 0, 0, 3), "blindness range boundary");
        check(!Scp173Rules.inView(0, 0, 1.01, 0, 0, 1), "blackout range boundary");
        for (boolean held : new boolean[]{false, true}) for (boolean target : new boolean[]{false, true}) {
            var pixels = Scp173Presentation.reticle(target, held, false);
            check(pixels.stream().allMatch(p -> pixels.stream().anyMatch(q -> q.x() == -p.x() && q.y() == -p.y() && q.color() == p.color())),
                    "reticle stays pixel-symmetric in each gameplay state");
        }
        check(Scp173Presentation.reach(0) == 0 && Scp173Presentation.reach(8) == 0, "strike begins and ends at rest");
        check(Scp173Presentation.reach(2) == 1 && Scp173Presentation.reach(5) > 0, "strike reaches and returns");
        check(Scp173Presentation.reach(Double.NaN) == 0, "invalid animation time remains at rest");
        for (int cooldown : new int[]{30, 100}) {
            check(Scp173Presentation.strikeStarted(50, 0, 51, cooldown), "both recovery lengths start an immediate strike gesture");
            check(!Scp173Presentation.strikeStarted(51, cooldown, 52, cooldown - 1), "timer corrections do not restart the gesture");
        }
        check(Scp173Presentation.strikeStarted(70, 1, 71, 30)
                && Scp173Presentation.strikeStarted(70, 1, 71, 100), "next strike animates at the exact recovery boundary");
        check(!Scp173Presentation.strikeStarted(70, 1, 71, 0)
                && !Scp173Presentation.strikeStarted(71, 0, 70, 30), "idle and old packets do not start a gesture");
        check(Scp173Presentation.blinkClosure(10) == 0 && Scp173Presentation.blinkClosure(0) == 0, "blink starts and ends open");
        check(Scp173Presentation.blinkClosure(9) == 0.5F && Scp173Presentation.blinkClosure(1) == 0.5F, "eyelids move symmetrically");
        check(Scp173Presentation.blinkClosure(8) == 1 && Scp173Presentation.blinkClosure(2) == 1, "eyes fully shut during middle six ticks");
        check(Scp173Presentation.blinkClosure(Double.NaN) == 0, "invalid blink timing remains open");
        check(Scp173Presentation.blinkClosure(16, 16) == 0 && Scp173Presentation.blinkClosure(0, 16) == 0,
                "enhanced blink starts and ends open");
        check(Scp173Presentation.blinkClosure(15, 16) == 0.5F && Scp173Presentation.blinkClosure(1, 16) == 0.5F,
                "enhanced blink keeps the ordinary eyelid speed");
        for (int remaining = 2; remaining <= 14; remaining++) {
            check(Scp173Presentation.blinkClosure(remaining, 16) == 1,
                    "enhanced blink stays closed throughout the longer middle phase");
        }
        check(Scp173Presentation.blinkClosure(17, 16) == 0 && Scp173Presentation.blinkClosure(1, 0) == 0,
                "invalid enhanced timing remains open");
        Scp173StatusSyncTest.run();
        Scp173GeometryTransformTest.run();
        System.out.println("SCP-173 rules: " + checks + " checks passed.");
    }

    private static boolean atAngles(double targetYaw, double targetPitch, double yaw, double pitch) {
        double horizontal = 10 * Math.cos(Math.toRadians(targetPitch));
        return view(-horizontal * Math.sin(Math.toRadians(targetYaw)), -10 * Math.sin(Math.toRadians(targetPitch)),
                horizontal * Math.cos(Math.toRadians(targetYaw)), yaw, pitch);
    }
    private static boolean view(double x, double y, double z, double yaw, double pitch) {
        return Scp173Rules.inView(x, y, z, yaw, pitch);
    }
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
}
