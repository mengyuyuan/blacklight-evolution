package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BioBombBeat;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BioBombWebTest {
    @Test void extendingArmsStayAttachedAtBothEndsEvenWhenVertical() {
        var start = new Vec3(.1, .4, .2);
        for (var target : List.of(new Vec3(0,2,0),new Vec3(2,1,3),new Vec3(.1,6,.2), start)) {
            for (int tick = 0; tick <= 56; tick++) {
                var arc = BioBombWeb.curve(start,target,13,tick,12,true);
                assertEquals(start,arc[0]);
                assertEquals(target,arc[12]);
                for (var v : arc) assertTrue(Double.isFinite(v.lengthSqr()));
            }
        }
    }
    @Test void lateTrackingPreservesPhaseAndReadsOnlyLiveBindings() {
        var links = new BioBombWeb.Links();
        links.read("1,2,3;0,1,2;3,2,1;@184201:61:93",List.of(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO));
        assertArrayEquals(new int[]{61,93},links.ids);
        assertEquals(41.25,links.age(184242,1,56,.25F));
        links.read("0,0,0", List.of(Vec3.ZERO));
        assertEquals(0,links.ids.length);
        assertEquals(3.5,links.age(184251,3,56,.5F));
        links.read("0,0,0;@invalid:1", List.of(Vec3.ZERO));
        assertEquals(0,links.ids.length);
    }
    @Test void pressureMarkerCannotReplaceEndpointsOrReplayOnAnOlderFrame() {
        var links=new BioBombWeb.Links();
        links.read("0,0,0;~14;!A;@16384:8",List.of(Vec3.ZERO));
        assertEquals(14,links.squeeze);
        assertEquals(8,links.ids[0]);
        assertEquals(15.5,links.age(16399,3,56,.5F));
        links.read("0,0,0;~bad;!A;@16384:8",List.of(Vec3.ZERO));
        assertEquals(-1,links.squeeze);
        assertEquals(8,links.ids[0]);
        links.read("0,0,0;!A;@16384:8",List.of(Vec3.ZERO));
        assertEquals(-1,links.squeeze);
    }

    @Test void reachAndRelease() {
        assertEquals(0, BioBombContact.extend(0));
        assertEquals(1, BioBombContact.extend(4));
        assertEquals(1, BioBombContact.extend(6));
        assertEquals(0, BioBombContact.extend(12));
    }

    @Test void captureThenLiftThenRelease() {
        assertEquals(0,BioBombBeat.pull(4));
        assertTrue(BioBombBeat.pull(11)>1);
        assertTrue(BioBombBeat.lift(13,56)>.5);
        assertEquals(0,BioBombBeat.lift(56,56));
        assertEquals(0,BioBombBeat.recoil(48,56));
        assertEquals(1,BioBombBeat.recoil(56,56));
        assertEquals(1,BioBombBeat.flash(0));
        assertEquals(0,BioBombBeat.flash(6));
        for(int i=0;i<32;i++) {
            assertEquals(0,BioBombBeat.launch(0,i));
            assertEquals(1,BioBombBeat.launch(7,i));
        }
    }
}
