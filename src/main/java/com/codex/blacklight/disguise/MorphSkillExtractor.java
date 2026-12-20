package com.codex.blacklight.disguise;

import com.codex.blacklight.disguise.CapturedSkill.SkillKind;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.CrossbowAttackMob;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.SpellcasterIllager;

/**
 * 6-layer skill and animation extractor from any living Mob:
 * 1. Preset Boss & iconic mod signatures (including infected host species inheritance)
 * 2. Generic RangedAttackMob / CrossbowAttackMob / SpellcasterIllager detection
 * 3. AI GoalSelector reflection discovery (without filtering modded combat goals)
 * 4. Brain BehaviorControl reflection discovery (Warden, Piglin, MutationCraft, modern AI mobs)
 * 5. Direct modded attack/ability method discovery
 * 6. Native melee (doHurtTarget) + SpeciesTrait fallback, pinning LMB at slot 0 and RMB at slot 1
 */
public final class MorphSkillExtractor {
    public enum SkillFamily {
        MELEE, EXPLODE, RANGED_GENERIC, ACID_SPIT, FIRE_BREATH, SONIC_ROAR,
        LEAP_POUNCE, CHARGE_DASH, BLINK, POTION_THROW, SPELL_SUMMON, SPELL_CAST,
        AOE_SLAM, SWOOP_DIVE, CLIMB, SWIM, FLAP, BUFF_HEAL, INFECT
    }

    private static final String[] PASSIVE_GOAL_MARKERS = {
        "floatgoal", "swimgoal", "randomswim", "lookat", "randomlook", "stroll", "wander", "panic",
        "avoid", "wateravoiding", "follow", "breed", "tempt",
        "eatblock", "eatgrass", "eating", "sitgoal", "sitwhen", "sitting", "sleep",
        "opendoor", "breakdoor", "hurtby", "nearestattackable", "ownerhurt", "defendvillage",
        "resetuniversalanger", "localtargetting", "flee", "movetowards", "restrictsun",
        "trade", "interactgoal", "keepdistance", "idlegoal",
        "layegg", "sniff", "harvest", "searchfor", "forage", "beg", "bask", "hide",
        "cooldown", "clearrecent", "findactive", "deliver", "revival", "ecology", "fireimmune",
        "pathfind", "random", "despawn", "dieafter", "targetattacker", "prioritytarget", "invalidatetarget",
        "hordetarget", "followtarget", "squad", "anchor", "raid",
        "beckon", "gather", "pickup", "place", "lightsource", "soundgoal", "movetarget",
        "climber", "bufferai", "consume", "remains", "develop", "spawning", "cure",
        "animaldeath", "animalhurt", "swinganimation", "invalidate", "focus", "goto",
        "hivecommand", "breakblock", "flyingwander", "wanderaround", "walktarget",
        "attacksequence", "sequence", "navigator", "transport"
    };

    private static final String[] COMBAT_GOAL_MARKERS = {
        "attack", "skill", "spell", "shoot", "cast", "leap", "dash", "slam", "roar",
        "charge", "bite", "spit", "summon", "breath", "strike", "smash", "jump", "explode",
        "laser", "beam", "claw", "web", "acid", "poison", "fire", "ice", "sonic",
        "ability", "special", "combo", "boss", "pounce", "howl", "orb", "spike", "lash",
        "spray", "swell", "rage", "hunt", "overrider", "devour", "dive", "throw", "grab",
        "burst", "buff", "infect", "blind", "sweep", "drop", "scatter", "hook",
        "ram", "stomp", "quake", "detonat", "teleport", "blink", "potion", "fang",
        "venom", "bile", "sludge", "shriek", "scream", "step", "lunge", "cleave",
        "aoe", "flamethrower", "barrage", "volley",
        "combat", "fight", "shot", "multishot", "minion", "clone", "stare", "constrict",
        "poke", "swing", "slash", "stab", "thrust", "punch", "kick", "uppercut",
        "vortex", "shudder", "burrow", "ambush", "parry", "guard", "shield", "whip",
        "thrash", "siphon", "plasma", "bomb", "missile", "rocket", "dagger", "blade",
        "sword", "axe", "hammer", "meteor", "storm", "nova", "wave", "shock",
        "thunder", "lightning", "frost", "freeze", "blizzard", "tornado", "cyclone",
        "void", "abyss", "shadow", "soul", "curse", "wither", "cannon", "mortar",
        "snipe", "snare", "trap", "latch", "drain", "feed", "enrage", "berserk",
        "frenzy", "warp", "rush", "tackle", "toss", "hurl", "fling", "launch",
        "rain", "eruption", "geyser", "pillar", "spire", "thorn", "inferno", "ember",
        "scorch", "magma", "lava", "gust", "boulder", "seismic", "tremor", "bellow",
        "pulse", "rupture", "rend", "reap", "spin", "whirl", "spiral", "finisher",
        "smite", "pound", "bash", "gore", "maul", "chomp", "jaw", "rake",
        "swipe", "grapple", "bind", "spew", "toxin", "plague", "blight", "corrupt",
        "heal", "aura", "ward", "barrier", "spawn", "revive", "ritual", "magic",
        "arcane", "channel", "bolt", "dart", "needle", "quill", "spear", "lance",
        "harpoon", "chain", "tendril", "tentacle", "tail", "wing", "horn", "headbutt",
        "trample", "roll", "screech"
    };

    private static final Set<String> EXACT_RANGED_PRESETS = Set.of(
        "preset:wither_skull", "preset:witch_potion", "preset:llama_spit",
        "preset:snowball_volley", "preset:shulker_bullet", "preset:blaze_volley",
        "preset:ghast_fireball", "preset:greene_orbs", "preset:supreme_throw",
        "preset:breeze_wind"
    );

    private static volatile Class<?> GECKO_CLASS;
    private static volatile boolean GECKO_PROBED;

    private MorphSkillExtractor() {}

    public static List<CapturedSkill> extract(Mob mob, boolean fullCapture, long keySeed) {
        return extract(mob, fullCapture, keySeed, null);
    }

    public static List<CapturedSkill> extract(Mob mob, boolean fullCapture, long keySeed, Collection<Goal> extraGoals) {
        if (mob == null) return List.of();
        int maxCount = MorphProfile.MAX_SKILLS;
        List<CapturedSkill> raw = new ArrayList<>(maxCount);
        Set<String> seenIds = new LinkedHashSet<>();
        Set<String> seenLabels = new LinkedHashSet<>();
        EnumSet<SkillFamily> seenFamilies = EnumSet.noneOf(SkillFamily.class);
        EnumSet<SkillFamily> seenGenericFamilies = EnumSet.noneOf(SkillFamily.class);
        Set<String> seenGoalClasses = new LinkedHashSet<>();

        String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        String hostTypeId = (mob instanceof BlacklightInfectedHost host && !host.speciesId().isBlank())
                ? host.speciesId()
                : typeId;
        boolean isGecko = hasGeckoEntity(mob);
        String animTag = isGecko ? ";gecko" : "";

        // 1. Exact presets (also inherits underlying host species)
        boolean matchedExactPreset = addExactPresets(mob, typeId, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
        if (!hostTypeId.equals(typeId)) {
            matchedExactPreset |= addExactPresets(mob, hostTypeId, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
        }

        boolean hasExactRanged = seenIds.stream().anyMatch(EXACT_RANGED_PRESETS::contains);
        boolean isVanilla = typeId.startsWith("minecraft:");

        if (isVanilla) {
            // 2. Generic Ranged / Spellcaster (skip if exact preset already covers it)
            if ((mob instanceof RangedAttackMob || mob instanceof CrossbowAttackMob) && !hasExactRanged) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("ranged_mob", "远程投射", SkillKind.RANGED_MOB, 20, 0, "performRangedAttack" + animTag));
            }
            if (mob instanceof SpellcasterIllager
                    && !seenFamilies.contains(SkillFamily.SPELL_CAST)
                    && !seenFamilies.contains(SkillFamily.SPELL_SUMMON)) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("spellcaster", "施法术式", SkillKind.ANIM_ACTION, 35, 0, "spellcaster" + animTag));
            }
            // 3. Real AI Goal reflection
            if (raw.size() < maxCount) {
                extractAiGoals(mob, extraGoals, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, hasExactRanged);
            }
            // 4. Brain BehaviorControl reflection
            if (raw.size() < maxCount) {
                extractBrainBehaviors(mob, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
            }
        } else if (!typeId.startsWith("blacklight:")) {
            // Our mobs use explicit player abilities. Their autonomous AI orchestrates
            // an entire encounter, not a single move the player can activate.
            // For modded mobs: prioritize real AI Goals, Brain behaviors, combat methods, and MCreator attack procedures BEFORE generic RangedAttackMob
            if (raw.size() < maxCount) {
                extractAiGoals(mob, extraGoals, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, hasExactRanged);
            }
            if (raw.size() < maxCount) {
                extractBrainBehaviors(mob, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
            }
            if (raw.size() < maxCount) {
                extractModdedAttackMethods(mob, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
            }
            if (raw.size() < maxCount) {
                extractMCreatorAttackProcedures(mob, animTag, maxCount, raw, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses);
            }
            if (raw.size() < maxCount && (mob instanceof RangedAttackMob || mob instanceof CrossbowAttackMob)
                    && !hasExactRanged && !seenFamilies.contains(SkillFamily.RANGED_GENERIC)) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("ranged_mob", "远程投射", SkillKind.RANGED_MOB, 20, 0, "performRangedAttack" + animTag));
            }
            if (raw.size() < maxCount && mob instanceof SpellcasterIllager
                    && !seenFamilies.contains(SkillFamily.SPELL_CAST)
                    && !seenFamilies.contains(SkillFamily.SPELL_SUMMON)) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("spellcaster", "施法术式", SkillKind.ANIM_ACTION, 35, 0, "spellcaster" + animTag));
            }
        }

        // 6. SpeciesTrait integration
        SpeciesTrait trait = SpeciesTrait.of(hostTypeId);
        if (trait == SpeciesTrait.NONE && !hostTypeId.equals(typeId)) {
            trait = SpeciesTrait.of(typeId);
        }
        if (trait != SpeciesTrait.NONE && raw.size() < maxCount) {
            tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, new CapturedSkill(
                    "trait:" + trait.id(),
                    traitDisplayName(trait),
                    SkillKind.SPECIES_TRAIT,
                    Math.max(10, trait.cooldown),
                    0,
                    trait.id()));
        }

        // 7. Modded archetype presets ONLY fill missing families when no exact preset matched
        if (!matchedExactPreset && raw.size() < maxCount) {
            String archetypeId = !hostTypeId.equals(typeId) && !isVanilla ? hostTypeId : typeId;
            if (!archetypeId.startsWith("minecraft:")) {
                for (CapturedSkill sk : archetypePresetsFor(archetypeId,
                        mob instanceof net.minecraft.world.entity.monster.Creeper,
                        mob instanceof net.minecraft.world.entity.monster.Spider,
                        mob instanceof net.minecraft.world.entity.animal.horse.AbstractHorse,
                        animTag)) {
                    if (raw.size() >= maxCount) break;
                    tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, sk);
                }
            }
        }

        // 8. Locomotion / size / generic modded fallback when no species or AI skill matched
        if (raw.isEmpty() && raw.size() < maxCount) {
            if (MorphBodyManager.isFlyingMorph(mob)) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("preset:phantom_swoop", "俯冲突袭", SkillKind.PRESET_BOSS, 45, 0, "phantom_swoop"));
            } else if (mob instanceof net.minecraft.world.entity.animal.WaterAnimal
                    || mob.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("preset:dolphin_dash", "激流冲刺", SkillKind.PRESET_BOSS, 35, 0, "dolphin_dash"));
            } else if (mob.getBbWidth() >= 1.35F || mob.getBbHeight() >= 2.25F) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("preset:mod_colossus_slam", "巨兽震地", SkillKind.PRESET_BOSS, 60, 0, "mod_colossus_slam" + animTag));
            } else if (!isVanilla) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill("preset:beast_pounce", "凶兽飞扑", SkillKind.PRESET_BOSS, 40, 0, "beast_pounce"));
            }
        }

        // 9. Native Melee LMB pin (skip if MELEE family already claimed e.g. horse_kick)
        if (!seenFamilies.contains(SkillFamily.MELEE) && seenIds.add("native_melee")) {
            CapturedSkill melee = new CapturedSkill("native_melee", "原生重击", SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget" + animTag);
            if (raw.size() >= maxCount && maxCount > 1) {
                raw.set(maxCount - 1, melee);
            } else if (raw.size() < maxCount) {
                raw.add(melee);
            }
            seenFamilies.add(SkillFamily.MELEE);
        }

        if (raw.size() > maxCount) {
            raw = new ArrayList<>(raw.subList(0, maxCount));
        }
        return orderSlotsLeftRight(MorphKeyPool.assignDefaultKeys(raw));
    }

    private static List<CapturedSkill> orderSlotsLeftRight(List<CapturedSkill> assigned) {
        if (assigned.size() <= 1) return assigned;
        List<CapturedSkill> ordered = new ArrayList<>(assigned.size());
        CapturedSkill left = null;
        CapturedSkill right = null;
        for (CapturedSkill sk : assigned) {
            if (left == null && sk.boundKeyCode() == MorphKeyPool.MOUSE_LEFT) left = sk;
            else if (right == null && sk.boundKeyCode() == MorphKeyPool.MOUSE_RIGHT) right = sk;
        }
        if (left != null) ordered.add(left);
        if (right != null) ordered.add(right);
        for (CapturedSkill sk : assigned) {
            if (sk != left && sk != right) ordered.add(sk);
        }
        return List.copyOf(ordered);
    }

    private static boolean addExactPresets(Mob mob, String typeId, String animTag, int maxCount,
                                           List<CapturedSkill> raw, Set<String> seenIds, Set<String> seenLabels,
                                           EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies, Set<String> seenGoalClasses) {
        if (mob instanceof com.codex.blacklight.entity.MilitarySoldier
                || mob instanceof com.codex.blacklight.entity.MilitaryUav) {
            var playerSkill = MorphIntrinsicSkills.skillFor(typeId);
            if (playerSkill != null) {
                tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, playerSkill);
                return true;
            }
        }
        switch (typeId) {
            case "minecraft:warden" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:warden_sonic_boom", "监守者音波", SkillKind.PRESET_BOSS, 100, "sonic_boom" + animTag);
            case "minecraft:wither" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:wither_skull", "凋灵头颅连射", SkillKind.PRESET_BOSS, 45, "wither_skull" + animTag);
            case "minecraft:ender_dragon" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:dragon_breath", "末影龙息弹", SkillKind.PRESET_BOSS, 70, "dragon_fireball" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:dragon_dive", "龙翼俯冲", SkillKind.PRESET_BOSS, 90, "dragon_dive" + animTag);
            }
            case "minecraft:evoker" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:evoker_fangs", "唤魔尖牙阵", SkillKind.PRESET_BOSS, 60, "evoker_fangs" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:evoker_vex", "召唤恼鬼", SkillKind.PRESET_BOSS, 180, "evoker_vex" + animTag);
            }
            case "minecraft:creeper" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:creeper_blast", "黑光可控爆破", SkillKind.PRESET_BOSS, 80, "creeper_blast");
            case "minecraft:blaze" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:blaze_volley", "烈焰弹幕", SkillKind.PRESET_BOSS, 45, "blaze_volley");
            case "minecraft:ghast" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:ghast_fireball", "高爆火球", SkillKind.PRESET_BOSS, 50, "ghast_fireball");
            case "minecraft:enderman" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:enderman_blink", "暗影闪烁", SkillKind.PRESET_BOSS, 30, "blink");
            case "minecraft:ravager" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:ravager_roar", "劫掠咆哮震荡", SkillKind.PRESET_BOSS, 90, "ravager_roar");
            case "minecraft:iron_golem" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:golem_uppercut", "铁傀儡掀飞砸击", SkillKind.PRESET_BOSS, 50, "golem_uppercut");
            case "minecraft:horse", "minecraft:donkey", "minecraft:mule",
                 "minecraft:skeleton_horse", "minecraft:zombie_horse", "minecraft:camel" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:horse_kick", "烈蹄猛踢", SkillKind.ANIM_ACTION, 12, "horse_kick");
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:horse_charge", "奔马践踏", SkillKind.PRESET_BOSS, 50, "horse_charge");
            }
            case "minecraft:spider", "minecraft:cave_spider" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:spider_web_leap", "蛛网飞扑", SkillKind.PRESET_BOSS, 45, "spider_web_leap");
            case "minecraft:wolf", "minecraft:fox", "minecraft:cat", "minecraft:ocelot" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:beast_pounce", "野兽扑咬", SkillKind.PRESET_BOSS, 40, "beast_pounce");
            case "minecraft:polar_bear", "minecraft:panda", "minecraft:hoglin", "minecraft:zoglin" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:beast_gore", "野性猛顶", SkillKind.PRESET_BOSS, 50, "beast_gore");
            case "minecraft:goat" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:goat_ram", "山羊冲顶", SkillKind.PRESET_BOSS, 55, "goat_ram");
            case "minecraft:llama", "minecraft:trader_llama" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:llama_spit", "羊驼吐沫", SkillKind.PRESET_BOSS, 25, "llama_spit");
            case "minecraft:guardian", "minecraft:elder_guardian" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:guardian_beam", "守卫者激光", SkillKind.PRESET_BOSS, 55, "guardian_beam");
            case "minecraft:squid", "minecraft:glow_squid" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:squid_ink", "墨汁喷雾", SkillKind.PRESET_BOSS, 60, "squid_ink");
            case "minecraft:dolphin" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:dolphin_dash", "海豚急冲", SkillKind.PRESET_BOSS, 35, "dolphin_dash");
            case "minecraft:shulker" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:shulker_bullet", "潜影追踪弹", SkillKind.PRESET_BOSS, 40, "shulker_bullet");
            case "minecraft:witch" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:witch_potion", "剧毒药水", SkillKind.PRESET_BOSS, 45, "witch_potion");
            case "minecraft:bee" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:bee_sting", "蜂刺突袭", SkillKind.PRESET_BOSS, 35, "bee_sting");
            case "minecraft:phantom" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:phantom_swoop", "幻翼俯冲", SkillKind.PRESET_BOSS, 45, "phantom_swoop");
            case "minecraft:snow_golem" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:snowball_volley", "连发雪球", SkillKind.PRESET_BOSS, 20, "snowball_volley");
            case "minecraft:breeze" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:breeze_wind", "旋风冲击弹", SkillKind.PRESET_BOSS, 30, "breeze_wind");
            case "blacklight:blacklight_hunter", "blacklight:hunter" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:hunter_pounce", "猎手飞扑", SkillKind.PRESET_BOSS, 60, "hunter_pounce" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:hunter_slam", "猎手震地", SkillKind.PRESET_BOSS, 80, "hunter_slam" + animTag);
            }
            case "blacklight:blacklight_supreme_hunter", "blacklight:supreme_hunter" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:supreme_spike", "至尊地刺爆发", SkillKind.PRESET_BOSS, 70, "supreme_spike" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:supreme_charge", "至尊冲撞突袭", SkillKind.PRESET_BOSS, 50, "supreme_charge" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:supreme_devastator", "黑光毁灭打击", SkillKind.PRESET_BOSS, 120, "supreme_devastator" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:supreme_throw", "至尊碎石投掷", SkillKind.PRESET_BOSS, 45, "supreme_throw" + animTag);
            }
            case "blacklight:goliath" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:goliath_eruption", "歌利亚震地冲击", SkillKind.PRESET_BOSS, 110, "goliath_eruption" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:goliath_charge", "歌利亚蛮牛冲锋", SkillKind.PRESET_BOSS, 80, "goliath_charge" + animTag);
            }
            case "blacklight:elizabeth_greene" -> {
                int greeneForm = (mob instanceof com.codex.blacklight.entity.EncounterMob em
                        && em.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE)
                        ? em.greeneMorphForm()
                        : 0;
                for (CapturedSkill sk : greenePhasePresets(greeneForm, animTag)) {
                    tryAdd(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, sk);
                }
            }
            case "blacklight:juggernaut" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:juggernaut_charge", "主宰盾冲", SkillKind.PRESET_BOSS, 70, "juggernaut_charge" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:juggernaut_hammer", "主宰重锤", SkillKind.PRESET_BOSS, 60, "juggernaut_hammer" + animTag);
            }
            case "blacklight:blacklight_hydra" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:hydra_lash", "九头蛇触须鞭挞", SkillKind.PRESET_BOSS, 50, "hydra_lash" + animTag);
            case "blacklight:blacklight_reaver" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:reaver_cross_slash", "猩红裂镰斩", SkillKind.PRESET_BOSS, 30, "reaver_cross_slash" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:reaver_pounce", "收割者飞扑", SkillKind.PRESET_BOSS, 55, "reaver_pounce" + animTag);
            }
            case "blacklight:blacklight_broodmother" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:broodmother_spore_burst", "腐化孢子爆", SkillKind.PRESET_BOSS, 65, "broodmother_spore_burst" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:broodmother_cocoon_toss", "活体孢囊投射", SkillKind.PRESET_BOSS, 55, "broodmother_cocoon_toss" + animTag);
            }
            case "blacklight:blacklight_amalgam" -> {
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:amalgam_seismic_slam", "千手裂地重击", SkillKind.PRESET_BOSS, 75, "amalgam_seismic_slam" + animTag);
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:amalgam_tendril_yank", "骸兽触须牵引", SkillKind.PRESET_BOSS, 50, "amalgam_tendril_yank" + animTag);
            }
            case "blacklight:blacklight_swarmer" ->
                addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:swarmer_leap", "织虫疾扑毒咬", SkillKind.PRESET_BOSS, 30, "swarmer_leap" + animTag);
            default -> {
                if (mob instanceof BlacklightInfectedHost host && host.isEvolved()) {
                    addPreset(raw, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, "preset:evolved_surge", "进化者异能爆发", SkillKind.PRESET_BOSS, 70, "evolved_surge" + animTag);
                }
                return false;
            }
        }
        return true;
    }

    public static List<CapturedSkill> greenePhasePresets(int greeneForm, String animTag) {
        String tag = animTag == null ? "" : animTag;
        return switch (Math.max(0, Math.min(2, greeneForm))) {
            case 1 -> List.of(
                    new CapturedSkill("preset:spider_pincer_scissors", "螯钳剪咬", SkillKind.NATIVE_MELEE, 14, 0, "spider_pincer_scissors" + tag),
                    new CapturedSkill("preset:spider_pain_beam", "痛苦射线", SkillKind.PRESET_BOSS, 75, 0, "spider_pain_beam" + tag),
                    new CapturedSkill("preset:spider_leg_spikes", "巨腿骨刺阵", SkillKind.PRESET_BOSS, 80, 0, "spider_leg_spikes" + tag),
                    new CapturedSkill("preset:spider_flesh_volley", "血肉爆囊齐射", SkillKind.PRESET_BOSS, 65, 0, "spider_flesh_volley" + tag),
                    new CapturedSkill("preset:spider_heavy_stamp", "八足震地重踏", SkillKind.PRESET_BOSS, 95, 0, "spider_heavy_stamp" + tag),
                    new CapturedSkill("preset:spider_devour_swallow", "巨口吞噬汲取", SkillKind.PRESET_BOSS, 110, 0, "spider_devour_swallow" + tag)
            );
            case 2 -> List.of(
                    new CapturedSkill("preset:goddess_palm_combo", "血肉巨掌连击", SkillKind.NATIVE_MELEE, 14, 0, "goddess_palm_combo" + tag),
                    new CapturedSkill("preset:goddess_gaze_vacuole", "目光空泡裂解", SkillKind.PRESET_BOSS, 95, 0, "goddess_gaze_vacuole" + tag),
                    new CapturedSkill("preset:goddess_needle_rain", "骨针暴雨", SkillKind.PRESET_BOSS, 60, 0, "goddess_needle_rain" + tag),
                    new CapturedSkill("preset:goddess_blood_surf", "猩红血浪", SkillKind.PRESET_BOSS, 75, 0, "goddess_blood_surf" + tag),
                    new CapturedSkill("preset:goddess_spike_field", "天罚地刺矩阵", SkillKind.PRESET_BOSS, 105, 0, "goddess_spike_field" + tag),
                    new CapturedSkill("preset:goddess_sonic_cry", "女神终焉尖啸", SkillKind.PRESET_BOSS, 130, 0, "goddess_sonic_cry" + tag)
            );
            default -> List.of(
                    new CapturedSkill("preset:greene_tendril_sweep", "触须横扫", SkillKind.NATIVE_MELEE, 12, 0, "greene_tendril_sweep" + tag),
                    new CapturedSkill("preset:greene_orbs", "腐化光球齐射", SkillKind.PRESET_BOSS, 55, 0, "greene_orbs" + tag),
                    new CapturedSkill("preset:greene_boulder_barrage", "岩块抛射", SkillKind.PRESET_BOSS, 70, 0, "greene_boulder_barrage" + tag),
                    new CapturedSkill("preset:greene_howl", "母体尖啸震荡", SkillKind.PRESET_BOSS, 110, 0, "greene_howl" + tag),
                    new CapturedSkill("preset:greene_feeding_roots", "嗜血根须汲取", SkillKind.PRESET_BOSS, 95, 0, "greene_feeding_roots" + tag),
                    new CapturedSkill("preset:greene_brood_call", "母巢感染召唤", SkillKind.PRESET_BOSS, 160, 0, "greene_brood_call" + tag)
            );
        };
    }

    private static boolean addPreset(List<CapturedSkill> out, int maxCount, Set<String> seenIds, Set<String> seenLabels,
                                     EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                     Set<String> seenGoalClasses,
                                     String id, String name, SkillKind kind, int cd, String meta) {
        return tryAdd(out, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                new CapturedSkill(id, name, kind, cd, 0, meta));
    }

    private static void add(List<CapturedSkill> out, Set<String> seen, String id, String name,
                            SkillKind kind, int cd, String meta) {
        if (seen.add(id)) {
            out.add(new CapturedSkill(id, name, kind, cd, 0, meta));
        }
    }

    static boolean isRealModSpecificSkill(CapturedSkill candidate) {
        if (candidate == null) return false;
        String meta = stripGeckoSuffix(candidate.meta());
        if (candidate.kind() == SkillKind.AI_GOAL) {
            String cls = stripGoalDiscriminator(meta);
            if (cls.isEmpty() || cls.startsWith("net.minecraft.")) return false;
            String simple = simpleClassName(cls);
            return !"RangedAttackGoal".equals(simple);
        }
        if (candidate.kind() == SkillKind.ANIM_ACTION) {
            if (meta.startsWith("method:")) {
                String mName = meta.substring("method:".length());
                return !mName.isEmpty() && !isBlockedVanillaMethodName(mName);
            }
            if (meta.startsWith("proc:")) return true;
            if (meta.startsWith("brain:")) {
                String cls = meta.substring("brain:".length());
                return !cls.isEmpty() && !cls.startsWith("net.minecraft.");
            }
        }
        return false;
    }

    private static boolean tryAdd(List<CapturedSkill> out, int maxCount,
                                  Set<String> seenIds, Set<String> seenLabels,
                                  EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                  Set<String> seenGoalClasses,
                                  CapturedSkill candidate) {
        if (candidate == null || out.size() >= maxCount) return false;
        String baseId = stripIndexSuffix(candidate.skillId());
        String normLabel = normalizeLabel(candidate.displayName());
        SkillFamily family = classifyFamily(candidate);
        boolean modSpecific = isRealModSpecificSkill(candidate);
        String metaNoGecko = stripGeckoSuffix(candidate.meta());
        String labelKey = normLabel;
        if (!labelKey.isEmpty() && candidate.kind() == SkillKind.AI_GOAL) {
            int atState = metaNoGecko.indexOf("@state=");
            if (atState > 0) {
                labelKey = labelKey + metaNoGecko.substring(atState);
            }
        }
        String goalKey = candidate.kind() == SkillKind.AI_GOAL ? metaNoGecko : "";

        if (seenIds.contains(baseId)) return false;
        if (!labelKey.isEmpty() && seenLabels.contains(labelKey)) return false;
        if (family != null && seenFamilies.contains(family)) {
            if (!modSpecific || seenGenericFamilies.contains(family)) {
                return false;
            }
        }
        if (!goalKey.isEmpty() && seenGoalClasses.contains(goalKey)) return false;

        seenIds.add(baseId);
        if (!labelKey.isEmpty()) seenLabels.add(labelKey);
        if (family != null) {
            seenFamilies.add(family);
            if (!modSpecific) {
                seenGenericFamilies.add(family);
            }
        }
        if (!goalKey.isEmpty()) seenGoalClasses.add(goalKey);
        out.add(candidate);
        return true;
    }

    public static List<CapturedSkill> deduplicateSkills(List<CapturedSkill> skills) {
        if (skills == null || skills.isEmpty()) return List.of();
        List<CapturedSkill> out = new ArrayList<>(skills.size());
        Set<String> seenIds = new LinkedHashSet<>();
        Set<String> seenLabels = new LinkedHashSet<>();
        EnumSet<SkillFamily> seenFamilies = EnumSet.noneOf(SkillFamily.class);
        EnumSet<SkillFamily> seenGenericFamilies = EnumSet.noneOf(SkillFamily.class);
        Set<String> seenGoalClasses = new LinkedHashSet<>();
        for (CapturedSkill sk : skills) {
            tryAdd(out, Integer.MAX_VALUE, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses, sk);
        }
        return List.copyOf(out);
    }

    public static boolean needsSkillRefresh(List<CapturedSkill> existing) {
        if (existing == null || existing.isEmpty()) return true;
        for (CapturedSkill s : existing) {
            if (s == null) return true;
            if (isLegacyPlainMeleeSkill(s)) return true;
            if (hasLegacyIndexSuffix(s.skillId())) return true;
            if (s.kind() == SkillKind.AI_GOAL) {
                String rawMeta = stripGeckoSuffix(s.meta());
                boolean hasDiscriminator = rawMeta.contains("@anim=") || rawMeta.contains("@state=");
                String cls = stripGoalDiscriminator(rawMeta);
                String simple = simpleClassName(cls);
                if (simple.matches(".*\\$\\d+")) {
                    String baseId = stripIndexSuffix(s.skillId());
                    if (baseId.startsWith("goal:") && baseId.length() > "goal:".length()) {
                        simple = baseId.substring("goal:".length());
                    }
                }
                if (isIgnoredGoal(cls, simple) || (!hasDiscriminator && isPlainMeleeGoal(null, cls, simple))) {
                    return true;
                }
            } else if (s.kind() == SkillKind.ANIM_ACTION && s.meta() != null) {
                String meta = stripGeckoSuffix(s.meta());
                if (meta.startsWith("method:")) {
                    String mName = meta.substring("method:".length());
                    if (isBlockedVanillaMethodName(mName)) {
                        return true;
                    }
                } else if (meta.startsWith("brain:")) {
                    String cls = meta.substring("brain:".length());
                    String simple = simpleClassName(cls);
                    if (isPlainMeleeGoal(null, cls, simple) || isIgnoredGoal(cls, simple)) {
                        return true;
                    }
                }
            }
        }
        return deduplicateSkills(existing).size() < existing.size();
    }

    static String stripIndexSuffix(String skillId) {
        if (skillId == null) return "";
        int hash = skillId.lastIndexOf('#');
        if (hash > 0 && hash + 1 < skillId.length()) {
            String tail = skillId.substring(hash + 1);
            if (tail.matches("\\d+")) return skillId.substring(0, hash);
        }
        return skillId;
    }

    private static boolean hasLegacyIndexSuffix(String skillId) {
        return skillId != null && !stripIndexSuffix(skillId).equals(skillId);
    }

    private static String stripGeckoSuffix(String meta) {
        if (meta == null) return "";
        return meta.endsWith(";gecko") ? meta.substring(0, meta.length() - ";gecko".length()) : meta;
    }

    static String stripGoalDiscriminator(String meta) {
        String s = stripGeckoSuffix(meta);
        int atAnim = s.indexOf("@anim=");
        if (atAnim > 0) return s.substring(0, atAnim);
        int atState = s.indexOf("@state=");
        if (atState > 0) return s.substring(0, atState);
        return s;
    }

    static String innermostNamedClass(String clsName) {
        if (clsName == null || clsName.isEmpty()) return "";
        int dot = clsName.lastIndexOf('.');
        String simple = dot >= 0 ? clsName.substring(dot + 1) : clsName;
        String[] parts = simple.split("\\$");
        for (int i = parts.length - 1; i >= 0; i--) {
            String p = parts[i];
            if (!p.isEmpty() && !p.matches("\\d+")) return p;
        }
        return simple;
    }

    private static String classifyClassToken(String clsName) {
        if (clsName == null || clsName.isEmpty()) return "";
        int dot = clsName.lastIndexOf('.');
        String simple = dot >= 0 ? clsName.substring(dot + 1) : clsName;
        String[] parts = simple.split("\\$");
        if (parts.length == 2 && parts[1].matches("\\d+")) return "";
        for (int i = parts.length - 1; i >= 0; i--) {
            String p = parts[i];
            if (!p.isEmpty() && !p.matches("\\d+")) return p;
        }
        return "";
    }

    private static String simpleClassName(String clsName) {
        if (clsName == null || clsName.isEmpty()) return "";
        int dot = clsName.lastIndexOf('.');
        String simple = dot >= 0 ? clsName.substring(dot + 1) : clsName;
        int dollar = simple.lastIndexOf('$');
        if (dollar >= 0 && dollar + 1 < simple.length()) {
            String inner = simple.substring(dollar + 1);
            if (!inner.matches("\\d+")) simple = inner;
        }
        return simple;
    }

    static String normalizeLabel(String label) {
        if (label == null || label.isEmpty()) return "";
        String s = label.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}]+", "");
        boolean changed = true;
        while (changed && !s.isEmpty()) {
            changed = false;
            if (s.endsWith("legacy") && s.length() > 6) { s = s.substring(0, s.length() - 6); changed = true; }
            else if (s.endsWith("goal") && s.length() > 4) { s = s.substring(0, s.length() - 4); changed = true; }
            else if (s.endsWith("step") && s.length() > 4) { s = s.substring(0, s.length() - 4); changed = true; }
            else if (s.endsWith("attack") && s.length() > 6) { s = s.substring(0, s.length() - 6); changed = true; }
            else if (Character.isDigit(s.charAt(s.length() - 1)) && s.length() > 1) { s = s.substring(0, s.length() - 1); changed = true; }
        }
        return s;
    }

    public static SkillFamily classifyFamily(CapturedSkill skill) {
        if (skill == null) return null;
        return classifyText(stripIndexSuffix(skill.skillId()), skill.displayName(), stripGoalDiscriminator(skill.meta()), skill.kind());
    }

    private static SkillFamily classifyText(String id, String name, String meta, SkillKind kind) {
        String idLow = id == null ? "" : id.toLowerCase(Locale.ROOT);
        if (kind == SkillKind.NATIVE_MELEE || "preset:horse_kick".equals(idLow) || "native_melee".equals(idLow)) {
            return SkillFamily.MELEE;
        }
        // "brood" is the species name in these two exact ids. The generic
        // summon heuristic would collapse the pod throw into the AoE burst.
        if ("preset:broodmother_spore_burst".equals(idLow)) return SkillFamily.AOE_SLAM;
        if ("preset:broodmother_cocoon_toss".equals(idLow)) return SkillFamily.RANGED_GENERIC;
        if ("trait:climb".equals(idLow)) return SkillFamily.CLIMB;
        if ("trait:swim".equals(idLow)) return SkillFamily.SWIM;
        if ("trait:flap".equals(idLow)) return SkillFamily.FLAP;

        String metaToken = (kind == SkillKind.AI_GOAL)
                ? classifyClassToken(meta)
                : (meta != null && meta.startsWith("brain:"))
                        ? classifyClassToken(meta.substring("brain:".length()))
                        : (meta == null ? "" : meta);
        String combined = (idLow + " " + (name == null ? "" : name) + " " + metaToken).toLowerCase(Locale.ROOT);
        if ("preset:creeper_blast".equals(idLow) || "trait:explode".equals(idLow)
                || containsAny(combined, "swell", "explod", "detonat", "selfdestruct")) {
            return SkillFamily.EXPLODE;
        }
        if ("preset:mod_acid_spit".equals(idLow) || "preset:llama_spit".equals(idLow)
                || containsAny(combined, "acid", "spit", "bile", "venom", "sludge", "toxic")) {
            return SkillFamily.ACID_SPIT;
        }
        if ("preset:blaze_volley".equals(idLow) || "preset:ghast_fireball".equals(idLow)
                || "preset:dragon_breath".equals(idLow) || "trait:fireball".equals(idLow)
                || containsAny(combined, "fireball", "flamethrower", "flamespray", "blaze", "pyro", "breath")) {
            return SkillFamily.FIRE_BREATH;
        }
        if ("preset:warden_sonic_boom".equals(idLow) || "preset:mod_sonic_shriek".equals(idLow)
                || "preset:ravager_roar".equals(idLow) || "preset:greene_howl".equals(idLow)
                || containsAny(combined, "sonic", "shriek", "roar", "howl", "scream")) {
            return SkillFamily.SONIC_ROAR;
        }
        if ("preset:witch_potion".equals(idLow) || combined.contains("potion")) {
            return SkillFamily.POTION_THROW;
        }
        if ("preset:enderman_blink".equals(idLow) || "trait:blink".equals(idLow)
                || containsAny(combined, "blink", "teleport")) {
            return SkillFamily.BLINK;
        }
        if ("preset:evoker_vex".equals(idLow)
                || containsAny(combined, "summon", "reinforce", "brood", "vigilcall")) {
            return SkillFamily.SPELL_SUMMON;
        }
        if ("preset:evoker_fangs".equals(idLow) || "spellcaster".equals(idLow)
                || containsAny(combined, "evokerattackspell", "evokercastingspell", "fang", "spellcaster")) {
            return SkillFamily.SPELL_CAST;
        }
        if ("preset:spider_web_leap".equals(idLow) || "preset:beast_pounce".equals(idLow)
                || "preset:hunter_pounce".equals(idLow) || "trait:leap".equals(idLow)
                || containsAny(combined, "leap", "pounce", "lunge")) {
            return SkillFamily.LEAP_POUNCE;
        }
        if ("preset:horse_charge".equals(idLow) || "preset:goliath_charge".equals(idLow)
                || "preset:juggernaut_charge".equals(idLow) || "preset:supreme_charge".equals(idLow)
                || "preset:dolphin_dash".equals(idLow) || "preset:goat_ram".equals(idLow)
                || (containsAny(combined, "charge") && !containsAny(combined, "overcharge", "discharge", "recharge"))
                || containsAny(combined, "ramming", "ramattack", "headram", "chargeram", "ramtarget", "prepareram", "dash")) {
            return SkillFamily.CHARGE_DASH;
        }
        if ("preset:mod_colossus_slam".equals(idLow) || "preset:hunter_slam".equals(idLow)
                || "preset:goliath_eruption".equals(idLow) || "preset:golem_uppercut".equals(idLow)
                || "preset:juggernaut_hammer".equals(idLow)
                || containsAny(combined, "aoemelee", "slam", "smash", "stomp", "quake", "eruption")) {
            return SkillFamily.AOE_SLAM;
        }
        if ("preset:phantom_swoop".equals(idLow) || "preset:dragon_dive".equals(idLow)
                || containsAny(combined, "swoop", "dive", "sweepattack", "flyanddrop")) {
            return SkillFamily.SWOOP_DIVE;
        }
        if (("ranged_mob".equals(idLow) || "trait:arrow".equals(idLow)
                || "preset:trooper_strike".equals(idLow) || "preset:heavy_strike".equals(idLow)
                || "preset:mod_spine_volley".equals(idLow) || "preset:snowball_volley".equals(idLow)
                || containsAny(combined, "rangedattack", "rangedbow", "rangedcrossbow", "shooterattack", "performrangedattack"))
                && !containsAny(combined, "scatter", "aerial", "acid", "potion", "wither_skull", "shulker_bullet", "greene_orbs", "supreme_throw", "breeze_wind")) {
            return SkillFamily.RANGED_GENERIC;
        }
        return null;
    }

    public static List<Goal> expandGoalTree(Collection<Goal> roots) {
        if (roots == null || roots.isEmpty()) return List.of();
        List<Goal> out = new ArrayList<>();
        IdentityHashMap<Goal, Boolean> visited = new IdentityHashMap<>();
        for (Goal root : roots) {
            if (root != null && out.size() < 32) {
                expandGoalRecursive(root, out, visited, 0);
            }
        }
        return out;
    }

    private static void expandGoalRecursive(Goal goal, List<Goal> out, IdentityHashMap<Goal, Boolean> visited, int depth) {
        if (goal == null || out.size() >= 32 || visited.put(goal, Boolean.TRUE) != null) return;
        if (depth >= 2) {
            out.add(goal);
            return;
        }
        List<Goal> children = discoverChildGoals(goal);
        if (!children.isEmpty()) {
            for (Goal child : children) {
                if (out.size() >= 32) break;
                expandGoalRecursive(child, out, visited, depth + 1);
            }
            return;
        }
        out.add(goal);
    }

    private static final Map<Class<?>, List<Field>> CHILD_GOAL_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Method>> MODDED_ATTACK_METHODS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<Method>> GOAL_ANIM_METHOD = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Field>> GOAL_ANIM_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Field>> GOAL_STATE_FIELDS = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> JAR_PROCEDURE_CLASSES = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<String>> ENTITY_MCREATOR_PROCS = new ConcurrentHashMap<>();
    private static final Set<String> VANILLA_MOB_METHOD_SIGS = computeVanillaMobMethodSigs();
    private static final Set<String> BLOCKED_VANILLA_METHOD_NAMES = Set.of(
            "aistep", "customserveraistep", "serveraistep", "basetick", "tick", "travel",
            "push", "pushentities", "dopush", "knockback", "remove", "discard", "kill",
            "hurt", "die", "jumpfromground", "jumpinliquid", "jumpoutofliquid", "swing",
            "playstepsound", "makestuckinblock", "spawnanim", "fireimmune", "blockusingshield",
            "doautoattackontouch", "spawnsprintparticle", "tickdeath", "startsleeping",
            "stopsleeping", "stopsitting", "awardkillscore", "dropcustomdeathloot",
            "dropfromloottable", "animatehurt", "handlestatus", "handleevent"
    );

    private static Set<String> computeVanillaMobMethodSigs() {
        Set<String> sigs = new java.util.HashSet<>();
        try {
            Class<?>[] vanillaBases = {
                Mob.class,
                net.minecraft.world.entity.LivingEntity.class,
                net.minecraft.world.entity.Entity.class
            };
            for (Class<?> vc : vanillaBases) {
                for (Method m : vc.getMethods()) {
                    if (m.getDeclaringClass() != Object.class) {
                        sigs.add(m.getName() + "#" + m.getParameterCount());
                    }
                }
                for (Method m : vc.getDeclaredMethods()) {
                    sigs.add(m.getName() + "#" + m.getParameterCount());
                }
            }
        } catch (Throwable ignored) {}
        return sigs.isEmpty() ? Set.of() : Set.copyOf(sigs);
    }

    static boolean isBlockedVanillaMethodName(String methodName) {
        if (methodName == null || methodName.isEmpty()) return true;
        String lower = methodName.toLowerCase(Locale.ROOT);
        if (BLOCKED_VANILLA_METHOD_NAMES.contains(lower)) return true;
        return VANILLA_MOB_METHOD_SIGS.contains(methodName + "#0")
                || VANILLA_MOB_METHOD_SIGS.contains(methodName + "#1");
    }

    static Object extractGoalAnimation(Goal goal) {
        if (goal == null) return null;
        try {
            var optM = GOAL_ANIM_METHOD.computeIfAbsent(goal.getClass(), cls -> {
                for (Class<?> c = cls; c != null && c != Goal.class && c != Object.class; c = c.getSuperclass()) {
                    try {
                        Method m = c.getDeclaredMethod("getAnimation");
                        if (m.getParameterCount() == 0 && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                    } catch (Throwable ignored) {}
                }
                return java.util.Optional.empty();
            });
            if (optM.isPresent()) {
                Object val = optM.get().invoke(goal);
                if (isValidAnimationObject(val)) return val;
            }
            for (Field f : GOAL_ANIM_FIELDS.computeIfAbsent(goal.getClass(), cls -> {
                List<Field> found = new ArrayList<>();
                for (Class<?> c = cls; c != null && c != Goal.class && c != Object.class; c = c.getSuperclass()) {
                    try {
                        for (Field df : c.getDeclaredFields()) {
                            if (java.lang.reflect.Modifier.isStatic(df.getModifiers())) continue;
                            if (df.getType().getSimpleName().toLowerCase(Locale.ROOT).contains("animation")) {
                                df.setAccessible(true);
                                found.add(df);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                return found.isEmpty() ? List.of() : List.copyOf(found);
            })) {
                Object val = f.get(goal);
                if (isValidAnimationObject(val)) return val;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isValidAnimationObject(Object val) {
        if (val == null) return false;
        String str = String.valueOf(val).toUpperCase(Locale.ROOT);
        return !str.equals("NONE") && !str.equals("NO_ANIMATION") && !str.equals("EMPTY");
    }

    static String resolveAnimationFieldName(Class<?> mobClass, Object animObj) {
        if (mobClass == null || animObj == null) return null;
        try {
            for (Class<?> c = mobClass; c != null && !c.getName().startsWith("net.minecraft.") && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        if (f.get(null) == animObj) {
                            return f.getName();
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static int extractGoalAttackState(Goal goal) {
        if (goal == null) return -1;
        try {
            for (Field f : GOAL_STATE_FIELDS.computeIfAbsent(goal.getClass(), cls -> {
                List<Field> found = new ArrayList<>();
                for (Class<?> c = cls; c != null && c != Goal.class && c != Object.class; c = c.getSuperclass()) {
                    try {
                        for (Field df : c.getDeclaredFields()) {
                            if (java.lang.reflect.Modifier.isStatic(df.getModifiers()) || df.getType() != int.class) continue;
                            String n = df.getName().toLowerCase(Locale.ROOT);
                            if ("attackstate".equals(n) || "attack_state".equals(n)
                                    || "actionstate".equals(n) || "action_state".equals(n)
                                    || "movestate".equals(n) || "stateid".equals(n)) {
                                df.setAccessible(true);
                                found.add(df);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                return found.isEmpty() ? List.of() : List.copyOf(found);
            })) {
                int val = f.getInt(goal);
                if (val > 0) return val;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    static String goalKey(Mob mob, Goal goal) {
        if (goal == null) return "";
        String clsName = goal.getClass().getName();
        Object anim = extractGoalAnimation(goal);
        String animName = (mob != null && anim != null) ? resolveAnimationFieldName(mob.getClass(), anim) : null;
        if (animName != null) {
            return clsName + "@anim=" + animName;
        }
        int st = extractGoalAttackState(goal);
        if (st > 0) {
            return clsName + "@state=" + st;
        }
        return clsName;
    }

    static boolean isPassiveAnimationName(String animName) {
        if (animName == null || animName.isEmpty()) return false;
        String up = animName.toUpperCase(Locale.ROOT);
        return containsAny(up, "DEATH", "DIE", "IDLE", "WALK", "RUN", "HURT", "SLEEP", "SIT",
                "SPAWN", "AWAKEN", "STAGGER", "STUN", "DISSOLVE", "PHASE", "FLINCH");
    }

    static boolean hasStructuralCombatSignal(Mob mob, Goal goal, String clsName) {
        if (goal == null || clsName == null || clsName.startsWith("net.minecraft.") || clsName.startsWith("com.codex.blacklight.")) {
            return false;
        }
        Object anim = extractGoalAnimation(goal);
        if (anim != null) {
            String animName = mob != null ? resolveAnimationFieldName(mob.getClass(), anim) : null;
            return animName == null || !isPassiveAnimationName(animName);
        }
        return extractGoalAttackState(goal) > 0;
    }

    static String formatAnimationFieldName(String fieldName) {
        if (fieldName == null || fieldName.isEmpty()) return "模组招式";
        String s = fieldName;
        if (s.startsWith("ACTION_") && s.length() > 7) s = s.substring(7);
        else if (s.startsWith("ANIM_") && s.length() > 5) s = s.substring(5);
        if (s.endsWith("_ANIMATION") && s.length() > 10) s = s.substring(0, s.length() - 10);
        else if (s.endsWith("_ANIM") && s.length() > 5) s = s.substring(0, s.length() - 5);
        String[] parts = s.split("_+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) {
                sb.append(p.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        String res = sb.toString().trim();
        if (res.length() > 24) res = res.substring(0, 24).trim();
        return res.isEmpty() ? "模组招式" : res;
    }

    private static List<Field> collectChildGoalFields(Class<?> root) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> c = root; c != null && c != Goal.class && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> ft = f.getType();
                    if (!Collection.class.isAssignableFrom(ft) && (!ft.isArray() || !Goal.class.isAssignableFrom(ft.getComponentType()))) {
                        continue;
                    }
                    try {
                        f.setAccessible(true);
                        fields.add(f);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
        return fields.isEmpty() ? List.of() : List.copyOf(fields);
    }

    private static List<Goal> discoverChildGoals(Goal composite) {
        List<Goal> children = new ArrayList<>();
        try {
            for (Field f : CHILD_GOAL_FIELDS.computeIfAbsent(composite.getClass(), MorphSkillExtractor::collectChildGoalFields)) {
                try {
                    Object val = f.get(composite);
                    if (val instanceof Collection<?> col) {
                        for (Object elem : col) {
                            if (elem instanceof Goal child && child != composite) {
                                children.add(child);
                                if (children.size() >= 12) return children;
                            }
                        }
                    } else if (val instanceof Goal[] arr) {
                        for (Goal child : arr) {
                            if (child != null && child != composite) {
                                children.add(child);
                                if (children.size() >= 12) return children;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return children;
    }

    private static List<Goal> collectGoals(Mob mob, Collection<Goal> extraGoals) {
        IdentityHashMap<Goal, Boolean> uniq = new IdentityHashMap<>();
        List<Goal> roots = new ArrayList<>();
        try {
            Set<WrappedGoal> goals = mob.goalSelector.getAvailableGoals();
            if (goals != null) {
                for (WrappedGoal wg : goals) {
                    Goal g = wg != null ? wg.getGoal() : null;
                    if (g != null && uniq.put(g, Boolean.TRUE) == null) roots.add(g);
                }
            }
        } catch (Throwable ignored) {}
        if (extraGoals != null) {
            for (Goal g : extraGoals) {
                if (g != null && uniq.put(g, Boolean.TRUE) == null) roots.add(g);
            }
        }
        return roots;
    }

    private static void extractAiGoals(Mob mob, Collection<Goal> extraGoals, String animTag, int maxCount,
                                       List<CapturedSkill> out, Set<String> seenIds, Set<String> seenLabels,
                                       EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                       Set<String> seenGoalClasses, boolean skipGenericRanged) {
        try {
            List<Goal> goals = expandGoalTree(collectGoals(mob, extraGoals));
            if (goals.isEmpty()) return;
            Map<String, Integer> classCounts = new java.util.HashMap<>();
            for (Goal g : goals) {
                if (g != null) {
                    classCounts.merge(g.getClass().getName(), 1, Integer::sum);
                }
            }
            for (Goal goal : goals) {
                if (out.size() >= maxCount) break;
                if (goal == null) continue;
                if (skipGenericRanged && (goal instanceof net.minecraft.world.entity.ai.goal.RangedAttackGoal
                        || goal instanceof net.minecraft.world.entity.ai.goal.RangedBowAttackGoal
                        || goal instanceof net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal)) {
                    continue;
                }
                String clsName = goal.getClass().getName();
                String simple = goal.getClass().getSimpleName();
                if (simple.isEmpty()) {
                    Class<?> sup = goal.getClass().getSuperclass();
                    if (sup != null && sup != Goal.class && sup != Object.class && !sup.getSimpleName().isEmpty()) {
                        simple = sup.getSimpleName();
                    } else {
                        simple = simpleClassName(clsName);
                    }
                }
                if (mob instanceof RangedAttackMob && "RangedAttackGoal".equals(simple)
                        && !clsName.startsWith("net.minecraft.") && !clsName.startsWith("com.codex.blacklight.")) {
                    continue;
                }
                if (isPlainMeleeGoal(goal, clsName, simple)) continue;
                if (isIgnoredGoal(clsName, simple)) continue;
                boolean keywordMatch = looksLikeCombatGoal(clsName, simple);
                boolean structuralMatch = hasStructuralCombatSignal(mob, goal, clsName);
                if (!keywordMatch && !structuralMatch) continue;

                String gKey = goalKey(mob, goal);
                Object anim = extractGoalAnimation(goal);
                String animName = anim != null ? resolveAnimationFieldName(mob.getClass(), anim) : null;
                if (animName != null && isPassiveAnimationName(animName)) {
                    continue;
                }
                int state = extractGoalAttackState(goal);
                boolean multiInstance = classCounts.getOrDefault(clsName, 1) > 1;
                boolean useAnimLabel = animName != null && (multiInstance
                        || simple.toLowerCase(Locale.ROOT).contains("animationgoal")
                        || simple.matches(".*\\$\\d+"));

                String skillId;
                String label;
                if (useAnimLabel) {
                    skillId = "goal:" + sanitizeId(animName);
                    label = formatAnimationFieldName(animName);
                } else if (state > 0 && multiInstance) {
                    skillId = "goal:" + sanitizeId(simple + "_s" + state);
                    label = formatGoalName(simple) + " " + state;
                } else {
                    skillId = "goal:" + sanitizeId(simple);
                    label = formatGoalName(simple);
                }
                if (label.length() > 24) label = label.substring(0, 24).trim();

                String meta = gKey;
                if (meta.length() + animTag.length() <= CapturedSkill.MAX_META_LEN) {
                    meta = meta + animTag;
                } else if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    meta = meta.substring(0, CapturedSkill.MAX_META_LEN);
                }
                tryAdd(out, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill(skillId, label, SkillKind.AI_GOAL, 60, 0, meta));
            }
        } catch (Throwable ignored) {
            // Unruly external mod Goal implementations must never break capture.
        }
    }

    private static void extractBrainBehaviors(Mob mob, String animTag, int maxCount,
                                              List<CapturedSkill> out, Set<String> seenIds, Set<String> seenLabels,
                                              EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                              Set<String> seenGoalClasses) {
        try {
            for (String clsName : MorphBodyManager.discoverBrainBehaviorClasses(mob)) {
                if (out.size() >= maxCount) break;
                String simple = simpleClassName(clsName);
                if (isPlainMeleeGoal(null, clsName, simple)) continue;
                if (isIgnoredGoal(clsName, simple)) continue;
                if (!looksLikeCombatGoal(clsName, simple)) continue;
                String skillId = "brain:" + sanitizeId(simple);
                String label = formatGoalName(simple);
                String meta = "brain:" + clsName;
                if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    meta = meta.substring(0, CapturedSkill.MAX_META_LEN);
                }
                tryAdd(out, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill(skillId, label, SkillKind.ANIM_ACTION, 45, 0, meta));
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isBlockedStartMethod(String lower) {
        return "startseenbyplayer".equals(lower) || "startriding".equals(lower)
                || "startsleeping".equals(lower) || "startusingitem".equals(lower)
                || "startautospinattack".equals(lower) || "startpersistentangertimer".equals(lower)
                || "startfallflying".equals(lower) || "startfollowing".equals(lower)
                || "startopen".equals(lower) || lower.startsWith("startdeath")
                || lower.startsWith("starttransientaction") || lower.startsWith("startreviv")
                || lower.startsWith("startlook") || lower.startsWith("startwalk")
                || lower.startsWith("startmove") || lower.startsWith("startidle");
    }

    static List<Method> collectModdedAttackMethods(Class<?> mobCls) {
        return collectModdedAttackMethods(mobCls, true);
    }

    static List<Method> collectModdedAttackMethods(Class<?> mobCls, boolean skipBlacklightPkg) {
        List<Method> result = new ArrayList<>();
        Set<String> seenMethodNames = new LinkedHashSet<>();
        try {
            for (Method m : mobCls.getMethods()) {
                Class<?> decl = m.getDeclaringClass();
                String declName = decl.getName();
                if (decl == Object.class || declName.startsWith("net.minecraft.")
                        || (skipBlacklightPkg && declName.startsWith("com.codex.blacklight."))) continue;
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                int pCount = m.getParameterCount();
                if (pCount > 1) continue;
                if (pCount == 1) {
                    Class<?> p0 = m.getParameterTypes()[0];
                    if (!net.minecraft.world.entity.Entity.class.isAssignableFrom(p0)) {
                        continue;
                    }
                }
                Class<?> ret = m.getReturnType();
                if (ret != void.class && ret != boolean.class) {
                    continue;
                }
                String name = m.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (VANILLA_MOB_METHOD_SIGS.contains(name + "#" + pCount)
                        || BLOCKED_VANILLA_METHOD_NAMES.contains(lower)
                        || "performrangedattack".equals(lower) || "dohurttarget".equals(lower)
                        || "attack".equals(lower) || "meleeattack".equals(lower)
                        || lower.startsWith("get") || lower.startsWith("set") || lower.startsWith("is")
                        || lower.startsWith("has") || lower.startsWith("can") || lower.startsWith("on")
                        || lower.startsWith("clear") || lower.startsWith("reset")
                        || lower.startsWith("find") || lower.startsWith("check")
                        || lower.startsWith("stop") || lower.startsWith("init")
                        || lower.startsWith("should") || lower.startsWith("may") || lower.startsWith("allow")
                        || lower.startsWith("update") || lower.startsWith("handle") || lower.startsWith("sync")
                        || lower.startsWith("create") || lower.startsWith("build")
                        || lower.startsWith("add") || lower.startsWith("remove") || lower.startsWith("drop")
                        || lower.startsWith("calculate") || lower.startsWith("calc")
                        || lower.startsWith("regulate") || lower.startsWith("move")
                        || "spawnwithpoints".equals(lower)
                        || isBlockedStartMethod(lower)
                        || lower.contains("tick") || lower.contains("read") || lower.contains("write")
                        || lower.contains("save") || lower.contains("load") || lower.contains("hurt")
                        || lower.contains("die") || lower.contains("register") || lower.contains("define")
                        || isIgnoredGoal(declName, name)) {
                    continue;
                }
                boolean combatVerb = false;
                for (String marker : COMBAT_GOAL_MARKERS) {
                    if ("void".equals(marker) && lower.contains("avoid")) continue;
                    if ("ward".equals(marker) && containsAny(lower, "forward", "toward", "backward", "upward", "downward", "award", "reward")) continue;
                    if ("rain".equals(marker) && containsAny(lower, "brain", "terrain", "train", "drain")) continue;
                    if ("roll".equals(marker) && containsAny(lower, "control", "scroll")) continue;
                    if ("ice".equals(marker) && containsAny(lower, "voice", "notice", "practice", "device", "service")) continue;
                    if ("wing".equals(marker) && containsAny(lower, "grow", "glow", "follow", "show")) continue;
                    if ("step".equals(marker) && containsAny(lower, "aistep", "clientstep", "animstep", "animationstep")) continue;
                    if (lower.contains(marker)) {
                        combatVerb = true;
                        break;
                    }
                }
                if (!combatVerb || !seenMethodNames.add(lower)) continue;
                result.add(m);
            }
        } catch (Throwable ignored) {}
        return result.isEmpty() ? List.of() : List.copyOf(result);
    }

    private static void extractModdedAttackMethods(Mob mob, String animTag, int maxCount,
                                                   List<CapturedSkill> out, Set<String> seenIds, Set<String> seenLabels,
                                                   EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                                   Set<String> seenGoalClasses) {
        try {
            for (Method m : MODDED_ATTACK_METHODS.computeIfAbsent(mob.getClass(), MorphSkillExtractor::collectModdedAttackMethods)) {
                if (out.size() >= maxCount) break;
                String name = m.getName();
                String skillId = "method:" + sanitizeId(name);
                String label = formatMethodName(name);
                String meta = "method:" + name;
                if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    meta = meta.substring(0, CapturedSkill.MAX_META_LEN);
                }
                tryAdd(out, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill(skillId, label, SkillKind.ANIM_ACTION, 35, 0, meta));
            }
        } catch (Throwable ignored) {}
    }

    private static final String[] MCREATOR_PASSIVE_PROC_MARKERS = {
        "priobnovlienii", "obnovlieniie", "tika", "takta", "tic",
        "prigibieli", "gibieli", "death", "ded",
        "prinachalnom", "prizyv", "naturalnoie", "usloviie", "spawn",
        "priranienii", "ranienii", "raniena", "hurt",
        "drop", "loot", "hat", "armor", "helmet", "item", "staff", "bag", "lamp",
        "block", "puddle", "soil", "gui", "menu", "overlay", "advancement", "recipe",
        "henchman", "without", "stage", "head", "minion"
    };

    private static final String[] MCREATOR_ATTACK_PROC_MARKERS = {
        "attack", "atack", "atac", "skill", "spell", "shot", "shoot", "fire", "blast",
        "slam", "charge", "leap", "roar", "scream", "summon", "magic", "lightning",
        "explod", "breath", "spit", "throw", "laser", "beam", "dam", "gon", "rage",
        "dash", "strike", "smash", "wave", "storm", "vortex", "shock", "curse",
        "poison", "venom", "frost", "teleport", "grab", "slash", "cleave", "spin",
        "bite", "claw", "stomp", "quake", "nova", "burst", "spike", "fang",
        "acid", "drain", "siphon", "steal", "flame", "meteor", "tornado", "thunder",
        "eruption", "thorn", "hit"
    };

    static boolean isMatchingMCreatorAttackProcedure(String simpleProcName, String entityStem) {
        if (simpleProcName == null || entityStem == null || entityStem.isEmpty()) return false;
        if (!simpleProcName.endsWith("Procedure")) return false;
        String lowerProc = simpleProcName.toLowerCase(Locale.ROOT);
        String lowerStem = entityStem.toLowerCase(Locale.ROOT);
        if (!lowerProc.startsWith(lowerStem)) return false;
        String suffix = lowerProc.substring(lowerStem.length(), lowerProc.length() - "Procedure".length());
        if (suffix.isEmpty()) return false;
        // Reject different multi-word entity stems (e.g. KrampusHenchman* must not match Krampus)
        String rawOrigRemainder = simpleProcName.substring(entityStem.length(), simpleProcName.length() - "Procedure".length());
        char firstChar = rawOrigRemainder.charAt(0);
        if (Character.isLowerCase(firstChar) && !suffix.startsWith("atack") && !suffix.startsWith("attack")
                && !suffix.startsWith("hit") && !suffix.startsWith("dam") && !suffix.startsWith("gon")) {
            return false;
        }
        if (containsAny(suffix, MCREATOR_PASSIVE_PROC_MARKERS)) return false;
        return containsAny(suffix, MCREATOR_ATTACK_PROC_MARKERS);
    }

    static Method resolveMCreatorExecuteMethod(Class<?> procCls) {
        if (procCls == null) return null;
        try {
            for (Method m : procCls.getMethods()) {
                if (!java.lang.reflect.Modifier.isStatic(m.getModifiers()) || !"execute".equals(m.getName())) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 6
                        && net.minecraft.world.level.LevelAccessor.class.isAssignableFrom(p[0])
                        && p[1] == double.class && p[2] == double.class && p[3] == double.class
                        && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[4])
                        && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[5])) {
                    return m;
                }
                if (p.length == 5
                        && net.minecraft.world.level.LevelAccessor.class.isAssignableFrom(p[0])
                        && p[1] == double.class && p[2] == double.class && p[3] == double.class
                        && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[4])) {
                    return m;
                }
                if (p.length == 3
                        && net.minecraft.world.level.LevelAccessor.class.isAssignableFrom(p[0])
                        && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[1])
                        && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[2])) {
                    return m;
                }
                if (p.length == 2
                        && ((net.minecraft.world.level.LevelAccessor.class.isAssignableFrom(p[0])
                                && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[1]))
                            || (net.minecraft.world.entity.Entity.class.isAssignableFrom(p[0])
                                && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[1])))) {
                    return m;
                }
                if (p.length == 1 && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[0])) {
                    return m;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static java.io.File resolveCodeSourceFile(java.net.URI uri) {
        if (uri == null) return null;
        try {
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getRawFragment() == null && uri.getRawQuery() == null) {
                return new java.io.File(uri);
            }
            String raw = uri.toString();
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.startsWith("union:")) {
                raw = raw.substring("union:".length());
                lower = raw.toLowerCase(Locale.ROOT);
            }
            if (lower.startsWith("jar:")) {
                raw = raw.substring("jar:".length());
                lower = raw.toLowerCase(Locale.ROOT);
            }
            if (lower.startsWith("file:")) {
                raw = raw.substring("file:".length());
            }
            int bang = raw.indexOf("!/");
            if (bang >= 0) {
                raw = raw.substring(0, bang);
            }
            raw = raw.replaceFirst("(?i)(%23|#)\\d+$", "");
            String decoded = java.net.URLDecoder.decode(raw.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
            decoded = decoded.replaceFirst("^/+([A-Za-z]:/)", "$1");
            return decoded.isEmpty() ? null : new java.io.File(decoded);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static List<String> discoverJarProcedureClasses(Class<?> mobCls) {
        try {
            java.security.CodeSource cs = mobCls.getProtectionDomain().getCodeSource();
            if (cs == null || cs.getLocation() == null) return List.of();
            String locKey = cs.getLocation().toString();
            return JAR_PROCEDURE_CLASSES.computeIfAbsent(locKey, ignored -> {
                List<String> procs = new ArrayList<>();
                try {
                    java.io.File file = resolveCodeSourceFile(cs.getLocation().toURI());
                    if (file == null) return List.of();
                    if (file.isFile() && file.getName().endsWith(".jar")) {
                        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
                            var entries = zip.entries();
                            while (entries.hasMoreElements()) {
                                String name = entries.nextElement().getName();
                                if (name.endsWith("Procedure.class") && !name.contains("$") && name.contains("/procedures/")) {
                                    procs.add(name.substring(0, name.length() - 6).replace('/', '.'));
                                }
                            }
                        }
                    } else if (file.isDirectory()) {
                        scanDirProcedures(file, file.toPath(), procs);
                    }
                } catch (Throwable ignored2) {}
                return procs.isEmpty() ? List.of() : List.copyOf(procs);
            });
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static void scanDirProcedures(java.io.File dir, java.nio.file.Path root, List<String> out) {
        java.io.File[] children = dir.listFiles();
        if (children == null) return;
        for (java.io.File child : children) {
            if (child.isDirectory()) {
                scanDirProcedures(child, root, out);
            } else {
                String rel = root.relativize(child.toPath()).toString().replace('\\', '/');
                if (rel.endsWith("Procedure.class") && !rel.contains("$") && rel.contains("/procedures/")) {
                    out.add(rel.substring(0, rel.length() - 6).replace('/', '.'));
                }
            }
        }
    }

    private static List<String> collectEntityMCreatorProcedures(Class<?> mobCls) {
        String clsName = mobCls.getName();
        if (clsName.startsWith("net.minecraft.") || clsName.startsWith("com.codex.blacklight.")) {
            return List.of();
        }
        String simple = mobCls.getSimpleName();
        String stem = simple.endsWith("Entity") && simple.length() > 6 ? simple.substring(0, simple.length() - 6) : simple;
        if (stem.isEmpty()) return List.of();
        List<String> allProcs = discoverJarProcedureClasses(mobCls);
        if (allProcs.isEmpty()) return List.of();
        List<String> matched = new ArrayList<>();
        ClassLoader cl = mobCls.getClassLoader();
        for (String procFqcn : allProcs) {
            String procSimple = simpleClassName(procFqcn);
            if (!isMatchingMCreatorAttackProcedure(procSimple, stem)) continue;
            try {
                Class<?> procCls = Class.forName(procFqcn, false, cl);
                if (resolveMCreatorExecuteMethod(procCls) != null) {
                    matched.add(procFqcn);
                }
            } catch (Throwable ignored) {}
        }
        return matched.isEmpty() ? List.of() : List.copyOf(matched);
    }

    private static String formatProcedureName(String procSimple) {
        String s = procSimple.endsWith("Procedure") && procSimple.length() > 9
                ? procSimple.substring(0, procSimple.length() - 9)
                : procSimple;
        return formatGoalName(s);
    }

    private static void extractMCreatorAttackProcedures(Mob mob, String animTag, int maxCount,
                                                        List<CapturedSkill> out, Set<String> seenIds, Set<String> seenLabels,
                                                        EnumSet<SkillFamily> seenFamilies, EnumSet<SkillFamily> seenGenericFamilies,
                                                        Set<String> seenGoalClasses) {
        try {
            for (String procFqcn : ENTITY_MCREATOR_PROCS.computeIfAbsent(mob.getClass(), MorphSkillExtractor::collectEntityMCreatorProcedures)) {
                if (out.size() >= maxCount) break;
                String procSimple = simpleClassName(procFqcn);
                String skillId = "proc:" + sanitizeId(procSimple);
                String label = formatProcedureName(procSimple);
                String meta = "proc:" + procFqcn;
                if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    continue;
                }
                tryAdd(out, maxCount, seenIds, seenLabels, seenFamilies, seenGenericFamilies, seenGoalClasses,
                        new CapturedSkill(skillId, label, SkillKind.ANIM_ACTION, 35, 0, meta));
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isPlainMeleeGoal(Goal goal, String className, String simpleName) {
        if ("net.minecraft.world.entity.ai.goal.MeleeAttackGoal".equals(className)) return true;
        String targetSimple = (simpleName != null && !simpleName.isEmpty()) ? simpleName : simpleClassName(className);
        if (goal instanceof net.minecraft.world.entity.ai.goal.MeleeAttackGoal) {
            return !hasSpecialCombatKeyword(targetSimple);
        }
        String raw = innermostNamedClass(targetSimple);
        String core = raw.toLowerCase(Locale.ROOT).replaceAll("(goal|legacy|\\d+)$", "");
        if (core.endsWith("legacy") || core.endsWith("goal")) {
            core = core.replaceAll("(goal|legacy|\\d+)$", "");
        }
        if (hasSpecialCombatKeyword(raw)) return false;
        if ("meleeattack".equals(core) || "custommeleeattack".equals(core) || "attack".equals(core)
                || "customattack".equals(core) || "hurttarget".equals(core) || "melee".equals(core)
                || core.endsWith("meleeattack")) {
            return true;
        }
        return core.endsWith("attack") && !hasSpecialCombatKeyword(core);
    }

    public static boolean isLegacyPlainMeleeSkill(CapturedSkill skill) {
        if (skill == null || skill.kind() != SkillKind.AI_GOAL) return false;
        if (skill.displayName().equalsIgnoreCase("Melee Attack")) return true;
        String baseId = stripIndexSuffix(skill.skillId()).toLowerCase(Locale.ROOT);
        return "goal:meleeattack".equals(baseId)
                || "goal:meleeattackgoal".equals(baseId)
                || "goal:custommeleeattack".equals(baseId)
                || "goal:custommeleeattackgoal".equals(baseId);
    }

    private static boolean hasSpecialCombatKeyword(String text) {
        if (text == null || text.isEmpty()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String kw : SPECIAL_MELEE_KEYWORDS) {
            if (lower.contains(kw)) return true;
        }
        return false;
    }

    private static final String[] SPECIAL_MELEE_KEYWORDS = {
        "aoe", "leap", "pounce", "charge", "slam", "bite", "poison", "acid", "web", "explod", "explosion",
        "fire", "flame", "blaze", "ice", "sonic", "bleed", "infect", "grab", "pull", "throw", "boss", "combo",
        "heavy", "smash", "crush", "roar", "spit", "shoot", "shooter", "ranged", "breath", "laser", "beam",
        "dash", "lunge", "spell", "special", "step",
        "claw", "fang", "venom", "bile", "sludge", "shriek", "howl", "spike", "lash", "spray",
        "orb", "devour", "stomp", "quake", "cleave", "volley", "barrage", "frost", "lightning",
        "sting", "sweep", "scatter", "hook", "ram", "burst", "buff", "blind", "drop", "potion",
        "magic", "void", "tail", "meteor", "plasma", "shadow", "thunder", "slash", "hammer", "spin",
        "tornado", "wither", "tentacle", "magma", "burrow", "dive", "teleport", "blink", "vortex", "nova",
        "wave", "storm", "curse", "soul", "abyss", "cannon", "missile", "dart", "needle", "spear",
        "lance", "whip", "thrash", "siphon", "drain", "eruption", "pillar", "spire", "thorn", "inferno",
        "ember", "seismic", "tremor", "bellow", "pulse", "rupture", "rend", "reap", "smite", "pound",
        "gore", "maul", "chomp", "jaw", "grapple", "bind", "spew", "toxin", "plague", "blight",
        "corrupt", "arcane", "channel", "bolt", "chain", "tendril", "wing", "horn", "headbutt",
        "trample", "screech", "combat", "multi"
    };

    /** Matches modded creatures to cohesive Blacklight archetype skills from type ID and base class. */
    public static List<CapturedSkill> archetypePresetsFor(String typeId, boolean isCreeper, boolean isSpider,
                                                           boolean isHorse, String animTag) {
        String safeTag = animTag == null ? "" : animTag;
        String lower = typeId == null ? "" : typeId.toLowerCase(Locale.ROOT);
        int colon = lower.indexOf(':');
        String path = colon >= 0 ? lower.substring(colon + 1) : lower;
        List<CapturedSkill> out = new ArrayList<>(2);
        Set<String> seen = new LinkedHashSet<>();

        if (isCreeper || containsAny(path, "creeper", "boomer", "bomber", "volatile", "explod", "kamikaze", "buster")) {
            add(out, seen, "preset:creeper_blast", "黑光可控爆破", SkillKind.PRESET_BOSS, 80, "creeper_blast");
        }
        if (containsAny(path, "spitter", "acid", "bile", "venom", "sludge", "spit", "plague", "blight", "toxic")) {
            add(out, seen, "preset:mod_acid_spit", "腐酸喷射", SkillKind.PRESET_BOSS, 35, "mod_acid_spit" + safeTag);
        }
        if (containsAny(path, "shrieker", "howler", "screamer", "roarer", "warden", "banshee", "siren")) {
            add(out, seen, "preset:mod_sonic_shriek", "震荡咆哮", SkillKind.PRESET_BOSS, 65, "mod_sonic_shriek" + safeTag);
        }
        if (isSpider || containsAny(path, "spider", "arachnid", "scorpion", "weaver", "tarantula", "widow")) {
            add(out, seen, "preset:spider_web_leap", "蛛网毒扑", SkillKind.PRESET_BOSS, 45, "spider_web_leap");
        }
        if (containsAny(path, "blaze", "pyro", "inferno", "magma", "flame", "ember", "phoenix", "dragon", "wyvern", "drake", "hellhound")) {
            add(out, seen, "preset:blaze_volley", "烈焰弹幕", SkillKind.PRESET_BOSS, 45, "blaze_volley");
        }
        if (containsAny(path, "ghast", "mortar", "artillery", "blaster", "cannon", "bombard")) {
            add(out, seen, "preset:ghast_fireball", "高爆火球", SkillKind.PRESET_BOSS, 50, "ghast_fireball");
        }
        if (containsAny(path, "ender", "void", "blink", "wraith", "phantom", "shadow", "nightmare", "reaper", "specter", "ghost")) {
            add(out, seen, "preset:enderman_blink", "暗影闪烁", SkillKind.PRESET_BOSS, 30, "blink");
        }
        if (containsAny(path, "golem", "brute", "titan", "colossus", "hulk", "juggernaut", "mammoth", "elephant",
                "rhino", "hippo", "ravager", "calamity", "sieger", "gazenbrecher", "hinderburg", "behemoth", "ogre",
                "giant", "troll", "crusher", "destroyer", "tank", "gargantua")) {
            add(out, seen, "preset:mod_colossus_slam", "巨兽震地", SkillKind.PRESET_BOSS, 60, "mod_colossus_slam" + safeTag);
        }
        if (containsAny(path, "sniper", "archer", "skeleton", "shooter", "gunner", "crossbow", "quill", "thorn",
                "spike", "needle", "dart", "stray", "bow")) {
            add(out, seen, "preset:mod_spine_volley", "骨刺齐射", SkillKind.PRESET_BOSS, 30, "mod_spine_volley" + safeTag);
        }
        if (containsAny(path, "witch", "mage", "wizard", "shaman", "warlock", "necromancer", "cultist", "summon",
                "missioner", "evoker", "sorcerer", "lich")) {
            add(out, seen, "preset:evoker_fangs", "术式尖牙阵", SkillKind.PRESET_BOSS, 55, "evoker_fangs" + safeTag);
        }
        if (isHorse || containsAny(path, "horse", "steed", "zebra", "unicorn", "centaur", "camel", "donkey", "mule")) {
            add(out, seen, "preset:horse_kick", "烈蹄猛踢", SkillKind.ANIM_ACTION, 12, "horse_kick");
            add(out, seen, "preset:horse_charge", "奔马践踏", SkillKind.PRESET_BOSS, 50, "horse_charge");
        }
        if (containsAny(path, "leaper", "pouncer", "stalker", "lurker", "hound", "wolf", "raptor", "lion", "tiger",
                "panther", "jaguar", "hyena", "alligator", "crocodile", "bear", "boar", "mantis", "slasher")) {
            add(out, seen, "preset:beast_pounce", "凶兽飞扑", SkillKind.PRESET_BOSS, 40, "beast_pounce");
        }
        return out;
    }

    private static boolean containsAny(String target, String... needles) {
        if (target == null || target.isEmpty()) return false;
        for (String needle : needles) {
            if (target.contains(needle)) return true;
        }
        return false;
    }

    public static boolean isIgnoredGoal(String className, String simpleName) {
        if ("net.minecraft.world.entity.ai.goal.MeleeAttackGoal".equals(className)) return true;
        if (className != null && (className.startsWith("com.codex.blacklight.infection.NativeTissueCompetitionGoal")
                || className.startsWith("com.codex.blacklight.entity."))) {
            return true;
        }
        String lower = simpleName == null ? "" : simpleName.toLowerCase(Locale.ROOT);
        for (String p : PASSIVE_GOAL_MARKERS) {
            if (lower.contains(p)) return true;
        }
        return false;
    }

    static boolean looksLikeCombatGoal(String className, String simpleName) {
        if (isIgnoredGoal(className, simpleName)) return false;
        String lower = simpleName == null ? "" : simpleName.toLowerCase(Locale.ROOT);
        for (String marker : COMBAT_GOAL_MARKERS) {
            if (lower.contains(marker)) return true;
        }
        return false;
    }

    private static String sanitizeId(String simple) {
        String clean = simple.replaceAll("[^A-Za-z0-9_]", "");
        if (clean.length() > 28) clean = clean.substring(0, 28);
        return clean.isEmpty() ? "skill" : clean;
    }

    static String formatMethodName(String methodName) {
        if (methodName == null || methodName.isEmpty()) return "模组招式";
        String spaced = methodName.replace('_', ' ').replaceAll("([a-z0-9])([A-Z])", "$1 $2").trim();
        String[] rawWords = spaced.split("\\s+");
        if (rawWords.length == 0) return "模组招式";
        int start = 0;
        int end = rawWords.length;
        if (end - start > 1) {
            String first = rawWords[start].toLowerCase(Locale.ROOT);
            if ("trigger".equals(first) || "start".equals(first) || "perform".equals(first)
                    || "execute".equals(first) || "do".equals(first) || "cast".equals(first)
                    || "use".equals(first) || "try".equals(first)) {
                start++;
            } else if ("fire".equals(first)) {
                String second = rawWords[start + 1].toLowerCase(Locale.ROOT);
                if (containsAny(second, "bomb", "spike", "arrow", "bolt", "missile", "dart", "orb",
                        "shot", "beam", "laser", "plasma", "bone", "needle", "quill", "projectile")) {
                    start++;
                }
            }
        }
        while (end - start > 1) {
            String last = rawWords[end - 1].toLowerCase(Locale.ROOT);
            if ("at".equals(last) || "to".equals(last) || "on".equals(last)
                    || "target".equals(last) || "entity".equals(last)) {
                end--;
            } else {
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            String w = rawWords[i];
            if (w.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0)));
            if (w.length() > 1) sb.append(w.substring(1));
        }
        String res = sb.toString().trim();
        if (res.length() > 24) res = res.substring(0, 24).trim();
        return res.isEmpty() ? "模组招式" : res;
    }

    static String formatGoalName(String simple) {
        String s = innermostNamedClass(simple);
        if (s.startsWith("Entity") && s.length() > 6) s = s.substring(6);
        if (s.endsWith("Goal") && s.length() > 4) s = s.substring(0, s.length() - 4);
        s = s.replaceAll("([a-z])([A-Z])", "$1 $2").trim();
        if (s.length() > 24) s = s.substring(0, 24);
        return (s.isEmpty() || s.matches("\\d+")) ? "模组招式" : s;
    }

    private static String traitDisplayName(SpeciesTrait trait) {
        return switch (trait) {
            case CLIMB -> "攀墙抓附";
            case FLAP -> "翼膜滑翔";
            case LEAP -> "蓄力扑跃";
            case SWIM -> "水下推进";
            case BLINK -> "虚空闪烁";
            case ARROW -> "骨箭齐射";
            case FIREBALL -> "火焰吐息";
            case EXPLODE -> "震爆冲击";
            default -> "种族特性";
        };
    }

    public static boolean hasGeckoEntity(Mob mob) {
        if (!GECKO_PROBED) {
            GECKO_PROBED = true;
            try {
                GECKO_CLASS = Class.forName("software.bernie.geckolib.animatable.GeoEntity");
            } catch (Throwable ignored) {
                GECKO_CLASS = null;
            }
        }
        return GECKO_CLASS != null && GECKO_CLASS.isInstance(mob);
    }
}
