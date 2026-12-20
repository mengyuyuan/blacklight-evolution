package com.codex.blacklight.infection;

import com.codex.blacklight.network.OutbreakTuningPayloads;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class OutbreakTuningTest {
    @Test
    void olderOpacAttemptsCanBeConfirmedOnceWithoutResettingProgress(){
        var legacy=new net.minecraft.nbt.CompoundTag();
        legacy.putBoolean("active",true);
        legacy.putLong("started",454L);
        legacy.putInt("spawnRatePercent",330);
        var seeded=new net.minecraft.nbt.ListTag();
        String overworld="minecraft:overworld",other="minecraft:the_nether";
        seeded.add(net.minecraft.nbt.StringTag.valueOf(overworld));
        seeded.add(net.minecraft.nbt.StringTag.valueOf(other));
        legacy.put("seeded",seeded);
        var data=OutbreakData.load(legacy,null);
        assertTrue(data.seeded(overworld));
        assertTrue(data.unconfirmed(overworld));
        assertFalse(data.unconfirmed("minecraft:the_end"));
        data.markSeeded(overworld);
        assertTrue(data.isDirty());
        var saved=data.save(new net.minecraft.nbt.CompoundTag(),null);
        var reloaded=OutbreakData.load(saved,null);
        assertTrue(reloaded.seeded(overworld));
        assertFalse(reloaded.unconfirmed(overworld));
        assertTrue(reloaded.unconfirmed(other));
        assertEquals(330,reloaded.spawnRatePercent());
        assertEquals(546L,reloaded.elapsed(1000L));
        reloaded.markSeeded(other);
        assertFalse(OutbreakData.load(reloaded.save(new net.minecraft.nbt.CompoundTag(),null),null).unconfirmed(other));
    }
    @Test
    void outbreakDataDefaultsClampAndPreserveLegacySaves() {
        var fresh = new OutbreakData();
        assertEquals(100, fresh.spawnRatePercent());
        assertEquals(100, fresh.infectionChancePercent());
        assertEquals(100, fresh.infectionSpeedPercent());
        assertEquals(1.0D, fresh.spawnRateMultiplier(), 1e-6);

        assertTrue(fresh.setTuning(-50, 250, 999));
        assertEquals(0, fresh.spawnRatePercent());
        assertEquals(250, fresh.infectionChancePercent());
        assertEquals(500, fresh.infectionSpeedPercent());
        assertFalse(fresh.setTuning(0, 250, 500));

        CompoundTag saved = fresh.save(new CompoundTag(), null);
        var reloaded = OutbreakData.load(saved, null);
        assertEquals(0, reloaded.spawnRatePercent());
        assertEquals(250, reloaded.infectionChancePercent());
        assertEquals(500, reloaded.infectionSpeedPercent());

        var legacyTag = new CompoundTag();
        legacyTag.putBoolean("active", true);
        legacyTag.putLong("started", 1200L);
        var legacy = OutbreakData.load(legacyTag, null);
        assertEquals(100, legacy.spawnRatePercent());
        assertEquals(100, legacy.infectionChancePercent());
        assertEquals(100, legacy.infectionSpeedPercent());
    }

    @Test
    void scalingMathHandlesZeroThroughFiveXCleanly() {
        assertEquals(0, OutbreakData.scaleCap(18, 0.0D));
        assertEquals(9, OutbreakData.scaleCap(18, 0.5D));
        assertEquals(18, OutbreakData.scaleCap(18, 1.0D));
        assertEquals(90, OutbreakData.scaleCap(18, 5.0D));

        assertEquals(Integer.MAX_VALUE, OutbreakData.scaleInterval(120, 0.0D));
        assertEquals(240, OutbreakData.scaleInterval(120, 0.5D));
        assertEquals(120, OutbreakData.scaleInterval(120, 1.0D));
        assertEquals(24, OutbreakData.scaleInterval(120, 5.0D));
        assertEquals(20, OutbreakData.scaleInterval(40, 5.0D));

        assertEquals(0.0D, OutbreakData.scaleChance(0.25D, 0.0D), 1e-6);
        assertEquals(0.125D, OutbreakData.scaleChance(0.25D, 0.5D), 1e-6);
        assertEquals(1.0D, OutbreakData.scaleChance(0.25D, 5.0D), 1e-6);

        assertEquals(0, OutbreakData.scalePercentChance(30, 0.0D));
        assertEquals(15, OutbreakData.scalePercentChance(30, 0.5D));
        assertEquals(100, OutbreakData.scalePercentChance(30, 5.0D));

        assertTrue(OutbreakTuningPayloads.valid(0, 100, 500));
        assertFalse(OutbreakTuningPayloads.valid(-1, 100, 100));
        assertFalse(OutbreakTuningPayloads.valid(100, 501, 100));
    }

    @Test
    void corruptedNbtDefaultsToSafeRatesAndClientStateResetsOnClear() {
        CompoundTag badTag = new CompoundTag();
        badTag.putString("spawnRatePercent", "corrupted");
        badTag.putString("infectionChancePercent", "nan");
        badTag.putInt("infectionSpeedPercent", 220);
        var loaded = OutbreakData.load(badTag, null);
        assertEquals(OutbreakData.DEFAULT_RATE_PERCENT, loaded.spawnRatePercent());
        assertEquals(OutbreakData.DEFAULT_RATE_PERCENT, loaded.infectionChancePercent());
        assertEquals(220, loaded.infectionSpeedPercent());

        com.codex.blacklight.client.ClientOutbreakTuning.accept(300, 0, 450);
        assertEquals(300, com.codex.blacklight.client.ClientOutbreakTuning.spawnRatePercent());
        com.codex.blacklight.client.ClientOutbreakTuning.clearClientState();
        assertEquals(100, com.codex.blacklight.client.ClientOutbreakTuning.spawnRatePercent());
        assertEquals(100, com.codex.blacklight.client.ClientOutbreakTuning.infectionChancePercent());
        assertEquals(100, com.codex.blacklight.client.ClientOutbreakTuning.infectionSpeedPercent());
    }
}
