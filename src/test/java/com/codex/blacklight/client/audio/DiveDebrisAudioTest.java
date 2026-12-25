package com.codex.blacklight.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiveDebrisAudioTest {
    @Test void otherCellsAndOldCratersKeepTheirOwnSounds() {
        var area=new DiveDebrisAudio.Window(null,800,17,100,-10,8);
        assertTrue(area.contains(800,17,100,-10));
        assertTrue(area.contains(870,17,89,-15));
        assertFalse(area.contains(800,27.1,100,-10));
        assertFalse(area.contains(850,17,63,-10));
        assertFalse(area.contains(850,17,123,-10));
        assertFalse(area.contains(900,17,99,-10));
        assertFalse(area.contains(500,17,99,-10));
    }

    @Test void preserveDistinctBouncesWithoutFloodingTheMixer() {
        var area=new DiveDebrisAudio.Window(null,0,0,0,0,10);
        int voices=0;
        for(int tick=0;tick<100;tick++){
            assertFalse(area.admit(tick,.01F));
            for(int i=0;i<55;i++) if(area.admit(tick,.4F))voices++;
        }
        assertEquals(30,voices);
        assertFalse(area.admit(99,1F));
    }
}
