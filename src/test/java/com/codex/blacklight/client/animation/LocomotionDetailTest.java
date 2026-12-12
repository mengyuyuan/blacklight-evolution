package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocomotionDetailTest {
    @Test void splitStepBendsLegsWithoutChangingBoneLengthsOrTouchingFlatGround() {
        var rig=BlacklightSkeleton.get();
        var pose=MotionLibrary.pose("basic_idle",.03F,true);
        GroundGaitPose.apply(pose,"basic_idle",false);
        var flat=pose.copy();
        LocomotionDetail.fitFeet(rig,pose,0,0);
        for (String name:flat.getJointTransformData().keySet())
            assertEquals(flat.get(name).toMatrix(),pose.get(name).toMatrix());
        for (float left:new float[]{.533F,.25F,-.25F,-.533F}) {
            var stepped=flat.copy();
            LocomotionDetail.fitFeet(rig,stepped,left,0);
            float y=LocomotionDetail.sole(rig,stepped,rig.legL).y;
            assertEquals(left,y,.10F,"requested "+left+" actual "+y);
            assertEquals(0,LocomotionDetail.sole(rig,stepped,rig.legR).y,.055F);
            for(String name:new String[]{"Thigh_L","Thigh_R","Leg_L","Leg_R"}) {
                assertEquals(flat.get(name).translation(),stepped.get(name).translation());
                assertEquals(flat.get(name).scale(),stepped.get(name).scale());
                assertEquals(1,stepped.get(name).rotation().lengthSquared(),1e-5);
            }
        }
    }

    @Test void speedChangesAndVerticalTravelAffectPoseWithBoundedFloorResponse() {
        assertTrue(LocomotionDetail.pitch(false,.5F,.4F,0)<0);
        assertTrue(LocomotionDetail.pitch(false,.2F,-.5F,0)>0);
        assertTrue(LocomotionDetail.pitch(true,1,0,-1)<LocomotionDetail.pitch(true,1,0,1));
        float last=0;
        for (int i=0;i<10;i++) {
            float next=LocomotionDetail.approachFloor(last,.533F);
            assertTrue(next>=last && next-last<=.256F);
            last=next;
        }
        assertEquals(.533F,last,1e-6);
        assertTrue(LocomotionDetail.approachFloor(last,0)>.39F);
    }

    @Test void palmPlantsDuringPushAndReleasesAsHipsClearTheRail() {
        assertEquals(0,ParkourHands.weight(0,1.5));
        assertEquals(1,ParkourHands.weight(1.4F,.7));
        assertEquals(0,ParkourHands.weight(3,-.1));
        assertEquals(0,ParkourHands.weight(5,1.5));
    }

    @Test void tissuePulseMovesToWristAndRapidInterruptionsSettleAtTheDeadline() {
        assertTrue(BiomassSurface.pressure(4,0,0)>.99F);
        assertTrue(BiomassSurface.pressure(4+1.42F*16,1,0)>.99F);
        assertEquals(BiomassSurface.pressure(.01F,.4F,2),BiomassSurface.pressure(1024.01F,.4F,2),.0001F);
        var clock=new WeaponMorphTimeline(PowerForm.NONE,0);
        clock.retarget(PowerForm.CLAWS,0,0,10,false);
        clock.retarget(PowerForm.TENDRILS,5,5,5,false);
        assertEquals(1,clock.flow(5),1e-5);
        assertTrue(clock.flow(9.999)<.002);
        assertEquals(0,clock.flow(10));
    }
}
