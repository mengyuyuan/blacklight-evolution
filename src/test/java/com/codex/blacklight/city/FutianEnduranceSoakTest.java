package com.codex.blacklight.city;

import com.codex.blacklight.swarm.SwarmDelegation;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 60-minute-equivalent (72,000-tick) multi-district endurance soak across all 12 Futian districts:
 * verifies zero population/establishment drift, bounded career/infra growth, spatial ledger conservation,
 * and repeated save/reload idempotence under sustained concurrent combat, crisis, and delegation churn.
 */
final class FutianEnduranceSoakTest {
    @Test
    void sixtyMinuteEquivalentMultiDistrictSoakConservesAllLedgersAndBoundsGrowth() {
        var districts = FutianDistricts.all();
        assertEquals(12, districts.size());

        var crisis = new CrisisDistrict();
        var campaign = new MilitaryCampaignData();
        assertTrue(campaign.households.start(10_000_000));

        var army = new TheaterArmy(false);
        var blackwatch = new TheaterArmy(true);
        campaign.theaters.put(false, army);
        campaign.theaters.put(true, blackwatch);

        var postIds = new UUID[districts.size()];
        var armyFronts = new TheaterArmy.Front[districts.size()];
        var bwFronts = new TheaterArmy.Front[districts.size()];
        var officers = new UUID[districts.size()];

        for (int i = 0; i < districts.size(); i++) {
            var d = districts.get(i);
            var hub = new BlockPos(d.hubX(), 64, d.hubZ());
            var ward = crisis.ward(hub);
            ward.stage = i % 5;
            ward.score = (i + 1) * 10;

            postIds[i] = UUID.nameUUIDFromBytes(("soak-post-" + i).getBytes());
            armyFronts[i] = army.register(postIds[i], hub);
            bwFronts[i] = blackwatch.register(postIds[i], hub.offset(12, 0, 12));
            officers[i] = UUID.nameUUIDFromBytes(("soak-officer-" + i).getBytes());
            assertTrue(army.appoint(armyFronts[i].leaf, TheaterArmy.Grade.BATTALION, officers[i]));
            army.career.record(officers[i], 0L, OfficerCareerLedger.Kind.APPOINTED, 3, armyFronts[i].leaf, hub, null, "");

            var t = new DistrictTerritory(postIds[i]);
            t.anchor = hub;
            t.occupied = (i % 3 == 0);
            campaign.territories.put(DistrictTerritory.cell(hub), t);
        }

        long[] lastBreachAt = new long[districts.size()];
        Arrays.fill(lastBreachAt, -1L);
        int breachAlertsFired = 0;

        // Simulate 72,000 ticks (60 minutes @ 20 tps) stepping every 20 ticks (3,600 simulation steps).
        for (long tick = 20L; tick <= 72_000L; tick += 20L) {
            int step = (int) (tick / 20L);
            int idx = step % districts.size();
            var d = districts.get(idx);
            var hub = new BlockPos(d.hubX(), 64, d.hubZ());
            var ward = crisis.ward(hub);

            int threat = (step % 7);
            int losses = (step % 5);
            ward.stage = Math.min(5, (step / 40 + idx) % 6);
            ward.score = Math.clamp(ward.score + (threat >= 3 ? 2 : -1), 0, 200);
            ward.infra.assess(ward.stage, threat, losses, 10, (step % 6), (step % 4), 16,
                    threat >= 4, losses >= 3, (step % 5), (step % 3));
            int bonus = ward.infra.crisisBonus(ward.stage, threat, losses);
            assertTrue(bonus >= 0 && bonus <= 10, "infra bonus out of bounds at tick " + tick);
            assertTrue(ward.infra.medicalLoad() >= 0 && ward.infra.medicalLoad() <= 100);
            assertTrue(ward.infra.utilityStrain() >= 0 && ward.infra.utilityStrain() <= 100);
            assertTrue(ward.infra.trafficCongestion() >= 0 && ward.infra.trafficCongestion() <= 100);
            assertTrue(ward.infra.socialPanic() >= 0 && ward.infra.socialPanic() <= 100);

            var strat = TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                    idx % 2 == 0, 8, (step % 9), (step % 3 == 0 ? 0 : 120), 10,
                    (step % 4 == 0 ? 0 : 6), (step % 4 == 0 ? 150 : 0),
                    losses, threat, step % 5 == 0, step % 6 == 0, d.role()));
            armyFronts[idx].strategy = TheaterStrategyPlanner.normalizePriority(strat.priority().name());
            armyFronts[idx].supplyState = TheaterStrategyPlanner.normalizeSupply(strat.supply().name());
            assertTrue(armyFronts[idx].strategy.length() <= 24);
            assertTrue(armyFronts[idx].supplyState.length() <= 24);

            // Officer combat log & periodic KIA/replacement turnover
            army.career.record(officers[idx], tick, OfficerCareerLedger.Kind.BATTLE, 3, armyFronts[idx].leaf, hub, null, "contact:" + threat);
            if (step % 180 == idx) {
                UUID fallen = officers[idx];
                army.career.record(fallen, tick, OfficerCareerLedger.Kind.KIA, 3, armyFronts[idx].leaf, hub, null, "");
                army.lostOfficer(fallen);
                UUID replacement = UUID.nameUUIDFromBytes(("soak-repl-" + idx + "-" + tick).getBytes());
                if (army.appoint(armyFronts[idx].leaf, TheaterArmy.Grade.BATTALION, replacement)) {
                    army.career.record(replacement, tick, OfficerCareerLedger.Kind.APPOINTED, 3, armyFronts[idx].leaf, hub, fallen, "");
                    army.career.record(fallen, tick, OfficerCareerLedger.Kind.REPLACED, 3, armyFronts[idx].leaf, hub, replacement, "");
                    officers[idx] = replacement;
                }
            }

            // Delegated host garrison breach-throttling & core growth-reserve floor check
            int surplus = SwarmDelegation.availableCoreSurplus(20 + (step % 60), 20, 12);
            assertTrue(surplus >= 0 && surplus <= 5);
            if (SwarmDelegation.shouldAlertBreach(threat >= 5 ? 0.35F : 0.90F, threat >= 5 ? 2 : 6, 6,
                    threat >= 5, tick, lastBreachAt[idx])) {
                lastBreachAt[idx] = tick;
                breachAlertsFired++;
            }

            // Engineer dynamic road-axis & stake planning sanity
            if (step % 60 == 0) {
                var roadPlan = DynamicBarricadePlanner.planForRoad(hub, (idx & 1) == 0 ? Direction.Axis.X : Direction.Axis.Z);
                assertEquals(10, roadPlan.size());
                var stakePlan = DynamicBarricadePlanner.planStakeLine(hub, hub.offset(8, 0, 0));
                assertFalse(stakePlan.isEmpty());
            }

            // Every 10 simulated minutes (12,000 ticks), exercise full NBT save + reload + conservation verification
            if (tick % 12_000L == 0) {
                SpatialLedgerMigrator.refreshCrisis(crisis);
                SpatialLedgerMigrator.refreshCampaign(campaign);

                var savedCrisis = crisis.save(new CompoundTag(), null);
                var reloadedCrisis = CrisisDistrict.load(savedCrisis, null);
                assertFalse(reloadedCrisis.isDirty(), "v2 crisis save must reload cleanly without re-dirtying at tick " + tick);
                assertEquals(SpatialLedgerMigrator.SCHEMA_VERSION, reloadedCrisis.spatialLedger().schemaVersion());

                var savedCampaign = campaign.save(new CompoundTag(), null);
                var reloadedCampaign = MilitaryCampaignData.load(savedCampaign, null);
                assertFalse(reloadedCampaign.isDirty(), "v2 campaign save must reload cleanly without re-dirtying at tick " + tick);
                assertEquals(10_000_000L, reloadedCampaign.spatialLedger().totalPopulation(),
                        "10M household conservation must hold exactly at tick " + tick);

                var hh = savedCampaign.getCompound("cityHouseholds");
                int hhSum = hh.getAllKeys().stream().mapToInt(k -> Arrays.stream(hh.getIntArray(k)).sum()).sum();
                assertEquals(10_000_000, hhSum, "legacy cityHouseholds int[] sum must remain 10,000,000 at tick " + tick);

                var reloadedArmy = reloadedCampaign.theaters.get(false);
                assertNotNull(reloadedArmy);
                assertEquals(reloadedArmy.establishment, reloadedArmy.living() + reloadedArmy.fallen,
                        "TheaterArmy establishment conservation must hold at tick " + tick);
                assertTrue(reloadedArmy.career.officerCount() <= OfficerCareerLedger.MAX_OFFICERS,
                        "OfficerCareerLedger must remain strictly bounded over 60 minutes");
                assertTrue(reloadedArmy.career.history(officers[idx]).size() <= OfficerCareerLedger.MAX_ENTRIES,
                        "Per-officer career history must remain strictly bounded");
            }
        }

        assertTrue(breachAlertsFired > 0 && breachAlertsFired <= 12 * 180,
                "breach alerts must fire when pressured yet stay strictly throttled: " + breachAlertsFired);
    }
}
