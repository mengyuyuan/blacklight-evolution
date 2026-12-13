package com.codex.blacklight.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ThreatPanelLayoutTest {
    @Test void compactAndExpandedCardsKeepReticleHotbarAndVitalsFree() {
        for (int w : new int[]{320, 352, 480, 640, 854, 1280, 1920}) {
            for (int h : new int[]{240, 270, 360, 480, 720, 1080}) {
                for (int ceiling : new int[]{10, 54, 62, 85, 99}) {
                    for (int notes = 0; notes <= 7; notes++) {
                        boolean expanded = notes > 0;
                        var panel = ThreatPanelLayout.place(w, h, expanded, notes, ceiling);
                        assertTrue(panel.right() <= w / 2 - 16);
                        assertTrue(panel.left() >= 4);
                        assertTrue(panel.top() >= ceiling);
                        assertTrue(panel.bottom() <= h - 62);
                        assertTrue(panel.scale() > 0 && panel.scale() <= 1);
                        assertTrue(panel.scale() >= .72F);
                        if (expanded) {
                            assertTrue(panel.traitTop(0) >= ThreatPanelLayout.HEADER);
                            assertTrue(panel.traitTop(11) + 9 <= panel.height());
                            for (int i = 2; i < 12; i++) assertTrue(panel.traitTop(i) >= panel.traitTop(i - 2) + 10);
                            var side = panel.notesCard(w, notes);
                            if (side == null) {
                                assertTrue(panel.traitTop(11) + 9 + notes * ThreatPanelLayout.ROW <= panel.height());
                            } else {
                                assertTrue(side.left() >= w / 2 + 16);
                                assertTrue(side.right() <= w - 4);
                                assertTrue(side.top() >= ceiling);
                                assertEquals(panel.bottom(), side.bottom());
                                assertTrue(side.height() >= notes * ThreatPanelLayout.ROW + 5);
                                assertEquals(panel.scale(), side.scale());
                            }
                        } else {
                            assertTrue(panel.height() >= 45 + 9); // dedicated key hint
                            assertFalse(panel.split());
                        }
                        if (h >= 360 && w >= 480) assertEquals(1, panel.scale(), 1e-6);
                    }
                }
            }
        }
    }

    @Test void fullDetailsAtMinimumGuiSizeKeepNotesAndAttributesOnScreen() {
        var card = ThreatPanelLayout.place(320, 240, true, 7, 99);
        assertTrue(card.dense());
        assertNotNull(card.notesCard(320, 7));
        assertTrue(card.scale() >= .72F);
        var large = ThreatPanelLayout.place(640, 360, true, 7, 99);
        assertFalse(large.dense());
        assertNull(large.notesCard(640, 7));
        assertEquals(1, large.scale(), 1e-6);
    }

    @Test void formattingShowsRawValuesAndNeverRoundsAcrossTierBoundaries() {
        assertEquals("99", ThreatPanelLayout.score(99.999));
        assertEquals("1000000", ThreatPanelLayout.score(1_000_000));
        assertEquals("5", ThreatPanelLayout.value(5));
        assertEquals("0.75", ThreatPanelLayout.value(.75));
        assertEquals("-0.08", ThreatPanelLayout.value(-.08));
        assertEquals("1.2", ThreatPanelLayout.value(1.199999));
        assertFalse(ThreatPanelLayout.value(.001).equals("0"));
        assertFalse(ThreatPanelLayout.value(Double.NaN).contains("NaN"));
        assertTrue(ThreatPanelLayout.value(Double.MAX_VALUE).length() <= 10);
    }
}
