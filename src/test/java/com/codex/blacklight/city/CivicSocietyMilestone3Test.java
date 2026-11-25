package com.codex.blacklight.city;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CivicSocietyMilestone3Test {
    @Test
    void infrastructureStaysZeroWhenCalmAndScalesCrisisDuringOutbreak() {
        var infra = new CivicInfrastructure();
        infra.assess(0, 0, 0, 8, 0, 0, 24, false, false, 0, 0);
        assertFalse(infra.anyActive());
        assertEquals(0, infra.crisisBonus(0, 0, 0));

        infra.assess(4, 3, 2, 8, 6, 5, 0, true, true, 4, 2);
        assertTrue(infra.medicalLoad() >= 40, "injured + empty shelter raises medical load");
        assertTrue(infra.utilityStrain() >= 40, "stage 4 + losses raises utility strain");
        assertTrue(infra.trafficCongestion() >= 50, "cordon + turnbacks + blocked freight raises congestion");
        assertTrue(infra.socialPanic() >= 70, "alarmed residents + losses raises social panic");
        int bonus = infra.crisisBonus(4, 3, 2);
        assertTrue(bonus >= 4 && bonus <= 10, "bounded crisis bonus: " + bonus);
        assertEquals(0, infra.crisisBonus(4, 0, 0), "no artificial bonus once threats and losses clear");

        CompoundTag saved = infra.save();
        var reloaded = new CivicInfrastructure();
        reloaded.load(saved);
        assertEquals(infra.medicalLoad(), reloaded.medicalLoad());
        assertEquals(infra.utilityStrain(), reloaded.utilityStrain());
        assertEquals(infra.trafficCongestion(), reloaded.trafficCongestion());
        assertEquals(infra.socialPanic(), reloaded.socialPanic());
    }

    @Test
    void threeEmergencyServicesFollowDistinctWorkflows() {
        assertEquals("patrol", CivicStreet.responderWorkflow(1, 0, 0, false, false));
        assertEquals("cordon_alert", CivicStreet.responderWorkflow(1, 0, 1, false, true));
        assertEquals("evac_guide", CivicStreet.responderWorkflow(1, 0, 2, true, true));

        assertEquals("checkpoint_inspect", CivicStreet.responderWorkflow(2, 0, 3, true, true));
        assertEquals("breakout_suppress", CivicStreet.responderWorkflow(2, 1, 3, true, true));
        assertEquals("shelter_guard", CivicStreet.responderWorkflow(2, 1, 3, true, false));

        assertEquals("demobilized", CivicStreet.responderWorkflow(3, 0, 2, true, false));
        assertEquals("civilian_escort", CivicStreet.responderWorkflow(3, 0, 3, true, true));
        assertEquals("ration_shuttle", CivicStreet.responderWorkflow(3, 1, 3, true, true));
    }

    @Test
    void civicCommodityResolvesLegacyAndExtendedTypes() {
        assertEquals(CivicCommodity.BREAD, CivicCommodity.byId(""));
        assertEquals(CivicCommodity.BREAD, CivicCommodity.byId(null));
        assertEquals(CivicCommodity.MEDICAL, CivicCommodity.byId("medical"));
        assertEquals(CivicCommodity.PARTS, CivicCommodity.byId("PARTS"));
    }
}
