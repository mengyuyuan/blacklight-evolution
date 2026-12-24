package com.codex.blacklight.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WingBeatAudioTest {
    @Test void onePerDownstrokeRegardlessOfPasses() {
        WingBeatAudio state = new WingBeatAudio();
        int heard = 0;
        for (int tick = 0; tick < 80; tick++) {
            double phase = ((tick + 12) % 20) / 20.0;
            if (state.beat(tick, true, phase, .12)) {
                heard++;
                assertEquals(12, tick % 20);
            }
            assertFalse(state.beat(tick, true, phase, .12));
        }
        assertEquals(4, heard);
    }

    @Test void noLaunchOrTeleportEchoAndNoCatchUpAfterFolding() {
        WingBeatAudio state = new WingBeatAudio();
        state.accent(18);
        for (int t = 18; t < 27; t++)
            assertFalse(state.beat(t, true, (t - 18) * .05, 0));
        assertFalse(state.beat(51, true, .14, .1));
        assertFalse(state.beat(52, true, .195, .4));
        for (int t = 53; t < 90; t++)
            assertFalse(state.beat(t, false, t % 18 / 18.0, 0));
        assertFalse(state.beat(90, true, .25, 0));
        assertFalse(state.beat(1, true, .19, 0));
    }

    @Test void firstPersonWithoutModelHasSteadyBoundedCadence() {
        WingBeatAudio state = new WingBeatAudio();
        int beats = 0, last = -100;
        for (int t = 0; t <= 480; ++t) {
            double lift = t < 240 ? Double.NaN : 12;
            if (state.beat(t, true, Double.NaN, lift)) {
                if (beats > 0) assertTrue(t - last >= 22 && t - last <= 25);
                beats++;
                last = t;
            }
        }
        assertTrue(beats >= 19 && beats <= 21);
    }

    @Test void cameraPhaseJumpsDoNotReplayMissedBeats() {
        WingBeatAudio state = new WingBeatAudio();
        for (int t = 1; t <= 10; ++t) assertFalse(state.beat(t, true, .01, 0));
        assertFalse(state.beat(11, true, .48, .33));
        assertFalse(state.beat(12, true, .13, .33));
        assertTrue(state.beat(13, true, .20, .33));
        assertFalse(state.beat(14, true, .15, 0));
        assertFalse(state.beat(15, true, .19, 0));
    }
}
