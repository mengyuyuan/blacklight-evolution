package com.codex.blacklight.disguise;

import com.codex.blacklight.apex.ApexMorphLimits;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MorphAuditFixesTest {
    @Test
    void targetMorphHealthAlignsWithCombatScaleUnitsAndStageCaps() {
        // Unscaled vanilla zombie (20 HP) -> 5x Blacklight units = 100 HP (Stage 1 cap = 1000)
        assertEquals(100.0F, MorphBodyManager.computeTargetMorphHealth(20.0F, 1.0F, 5.0F, 1000.0F), 0.01F);
        // Unscaled vanilla chicken (4 HP) -> 5x floor = 50 HP (10 real HP)
        assertEquals(50.0F, MorphBodyManager.computeTargetMorphHealth(4.0F, 1.0F, 5.0F, 1000.0F), 0.01F);
        // Unscaled vanilla warden (500 HP) -> 2500 HP at 5x, capped to 1000 at Stage 1 and full 2500 at Stage 2
        assertEquals(1000.0F, MorphBodyManager.computeTargetMorphHealth(500.0F, 1.0F, 5.0F, 1000.0F), 0.01F);
        assertEquals(2500.0F, MorphBodyManager.computeTargetMorphHealth(500.0F, 1.0F, 5.0F, 5000.0F), 0.01F);
        // Already 5x-scaled Blacklight Hunter (2500 HP) keeps 2500 HP when Stage 2 allows it
        assertEquals(2500.0F, MorphBodyManager.computeTargetMorphHealth(2500.0F, 5.0F, 5.0F, 5000.0F), 0.01F);
        // Unscaled player (1x) preserves vanilla 1x values
        assertEquals(20.0F, MorphBodyManager.computeTargetMorphHealth(20.0F, 1.0F, 1.0F, 1000.0F), 0.01F);
    }

    @Test
    void restoredHumanHealthBlocksSmallMorphHealingExploit() {
        // Human 2500 / 5000 (50%) -> Zombie 50 / 100 (50%) -> heals +20 in Zombie to 70 / 100
        // Restores at most 2520 (not 3500)
        float healedSmall = MorphBodyManager.computeRestoredHumanHealth(5000.0F, 5000.0F, 2500.0F, 100.0F, 50.0F, 70.0F);
        assertEquals(2520.0F, healedSmall, 0.01F);

        // Taking damage in Zombie (50 -> 25) restores proportional 25% of human max (1250)
        float damagedSmall = MorphBodyManager.computeRestoredHumanHealth(5000.0F, 5000.0F, 2500.0F, 100.0F, 50.0F, 25.0F);
        assertEquals(1250.0F, damagedSmall, 0.01F);

        // Boss morph (>= humanMax) preserves health fraction normally
        float bossRestored = MorphBodyManager.computeRestoredHumanHealth(1000.0F, 1000.0F, 500.0F, 5000.0F, 2500.0F, 4000.0F);
        assertEquals(800.0F, bossRestored, 0.01F);
    }

    @Test
    void serverChargeValidationRejectsNonChargeSlotsAndInstantSpam() {
        assertEquals(0.0F, MorphSkillExecutor.validateCharge(1.0F, false, Long.MAX_VALUE), 1e-4F);
        assertEquals(0.0F, MorphSkillExecutor.validateCharge(Float.NaN, true, 100L), 1e-4F);
        assertEquals(0.0F, MorphSkillExecutor.validateCharge(Float.POSITIVE_INFINITY, true, 100L), 1e-4F);
        assertEquals(1.0F, MorphSkillExecutor.validateCharge(1.0F, true, Long.MAX_VALUE), 1e-4F);
        assertEquals(0.0F, MorphSkillExecutor.validateCharge(1.0F, true, 2L), 1e-4F);
        assertEquals(0.5F, MorphSkillExecutor.validateCharge(1.0F, true, 9L), 1e-4F);
        assertEquals(1.0F, MorphSkillExecutor.validateCharge(1.0F, true, 16L), 1e-4F);
    }

    @Test
    void apexMorphLimitsEnforceStageSlotsAndRequiredStages() {
        assertEquals(2, ApexMorphLimits.forStage(0, false).maxSkillSlots());
        assertEquals(2, ApexMorphLimits.forStage(1, true).maxSkillSlots());
        assertEquals(3, ApexMorphLimits.forStage(2, true).maxSkillSlots());
        assertEquals(4, ApexMorphLimits.forStage(3, true).maxSkillSlots());
        assertEquals(5, ApexMorphLimits.forStage(4, true).maxSkillSlots());
        assertEquals(6, ApexMorphLimits.forStage(5, true).maxSkillSlots());

        assertEquals(1, ApexMorphLimits.requiredStageForSlot(0));
        assertEquals(1, ApexMorphLimits.requiredStageForSlot(1));
        assertEquals(2, ApexMorphLimits.requiredStageForSlot(2));
        assertEquals(3, ApexMorphLimits.requiredStageForSlot(3));
        assertEquals(4, ApexMorphLimits.requiredStageForSlot(4));
        assertEquals(5, ApexMorphLimits.requiredStageForSlot(5));
    }

    @Test
    void keyPoolValidatesGlfwAndMouseBoundsAndUnwrapsHostType() {
        assertTrue(MorphKeyPool.isValidBind(0));
        assertTrue(MorphKeyPool.isValidBind(82)); // R
        assertTrue(MorphKeyPool.isValidBind(MorphKeyPool.MOUSE_LEFT));
        assertTrue(MorphKeyPool.isValidBind(MorphKeyPool.encodeMouseButton(7)));
        assertFalse(MorphKeyPool.isValidBind(Integer.MIN_VALUE));
        assertFalse(MorphKeyPool.isValidBind(Integer.MAX_VALUE));
        assertFalse(MorphKeyPool.isValidBind(-99));
        assertFalse(MorphKeyPool.isValidBind(-200));
        assertFalse(MorphKeyPool.isValidBind(1));
        assertFalse(MorphKeyPool.isValidBind(88)); // X
        assertEquals(-1, MorphKeyPool.decodeMouseButton(Integer.MIN_VALUE));

        CompoundTag host = new CompoundTag();
        host.putString("Type", "minecraft:ender_dragon");
        CompoundTag app = new CompoundTag();
        app.put("BlacklightHost", host);
        DisguiseIdentity infectedDragon = new DisguiseIdentity("blacklight:infected_host", "blacklight", app);
        assertEquals("minecraft:ender_dragon", MorphBodyManager.resolvedSpeciesType(infectedDragon));
    }

    @Test
    void ownedAttackBlockingAllowsHostileTargetsWhileBlockingSelfAndAllies() {
        UUID caster = UUID.randomUUID();
        UUID enemy = UUID.randomUUID();
        UUID allyOwner = UUID.randomUUID();

        // Hostile Blacklight / vanilla / external foes are NOT blocked
        assertFalse(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, null, null, false, false, true));
        assertFalse(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, allyOwner, null, false, true, true));

        // Self, morph body/anchor, owned minion, tameable, allied, PvP-protected player ARE blocked
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, caster, false, null, null, false, true, true));
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, true, null, null, false, false, true));
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, caster, null, false, false, true));
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, null, caster, false, false, true));
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, null, null, true, false, true));
        assertTrue(MorphBodyManager.shouldBlockOwnedAttack(
                caster, enemy, false, null, null, false, true, false));
    }

    @Test
    void healthSnapshotRescalingPreventsMidMorphSwitchHealingExploit() {
        // Human 500/2000 (25%) -> 50 HP form (12.5 HP initial) -> switch to 500 HP form (125 HP without healing)
        float[] snap = new float[]{2000.0F, 500.0F, 50.0F, 12.5F};
        MorphBodyManager.rescaleHealthSnapshot(snap, 50.0F, 500.0F);
        assertEquals(500.0F, snap[2], 0.01F);
        assertEquals(125.0F, snap[3], 0.01F);
        float restored = MorphBodyManager.computeRestoredHumanHealth(2000.0F, snap[0], snap[1], 500.0F, snap[3], 125.0F);
        assertEquals(500.0F, restored, 0.01F);
    }

    @Test
    void duplicateMergePreservesHealthScaleCouplingWithoutForcingNativeInfected() {
        CompoundTag infApp = new CompoundTag();
        infApp.putFloat("BlacklightCapturedUnits", 5.0F);
        MorphStatsSnapshot infectedStats = new MorphStatsSnapshot(
                100.0F, 3.0F, 2.0F, 0.0F, 0.23F, 0.0F, 0.0F, 0.6F, 1.95F, 1.74F, true, true);
        DisguiseIdentity infectedZombie = new DisguiseIdentity(
                "minecraft:zombie", "undead", infApp, new MorphProfile(infectedStats, List.of(), false));

        CompoundTag swordApp = new CompoundTag();
        swordApp.putFloat("BlacklightCapturedUnits", 1.0F);
        MorphStatsSnapshot swordStats = new MorphStatsSnapshot(
                20.0F, 6.0F, 2.0F, 0.0F, 0.23F, 0.0F, 0.0F, 0.6F, 1.95F, 1.74F, false, true);
        DisguiseIdentity swordZombie = new DisguiseIdentity(
                "minecraft:zombie", "undead", swordApp, new MorphProfile(swordStats, List.of(), false));

        DisguiseIdentity merged = DisguiseLibrary.mergeDuplicate(infectedZombie, swordZombie);
        assertFalse(merged.profile().stats().nativeInfected());
        assertEquals(20.0F, merged.profile().stats().maxHealth(), 0.01F);
        assertEquals(1.0F, merged.appearance().getFloat("BlacklightCapturedUnits"), 0.01F);
    }

    @Test
    void perSlotTriggerTicksPreventCrossSlotChargeReset() {
        long[] ticks = MorphSkillExecutor.newTickArray();
        ticks[0] = 80L;
        // Casting slot 2 at tick 95 must NOT clobber slot 0's charge ramp up to tick 100
        ticks[2] = 95L;
        long slot0Elapsed = MorphSkillExecutor.elapsedChargeTicks(ticks, 0, 100L);
        long slot2Elapsed = MorphSkillExecutor.elapsedChargeTicks(ticks, 2, 96L);
        assertEquals(1.0F, MorphSkillExecutor.validateCharge(1.0F, true, slot0Elapsed), 1e-4F);
        assertEquals(0.0F, MorphSkillExecutor.validateCharge(1.0F, true, slot2Elapsed), 1e-4F);
    }

    @Test
    void captureFastPathUsesNormalizedHealthAndAttackDamage() {
        CompoundTag infApp = new CompoundTag();
        infApp.putFloat("BlacklightCapturedUnits", 5.0F);
        DisguiseIdentity infectedZombie = new DisguiseIdentity(
                "minecraft:zombie",
                "undead",
                infApp,
                new MorphProfile(new MorphStatsSnapshot(
                        100.0F, 3.0F, 2.0F, 0.0F, 0.23F, 0.0F, 0.0F, 0.6F, 1.95F, 1.74F, true, true),
                        List.of(new CapturedSkill("preset:ravager_roar", "Roar", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "")),
                        false));

        CompoundTag plainApp = new CompoundTag();
        plainApp.putFloat("BlacklightCapturedUnits", 1.0F);
        DisguiseIdentity plainZombie = new DisguiseIdentity(
                "minecraft:zombie",
                "undead",
                plainApp,
                new MorphProfile(new MorphStatsSnapshot(
                        20.0F, 3.0F, 2.0F, 0.0F, 0.23F, 0.0F, 0.0F, 0.6F, 1.95F, 1.74F, false, true),
                        List.of(new CapturedSkill("preset:ravager_roar", "Roar", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "")),
                        false));

        DisguiseIdentity strongPlainZombie = new DisguiseIdentity(
                "minecraft:zombie",
                "undead",
                plainApp,
                new MorphProfile(new MorphStatsSnapshot(
                        20.0F, 6.0F, 2.0F, 0.0F, 0.23F, 0.0F, 0.0F, 0.6F, 1.95F, 1.74F, false, true),
                        List.of(new CapturedSkill("preset:ravager_roar", "Roar", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "")),
                        false));

        assertFalse(DisguiseIdentity.shouldSkipRedundantCapture(infectedZombie, true, 60.0F, 1.0F, 3.0F, false));
        assertFalse(DisguiseIdentity.shouldSkipRedundantCapture(infectedZombie, true, 20.0F, 1.0F, 6.0F, false));
        assertFalse(DisguiseIdentity.shouldSkipRedundantCapture(plainZombie, true, 100.0F, 5.0F, 3.0F, true));
        assertTrue(DisguiseIdentity.shouldSkipRedundantCapture(strongPlainZombie, true, 20.0F, 1.0F, 3.0F, false));
    }
}
