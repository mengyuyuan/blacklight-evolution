package com.codex.blacklight.client.model;

import com.codex.blacklight.client.animation.HeavyReceiverMotion;
import com.codex.blacklight.combat.HeavyConsumeMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BroodStruggleTest {
    @Test void oneTripodStaysOnItsOwnGroundThroughBothImpacts() {
        for (var move : HeavyConsumeMove.values()) {
            int lifted = 0;
            for (float t = 0; t < 38; t += .25F) {
                var motion = HeavyReceiverMotion.sample(move, t);
                for (float angle = 0; angle < 6.27F; angle += .52F) {
                    int support = 0;
                    for (int i = 0; i < 6; i++) {
                        var leg = BroodLeg.LEGS[i];
                        var from = new Vector3f(leg.x, i*.3F, leg.z);
                        var to = new Vector3f(from);
                        float pole = BroodStruggle.foot(motion, i, (float)Math.sin(angle), (float)Math.cos(angle), to);
                        assertTrue(Float.isFinite(pole) && to.isFinite());
                        assertTrue(to.y >= from.y && to.y - from.y <= 14);
                        if (from.distance(to) < 1e-4F) support++;
                        if (to.y > from.y + 3) lifted |= 1 << i;
                    }
                    assertTrue(support >= 3, move.toString());
                }
            }
            assertEquals(63, lifted, move.toString());
        }
    }
}
