package com.codex.blacklight.disguise;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.disguise.MorphCastWatch.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

class MorphCastWatchTest {
    @Test void anAnimationAloneCannotConfirmDeliveryOrRepeatAReplacement() {
        var watch = new MorphCastWatch(40);
        assertEquals(WAIT, watch.check(true, false, true, true, false));
        for (int i = 1; i < 40; i++) assertEquals(WAIT, watch.check(true, false, true, true, true));
        assertEquals(FALLBACK, watch.check(true, false, true, true, true));
        assertEquals(CANCELLED, watch.check(true, false, true, true, true));
    }

    @Test void aLongNativeWindupCanResolveEvenOnTheDeadline() {
        var watch = new MorphCastWatch(65);
        for (int i = 1; i < 65; i++) assertEquals(WAIT, watch.check(true, false, true, true, true));
        assertEquals(CONFIRMED, watch.check(true, true, false, true, true));
        assertEquals(CANCELLED, watch.check(true, false, false, true, true));
    }

    @Test void aStoppedDriverGetsGraceForItsLastCallback() {
        var watch = new MorphCastWatch(50);
        for (int i = 1; i <= 15; i++) assertEquals(WAIT, watch.check(true, false, i <= 12, true, true));
        assertEquals(FALLBACK, watch.check(true, false, false, true, true));
    }

    @Test void failedInvocationsStillRespectRealEffects() {
        assertEquals(CONFIRMED, new MorphCastWatch(20).check(true, true, false, false, false));
        assertEquals(FALLBACK, new MorphCastWatch(20).check(true, false, false, false, false));
    }

    @Test void lostAuthorizationCannotReplayWhenThePlayerReturns() {
        var watch = new MorphCastWatch(40);
        assertEquals(WAIT, watch.check(true, false, true, true, true));
        assertEquals(CANCELLED, watch.check(false, false, true, true, true));
        assertEquals(CANCELLED, watch.check(true, false, false, false, true));
    }

    @Test void aBrokenGoalCannotKeepRunningPastTheTimeBudget() {
        var watch = new MorphCastWatch(Integer.MAX_VALUE);
        for (int i = 1; i < 85; i++) assertEquals(WAIT, watch.check(true, false, true, true, true));
        assertEquals(FALLBACK, watch.check(true, false, true, true, true));
    }
}
