package com.codex.blacklight.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** Server-owned balance. Clients never choose damage multipliers. */
public final class CrossModCombatConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue DEFENSE, OFFENSE, TRUE_DAMAGE, REDUCE_PLAYER_ATTACKS, PROTECT_COMMON, LEGACY_ADVANTAGE, NATIVE_DIAGNOSTICS;
    public static final ForgeConfigSpec.BooleanValue APEX_PIERCE_DAMAGE_CAPS, IMMUNE_EXTERNAL_CONVERSION, FORCE_INFECT_EXTERNAL;
    public static final ForgeConfigSpec.BooleanValue CULTIVATION_NATIVE_HEALTH, CULTIVATION_INHERIT_ATTACK, CULTIVATION_TRUE_DAMAGE, CULTIVATION_LATE_BUDGET, CULTIVATION_NATIVE_HITS;
    public static final ForgeConfigSpec.DoubleValue INCOMING, OUTGOING, WINDOW_FRACTION, APEX_EXTERNAL_DAMAGE_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue WINDOW_TICKS;
    public static final ForgeConfigSpec.DoubleValue MOB_HIT_FRACTION;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> PLAYER_SKILL_BOSSES;
    private static final EntityRuleSet.Cache PLAYER_SKILL_RULES = new EntityRuleSet.Cache();

    public static boolean playerSkillBoss(net.minecraft.world.entity.EntityType<?> type) {
        return PLAYER_SKILL_RULES.matches(type, value(PLAYER_SKILL_BOSSES));
    }

    static {
        var b = new ForgeConfigSpec.Builder();
        PLAYER_SKILL_BOSSES = b.comment("Player skills use ordinary player hits and respect this boss's damage cap and invulnerability.",
                "Use an entity ID, namespace:* or #entity_type_tag. Keep the default tag to include the Apostle, Apollyon and Gaia.",
                "An empty list disables this compatibility rule. Players are always excluded.")
                .defineListAllowEmpty("playerSkillBosses", java.util.List.of("#blacklight:player_skill_bosses"),
                        v -> v instanceof String rule && validBossRule(rule));
        NATIVE_DIAGNOSTICS=b.comment("Keep one value-only native hit receipt per target for diagnostics: HP, absorption and supported reserve consumption. No tick logging, chunk scans, forced damage or foreign state writes.").define("nativeHitDiagnostics",false);
        DEFENSE = b.comment("Reduce external NPC attacks against Blacklight elites, active Prototypes and dropped Blacklight items. Player ownership and ordinary-fodder policies are separate.")
                .define("externalDefense", true);
        REDUCE_PLAYER_ATTACKS=b.comment("Legacy opt-in. Apply external damage reduction to player-owned attacks too, including pets and spells. Default false keeps other player classes and weapons viable.").define("reducePlayerOwnedAttacks",false);
        PROTECT_COMMON=b.comment("Legacy opt-in. Apply elite cross-mod anti-spike rules to ordinary infected fodder too. Default false.").define("protectCommonInfected",false);
        INCOMING = b.defineInRange("externalIncomingMultiplier", .25, 0, 1);
        WINDOW_FRACTION = b.comment("Maximum external damage per window, as a fraction of maximum health. Item entities accept at least one HP per window.")
                .defineInRange("externalWindowHealthFraction", .15, .01, 1);
        WINDOW_TICKS = b.defineInRange("externalWindowTicks", 10, 1, 200);
        MOB_HIT_FRACTION=b.comment("Single external-mod hit limit for Blacklight creatures only. Does not cap native player skills.")
                .defineInRange("externalMobSingleHitHealthFraction",.06,.001,1);
        LEGACY_ADVANTAGE=b.comment("Explicit opt-in for blanket cross-mod offense. Kept separate so old saved externalOffense=true configurations do not silently defeat ecosystem coexistence. Formal devastators and Bulletdive stay true damage independently.").define("legacyBlanketOffense",false);
        OFFENSE = b.comment("Enhance native Blacklight attacks against other mods' living entities, excluding players.")
                .define("externalOffense", false);
        OUTGOING = b.defineInRange("externalOutgoingMultiplier", 2D, 1D, 100D);
        TRUE_DAMAGE = b.comment("Native attacks bypass armor, resistance, enchantments and shields on external mobs. Does not bypass administrative invulnerability or cancel death events.")
                .define("externalTrueDamage", false);
        APEX_EXTERNAL_DAMAGE_MULTIPLIER = b.comment("Damage multiplier for Blacklight bosses and active Prototype players against external-mod non-player creatures.")
                .defineInRange("apexExternalDamageMultiplier", 6.0D, 1.0D, 100.0D);
        APEX_PIERCE_DAMAGE_CAPS = b.comment("Allow Blacklight bosses and active Prototype players to pierce external-mod per-hit damage caps and adaptation walls.")
                .define("apexPierceDamageCaps", true);
        IMMUNE_EXTERNAL_CONVERSION = b.comment("Grant Blacklight units and active Prototype players immunity to external parasite/infection/conversion debuffs and forced discard/lethal conversions.")
                .define("immuneExternalConversion", true);
        FORCE_INFECT_EXTERNAL = b.comment("Allow Blacklight virus infection to penetrate external mobs that reject standard MobEffects.")
                .define("forceInfectExternal", true);
        b.push("cultivationCompatibility");
        CULTIVATION_NATIVE_HEALTH = b.comment("Keep Xiaoxiang creatures and their infected hosts in native HP units, instead of adding Blacklight's fivefold display conversion. Existing mobs migrate while preserving health ratio; normal infection/evolution growth remains.")
                .define("nativeHealthUnits", true);
        CULTIVATION_INHERIT_ATTACK = b.comment("Inherit supported authored cultivation melee/technique bonuses when converting a creature. Does not copy spells or foreign capability data.")
                .define("inheritMeleeBonuses", true);
        CULTIVATION_NATIVE_HITS = b.comment("Let active Prototype native melee damage cultivation NPC/beast shields without their automatic melee repulsion. Does not multiply damage, bypass ordinary armor, affect player shields, or disable other mods' protections.")
                .define("nativeHitsBypassMobShield", true);
        CULTIVATION_TRUE_DAMAGE = b.comment("Allow native Blacklight true damage through cultivation NPC/beast Qi shields and flat body defense. Formal Devastator/Bulletdive true damage works independently of blanket external offense. Other attacks require explicit legacyBlanketOffense/externalOffense/externalTrueDamage. Player shields and scripted invulnerability remain intact.")
                .define("nativeTrueDamageBypassesMobQi", true);
        CULTIVATION_LATE_BUDGET = b.comment("For infected players who also cultivate, apply the existing cultivation-creature damage budget after their flat defenses, preventing an early two-point cap from being entirely subtracted. Does not bypass player shields or force a minimum hit.")
                .define("budgetAfterPlayerDefense", true);
        b.pop();
        SPEC = b.build();
    }
    static boolean validBossRule(String raw) {
        String text = raw.trim();
        if (text.startsWith("#")) text = text.substring(1);
        else if (text.endsWith(":*")) text = text.substring(0, text.length() - 1) + "entity";
        int separator = text.indexOf(':');
        return separator > 0 && separator < text.length() - 1
                && net.minecraft.resources.ResourceLocation.tryParse(text) != null;
    }

    public static <T> T value(ForgeConfigSpec.ConfigValue<T> setting) {
        return SPEC.isLoaded() ? setting.get() : setting.getDefault();
    }
    private CrossModCombatConfig() {}
}
