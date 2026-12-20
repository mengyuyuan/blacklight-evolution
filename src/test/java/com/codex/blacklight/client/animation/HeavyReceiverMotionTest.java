package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsumeMove;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.List;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static com.codex.blacklight.client.animation.HeavyReceiverMotion.sample;
import static org.junit.jupiter.api.Assertions.*;

class HeavyReceiverMotionTest {
    @Test void sameServerClockEvenWithLateTrackingAndLongLivedWorlds() {
        long start = 4_000_000_000L;
        for (var move : HeavyConsumeMove.values()) {
            var visual = new ConsumeVisual(9, start, 71, PowerForm.NONE.ordinal(),
                    ConsumeVisual.HUNTER_CONSUME, 20, Vec3.ZERO, move.id());
            var sample = sample(visual, start + 16, .5F);
            assertEquals(sample(move, 16.5F), sample);
            sample(visual, start + 34, .8F);
            assertEquals(sample, sample(visual, start + 16, .5F));
            assertEquals(sample(move, 50), sample(visual, start + 999, .5F));
        }
    }

    @Test void eachMoveHasItsOwnRecoveryAndAQuietContactWindow() {
        var tracks = new HashSet<List<HeavyReceiverMotion>>();
        for (var move : HeavyConsumeMove.values()) {
            assertTrue(tracks.add(List.of(sample(move, 17), sample(move, 22), sample(move, 34))));
            assertEquals(0, sample(move, 0).gasp(), 1e-5F);
            assertEquals(0, sample(move, 30).gather(), 1e-5F);
            assertTrue(sample(move, 18).gasp() > .6F);
            assertTrue(sample(move, 34).gasp() > .7F);
            assertEquals(1, sample(move, 46).collapse(), 1e-5F);
            assertEquals(1, sample(move, 50).gather(), 1e-5F);
            for (float t = 0; t <= 50; t += .125F) {
                var p = sample(move, t);
                assertTrue(Math.abs(p.drive()) < 1.65F && Math.abs(p.rise()) < 1.65F);
                assertTrue(Math.abs(p.turn()) < 1.5F && Math.abs(p.fold()) < 1.5F);
                assertTrue(Math.abs(p.step()) < 1.5F && Math.abs(p.bank()) < 1.5F);
                assertTrue(Math.abs(p.turn() - sample(move, t + .125F).turn()) < .28F);
            }
        }
    }

    @Test void chestLeadsHeadAndBothImpactsChangeDirection() {
        assertTrue(sample(CRUSH, 16).rise() > .9F);
        assertTrue(sample(CRUSH, 33).rise() < -.85F);
        assertTrue(sample(CRUSH, 15).rise() > Math.abs(sample(CRUSH, 15).look()));
        assertTrue(sample(KNEE, 16).rise() < -.65F && sample(KNEE, 33).rise() > .40F);
        assertTrue(sample(RAKE, 16).turn() < -.8F && sample(RAKE, 33).turn() > .8F);
        assertTrue(sample(LASH, 24).drive() < -.6F && sample(LASH, 34).turn() < -.9F);
        assertTrue(sample(PRESS, 16).bank() > .8F && sample(PRESS, 33).bank() < -.8F);
        assertTrue(sample(VAULT, 22).fold() > .7F);
        assertTrue(sample(BIND, 22).spread() < -.5F && sample(BIND, 37).spread() > .45F);
    }

    @Test void alternatingTendrilPullsDoNotMergeIntoOneSwing() {
        int sign = 0, changes = 0;
        for (float t = 18; t < 40; t += .1F) {
            float turn = sample(FLURRY, t).turn();
            if (Math.abs(turn) < .43F) continue;
            int side = turn > 0 ? 1 : -1;
            if (sign != 0 && sign != side) changes++;
            sign = side;
        }
        assertTrue(changes >= 5);
    }
}
