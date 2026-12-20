package com.codex.blacklight.disguise;

import com.codex.blacklight.combat.CreatureAttack;
import com.codex.blacklight.combat.EvolvedVariantPose;
import com.codex.blacklight.combat.HunterContactPose;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MorphImpactTest {
    @Test void leapBridgesTheObservedLaunchArcBeforeWristContact() {
        var clock = new MorphImpact.Timeline(MorphImpact.Move.LEAP, 10);
        for (int i=1; i<=8; i++) {
            assertTrue(clock.advance(10+i));
            assertFalse(clock.lunging());
        }
        Vec3 pos = Vec3.ZERO;
        Vec3 look = new Vec3(0,0,1);
        double[] z = {1.45,2.242,2.962,3.618,4.214,4.757,5.208,5.592,5.956,6.188,6.356,6.495,6.57,6.611};
        double[] y = {.28,.476,.59,.623,.577,.453,.254,0,0,0,0,0,0,0};
        int[] contacted = new int[12];
        for (int i=0; i<z.length; i++) {
            assertTrue(clock.advance(19+i));
            assertTrue(clock.lunging());
            var next = new Vec3(0,y[i],z[i]);
            var sweep = MorphImpact.Pounce.between(pos,next,look);
            assertNotNull(sweep);
            for(int j=0; j<contacted.length; j++) {
                double distance=1+.5*j;
                var target = new AABB(-.45,0,distance-.45,.45,1.4,distance+.45);
                if(sweep.contact(target)!=null && clock.ownsContact(new UUID(1,j)))contacted[j]++;
            }
            pos=next;
        }
        assertTrue(clock.advance(33));
        assertFalse(clock.lunging());
        assertTrue(clock.wrist());
        for(int j=0; j<contacted.length; j++) {
            assertEquals(1,contacted[j]);
            assertFalse(clock.ownsContact(new UUID(1,j)));
        }
    }

    @Test void pounceDoesNotInventTravelOrHitBehindAboveOrToTheSide() {
        var look = new Vec3(0,0,1);
        assertNull(MorphImpact.Pounce.between(Vec3.ZERO,Vec3.ZERO,look));
        assertNull(MorphImpact.Pounce.between(Vec3.ZERO,look.scale(-1),look));
        assertNull(MorphImpact.Pounce.between(Vec3.ZERO,look.scale(4),look));
        var sweep=MorphImpact.Pounce.between(Vec3.ZERO,look,look);
        assertNull(sweep.contact(new AABB(-1,0,-1.4,1,2,-.2)));
        assertNull(sweep.contact(new AABB(-.4,2,1,.4,3,2)));
        assertNull(sweep.contact(new AABB(.8,0,1,1.5,2,2)));
        assertNotNull(sweep.contact(new AABB(-.3,.85,1,.3,2.0,2)));
        var turned=MorphImpact.Pounce.between(Vec3.ZERO,new Vec3(-1,0,0),new Vec3(-1,0,0));
        assertNotNull(turned.contact(new AABB(-1.5,0,-.25,-1,1,.25)));
    }

    @Test void leapUsesTheMovingWristAndDoesNotHitBehindTheLaunchPoint() {
        var t = new MorphImpact.Timeline(MorphImpact.Move.LEAP, 700);
        var move = CreatureAttack.LEAP;
        var victim = new UUID(1, 2);
        var start = new AABB(-.4, 0, -2, .4, 2, -1);
        var landing = new AABB(-.4, 0, 9.3, .4, 1.9, 10.1);
        boolean drewBehind = false;
        int launches = 0, hits = 0, first = -1;
        for (int age = 1; age <= move.ticks; age++) {
            if (!t.advance(700 + age)) break;
            if (t.at(8)) launches++;
            if (!t.wrist()) continue;
            if (first < 0) first = age;
            Vec3 oldPos = new Vec3(0, 0, (age - 9) * .5);
            Vec3 pos = oldPos.add(0, 0, .5);
            var sweep = new HunterContactPose.Sweep(move, move.windows()[0], age - 1, age, oldPos, pos, 0);
            assertNull(MorphImpact.forwardContact(sweep, start, pos, 0));
            var rear = new AABB(-1.2, 0, -2.2, 1.2, 2.4, -.6).move(pos);
            if (sweep.contact(rear) != null) drewBehind = true;
            assertNull(MorphImpact.forwardContact(sweep, rear, pos, 0));
            if (MorphImpact.forwardContact(sweep, landing, pos, 0) != null && t.ownsContact(victim)) hits++;
        }
        assertTrue(drewBehind);
        assertEquals(1, launches);
        assertEquals(23, first);
        assertEquals(1, hits);
        assertTrue(t.finished());
    }

    @Test void slamWristAndPulseShareOneReservationPerTarget() {
        var t = new MorphImpact.Timeline(MorphImpact.Move.SLAM, 100);
        var primary = new UUID(4, 1);
        for (int age = 1; age <= 14; ++age) {
            assertTrue(t.advance(100 + age));
            assertEquals(age >= 12, t.wrist());
            assertEquals(age >= 14, t.ground());
            if (age == 12) assertTrue(t.ownsContact(primary));
        }
        assertTrue(t.release());
        assertFalse(t.release());
        assertFalse(t.ownsContact(primary));
        assertTrue(t.ownsContact(new UUID(4, 2)));
        assertTrue(t.finished());
        assertFalse(t.advance(115));
    }

    @Test void surgeFiresOnceAndRecoversEvenWhenTheSameTickIsObservedTwice() {
        var t = new MorphImpact.Timeline(MorphImpact.Move.SURGE, 33);
        int pulses = 0;
        for (int i = 1; i <= EvolvedVariantPose.SURGE_END; ++i) {
            assertTrue(t.advance(33 + i));
            assertFalse(t.advance(33 + i));
            assertFalse(t.wrist() || t.ground());
            if (t.at(EvolvedVariantPose.SURGE_CONTACT) && t.release()) pulses++;
        }
        assertEquals(1, pulses);
        assertTrue(t.finished());
        var missed = new MorphImpact.Timeline(MorphImpact.Move.SLAM, 33);
        assertFalse(missed.advance(33 + 14));
        assertFalse(missed.ground());
    }
}
