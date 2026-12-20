package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static com.codex.blacklight.combat.HeavyConsumeMove.*;
import static org.junit.jupiter.api.Assertions.*;

class HeavyConsumeMoveTest {
    @Test void preGrabDirectionAndBodyShapeResolveOnce() {
        assertSame(ORIGINAL, select(PowerForm.BLADE, true, ConsumeGrip.FRONT));
        assertSame(VAULT, select(PowerForm.BLADE, false, ConsumeGrip.REAR));
        assertSame(KNEE, select(PowerForm.NONE, true, ConsumeGrip.FRONT));
        assertSame(PRESS, select(PowerForm.NONE, true, ConsumeGrip.LEFT));
        assertSame(PRESS, select(PowerForm.BLADE, true, ConsumeGrip.RIGHT));
        assertSame(KNEE, select(PowerForm.MUSCLE_MASS, true, ConsumeGrip.REAR));
        assertSame(PRESS, select(PowerForm.MUSCLE_MASS, false, ConsumeGrip.FRONT));
        assertSame(RAKE, select(PowerForm.CLAWS, true, ConsumeGrip.FRONT));
        assertSame(CRUSH, select(PowerForm.HAMMERFISTS, false, ConsumeGrip.REAR));
        assertSame(LASH, select(PowerForm.WHIPFIST, true, ConsumeGrip.LEFT));
        assertSame(BIND, select(PowerForm.TENDRILS, false, ConsumeGrip.RIGHT));
        assertSame(FLURRY, select(PowerForm.TENDRILS, true, ConsumeGrip.FRONT));
    }

    @Test void variantsRoundTripWithoutStealingGripBitsOrSmallScenes() {
        var ids = new HashSet<Integer>();
        int grip = ConsumeGrip.encode(ConsumeGrip.LEFT, true);
        for (var move : values()) {
            assertTrue(ids.add(move.id()));
            int packed = move.id() | grip << 8;
            var scene = new ConsumeVisual(9, 400, 71, 0, ConsumeVisual.HUNTER_CONSUME, -90, Vec3.ZERO, packed, 0);
            assertSame(move, scene.heavyMove());
            assertEquals(grip, scene.grip());
            assertSame(move.weapon(), scene.contactForm());
            assertSame(move, scene.landed(0).heavyMove());
            assertSame(ORIGINAL, scene.mobileTail().heavyMove());
            assertEquals(0, scene.mobileTail().variant());
        }
        assertSame(ORIGINAL, byId(255));
        assertSame(ORIGINAL, byId(ConsumeVariant.STEALTH_NELSON));
        assertEquals(ConsumeVariant.BEATDOWN, new ConsumeVisual(9, 0, 30, 0, ConsumeVisual.CONSUME,
                90, Vec3.ZERO, ConsumeVariant.BEATDOWN).variant());
    }

    @Test void cuesRemainOrderedAcrossContactReturnAndRecovery() {
        for (var move : values()) {
            float last = move.frame(-1);
            assertEquals(0, last);
            for (int i = 1; i <= 4 * HunterConsume.ACTOR_TICKS; i++) {
                float frame = move.frame(.25F*i);
                assertTrue(Float.isFinite(frame) && frame > last);
                last = frame;
            }
            assertEquals(last, move.frame(200));
        }
        assertEquals(15, RAKE.frame(13));
        assertEquals(30, RAKE.frame(30));
        assertEquals(59, CRUSH.frame(30));
        assertEquals(65, CRUSH.frame(35));
        assertEquals(60, LASH.frame(30));
        assertEquals(124, FLURRY.frame(30));
        assertEquals(190, FLURRY.frame(44));
        assertEquals(81, VAULT.frame(50));
    }
}
