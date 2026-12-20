package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombatDetailTest {
    @Test void keepsNearbyGeometryAndCoverageAtBothThresholds(){
        assertSame(CombatDetail.NEAR,CombatDetail.at(575.99));
        assertSame(CombatDetail.MEDIUM,CombatDetail.at(576));
        assertFalse(CombatDetail.at(2303.99).simpleSleeve());
        assertTrue(CombatDetail.at(2304).simpleSleeve());
        for(var level:CombatDetail.values()){
            assertTrue(level.sampleStep*level.samples>=3.2);
            assertTrue(level.coil>=3);
        }
    }
}
