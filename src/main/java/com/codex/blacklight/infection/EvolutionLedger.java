package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.power.CombatScale;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.*;

/** Server-owned receipts. The ledger never contains a living entity, world reference or foreign NBT. */
public final class EvolutionLedger {
    private EvolutionLedger() {}
    private static final String KEY = "BlacklightEvolution";
    static final String VIEW = "EvolutionView";
    private static final Map<Mob, EvolutionStats> ACTIVE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ResourceLocation SPEED = key("speed"), REFLEX = key("reflex"),
            RANGE = key("range"), TOUGHNESS = key("toughness"), RESISTANCE = key("resistance");

    private static ResourceLocation key(String suffix) {
        return ResourceLocation.fromNamespaceAndPath("blacklight", "evolution_" + suffix);
    }

    public static EvolutionGain gain(Mob mob) {
        if (mob == null || !mob.getPersistentData().contains(KEY, 10)) return EvolutionGain.EMPTY;
        return EvolutionGain.read(mob.getPersistentData().getCompound(KEY).getCompound("gain"));
    }

    public static long meals(Mob mob) {
        return mob == null ? 0 : Math.max(0, mob.getPersistentData().getCompound(KEY).getLong("meals"));
    }

    private static double base(AttributeInstance attribute) {
        return attribute == null ? 0 : EvolutionTraits.clean(attribute.getBaseValue());
    }

    public static void captureSource(CompoundTag hostData, BlacklightInfectedHost host, Mob source) {
        var clean = new CompoundTag();
        clean.putDouble("hp", base(source.getAttribute(Attributes.MAX_HEALTH)));
        clean.putDouble("attack", base(source.getAttribute(Attributes.ATTACK_DAMAGE)));
        for (var type : List.of(Attributes.ARMOR, Attributes.ARMOR_TOUGHNESS)) {
            var from = source.getAttribute(type);
            if (from == null) continue;
            double floor = base(host.getAttribute(type));
            double delta = Math.max(floor, from.getValue()) - Math.max(floor, base(from));
            clean.putDouble(type == Attributes.ARMOR ? "armor" : "toughness", delta);
        }
        hostData.put("EvolutionSource", clean);
    }

    /** Snapshot before a consume session destroys the target. Base values exclude equipment,
     * effects, unit conversion, and our projections. A trait contribution is inherited once. */
    public static EvolutionGain quote(Mob victim) {
        return quote(victim, false);
    }

    /** Only a confirmed infected-on-infected capture uses the higher health fraction.
     * The player and ordinary feeding paths never call this overload. */
    public static EvolutionGain competitionQuote(Mob victim) {
        return quote(victim, true);
    }

    private static EvolutionGain quote(Mob victim, boolean competition) {
        if (victim == null || victim.level().isClientSide) return EvolutionGain.EMPTY;
        double health = base(victim.getAttribute(Attributes.MAX_HEALTH));
        double attack = base(victim.getAttribute(Attributes.ATTACK_DAMAGE));
        double armor = base(victim.getAttribute(Attributes.ARMOR));
        double toughness = base(victim.getAttribute(Attributes.ARMOR_TOUGHNESS));
        var earned = gain(victim);
        var traits = earned.traits();
        boolean tissue = victim instanceof BlacklightInfectedHost || NativeInfection.active(victim);
        if (tissue) {
            var stats = calculate(victim, earned);
            if (victim instanceof BlacklightInfectedHost host) {
                var data = host.hostData();
                if (data.contains("EvolutionSource", 10) && !host.hasMultipartBody()) {
                    var source = data.getCompound("EvolutionSource");
                    var rules = InfectionStatScaling.rules();
                    double hp = source.getDouble("hp");
                    double oldHp = data.getDouble("InfectionSourceHealth");
                    // Remove just the conversion-time difference, preserving later permanent base edits.
                    health += InfectionStatScaling.health(hp,rules) - InfectionStatScaling.health(oldHp,rules);
                    attack += InfectionStatScaling.attack(hp,source.getDouble("attack"),rules)
                            - InfectionStatScaling.attack(oldHp,data.getDouble("InfectionSourceAttack"),rules);
                    armor -= source.getDouble("armor");
                    toughness -= source.getDouble("toughness");
                }
            } else {
                var rules = InfectionStatScaling.rules();
                attack = InfectionStatScaling.attack(health, attack, rules);
                health = InfectionStatScaling.health(health, rules);
            }
            health *= stats.healthFactor() + (victim instanceof BlacklightInfectedHost h && h.hasMultipartBody() ? 0 : stats.tissueSupport());
            attack *= stats.attackFactor();
            armor += EvolutionTuning.branch(stats.branch(), 4);
            traits = stats.traits();
        }
        return EvolutionStats.inherit(new EvolutionGain(health + earned.health(), attack + earned.attack(),
                armor + earned.armor(), toughness + earned.toughness(), earned.regen(), traits), competition && tissue);
    }

    public static boolean received(Mob eater, UUID operation) {
        if (operation == null || !eater.getPersistentData().contains(KEY, 10)) return false;
        var tag = eater.getPersistentData().getCompound(KEY);
        for (int i = 0; i < 16; i++) {
            String slot = "receipt" + i;
            if (tag.hasUUID(slot) && operation.equals(tag.getUUID(slot))) return true;
        }
        return false;
    }

    /** Successful meals only. Source-side death markers and gene operations guard re-entry.
     * The small persistent receipt ring also covers interleaved callbacks across a save. */
    public static boolean accept(Mob eater, UUID operation, EvolutionGain meal) {
        if (eater == null || operation == null || meal == null || meal.equals(EvolutionGain.EMPTY)
                || eater.level().isClientSide || TissueSubject.of(eater) == null) return false;
        if (received(eater, operation)) return false;
        var tag = eater.getPersistentData().getCompound(KEY);
        long count = meals(eater);
        tag.putUUID("receipt" + (count % 16), operation);
        tag.putLong("meals", count == Long.MAX_VALUE ? count : count + 1);
        tag.put("gain", gain(eater).plus(meal).write());
        eater.getPersistentData().put(KEY, tag);
        if (eater instanceof BlacklightInfectedHost host) host.refreshEvolution();
        else NativeInfection.refreshStats(eater);
        return true;
    }

    static EvolutionStats calculate(Mob mob, EvolutionGain permanent) {
        var state = TissueRemodeling.state(mob);
        int branch = state.active() ? state.branch() : -1;
        long seed = TissueOrgans.seed(mob.getUUID());
        if (mob instanceof BlacklightInfectedHost host) {
            if (host.giantBoss() || host.devourerIdentity()) return EvolutionStats.EMPTY;
            var frame = host.tissueFrame();
            double volume = frame.x * frame.y * frame.z * Math.pow(host.tissueBodyScale(), 3);
            return EvolutionStats.of(host.tissueAge(), branch, volume, permanent,
                    host.tissueInheritance(), host.knownNativeTissueCore(), seed);
        }
        var data = mob.getPersistentData().getCompound(NativeInfection.DATA);
        return EvolutionStats.of(data.getLong("Age"), branch, Math.pow(NativeInfection.bodyScale(mob), 3),
                permanent, NativeTissue.inheritance(mob), NativeTissue.knownCore(mob), seed);
    }

    public static EvolutionStats stats(Mob mob) {
        if (mob == null || mob.level().isClientSide) return EvolutionStats.EMPTY;
        var cached = ACTIVE.get(mob);
        if (cached != null) return cached;
        if (TissueSubject.of(mob) == null) return EvolutionStats.EMPTY;
        return calculate(mob, gain(mob));
    }

    public static EvolutionStats refresh(Mob mob) {
        var result = calculate(mob, gain(mob));
        ACTIVE.put(mob, result);
        return result;
    }

    static void clear(Mob mob) {
        ACTIVE.remove(mob);
        mob.getPersistentData().remove(KEY);
        apply(mob, EvolutionStats.EMPTY);
    }

    public static void apply(Mob mob, EvolutionStats stats) {
        var add = AttributeModifier.Operation.ADD_VALUE;
        var multiply = AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        CombatScale.exactModifier(mob.getAttribute(Attributes.MOVEMENT_SPEED), SPEED, stats.speed() - 1, multiply);
        CombatScale.exactModifier(mob.getAttribute(Attributes.ATTACK_SPEED), REFLEX, stats.cadence() - 1, multiply);
        CombatScale.exactModifier(mob.getAttribute(Attributes.FOLLOW_RANGE), RANGE, stats.traits().perceptionBonus(), add);
        CombatScale.exactModifier(mob.getAttribute(Attributes.ARMOR_TOUGHNESS), TOUGHNESS, stats.permanent().toughness(), add);
        CombatScale.exactModifier(mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE), RESISTANCE,
                stats.traits().resistanceBonus() + Math.max(0, 1 - 1 / EvolutionTuning.mass(stats.volume(), 1)), add);
    }

    public static double repair(Mob mob, double ordinary, double paid) {
        var state = stats(mob);
        double extra = state.regen();
        if (state.mutated() && paid > 0 && extra > 0 && mob.getHealth() < mob.getMaxHealth() * .35F) {
            var tag = mob.getPersistentData().getCompound(KEY);
            long now = mob.level().getGameTime();
            if (now >= tag.getLong("nextSurge")) {
                extra += Math.max(extra, ordinary) * EvolutionTuning.mutationSeconds();
                tag.putLong("nextSurge", now + 600);
                mob.getPersistentData().put(KEY, tag);
            }
        }
        return (ordinary * state.healing() + extra) * paid;
    }

    static double fallback(Mob mob, double initial) {
        var stats = stats(mob);
        return initial * stats.attackFactor() + stats.attack();
    }

    private static double value(AttributeInstance instance) {
        return instance == null ? 0 : instance.getValue();
    }

    public static CompoundTag projection(Mob mob) {
        var s = stats(mob);
        if (s == EvolutionStats.EMPTY) return new CompoundTag();
        double attack = mob.getAttribute(Attributes.ATTACK_DAMAGE) == null
                ? fallback(mob, com.codex.blacklight.config.InfectionEcologyConfig.value(
                    com.codex.blacklight.config.InfectionEcologyConfig.FALLBACK_DAMAGE))
                : mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
        // Estimate a standard melee rotation. Native fallback has a fixed 14-tick windup.
        int windup = mob instanceof BlacklightInfectedHost || mob.getAttribute(Attributes.ATTACK_DAMAGE) != null ? 0 : 14;
        double attacks = 20.0 / (windup + s.recover(20));
        var subject = TissueSubject.of(mob);
        double control = subject == null ? 0 : Math.min(1, .5 * subject.power(TissueCore.GRASP)
                + .25 * subject.power(TissueCore.CLUB) + .25 * subject.power(TissueCore.ADHESIVE_PAPILLA));
        double score = ThreatRating.score(CombatScale.originalMaximum(mob), attack, attacks,
                value(mob.getAttribute(Attributes.ARMOR)), value(mob.getAttribute(Attributes.ARMOR_TOUGHNESS)),
                s.regen(), value(mob.getAttribute(Attributes.MOVEMENT_SPEED)),
                control);
        return new EvolutionView(s.stage(), s.quality().ordinal(), s.traits(), score,
                EvolutionTuning.tier(score), meals(mob), s.cost() * TissueMetabolism.phaseFood(s.age())).write();
    }

    public static EvolutionView view(Mob mob) {
        if (mob == null) return null;
        if (mob instanceof BlacklightInfectedHost host) return EvolutionView.read(host.evolutionProjection());
        return EvolutionView.read(NativeTissue.snapshot(mob).getCompound(VIEW));
    }
}
