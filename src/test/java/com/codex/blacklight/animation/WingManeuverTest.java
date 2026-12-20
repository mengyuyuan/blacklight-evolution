package com.codex.blacklight.animation;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WingManeuverTest {
    private static final WingManeuver RIGHT=WingManeuver.measure(0,1.25,0,0);
    private static final WingManeuver LEFT=WingManeuver.measure(0,-1.25,0,0);
    private static final WingManeuver BACK=WingManeuver.measure(-1.25,0,0,0);
    private static final WingManeuver UP=WingManeuver.measure(0,0,.52,0);
    private static final WingManeuver DOWN=WingManeuver.measure(0,0,-.52,0);
    private static final WingManeuver BANK=WingManeuver.measure(1,.15,0,9);
    private static final WingManeuver DIVE=WingManeuver.measure(1,0,-1,0);
    private static float difference(BlacklightPose a,BlacklightPose b,String name){
        return 1-Math.abs(a.get(name).rotation().dot(b.get(name).rotation()));
    }
    @Test void everyManeuverHasLimbMotionWithStationaryHoverAndForwardCruisePreserved(){
        for(int i=0;i<24;i++){
            double time=i*.1;
            var hover=FlightAnimationClips.sample("hover",time);
            var straight=WingManeuver.measure(1,0,0,0).body(time,true);
            var boost=FlightAnimationClips.sample("boost",time);
            for(String b:hover.getJointTransformData().keySet()){
                assertEquals(0,difference(hover,WingManeuver.STILL.body(time,false),b),1e-5);
                assertEquals(0,difference(boost,straight,b),1e-5);
            }
            for(var m:new WingManeuver[]{RIGHT,LEFT,BACK,UP,DOWN,BANK,DIVE}){
                var pose=m.body(time,true);
                var base=m.forward()>0?boost:hover;
                assertTrue(difference(pose,base,"Arm_R")+difference(pose,base,"Arm_L")>.001,m.toString());
                assertTrue(difference(pose,base,"Thigh_R")+difference(pose,base,"Thigh_L")>.0005,m.toString());
                assertTrue(pose.get("Head").translation().length()<1.4F/16);
                for(var x:pose.getJointTransformData().values())assertEquals(1,x.rotation().lengthSquared(),1e-5);
            }
            assertTrue(BACK.body(time,true).get("Root").rotation().transform(new Vector3f(0,1,0)).z>0);
        }
    }
    @Test void directionalWingsFoldOnTheLeadingSideAndReleaseOnPullout(){
        var base=SovereignWingMotion.sample(.5,1,1,1,1,0,0,0,0);
        var right=RIGHT.wings(base,1,0,0);
        var left=LEFT.wings(base,1,0,0);
        assertEquals(-right.left().root().y(),left.right().root().y(),1e-5);
        assertTrue(Math.abs(right.left().root().y())>Math.abs(right.right().root().y())+10);
        assertSame(base,RIGHT.wings(base,0,0,0));
        assertSame(base,WingManeuver.STILL.wings(base,1,0,0));
        var dive=DIVE.wings(base,1,0,0);
        assertTrue(dive.left().root().y()<base.left().root().y()-15);
        assertEquals(base.left().root().y(),DIVE.wings(base,1,0,1).left().root().y(),.01);
        assertTrue(UP.wings(base,1,0,0).left().root().y()>dive.left().root().y());
        assertEquals(0,WingManeuver.measure(0,0,0,140).weights().bank());
    }
    @Test void tiltFollowsTravelAndNeverTurnsANearVerticalDropIntoAForwardLunge(){
        assertEquals(WingManeuver.STILL,WingManeuver.measure(0,0,Double.NaN,1));
        assertEquals(WingManeuver.STILL,WingManeuver.measure(60,0,0,1));
        var jitter=WingManeuver.measure(.0001,0,-.52F,0);
        assertTrue(jitter.weights().drop()>.99);
        assertEquals(0,RIGHT.mix(LEFT,.5F).weights().side(),1e-6);
        assertTrue(DIVE.body(0,true).get("Root").rotation().transform(new Vector3f(0,1,0)).y<-.3);
        assertTrue(DOWN.body(0,false).get("Root").rotation().transform(new Vector3f(0,1,0)).y>.7);
    }
    @Test void upperActionLeavesFlightGaitAndInputPosesIntact(){
        var flying=UP.body(.3,false);
        var authored=FlightAnimationClips.sample("brake",.12);
        var original=new Quaternionf(flying.get("Root").rotation());
        var result=WingManeuver.attack(flying,authored);
        assertEquals(0,difference(authored,result,"Arm_L"),1e-5);
        assertEquals(0,difference(flying,result,"Thigh_R"),1e-5);
        assertEquals(original,flying.get("Root").rotation());
    }
}
