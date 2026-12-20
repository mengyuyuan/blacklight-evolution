package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GrabTransitionTest {
    @Test void confirmationIsScopedToTheCaptureAndRejectsDuplicates() {
        var timing = new GrabInputTiming();
        assertFalse(timing.confirm(ConsumeVisual.NONE, 100));
        assertTrue(timing.confirm(ConsumeVisual.CAPTURE, 100));
        for (int age = 0; age < 4; age++) {
            assertFalse(timing.confirm(ConsumeVisual.CAPTURE, 100 + age));
        }
        assertTrue(timing.confirm(ConsumeVisual.HOLD, 104));
        assertFalse(timing.confirm(ConsumeVisual.THROW, 108));
        assertFalse(timing.confirm(ConsumeVisual.CONSUME, 108));
        assertTrue(new GrabInputTiming().confirm(ConsumeVisual.WHIP_PULL, 104));
        assertTrue(new GrabInputTiming().confirm(ConsumeVisual.MOUNT, 104));
    }

    @Test void fullChargeSignalsOnceEvenWhenReleaseAndPlayerTickCoincide() {
        var timing = new GrabInputTiming();
        long start = 100;
        long full = start + ConsumeSystem.THROW_CHARGE_TICKS;
        assertFalse(timing.signalFull(start, full - 1));
        assertTrue(timing.signalFull(start, full));
        assertFalse(timing.signalFull(start, full));
        assertFalse(timing.signalFull(start, full + 1));
        assertFalse(timing.signalFull(start, full + 120));
    }

    @Test void cancelledChargeStaysSilentAndRestartCanCrossTheThresholdLate() {
        var timing = new GrabInputTiming();
        int duration = ConsumeSystem.THROW_CHARGE_TICKS;
        assertFalse(timing.signalFull(0, duration - 1));
        assertFalse(timing.signalFull(-1, duration + 1));
        assertTrue(timing.signalFull(100, 100 + duration + 1));
        assertFalse(timing.signalFull(100, 100 + duration + 2));
        assertTrue(timing.signalFull(200, 200 + duration));
    }

    @Test void groundThrowKeepsTheReceiverPoseWithoutReplacingTheThrowAnchor() {
        for (var form : new PowerForm[]{PowerForm.CLAWS, PowerForm.BLADE}) {
            var hold = new ConsumeVisual(7, 80, 30, form.ordinal(), ConsumeVisual.HOLD);
            var throwing = new ConsumeVisual(7, 100, GrabThrowMotion.RELEASE_DURATION_TICKS, form.ordinal(), ConsumeVisual.THROW);
            var released = new ConsumeVisual(7, 106, 40, form.ordinal(), ConsumeVisual.FLIGHT);
            assertEquals(0, GrappleMotion.receiverTurn(null, hold));
            assertEquals(GrappleMotion.receiverTurn(null, hold), GrappleMotion.receiverTurn(null, throwing));
            assertTrue(GrappleMotion.pairedReceiver(throwing));
            assertEquals("hold", GrappleMotion.key(null, throwing));
            assertFalse(GrappleMotion.active(throwing));
            assertFalse(GrappleMotion.pairedReceiver(released));
            assertFalse(ConsumeVisual.holding(throwing.stage()));
        }
    }
}
