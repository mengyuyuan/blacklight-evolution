package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MenuMotionTest {
    @Test void progressFollowsTimeAndDoesNotRestartOnTheSameSelection() {
        var m = new MenuMotion();
        m.frame("blade", 0, 1);
        assertEquals(0F, m.enter());
        assertEquals(0F, m.focus());
        m.frame(new String("blade"), 100_000_000L, 1);
        assertTrue(m.focus() > .8F && m.focus() < 1F);
        assertEquals(100F / 330, m.sweep(), .0001F);
        m.frame("claws", 250_000_000L, 1);
        assertEquals(1F, m.enter());
        assertEquals(0F, m.focus());
        assertEquals(0F, m.flash());
    }

    @Test void interruptedPointerMovesContinuously() {
        var m = new MenuMotion();
        m.frame(1, 0, 1);
        assertEquals(10, m.track(10));
        m.frame(2, 1_000_000L, 1);
        assertEquals(10, m.track(120));
        m.frame(3, 56_000_000L, 1);
        float halfway = m.track(120);
        assertTrue(halfway > 10 && halfway < 120);
        assertEquals(halfway, m.track(15));
        m.frame(3, 221_000_000L, 1);
        assertEquals(15, m.track(15), .001);
    }

    @Test void disablingEffectsSnapsDecorationsWithoutHidingInformation() {
        var m = new MenuMotion();
        m.frame(null, -500L, 1);
        m.track(2);
        m.acknowledge();
        m.frame(3, 0, 0);
        assertEquals(1F, m.enter());
        assertEquals(1F, m.focus());
        assertEquals(1F, m.sweep());
        assertEquals(0F, m.flash());
        assertEquals(0F, m.rotation(7200));
        assertEquals(81F, m.track(81));
        assertEquals(8, MenuMotion.notches(8, 10, 10));
    }

    @Test void edgeFlashNeedsConfirmationAndExpires() {
        var m = new MenuMotion();
        m.frame("jump", 0, .5F);
        assertEquals(0F, m.flash());
        m.acknowledge();
        assertEquals(.5F, m.flash());
        m.frame("jump", 220_000_000L, .5F);
        assertEquals(.25F, m.flash(), .001);
        m.frame("jump", 440_000_000L, .5F);
        assertEquals(0F, m.flash());
    }

    @Test void noEarlyHoldOrPlaybackCompletion() {
        assertEquals(0, MenuMotion.notches(-1, 10, 10));
        assertEquals(0, MenuMotion.notches(1, 0, 10));
        for (int t=0;t<10;t++) assertEquals(t, MenuMotion.notches(t, 10, 10));
        assertEquals(10, MenuMotion.notches(10, 10, 10));
        assertEquals(10, MenuMotion.notches(11, 10, 10));
        assertEquals(199, MenuMotion.notches(Integer.MAX_VALUE - 1, Integer.MAX_VALUE, 200));
    }

    @Test void hoverSpinStartsAtRestAndResetsOnAFreshTarget() {
        var m = new MenuMotion();
        m.frame(0, 50L, 1);
        assertEquals(0, m.rotation(6000));
        m.frame(0, 1_500_000_050L,1);
        assertEquals(90, m.rotation(6000), .01);
        m.frame(1, 1_510_000_000L, 1);
        assertEquals(0, m.rotation(6000));
    }
}
