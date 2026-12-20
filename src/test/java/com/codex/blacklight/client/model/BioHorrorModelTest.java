package com.codex.blacklight.client.model;

import org.junit.jupiter.api.Test;
import software.bernie.geckolib.cache.object.GeoBone;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BioHorrorModelTest {
    @Test void proceduralOffsetsSurviveThisDrawButCannotBlockTheNextRunFrame() {
        var head = new GeoBone(null, "head", false, 0D, false, false);
        var sac = new GeoBone(null, "sac_center", false, 0D, false, false);
        var rig = List.of(head, sac);
        for (int frame = 0; frame < 400; frame++) {
            // Like GeckoLib, only restore a channel when the clip didn't key it.
            if (!head.hasRotationChanged()) head.setRotY(.05F);
            if (!sac.hasPositionChanged()) sac.setPosY(0);
            if (!sac.hasScaleChanged()) sac.setScaleX(1);
            head.resetStateChanges();
            sac.resetStateChanges();
            head.setRotY(head.getRotY() - .32F);
            sac.setPosY(sac.getPosY() + .25F);
            sac.setScaleX(sac.getScaleX() * 1.09F);
            BioHorrorModel.finishPose(rig);
            assertFalse(head.hasRotationChanged());
            assertFalse(sac.hasPositionChanged());
            assertFalse(sac.hasScaleChanged());
            assertEquals(-.27F, head.getRotY(), .0001F);
            assertEquals(.25F, sac.getPosY(), .0001F);
            assertEquals(1.09F, sac.getScaleX(), .0001F);
        }
    }
}
