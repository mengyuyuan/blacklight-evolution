package com.codex.blacklight.city;

import java.util.Arrays;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SpatialLedgerMigrationTest {
    @Test
    void futianSpatialKeyCoversAllDistrictsOffMapCoordsAndConservesHamiltonSplit() {
        for (var d : FutianDistricts.all()) {
            var k = FutianSpatialKey.fromBlock(new BlockPos(d.hubX(), 64, d.hubZ()), 128);
            assertEquals(d.id(), k.districtId());
            assertEquals(d, k.district());
            assertEquals(k, FutianSpatialKey.load(k.save()));
        }
        assertEquals(FutianSpatialKey.OUTSIDE_FUTIAN,
                FutianSpatialKey.fromBlock(new BlockPos(1900, 64, 900), 256).districtId());
        assertEquals(FutianSpatialKey.OUTSIDE_FUTIAN,
                FutianSpatialKey.fromBlock(new BlockPos(-512, 64, -512), 256).districtId());
        assertEquals(FutianSpatialKey.OUTSIDE_FUTIAN,
                FutianSpatialKey.fromCell(-2, -2, 256).districtId());

        long[] split = FutianSpatialKey.allocateByDistrict(1_000_003L, 2, 3, 256);
        assertEquals(1_000_003L, Arrays.stream(split).sum());
        long[] outsideSplit = FutianSpatialKey.allocateByDistrict(777L, 10, 10, 256);
        assertEquals(777L, outsideSplit[FutianSpatialKey.OUTSIDE_FUTIAN]);
        assertEquals(777L, Arrays.stream(outsideSplit).sum());
    }

    @Test
    void cleanInstallEmptySavedDataStaysUndirtiedAtSchemaV2() {
        var empty = new CompoundTag();
        var crisis = CrisisDistrict.load(empty, null);
        assertFalse(crisis.isDirty(), "Clean CrisisDistrict must not dirty on empty load");
        assertNull(crisis.spatialLedger().audit());

        var campaign = MilitaryCampaignData.load(empty, null);
        assertFalse(campaign.isDirty(), "Clean MilitaryCampaignData must not dirty on empty load");
        assertNull(campaign.spatialLedger().audit());

        var eco = CityEcologyData.load(empty, null);
        assertFalse(eco.isDirty(), "Clean CityEcologyData must not dirty on empty load");
        assertNull(eco.spatialLedger().audit());
    }

    @Test
    void legacyCrisisDistrictMigratesLosslesslyOnceAndReloadsIdempotently() {
        var original = new CrisisDistrict();
        var civic = original.ward(new BlockPos(670, 64, 820));
        civic.stage = 3;
        civic.score = 48;
        var offMap = original.ward(new BlockPos(1900, 64, 100));
        offMap.stage = 1;
        offMap.score = 12;

        // Strip schemaVersion=2 tags to simulate an exact legacy .33/.34 disk save.
        var legacyTag = original.save(new CompoundTag(), null);
        legacyTag.remove(SpatialLedgerMigrator.VERSION_TAG);
        legacyTag.remove(SpatialLedgerMigrator.LEDGER_TAG);

        var migrated = CrisisDistrict.load(legacyTag, null);
        assertTrue(migrated.isDirty(), "Legacy non-empty save must mark dirty once for upgrade");
        var audit = migrated.spatialLedger().audit();
        assertNotNull(audit);
        assertTrue(audit.migrated());
        assertEquals(2, audit.targetVersion());
        assertEquals(2, audit.sourceCount());
        assertEquals(2, audit.migratedCount());
        assertTrue(audit.conservationOk());
        assertEquals(audit.preFingerprint(), audit.postFingerprint());
        assertEquals(1, audit.districtCounts()[FutianSpatialKey.OUTSIDE_FUTIAN]);

        var upgradedTag = migrated.save(new CompoundTag(), null);
        assertEquals(SpatialLedgerMigrator.SCHEMA_VERSION, upgradedTag.getInt(SpatialLedgerMigrator.VERSION_TAG));

        var reopened = CrisisDistrict.load(upgradedTag, null);
        assertFalse(reopened.isDirty(), "Already-migrated v2 save must reload cleanly without re-dirtying");
        assertNotNull(reopened.spatialLedger().audit());
        assertEquals(audit.postFingerprint(), reopened.spatialLedger().audit().postFingerprint());
        assertEquals(3, reopened.known(new BlockPos(670, 64, 820)).stage);
        assertEquals(1, reopened.known(new BlockPos(1900, 64, 100)).stage);
    }

    @Test
    void legacyMilitaryCampaignWithTenMillionHouseholdsMigratesWithExactConservation() {
        var data = new MilitaryCampaignData();
        assertTrue(data.households.start(10_000_000));
        var tInside = new DistrictTerritory(UUID.randomUUID());
        tInside.anchor = new BlockPos(670, 64, 820);
        tInside.occupied = true;
        data.territories.put(DistrictTerritory.cell(tInside.anchor), tInside);
        var tOutside = new DistrictTerritory(UUID.randomUUID());
        tOutside.anchor = new BlockPos(1900, 64, 2100);
        tOutside.occupied = false;
        data.territories.put(DistrictTerritory.cell(tOutside.anchor), tOutside);

        var legacyTag = data.save(new CompoundTag(), null);
        legacyTag.remove(SpatialLedgerMigrator.VERSION_TAG);
        legacyTag.remove(SpatialLedgerMigrator.LEDGER_TAG);
        // Corrupt/foreign non-numeric int[5] key inside cityHouseholds must never crash migration or load.
        legacyTag.getCompound("cityHouseholds").putIntArray("not_a_chunk_key", new int[]{1, 2, 3, 4, 5});

        var migrated = MilitaryCampaignData.load(legacyTag, null);
        assertTrue(migrated.isDirty());
        var audit = migrated.spatialLedger().audit();
        assertNotNull(audit);
        assertTrue(audit.migrated());
        assertTrue(audit.conservationOk());
        assertEquals(audit.preFingerprint(), audit.postFingerprint());
        assertEquals(10_000_000L, migrated.spatialLedger().totalPopulation());

        var v2Tag = migrated.save(new CompoundTag(), null);
        // Verify legacy CityHouseholds top-level int[] conservation invariant expected by TheaterArmyTest
        var hh = v2Tag.getCompound("cityHouseholds");
        int hhSum = hh.getAllKeys().stream().mapToInt(k -> Arrays.stream(hh.getIntArray(k)).sum()).sum();
        assertEquals(10_000_000, hhSum);

        var reopened = MilitaryCampaignData.load(v2Tag, null);
        assertFalse(reopened.isDirty());
        assertEquals(10_000_000L, reopened.spatialLedger().totalPopulation());
    }

    @Test
    void legacyCityEcologyMigratesFutianAndNonFutianCitiesWithoutCrossContamination() {
        var eco = new CityEcologyData();
        var futian = CityEcologyData.key("shenzhen", 670, 820);
        var la = CityEcologyData.key("los_angeles", 670, 820);
        var neg = CityEcologyData.key("shenzhen", -300, -300);
        eco.advance(futian, 10L, 400);
        eco.advance(la, 10L, 200);
        eco.advance(neg, 10L, 100);

        var legacyTag = eco.save(new CompoundTag(), null);
        legacyTag.remove(SpatialLedgerMigrator.VERSION_TAG);
        legacyTag.remove(SpatialLedgerMigrator.LEDGER_TAG);

        var migrated = CityEcologyData.load(legacyTag, null);
        assertTrue(migrated.isDirty());
        var audit = migrated.spatialLedger().audit();
        assertNotNull(audit);
        assertTrue(audit.migrated());
        assertTrue(audit.conservationOk());
        assertEquals(3, audit.migratedCount());
        assertTrue(migrated.spatialLedger().entries().get("eco:shenzhen:2:3").districtId() > 0);
        assertEquals(FutianSpatialKey.OUTSIDE_FUTIAN,
                migrated.spatialLedger().entries().get("eco:los_angeles:2:3").districtId());
        assertEquals(FutianSpatialKey.OUTSIDE_FUTIAN,
                migrated.spatialLedger().entries().get("eco:shenzhen:-2:-2").districtId());

        var v2Tag = migrated.save(new CompoundTag(), null);
        var reopened = CityEcologyData.load(v2Tag, null);
        assertFalse(reopened.isDirty());
        assertEquals(400L, reopened.get(futian).exposure());
        assertEquals(200L, reopened.get(la).exposure());
        assertEquals(100L, reopened.get(neg).exposure());
    }
}
