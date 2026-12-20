package com.codex.blacklight.client.camera;

import com.codex.blacklight.config.CameraPreset;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CameraPresetTest {
    @Test void offOverridesWithoutLosingIndividualPreference(){
        var off=CameraPreset.OFF;
        assertEquals(0,off.scale(.75));
        assertFalse(off.active(true));
        assertTrue(off.next().active(true));
        assertEquals(.375,off.next().scale(.75));
        assertEquals(.75,off.next().next().scale(.75));
        assertEquals(.9375,CameraPreset.STRONG.scale(.75));
        assertSame(off,CameraPreset.STRONG.next());
        for(var p:CameraPreset.values()){
            assertFalse(p.active(false));
            assertEquals(0,p.scale(0));
            assertEquals(0,p.scale(Double.NaN));
        }
    }
    @Test void lensPreservesNeutralAndLimitsStrongAngles(){
        assertEquals(70,CameraPreset.lens(70,80,0));
        assertEquals(80,CameraPreset.lens(70,80,1),.0001);
        assertTrue(CameraPreset.lens(70,80,.5)<80);
        assertTrue(CameraPreset.lens(70,80,1.25)>80);
        assertTrue(CameraPreset.lens(150,180,1.25)<170);
        assertEquals(70,CameraPreset.lens(70,Double.NaN,1));
        assertEquals(70,CameraPreset.lens(70,70,1));
    }
    @Test void focusProtectsBothSubjectsWhenPushedAgainstAWall(){
        var band=new PairedFocus();
        band.update(6,7,.1,1);
        assertTrue(band.current().weight()>0);
        band.update(1,3,.02,1);
        var shot=band.current();
        assertTrue(shot.focus()-shot.range()*.5<1);
        assertTrue(shot.focus()+shot.range()*.5>3);
        band.update(.2,3,.02,1);
        assertNull(band.current());
        band.update(2,3,.02,0);
        assertNull(band.current());
    }
    @Test void lowRoofsRetractWithoutExtendingExistingCollisionDistance(){
        assertEquals(4,TraversalLens.underCeiling(4,2));
        assertTrue(TraversalLens.underCeiling(4,.2)<TraversalLens.underCeiling(4,1));
        assertEquals(1,TraversalLens.underCeiling(1,.2));
    }
}
