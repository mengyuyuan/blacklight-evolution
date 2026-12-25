package com.codex.blacklight.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GlideWindowTest {
    @Test void oneDeadlineForMotionCameraAndSpecial() {
        assertTrue(GlideWindow.active(105, 104));
        assertFalse(GlideWindow.active(105, 105));
        assertFalse(GlideWindow.active(105, 106));
        assertFalse(GlideWindow.active(0, 0));
        assertFalse(GlideWindow.active(-1, 0));
        for (long t = 100; t < 130; t++)
            assertTrue(GlideWindow.active(100 + (t-100)/3*3 + 5, t));
    }
}
