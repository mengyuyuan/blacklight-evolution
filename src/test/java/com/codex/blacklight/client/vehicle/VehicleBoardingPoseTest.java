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

    @Test void theBreakHasOneDriveAndNoBackwardsWhiplash() {
        for(var b:actions())if(b.absorbs()){
            var loaded=BoardingPose.sample(b,b.impact()-.3f,true);
            var thrown=BoardingPose.sample(b,b.stop()+.31f,true);
            var recovery=BoardingPose.sample(b,b.wrench(),true);
            float drive=loaded.pitch()-thrown.pitch();
            float reload=recovery.pitch()-thrown.pitch();
            assertTrue(drive>(b.tank()?.94f:.32f)&&drive<(b.tank()?1.3f:.65f),b::toString);
            assertTrue(thrown.pitch()>=0,"the torso must stay over the feet");
            assertTrue(reload>.14f&&reload<(b.tank()?.48f:.64f),"do not fold back into a second swing");
            for(float t=b.approach();t<b.entryEnd();t+=.125f){
                var a=BoardingPose.sample(b,t,true);
                var c=BoardingPose.sample(b,t+.125f,true);
                assertTrue(Math.abs(c.pitch()-a.pitch())<.064f,"body snapped at "+t);
                assertTrue(Math.abs(c.look()-a.look())<.048f,"head snapped at "+t);
            }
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

    @Test void tappingAtTheCrestNeverTeleportsTheRiderOrTheCamera(){
        for(var b:actions()){
            int first=b.tank()?b.firstPull():b.impact()-2;
            int second=b.tank()?b.secondPull():b.wrench()-2;
            for(int at:new int[]{first,second}){
                var pressed=b.press(b.began()+at);
                assertNotSame(b,pressed);
                assertEquals(BoardingPose.sample(b,at,true),BoardingPose.sample(pressed,at,true));
                assertEquals(BoardingPath.actor(b,at),BoardingPath.actor(pressed,at));
                assertEquals(BoardingView.shot(b,at,Vec3.ZERO,0,true),BoardingView.shot(pressed,at,Vec3.ZERO,0,true));
                b=pressed;
            }
        }
    }
    @Test void segmentedArmsHoldTheSightAndLipThenReleaseWithoutAWristFlip() {
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(int side:new int[]{-1,1})for(int angle=-180;angle<180;angle+=60){
            var idle=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(side*3,0,.25),new Vec3(-.41,.32,2),angle,10);
            for(var b:List.of(idle,idle.press(10+idle.approach()).press(11+idle.firstPull()))){
                org.joml.Matrix4f[] prev=null;
                for(float t=b.approach()-2;t<=b.entryStart();t+=.125f){
                    var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                    for(boolean right:new boolean[]{false,true}){
                        int id=(right?rig.handR:rig.handL).getId();
                        if(t>=b.approach()&&(t<=b.impact()||t==b.stop()+.5f)){
                            var local=new org.joml.Matrix4f(moved[id]).mul(new org.joml.Matrix4f(bind[id]).invert())
                                    .transformPosition(new Vector3f(right?.375f:-.375f,.825f,0));
                            var pos=BoardingPath.actor(b,t).add(new Vec3(-local.x,local.y,-local.z).scale(.9375)
                                    .yRot((float)-Math.toRadians(BoardingPath.yaw(b,t,true))));
                            if(t<=b.impact()){
                                double gap=pos.distanceTo(BoardingPath.palmSeat(b,t,right));
                                if(gap>.055)fail("palm gap="+gap+" t="+t+" side="+side+" angle="+angle);
                            }else{
                                // The near arm clears the face before the far hand finishes the pull.
                                double height=pos.y-BoardingPath.actor(b,t).y;
                                if(right==(side<0))assertTrue(height<1.23);
                                else assertTrue(height>1.51);
                            }
                        }
                        if(prev!=null){
                            var before=prev[id].getNormalizedRotation(new org.joml.Quaternionf());
                            var now=moved[id].getNormalizedRotation(new org.joml.Quaternionf());
                            if(Math.abs(before.dot(now))<.965f)fail("wrist jump at "+t+" side="+side);
                        }
                    }
                    prev=moved;
                }
            }
        }
    }
    @Test void solesStayOnTheArmourWhenTheRiderLeansIntoTheLock() {
        for(int side:new int[]{-1,1})for(int angle=-180;angle<180;angle+=30){
            var idle=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(side*3,0,.25),new Vec3(-.41,.32,2),angle,10);
            for(var b:List.of(idle,idle.press(10+idle.approach()).press(11+idle.firstPull()))){
                for(float t=b.approach()+1.7f;t<=b.impact();t+=.125f){
                    var p=BoardingPose.sample(b,t,true);
                    var at=BoardingPath.actor(b,t);
                    for(int leg:new int[]{-1,1}){
                        double hip=leg<0?p.rightHip():p.leftHip();
                        double shin=hip+(leg<0?p.rightKnee():p.leftKnee());
                        double height=at.y-b.port().y+(12-6*Math.cos(hip)-6*Math.cos(shin)
                                -2*Math.abs(Math.sin(shin)))*.9375/16;
                        double plate=side>0&&leg>0?-.186:0;
                        assertEquals(plate,height,.014,"boot left support at "+t+" on side "+side);
                    }
                }
                var rise=BoardingPath.actor(b,b.stop()).subtract(b.port()).yRot(-BoardingPath.hatchYaw(b));
                double x=rise.x+.594;
                assertTrue(x>=-1.054&&x<=1.054,"outside turret deck at full extension");
            }
        }
    }

    @Test void handsHoldTheMovingBarWithAndWithoutEffort(){
        for(int side:new int[]{-1,1})for(int angle=-180;angle<180;angle+=15){
            var idle=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(3*side,0,.2),new Vec3(-.41,.32,2),angle,10);
            var strong=idle.press(10+idle.approach()).press(10+idle.firstPull()+1);
            for(var b:List.of(idle,strong)){
                for(float t=b.approach();t<=b.impact();t+=.125f){
                    var hands=BoardingPose.anchors(b,t);
                    var bar=BoardingPath.catchBar(b,t);
                    double gap=Math.max(hands.left().distanceTo(bar),hands.right().distanceTo(bar));
                    if(gap>.34)fail("hatch drift "+gap+" bearing="+angle+" side="+side+" t="+t);
                    assertTrue(hands.left().distanceTo(hands.right())>.29);
                }
            }
        }
    }
    @Test void bothHandsRemainOnTheMovingLipAcrossTwoResistedPulls(){
        for(int side:new int[]{-1,1})for(int bearing=-180;bearing<180;bearing+=15){
            var b=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(3*side,0,.2),new Vec3(-.41,.32,2),bearing,10);
            for(int pull:new int[]{b.firstPull(),b.secondPull()}){
                var folded=BoardingPose.sample(b,pull-2,true);
                var lifted=BoardingPose.sample(b,pull,true);
                var recoil=BoardingPose.sample(b,pull+2,true);
                // The hands stay attached through resistance. The trunk
                // follows the hips, without oscillating through a deep bow.
                float drive=folded.pitch()-lifted.pitch(),returning=recoil.pitch()-lifted.pitch();
                assertTrue(drive>.18f&&drive<.31f);
                assertTrue(returning>.16f&&returning<.31f);
                assertTrue(lifted.pitch()>.92f);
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

    private static Vec3 palm(VehicleBoarding b,float t,boolean right,org.joml.Matrix4f[] bind,
                             org.joml.Matrix4f[] moved) {
        var rig=BlacklightSkeleton.get();
        int id=(right?rig.handR:rig.handL).getId();
        var point=new org.joml.Matrix4f(moved[id]).mul(new org.joml.Matrix4f(bind[id]).invert())
                .transformPosition(new Vector3f(right?.375f:-.375f,.825f,0));
        return BoardingPath.actor(b,t).add(new Vec3(-point.x,point.y,-point.z)
                .scale(.9375).yRot((float)-Math.toRadians(BoardingPath.yaw(b,t,true))));
    }
    @Test void bodyPassesBetweenBothPlantedPalmsBeforeDisappearingIntoTheTank() {
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(int side:new int[]{-1,1})for(int turn=-180;turn<180;turn+=30){
            var b=VehicleBoarding.ground(PLAYER,DRIVER,"tank",new Vec3(side*3,0,.2),new Vec3(-.41,.32,2),turn,10);
            for(float t=b.entryStart()+3.875f;t<=b.entryStart()+4.625f;t+=.125f){
                var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                for(boolean right:new boolean[]{true,false}){
                    var hand=palm(b,t,right,bind,moved);
                    assertTrue(hand.distanceTo(BoardingPose.rim(b,right))<.04,"hand left rim at "+t);
                }
                assertTrue(BoardingPath.actor(b,t).subtract(b.port()).horizontalDistance()<.09);
            }
        }
    }
    @Test void apcHandsKeepTheirOwnSideOfTheTurningRingAndFoldInsideBeforeDropping() {
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(int side:new int[]{-1,1})for(int turn=-180;turn<180;turn+=5){
            var b=VehicleBoarding.ground(PLAYER,DRIVER,"apc",new Vec3(side*3,0,.2),new Vec3(-.41,.32,2),turn,10);
            for(float t=b.extract()+2.5f;t<=b.extract()+3.125f;t+=.125f){
                var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                var right=palm(b,t,true,bind,moved);
                var left=palm(b,t,false,bind,moved);
                var across=new Vec3(1,0,0).yRot((float)-Math.toRadians(BoardingPath.yaw(b,t,true)));
                assertTrue(left.subtract(right).dot(across)>.53,"arms crossed at "+turn);
                for(boolean hand:new boolean[]{true,false}){
                    var point=hand?right:left;
                    var rim=point.subtract(b.port()).yRot(-BoardingPath.hatchYaw(b));
                    assertTrue(Math.max(Math.abs(rim.x),Math.abs(rim.z))>.222&&rim.z>-.26,"well or hinge at "+turn);
                    assertEquals(.087,rim.y,.026);
                    assertTrue(point.distanceTo(BoardingPose.rim(b,hand))<.025,"missed rim at "+turn);
                }
            }
            float tuck=b.extract()+4.0625f;
            var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,tuck));
            for(boolean right:new boolean[]{true,false}){
                var hand=palm(b,tuck,right,bind,moved).subtract(b.port());
                assertTrue(hand.y<0&&hand.horizontalDistance()<.19,"hand went through deck at "+turn);
            }
            for(float t=b.extract()+3.75f;t<=b.extract()+5.125f;t+=.125f){
                assertTrue(headCenter(b,t,true).subtract(b.port()).horizontalDistance()<.1,"head missed the opening");
            }
        }
    }
    @Test void operatorGripDoesNotDriftOffTheShoulderOrCabPillar() {
        var rig=BlacklightSkeleton.get();
        var bind=rig.getPoseMatrices(new BlacklightPose());
        for(int side:new int[]{-1,1})for(var b:List.of(air(3*side,0,2.1),land("truck",3*side,0,2),land("apc",3*side,0,1))){
            for(float t=b.wrench();t<=b.release()-.75f;t+=.125f){
                var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                var op=BoardingPath.driver(b,b.seat(),t);
                for(boolean right:new boolean[]{true,false}){
                    boolean lead=right==(side<0);
                    var target=b.air()?op.add(side*.078,1.214,lead?.31:.102):
                            b.cab()?(lead?op.add(side*.231,1.097,-.196):b.port().add(side*.104,.843,-.721)):
                            op.add(side*(lead?.242:-.019),lead?1.304:1.245,lead?.074:-.279);
                    double miss=palm(b,t,right,bind,moved).distanceTo(target);
                    if(miss>(b.air()?.14:.081))fail("grip "+b.kind()+" at "+t+" gap "+miss);
                }
            }
        }
    }
    // Root separation alone misses a diving torso or a helmet swung
    // backwards at release. Project the two head centres from the rigs.
    private static Vec3 headCenter(VehicleBoarding b,float t,boolean actor){
        var p=BoardingPose.sample(b,t,actor);
        var neck=new org.joml.Matrix4f().rotateZYX(p.roll(),p.twist(),p.pitch())
                .transformPosition(new Vector3f(0,-12,0));
        var head=new org.joml.Matrix4f().rotateZYX(p.roll()*.56f,p.twist()*.36f,p.look())
                .transformPosition(new Vector3f(0,-4,0)).add(neck);
        var off=new Vec3(head.x,12-head.y-p.drop(),-head.z).scale((actor?.9375:1)/16)
                .yRot((float)-Math.toRadians(BoardingPath.yaw(b,t,actor)));
        if(!actor&&b.air()){
            float draw=b.draw(t);
            off=new Vec3(off.x*(1-.98*draw),1.21+(off.y-1.21)*(1-.98*VehicleBoarding.ease(draw,.17f,1)),
                    off.z*(1-.98*draw));
        }
        return (actor?BoardingPath.actor(b,t):BoardingPath.driver(b,b.seat(),t)).add(off);
    }
    @Test void theOperatorHelmetClearsThePlayersFaceDuringThePullAndThrow(){
        for(int s:new int[]{-1,1})for(var idle:List.of(air(3*s,0,2),air(3*s,0,.1),land("apc",3*s,0,.1),
                land("apc",s,0,-4),land("truck",3*s,0,2),land("truck",s,0,-4))){
            for(var b:List.of(idle,idle.press(idle.began()+idle.approach()).press(idle.began()+idle.impact()+1))){
                for(float t=b.impact();t<=b.extract();t+=.125f){
                    double clearance=headCenter(b,t,true).distanceTo(headCenter(b,t,false));
                    if(clearance<.56-.28*b.draw(t))fail("helmet overlap on "+b.kind()+" "+b.route()+" at "+t+" d="+clearance);
                }
            }
        }
    }
    @Test void wristMotionIsContinuousFromLandingThroughEntry() {
        var rig=BlacklightSkeleton.get();
        for(var action:actions()){
            var b=action.press(10+action.approach()).press(10+action.impact()+1);
            var prior=rig.getPoseMatrices(BoardingPose.skeleton(b,b.approach()-1.875f));
            for(float t=b.approach()-1.75f;t<=b.entryEnd();t+=.125f){
                var moved=rig.getPoseMatrices(BoardingPose.skeleton(b,t));
                for(var bone:List.of(rig.armR,rig.armL,rig.handR,rig.handL)){
                    int i=bone.getId();
                    var a=prior[i].getNormalizedRotation(new org.joml.Quaternionf());
                    var c=moved[i].getNormalizedRotation(new org.joml.Quaternionf());
                    if(Math.abs(a.dot(c))<.965f)fail("joint flip "+bone.getName()+" "+b.route()+" "+b.kind()+" at "+t);
                }
                prior=moved;
            }
        }
    }
    @Test void theLensHoldsItsSideOfTheDoorThroughoutTheEffort() {
        for(var b:actions())for(boolean kick:new boolean[]{false,true}){
            float from=b.approach()+1;
            var prior=BoardingView.shot(b,from,Vec3.ZERO,0,kick);
            for(float t=from+.125f;t<=b.complete();t+=.125f){
                var shot=BoardingView.shot(b,t,Vec3.ZERO,0,kick);
                assertEquals(prior.yaw(),shot.yaw(),.002);
                assertTrue(prior.position().distanceTo(shot.position())<.09,"camera surge at "+t);
                prior=shot;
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
