package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpactTransferTest {
    private static final Vec3 FRONT=new Vec3(0,0,1);
    @Test void bladeFollowsTheSwingWithoutChangingAnExistingStrongerLaunch(){
        var left=ImpactTransfer.edge(Vec3.ZERO,FRONT,new Vec3(-1,0,0),1,0,false,false);
        var right=ImpactTransfer.edge(Vec3.ZERO,FRONT,new Vec3(1,0,0),1,0,false,false);
        assertTrue(left.x<0 && right.x>0 && left.y>.1 && left.z>0);
        assertEquals(-left.x,right.x,1e-6);
        var finish=ImpactTransfer.edge(Vec3.ZERO,FRONT,FRONT,1,1,true,false);
        assertTrue(finish.length()>right.length());
        var fast=ImpactTransfer.edge(new Vec3(0,.7,1.6),FRONT,FRONT,1,0,false,false);
        assertEquals(1.6,fast.z,1e-6);
        assertEquals(.7,fast.y,1e-6);
        var dive=ImpactTransfer.edge(Vec3.ZERO,FRONT,FRONT,1,1,true,true);
        assertTrue(dive.y<0 && dive.z>0);
    }
    @Test void spikeMovesUpAndAwayEvenInTheMiddleAndScalesByMassAndResistance(){
        var axis=ImpactTransfer.flat(new Vec3(0,-2,0),FRONT);
        assertEquals(FRONT,axis);
        var light=ImpactTransfer.mobility(.63,0);
        var visible=ImpactTransfer.spike(axis,light,0,false);
        var held=ImpactTransfer.spike(axis,light,1,false);
        var lethal=ImpactTransfer.spike(axis,light,1,true);
        assertTrue(visible.y>.3 && visible.z>0 && held.y>visible.y && lethal.y>held.y);
        assertTrue(ImpactTransfer.spike(axis,ImpactTransfer.mobility(8,.55),1,true).y<held.y);
        assertEquals(0,ImpactTransfer.spike(axis,ImpactTransfer.mobility(.5,1),1,true).lengthSqr(),0);
        assertEquals(held,ImpactTransfer.spike(axis,light,10,false));
        assertEquals(visible,ImpactTransfer.spike(axis,light,Float.NaN,false));
        assertEquals(0,ImpactTransfer.mobility(Double.NaN,0));
    }
    @Test void newMotionsCarryOneBodyWithoutOverloadingLegacyMotions(){
        for(int motion:new int[]{ImpactTransfer.EDGE,ImpactTransfer.SPIKE,ImpactTransfer.BLAST}){
            assertNull(FatalWeaponImpact.fromMotion(motion));
            assertFalse(QuillImpact.isQuill(motion));
            assertTrue(ImpactTransfer.transfer(motion)>.65 && ImpactTransfer.transfer(motion)<=1);
            assertTrue(ImpactTransfer.turn(motion)>0);
        }
        assertEquals(0,ImpactTransfer.transfer(ImpactProfile.FALL));
        for(var style:FatalWeaponImpact.values())assertEquals(style.bodyTransfer,ImpactTransfer.transfer(style.motion));
    }
    @Test void bodyCuesMatchTheWeaponAndUseOnlyOneAccent(){
        var blunt=WeaponCutContact.Report.NONE;
        assertEquals("consume.beat_crush",StrikeAudio.weightAccent(PowerForm.HAMMERFISTS,blunt,true,false));
        assertEquals("consume.beat_cross",StrikeAudio.weightAccent(PowerForm.MUSCLE_MASS,blunt,false,false));
        assertEquals("consume.beat_jab",StrikeAudio.weightAccent(StrikeAudio.bank(PowerForm.CLAWS,blunt),blunt,false,false));
        assertNull(StrikeAudio.weightAccent(PowerForm.SHIELD,blunt,true,false));
    }
}
