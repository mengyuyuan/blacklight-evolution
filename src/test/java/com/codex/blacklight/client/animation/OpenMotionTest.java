package com.codex.blacklight.client.animation;
import com.codex.blacklight.animation.BlacklightPose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OpenMotionTest {
    @Test void allSixConvertedTracksAreBoundedAndPreserveTheRoot() {
        assertEquals(6,OpenMotion.Clip.values().length);
        for(var clip:OpenMotion.Clip.values()){
            assertTrue(OpenMotion.frames(clip)>=10,clip.name());
            boolean changed=false;
            for(int i=0;i<=45;i++){
                var pose=new BlacklightPose();
                OpenMotion.layer(pose,clip,i/45F,.35F,.8F,.6F);
                assertNull(pose.get("Root"));
                assertNull(pose.get("Tool_L"));
                if(i==0||i==45)assertTrue(pose.getJointTransformData().isEmpty());
                for(var t:pose.getJointTransformData().values()){
                    var rotation=t.rotation();
                    changed|=rotation.angle()>.02F;
                    assertTrue(Float.isFinite(rotation.w) && rotation.angle()<=.361F);
                    assertEquals(1,rotation.lengthSquared(),1e-4);
                }
            }
            assertTrue(changed,clip.name());
        }
    }
    @Test void parryLeavesBothHandTargetsAloneAndIdleIsUntouched() {
        var pose=new BlacklightPose();
        OpenMotion.locomotion(pose,"basic_idle",.45F,false);
        assertTrue(pose.getJointTransformData().isEmpty());
        OpenMotion.parry(pose,.47F,1F);
        assertTrue(pose.hasTransform("Chest"));
        assertFalse(pose.hasTransform("Arm_R"));
        assertFalse(pose.hasTransform("Hand_L"));
    }
}
