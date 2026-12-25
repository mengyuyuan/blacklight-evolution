package com.codex.blacklight.combat;

import com.codex.blacklight.animation.WeaponMotionClock;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AirDescentTest {
    @Test void closeDivesCommitWhileTheSelectedBodyIsStillBelowThePlayer() {
        for (var move : new WeaponMove[]{WeaponMove.BLADE_DIVE,WeaponMove.HAMMER_DROP}) {
            assertTrue(AirDescent.lastDiveWindow(move,new Vec3(0,-2.4,2.4),-.32));
            assertFalse(AirDescent.lastDiveWindow(move,new Vec3(0,-8,2.4),-.32));
            assertFalse(AirDescent.lastDiveWindow(move,new Vec3(0,-2,6),-.32));
            assertFalse(AirDescent.lastDiveWindow(move,new Vec3(0,1,1),-.32));
            assertFalse(AirDescent.lastDiveWindow(move,new Vec3(0,-2,2.4),.1));
        }
        assertFalse(AirDescent.lastDiveWindow(WeaponMove.CLAW_POUNCE,new Vec3(0,-1,1),-.32));
    }

    private static final Vec3 FORWARD=new Vec3(0,0,1);

    @Test void tapsCommitImmediatelyButGroundSwingsKeepTheirMinimum() {
        assertTrue(AirDescent.release(WeaponMove.HAMMER_DROP,true,false,false,1,15));
        assertTrue(AirDescent.release(WeaponMove.BLADE_DIVE,false,true,false,3,15));
        assertFalse(AirDescent.release(WeaponMove.HAMMER_DROP,false,false,false,16,15));
        assertTrue(AirDescent.release(WeaponMove.BLADE_DIVE,false,false,true,29,15));
        assertFalse(AirDescent.release(WeaponMove.HAMMER_JAB,true,true,false,3,15));
        assertTrue(AirDescent.release(WeaponMove.HAMMER_JAB,true,true,false,15,15));
        assertFalse(AirDescent.owns(WeaponMove.HAMMER_RAM));
        assertFalse(AirDescent.owns(WeaponMove.HAMMER_COMBO_SPECIAL));
        assertFalse(AirDescent.owns(WeaponMove.BULLETDIVE_DROP));
        assertFalse(AirDescent.owns(null));
    }

    @Test void holdingDuringAJumpHasOneApexAndDoesNotEraseTheFall() {
        Vec3 v=new Vec3(.61,.42,.23);
        double y=0;
        for(int i=0;i<14;i++){
            v=AirDescent.gather(v,y,i==0);
            if(i>=3)assertTrue(v.y<-.09);
            y=v.y;
        }
        assertTrue(v.x>.13);
        assertEquals(-.32,v.y,1.e-6);
        assertTrue(AirDescent.gather(new Vec3(0,-1.2,0),0,true).y<-.59);
    }

    @Test void acceleratesEvenWithStaleServerMotionAndPreservesTheFirstFastStep(){
        for(var move:new WeaponMove[]{WeaponMove.HAMMER_DROP,WeaponMove.BLADE_DIVE,WeaponMove.AIR_GROUND_POUND}) {
            double y=0, distance=0;
            for(int i=0;i<13;i++){
                var v=AirDescent.drive(move,FORWARD,0,Vec3.ZERO,null,y,0,0,0,false);
                assertTrue(v.y<=y && v.y<-.48 && v.y>=-2.55);
                if(move==WeaponMove.AIR_GROUND_POUND)assertEquals(0,v.horizontalDistance());
                y=v.y; distance-=y;
            }
            assertTrue(distance>18);
            assertTrue(AirDescent.drive(move,FORWARD,0,Vec3.ZERO,null,0,-1.53,0,0,false).y<-1.53);
        }
    }

    @Test void releaseFlowsThroughTargetInsteadOfParkingAboveIt(){
        assertTrue(AirDescent.inReach(new Vec3(.3,-60,1.2)));
        assertFalse(AirDescent.inReach(new Vec3(0,3.2,0)));
        assertFalse(AirDescent.inReach(new Vec3(4,-4,0)));
        var v=AirDescent.drive(WeaponMove.HAMMER_DROP,FORWARD,0,Vec3.ZERO,new Vec3(0,-1.5,4),0,0,.8,0,false);
        assertTrue(v.y<=-.31 && v.z>.5);
        var below=AirDescent.drive(WeaponMove.HAMMER_DROP,FORWARD,0,v,new Vec3(0,-2,.12),v.y,v.y,.8,0,false);
        assertTrue(below.y<v.y && below.z<.12);
        var blocked=AirDescent.drive(WeaponMove.BLADE_DIVE,FORWARD,12,v,new Vec3(0,0,5),-.98,-.5,.7,1,true);
        assertEquals(0,blocked.horizontalDistance());
        assertTrue(blocked.y<-1);
        var steep=AirDescent.drive(WeaponMove.HAMMER_DROP,FORWARD,85,Vec3.ZERO,null,0,0,0,0,false);
        assertTrue(steep.z<.06);
    }

    @Test void longFallsKeepAdvancingBeforeTheRealContact(){
        for(var move:new WeaponMove[]{WeaponMove.HAMMER_DROP,WeaponMove.BLADE_DIVE,WeaponMove.AIR_GROUND_POUND}) {
            var def=LocalWeaponMotion.find(move.id).orElseThrow();
            var landing=def.landing().orElseThrow();
            float offset=def.charge().map(LocalWeaponMotion.Charge::releaseTime).orElse(0F);
            var visual=new WeaponVisual(move.ordinal(),-Math.round(offset*20),0,false,offset,-1);
            float last=offset;
            for(int i=2;i<120;i+=2){
                float pose=WeaponMotionClock.sample(visual,i).seconds();
                assertTrue(pose>last && pose<=landing.holdTime());
                last=pose;
            }
            float impact=landing.impactTime();
            var grounded=new WeaponVisual(move.ordinal(),90-Math.round(impact*20),0,false,impact,-1);
            assertEquals(impact,WeaponMotionClock.sample(grounded,90).seconds(),.0001F);
            assertTrue(WeaponMotionClock.sample(grounded,93).seconds()>impact);
        }
    }

    @Test void anApproachHandsOffAtItsCurrentPoseAndNeverStopsAboveTheFloor() {
        var move=WeaponMove.BLADE_DIVE;
        float initial=LocalWeaponMotion.find(move.id).orElseThrow().charge().orElseThrow().releaseTime();
        float hold=CombatMotion.travelPose(move);
        var travel=new WeaponVisual(move.ordinal(),0,0,false,initial,17,hold);
        float handoff=AirDescent.approach(initial,1.35F,hold);
        assertTrue(handoff>initial && handoff<hold);
        assertEquals(handoff,WeaponMotionClock.sample(travel,27).seconds(),.0001F);
        var dive=new WeaponVisual(move.ordinal(),27-Math.round(handoff*20),0,false,handoff,17);
        assertEquals(handoff,WeaponMotionClock.sample(dive,27).seconds(),.0001F);
        assertTrue(WeaponMotionClock.sample(dive,32).seconds()>handoff);
        assertEquals(-1.68,AirDescent.settle(-3));
        assertEquals(-.42,AirDescent.settle(0));
        assertEquals(-.9,AirDescent.settle(-.9));
    }

    @Test void mechanicalFinishersLoadThenDriveDownWithinThePursuitBudget(){
        Vec3 step=new Vec3(0,0,.2);
        assertTrue(AirComboControl.plateStep(step,5,true,false,1).y>0);
        assertTrue(AirComboControl.plateStep(step,2,true,false,1).y<-.1);
        assertTrue(AirComboControl.plateStep(step,0,true,false,1).y<-.2);
        assertTrue(AirComboControl.plateStep(step,1,true,false,.025).length()<=.025001);
        assertEquals(Vec3.ZERO,AirComboControl.plateStep(step,1,true,false,0));
        assertTrue(AirComboControl.afterPlate(Vec3.ZERO).y<0);
        assertTrue(AirComboControl.afterPlate(new Vec3(.1,-.3,0)).y>-.1);
    }

    @Test void commonAirMovesUseTheFistThatActuallyConnects() {
        var claws=com.codex.blacklight.power.PowerForm.CLAWS;
        var muscle=com.codex.blacklight.power.PowerForm.MUSCLE_MASS;
        assertEquals(HullImpact.FIST,HullImpact.forMove(claws,WeaponMove.AIR_AUTO2));
        assertEquals(HullImpact.MUSCLE,HullImpact.forMove(muscle,WeaponMove.AIR_AUTO4));
        assertEquals(HullImpact.CLAWS,HullImpact.forMove(claws,WeaponMove.CLAW_AUTO1));
        assertEquals(HullImpact.FIST,HullImpact.forMove(claws,WeaponMove.AIR_GROUND_POUND));
    }

    @Test void vehicleReturnsToRestAndCutAndCrushHaveTheirOwnCues() {
        assertNotEquals(ContactAudio.plateCue(HullImpact.THROWN_BLOCK),ContactAudio.plateCue(HullImpact.THROWN_BODY));
        assertNotEquals(ContactAudio.plateCue(HullImpact.BLADE),ContactAudio.plateCue(HullImpact.CLAWS));
        assertNotEquals(ContactAudio.plateCue(HullImpact.HAMMER),ContactAudio.plateCue(HullImpact.FIST));
        for(int i=0;i<3;i++){
            boolean air=i==2,track=i==0;
            assertEquals(0,VehicleFeedbackMotion.armorStroke(0,air,track));
            assertTrue(VehicleFeedbackMotion.armorStroke(2,air,track)>.89);
            assertTrue(VehicleFeedbackMotion.armorStroke(6.7,air,track)<-.2);
            assertEquals(0,VehicleFeedbackMotion.armorStroke(18,air,track));
            assertEquals(0,VehicleFeedbackMotion.armorStroke(Double.NaN,air,track));
        }
    }
}
