package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavyPressureTest {
    private static final Vector3f PIN = new Vector3f(0,1.25F,0);
    private static final Vector3f X = new Vector3f(1,0,0);
    private static final Vector3f Y = new Vector3f(0,1,0);
    private static final Vector3f Z = new Vector3f(0,0,1);

    private static Vector3f response(HeavyConsumeMove move, boolean second, float age, Vector3f p, float speed) {
        float time = second ? 30 : 13.34F;
        var strike = new HeavyContact.Strike(time,PIN,Z,X,new Vector3f(0,0,speed),PIN,true,0);
        var field = new HeavyPressure(move,strike,second,time+age,2.8F,Y,Z,X,new Vector3f());
        var out = new Vector3f(p);
        field.apply(p,out);
        return out.sub(p);
    }

    @Test void impulseFrontHasFiniteSpeedAndRespectsSupport() {
        var side = new Vector3f(PIN).add(.85F,0,0);
        for (var move : values()) {
            assertEquals(0,response(move,true,0,PIN,.18F).length(),1e-5);
            assertTrue(response(move,true,.24F,PIN,.18F).length()>.05F);
            assertEquals(0,response(move,true,.24F,side,.18F).length(),1e-5);
            assertTrue(response(move,true,1.67F,side,.18F).length()>.02F);
            assertEquals(0,response(move,true,1.67F,new Vector3f(),.18F).length(),1e-5);
            assertEquals(0,response(move,true,1.67F,new Vector3f(5),.18F).length(),1e-5);
        }
    }

    @Test void crushDrivesDownWhileKneeLiftsAndPressShearsSideways() {
        assertTrue(response(CRUSH,true,1,PIN,.14F).y < -.35F);
        assertTrue(response(KNEE,true,1,PIN,.14F).y > .16F);
        assertTrue(response(PRESS,true,1,PIN,.14F).x < -.17F);
        assertTrue(response(LASH,true,1,PIN,.14F).z < -.12F);
        assertTrue(response(CRUSH,true,1,PIN,.7F).length() > response(CRUSH,true,1,PIN,.09F).length());
    }

    @Test void reboundIsDampedAndTheOldLoadIsGoneBeforeTheNextStroke() {
        for (var move : values()) {
            var peak = response(move,false,.9F,PIN,.16F);
            var rebound = response(move,false,2.78F,PIN,.16F);
            assertTrue(peak.dot(rebound)<0,move.name());
            assertTrue(peak.length()>rebound.length());
            assertEquals(0,response(move,false,10,PIN,.16F).length(),.00001);
            assertEquals(0,response(move,true,18,PIN,.16F).length(),.00001);
        }
    }

    @Test void compressionExpandsAcrossForceAndPullsNarrowTheSkin() {
        var a = new Vector3f(PIN).add(.6F,0,0);
        var b = new Vector3f(PIN).add(-.6F,0,0);
        assertTrue(response(CRUSH,true,1.4F,a,0).x>response(CRUSH,true,1.4F,b,0).x);
        assertTrue(response(BIND,true,1.4F,a,0).x<response(BIND,true,1.4F,b,0).x);
    }
}
