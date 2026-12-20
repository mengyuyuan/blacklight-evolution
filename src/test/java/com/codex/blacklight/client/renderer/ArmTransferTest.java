package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.WeaponMorphTimeline;
import com.codex.blacklight.client.animation.WeaponMorphTiming;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.power.PowerForm.*;
import static org.junit.jupiter.api.Assertions.*;

class ArmTransferTest {
    private static void check(WeaponMorphTracker.Sample sample,boolean left){
        var limb=sample.arm(left);
        int count=0;
        for(var part:sample.parts())if(part.uses(left)){
            assertEquals(limb.form(),part.form());
            assertEquals(limb.growth(),part.surface().growth());
            assertTrue(WeaponMorphTiming.arm(part.form(),left));
            count++;
        }
        assertEquals(limb.growth()>.001F?1:0,count);
        assertTrue(limb.coverage()>=0&&limb.coverage()<=1);
        assertTrue(limb.growth()>=0&&limb.growth()<=limb.coverage()+1e-5F);
        if(limb.coverage()>=.72F&&limb.growth()<.70F)assertEquals(1,limb.lining(),.001F);
        if(!sample.transitioning())assertEquals(0,limb.lining());
    }
    @Test void oneSurfacePerSideAtEverySample(){
        for(var a:PowerForm.values())for(var b:PowerForm.values()){
            if(!WeaponMorphTiming.weapon(a)||!WeaponMorphTiming.weapon(b))continue;
            var clock=new WeaponMorphTimeline(a,0);
            clock.retarget(b,10,10,18,false);
            for(int i=0;i<=180;i++){
                var sample=WeaponMorphTracker.snapshot(clock,10+i*.1);
                check(sample,false);check(sample,true);
                assertEquals(1,sample.coverage(false));
                if(WeaponMorphTiming.arm(a,true)&&WeaponMorphTiming.arm(b,true))assertEquals(1,sample.coverage(true));
            }
        }
    }
    @Test void repeatedThreeTickSwapsNeverFlashSkinOrRestartTheArm(){
        var clock=new WeaponMorphTimeline(CLAWS,0);
        double now=4_000_000.75;
        var forms=new PowerForm[]{BLADE,HAMMERFISTS,WHIPFIST,MUSCLE_MASS,TENDRILS,CLAWS};
        for(int i=0;i<30;i++){
            var before=WeaponMorphTracker.snapshot(clock,now);
            clock.retarget(forms[i%forms.length],now,now,18,false);
            var same=WeaponMorphTracker.snapshot(clock,now);
            assertEquals(before.rightArm(),same.rightArm());assertEquals(before.leftArm(),same.leftArm());
            assertEquals(before.flow(),same.flow());
            for(int n=0;n<=24;n++){
                var sample=WeaponMorphTracker.snapshot(clock,now+n/8.0);
                check(sample,false);check(sample,true);
                assertTrue(sample.coversGrip(false,false));
                assertFalse(sample.coversGrip(false,true));
                assertEquals(1,sample.coverage(false));
            }
            now+=3;
        }
        var end=WeaponMorphTracker.snapshot(clock,now+18);
        assertEquals(CLAWS,end.projectionForm(true));
        assertEquals(1,end.parts().size());assertEquals(0,end.arm(false).lining());
    }
    @Test void doubleToSingleRestoresOnlyTheUnusedSleeve(){
        var clock=new WeaponMorphTimeline(HAMMERFISTS,0);
        clock.retarget(BLADE,0,0,18,false);
        var center=WeaponMorphTracker.snapshot(clock,18*.44);
        assertEquals(0,center.arm(false).growth(),.00001F);
        assertEquals(1,center.arm(false).lining());
        assertTrue(center.visible(false));assertTrue(center.coverage(true)<.5F);
        assertFalse(WeaponMorphTracker.snapshot(clock,14).visible(true));
        assertTrue(WeaponMorphTracker.snapshot(clock,14).visible(false));
    }
    @Test void interruptionAtBarelyFoldedElbowKeepsTheSkinCovered(){
        var clock=new WeaponMorphTimeline(CLAWS,10);
        clock.retarget(BLADE,10,10,18,false);
        var mid=clock.arm(false,17.92);
        clock.retarget(TENDRILS,17.92,47.92,18,true);
        assertEquals(mid,clock.arm(false,42));
        clock.retarget(TENDRILS,42,42,5,false);
        assertEquals(mid,clock.arm(false,42));
        assertEquals(1,clock.arm(false,47).growth());
        clock.retarget(NONE,47,47,14,false);
        for(boolean left:new boolean[]{false,true}){
            assertEquals(0,clock.arm(left,61).coverage());
            assertEquals(0,clock.arm(left,61).lining());
        }
    }
    @Test void independentlyResumingBothArmsCannotLeakOneMeshAcrossSides(){
        var clock=new WeaponMorphTimeline(CLAWS,0);
        clock.retarget(BLADE,0,0,18,false);
        clock.retarget(HAMMERFISTS,7,7,18,false);
        boolean split=false;
        for(double t=7;t<25;t+=.08){
            var frame=WeaponMorphTracker.snapshot(clock,t);
            check(frame,true);check(frame,false);
            if(frame.parts().size()==2)split=true;
        }
        assertTrue(split);
        assertEquals(1,WeaponMorphTracker.snapshot(clock,25).parts().size());
    }
}
