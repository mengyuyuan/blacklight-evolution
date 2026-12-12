package com.codex.blacklight.power;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Contact ordering and animation envelopes shared by both shield render paths. */
class ParryContinuityTest {
    private static final Vec3 REAR = new Vec3(0, 0, -1);

    @Test void invalidClocksNeverClaimOrInterruptAContact() {
        for (long invalid : new long[]{Long.MIN_VALUE, DefenseImpact.EMPTY.at(), -1}) {
            for (long stamp : new long[]{invalid, 0, 7, Long.MAX_VALUE}) {
                assertFalse(ParryPulse.owns(invalid, stamp));
                assertFalse(ParryPulse.owns(stamp, invalid));
                assertFalse(ParryPulse.interrupted(invalid, stamp, true, true));
                assertFalse(ParryPulse.interrupted(stamp, invalid, true, true));
            }
        }
        assertTrue(ParryPulse.owns(0, 0));
        assertTrue(ParryPulse.owns(Long.MAX_VALUE, 0));
        assertFalse(ParryPulse.interrupted(Long.MAX_VALUE, 0, true, true));
    }

    @Test void sameTickHitsBelongToOneCounterEvenBeyondFloatClockPrecision() {
        for (long success : new long[]{1, 20, 1L << 32, Long.MAX_VALUE - 1}) {
            for (long stamp : new long[]{success - 1, success}) {
                assertTrue(ParryPulse.owns(success, stamp));
                assertFalse(ParryPulse.interrupted(success, stamp, true, true));
            }
            assertFalse(ParryPulse.owns(success, success + 1));
            assertTrue(ParryPulse.interrupted(success, success + 1, true, true));
        }
    }

    @Test void rearCounterRetainsItsContactAfterTheTurnEnds() {
        var hit = ParryPulse.Contact.from(103, REAR, 0, true, false);
        var spent = ShieldGuard.EMPTY.raise(100, true).consume(hit);
        var impact = new DefenseImpact(103, 1.25F, 0, 0, 1, true, 0, 1, -.3F, true);
        assertTrue(spent.pulse().sample(11.99F, 0).active());
        // The ordinary catch lasts 14 ticks and its additive spring lasts 18.
        // Ending the 12-tick turn must not re-enable either remaining tail.
        for (float age : new float[]{12, 12.25F, 13.99F, 14, 16, 17.5F}) {
            assertFalse(spent.pulse().sample(age, 0).active());
            assertTrue(impact.followThrough(impact.at() + age) > 0);
            assertTrue(ParryPulse.owns(spent.success(), impact.at()));
            assertFalse(ParryPulse.interrupted(spent.success(), impact.at(), impact.shield(), impact.braced()));
        }
        assertEquals(0F, impact.followThrough(impact.at() + 18));
    }

    @Test void newLoadedShieldHitCanTakeOverWithoutGrantingAnotherCounter() {
        var spent = ShieldGuard.EMPTY.raise(200, true)
                .consume(ParryPulse.Contact.from(201, REAR, 0, false, false));
        for (long next : new long[]{202, 204, 212, 213, 219}) {
            assertFalse(ParryPulse.owns(spent.success(), next));
            assertTrue(ParryPulse.interrupted(spent.success(), next, true, true));
            assertFalse(ParryPulse.interrupted(spent.success(), next, true, false));
            assertFalse(ParryPulse.interrupted(spent.success(), next, false, true));
            assertFalse(ParryPulse.interrupted(spent.success(), next, false, false));
            assertSame(spent, spent.consume(next));
        }
        assertEquals(201L, spent.success());
        assertFalse(ParryPulse.owns(spent.lower().success(), 201));
        assertFalse(ParryPulse.owns(spent.swap().success(), 201));
    }

    @Test void raisingAgainRejectsTheOldSpringButAcceptsContactOnTheRaise() {
        assertTrue(ParryPulse.superseded(-1, 108, 104));
        assertFalse(ParryPulse.superseded(-1, 108, 108));
        assertTrue(ParryPulse.superseded(108, 108, 108));
        assertFalse(ParryPulse.superseded(108, 108, 109));
        assertFalse(ParryPulse.superseded(-1, 108, -1));
    }

    @Test void rearTurnKeepsItsSideAcrossWrappedPlayerYaw() {
        var hit = ParryPulse.Contact.from(0, new Vec3(0, 0, 1), 180, true, false);
        var previous = hit.sample(6, 179);
        for (float yaw : new float[]{179.5F, 179.99F, -180, -179.99F, -179.5F, -179}) {
            var current = hit.sample(6, yaw);
            assertTrue(current.active());
            assertTrue(Math.abs(current.turn()) > 3.1F);
            assertEquals(previous.turn(), current.turn(), .01F);
            previous = current;
        }
    }

    @Test void pulseStrengthStaysSmoothThroughLoadThrustAndRelease() {
        for (boolean heavy : new boolean[]{false, true}) {
            for (boolean ranged : new boolean[]{false, true}) {
                var hit = ParryPulse.Contact.from(88, REAR, 0, heavy, ranged);
                float load = ranged ? .95F : heavy ? 2.5F : 1.65F;
                float peak = ranged ? 3.3F : heavy ? 6F : 4.8F;
                assertEquals(1F, hit.sample(load, 0).compression(), .0001F);
                assertEquals(0F, hit.sample(load, 0).thrust(), .0001F);
                assertEquals(0F, hit.sample(peak, 0).compression(), .0001F);
                assertEquals(1F, hit.sample(peak, 0).thrust(), .0001F);
                assertEquals(1F, hit.sample(peak, 0).extension(), .0001F);
                var prev = hit.sample(0, 0);
                for (int i = 1; i <= ParryPulse.DURATION * 100; i++) {
                    var p = hit.sample(i / 100F, 0);
                    assertEquals(prev.compression(), p.compression(), .02F);
                    assertEquals(prev.thrust(), p.thrust(), .02F);
                    assertEquals(prev.extension(), p.extension(), .02F);
                    assertEquals(prev.vibration(), p.vibration(), .06F);
                    assertEquals(prev.settle(), p.settle(), .004F);
                    assertTrue(p.settle() <= prev.settle());
                    assertEquals(prev.turn() * prev.settle(), p.turn() * p.settle(), .011F);
                    prev = p;
                }
                assertRest(prev);
            }
        }
    }

    @Test void inactiveSamplesHaveNoResidualStrength() {
        var hit = ParryPulse.Contact.from(0, REAR, 0, true, true);
        for (float age : new float[]{-1, -.01F, Float.NaN, Float.NEGATIVE_INFINITY,
                Float.POSITIVE_INFINITY, ParryPulse.DURATION, 18, 1000}) {
            assertRest(hit.sample(age, 0));
        }
        assertRest(ParryPulse.Contact.EMPTY.sample(4, 0));
    }

    private static void assertRest(ParryPulse p) {
        assertFalse(p.active());
        assertEquals(0F, p.compression());
        assertEquals(0F, p.thrust());
        assertEquals(0F, p.extension());
        assertEquals(0F, p.vibration());
        assertEquals(0F, p.turn());
        assertEquals(0F, p.settle());
    }
}
