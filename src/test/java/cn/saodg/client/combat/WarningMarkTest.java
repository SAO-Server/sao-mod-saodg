package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.domain.encounter.SentinelCadence;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.network.CombatEffect;
import cn.saodg.platform.forge.network.CombatEffect.Answer;
import cn.saodg.platform.forge.network.CombatEffect.Style;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A warning may only promise what is true: gold can be blocked, red cannot, cyan can be interrupted. */
class WarningMarkTest {
    private static final AttackZone SWEEP = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)), CLEAVE = new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)), THRUST = new AttackZone(AttackZone.Shape.LANE, 5, .8), CHARGE = new AttackZone(AttackZone.Shape.LANE, 9, 1.5);
    private static CombatEffect warning(Style style, AttackZone zone) { return new CombatEffect(CombatEffect.Kind.WINDUP, style, 1, 2, Vec3.ZERO, .6F, .8F, zone, 30, 0); }

    @Test void onlyTheChargeCannotBeBlocked() {
        for (var zone : new AttackZone[] {SWEEP, THRUST, AttackZone.circle(2.75)}) { assertEquals(Answer.BLOCK, warning(Style.HEAVY, zone).answer()); assertEquals(Answer.INTERRUPT, warning(Style.INTERRUPTIBLE, zone).answer()); }
        assertEquals(Answer.BLOCK, warning(Style.BOSS, CLEAVE).answer()); assertEquals(Answer.BLOCK, warning(Style.BOSS, AttackZone.circle(5)).answer()); assertEquals(Answer.DODGE, warning(Style.BOSS, CHARGE).answer());
    }
    /** Why the charge is red: a guard counts within about seventy degrees of the attacker's place, and that place is never in front of whoever faces the charge. */
    @Test void aChargingBossHasReachedItsVictimWhenTheHitIsTested() {
        for (double distance : new double[] {3, 6, 9, 12}) {
            var charge = new SentinelCharge(0, 12, distance); int hits = 0;
            for (int tick = 0; tick < 12; tick++) {
                var step = charge.advance(tick);
                for (double along = 0; along <= distance; along += .05) { for (double side = -1.5; side <= 1.5; side += .25) {
                    if (!SentinelCadence.chargeContains(side, along - step.from(), 0, 1, step.to() - step.from(), 1.5)) { continue; } hits++;
                    double toBoss = Math.hypot(side, step.to() - along), facing = toBoss < 1.0E-6 ? 0 : -(step.to() - along) / toBoss; assertTrue(facing < .35, "Blocked at " + along + " in tick " + tick);
                } }
            }
            assertTrue(hits > 0);
        }
    }
    @Test void warningsUseTheColoursOfTheDuelHud() {
        var gold = CombatPalette.of(cue(Style.HEAVY, SWEEP)).tint(); var red = CombatPalette.of(cue(Style.BOSS, CHARGE)).tint(); var cyan = CombatPalette.of(cue(Style.INTERRUPTIBLE, SWEEP)).tint();
        assertEquals(gold, CombatPalette.of(cue(Style.BOSS, CLEAVE)).tint()); assertTrue(gold.y > .7F && gold.z < .3F, "gold, not orange"); assertTrue(red.y < .25F && red.z < .3F); assertTrue(cyan.x < .3F && cyan.z > .9F);
        assertTrue(light(gold) > 2 * light(red), "They differ in brightness too, for whoever cannot tell them apart by hue");
    }
    /** Relative luminance, as contrast between colours is measured. */
    private static double light(org.joml.Vector3f color) { return .2126 * Math.pow(color.x, 2.2) + .7152 * Math.pow(color.y, 2.2) + .0722 * Math.pow(color.z, 2.2); }
    private static CombatCue cue(Style style, AttackZone zone) { return new CombatCue(warning(style, zone), null, 0); }

    @Test void signsLieInsideTheirZoneFromEveryView() {
        for (var style : new Style[] {Style.HEAVY, Style.INTERRUPTIBLE, Style.BOSS}) { for (var zone : new AttackZone[] {SWEEP, CLEAVE, THRUST, CHARGE, AttackZone.circle(2.75), AttackZone.circle(5)}) { for (int view = 0; view < 16; view++) {
            var mark = WarningMark.of(warning(style, zone), Math.sin(view * Math.PI / 8), Math.cos(view * Math.PI / 8)); double[] glyph = mark.glyph(); double move = mark.answer() == Answer.DODGE ? zone.extent() / 2 : 0;
            for (int i = 0; i < glyph.length; i += 2) { double[] at = mark.place(glyph[i], glyph[i + 1]); assertTrue(zone.distance(at[0], at[1] + move) < -.05, style + " " + zone + " at " + at[0] + "," + at[1]); }
        } } }
    }
    @Test void whoeverStandsOnTheSignGetsItInFrontOfThem() {
        for (var zone : new AttackZone[] {AttackZone.circle(5), CLEAVE, THRUST, SWEEP, AttackZone.circle(2.75)}) { for (int view = 0; view < 16; view++) {
            double lookX = Math.sin(view * Math.PI / 8), lookZ = Math.cos(view * Math.PI / 8); var mark = WarningMark.of(warning(Style.HEAVY, zone), lookX, lookZ); double[] place = mark.stand(zone, mark.side(), mark.along()), far = mark.stand(zone, mark.side() + 2.5, mark.along());
            assertEquals(mark.side(), far[0]); assertEquals(mark.along(), far[1]); double ahead = (place[0] - mark.side()) * mark.upSide() + (place[1] - mark.along()) * mark.upAlong(); assertTrue(ahead >= 0); if (zone.shape() == AttackZone.Shape.CIRCLE && zone.extent() == 5) { assertTrue(ahead > 2.5, "Room enough in a slam"); }
            double[] glyph = mark.glyph(); var moved = mark.at(place); for (int i = 0; i < glyph.length; i += 2) { double[] at = moved.place(glyph[i], glyph[i + 1]); assertTrue(zone.distance(at[0], at[1]) < -.05); }
        } }
    }
    @Test void closeConeSignKeepsItsAnchorAndLeavesTheFrontVisible() {
        for (var zone : new AttackZone[] {SWEEP, CLEAVE}) {
            var sign = WarningMark.of(warning(Style.HEAVY, zone), 1, 0);
            var close = sign.fitted(zone, 4.5, 1.43);
            assertEquals(sign.side(), close.side());
            assertEquals(sign.along(), close.along());
            assertEquals(sign.upSide(), close.upSide());
            assertEquals(sign.upAlong(), close.upAlong());
            assertTrue(close.size() < sign.size());
            assertTrue(close.size() * 1.43 / 4.5 <= .176);
            assertTrue(sign.fitted(zone, .1, 1.43).size() > .4 * sign.size());
            assertEquals(sign, sign.fitted(zone, 15, 1.43));
            assertEquals(sign, sign.fitted(zone, 4, 0));
        }
        var bolt = WarningMark.of(warning(Style.INTERRUPTIBLE, SWEEP), 1, 0);
        var arrows = WarningMark.of(warning(Style.BOSS, CHARGE), 1, 0);
        assertEquals(bolt, bolt.fitted(SWEEP, 2, 1.43));
        assertEquals(arrows, arrows.fitted(CHARGE, 2, 1.43));
    }

    @Test void aShieldStandsUprightForWhoeverLooksAtIt() {
        var effect = warning(Style.HEAVY, AttackZone.circle(3)); var mark = WarningMark.of(effect, 1, 0); double[] top = mark.place(0, 1), right = mark.place(1, 0);
        var up = effect.point(top[0], top[1]); var across = effect.point(right[0], right[1]); assertTrue(up.x > 1); assertEquals(0, up.z, 1.0E-5); assertEquals(0, across.x, 1.0E-5); assertTrue(across.z > .5, "The player's right when looking east is south");
    }
}
