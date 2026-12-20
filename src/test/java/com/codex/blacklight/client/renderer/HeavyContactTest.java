package com.codex.blacklight.client.renderer;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavyContactTest {
    private static final Vector3f LEFT = new Vector3f(-1,1,0);
    private static final Vector3f Z = new Vector3f(0,0,1);
    private static final Vector3f Y = new Vector3f(0,1,0);

    private static HeavyContact grab(float dt) {
        var trace = new HeavyContact();
        for (float t=26;t<=30;t+=dt) {
            var right = new Vector3f(.25F*(t-26),1,.125F*(t-26));
            trace.hands(t,LEFT,right);
            trace.hands(t,LEFT,new Vector3f(23));
            trace.hands(t-.25F,LEFT,new Vector3f(74));
            if (t == 30) trace.attach(RAKE,1,t,right,Z,Y,LEFT,right,ConsumeAnatomy.BODY);
        }
        return trace;
    }

    @Test void constantTravelHasOneImpulseAcrossFrameRatesAndRenderPasses() {
        var coarse = grab(1).hit(1);
        assertTrue(coarse.right);
        assertEquals(.25F,coarse.velocity.x,.0001F);
        assertEquals(.125F,coarse.velocity.z,.0001F);
        assertEquals(1,coarse.tangent.x,.0001F);
        assertEquals(0,coarse.tangent.dot(Z),.0001F);
        for(float dt : new float[]{.5F,.25F,.0625F}) {
            var fine = grab(dt).hit(1);
            assertEquals(coarse.force,fine.force,1e-5);
            assertEquals(0,coarse.velocity.distance(fine.velocity),1e-5);
        }
    }

    @Test void pinTracksTriangleWithoutRearmingOrSwappingSides() {
        var trace = grab(.5F);
        var span = new Vector3f(trace.spanAtStrike);
        var hit = trace.hit(1);
        var next = new Vector3f(-.28F,1.38F,-.23F);
        trace.hands(31,LEFT,next);
        trace.attach(RAKE,1,31,next,Y,Z,LEFT,next,ConsumeAnatomy.LEFT_ARM);
        assertSame(hit,trace.hit(1));
        assertEquals(next,hit.point);
        assertNotSame(next,hit.point);
        assertEquals(ConsumeAnatomy.BODY,hit.region);
        assertEquals(30,hit.time);
        assertEquals(Z,hit.inward);
        assertEquals(span,trace.spanAtStrike);
        assertNotEquals(hit.point,hit.hand);
    }

    @Test void missedFramesAndDegenerateNormalsCannotInjectANewImpulse() {
        var trace = new HeavyContact();
        trace.hands(12,LEFT,Z);
        trace.hands(30,LEFT,new Vector3f(40));
        trace.attach(LASH,0,30,Y,new Vector3f(),Y,LEFT,Z,0);
        trace.attach(LASH,0,30,new Vector3f(Float.NaN),Z,Y,LEFT,Z,0);
        assertNull(trace.hit(0));
        trace.attach(LASH,1,30,Y,Y,Y,LEFT,Z,0);
        var hit=trace.hit(1);
        assertEquals(0,hit.velocity.length(),1e-6);
        assertEquals(1,hit.tangent.length(),1e-6);
        assertEquals(0,hit.tangent.dot(Y),1e-6);
        assertTrue(hit.right);
    }

    private static ConsumeFracture.V vertex(Vector3f point) {
        var v = new ConsumeFracture.V();
        v.p = new Vector3f(point);
        v.nx=1; v.ny=0; v.nz=0;
        return v;
    }

    @Test void skinStaysOnItsSupportAndNormalsFollowTheCurrentCamera() {
        var trace = new HeavyContact();
        var layer = new Object();
        var origin = new Vector3f(1,2,3);
        var pose = new Quaternionf();
        var skin = List.of(vertex(Z),vertex(Y),vertex(LEFT));
        trace.lock(layer,skin,3,origin,pose,true);
        skin.get(0).p.set(3,4,5);
        trace.lock(layer,skin,3,origin,pose,false);
        skin.get(0).p.zero();
        trace.lock(layer,skin,3,new Vector3f(4,5,6),new Quaternionf().rotateY((float)Math.PI/2),true);
        assertEquals(new Vector3f(6,7,8),skin.get(0).p);
        assertEquals(-1,skin.get(0).nz,.00001);
        assertEquals(0,skin.get(0).nx,.00001);
        skin.get(0).p.zero();
        trace.lock(layer,skin,3,origin,pose,false);
        assertEquals(new Vector3f(3,4,5),skin.get(0).p);
        assertEquals(1,skin.get(0).nx,.00001);
    }

    @Test void invalidTopologyAndOverBudgetLayersAreLeftAlone() {
        var trace = new HeavyContact();
        var layer = new Object();
        var v = vertex(LEFT);
        var pose = new Quaternionf();
        var huge = Collections.nCopies(HeavyContact.MAX_VERTICES+3,v);
        trace.lock(layer,huge,3,Z,pose,false);
        v.p.set(Y);
        trace.lock(layer,huge,3,Z,pose,false);
        assertEquals(Y,v.p);
        var valid = Collections.nCopies(12,v);
        trace.lock(layer,valid,3,Z,pose,false);
        v.p.set(Z);
        trace.lock(layer,valid,4,Z,pose,false);
        trace.lock(layer,valid.subList(0,6),3,Z,pose,false);
        assertEquals(Z,v.p);
        trace.lock(layer,valid,3,Z,pose,false);
        assertEquals(Y,v.p);
    }
}
