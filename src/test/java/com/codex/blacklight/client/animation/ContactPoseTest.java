package com.codex.blacklight.client.animation;
import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.combat.HitReaction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ContactPoseTest {
    private static BlacklightPose hit(float angle,int kind,float facing){
        var pose=new BlacklightPose();
        assertTrue(ContactPose.apply(pose,new HitReaction(20,12,kind,angle),facing,22,0,true));
        return pose;
    }
    @Test void frontAndRearOpposeAndLightHitsKeepBothSteps(){
        var back=hit(0,0,0);var front=hit(180,0,0);
        assertTrue(back.get("Chest").rotation().x*front.get("Chest").rotation().x<0);
        for(var name:new String[]{"Torso","Leg_R","Leg_L","Thigh_R","Thigh_L"})assertFalse(back.hasTransform(name));
        assertEquals(back.get("Chest").rotation(),hit(90,0,90).get("Chest").rotation());
    }
    @Test void sideHitsLoadOppositeFeetWithoutTranslatingTheRoot(){
        var a=hit(90,1,0);var b=hit(-90,1,0);
        assertTrue(a.get("Torso").rotation().z*b.get("Torso").rotation().z<0);
        assertEquals(a.get("Leg_R").rotation(),b.get("Leg_L").rotation());
        assertNotEquals(a.get("Leg_R").rotation(),a.get("Leg_L").rotation());
        assertFalse(a.hasTransform("Root"));
    }
    @Test void emptyExpiredOrInvalidHitHasNoPose(){
        var base=new BlacklightPose();
        assertFalse(ContactPose.apply(base,HitReaction.EMPTY,0,10,.5F,true));
        assertFalse(ContactPose.apply(base,new HitReaction(10,6,0,0),0,16,0,true));
        assertFalse(ContactPose.apply(base,new HitReaction(10,6,0,Float.NaN),0,11,.5F,true));
        assertTrue(base.getJointTransformData().isEmpty());
    }
}
