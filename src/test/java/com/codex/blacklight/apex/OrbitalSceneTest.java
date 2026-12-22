package com.codex.blacklight.apex;

import com.codex.blacklight.client.camera.CosmicOpeningTimeline;
import com.codex.blacklight.client.renderer.ApexSkyMotion;
import com.codex.blacklight.client.renderer.OrbitalVeins;
import com.codex.blacklight.client.renderer.SkyOrbit;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalSceneTest {
    @Test
    void approachLeavesOpenSpaceAndMeetsTheSameSurfacePointAtContact() {
        var shot=CosmicOpeningTimeline.evaluate(37);
        var sun=CosmicOpeningTimeline.SUN_CENTER;
        Vec3 right=shot.lookAt().subtract(shot.camPos()).cross(shot.camUp()).normalize();
        assertTrue(shot.meteorPos().subtract(sun).dot(right)<-1.77*CosmicOpeningTimeline.SUN_HALF);
        assertTrue(shot.meteorPos().subtract(sun).dot(shot.camUp())>0);
        var hit=CosmicOpeningTimeline.evaluate(CosmicOpeningTimeline.METEOR_IMPACT_TICKS);
        assertEquals(CosmicOpeningTimeline.METEOR_IMPACT_LOCAL,hit.meteorPos());
        assertEquals(0,hit.sunWrap());
        assertEquals(248,CosmicOpeningTimeline.DESCENT_END_TICKS);
        assertEquals(1,CosmicOpeningTimeline.evaluate(204).cloudWipeAlpha());
        assertEquals(0,CosmicOpeningTimeline.evaluate(224).cloudWipeAlpha());
    }

    @Test
    void crossingEachEdgeStaysOnTheBoxAndMovesContinuously() {
        for (int i=0;i<72;i++) {
            double theta=Math.PI*i/36;
            Vec3 prev=null;
            for(int j=0;j<300;j++) {
                Vec3 v=OrbitalVeins.fold(j*.01*Math.cos(theta),j*.01*Math.sin(theta));
                assertEquals(1,Math.max(Math.abs(v.x),Math.max(Math.abs(v.y),Math.abs(v.z))),1e-6);
                if (prev!=null) assertTrue(prev.distanceTo(v)<.02);
                prev=v;
            }
        }
    }

    @Test
    void cameraParallaxPreservesRootAndTimeMovesOnlyTheFreeEnd() {
        Vec3 a=ApexSkyMotion.anchor(1,2,Vec3.ZERO);
        Vec3 b=ApexSkyMotion.anchor(1,2,new Vec3(2,0,3));
        assertEquals(a.add(-2,0,-3),b);
        assertEquals(a,ApexSkyMotion.spine(a,.4,0,14,0));
        Vec3 tip=ApexSkyMotion.spine(a,.4,1,14,1);
        assertTrue(tip.y<a.y && tip.y>0);
        assertTrue(tip.distanceTo(ApexSkyMotion.spine(a,.4,1,15,1))>.1);
        assertEquals(0,ApexSkyMotion.fade(ApexSkyMotion.RANGE));
        assertEquals(0,ApexSkyMotion.mantle(2));
        assertEquals(1,ApexSkyMotion.mantle(3));
        assertEquals(0,ApexSkyMotion.closure(4));
        assertEquals(1,ApexSkyMotion.closure(5));
    }

    @Test
    void movingShadowAndPulseBothEndWithoutResidue() {
        assertEquals(0,ApexSkyMotion.pulse(0));
        assertEquals(1,ApexSkyMotion.pulse(.33F));
        assertEquals(0,ApexSkyMotion.pulse(1));
        assertEquals(0,ApexSkyMotion.shadow(0,0,0));
        assertTrue(ApexSkyMotion.shadow(-7,0,.38)>ApexSkyMotion.shadow(7,0,.38));
        assertTrue(ApexSkyMotion.shadow(-7,0,.62)<ApexSkyMotion.shadow(7,0,.62));
        assertEquals(0,ApexSkyMotion.shadow(0,0,1));
        assertEquals(0,ApexSkyMotion.shadow(17,0,.10));
    }

    @Test
    void orbitalTiltPreservesDirectionLengthAndIsReversible() {
        Vec3 pole=new Vec3(.6,.8,0);
        for (float angle: new float[]{-60,-20,0,30,60}) {
            Vec3 transformed=SkyOrbit.rotate(pole,angle);
            assertEquals(1,transformed.length(),1e-6);
            assertEquals(0,pole.distanceTo(SkyOrbit.rotate(transformed,-angle)),1e-6);
        }
    }

    @Test
    void skyBoundsIgnoreTheTerrainFarClipAndKeepEveryPotentiallyVisibleTip() {
        var view = new org.joml.Matrix4f();
        var projection = new org.joml.Matrix4f().perspective((float)Math.toRadians(73), 16F/9, .05F, 32F);
        var bounds = ApexSkyMotion.bounds(projection,view);
        assertTrue(ApexSkyMotion.inView(bounds,new Vec3(0,98,-140)));
        assertFalse(ApexSkyMotion.inView(bounds,new Vec3(0,98,140)));
        assertFalse(ApexSkyMotion.inView(bounds,new Vec3(151,98,0)));
        // Test a moving camera through both sides of a cell boundary.
        for (double x : new double[]{23.99,24.01}) for(int i=-6;i<=6;i++) for(int j=-6;j<=6;j++) {
            Vec3 root=ApexSkyMotion.anchor(i,j,new Vec3(x,72,-11));
            if (ApexSkyMotion.inView(bounds,root)) continue;
            for(int n=0;n<=27;n++) {
                Vec3 q=ApexSkyMotion.spine(root,ApexSkyMotion.seed(i*3,j-42),n/27.,17.3,1);
                assertFalse(bounds.testPoint((float)q.x,(float)q.y,(float)q.z));
            }
        }
    }
}
