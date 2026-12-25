package com.codex.blacklight.combat;

import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpactRecoveryTest {
    @Test void anInertVictimCanFallFromTheLastPinPoseWithoutBeingTeleported() {
        double y = SkillImpact.pinLift(21,1,2);
        Vec3 v = Vec3.ZERO;
        int ticks = 0;
        while (y>0 && ticks<24) {
            var next = PassiveImpactFall.step(v);
            assertTrue(next.y < v.y && next.y >= -1.65);
            y += next.y;
            ticks++;
            v = next;
        }
        assertTrue(ticks>1 && ticks<=4);
    }

    @Test void afterAHeadOnImpactHorizontalMotionDecaysAndGravityWins() {
        Vec3 v = ThrownContact.rebound(new Vec3(0,.20,3.5),new Vec3(0,0,-1));
        double distance = 0;
        for (int i=0;i<24;i++) {
            var next = PassiveImpactFall.step(v);
            assertTrue(next.z<0 && next.z>v.z);
            assertTrue(next.y<0 && next.y>=-1.65);
            distance -= next.z;
            v = next;
        }
        assertTrue(distance>1 && distance<4);
    }

    @Test void aProvisionalFloorFlagAfterSlidingOffAnAngledHullMustBeRechecked() {
        var slide=new Vec3(.464286747,-.020506497,.196279650);
        assertFalse(PassiveImpactFall.settled(true,slide));
        assertFalse(PassiveImpactFall.settled(false,Vec3.ZERO));
        assertTrue(PassiveImpactFall.settled(true,new Vec3(0,-.01,0)));
    }

    @Test void withoutASecondSupportTheLastStepFallsAllTheWay() {
        double height=.375;
        Vec3 motion=Vec3.ZERO;
        for(int i=0;i<4 && height>0;i++) {
            motion=PassiveImpactFall.step(motion);
            var allowed=new Vec3(0,Math.max(-height,motion.y),0);
            height+=allowed.y;
            assertEquals(height==0,PassiveImpactFall.settled(allowed.y>motion.y,allowed));
        }
        assertEquals(0,height);
    }

    @Test void squareBlockImprintHasNoCliffAtTheMeshBoundary() {
        var panel = new Dent("body",Vec3.ZERO,new Vec3(0,0,1),.6,.11);
        var hard = new PlateImpact(HullImpact.THROWN_BLOCK,2,1).press(panel);
        var field = new PlateImpact.Field(hard,14);
        double edge = hard.radius()/Math.sqrt(2);
        assertTrue(field.surface(0,0)>0);
        assertEquals(0,field.surface(edge*.999999,edge*.999999),1.e-8);
        assertEquals(0,field.surface(edge*1.000001,edge*1.000001));
        assertNotEquals(field.surface(.56*hard.radius(),0),field.surface(.56*edge,.56*edge),.001);
    }
}
