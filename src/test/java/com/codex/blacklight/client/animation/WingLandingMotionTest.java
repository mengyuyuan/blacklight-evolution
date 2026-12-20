package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.client.animation.WingLandingMotion.Style.*;
import static org.junit.jupiter.api.Assertions.*;

class WingLandingMotionTest {
    @Test void freezesLastAirSampleAcrossGroundCollisionAndLateLandPacket(){
        var a=new WingLandingMotion.Approach();
        a.record(100,false,.2,-1.2);
        a.record(101,true,0,0);
        a.record(102,true,0,0);
        assertEquals(HEAVY,a.touchdown(103,101));
        assertEquals(HEAVY,a.touchdown(115,101));
        a.record(130,false,1.1,-.3);
        assertEquals(RUN_OUT,a.touchdown(132,131));
        a.record(150,false,1.0,-1.4);
        a.record(151,false,.01,-.25);
        assertEquals(SOFT,a.touchdown(152,152));
        assertTrue(HEAVY.pulse>RUN_OUT.pulse&&RUN_OUT.pulse>SOFT.pulse);
        assertTrue(HEAVY.dust>RUN_OUT.dust&&RUN_OUT.dust>SOFT.dust);
    }

    @Test void noImpactFromStaleDataTeleportsOrAscent(){
        var a=new WingLandingMotion.Approach();
        a.record(5,false,.1,-1.8);
        assertEquals(SOFT,a.touchdown(40,40));
        a.record(60,false,.01,1.3);
        assertEquals(SOFT,a.touchdown(61,61));
        a.record(65,false,40,-2);
        assertEquals(SOFT,a.touchdown(66,66));
        a.record(70,false,.3,Double.NaN);
        assertEquals(SOFT,a.touchdown(71,71));
    }

    @Test void runOutUsesLiveLegsAndCushionsTheTorso(){
        var stride=new BlacklightPose();
        stride.orElseEmpty("Root").translation().set(.05F,.04F,.01F);
        stride.orElseEmpty("Thigh_L").rotation().rotateX(.8F);
        stride.orElseEmpty("Leg_R").rotation().rotateX(-.45F);
        var contact=WingLandingMotion.pose(RUN_OUT,.1F,.8,stride);
        assertEquals(stride.get("Root").translation(),contact.get("Root").translation());
        assertEquals(stride.get("Thigh_L").rotation(),contact.get("Thigh_L").rotation());
        assertEquals(stride.get("Leg_R").rotation(),contact.get("Leg_R").rotation());
        assertTrue(Math.abs(contact.get("Chest").rotation().x())>.025F);
        assertFalse(stride.hasTransform("Chest"));
        assertFalse(WingLandingMotion.pose(RUN_OUT,.35F,.8,stride).hasTransform("Chest"));
    }

    @Test void hardLandingsCompressMoreAndReleaseFeetOnMovement(){
        var idle=new BlacklightPose();
        idle.orElseEmpty("Root");
        float hard=WingLandingMotion.pose(HEAVY,.2F,0,idle).get("Root").translation().y;
        float soft=WingLandingMotion.pose(SOFT,.12F,0,idle).get("Root").translation().y;
        assertTrue(hard<-.35F&&soft<-.02F&&soft>-.18F);
        assertEquals(0,WingLandingMotion.pose(HEAVY,.25F,.25,idle).get("Root").translation().y,1e-5);
        assertEquals(0,WingLandingMotion.pose(SOFT,.40F,0,idle).get("Root").translation().y,1e-5);
        assertEquals(0,WingLandingMotion.pose(HEAVY,.80F,0,idle).get("Root").translation().y,1e-5);
        assertEquals(0,idle.get("Root").translation().y,1e-5);
    }

    @Test void lensReleasesOnlyTheWingContributionWithoutAccumulatingRenderPasses(){
        var lens=new WingLandingMotion.Lens();
        assertEquals(0,lens.sample(5,false,8));
        assertEquals(12,lens.sample(6,true,12));
        assertEquals(12,lens.sample(6,false,0));
        assertEquals(6,lens.sample(9,false,0),1e-5);
        assertEquals(6,lens.sample(9,false,0),1e-5);
        assertEquals(0,lens.sample(12,false,0));
        assertEquals(4,lens.sample(15,true,4));
        assertEquals(0,lens.sample(1,false,0));
        lens.sample(2,true,10);
        lens.reset();
        assertEquals(0,lens.sample(3,false,0));
    }
}
