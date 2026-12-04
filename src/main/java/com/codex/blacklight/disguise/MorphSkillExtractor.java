package com.codex.blacklight.disguise;

import com.codex.blacklight.disguise.CapturedSkill.SkillKind;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
    private static final String[] PASSIVE_GOAL_MARKERS = {
        "floatgoal", "swimgoal", "randomswim", "lookat", "randomlook", "stroll", "wander", "panic",
        "avoidentity", "wateravoiding", "followowner", "followparent", "followflock", "followboat",
        "followcaravan", "followothers", "followmob", "followbuiltpath", "breed", "tempt",
        "eatblock", "eatgrass", "eating", "sitgoal", "sitwhen", "sitting", "sleep",
        "opendoor", "breakdoor", "hurtby", "nearestattackable", "ownerhurt", "defendvillage",
        "resetuniversalanger", "localtargetting", "flee", "movetowards", "restrictsun",
        "trade", "interactgoal", "keepdistance", "idlegoal"
    };

    private static final String[] COMBAT_GOAL_MARKERS = {
        "attack", "skill", "spell", "shoot", "cast", "leap", "dash", "slam", "roar",
        "charge", "bite", "spit", "summon", "breath", "strike", "smash", "jump", "explode",
        "laser", "beam", "claw", "web", "acid", "poison", "fire", "ice", "sonic",
        "ability", "special", "combo", "boss", "pounce", "howl", "orb", "spike", "lash",
        "spray", "swell", "rage", "hunt", "overrider", "devour", "dive", "throw", "grab"
    };

    private static volatile Class<?> GECKO_CLASS;
    private static volatile boolean GECKO_PROBED;

    private MorphSkillExtractor() {}

    public static List<CapturedSkill> extract(Mob mob, boolean fullCapture, long keySeed) {
        if (mob == null) return List.of();
        int maxCount = fullCapture ? MorphProfile.MAX_SKILLS : 2;
        List<CapturedSkill> raw = new ArrayList<>(maxCount);
        Set<String> seenIds = new LinkedHashSet<>();

        String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        String hostTypeId = (mob instanceof BlacklightInfectedHost host && !host.speciesId().isBlank())
                ? host.speciesId()
                : typeId;
        boolean isGecko = hasGeckoEntity(mob);
        String animTag = isGecko ? ";gecko" : "";

        // Layer 1: Preset Boss & Iconic Creature Signatures (also inherits underlying host species)
        addPresets(mob, typeId, animTag, raw, seenIds);
        if (!hostTypeId.equals(typeId)) {
            addPresets(mob, hostTypeId, animTag, raw, seenIds);
        }

        // Layer 2: Generic RangedAttackMob / CrossbowAttackMob / SpellcasterIllager
        if ((mob instanceof RangedAttackMob || mob instanceof CrossbowAttackMob)
                && raw.size() < maxCount && seenIds.add("ranged_mob")) {
            raw.add(new CapturedSkill("ranged_mob", "远程投射", SkillKind.RANGED_MOB, 20, 0, "performRangedAttack" + animTag));
        }
        if (mob instanceof SpellcasterIllager && raw.size() < maxCount && seenIds.add("spellcaster")) {
            raw.add(new CapturedSkill("spellcaster", "施法术式", SkillKind.ANIM_ACTION, 35, 0, "spellcaster" + animTag));
        }

        // Layer 3: AI Goal Reflection Discovery
        if (raw.size() < maxCount) {
            extractAiGoals(mob, typeId, animTag, maxCount, raw, seenIds);
        }

        // Layer 4: Brain BehaviorControl Reflection Discovery (Warden, MutationCraft, modern mobs)
        if (raw.size() < maxCount) {
            extractBrainBehaviors(mob, animTag, maxCount, raw, seenIds);
        }

        // Layer 5: Modded Entity Combat Method Reflection Discovery
        if (raw.size() < maxCount && !typeId.startsWith("minecraft:")) {
            extractModdedAttackMethods(mob, animTag, maxCount, raw, seenIds);
        }

        // Layer 6a: SpeciesTrait integration (also inherits underlying host species)
        SpeciesTrait trait = SpeciesTrait.of(hostTypeId);
        if (trait == SpeciesTrait.NONE && !hostTypeId.equals(typeId)) {
            trait = SpeciesTrait.of(typeId);
        }
        if (trait != SpeciesTrait.NONE && raw.size() < maxCount && seenIds.add("trait:" + trait.id())) {
            raw.add(new CapturedSkill(
                    "trait:" + trait.id(),
                    traitDisplayName(trait),
                    SkillKind.SPECIES_TRAIT,
                    Math.max(20, trait.cooldown),
                    0,
                    trait.id()));
        }

        // Layer 6b: Native Melee fallback (always ensure a snappy basic attack exists)
        if (seenIds.add("native_melee")) {
            if (raw.size() >= maxCount && maxCount > 1) {
                raw.set(maxCount - 1, new CapturedSkill("native_melee", "原生重击", SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget" + animTag));
            } else if (raw.size() < maxCount) {
                raw.add(new CapturedSkill("native_melee", "原生重击", SkillKind.NATIVE_MELEE, 10, 0, "doHurtTarget" + animTag));
            }
        }

        if (raw.size() > maxCount) {
            raw = new ArrayList<>(raw.subList(0, maxCount));
        }
        return orderSlotsLeftRight(MorphKeyPool.assignRandomKeys(raw, keySeed));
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

    private static void addPresets(Mob mob, String typeId, String animTag,
                                   List<CapturedSkill> raw, Set<String> seen) {
        switch (typeId) {
            case "minecraft:warden" -> {
                add(raw, seen, "preset:warden_sonic_boom", "监守者音波", SkillKind.PRESET_BOSS, 100, "sonic_boom" + animTag);
            }
            case "minecraft:wither" -> {
                add(raw, seen, "preset:wither_skull", "凋灵头颅连射", SkillKind.PRESET_BOSS, 45, "wither_skull" + animTag);
            }
            case "minecraft:ender_dragon" -> {
                add(raw, seen, "preset:dragon_breath", "末影龙息弹", SkillKind.PRESET_BOSS, 70, "dragon_fireball" + animTag);
                add(raw, seen, "preset:dragon_dive", "龙翼俯冲", SkillKind.PRESET_BOSS, 90, "dragon_dive" + animTag);
            }
            case "minecraft:evoker" -> {
                add(raw, seen, "preset:evoker_fangs", "唤魔尖牙阵", SkillKind.PRESET_BOSS, 60, "evoker_fangs" + animTag);
                add(raw, seen, "preset:evoker_vex", "召唤恼鬼", SkillKind.PRESET_BOSS, 180, "evoker_vex" + animTag);
            }
            case "minecraft:creeper" -> {
                add(raw, seen, "preset:creeper_blast", "黑光可控爆破", SkillKind.PRESET_BOSS, 80, "creeper_blast");
            }
            case "minecraft:blaze" -> {
                add(raw, seen, "preset:blaze_volley", "烈焰弹幕", SkillKind.PRESET_BOSS, 45, "blaze_volley");
            }
            case "minecraft:ghast" -> {
                add(raw, seen, "preset:ghast_fireball", "高爆火球", SkillKind.PRESET_BOSS, 50, "ghast_fireball");
            }
            case "minecraft:enderman" -> {
                add(raw, seen, "preset:enderman_blink", "暗影闪烁", SkillKind.PRESET_BOSS, 30, "blink");
            }
            case "minecraft:ravager" -> {
                add(raw, seen, "preset:ravager_roar", "劫掠咆哮震荡", SkillKind.PRESET_BOSS, 90, "ravager_roar");
            }
            case "minecraft:iron_golem" -> {
                add(raw, seen, "preset:golem_uppercut", "铁傀儡掀飞砸击", SkillKind.PRESET_BOSS, 50, "golem_uppercut");
            }
            case "blacklight:blacklight_hunter", "blacklight:hunter" -> {
                add(raw, seen, "preset:hunter_pounce", "猎手飞扑", SkillKind.PRESET_BOSS, 60, "hunter_pounce" + animTag);
                add(raw, seen, "preset:hunter_slam", "猎手震地", SkillKind.PRESET_BOSS, 80, "hunter_slam" + animTag);
            }
            case "blacklight:blacklight_supreme_hunter", "blacklight:supreme_hunter" -> {
                add(raw, seen, "preset:supreme_spike", "至尊地刺爆发", SkillKind.PRESET_BOSS, 70, "supreme_spike" + animTag);
                add(raw, seen, "preset:supreme_charge", "至尊冲撞突袭", SkillKind.PRESET_BOSS, 50, "supreme_charge" + animTag);
                add(raw, seen, "preset:supreme_devastator", "黑光毁灭打击", SkillKind.PRESET_BOSS, 120, "supreme_devastator" + animTag);
                add(raw, seen, "preset:supreme_throw", "至尊碎石投掷", SkillKind.PRESET_BOSS, 45, "supreme_throw" + animTag);
            }
            case "blacklight:goliath" -> {
                add(raw, seen, "preset:goliath_eruption", "歌利亚震地冲击", SkillKind.PRESET_BOSS, 110, "goliath_eruption" + animTag);
                add(raw, seen, "preset:goliath_charge", "歌利亚蛮牛冲锋", SkillKind.PRESET_BOSS, 80, "goliath_charge" + animTag);
            }
            case "blacklight:elizabeth_greene" -> {
                add(raw, seen, "preset:greene_orbs", "格林腐化光球", SkillKind.PRESET_BOSS, 65, "greene_orbs" + animTag);
                add(raw, seen, "preset:greene_howl", "母体尖啸震荡", SkillKind.PRESET_BOSS, 130, "greene_howl" + animTag);
            }
            case "blacklight:juggernaut" -> {
                add(raw, seen, "preset:juggernaut_charge", "主宰盾冲", SkillKind.PRESET_BOSS, 70, "juggernaut_charge" + animTag);
                add(raw, seen, "preset:juggernaut_hammer", "主宰重锤", SkillKind.PRESET_BOSS, 60, "juggernaut_hammer" + animTag);
            }
            case "blacklight:blacklight_hydra" -> {
                add(raw, seen, "preset:hydra_lash", "九头蛇触须鞭挞", SkillKind.PRESET_BOSS, 50, "hydra_lash" + animTag);
            }
            default -> {
                if (mob instanceof BlacklightInfectedHost host && host.isEvolved()) {
                    add(raw, seen, "preset:evolved_surge", "进化者异能爆发", SkillKind.PRESET_BOSS, 70, "evolved_surge" + animTag);
                }
            }
        }
    }

    private static void add(List<CapturedSkill> out, Set<String> seen, String id, String name,
                            SkillKind kind, int cd, String meta) {
        if (seen.add(id)) {
            out.add(new CapturedSkill(id, name, kind, cd, 0, meta));
        }
    }

    private static void extractAiGoals(Mob mob, String typeId, String animTag, int maxCount,
                                       List<CapturedSkill> out, Set<String> seen) {
        try {
            Set<WrappedGoal> goals = mob.goalSelector.getAvailableGoals();
            if (goals == null || goals.isEmpty()) return;
            int idx = 0;
            for (WrappedGoal wrapped : goals) {
                if (out.size() >= maxCount) break;
                Goal goal = wrapped.getGoal();
                if (goal == null) continue;
                String clsName = goal.getClass().getName();
                String simple = goal.getClass().getSimpleName();
                if (simple.isEmpty()) {
                    int dot = clsName.lastIndexOf('.');
                    simple = dot >= 0 ? clsName.substring(dot + 1) : clsName;
                }
                if (isIgnoredGoal(clsName, simple)) continue;
                if (!looksLikeCombatGoal(clsName, simple)) continue;

                String skillId = "goal:" + sanitizeId(simple) + "#" + (idx++);
                if (!seen.add(skillId)) continue;
                String label = formatGoalName(simple);
                String meta = clsName;
                if (meta.length() + animTag.length() <= CapturedSkill.MAX_META_LEN) {
                    meta = meta + animTag;
                }
                out.add(new CapturedSkill(skillId, label, SkillKind.AI_GOAL, 60, 0, meta));
            }
        } catch (Throwable ignored) {
            // Unruly external mod Goal implementations must never break capture.
        }
    }

    private static void extractBrainBehaviors(Mob mob, String animTag, int maxCount,
                                              List<CapturedSkill> out, Set<String> seen) {
        try {
            int idx = 0;
            for (String clsName : MorphBodyManager.discoverBrainBehaviorClasses(mob)) {
                if (out.size() >= maxCount) break;
                int dot = clsName.lastIndexOf('.');
                String simple = dot >= 0 ? clsName.substring(dot + 1) : clsName;
                if (isIgnoredGoal(clsName, simple)) continue;
                if (!looksLikeCombatGoal(clsName, simple)) continue;
                String skillId = "brain:" + sanitizeId(simple) + "#" + (idx++);
                if (!seen.add(skillId)) continue;
                String label = formatGoalName(simple);
                String meta = "brain:" + clsName;
                if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    meta = meta.substring(0, CapturedSkill.MAX_META_LEN);
                }
                out.add(new CapturedSkill(skillId, label, SkillKind.ANIM_ACTION, 45, 0, meta));
            }
        } catch (Throwable ignored) {}
    }

    private static void extractModdedAttackMethods(Mob mob, String animTag, int maxCount,
                                                   List<CapturedSkill> out, Set<String> seen) {
        try {
            Class<?> mobCls = mob.getClass();
            int idx = 0;
            for (java.lang.reflect.Method m : mobCls.getMethods()) {
                if (out.size() >= maxCount) break;
                Class<?> decl = m.getDeclaringClass();
                if (decl == Object.class || decl.getName().startsWith("net.minecraft.")) continue;
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                int pCount = m.getParameterCount();
                if (pCount > 1) continue;
                if (pCount == 1) {
                    Class<?> p0 = m.getParameterTypes()[0];
                    if (!p0.isAssignableFrom(net.minecraft.world.entity.LivingEntity.class)
                            && !net.minecraft.world.entity.LivingEntity.class.isAssignableFrom(p0)
                            && p0 != net.minecraft.world.entity.Entity.class) {
                        continue;
                    }
                }
                String name = m.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("get") || lower.startsWith("set") || lower.startsWith("is")
                        || lower.startsWith("has") || lower.startsWith("can") || lower.startsWith("on")
                        || lower.contains("tick") || lower.contains("read") || lower.contains("write")
                        || lower.contains("save") || lower.contains("load") || lower.contains("hurt")
                        || lower.contains("die") || lower.contains("register") || lower.contains("define")) {
                    continue;
                }
                boolean combatVerb = false;
                for (String marker : COMBAT_GOAL_MARKERS) {
                    if (lower.contains(marker)) {
                        combatVerb = true;
                        break;
                    }
                }
                if (!combatVerb) continue;
                String skillId = "method:" + sanitizeId(name) + "#" + (idx++);
                if (!seen.add(skillId)) continue;
                String label = formatGoalName(Character.toUpperCase(name.charAt(0)) + name.substring(1));
                String meta = "method:" + name;
                if (meta.length() > CapturedSkill.MAX_META_LEN) {
                    meta = meta.substring(0, CapturedSkill.MAX_META_LEN);
                }
                out.add(new CapturedSkill(skillId, label, SkillKind.ANIM_ACTION, 35, 0, meta));
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isIgnoredGoal(String className, String simpleName) {
        if ("net.minecraft.world.entity.ai.goal.MeleeAttackGoal".equals(className)) return true;
        String lower = simpleName.toLowerCase(Locale.ROOT);
        for (String p : PASSIVE_GOAL_MARKERS) {
            if (lower.contains(p)) return true;
        }
        return false;
    }

    private static boolean looksLikeCombatGoal(String className, String simpleName) {
        String lower = simpleName.toLowerCase(Locale.ROOT);
        for (String marker : COMBAT_GOAL_MARKERS) {
            if (lower.contains(marker)) return true;
        }
        // Any custom mod Goal not in vanilla package is a valid non-passive candidate
        return !className.startsWith("net.minecraft.world.entity.ai.goal.");
    }

    private static String sanitizeId(String simple) {
        String clean = simple.replaceAll("[^A-Za-z0-9_]", "");
        if (clean.length() > 28) clean = clean.substring(0, 28);
        return clean.isEmpty() ? "skill" : clean;
    }

    private static String formatGoalName(String simple) {
        String s = simple;
        int dollar = s.lastIndexOf('$');
        if (dollar >= 0 && dollar + 1 < s.length()) s = s.substring(dollar + 1);
        if (s.endsWith("Goal") && s.length() > 4) s = s.substring(0, s.length() - 4);
        s = s.replaceAll("([a-z])([A-Z])", "$1 $2").trim();
        if (s.length() > 24) s = s.substring(0, 24);
        return s.isEmpty() ? "模组招式" : s;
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
