package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.GroundRail;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GroundGripPoseTest {
    private static final UUID ACTOR=new UUID(9,1),DRIVER=new UUID(9,2);
    private static VehicleBoarding preview(String type,Vec3 from,float turret){
        return VehicleBoarding.ground(ACTOR,DRIVER,type,from,new Vec3(-.41,.32,2),turret,100);
    }
    private static List<Vec3> starts(int s){
        return List.of(new Vec3(s*3.3,0,2),new Vec3(s*3.1,0,-2.21),
                new Vec3(s*.34,0,5),new Vec3(s*.7,0,-5),new Vec3(s*.48,3.18,.62));
    }
    private static Vec3 hand(VehicleBoarding b,float t,boolean right,Matrix4f[] bind,Matrix4f[] pose){
        var rig=BlacklightSkeleton.get();
        int hand=(right?rig.handR:rig.handL).getId();
        var p=new Matrix4f(pose[hand]).mul(new Matrix4f(bind[hand]).invert())
                .transformPosition(new Vector3f(right?.375f:-.375f,.825f,0));
        return BoardingPath.actor(b,t).add(new Vec3(-p.x,p.y,-p.z)
                .scale(.9375).yRot((float)-Math.toRadians(BoardingPath.yaw(b,t,true))));
    }

    @Test void palmsAndBentKneesMeetThePlateFromEverySideBeforeTheClimb(){
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(String type:List.of("tank","apc","truck"))for(int s:new int[]{-1,1})for(var from:starts(s)){
            var b=preview(type,from,0).awaitTakeover();
            float t=GroundRail.at(b);
            var at=BoardingPath.actor(b,t);
            var target=GroundRail.point(b);
            var pose=BoardingPose.sample(b,t,true);
            float yaw=BoardingPath.yaw(b,t,true);
            assertEquals(0,Mth.wrapDegrees(yaw-GroundRail.facing(b)),.001);
            assertTrue(pose.rightHip()<-.95&&pose.leftHip()<-.95);
            assertTrue(pose.leftKnee()>.35&&pose.rightKnee()>.35);
            if(b.route()==VehicleBoarding.Route.TOP){
                assertTrue(pose.pitch()>1&&pose.drop()>4);
                assertEquals(from.y,at.y,.001);
            }else{
                assertTrue(target.subtract(at).horizontalDistance()>=.60);
                assertTrue(pose.pitch()<.2&&Math.abs(pose.twist())<.03);
                assertEquals(1.306,target.y-at.y,.001);
            }
            var across=new Vec3(.25,0,0).yRot((float)-Math.toRadians(yaw));
            var nativePose=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
            var hands=BoardingPose.anchors(b,t);
            for(boolean right:new boolean[]{false,true}){
                var aim=right?target.subtract(across):target.add(across);
                assertTrue(hand(b,t,right,bind,nativePose).distanceTo(aim)<.061,type+" native "+b.route());
                assertTrue((right?hands.right():hands.left()).distanceTo(aim)<.085,type+" vanilla "+b.route());
            }
        }
    }

    @Test void theTruckBedAndTheRotatedGunKeepTheirOwnApproachFace(){
        var side=preview("truck",new Vec3(-3,0,-2.3),0).awaitTakeover();
        var rear=preview("truck",new Vec3(-.4,0,-5.6),0).awaitTakeover();
        assertEquals(side.route(),rear.route());
        assertFalse(GroundRail.end(side));
        assertTrue(GroundRail.end(rear));
        assertEquals(-2.3,GroundRail.point(side).z,.001);
        var under=preview("tank",new Vec3(3.4,0,.1),90).awaitTakeover();
        assertEquals(VehicleBoarding.Route.UNDER_GUN,under.route());
        assertEquals(90,GroundRail.facing(under),.01);
    }

    @Test void plantedHandsFollowTheRotatingHatchThroughRepeatedEfforts(){
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(int s:new int[]{-1,1})for(int spin=-180;spin<180;spin+=45){
            var b=preview("tank",new Vec3(3*s,0,.28),spin).awaitTakeover();
            long now=b.began()+b.approach()+7;
            assertTrue(b.canTakeover(now));
            assertEquals(b.approach(),b.time(now,.72f));
            // Keep sampling the actual synchronized time during both live
            // efforts and the pauses in between. No hard-coded click count.
            for(int age=0;age<45;age++){
                if(age%5==1&&b.canTakeover(now))b=b.takeover(now);
                float t=b.time(now++,.36f);
                if(t>b.impact()-.55f)break;
                var pose=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                var skin=BoardingPose.anchors(b,t);
                for(boolean right:new boolean[]{false,true}){
                    var target=BoardingPath.palmSeat(b,t,right);
                    assertTrue(hand(b,t,right,bind,pose).distanceTo(target)<.052,"native "+spin+" t="+t);
                    assertTrue((right?skin.right():skin.left()).distanceTo(target)<.105,"vanilla "+spin+" t="+t);
                }
            }
        }
    }

    @Test void aConfirmedGripNeverTeleportsOrReversesOnAMovingHost(){
        for(String type:List.of("tank","apc","truck"))for(int s:new int[]{-1,1})for(var start:starts(s)){
            var b=preview(type,start,135).awaitTakeover();
            for(int delay:new int[]{0,47}){
                long now=b.began()+b.catchAt()+delay;
                var accepted=b.takeover(now);
                float t=b.time(now,0);
                assertTrue(GroundRail.live(accepted));
                assertEquals(t,accepted.time(now,0));
                assertEquals(0,BoardingPath.actor(b,t).distanceTo(BoardingPath.actor(accepted,t)),.0001);
                assertEquals(0,Mth.wrapDegrees(BoardingPath.yaw(b,t,true)-BoardingPath.yaw(accepted,t,true)),.01);
                var a=BoardingView.shot(b,t,Vec3.ZERO,0,false);
                var delta=new Vec3(11,.6,-23);
                float turn=162;
                var c=BoardingView.shot(accepted,t,delta,turn,false);
                assertEquals(0,c.pivot().subtract(delta).distanceTo(a.pivot().yRot((float)Math.toRadians(turn))),.001);
                assertEquals(0,Mth.wrapDegrees(a.yaw()-turn-c.yaw()),.01);
            }
        }
    }

    @Test void clearTheBarrelAndTrackGuardsBeforeStandingUp(){
        for(int spin=-180;spin<180;spin+=15)for(int bearing=0;bearing<360;bearing+=5){
            double dx=Math.sin(Math.toRadians(bearing)),dz=Math.cos(Math.toRadians(bearing));
            double r=1.16/Math.max(Math.abs(dx)/2,Math.abs(dz)/4);
            var b=preview("tank",new Vec3(r*dx,0,r*dz),spin).awaitTakeover();
            for(float t=GroundRail.at(b);t<=b.approach();t+=.25f){
                var pos=BoardingPath.actor(b,t);
                if(pos.y<1.8)assertTrue(Math.abs(pos.x)>2.42||Math.abs(pos.z)>4.38);
                var gun=pos.yRot(-BoardingPath.hatchYaw(b));
                if(gun.z>1.87&&gun.z<6.3&&pos.y<2.8&&pos.y+1.78>2.24)
                    assertTrue(Math.abs(gun.x)>.57,"barrel "+spin+" approach "+bearing+" t="+t);
            }
            for(int t=1;t<=b.approach();t++)
                assertTrue(BoardingPath.actor(b,t).distanceTo(BoardingPath.actor(b,t-1))<3.45);
        }
    }

    @Test void unoccupiedPreviewsAndAircraftDoNotUseGroundSupports(){
        for(String kind:List.of("tank","apc","truck")){
            var b=preview(kind,new Vec3(3,0,0),0);
            assertFalse(GroundRail.live(b));
            assertEquals(b.grip(),GroundRail.point(b));
            assertEquals(0,GroundRail.weight(b,GroundRail.at(b)));
        }
        var air=VehicleBoarding.air(ACTOR,DRIVER,new Vec3(-4,0,2.1),100).awaitTakeover();
        assertFalse(GroundRail.live(air));
        assertEquals(air.grip(),GroundRail.point(air));
        assertEquals(1,air.handPlant(air.holdAt()));
    }
}
