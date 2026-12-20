package com.codex.blacklight.infection;

import com.codex.blacklight.city.DistrictThreat;
import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.config.InfectionEcologyConfig;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OutbreakDensityTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test void restoredPopulationAndContactDefaultsKeepTheLongCalendar() {
        assertEquals(40, OutbreakConfig.INTERVAL.getDefault());
        assertEquals(32, OutbreakConfig.LOCAL_CAP.getDefault());
        assertEquals(128, OutbreakConfig.DIMENSION_CAP.getDefault());
        assertEquals(8, OutbreakConfig.BATCH.getDefault());
        assertEquals(6, OutbreakConfig.COMMON_RESERVE.getDefault());
        assertEquals(24, OutbreakConfig.PLAYER_CROWD_CAP.getDefault());
        assertEquals(6, OutbreakConfig.CHUNK_CAP.getDefault());
        assertEquals(96, OutbreakConfig.TRIM_DISTANCE.getDefault());
        assertEquals(96, InfectionEcologyConfig.WORLD_CAP.getDefault());
        assertEquals(128, InfectionEcologyConfig.CITY_CAP.getDefault());
        assertEquals(.35, InfectionEcologyConfig.WORLD_SHARE.getDefault());
        assertEquals(.8, InfectionEcologyConfig.CITY_SHARE.getDefault());
        assertEquals(600, GameplayBalanceConfig.BROOD_TICKS.getDefault());
        assertEquals(.08, GameplayBalanceConfig.CONTACT_CHANCE.getDefault());
        assertEquals(200, GameplayBalanceConfig.CONTACT_COOLDOWN.getDefault());
        assertEquals(.35, GameplayBalanceConfig.EXTERNAL_HOSTILE_FLOOR.getDefault());
        assertEquals(1.0, GameplayBalanceConfig.PARASITE_CONTACT_CHANCE.getDefault());
        assertEquals(3, OutbreakRules.stage(70L * 24000 - 1, 24000));
        assertEquals(4, OutbreakRules.stage(70L * 24000, 24000));
    }

    @Test void ambientChecksUseOneDistrictRollPerBatchAndTheOldStageCurve() {
        int[] chances = {12, 55, 100}, caps = {8, 20, 32};
        for (var zone : DistrictThreat.Zone.values()) {
            assertEquals(chances[zone.ordinal()], DistrictThreat.ambientChance(zone));
            assertEquals(caps[zone.ordinal()], DistrictThreat.populationCap(zone, 32));
            assertEquals(zone.ordinal() + 1, GameplayBalanceConfig.birthsPerPlayer(zone));
        }
        for (int stage = 0; stage <= 4; stage++)
            assertEquals((stage + 1) * .2, GameplayBalanceConfig.exposureChance(stage), 1e-8);
    }

    @Test void hivesOnlyReachTheSurfaceWithinTheHorizontalAndVerticalBounds() {
        var origin = new BlockPos(-82,31,-140);
        assertTrue(InfectionEcology.withinHiveReach(origin, origin.offset(48,96,0),48,96));
        assertFalse(InfectionEcology.withinHiveReach(origin, origin.offset(48,40,1),48,96));
        assertFalse(InfectionEcology.withinHiveReach(origin, origin.above(97),48,96));
        assertFalse(InfectionEcology.withinHiveReach(origin, origin,48,96));
        assertFalse(InfectionEcology.withinHiveReach(origin, origin.below(),48,96));
        assertFalse(InfectionEcology.withinHiveReach(origin, origin.above(),0,96));
    }

    @Test void clearingOrdinaryInfectedDoesNotLockOutAllAdvancedLineages() {
        var expected = new OutbreakRules.Tier[]{OutbreakRules.Tier.GROWING, OutbreakRules.Tier.GROWING,
                OutbreakRules.Tier.MATURE, OutbreakRules.Tier.ANCIENT, OutbreakRules.Tier.ANCIENT};
        for (int stage = 0; stage <= 4; stage++) {
            for (int roll = 0; roll < 100; roll++) {
                var tier = OutbreakRules.ambientTier(stage, 0, 0, 0, 0, 6, 32, roll);
                assertEquals(roll < 90 ? OutbreakRules.Tier.FRESH : expected[stage], tier);
            }
            assertEquals(OutbreakRules.Tier.FRESH, OutbreakRules.ambientTier(stage,0,0,0,0,6,6,99));
        }
        assertEquals(OutbreakRules.Tier.FRESH, OutbreakRules.ambientTier(4,2,1,1,1,6,32,99));
    }
}
