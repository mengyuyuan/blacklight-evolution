package com.codex.blacklight.combat;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiveSupportTest {
    private final AABB body = new AABB(-.3,87,-.3,.3,88.8,.3);

    @Test void rotorHubAndTankRoofStopFeet() {
        var hub = Shapes.create(new AABB(-.12,86,-.14,.12,87,.14));
        assertEquals(87,DiveSupport.top(body,hub,.125),1e-6);
        assertEquals(87,DiveSupport.top(body,hub,.00001),1e-6);
        var plate = Shapes.create(new AABB(-2,84,-4,2,86.9375,4));
        assertEquals(86.9375,DiveSupport.top(body,plate,.125),1e-6);
        assertEquals(Double.NEGATIVE_INFINITY,DiveSupport.top(body,plate,.00001));
    }

    @Test void flightCanEndAboveTheRootWithoutTurningTheGapIntoAHit() {
        var root = new AABB(-3.1,0,-4.9,3.1,3.75,6.4);
        var player = body.move(0,4.0625-87,0);
        var sole = new AABB(-.3,4.0625-.125,-.3,.3,4.0625+.375,.3);
        assertFalse(sole.intersects(root));
        assertTrue(DiveSupport.candidates(sole).intersects(root));
        assertEquals(Double.NEGATIVE_INFINITY,DiveSupport.top(player,Shapes.create(root),.125));
        var hub = Shapes.create(new AABB(-.28,3.27,-.28,.28,4.0625,.28));
        assertEquals(4.0625,DiveSupport.top(player,hub,.00001),1e-6);
    }

    @Test void poseDriftDoesNotLoseFirstContact() {
        var rising = Shapes.create(new AABB(-.4,85,-.4,.4,87.067,.4));
        assertEquals(87.067,DiveSupport.top(body,rising,.125),1e-6);
        var squareCorner = Shapes.create(new AABB(.28,86.6,.28,.8,87,.8));
        assertEquals(87,DiveSupport.top(body,squareCorner,.125),1e-6);
    }

    @Test void nearbyBladeSideUndersideOrEmptySpaceAreNotFloors() {
        for (var shape : java.util.List.of(Shapes.empty(),
                Shapes.create(new AABB(.31,86,-.9,3,87,.9)),
                Shapes.create(new AABB(.27,86,-.9,3,89,.9)),
                Shapes.create(new AABB(-2,87.62,-.9,2,88,.9)),
                Shapes.create(new AABB(-2,84,-3,2,86.72,3)))) {
            assertEquals(Double.NEGATIVE_INFINITY,DiveSupport.top(body,shape,.125));
        }
    }

    @Test void thePlayerMustBeStandingOrPhysicallyStopped() {
        assertFalse(DiveSupport.probe(false,Double.NaN,104.47));
        assertFalse(DiveSupport.probe(false,1_000_000,994_390));
        assertFalse(DiveSupport.probe(false,87.32,87.03));
        assertTrue(DiveSupport.probe(false,87,87));
        assertTrue(DiveSupport.probe(true,90,87));
    }

    @Test void pointMustBelongToActualFootprint() {
        Vec3 foot = new Vec3(601,87,667);
        assertTrue(DiveSupport.nearFoot(foot,foot.add(.28,-.07,.28),.3));
        assertFalse(DiveSupport.nearFoot(foot,foot.add(.9,0,0),.3));
        assertFalse(DiveSupport.nearFoot(foot,foot.add(0,-4,0),.3));
        assertFalse(DiveSupport.nearFoot(foot,null,.3));
    }
}
