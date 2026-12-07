package com.codex.blacklight.disguise;

import com.codex.blacklight.client.screen.DisguiseLibraryScreen;
import com.codex.blacklight.client.screen.MorphWheelScreen;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MorphSkillAndWheelTest {
    @Test
    void wheelSectorSelectionMatchesVisualLayoutAndDeadzone() {
        assertEquals(-1, MorphWheelScreen.sectorForOffset(0.0D, 0.0D, 35.0F));
        assertEquals(-1, MorphWheelScreen.sectorForOffset(10.0D, -15.0D, 35.0F));
        assertEquals(-1, MorphWheelScreen.sectorForOffset(Double.NaN, 50.0D, 35.0F));
        assertEquals(-1, MorphWheelScreen.sectorForOffset(Double.POSITIVE_INFINITY, 0.0D, 35.0F));

        assertEquals(0, MorphWheelScreen.sectorForOffset(0.0D, -60.0D, 35.0F));
        assertEquals(1, MorphWheelScreen.sectorForOffset(52.0D, 30.0D, 35.0F));
        assertEquals(2, MorphWheelScreen.sectorForOffset(-52.0D, 30.0D, 35.0F));
    }

    @Test
    void moddedSpeciesInheritCohesiveArchetypePresets() {
        assertHasPreset("preset:creeper_blast",
                MorphSkillExtractor.archetypePresetsFor("phayriosisreborn:converted_creeper", false, false, false, ""));
        assertHasPreset("preset:mod_acid_spit",
                MorphSkillExtractor.archetypePresetsFor("phayriosisreborn:primal_spitter", false, false, false, ""));
        assertHasPreset("preset:mod_sonic_shriek",
                MorphSkillExtractor.archetypePresetsFor("sculkhorde:sculk_shrieker", false, false, false, ""));
        assertHasPreset("preset:mod_colossus_slam",
                MorphSkillExtractor.archetypePresetsFor("naturalist:mammoth", false, false, false, ""));
        assertHasPreset("preset:mod_spine_volley",
                MorphSkillExtractor.archetypePresetsFor("born_in_chaos_v1:skeleton_thrasher", false, false, false, ""));
        assertHasPreset("preset:beast_pounce",
                MorphSkillExtractor.archetypePresetsFor("spore:leaper", false, false, false, ""));
        assertHasPreset("preset:spider_web_leap",
                MorphSkillExtractor.archetypePresetsFor("custommod:giant_arachnid", false, true, false, ""));
    }

    @Test
    void plainMeleeGoalsFilteredAndLegacySkillsMarkedForUpgrade() {
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "net.minecraft.world.entity.ai.goal.MeleeAttackGoal", "MeleeAttackGoal"));
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "net.mcreator.phayriosisreborn.entity.ConvertedCreeperEntity$2", "MeleeAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.Harbinger.Spore.Sentities.AI.AOEMeleeAttackGoal", "AOEMeleeAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.example.LeapAttackGoal", "LeapAttackGoal"));

        CapturedSkill legacy = new CapturedSkill("goal:MeleeAttackGoal#0", "Melee Attack",
                CapturedSkill.SkillKind.AI_GOAL, 60, 0, "net.mcreator.phayriosisreborn.entity.ConvertedCreeperEntity$2");
        assertTrue(MorphSkillExtractor.isLegacyPlainMeleeSkill(legacy));

        CapturedSkill realSkill = new CapturedSkill("goal:RangedAcidAttackGoal#0", "Ranged Acid Attack",
                CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.sculkhorde.RangedAcidAttackGoal");
        assertFalse(MorphSkillExtractor.isLegacyPlainMeleeSkill(realSkill));
    }

    @Test
    void deduplicatesOverlappingFamiliesLabelsIdsAndCompositeGoals() {
        List<CapturedSkill> creeperDupes = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("preset:creeper_blast", "黑光可控爆破", CapturedSkill.SkillKind.PRESET_BOSS, 80, 0, "creeper_blast"),
                new CapturedSkill("goal:SwellGoal#0", "Swell", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "net.minecraft.world.entity.ai.goal.SwellGoal"),
                new CapturedSkill("trait:explode", "震爆冲击", CapturedSkill.SkillKind.SPECIES_TRAIT, 160, 0, "explode"),
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget")
        ));
        assertEquals(2, creeperDupes.size());
        assertEquals("preset:creeper_blast", creeperDupes.get(0).skillId());
        assertEquals("native_melee", creeperDupes.get(1).skillId());

        List<CapturedSkill> spitterDupes = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("ranged_mob", "远程投射", CapturedSkill.SkillKind.RANGED_MOB, 20, 0, "performRangedAttack"),
                new CapturedSkill("goal:RangedAttackGoal#0", "Ranged Attack", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "net.mcreator.entity.Skeleton$RangedAttackGoal"),
                new CapturedSkill("trait:arrow", "骨箭齐射", CapturedSkill.SkillKind.SPECIES_TRAIT, 24, 0, "arrow"),
                new CapturedSkill("preset:mod_spine_volley", "骨刺齐射", CapturedSkill.SkillKind.PRESET_BOSS, 30, 0, "mod_spine_volley"),
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget")
        ));
        assertEquals(2, spitterDupes.size());

        List<CapturedSkill> evokerDupes = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("preset:evoker_fangs", "唤魔尖牙阵", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "evoker_fangs"),
                new CapturedSkill("preset:evoker_vex", "召唤恼鬼", CapturedSkill.SkillKind.PRESET_BOSS, 180, 0, "evoker_vex"),
                new CapturedSkill("spellcaster", "施法术式", CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "spellcaster"),
                new CapturedSkill("goal:EvokerAttackSpellGoal#0", "Evoker Attack Spell", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "EvokerAttackSpellGoal"),
                new CapturedSkill("goal:EvokerSummonSpellGoal#1", "Evoker Summon Spell", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "EvokerSummonSpellGoal")
        ));
        assertEquals(2, evokerDupes.size());
        assertEquals("preset:evoker_fangs", evokerDupes.get(0).skillId());
        assertEquals("preset:evoker_vex", evokerDupes.get(1).skillId());

        List<CapturedSkill> labelDupes = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("goal:RangedAcidAttackGoal", "Ranged Acid Attack", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "mod.RangedAcidAttackGoal"),
                new CapturedSkill("method:rangedAcidAttack", "Ranged Acid", CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "method:rangedAcidAttack")
        ));
        assertEquals(1, labelDupes.size());

        List<CapturedSkill> bossSixDistinct = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget"),
                new CapturedSkill("goal:AOEMeleeAttackGoal", "A O E Melee Attack", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.Sentities.AI.AOEMeleeAttackGoal"),
                new CapturedSkill("goal:RangedAcidAttackGoal", "Ranged Acid Attack", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.github.sculkhorde.RangedAcidAttackGoal"),
                new CapturedSkill("goal:ScatterShotRangedGoal", "Scatter Shot Ranged", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.Sentities.AI.CalamitiesAI.ScatterShotRangedGoal"),
                new CapturedSkill("goal:SporeBurstSupport", "Spore Burst Support", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.Sentities.AI.CalamitiesAI.SporeBurstSupport"),
                new CapturedSkill("goal:GazenWaterLeapGoal", "Gazen Water Leap", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.Sentities.AI.CalamitiesAI.GazenWaterLeapGoal")
        ));
        assertEquals(6, bossSixDistinct.size());
    }

    @Test
    void moddedPlainMeleeAndPassiveGoalsFilteredAndRefreshDetected() {
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "com.github.sculkhorde.CustomMeleeAttackGoal2", "CustomMeleeAttackGoal2"));
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "com.github.sculkhorde.SculkZombieAttackGoal", "SculkZombieAttackGoal"));
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "org.tdddd.epca.InfestedFox$InfestedFoxAttackGoal", "InfestedFoxAttackGoal"));

        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.Harbinger.Spore.Sentities.AI.LocHiv.FollowOthersGoal", "FollowOthersGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.Harbinger.Spore.Sentities.AI.LocHiv.LocalTargettingGoal", "LocalTargettingGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.github.sculkhorde.common.entity.goal.PathFindToRaidLocation", "PathFindToRaidLocation"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.github.sculkhorde.common.entity.goal.DespawnAfterTime", "DespawnAfterTime"));

        assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:SwellGoal#0", "Swell", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "net.minecraft.world.entity.ai.goal.SwellGoal")
        )));
        assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:FollowOthersGoal", "Follow Others", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.FollowOthersGoal")
        )));
        assertFalse(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget"),
                new CapturedSkill("goal:AOEMeleeAttackGoal", "AOE Melee", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.Harbinger.Spore.Sentities.AI.AOEMeleeAttackGoal")
        )));
    }

    @Test
    void expandGoalTreeUnwrapsCompositeGoalChildren() {
        net.minecraft.world.entity.ai.goal.Goal childA = new net.minecraft.world.entity.ai.goal.Goal() {
            @Override public boolean canUse() { return false; }
        };
        net.minecraft.world.entity.ai.goal.Goal childB = new net.minecraft.world.entity.ai.goal.Goal() {
            @Override public boolean canUse() { return false; }
        };
        net.minecraft.world.entity.ai.goal.Goal composite = new net.minecraft.world.entity.ai.goal.Goal() {
            final java.util.List<net.minecraft.world.entity.ai.goal.Goal> attacks = java.util.List.of(childA, childB);
            @Override public boolean canUse() { return false; }
        };
        List<net.minecraft.world.entity.ai.goal.Goal> expanded = MorphSkillExtractor.expandGoalTree(List.of(composite));
        assertEquals(2, expanded.size());
        assertSame(childA, expanded.get(0));
        assertSame(childB, expanded.get(1));
    }

    @Test
    void fqcnIsolationPlainMeleeExpansionAndKeybindUpgradeSafety() {
        List<CapturedSkill> outerClassSpillCheck = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("goal:SprayGoal", "Spray", CapturedSkill.SkillKind.AI_GOAL, 60, 0,
                        "com.asestefan.mutationcraft.entity.HazmatFlamethrowerEntity$SprayGoal"),
                new CapturedSkill("goal:SlamGoal", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, 0,
                        "com.asestefan.mutationcraft.entity.HazmatFlamethrowerEntity$SlamGoal")
        ));
        assertEquals(2, outerClassSpillCheck.size());
        assertEquals(MorphSkillExtractor.SkillFamily.AOE_SLAM, MorphSkillExtractor.classifyFamily(outerClassSpillCheck.get(1)));

        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null,
                "com.github.alexthe666.iceandfire.entity.FireZombieEntity$2", "MeleeAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.VenomAttackGoal", "VenomAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.ClawAttackGoal", "ClawAttackGoal"));

        assertFalse(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:AcidSpitGoal", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, 0,
                        "com.mod.RandomBoss$1")
        )));

        MorphProfile prev = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 87, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpitGoal#0", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, 82, "com.mod.AcidSpitGoal")
        ), false);
        MorphProfile next = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpitGoal", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.AcidSpitGoal"),
                new CapturedSkill("goal:SlamGoal", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, 82, "com.mod.SlamGoal")
        ), false);
        MorphProfile merged = next.mergePreservingPreferences(prev);
        assertEquals(MorphKeyPool.MOUSE_LEFT, merged.skills().get(0).boundKeyCode());
        assertEquals(82, merged.skills().get(1).boundKeyCode());
        assertTrue(merged.skills().get(2).boundKeyCode() != 0 && merged.skills().get(2).boundKeyCode() != 82);
    }

    @Test
    void mergePreservesSavedKeysTwoPassAndIsolatesAnonymousClassNames() {
        MorphProfile prevCollision = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("goal:AcidSpit#0", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_LEFT, "com.mod.AcidSpit"),
                new CapturedSkill("goal:Slam#1", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.Slam")
        ), false);
        MorphProfile nextCollision = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.AcidSpit"),
                new CapturedSkill("goal:Slam", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, 82, "com.mod.Slam")
        ), false);
        MorphProfile merged = nextCollision.mergePreservingPreferences(prevCollision);
        assertEquals(MorphKeyPool.MOUSE_LEFT, merged.skills().get(1).boundKeyCode());
        assertEquals(MorphKeyPool.MOUSE_RIGHT, merged.skills().get(2).boundKeyCode());
        assertTrue(merged.skills().get(0).boundKeyCode() != 0
                && merged.skills().get(0).boundKeyCode() != MorphKeyPool.MOUSE_LEFT
                && merged.skills().get(0).boundKeyCode() != MorphKeyPool.MOUSE_RIGHT);

        MorphProfile legacyNoMouse = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 82, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, 70, "com.mod.AcidSpit")
        ), false);
        MorphProfile restored = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.AcidSpit")
        ), false).mergePreservingPreferences(legacyNoMouse);
        assertEquals(MorphKeyPool.MOUSE_LEFT, restored.skills().get(0).boundKeyCode());
        assertEquals(70, restored.skills().get(1).boundKeyCode());

        List<CapturedSkill> anon = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("goal:SlamGoal", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.HazmatFlamethrowerEntity$1"),
                new CapturedSkill("goal:SprayGoal", "Spray", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.HazmatFlamethrowerEntity$2")
        ));
        assertEquals(2, anon.size());

        assertNull(MorphSkillExtractor.classifyFamily(new CapturedSkill("goal:BrambleGoal", "Bramble", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.BrambleGoal")));
        assertNull(MorphSkillExtractor.classifyFamily(new CapturedSkill("goal:OverchargeLaserGoal", "Overcharge Laser", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.OverchargeLaserGoal")));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.FlameAttackGoal", "FlameAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.SpellAttackGoal", "SpellAttackGoal"));
    }

    @Test
    void preservesExplicitUnbindsNestedAnonymousClassesAndGoatRamDeduplication() {
        MorphProfile singleUnbound = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.AcidSpit")
        ), false);
        MorphProfile singleMerged = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.AcidSpit"),
                new CapturedSkill("goal:Slam", "Slam", CapturedSkill.SkillKind.AI_GOAL, 60, 82, "com.mod.Slam")
        ), false).mergePreservingPreferences(singleUnbound);
        assertEquals(MorphKeyPool.MOUSE_LEFT, singleMerged.skills().get(0).boundKeyCode());
        assertEquals(0, singleMerged.skills().get(1).boundKeyCode());
        assertEquals(82, singleMerged.skills().get(2).boundKeyCode());

        MorphProfile allUnbound = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.AcidSpit")
        ), false);
        MorphProfile allMerged = new MorphProfile(MorphStatsSnapshot.EMPTY, List.of(
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"),
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.AcidSpit")
        ), false).mergePreservingPreferences(allUnbound);
        assertEquals(0, allMerged.skills().get(0).boundKeyCode());
        assertEquals(0, allMerged.skills().get(1).boundKeyCode());

        assertEquals(MorphSkillExtractor.SkillFamily.ACID_SPIT,
                MorphSkillExtractor.classifyFamily(new CapturedSkill("goal:Custom1", "Custom", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.Boss$AcidSpit$1")));
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.Boss$MeleeAttack$1", "com.mod.Boss$MeleeAttack$1"));
        assertEquals("Acid Spit", MorphSkillExtractor.formatGoalName("Boss$AcidSpit$1"));

        List<CapturedSkill> goatDedup = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("preset:goat_ram", "山羊冲顶", CapturedSkill.SkillKind.PRESET_BOSS, 55, 0, "goat_ram"),
                new CapturedSkill("brain:PrepareRamNearestTarget", "Prepare Ram", CapturedSkill.SkillKind.ANIM_ACTION, 45, 0, "brain:net.minecraft.world.entity.ai.behavior.PrepareRamNearestTarget"),
                new CapturedSkill("brain:RamTarget", "Ram Target", CapturedSkill.SkillKind.ANIM_ACTION, 45, 0, "brain:net.minecraft.world.entity.ai.behavior.RamTarget")
        ));
        assertEquals(1, goatDedup.size());
        assertEquals("preset:goat_ram", goatDedup.get(0).skillId());
    }

    @Test
    void libraryGridUsesFourColumnsAndAccurateHitTesting() {
        assertEquals(4, DisguiseLibraryScreen.GRID_COLS);
        int cap360 = DisguiseLibraryScreen.pageCapacity(360);
        assertTrue(cap360 >= 4 && cap360 % 4 == 0);

        int gridLeft = 16;
        int gridTop = 42;
        int cellW = 100;
        int cellH = 68;
        int gap = 8;
        assertEquals(0, DisguiseLibraryScreen.cardIndexAt(20, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(1, DisguiseLibraryScreen.cardIndexAt(130, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(2, DisguiseLibraryScreen.cardIndexAt(240, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(3, DisguiseLibraryScreen.cardIndexAt(350, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(4, DisguiseLibraryScreen.cardIndexAt(20, 125, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(5, DisguiseLibraryScreen.cardIndexAt(130, 125, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(-1, DisguiseLibraryScreen.cardIndexAt(240, 125, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(-1, DisguiseLibraryScreen.cardIndexAt(118, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(-1, DisguiseLibraryScreen.cardIndexAt(20, 112, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
        assertEquals(-1, DisguiseLibraryScreen.cardIndexAt(10, 50, gridLeft, gridTop, cellW, cellH, gap, 0, 12, 6));
    }

    @Test
    void passiveQuillCapturePreservesActiveMorphAndIgnoresInternalInfectionGoals() {
        assertFalse(DisguiseSystem.shouldReplaceActiveIdentity(true, false, true));
        assertFalse(DisguiseSystem.shouldReplaceActiveIdentity(false, true, true));
        assertTrue(DisguiseSystem.shouldReplaceActiveIdentity(false, false, true));
        assertTrue(DisguiseSystem.shouldReplaceActiveIdentity(true, false, false));

        assertTrue(MorphSkillExtractor.isIgnoredGoal(
                "com.codex.blacklight.infection.NativeTissueCompetitionGoal$Hunt", "Hunt"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal(
                "com.codex.blacklight.entity.BlacklightInfectedHost$4", "BlacklightInfectedHost4"));

        assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:Hunt", "Hunt", CapturedSkill.SkillKind.AI_GOAL, 60, -101,
                        "com.codex.blacklight.infection.NativeTissueCompetitionGoal$Hunt;gecko"))));
        assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:BlacklightInfectedHost4", "Blacklight Infected Host",
                        CapturedSkill.SkillKind.AI_GOAL, 60, -101,
                        "com.codex.blacklight.entity.BlacklightInfectedHost$4"))));
    }

    @Test
    void dragonMorphFlightControlsCameraAndCompactHullAreResponsive() {
        assertTrue(MorphMovementProfile.isDragonType("minecraft:ender_dragon"));
        assertTrue(MorphMovementProfile.isFullFlier("minecraft:ender_dragon"));

        MorphStatsSnapshot dragonStats = new MorphStatsSnapshot(
                200.0F, 15.0F, 0.0F, 0.0F, 0.7F, 0.0F, 0.0F,
                16.0F, 8.0F, 4.0F, false, true);
        assertTrue(MorphBodyManager.effectiveWidth("minecraft:ender_dragon", dragonStats) <= 1.65F);
        assertTrue(MorphBodyManager.effectiveHeight("minecraft:ender_dragon", dragonStats) <= 2.15F);
        assertTrue(MorphBodyManager.effectiveEye("minecraft:ender_dragon", dragonStats) <= 1.75F);

        assertTrue(MorphBodyManager.morphCameraExtraDistance("minecraft:ender_dragon", dragonStats) >= 14.5D);
        assertTrue(MorphBodyManager.morphCameraVerticalOffset("minecraft:ender_dragon", dragonStats) >= 2.5D);

        MorphStatsSnapshot legacy = new MorphStatsSnapshot(
                14.0F, 3.5F, 0.0F, 0.0F, 0.25F, 0.0F, 0.0F,
                0.6F, 1.95F, 1.62F, false, false);
        MorphStatsSnapshot upgraded = legacy.asFullCapture();
        assertTrue(upgraded.fullCapture());
        assertEquals(20.0F, upgraded.maxHealth(), 0.05F);
    }

    @Test
    void batch1KeyPoolFireproofColossalHullPoseAndReachScalingHold() {
        List<CapturedSkill> assigned = MorphKeyPool.assignRandomKeys(List.of(
                new CapturedSkill("native_melee", "Melee", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget"),
                new CapturedSkill("ranged", "Ranged", CapturedSkill.SkillKind.RANGED_MOB, 40, 0, "ranged"),
                new CapturedSkill("g1", "G1", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.G1"),
                new CapturedSkill("g2", "G2", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.G2"),
                new CapturedSkill("g3", "G3", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.G3"),
                new CapturedSkill("g4", "G4", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.mod.G4")
        ), 12345L);
        assertFalse(assigned.stream().anyMatch(s -> s.boundKeyCode() == 89));

        assertTrue(SpeciesTrait.fireproof("minecraft:ender_dragon"));
        assertTrue(SpeciesTrait.fireproof("minecraft:wither"));
        assertTrue(SpeciesTrait.fireproof("minecraft:ghast"));
        assertTrue(SpeciesTrait.fireproof("minecraft:zombified_piglin"));
        assertTrue(SpeciesTrait.fireproof("minecraft:zoglin"));
        assertTrue(SpeciesTrait.fireproof("minecraft:wither_skeleton"));

        MorphStatsSnapshot moddedBoss = new MorphStatsSnapshot(
                300.0F, 20.0F, 10.0F, 4.0F, 0.4F, 0.8F, 0.6F,
                8.0F, 5.5F, 3.2F, false, true);
        assertTrue(MorphBodyManager.isColossalFlier("iceandfire:fire_dragon", moddedBoss));
        assertTrue(MorphBodyManager.effectiveWidth("iceandfire:fire_dragon", moddedBoss) <= 1.65F);

        float standH = MorphBodyManager.poseAdjustedHeight("minecraft:iron_golem",
                new MorphStatsSnapshot(100F, 15F, 0F, 0F, 0.25F, 1F, 0F, 1.4F, 2.7F, 2.2F, false, true),
                net.minecraft.world.entity.Pose.STANDING);
        float crouchH = MorphBodyManager.poseAdjustedHeight("minecraft:iron_golem",
                new MorphStatsSnapshot(100F, 15F, 0F, 0F, 0.25F, 1F, 0F, 1.4F, 2.7F, 2.2F, false, true),
                net.minecraft.world.entity.Pose.CROUCHING);
        float swimH = MorphBodyManager.poseAdjustedHeight("minecraft:iron_golem",
                new MorphStatsSnapshot(100F, 15F, 0F, 0F, 0.25F, 1F, 0F, 1.4F, 2.7F, 2.2F, false, true),
                net.minecraft.world.entity.Pose.SWIMMING);
        assertTrue(crouchH < standH);
        assertTrue(swimH < crouchH);

        assertEquals(0.0D, MorphBodyManager.reachBonusFor("minecraft:zombie",
                new MorphStatsSnapshot(20F, 3F, 2F, 0F, 0.23F, 0F, 0F, 0.6F, 1.95F, 1.74F, false, true)), 0.15D);
        assertTrue(MorphBodyManager.reachBonusFor("minecraft:iron_golem",
                new MorphStatsSnapshot(100F, 15F, 0F, 0F, 0.25F, 1F, 0F, 1.4F, 2.7F, 2.2F, false, true)) > 0.5D);
    }

    @Test
    void resetGoalCooldownsPreservesFinalFieldsAndScalesSmallAndTallPoses() {
        class SampleGoal extends net.minecraft.world.entity.ai.goal.Goal {
            private final int attackInterval = 40;
            private final long fixedDelayMillis = 99L;
            private int cooldownTicks = 25;
            private long nextAttackTick = 120L;
            private int seeTime = 5;

            @Override
            public boolean canUse() {
                return false;
            }
        }
        SampleGoal goal = new SampleGoal();
        MorphBodyManager.resetGoalCooldowns(goal);
        assertEquals(40, goal.attackInterval);
        assertEquals(99L, goal.fixedDelayMillis);
        assertEquals(0, goal.cooldownTicks);
        assertEquals(0L, goal.nextAttackTick);
        assertTrue(goal.seeTime >= 30);

        MorphStatsSnapshot silverfish = new MorphStatsSnapshot(
                8F, 1F, 0F, 0F, 0.25F, 0F, 0F, 0.4F, 0.3F, 0.13F, false, true);
        float sfStandH = MorphBodyManager.poseAdjustedHeight("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.STANDING);
        float sfCrouchH = MorphBodyManager.poseAdjustedHeight("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.CROUCHING);
        float sfSwimH = MorphBodyManager.poseAdjustedHeight("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.SWIMMING);
        float sfStandEye = MorphBodyManager.poseAdjustedEye("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.STANDING);
        float sfCrouchEye = MorphBodyManager.poseAdjustedEye("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.CROUCHING);
        float sfSwimEye = MorphBodyManager.poseAdjustedEye("minecraft:silverfish", silverfish, net.minecraft.world.entity.Pose.SWIMMING);
        assertTrue(sfCrouchH <= sfStandH && sfCrouchH >= 0.50F);
        assertTrue(sfSwimH <= sfStandH && sfSwimH >= 0.50F);
        assertTrue(sfCrouchEye <= sfStandEye && sfCrouchEye >= 0.35F);
        assertTrue(sfSwimEye <= sfStandEye);

        MorphStatsSnapshot enderman = new MorphStatsSnapshot(
                40F, 7F, 0F, 0F, 0.3F, 0F, 0F, 0.6F, 2.9F, 2.55F, false, true);
        float emStandH = MorphBodyManager.poseAdjustedHeight("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.STANDING);
        float emCrouchH = MorphBodyManager.poseAdjustedHeight("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.CROUCHING);
        float emSwimH = MorphBodyManager.poseAdjustedHeight("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.SWIMMING);
        float emStandEye = MorphBodyManager.poseAdjustedEye("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.STANDING);
        float emCrouchEye = MorphBodyManager.poseAdjustedEye("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.CROUCHING);
        float emSwimEye = MorphBodyManager.poseAdjustedEye("minecraft:enderman", enderman, net.minecraft.world.entity.Pose.SWIMMING);
        assertTrue(emCrouchH < emStandH);
        assertTrue(emSwimH < emCrouchH);
        assertTrue(emCrouchEye < emStandEye);
        assertTrue(emSwimEye < emCrouchEye);
    }

    @Test
    void batch2DynamicWheelSectorsFavoritesLibraryFilterSortAndCooldownDurationSyncHold() {
        assertEquals(-1, MorphWheelScreen.sectorForOffset(5.0D, 5.0D, 35.0F, 5));
        assertEquals(0, MorphWheelScreen.sectorForOffset(0.0D, -70.0D, 35.0F, 5));
        assertEquals(1, MorphWheelScreen.sectorForOffset(66.0D, -21.0D, 35.0F, 5));
        assertEquals(0, MorphWheelScreen.sectorForOffset(0.0D, -80.0D, 35.0F, 7));
        assertEquals(6, MorphWheelScreen.sectorForOffset(-62.0D, -50.0D, 35.0F, 7));

        var meleeSkill = List.of(new CapturedSkill("native_melee", "Melee", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"));
        var flapSkill = List.of(new CapturedSkill("trait:flap", "Flap", CapturedSkill.SkillKind.SPECIES_TRAIT, 24, 0, "flap"));
        var swimSkill = List.of(new CapturedSkill("trait:swim", "Swim", CapturedSkill.SkillKind.SPECIES_TRAIT, 20, 0, "swim"));
        var bossSkill = List.of(new CapturedSkill("preset:warden_sonic", "Sonic", CapturedSkill.SkillKind.PRESET_BOSS, 100, 0, "warden_sonic"));

        var weakLandFav = new DisguiseIdentity("minecraft:zombie", "undead", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(20F, 4F, 2F, 0F, 0.23F, 0F, 0F, 0.6F, 1.95F, 1.74F, false, true), meleeSkill, true));
        var strongBoss = new DisguiseIdentity("minecraft:warden", "other", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(500F, 30F, 0F, 0F, 0.30F, 1F, 0F, 0.9F, 2.9F, 2.5F, false, true), bossSkill, false));
        var flierFav = new DisguiseIdentity("minecraft:phantom", "undead", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(20F, 9F, 0F, 0F, 0.25F, 0F, 0.1F, 0.9F, 0.5F, 0.3F, false, true), flapSkill, true));
        var aquaFav1 = new DisguiseIdentity("minecraft:dolphin", "animal", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(10F, 3F, 0F, 0F, 0.30F, 0F, 0F, 0.9F, 0.6F, 0.4F, false, true), swimSkill, true));
        var fav4 = new DisguiseIdentity("minecraft:spider", "other", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(16F, 2F, 0F, 0F, 0.30F, 0F, 0F, 1.4F, 0.9F, 0.65F, false, true), meleeSkill, true));
        var fav5 = new DisguiseIdentity("minecraft:creeper", "other", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(20F, 1F, 0F, 0F, 0.25F, 0F, 0F, 0.6F, 1.7F, 1.4F, false, true), meleeSkill, true));

        DisguiseLibrary lib = DisguiseLibrary.EMPTY
                .upsertCapture(weakLandFav)
                .upsertCapture(strongBoss)
                .upsertCapture(flierFav)
                .upsertCapture(aquaFav1)
                .upsertCapture(fav4)
                .upsertCapture(fav5);
        List<MorphWheelScreen.FavoriteSlot> wheelFavs = MorphWheelScreen.collectFavorites(lib, 4);
        assertEquals(4, wheelFavs.size());
        for (MorphWheelScreen.FavoriteSlot slot : wheelFavs) {
            assertSame(lib.identities().get(slot.libraryIndex()), slot.identity());
        }

        List<DisguiseIdentity> list = lib.identities();
        var flierResults = DisguiseLibraryScreen.filterAndSort(list, "", DisguiseLibraryScreen.FilterMode.FLIER,
                DisguiseLibraryScreen.SortMode.RECENT, DisguiseIdentity::type);
        assertEquals(1, flierResults.size());
        assertEquals("minecraft:phantom", flierResults.get(0).identity().type());

        var aquaResults = DisguiseLibraryScreen.filterAndSort(list, "dolph", DisguiseLibraryScreen.FilterMode.AQUATIC,
                DisguiseLibraryScreen.SortMode.RECENT, DisguiseIdentity::type);
        assertEquals(1, aquaResults.size());
        assertEquals("minecraft:dolphin", aquaResults.get(0).identity().type());

        var hpSorted = DisguiseLibraryScreen.filterAndSort(list, "", DisguiseLibraryScreen.FilterMode.ALL,
                DisguiseLibraryScreen.SortMode.HP_DESC, DisguiseIdentity::type);
        assertEquals("minecraft:warden", hpSorted.get(0).identity().type());
        assertSame(list.get(hpSorted.get(0).libraryIndex()), hpSorted.get(0).identity());

        var favFirst = DisguiseLibraryScreen.filterAndSort(list, "", DisguiseLibraryScreen.FilterMode.ALL,
                DisguiseLibraryScreen.SortMode.FAVORITES_FIRST, DisguiseIdentity::type);
        assertTrue(favFirst.get(0).identity().profile().favorite());
        assertFalse(favFirst.get(favFirst.size() - 1).identity().profile().favorite());

        var beePresetSkill = List.of(new CapturedSkill("preset:bee_sting", "Bee Sting", CapturedSkill.SkillKind.PRESET_BOSS, 40, 0, "bee_sting"));
        var beeFakeBoss = new DisguiseIdentity("minecraft:bee", "animal", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(10F, 2F, 0F, 0F, 0.25F, 0F, 0.2F, 0.7F, 0.6F, 0.3F, false, true), beePresetSkill, false));
        var infSheepTag = new net.minecraft.nbt.CompoundTag();
        var infSheepHost = new net.minecraft.nbt.CompoundTag();
        infSheepHost.putString("Type", "minecraft:sheep");
        infSheepTag.put("BlacklightHost", infSheepHost);
        var infSheepHighHp = new DisguiseIdentity("blacklight:infected_host", "blacklight", infSheepTag,
                new MorphProfile(new MorphStatsSnapshot(252F, 12F, 4F, 0F, 0.25F, 0F, 0F, 1.1F, 1.4F, 1.2F, true, true), meleeSkill, false));
        var colSheepTag = new net.minecraft.nbt.CompoundTag();
        var colSheepHost = new net.minecraft.nbt.CompoundTag();
        colSheepHost.putString("Type", "minecraft:sheep");
        colSheepHost.putBoolean("Colossal", true);
        colSheepTag.put("BlacklightHost", colSheepHost);
        var colSheepBoss = new DisguiseIdentity("blacklight:infected_host", "blacklight", colSheepTag,
                new MorphProfile(new MorphStatsSnapshot(1200F, 25F, 10F, 0F, 0.25F, 0F, 0F, 2.5F, 3.2F, 2.8F, true, true), meleeSkill, false));
        var ironGolem = new DisguiseIdentity("minecraft:iron_golem", "other", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(100F, 15F, 0F, 0F, 0.25F, 1F, 0F, 1.4F, 2.7F, 2.3F, false, true), meleeSkill, false));
        var modBrute = new DisguiseIdentity("spore:brute", "spore", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(160F, 14F, 6F, 0F, 0.25F, 0F, 0F, 1.4F, 2.4F, 2.0F, false, true), meleeSkill, false));
        var modBoss = new DisguiseIdentity("cataclysm:ignis", "cataclysm", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(new MorphStatsSnapshot(450F, 24F, 10F, 0F, 0.30F, 1F, 0F, 2.0F, 4.0F, 3.4F, false, true), meleeSkill, false));
        var legacyWither = new DisguiseIdentity("minecraft:wither", "undead", new net.minecraft.nbt.CompoundTag(), MorphProfile.EMPTY);
        var goliathBoss = new DisguiseIdentity("blacklight:goliath", "blacklight", new net.minecraft.nbt.CompoundTag(), MorphProfile.EMPTY);
        var bossFiltered = DisguiseLibraryScreen.filterAndSort(
                List.of(beeFakeBoss, infSheepHighHp, colSheepBoss, ironGolem, modBrute, modBoss, legacyWither, goliathBoss),
                "", DisguiseLibraryScreen.FilterMode.BOSS,
                DisguiseLibraryScreen.SortMode.RECENT, DisguiseIdentity::type);
        assertEquals(List.of("blacklight:infected_host", "cataclysm:ignis", "minecraft:wither", "blacklight:goliath"),
                bossFiltered.stream().map(e -> e.identity().type()).toList());

        var elderGuardian = new DisguiseIdentity("minecraft:elder_guardian", "other", new net.minecraft.nbt.CompoundTag(), MorphProfile.EMPTY);
        var drowned = new DisguiseIdentity("minecraft:drowned", "undead", new net.minecraft.nbt.CompoundTag(), MorphProfile.EMPTY);
        var infDolphinTag = new net.minecraft.nbt.CompoundTag();
        var infDolphinHost = new net.minecraft.nbt.CompoundTag();
        infDolphinHost.putString("Type", "minecraft:dolphin");
        infDolphinTag.put("BlacklightHost", infDolphinHost);
        var infDolphin = new DisguiseIdentity("blacklight:infected_host", "blacklight", infDolphinTag, MorphProfile.EMPTY);
        var aquaCheck = DisguiseLibraryScreen.filterAndSort(
                List.of(elderGuardian, drowned, infDolphin, weakLandFav), "", DisguiseLibraryScreen.FilterMode.AQUATIC,
                DisguiseLibraryScreen.SortMode.RECENT, DisguiseIdentity::type);
        assertEquals(3, aquaCheck.size());

        var modFlyer = new DisguiseIdentity("blacklight:flyer", "blacklight", new net.minecraft.nbt.CompoundTag(), MorphProfile.EMPTY);
        var infPhantomTag = new net.minecraft.nbt.CompoundTag();
        var infPhantomHost = new net.minecraft.nbt.CompoundTag();
        infPhantomHost.putString("Type", "minecraft:phantom");
        infPhantomTag.put("BlacklightHost", infPhantomHost);
        var infPhantom = new DisguiseIdentity("blacklight:infected_host", "blacklight", infPhantomTag, MorphProfile.EMPTY);
        var chickenGlider = new DisguiseIdentity("minecraft:chicken", "animal", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(MorphStatsSnapshot.EMPTY, flapSkill, false));
        var flierCheck = DisguiseLibraryScreen.filterAndSort(
                List.of(modFlyer, infPhantom, chickenGlider), "", DisguiseLibraryScreen.FilterMode.FLIER,
                DisguiseLibraryScreen.SortMode.RECENT, DisguiseIdentity::type);
        assertEquals(2, flierCheck.size());

        var payload = new com.codex.blacklight.network.MorphPayloads.MorphCooldownSyncPayload(0, 108L, 8);
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        try {
            com.codex.blacklight.network.MorphPayloads.MorphCooldownSyncPayload.STREAM_CODEC.encode(buf, payload);
            var decoded = com.codex.blacklight.network.MorphPayloads.MorphCooldownSyncPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, decoded.slotIndex());
            assertEquals(108L, decoded.readyAtTick());
            assertEquals(8, decoded.durationTicks());

            com.codex.blacklight.client.ClientMorphState.acceptCooldownSync(decoded);
            assertEquals(1.0F, com.codex.blacklight.client.ClientMorphState.cooldownProgress(0, 100L, 18), 0.001F);
            assertEquals(0.5F, com.codex.blacklight.client.ClientMorphState.cooldownProgress(0, 104L, 18), 0.001F);

            com.codex.blacklight.client.ClientMorphState.acceptCooldownSync(
                    new com.codex.blacklight.network.MorphPayloads.MorphCooldownSyncPayload(1, 118L));
            assertEquals(0.5F, com.codex.blacklight.client.ClientMorphState.cooldownProgress(1, 109L, 18), 0.001F);
        } finally {
            com.codex.blacklight.client.ClientMorphState.clearLocalCooldowns();
            buf.release();
        }
    }

    @Test
    void expandedCombatGoalMarkersDetectRealModdedGoals() {
        String[] combatClasses = {
            "com.lingcage.mod.entity.ai.SnakeDogCombatGoal",
            "com.lingcage.mod.entity.EarthRoarerEntity$EarthRoarerCombatGoal",
            "com.lingcage.mod.entity.SharpEelEntity$SharpEelCombatGoal",
            "fuzs.mutantmonsters.world.entity.mutant.MutantCreeper$SpawnMinionsGoal",
            "fuzs.mutantmonsters.world.entity.mutant.MutantEnderman$CloneGoal",
            "fuzs.mutantmonsters.world.entity.mutant.MutantSkeleton$ConstrictRibsGoal",
            "fuzs.mutantmonsters.world.entity.mutant.MutantSkeleton$MultiShotGoal",
            "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ignis_Entity$PokeGoal",
            "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ignis_Entity$Hornzontal_SwingGoal",
            "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ignis_Entity$Earth_Shudders",
            "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ender_Guardian_Entity$VoidVortexGoal",
            "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ender_Guardian_Entity$RocketPunchGoal",
            "net.miauczel.legendary_monsters.entity.AnimatedMonster.IAnimatedBoss.TheObliterator.goals.AmbushGoal",
            "net.miauczel.legendary_monsters.entity.AnimatedMonster.IAnimatedBoss.TheObliterator.goals.ParryGoal"
        };
        for (String fqcn : combatClasses) {
            String simple = MorphSkillExtractor.innermostNamedClass(fqcn);
            assertFalse(MorphSkillExtractor.isIgnoredGoal(fqcn, simple), "Must not ignore " + fqcn);
            assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, fqcn, simple), "Must not treat as plain melee " + fqcn);
            assertTrue(MorphSkillExtractor.looksLikeCombatGoal(fqcn, simple), "Expected combat goal match for " + fqcn);
            List<CapturedSkill> dedup = MorphSkillExtractor.deduplicateSkills(List.of(
                    new CapturedSkill("goal:" + simple, MorphSkillExtractor.formatGoalName(simple),
                            CapturedSkill.SkillKind.AI_GOAL, 60, 0, fqcn)));
            assertEquals(1, dedup.size(), "Must preserve modded combat skill " + fqcn);
        }
    }

    static final class SyntheticAnimation {
        final String id;
        SyntheticAnimation(String id) { this.id = id; }
        @Override public String toString() { return id; }
    }

    static class SyntheticBossConstants {
        public static final SyntheticAnimation SLAM_GROUND_ANIMATION = new SyntheticAnimation("slam");
        public static final SyntheticAnimation MAGIC_ATTACK = new SyntheticAnimation("magic");
    }

    static final class SyntheticAnimGoal extends net.minecraft.world.entity.ai.goal.Goal {
        private final SyntheticAnimation animation;
        SyntheticAnimGoal(SyntheticAnimation animation) { this.animation = animation; }
        @Override public boolean canUse() { return false; }
    }

    static final class SyntheticStateGoal extends net.minecraft.world.entity.ai.goal.Goal {
        private final int attackstate;
        SyntheticStateGoal(int attackstate) { this.attackstate = attackstate; }
        @Override public boolean canUse() { return false; }
    }

    static final class SyntheticModBody {
        SyntheticAnimation activeAnim;
        int animationTick = -1;
        int attackState = 0;

        public void setAnimation(SyntheticAnimation anim) { this.activeAnim = anim; }
        public void setAnimationTick(int t) { this.animationTick = t; }
        public int getAnimationTick() { return animationTick; }
        public void setAttackState(int s) { this.attackState = s; }
        public int getAttackState() { return attackState; }
        public void startJawThrash(net.minecraft.world.entity.LivingEntity target) {}
        public boolean performSlam() { return true; }
        public void aiStep() {}
        public void customServerAiStep() {}
        public void travel() {}
        public void startSeenByPlayer(net.minecraft.server.level.ServerPlayer sp) {}
    }

    @Test
    void structuralAnimationStateGoalsAndModdedMethodsAndMCreatorProcedures() {
        var animGoal = new SyntheticAnimGoal(SyntheticBossConstants.SLAM_GROUND_ANIMATION);
        assertSame(SyntheticBossConstants.SLAM_GROUND_ANIMATION, MorphSkillExtractor.extractGoalAnimation(animGoal));
        assertEquals("SLAM_GROUND_ANIMATION", MorphSkillExtractor.resolveAnimationFieldName(
                SyntheticBossConstants.class, SyntheticBossConstants.SLAM_GROUND_ANIMATION));
        assertEquals("Slam Ground", MorphSkillExtractor.formatAnimationFieldName("SLAM_GROUND_ANIMATION"));
        assertEquals("Magic Attack", MorphSkillExtractor.formatAnimationFieldName("MAGIC_ATTACK"));

        var stateGoal = new SyntheticStateGoal(4);
        assertEquals(4, MorphSkillExtractor.extractGoalAttackState(stateGoal));
        String gKey = MorphSkillExtractor.goalKey(null, stateGoal);
        assertTrue(gKey.endsWith("@state=4"));
        assertEquals(SyntheticStateGoal.class.getName(), MorphSkillExtractor.stripGoalDiscriminator(gKey + ";gecko"));

        List<CapturedSkill> keptPair = MorphSkillExtractor.deduplicateSkills(List.of(
                new CapturedSkill("goal:ShootGoal", "Shoot", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "fuzs.mutantmonsters.MutantSkeleton$ShootGoal"),
                new CapturedSkill("goal:MultiShotGoal", "Multi Shot", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "fuzs.mutantmonsters.MutantSkeleton$MultiShotGoal"),
                new CapturedSkill("goal:SLAM_GROUND_ANIMATION", "Slam Ground", CapturedSkill.SkillKind.AI_GOAL, 60, 0,
                        "cataclysm.AttackAnimationGoal1@anim=SLAM_GROUND_ANIMATION"),
                new CapturedSkill("goal:MAGIC_ATTACK", "Magic Attack", CapturedSkill.SkillKind.AI_GOAL, 60, 0,
                        "cataclysm.AttackAnimationGoal1@anim=MAGIC_ATTACK")
        ));
        assertEquals(4, keptPair.size());

        List<String> methodNames = MorphSkillExtractor.collectModdedAttackMethods(SyntheticModBody.class, false)
                .stream().map(java.lang.reflect.Method::getName).toList();
        assertTrue(methodNames.contains("startJawThrash"));
        assertTrue(methodNames.contains("performSlam"));
        assertFalse(methodNames.contains("startSeenByPlayer"));
        assertFalse(methodNames.contains("getAttackState"));

        assertTrue(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("KrampusAttackProcedure", "Krampus"));
        assertTrue(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("KrampusHenchmanAttackProcedure", "KrampusHenchman"));
        assertTrue(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("LordPumpkinheadatackProcedure", "LordPumpkinhead"));
        assertTrue(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("NightmareStalkerDamProcedure", "NightmareStalker"));
        assertFalse(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("KrampusHenchmanAttackProcedure", "Krampus"));
        assertFalse(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure", "LordPumpkinhead"));
        assertFalse(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("KrampusPriGibieliSushchnostiProcedure", "Krampus"));
        assertFalse(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("KrampusPriRanieniiSushchnostiProcedure", "Krampus"));
        assertFalse(MorphSkillExtractor.isMatchingMCreatorAttackProcedure("LordPumpkinheadsHatHitProcedure", "LordPumpkinhead"));

        var modBody = new SyntheticModBody();
        assertTrue(MorphBodyManager.primeGoalAnimationAndStateInternal(modBody, animGoal));
        assertSame(SyntheticBossConstants.SLAM_GROUND_ANIMATION, modBody.activeAnim);
        assertEquals(0, modBody.animationTick);
        assertFalse(MorphBodyManager.isModAnimationActiveInternal(modBody));
        modBody.animationTick = 5;
        assertTrue(MorphBodyManager.isModAnimationActiveInternal(modBody));

        modBody.animationTick = 0;
        assertTrue(MorphBodyManager.primeGoalAnimationAndStateInternal(modBody, stateGoal));
        assertEquals(4, modBody.attackState);
        assertTrue(MorphBodyManager.isModAnimationActiveInternal(modBody));
    }

    @Test
    void filtersAiStepExtractsUnionUrisAndUpgradesEqualStatLibraryEntries() throws Exception {
        List<String> methodNames = MorphSkillExtractor.collectModdedAttackMethods(SyntheticModBody.class, false)
                .stream().map(java.lang.reflect.Method::getName).toList();
        assertTrue(methodNames.contains("startJawThrash"));
        assertTrue(methodNames.contains("performSlam"));
        assertFalse(methodNames.contains("aiStep"));
        assertFalse(methodNames.contains("customServerAiStep"));
        assertFalse(methodNames.contains("travel"));

        CapturedSkill aiStepSkill = new CapturedSkill("method:aiStep", "Ai Step",
                CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "method:aiStep");
        CapturedSkill jawThrashSkill = new CapturedSkill("method:startJawThrash", "Start Jaw Thrash",
                CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "method:startJawThrash");
        CapturedSkill meleeSkill = new CapturedSkill("native_melee", "原生重击",
                CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget");
        assertTrue(MorphSkillExtractor.needsSkillRefresh(List.of(aiStepSkill, meleeSkill)));
        assertFalse(MorphSkillExtractor.isRealModSpecificSkill(aiStepSkill));
        assertTrue(MorphSkillExtractor.isRealModSpecificSkill(jawThrashSkill));

        java.io.File unionFile = MorphSkillExtractor.resolveCodeSourceFile(new java.net.URI(
                "union:/D:/blacklight-combat-feel-neo/run/mods/born_in_chaos_%5BNeoforge%5D_1.21.1_1.7.6.jar%23201!/"));
        assertNotNull(unionFile);
        String unionNorm = unionFile.getPath().replace('\\', '/');
        assertTrue(unionNorm.endsWith("D:/blacklight-combat-feel-neo/run/mods/born_in_chaos_[Neoforge]_1.21.1_1.7.6.jar"),
                "Unexpected union jar path: " + unionNorm);

        java.io.File jarFile = MorphSkillExtractor.resolveCodeSourceFile(new java.net.URI(
                "jar:file:/D:/mods/test+v1%20pack.jar!/com/foo/Bar.class"));
        assertNotNull(jarFile);
        String jarNorm = jarFile.getPath().replace('\\', '/');
        assertTrue(jarNorm.endsWith("D:/mods/test+v1 pack.jar"), "Unexpected jar path: " + jarNorm);

        MorphStatsSnapshot sameStats = new MorphStatsSnapshot(80F, 12F, 4F, 0F, 0.35F, 0F, 0F, 1.2F, 1.6F, 1.2F, false, true);
        DisguiseIdentity stalePresetEntry = new DisguiseIdentity(
                "born_in_chaos_v1:krampus_henchman", "born_in_chaos_v1", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(sameStats, List.of(
                        new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 82, "doHurtTarget"),
                        new CapturedSkill("preset:beast_pounce", "凶兽飞扑", CapturedSkill.SkillKind.PRESET_BOSS, 40, MorphKeyPool.MOUSE_RIGHT, "beast_pounce")), true));
        DisguiseIdentity incomingProcEntry = new DisguiseIdentity(
                "born_in_chaos_v1:krampus_henchman", "born_in_chaos_v1", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(sameStats, List.of(
                        new CapturedSkill("proc:KrampusHenchmanAttackProcedure", "Krampus Henchman Attack",
                                CapturedSkill.SkillKind.ANIM_ACTION, 35, MorphKeyPool.MOUSE_RIGHT,
                                "proc:net.mcreator.borninchaosv1.procedures.KrampusHenchmanAttackProcedure"),
                        new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget")), false));
        DisguiseLibrary lib = DisguiseLibrary.EMPTY.upsertCapture(stalePresetEntry).upsertCapture(incomingProcEntry);
        DisguiseIdentity resolved = lib.identities().get(0);
        assertTrue(resolved.profile().favorite());
        assertTrue(resolved.profile().skills().stream().anyMatch(s -> "proc:KrampusHenchmanAttackProcedure".equals(s.skillId())));
        assertEquals(82, resolved.profile().skills().stream()
                .filter(s -> "native_melee".equals(s.skillId())).findFirst().orElseThrow().boundKeyCode());

        DisguiseIdentity staleAiStepEntry = new DisguiseIdentity(
                "lingcage:snake_dog", "lingcage", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(sameStats, List.of(aiStepSkill, meleeSkill), true));
        DisguiseIdentity incomingSnakeDog = new DisguiseIdentity(
                "lingcage:snake_dog", "lingcage", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(sameStats, List.of(
                        new CapturedSkill("goal:SnakeDogCombatGoal", "Snake Dog Combat",
                                CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.lingcage.entity.goal.SnakeDogCombatGoal"),
                        jawThrashSkill, meleeSkill), false));
        DisguiseLibrary lib2 = DisguiseLibrary.EMPTY.upsertCapture(staleAiStepEntry).upsertCapture(incomingSnakeDog);
        DisguiseIdentity resolved2 = lib2.identities().get(0);
        assertTrue(resolved2.profile().favorite());
        assertFalse(MorphSkillExtractor.needsSkillRefresh(resolved2.profile().skills()));
        assertTrue(resolved2.profile().skills().stream().anyMatch(s -> "method:startJawThrash".equals(s.skillId())));
    }

    @Test
    void formatMethodNamePriorityKeybindingAndApexStageFiveUnlock() {
        assertEquals("Manual Spray", MorphSkillExtractor.formatMethodName("triggerManualSpray"));
        assertEquals("Plasma Bomb", MorphSkillExtractor.formatMethodName("firePlasmaBombAt"));
        assertEquals("Bone Spike", MorphSkillExtractor.formatMethodName("fireBoneSpikeAt"));
        assertEquals("Jaw Thrash", MorphSkillExtractor.formatMethodName("startJawThrash"));
        assertEquals("Slam", MorphSkillExtractor.formatMethodName("performSlam"));

        List<CapturedSkill> roarerSkills = MorphKeyPool.assignDefaultKeys(List.of(
                new CapturedSkill("method:triggerManualSpray", "Manual Spray", CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "method:triggerManualSpray"),
                new CapturedSkill("goal:EarthRoarerCombatGoal", "Earth Roarer Combat", CapturedSkill.SkillKind.AI_GOAL, 60, 0, "com.lingcage.mod.entity.ai.EarthRoarerCombatGoal"),
                new CapturedSkill("method:firePlasmaBombAt", "Plasma Bomb", CapturedSkill.SkillKind.ANIM_ACTION, 35, 0, "method:firePlasmaBombAt"),
                new CapturedSkill("native_melee", "原生重击", CapturedSkill.SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget")
        ));
        assertEquals(MorphKeyPool.MOUSE_RIGHT, roarerSkills.get(0).boundKeyCode());
        assertEquals(MorphKeyPool.MOUSE_LEFT, roarerSkills.get(3).boundKeyCode());

        assertEquals(2, com.codex.blacklight.apex.ApexMorphLimits.forStage(0, false).maxSkillSlots());
        assertEquals(6, com.codex.blacklight.apex.ApexMorphLimits.forStage(5, false).maxSkillSlots());
    }

    @SuppressWarnings("unused")
    private static final class DummyModMob {
        public void triggerLaserBeam() {}
        public void summonBomb() {}
        public void castSpell(Object ctx) {}
        public void moveForward() {}
        public void moveJumping() {}
        public void calculateSummons() {}
        public void regulateSpawns() {}
        public void spawnWithPoints() {}
        public void refreshController() {}
        public void blockUsingShield() {}
        public void spawnSprintParticle() {}
    }

    @Test
    void auditRegressionCoverage() throws Exception {
        // 1. @state= multi-instance deduplication preserves distinct instances with identical label
        CapturedSkill state1 = new CapturedSkill("goal:BossSkill@state=1", "Boss Attack",
                CapturedSkill.SkillKind.AI_GOAL, 40, 0, "com.mod.BossSkillGoal@state=1");
        CapturedSkill state2 = new CapturedSkill("goal:BossSkill@state=2", "Boss Attack",
                CapturedSkill.SkillKind.AI_GOAL, 40, 0, "com.mod.BossSkillGoal@state=2");
        List<CapturedSkill> deduped = MorphSkillExtractor.deduplicateSkills(List.of(state1, state2));
        assertEquals(2, deduped.size());

        // 2. collectModdedAttackMethods rejects Object-param, management/move helpers, and vanilla/substring false positives
        List<java.lang.reflect.Method> methods = MorphSkillExtractor.collectModdedAttackMethods(DummyModMob.class, false);
        assertEquals(java.util.Set.of("triggerLaserBeam", "summonBomb"),
                methods.stream().map(java.lang.reflect.Method::getName).collect(java.util.stream.Collectors.toSet()));

        // 3. isPlainMeleeGoal keeps non-plain mod combat goals and ignores navigator/transport goals
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.MagicAttackGoal", "MagicAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.VoidAttackGoal", "VoidAttackGoal"));
        assertFalse(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.TailAttackGoal", "TailAttackGoal"));
        assertTrue(MorphSkillExtractor.isPlainMeleeGoal(null, "com.mod.MeleeAttackGoal", "MeleeAttackGoal"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.github.sculkhorde.SoulReapterNavigator", "SoulReapterNavigator"));
        assertTrue(MorphSkillExtractor.isIgnoredGoal("com.Harbinger.Spore.TransportInfected", "TransportInfected"));

        // 4. needsSkillRefresh keeps @anim= annotated AI goals and real MeleeAttackStep goals without false-positive pruning
        assertFalse(MorphSkillExtractor.needsSkillRefresh(List.of(
                new CapturedSkill("goal:Boss$1@anim=MAGIC_ATTACK", "Magic Attack",
                        CapturedSkill.SkillKind.AI_GOAL, 40, 0, "com.mod.Boss$1@anim=MAGIC_ATTACK"))));
        CapturedSkill meleeStep = new CapturedSkill("goal:MeleeAttackStep", "Melee Attack Step",
                CapturedSkill.SkillKind.AI_GOAL, 40, 0, "com.github.sculkhorde.MeleeAttackStep");
        assertFalse(MorphSkillExtractor.isLegacyPlainMeleeSkill(meleeStep));
        assertFalse(MorphSkillExtractor.needsSkillRefresh(List.of(meleeStep)));

        // 5. resolveCodeSourceFile handles triple-slash Windows jar:file and file: URIs with fragments
        java.io.File winJar = MorphSkillExtractor.resolveCodeSourceFile(new java.net.URI(
                "jar:file:///D:/mods/test.jar!/com/foo/Bar.class"));
        assertNotNull(winJar);
        assertTrue(winJar.getPath().replace('\\', '/').endsWith("D:/mods/test.jar"));
        java.io.File fragFile = MorphSkillExtractor.resolveCodeSourceFile(new java.net.URI(
                "file:/D:/mods/test.jar#201"));
        assertNotNull(fragFile);
        assertTrue(fragFile.getPath().replace('\\', '/').endsWith("D:/mods/test.jar"));

        // 6. formatMethodName handles snake_case, fireBreath vs fire_plasma_bomb, and multi-word trailing prepositions
        assertEquals("Plasma Bomb", MorphSkillExtractor.formatMethodName("fire_plasma_bomb"));
        assertEquals("Fire Breath", MorphSkillExtractor.formatMethodName("fireBreath"));
        assertEquals("Spell", MorphSkillExtractor.formatMethodName("castSpellAtTarget"));

        // 7. DisguiseLibrary.replaceMatching preserves library entry index order
        MorphStatsSnapshot stats = new MorphStatsSnapshot(40F, 6F, 2F, 0F, 0.3F, 0F, 0F, 0.9F, 1.8F, 1.6F, false, true);
        DisguiseIdentity entryA = new DisguiseIdentity("mod:alpha", "mod", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(stats, List.of(state1), false));
        DisguiseIdentity entryB = new DisguiseIdentity("mod:beta", "mod", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(stats, List.of(state2), false));
        DisguiseLibrary orderedLib = DisguiseLibrary.EMPTY.upsertCapture(entryA).upsertCapture(entryB);
        assertEquals("mod:beta", orderedLib.identities().get(0).type());
        assertEquals("mod:alpha", orderedLib.identities().get(1).type());
        DisguiseIdentity updatedA = new DisguiseIdentity("mod:alpha", "mod", new net.minecraft.nbt.CompoundTag(),
                new MorphProfile(stats, List.of(state1, state2), true));
        DisguiseLibrary replaced = orderedLib.replaceMatching(updatedA);
        assertEquals("mod:beta", replaced.identities().get(0).type());
        assertEquals("mod:alpha", replaced.identities().get(1).type());
        assertEquals(2, replaced.identities().get(1).profile().skills().size());
        assertTrue(replaced.identities().get(1).profile().favorite());

        // 8. ApexMorphLimits stage 5 unlocks all 6 morph skill slots regardless of world active flag
        assertEquals(6, com.codex.blacklight.apex.ApexMorphLimits.forStage(5, false).maxSkillSlots());
        assertEquals(2, com.codex.blacklight.apex.ApexMorphLimits.forStage(0, false).maxSkillSlots());
    }

    private static void assertHasPreset(String expectedId, List<CapturedSkill> skills) {
        assertTrue(skills.stream().anyMatch(s -> expectedId.equals(s.skillId())),
                "Expected preset " + expectedId + " in " + skills);
    }
}
