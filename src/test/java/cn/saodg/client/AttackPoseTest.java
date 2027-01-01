package cn.saodg.client;

import cn.saodg.client.combat.CombatEffectsClient.Ending;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AttackPoseTest {
    @Test void cleaveGuardTurnsAwayAndRaisesOnlyTheExposedArm() {
        assertSame(AttackPose.NONE, AttackPose.guard(0));
        var right = AttackPose.guard(1);
        var left = AttackPose.guard(-1);
        assertEquals(right.rightX(), left.leftX());
        assertEquals(right.leftX(), left.rightX());
        assertTrue(right.rightX() < -2 && right.leftX() > -1.2F);
        assertEquals(right.twist(), -left.twist());
        assertEquals(right.stance().across(), -left.stance().across());
        assertEquals(0, right.stance().lift());
        assertTrue(right.stance().drop() > AttackPose.guard(.65F).stance().drop());
        assertSame(right, right.counter(AttackPose.COUNTER_TICKS, 1));
    }

    @Test void movementClearsTheGuardSoonerThanStandingStill() {
        for (int side : new int[]{-1, 1}) {
            float guard = 0;
            for (int i = 0; i < 10; i++) { guard = AttackPose.guardStep(guard, side, true); }
            assertEquals((float) side, guard);
            float walking = guard;
            for (int i = 0; i < 4; i++) {
                guard = AttackPose.guardStep(guard, 0, true);
                walking = AttackPose.guardStep(walking, 0, false);
            }
            assertEquals(0, walking);
            assertTrue(guard * side > .8F);
            for (int i = 0; i < 26; i++) { guard = AttackPose.guardStep(guard, 0, true); }
            assertEquals(0, guard);
        }
    }

    @Test void recoveredGuardReturnsToVanillaWithoutDroppingBothHands() {
        var guard = AttackPose.NONE.counter(18, 1);
        var returning = AttackPose.NONE.counter(21.5F, 1);
        assertEquals(.5F, returning.amount(), .001F);
        assertEquals(guard.rightX(), returning.rightX(), .001F);
        assertEquals(guard.leftX(), returning.leftX(), .001F);
    }

    @Test void swordCounterTurnsBeforeTheFootLandsThenFoldsAndRecovers() {
        var open = AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.RECOVER, 0, 0, 0);
        for (int side : new int[]{-1, 1}) {
            assertSame(open, open.counter(0, side));
            var recoil = open.counter(1.5F, side);
            assertTrue(recoil.lean() < -.3F && recoil.twist() * side > .7F);
            assertTrue(open.counter(2.5F, side).stance().lift() > 1);
            var plant = open.counter(5, side);
            var folded = open.counter(8, side);
            assertEquals(0, plant.stance().lift());
            assertEquals(plant.stance().step(), folded.stance().step());
            assertTrue(folded.lean() > .4F && folded.stance().drop() > plant.stance().drop());
            assertTrue(open.counter(17, side).leftX() < -1.5F);
            assertSame(AttackPose.NONE, AttackPose.NONE.counter(AttackPose.COUNTER_TICKS, side));
        }
    }

    @Test void aDriveRequiresALandedCleaveAndOnlyFinishesInRecoveryOrIdle() {
        for (int phase : new int[]{0, 2, 3}) {
            assertTrue(AttackPoses.cleaveRecovery(4, 0, phase, Ending.LANDED, false));
            assertFalse(AttackPoses.cleaveRecovery(-1, 0, phase, Ending.LANDED, false));
            assertTrue(AttackPoses.cleaveRecovery(-1, 0, phase, Ending.LANDED, true));
        }
        for (boolean continuing : new boolean[]{false, true}) {
            for (int attack = 0; attack <= 3; attack++) {
                assertFalse(AttackPoses.cleaveRecovery(attack, 0, 2, Ending.LANDED, continuing));
            }
            assertFalse(AttackPoses.cleaveRecovery(4, 3, 2, Ending.LANDED, continuing));
            assertFalse(AttackPoses.cleaveRecovery(4, 0, 1, Ending.LANDED, continuing));
            assertFalse(AttackPoses.cleaveRecovery(4, 0, 4, Ending.LANDED, continuing));
            assertFalse(AttackPoses.cleaveRecovery(4, 0, 2, Ending.CALLED_OFF, continuing));
            assertFalse(AttackPoses.cleaveRecovery(4, 0, 2, Ending.BROKEN, continuing));
            assertFalse(AttackPoses.cleaveRecovery(4, 0, 2, null, continuing));
        }
    }

    @Test void theSentinelReelsBeforeTheBootPlantsThenCoversAndYieldsToRest() {
        var open = AttackPose.of(AttackPose.Kind.CLEAVE, AttackPose.Move.RECOVER, 0, 0, 0);
        for (int side : new int[]{-1, 1}) {
            assertSame(open, open.drivenBack(0, side));
            var snap = open.drivenBack(1.6F, side);
            assertTrue(snap.lean() < -.35F && snap.twist() * side > .6F && snap.nod() < -.25F);
            assertTrue(open.drivenBack(2.6F, side).stance().lift() > 1);
            var plant = open.drivenBack(4.5F, side);
            var low = open.drivenBack(6.6F, side);
            assertEquals(0, plant.stance().lift());
            assertEquals(plant.stance().step(), low.stance().step());
            assertTrue(low.lean() > .3F && low.stance().drop() > plant.stance().drop());
            assertTrue(open.drivenBack(9, side).stance().lift() > .5F);
            var guard = AttackPose.NONE.drivenBack(11.3F, side);
            var fade = AttackPose.NONE.drivenBack(13, side);
            assertTrue(guard.leftX() < -1.5F && guard.rightX() < -1.4F);
            assertEquals(guard.leftX(), fade.leftX(), .001F);
            assertEquals(.5F, fade.amount(), .001F);
            assertSame(AttackPose.NONE, AttackPose.NONE.drivenBack(AttackPose.DRIVE_TICKS, side));
        }
    }

    @Test void cleaveDrawsOverheadAsSweepDropsToTheHip() {
        for (var kind : new AttackPose.Kind[] {AttackPose.Kind.CLEAVE, AttackPose.Kind.SWEEP}) {
            var before = AttackPose.of(kind, AttackPose.Move.WINDUP, 18, .60F, 0);
            var ready = AttackPose.of(kind, AttackPose.Move.WINDUP, 27, .90F, 0);
            assertTrue(ready.twist() > before.twist() + .50F);
            assertTrue(ready.leftX() > before.leftX() + .35F, "The free hand comes down");
            assertTrue(ready.stance().across() > 1 && ready.stance().forward() < -1);
            assertTrue(ready.stance().spread() > before.stance().spread() + .8F);
            if (kind == AttackPose.Kind.CLEAVE) {
                assertTrue(ready.rightX() < before.rightX() - .50F);
            } else {
                assertTrue(ready.rightX() > before.rightX() + .50F);
            }
        }
    }

    @Test void sweepLoadsTheRearFootBeforeTurningAndTuckingTheLeadFoot() {
        var kind = AttackPose.Kind.SWEEP;
        var guard = AttackPose.of(kind, AttackPose.Move.WINDUP, 6, .20F, 0);
        var shift = AttackPose.of(kind, AttackPose.Move.WINDUP, 12, .40F, 0);
        var turn = AttackPose.of(kind, AttackPose.Move.WINDUP, 18, .60F, 0);
        var load = AttackPose.of(kind, AttackPose.Move.WINDUP, 24, .80F, 0);
        assertTrue(shift.stance().forward() < guard.stance().forward() - .8F);
        assertTrue(shift.stance().across() > guard.stance().across() + .8F);
        assertTrue(shift.stance().lift() < .01F);
        assertTrue(turn.twist() > shift.twist() + .45F);
        assertTrue(turn.lean() < 0 && load.lean() > .12F);
        assertTrue(load.stance().drop() > turn.stance().drop() + .25F);
        assertTrue(load.stance().step() < turn.stance().step() - 2);
        var ready = AttackPose.of(kind, AttackPose.Move.WINDUP, 27, .90F, 0);
        var release = AttackPose.of(kind, AttackPose.Move.STRIKE, 0, 1, 0);
        assertEquals(ready.stance().forward(), release.stance().forward(), .001F);
        assertEquals(ready.rightX(), release.rightX(), .001F);
    }

    @Test void sweepShouldersGatherWhileTheWeightGoesDownAndSettleBeforeRelease() {
        var kind = AttackPose.Kind.SWEEP;
        var gathered = AttackPose.of(kind, AttackPose.Move.WINDUP, 21.6F, .72F, 0);
        var armed = AttackPose.of(kind, AttackPose.Move.WINDUP, 27, .90F, 0);
        assertTrue(gathered.rightX() < armed.rightX() - .55F);
        assertTrue(gathered.leftX() < armed.leftX() - .4F);
        assertTrue(gathered.stance().drop() > 2);
        assertEquals(armed, AttackPose.of(kind, AttackPose.Move.WINDUP, 30, 1, 0));
    }

    @Test void leadBootPlantsBeforeContactAndBothStayDownThroughTheFollowThrough() {
        for (var kind : new AttackPose.Kind[] {AttackPose.Kind.CLEAVE, AttackPose.Kind.SWEEP}) {
            float contact = AttackPose.swing(kind);
            var high = AttackPose.of(kind, AttackPose.Move.STRIKE, contact * .35F, 1, 0);
            var plant = AttackPose.of(kind, AttackPose.Move.STRIKE, contact * .75F, 1, 0);
            assertTrue(high.stance().lift() > 1.5F);
            assertEquals(0, plant.stance().lift(), 1e-5);
            assertTrue(plant.stance().step() > 4);
            for (float t = contact * .75F; t < contact + 2; t += .10F) {
                var pose = AttackPose.of(kind, AttackPose.Move.STRIKE, t, 1, 0);
                var stance = pose.stance();
                for (boolean right : new boolean[] {false, true}) {
                    var leg = stance.leg(right, pose.lean());
                    double length = 12 * leg.length();
                    double down = Math.cos(leg.roll()) * Math.cos(leg.pitch()) * length;
                    double back = Math.sin(leg.pitch()) * length;
                    double tip = stance.forward() - down * Math.sin(pose.lean()) - back * Math.cos(pose.lean());
                    assertEquals(right ? plant.stance().step() : -2, tip, .001, "No sliding as the body leans");
                }
            }
            assertEquals(0, AttackPose.of(kind, AttackPose.Move.STRIKE, 22, 1, 0).stance().weight(), 1e-6);
        }
    }

    @Test void lowestBootCornerTracksTheFloorEvenAsTheBodyDips() {
        for (var kind : new AttackPose.Kind[] {AttackPose.Kind.CLEAVE, AttackPose.Kind.SWEEP}) {
            for (float t = 0; t < AttackPose.swing(kind) + 2; t += .05F) {
                var pose = AttackPose.of(kind, AttackPose.Move.STRIKE, t, 1, 0);
                var stance = pose.stance();
                for (boolean right : new boolean[] {false, true}) {
                    var leg = stance.leg(right, pose.lean());
                    double lowest = 0;
                    for (int x : new int[]{-2, 2}) {
                        for (int z : new int[]{-2, 2}) {
                            double y = 12 * leg.length() * Math.cos(leg.pitch()) - z * Math.sin(leg.pitch());
                            double back = 12 * leg.length() * Math.sin(leg.pitch()) + z * Math.cos(leg.pitch());
                            y = y * Math.cos(leg.roll()) + x * Math.sin(leg.roll());
                            lowest = Math.max(lowest, y * Math.cos(pose.lean()) - back * Math.sin(pose.lean()));
                        }
                    }
                    assertEquals(12 - stance.drop() - (right ? stance.lift() : 0), lowest, .002);
                }
            }
        }
    }

    @Test void cleaveTransfersWeightToThePlantAndLetsTheShoulderRebound() {
        var kind = AttackPose.Kind.CLEAVE;
        float hit = AttackPose.swing(kind);
        var land = AttackPose.of(kind, AttackPose.Move.STRIKE, hit, 1, 0);
        var driven = AttackPose.of(kind, AttackPose.Move.STRIKE, hit + 1, 1, 0);
        var rebound = AttackPose.of(kind, AttackPose.Move.STRIKE, hit + 2.5F, 1, 0);
        assertEquals(land.stance().step(), driven.stance().step());
        assertTrue(driven.stance().forward() > land.stance().forward() + .5F);
        assertTrue(driven.stance().drop() > rebound.stance().drop());
        assertTrue(driven.bank() > land.bank());
        assertEquals(0, AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.STRIKE, hit, 1, 0).bank());
    }

    @Test void cleaveStartsSoonerAndFollowsThroughLowerThanSweep() {
        var cleave = AttackPose.Kind.CLEAVE;
        var sweep = AttackPose.Kind.SWEEP;
        float contact = AttackPose.swing(cleave);
        assertEquals(AttackPose.swing(sweep) + 1, contact);
        var land = AttackPose.of(cleave, AttackPose.Move.STRIKE, contact, 1, 0);
        var held = AttackPose.of(cleave, AttackPose.Move.STRIKE, contact + 2, 1, 0);
        assertTrue(held.rightX() > land.rightX() && held.lean() > land.lean() + .12F);
        assertTrue(held.lean() > AttackPose.of(sweep, AttackPose.Move.STRIKE, contact + 2, 1, 0).lean() + .20F);
    }

    @Test void everyAttackIsRaisedWithinHalfASecondAndThenKeepsBuilding() {
        for (var kind : AttackPose.Kind.values()) {
            var start = AttackPose.of(kind, AttackPose.Move.WINDUP, 0, 0, 0); var raised = AttackPose.of(kind, AttackPose.Move.WINDUP, 8, .3F, 0); var held = AttackPose.of(kind, AttackPose.Move.WINDUP, 28, 1, 0);
            assertEquals(0, start.amount(), 1.0E-6, kind + " starts from the vanilla pose"); assertEquals(1, raised.amount(), 1.0E-6);
            assertTrue(size(raised) > size(held) * .8, kind + " is readable early"); assertTrue(size(raised) < size(held), kind + " never stops drawing back");
        }
    }
    @Test void theStrikeLeavesFromTheWindupAndEndsOpen() {
        for (var kind : AttackPose.Kind.values()) {
            var first = AttackPose.of(kind, AttackPose.Move.STRIKE, 0, 1, 0); var windup = AttackPose.of(kind, AttackPose.Move.WINDUP, 40, 1, 0); var hit = AttackPose.of(kind, AttackPose.Move.STRIKE, 3, 1, 0);
            assertEquals(windup.twist(), first.twist(), .05, kind + " twist"); assertEquals(windup.rightX(), first.rightX(), .1, kind + " arm");
            assertTrue(Math.abs(hit.rightX() - first.rightX()) + Math.abs(hit.twist() - first.twist()) + Math.abs(hit.lean() - first.lean()) > .6, kind + " visibly strikes within three ticks");
            assertEquals(AttackPose.of(kind, AttackPose.Move.RECOVER, 0, 0, 0).nod(), AttackPose.of(kind, AttackPose.Move.STRIKE, 60, 0, 0).nod(), 1.0E-6);
        }
    }
    @Test void itCrouchesRightBeforeItStrikesAndDropsItsWeightIntoTheBlow() {
        assertEquals(0, AttackPose.press(AttackPose.Move.WINDUP, 12, .6F), "The hold itself is quiet"); assertEquals(.10F, AttackPose.press(AttackPose.Move.WINDUP, 20, .88F), 1.0E-6);
        assertEquals(AttackPose.press(AttackPose.Move.WINDUP, 22, 1), AttackPose.press(AttackPose.Move.STRIKE, 0, 1), 1.0E-6, "No jump where the strike leaves");
        assertTrue(AttackPose.press(AttackPose.Move.STRIKE, AttackPose.STRIKE_TICKS, 1) < 0); assertTrue(AttackPose.press(AttackPose.Move.STRIKE, AttackPose.STRIKE_TICKS + 1, 1) > .12F);
        assertTrue(AttackPose.press(AttackPose.Move.STRIKE, 20, 1) < .005F); assertEquals(0, AttackPose.press(AttackPose.Move.REST, 3, 0));
    }
    @Test void aGuardThrowsTheWeaponBackAndABossGivesWayLess() {
        var swung = AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.STRIKE, 4, 1, 0); var thrown = AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.RECOIL, 2.5F, 0, 0); assertTrue(thrown.lean() < 0 && swung.lean() > 0); assertTrue(thrown.rightX() < swung.rightX() - .5F);
        assertTrue(AttackPose.of(AttackPose.Kind.CLEAVE, AttackPose.Move.RECOIL, 2.5F, 0, 0).lean() > thrown.lean());
        assertEquals(AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.RECOVER, 0, 0, 0).nod(), AttackPose.of(AttackPose.Kind.SWEEP, AttackPose.Move.RECOIL, AttackPose.RECOIL_TICKS, 0, 0).nod(), 1.0E-6);
    }
    @Test void beingBrokenThrowsTheHeadBackAndRestIsVanilla() {
        assertTrue(AttackPose.of(AttackPose.Kind.CAST, AttackPose.Move.REEL, 3, 0, 0).nod() < -.4F); assertEquals(0, AttackPose.of(AttackPose.Kind.CAST, AttackPose.Move.REST, 9, 0, 0).amount());
    }
    @Test void beforeAChargeAFootIsDraggedBackThreeTimesAndTheBodyGoesDownWithIt() {
        float before = Float.NaN, most = 0, down = 0; int strokes = 0; boolean back = false;
        for (float due = 18; due > 0; due -= .1F) {
            float leg = AttackPose.scrape(due, 3, 6); if (leg > .6F && !back) { strokes++; back = true; } if (leg < 0) { back = false; }
            if (!Float.isNaN(before)) { assertTrue(Math.abs(leg - before) < .35F, "The foot never jumps, " + due); } before = leg; most = Math.max(most, Math.abs(leg)); down = Math.max(down, AttackPose.dip(due, 3, 6));
        }
        assertEquals(3, strokes); assertTrue(most <= .76F && down > .10F); assertTrue(AttackPose.dip(.2F, 3, 6) > .10F, "It leaves from its lowest");
        assertEquals(0, AttackPose.scrape(30, 3, 6)); assertEquals(0, AttackPose.scrape(-1, 3, 6)); assertEquals(0, AttackPose.scrape(Float.NaN, 3, 6)); assertEquals(0, AttackPose.dip(Float.NaN, 3, 6));
    }
    @Test void aLungeDragsItsArmHomeAndNothingJumps() {
        var bite = AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, 4, 1, 0); var dragged = AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, 10, 1, 0); assertTrue(dragged.rightX() > bite.rightX() + .8F, "The arm hangs behind"); AttackPose before = null;
        for (float age = 2.5F; age < 30; age += .1F) { var now = AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, age, 1, 0); if (before != null) { assertTrue(Math.abs(now.rightX() - before.rightX()) < .3F, "at " + age); } before = now; }
    }
    @Test void aLungeWalksHomeWithItsWeaponLowForAsLongAsItIsOpen() {
        var bite = AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, 3, 1, 0); for (float age = 3; age < 7; age += .5F) { assertEquals(bite, AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, age, 1, 0), "The fist stays out for four ticks after the blow, " + age); }
        for (float age = 11; age < 17; age += .5F) { var home = AttackPose.of(AttackPose.Kind.THRUST, AttackPose.Move.STRIKE, age, 1, 0); assertTrue(home.rightX() > -.60F && home.lean() > .25F && home.nod() > .35F, "Bent over its weapon at " + age); }
        assertTrue(AttackPose.lasting(AttackPose.Kind.THRUST) >= 18);
    }
    @Test void aCasterStaggersFromItsOwnBlowAndAChargeHasToStopItself() {
        assertTrue(AttackPose.swing(AttackPose.Kind.CAST) > 3 && AttackPose.swing(AttackPose.Kind.SWEEP) == AttackPose.STRIKE_TICKS); assertTrue(AttackPose.of(AttackPose.Kind.CAST, AttackPose.Move.STRIKE, AttackPose.swing(AttackPose.Kind.CAST), 1, 0).lean() > .2F, "Bent over the floor as it goes off");
        assertTrue(AttackPose.of(AttackPose.Kind.CAST, AttackPose.Move.STRIKE, 8, 1, 0).lean() < -.1F); assertTrue(AttackPose.of(AttackPose.Kind.CHARGE, AttackPose.Move.STRIKE, 8, 1, 0).lean() < -.1F); assertTrue(AttackPose.of(AttackPose.Kind.CHARGE, AttackPose.Move.STRIKE, 4, 1, 0).lean() > .5F);
        for (var kind : new AttackPose.Kind[] {AttackPose.Kind.CAST, AttackPose.Kind.CHARGE}) { AttackPose before = null; for (float age = 4; age < 32; age += .1F) { var now = AttackPose.of(kind, AttackPose.Move.STRIKE, age, 1, 0); if (before != null) { assertTrue(Math.abs(now.lean() - before.lean()) < .12F && Math.abs(now.rightX() - before.rightX()) < .3F, kind + " never jumps, at " + age); } before = now; } }
    }
    private static double size(AttackPose pose) { return Math.abs(pose.twist()) + Math.abs(pose.rightX()) + Math.abs(pose.leftX()) + Math.abs(pose.lean()) + Math.abs(pose.stride()); }
}
