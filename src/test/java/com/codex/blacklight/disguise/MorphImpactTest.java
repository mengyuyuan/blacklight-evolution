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
