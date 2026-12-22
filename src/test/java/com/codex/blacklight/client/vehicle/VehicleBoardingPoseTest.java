package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VehicleBoardingPoseTest {
    private static final UUID PLAYER = new UUID(0, 13), DRIVER = new UUID(0, 17);
    private static VehicleBoarding land(String type, double x, double y, double z) {
        return VehicleBoarding.ground(PLAYER, DRIVER, type, new Vec3(x, y, z), new Vec3(-.41, .32, 2), 0, 10);
    }
    private static VehicleBoarding air(double x, double y, double z) {
        return VehicleBoarding.air(PLAYER, DRIVER, new Vec3(x, y, z), 10);
    }
    private static List<VehicleBoarding> actions() {
        return List.of(land("truck", -3, 0, 2), land("truck", 1, 0, -4),
                land("apc", 2.9, 0, .1), land("tank", -.8, 0, 5.1), land("tank", -3.1, 0, .2),
                land("tank", 3.2, 0, .3), land("tank", 1, 3.6, .2), land("tank", 1.6, 0, 4.8),
                land("tank", -1.6, 0, -4.8), air(-3.6, 0, 2.1), air(3.6, 0, 2.1), air(.8, .4, 4.5),
                air(4.1, .2, -.6), air(-1.1, 3.5, .1), air(-.9, 1.5, -5.7));
    }
    @Test void repeatedHangingKeepsHandsAtTheRimAndHeadsOutsideTheFairings() {
        for(var start:actions())if(start.air()){
            var b=start.hold(start.began()+1,true);
            for(int frame=0;frame<b.holdLimit();frame++){
                float t=b.time(b.began()+b.holdAt()+frame,.5f);
                var pos=BoardingPath.actor(b,t);
                var pose=BoardingPose.sample(b,t,true);
                float yaw=(float)Math.toRadians(BoardingPath.yaw(b,t,true));
                var turn=new org.joml.Matrix4f().rotateZYX(pose.roll(),pose.twist(),pose.pitch());
                var toward=b.grip().subtract(pos);
                double unit=16/.9375;
                for(int hand:new int[]{-1,1}){
                    boolean right=hand<0;
                    var shoulder=turn.transformPosition(new Vector3f(hand*5,-10,0)).add(0,12+pose.drop(),0);
                    var wanted=new Vector3f((float)((toward.x*Math.cos(yaw)+toward.z*Math.sin(yaw)+hand*.25)*unit),
                            (float)(24-toward.y*unit),(float)((toward.x*Math.sin(yaw)-toward.z*Math.cos(yaw))*unit)).sub(shoulder);
                    var arm=new org.joml.Quaternionf().rotationZYX(right?pose.rightSpread():pose.leftSpread(),
                            right?pose.rightYaw():pose.leftYaw(),right?pose.right():pose.left()).transform(new Vector3f(0,10,0));
                    assertTrue(arm.distance(wanted)<3.3,()->b.route()+" misses the lip by "+arm.distance(wanted)+" model units");
                }
                if(b.route()==VehicleBoarding.Route.NOSE)assertTrue(pos.z>4.18,"outside the radar fairing");
                if(b.route()==VehicleBoarding.Route.TAIL&&b.start().z<-5)
                    assertTrue(Math.abs(pos.x)>1.81,"outside the horizontal tailplane");
            }
        }
    }
    @Test void pairedRootsFollowTheRealSeatOnEveryPartialTick() {
        for (var side : new int[]{-1,1}) for(boolean copilot:new boolean[]{false,true}) {
            var start=new Vec3(3.4*side,.4,2.3);
            var source=VehicleBoarding.air(PLAYER,DRIVER,start,454,copilot);
            var b=VehicleBoarding.read(source.press(454+source.approach()).write());
            assertNotNull(b);
            assertEquals(copilot,b.seat().x>0);
            assertTrue(b.controlSeat().x<0);
            assertEquals(b.seat(),VehicleRide.pairedRoot(b,false,0));
            for(int i=0;i<=b.complete()*8;i++){
                float t=b.time(454+i/8,(i%8)/8f);
                assertEquals(BoardingPath.actor(b,t),VehicleRide.pairedRoot(b,true,t));
                assertEquals(BoardingPath.driver(b,b.seat(),t),VehicleRide.pairedRoot(b,false,t));
            }
            assertEquals(0,b.controlSeat().distanceTo(VehicleRide.pairedRoot(b,true,b.complete())),1e-6);
        }
    }

    @Test void unwindIsFastAndTheRearLegSupportsTheLift() {
        for(var b:actions())if(b.absorbs()){
            var loaded=BoardingPose.sample(b,b.impact()-.3f,true);
            var thrown=BoardingPose.sample(b,b.stop()+.31f,true);
            var recovery=BoardingPose.sample(b,b.wrench(),true);
            assertTrue(loaded.pitch()-thrown.pitch()>(b.tank()?1.30f:.82f),b::toString);
            assertTrue(recovery.pitch()-thrown.pitch()>(b.tank()?1.30f:.82f),b::toString);
            if(b.air())assertTrue(BoardingPose.sample(b,b.impact()+1,false).pitch()<-.35f,b::toString);
            if(b.tank()){
                assertTrue(Math.abs(b.side()<0?thrown.leftHip():thrown.rightHip())<.09f,b::toString);
                var root=BoardingPath.actor(b,b.stop()+.31f);
                assertTrue(root.y<=b.port().y&&root.y>b.port().y-.06,b::toString);
            }
        }
    }

    @Test void operatorAndHatchContactFollowBothHandsThroughTheAction() {
        for(var b:actions())if(b.absorbs()){
            if(b.tank()){
                var hands=BoardingPose.anchors(b,b.impact());
                var bar=BoardingPath.catchBar(b,b.impact());
                assertTrue(hands.left().distanceTo(bar)<.39,()->"left misses "+hands.left().distanceTo(bar));
                assertTrue(hands.right().distanceTo(bar)<.39,()->"right misses "+hands.right().distanceTo(bar));
            }else{
                var hands=BoardingPose.anchors(b,b.wrench());
                var at=BoardingPath.driver(b,b.seat(),b.wrench()).add(0,1.21,0);
                assertTrue(hands.left().distanceTo(at)<.49,()->b.route()+" left grab "+hands.left().distanceTo(at));
                assertTrue(hands.right().distanceTo(at)<.49,()->b.route()+" right grab "+hands.right().distanceTo(at));
            }
            for(float t=b.approach();t<=b.extract()+4;t+=.25f){
                var g=BoardingPose.anchors(b,t);
                assertTrue(g.left().distanceTo(g.chest())<1.17&&g.right().distanceTo(g.chest())<1.17);
            }
        }
    }

    @Test void theHatchCameraAndDriverDoNotReverseOrSpinAcrossTheTurretSeam() {
        for(int side:new int[]{-1,1})for(int bearing=-180;bearing<=180;bearing+=5){
            var b=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(3*side,0,.2),new Vec3(-.41,.32,2),bearing,10);
            var prev=BoardingView.shot(b,0,Vec3.ZERO,169,true);
            float last=0;
            double turn=0;
            for(float t=.25f;t<=b.complete();t+=.25f){
                var frame=BoardingView.shot(b,t,Vec3.ZERO,169+.5f*t,true);
                if(frame.position().distanceTo(prev.position())>.84)
                    fail("camera discontinuity at "+bearing+" t="+t+" step="+frame.position().distanceTo(prev.position()));
                prev=frame;
                float yaw=BoardingPath.yaw(b,t,false);
                turn+=Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw-last));
                last=yaw;
            }
            assertTrue(turn<=197.1,"driver spun in the hatch");
            var hands=BoardingPose.anchors(b,b.impact());
            var bar=BoardingPath.catchBar(b,b.impact());
            assertTrue(Math.max(hands.left().distanceTo(bar),hands.right().distanceTo(bar))<.39);
        }
    }

    @Test void bothHandsRemainOnTheMovingLipAcrossTwoResistedPulls(){
        for(int side:new int[]{-1,1})for(int bearing=-180;bearing<180;bearing+=15){
            var b=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(3*side,0,.2),new Vec3(-.41,.32,2),bearing,10);
            for(int pull:new int[]{b.firstPull(),b.secondPull()}){
                var folded=BoardingPose.sample(b,pull-2,true);
                var lifted=BoardingPose.sample(b,pull,true);
                var recoil=BoardingPose.sample(b,pull+2,true);
                assertTrue(folded.pitch()-lifted.pitch()>.32f);
                assertTrue(recoil.pitch()-lifted.pitch()>.32f);
            }
            var driver=BoardingPose.sample(b,0,false);
            for(float t=b.approach()+1;t<=b.impact();t+=.125f){
                var grip=BoardingPose.anchors(b,t);
                var bar=BoardingPath.catchBar(b,t);
                double miss=Math.max(grip.left().distanceTo(bar),grip.right().distanceTo(bar));
                if(miss>.39)fail("hatch distance "+miss+" bearing="+bearing+" side="+side+" t="+t);
                assertTrue(grip.left().distanceTo(grip.right())>.26);
                assertEquals(driver,BoardingPose.sample(b,t,false));
                assertEquals(0,b.tissue(t));
            }
        }
    }

    @Test void poseKeepsHandsAttachedEvenAtFullExtension() {
        var bones = BlacklightSkeleton.get();
        var rest = bones.getPoseMatrices(new BlacklightPose());
        for (var b : actions()) {
            for (float t = 0; t < b.complete(); t += .5f) {
                var pose = BoardingPose.skeleton(b, t);
                var moved = bones.getPoseMatrices(pose);
                for (var joint : List.of(bones.armR, bones.armL, bones.handR, bones.handL, bones.legR, bones.legL)) {
                    int i = joint.getId(), parent = joint.parent().getId();
                    assertTrue(moved[i].isFinite());
                    assertEquals(rest[i].getTranslation(new Vector3f()).distance(rest[parent].getTranslation(new Vector3f())),
                            moved[i].getTranslation(new Vector3f()).distance(moved[parent].getTranslation(new Vector3f())), .0005,
                            () -> "detached " + joint.getName() + " on " + b.route());
                }
                var driver = BoardingPose.sample(b, t, false);
                assertTrue(Float.isFinite(driver.right() + driver.left() + driver.pitch() + driver.twist() + driver.roll()));
            }
        }
    }

    @Test void cameraFollowsTheHostThroughTurnsWithoutMovingTheActor() {
        var origin = new Vec3(10438, 81, -241);
        for (var b : actions()) {
            Vec3 previous = null;
            for (float t = 0; t <= b.complete(); t += .25f) {
                var view = BoardingView.shot(b, t, origin, 0, false);
                var rotated = BoardingView.shot(b, t, origin, 90, false);
                assertTrue(view.position().distanceTo(view.pivot()) > 1.9);
                assertTrue(Float.isFinite(view.yaw() + view.pitch()));
                assertTrue(view.position().subtract(origin).yRot((float)(Math.PI / 2)).add(origin)
                        .distanceTo(rotated.position()) < .0001);
                if (previous != null) assertTrue(previous.distanceTo(view.position()) < 1.0,
                        () -> "abrupt camera step on " + b.route());
                previous = view.position();
            }
            var body = BoardingPath.actor(b, b.impact() + 1);
            var still = BoardingView.shot(b, b.impact() + 1, origin, 0, false);
            var kick = BoardingView.shot(b, b.impact() + 1, origin, 0, true);
            assertTrue(kick.position().distanceTo(still.position()) > .02);
            assertTrue(kick.position().distanceTo(still.position()) < .25);
            assertEquals(body, BoardingPath.actor(b, b.impact() + 1));
        }
    }

    @Test void footAndHatchLoadingPreserveTheRealGunRecoil() {
        var prior = new VehicleFeedbackMotion.Pose(.7, 1, -.03, .25, .09);
        for (var b : actions()) {
            assertSame(prior, VehicleFeedbackMotion.boarding(prior, b, 0));
            assertSame(prior, VehicleFeedbackMotion.boarding(prior, b, b.complete()));
            var kick = VehicleFeedbackMotion.boarding(prior, b, b.impact() + 1);
            assertEquals(prior.primaryRecoil(), kick.primaryRecoil());
            assertEquals(prior.secondaryRecoil(), kick.secondaryRecoil());
            if (b.air()) assertSame(prior, kick);
            else {
                assertTrue(kick.heave() < prior.heave());
                assertTrue((kick.roll() - prior.roll()) * b.side() < 0);
            }
        }
    }
}
