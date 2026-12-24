package com.codex.blacklight.client.camera;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceTargetFramerTest {
    @Test void theOrbitDoesNotChaseSmallMotionsOrReverseAcrossTheAnchor(){
        for (var offset : new Vec3[]{new Vec3(.4,.8,10),new Vec3(.2,0,.2),new Vec3(.2,0,-8)}) {
            var pose=SourceTargetFramer.follow(0,0,offset,.05);
            assertEquals(0,pose.yaw(),1e-6);
            assertEquals(0,pose.pitch(),1e-6);
        }
    }

    @Test void hitchAndPauseCannotProduceASnap(){
        var target=new Vec3(-10,8,5);
        var paused=SourceTargetFramer.follow(0,0,target,0);
        assertEquals(0,paused.yaw(),1e-6);
        assertEquals(0,paused.pitch(),1e-6);
        var step=SourceTargetFramer.follow(0,0,target,1);
        assertTrue(step.yaw()>0 && step.yaw()<=6.901);
        assertTrue(step.pitch()<0 && step.pitch()>=-4.401);
    }

    @Test void shortestArcAcrossSouthAndStableAtDifferentFrameRates(){
        var offset=Vec3.directionFromRotation(0,-164).scale(12);
        var step=SourceTargetFramer.follow(179,0,offset,.05);
        assertTrue(Mth.wrapDegrees(step.yaw()-179)>0);
        var subject=new Vec3(-8,-4,12);
        float low=settle(subject,30),high=settle(subject,144);
        assertEquals(low,high,.05);
        assertEquals(SourceCameraOrbit.yaw(subject)-4,high,.05);
    }

    private static float settle(Vec3 target,int fps){
        var pose=new SourceCameraOrbit.Pose(0,0);
        for(int i=0;i<fps*2;i++)pose=SourceTargetFramer.follow(pose.yaw(),pose.pitch(),target,1d/fps);
        return pose.yaw();
    }
}
