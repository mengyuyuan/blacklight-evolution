package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.BioBombBeat;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TendrilKnotTest {
    @Test void lightAttacksFinishOpeningBeforeTheirShorterSnareEnds() {
        int[] life={16,26,48};
        for(int tier=0;tier<3;tier++) {
            for(int id=0;id<72;id++) {
                double age=life[tier]*.25*TendrilKnot.speed(tier);
                assertEquals(1,BioBombBeat.launch(age,id),1.e-7);
            }
            assertTrue(TendrilKnot.pressure(life[tier]-1,life[tier])>.93);
            assertTrue(TendrilKnot.duration(tier)<life[tier]);
        }
        assertTrue(TendrilKnot.scale(0)<TendrilKnot.scale(1));
        assertTrue(TendrilKnot.scale(1)<TendrilKnot.scale(2));
    }

    @Test void counterRotatingCoilsStayAroundTheTargetAndFollowProgress() {
        for (int hand : new int[]{-1,1}) {
            Vec3[] full=TendrilKnot.coil(1.5,hand,.74,1,1,14);
            Vec3[] half=TendrilKnot.coil(1.5,hand,.74,1,.5,14);
            assertEquals(full[0],half[0]);
            assertEquals(full[7],half[14]);
            assertTrue(full[0].y<0 && full[14].y>.9);
            for (Vec3 p:full) assertTrue(p.horizontalDistanceSqr()<1);
        }
    }
}
