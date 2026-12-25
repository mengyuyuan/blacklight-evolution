package com.codex.blacklight.compat;

import com.codex.blacklight.combat.CrossModDamageRules;
import com.codex.blacklight.config.CrossModCombatConfig;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectCategory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ParasiteSupremacyTest {
    @Test
    void skipsOnlyTheVictimsOwnForwardingMethods() {
        var type = net.minecraft.world.entity.animal.Cow.class;
        String owner = type.getName();
        String base = type.getSuperclass().getName();
        assertTrue(ParasiteSupremacy.isEntityForwarder(type, owner, "remove", false));
        assertTrue(ParasiteSupremacy.isEntityForwarder(type, base, "m_142687_", false));
        assertTrue(ParasiteSupremacy.isEntityForwarder(type, owner, "m_21153_", true));
        assertFalse(ParasiteSupremacy.isEntityForwarder(type, owner, "remove", true));
        assertFalse(ParasiteSupremacy.isEntityForwarder(type, owner, "setHealth", false));
        assertFalse(ParasiteSupremacy.isEntityForwarder(type, owner, "assimilate", false));
        assertFalse(ParasiteSupremacy.isEntityForwarder(type, "third.party.Effect", "remove", false));
        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                owner+"#remove", "third.party.Effect#remove", "com.codex.blacklight.Cleanup#run"), false));
    }

    @Test
    void blocksCallOfTheHiveAndParasiteEffectsWhileAllowingVanillaAndBlacklight() {
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("srparasites:coth"), "effect.srparasites.coth", MobEffectCategory.HARMFUL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("srpc:call_of_the_hive"), "effect.srpc.call_of_the_hive", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("spore:mycelium_ef"), "effect.spore.mycelium", MobEffectCategory.HARMFUL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("epca:para_curse"), "effect.epca.para_curse", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("mutationcraft:mutagen_sickness"), "effect.mutationcraft.mutagen_sickness", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("sculkhorde:sculk_infected"), "effect.sculkhorde.sculk_infected", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("srpsystem:reborn"), "effect.srpsystem.reborn", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("phayriosisreborn:phayriosis"), "effect.phayriosisreborn.phayriosis", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("custommod:unknown_hex"), "effect.custommod.寄群之唤", MobEffectCategory.NEUTRAL, false));
        assertTrue(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("someothermod:stagger"), "effect.someothermod.stagger", MobEffectCategory.HARMFUL, true));

        assertFalse(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("minecraft:poison"), "effect.minecraft.poison", MobEffectCategory.HARMFUL, true));
        assertFalse(ParasiteSupremacy.isBlockedEffectId(
                ResourceLocation.tryParse("blacklight:blacklight_infection"), "effect.blacklight.blacklight_infection", MobEffectCategory.HARMFUL, true));
    }

    @Test
    void detectsParasiteNamespaces() {
        assertTrue(ParasiteSupremacy.isParasiteNamespace("srparasites"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("spore"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("phayriosis"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("phayriosisreborn"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("epca"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("mutationcraft"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("sculkhorde"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("srpsystem"));
        assertTrue(ParasiteSupremacy.isParasiteNamespace("surviveandrun"));
        assertFalse(ParasiteSupremacy.isParasiteNamespace("blacklight"));
        assertFalse(ParasiteSupremacy.isParasiteNamespace("minecraft"));
    }

    @Test
    void revelationTrueDamageKeepsItsOwnLethalCheckWithoutExemptingConversions() {
        String direct = "com.mega.revelationfix.util.entity.EntityActuallyHurt#";
        assertFalse(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.LivingEntity#m_21153_", direct + "actuallyHurt0",
                direct + "actuallyHurt"), true));
        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(direct + "actuallyHurt0"), false));
        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(direct + "convert"), true));
        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "com.other.example.EntityActuallyHurt#actuallyHurt0"), true));
    }

    @Test
    void blocksExternalDiscardAndDirectSetHealthButAllowsVanillaAndBlacklight() {
        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.Entity#remove",
                "net.minecraft.world.entity.Entity#discard",
                "com.dhanantry.scapeandrunparasites.entity.ai.misc.EntityParasiticScent#assimilate",
                "net.minecraft.server.level.ServerLevel#tick"
        ), false));

        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.LivingEntity#setHealth",
                "com.Harbinger.Spore.Effect.MyceliumEffect#applyEffectTick"
        ), true));

        assertFalse(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.LivingEntity#setHealth",
                "net.minecraft.world.entity.LivingEntity#actuallyHurt"
        ), true));

        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.Entity#remove",
                "com.codex.blacklight.entity.BlacklightSupremeHunter#remove",
                "net.minecraft.world.entity.Entity#discard",
                "com.fake.srparasites.FakeParasiteMod#tryForceDiscard"
        ), false));

        assertTrue(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.LivingEntity#setHealth",
                "com.codex.blacklight.entity.BlacklightHunter#setHealth",
                "com.fake.srparasites.FakeParasiteMod#tryForceSetHealthZero"
        ), true));

        assertFalse(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.Entity#remove",
                "net.minecraft.world.entity.Entity#discard",
                "com.codex.blacklight.infection.BlacklightInfectionSystem#publishReplacement"
        ), false));

        assertFalse(ParasiteSupremacy.isExternalConversionCaller(List.of(
                "net.minecraft.world.entity.Entity#remove",
                "net.minecraft.world.entity.Entity#discard",
                "net.minecraft.world.entity.Mob#checkDespawn"
        ), false));
    }

    @Test
    void defaultsGrantSixTimesApexOffenseAndImmunity() {
        assertEquals(6.0D, CrossModCombatConfig.APEX_EXTERNAL_DAMAGE_MULTIPLIER.getDefault(), 1e-6D);
        assertTrue(CrossModCombatConfig.APEX_PIERCE_DAMAGE_CAPS.getDefault());
        assertTrue(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION.getDefault());
        assertTrue(CrossModCombatConfig.FORCE_INFECT_EXTERNAL.getDefault());
        assertEquals(300.0F, CrossModDamageRules.multiply(50.0F, CrossModCombatConfig.value(CrossModCombatConfig.APEX_EXTERNAL_DAMAGE_MULTIPLIER)), 1e-4F);
    }
}
