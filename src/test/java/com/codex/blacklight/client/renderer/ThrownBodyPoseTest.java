package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BodyThrowMotion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ThrownBodyPoseTest {
    @Test void fastThrowStillReceivesTheFinalPositionAfterAStalledTracker() {
        Vec3 start=new Vec3(-20,77,12),offset=new Vec3(.25,.8,-.18);
        var frame=new ThrownBodyPose(start,offset);
        for(int i=0;i<20;i++){
            var feet=start.add(0,Math.sin(i*.1),i*3.22);
            assertEquals(feet.add(offset),frame.anchor(feet));
        }
        Vec3 at=start.add(0,Math.sin(1.9),19*3.22);
        assertEquals(Vec3.ZERO,frame.landingStep(at));
        for(int i=1;i<=3;i++)assertEquals(0,frame.landingStep(at.add(0,0,i*1.25)).distanceTo(new Vec3(0,0,1.25)),1e-9);
        var stopped=at.add(0,0,3.75);
        for (int i=0;i<2;i++) assertEquals(Vec3.ZERO,frame.landingStep(stopped));
        var hit=stopped.add(.08,-.25,2.16);
        assertEquals(0,frame.landingStep(hit).distanceTo(hit.subtract(stopped)),1e-9);
        for(int i=0;i<3;i++)assertEquals(Vec3.ZERO,frame.landingStep(hit));
        assertEquals(Vec3.ZERO,frame.landingStep(hit.add(0,0,1)));
        assertTrue(ThrownBodyPose.RANGE>BodyThrowMotion.RANGE);
    }
    @Test void lateTeleportCannotDragSettlingSkinAway() {
        var frame=new ThrownBodyPose(Vec3.ZERO,Vec3.ZERO);
        frame.anchor(Vec3.ZERO);
        for(int i=0;i<5;i++)frame.landingStep(Vec3.ZERO);
        assertEquals(Vec3.ZERO,frame.landingStep(new Vec3(0,0,24)));
        assertEquals(Vec3.ZERO,frame.landingStep(new Vec3(0,0,24.5)));
    }
    @Test void releaseTailDoesNotFollowUnrelatedTeleport() {
        var frame=new ThrownBodyPose(Vec3.ZERO,Vec3.ZERO);
        frame.anchor(Vec3.ZERO);
        assertEquals(Vec3.ZERO,frame.landingStep(new Vec3(1000,0,0)));
        assertEquals(Vec3.ZERO,frame.landingStep(new Vec3(.4,0,0)));
    }
    @Test void tumbleFollowsHorizontalThrowDirectionWithBoundedRate() {
        var v=new Vec3(.9,.5,3.22);
        assertEquals(0,v.dot(ThrownBodyPose.roll(v)),1e-9);
        assertTrue(ThrownBodyPose.roll(v).x>0);
        assertTrue(ThrownBodyPose.roll(v.scale(100)).length()<=.420001);
        assertEquals(Vec3.ZERO,ThrownBodyPose.roll(new Vec3(0,1,0)));
    }
}
