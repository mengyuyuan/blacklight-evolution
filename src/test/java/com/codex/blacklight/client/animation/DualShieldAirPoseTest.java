package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.movement.LocomotionPhase;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DualShieldAirPoseTest {
    @Test void jumpsAndFreeFallsCanGuardWithoutTakingOverSpecialActions() {
        for(var phase:LocomotionPhase.values()){
            boolean available=switch(phase){
                case JUMP_LAUNCH,RISE,FALL -> true;
                default -> false;
            };
            for(var clip:new String[]{"","basic_jump_running","basic_fall"})
                assertEquals(available,NativeUtilityPose.jumping(phase,clip),phase+"/"+clip);
            for(var clip:new String[]{"basic_jump_charge","basic_wall_run_up","basic_dodge_roll","grab_hold","blade_dive"})
                assertFalse(NativeUtilityPose.jumping(phase,clip),phase+"/"+clip);
        }
    }

    @Test void rearTurnMovesBothWristsWhilePreservingJumpRootAndFeet() {
        var rig=BlacklightSkeleton.get();
        for(float pivot:new float[]{-.86F,.86F}){
            var pose=new BlacklightPose();
            pose.orElseEmpty("Root").translation().set(.08F,.19F,-.05F);
            pose.get("Root").rotation().rotateXYZ(.26F,.1F,-.3F);
            pose.orElseEmpty("Thigh_R").rotation().rotateX(.7F);
            pose.orElseEmpty("Thigh_L").rotation().rotateX(-.35F);
            pose.orElseEmpty("Leg_R").rotation().rotateX(-.45F);
            pose.orElseEmpty("Leg_L").rotation().rotateX(-1.03F);
            var before=rig.getPoseMatrices(pose);
            var guard=new BlacklightPose();
            guard.orElseEmpty("Root").translation().set(0,-.2F,0);
            guard.orElseEmpty("Leg_R").rotation().rotateX(.8F);
            guard.orElseEmpty("Arm_L").rotation().rotateZ(-.8F);
            guard.orElseEmpty("Arm_R").rotation().rotateZ(.8F);
            DualShieldPose.airGuard(pose,guard,.85F,pivot);
            var after=rig.getPoseMatrices(pose);
            for(var joint:new String[]{"Root","Thigh_R","Thigh_L","Leg_R","Leg_L"}){
                int id=rig.searchJointByName(joint).getId();
                assertEquals(before[id],after[id],joint);
            }
            for(var joint:new String[]{"Torso","Arm_R","Arm_L","Tool_R","Tool_L"}){
                int id=rig.searchJointByName(joint).getId();
                assertFalse(before[id].equals(after[id],.01F),joint);
                assertTrue(after[id].isFinite(),joint);
            }
        }
    }
}
