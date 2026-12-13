package com.codex.blacklight.infection;

import net.minecraft.nbt.CompoundTag;

/** Unscaled, permanent values. Physical attribute limits are applied only by the engine. */
public record EvolutionTraits(double strength, double constitution, double agility, double burst, double defense, double tenacity, double regeneration, double metabolism, double perception, double reflex, double adaptation, double potential) {
    public static final EvolutionTraits EMPTY = new EvolutionTraits(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    public static final EvolutionTraits ZERO = EMPTY;

    public EvolutionTraits {
        strength = clean(strength);
        constitution = clean(constitution);
        agility = clean(agility);
        burst = clean(burst);
        defense = clean(defense);
        tenacity = clean(tenacity);
        regeneration = clean(regeneration);
        metabolism = clean(metabolism);
        perception = clean(perception);
        reflex = clean(reflex);
        adaptation = clean(adaptation);
        potential = clean(potential);

    }

    static double clean(double value) {
        return Double.isFinite(value) && value > 0 ? value : 0;
    }

    public EvolutionTraits plus(EvolutionTraits other) {
        if (other == null || other == EMPTY) return this;
        return new EvolutionTraits(sum(strength, other.strength), sum(constitution, other.constitution), sum(agility, other.agility), sum(burst, other.burst), sum(defense, other.defense), sum(tenacity, other.tenacity), sum(regeneration, other.regeneration), sum(metabolism, other.metabolism), sum(perception, other.perception), sum(reflex, other.reflex), sum(adaptation, other.adaptation), sum(potential, other.potential));
    }

    private static double sum(double a, double b) {
        return a > Double.MAX_VALUE - b ? Double.MAX_VALUE : a + b;
    }

    public EvolutionTraits scale(double factor) {
        if (!(factor > 0) || !Double.isFinite(factor)) return EMPTY;
        return new EvolutionTraits(strength * factor, constitution * factor, agility * factor, burst * factor, defense * factor, tenacity * factor, regeneration * factor, metabolism * factor, perception * factor, reflex * factor, adaptation * factor, potential * factor);
    }

    public CompoundTag write() {
        var tag = new CompoundTag();
        tag.putDouble("strength", strength);
        tag.putDouble("constitution", constitution);
        tag.putDouble("agility", agility);
        tag.putDouble("burst", burst);
        tag.putDouble("defense", defense);
        tag.putDouble("tenacity", tenacity);
        tag.putDouble("regeneration", regeneration);
        tag.putDouble("metabolism", metabolism);
        tag.putDouble("perception", perception);
        tag.putDouble("reflex", reflex);
        tag.putDouble("adaptation", adaptation);
        tag.putDouble("potential", potential);

        return tag;
    }

    public static EvolutionTraits read(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return EMPTY;
        return new EvolutionTraits(tag.getDouble("strength"), tag.getDouble("constitution"), tag.getDouble("agility"), tag.getDouble("burst"), tag.getDouble("defense"), tag.getDouble("tenacity"), tag.getDouble("regeneration"), tag.getDouble("metabolism"), tag.getDouble("perception"), tag.getDouble("reflex"), tag.getDouble("adaptation"), tag.getDouble("potential"));
    }
    public double attackBonus() { return strength * EvolutionTuning.trait(0); }
    public double healthBonus() { return constitution * EvolutionTuning.trait(1); }
    public double speedBonus() { return agility * EvolutionTuning.trait(2); }
    public double burstBonus() { return burst * EvolutionTuning.trait(3); }
    public double armorBonus() { return defense * EvolutionTuning.trait(4); }
    public double resistanceBonus() { return tenacity * EvolutionTuning.trait(5); }
    public double regenBonus() { return regeneration * EvolutionTuning.trait(6); }
    public double metabolismBonus() { return metabolism * EvolutionTuning.trait(7); }
    public double perceptionBonus() { return perception * EvolutionTuning.trait(8); }
    public double reflexBonus() { return reflex * EvolutionTuning.trait(9); }
    public double adaptationBonus() { return adaptation * EvolutionTuning.trait(10); }
    public double potentialBonus() { return potential * EvolutionTuning.trait(11); }
    public static EvolutionTraits from(double[] v) {
        if (v.length != 12) throw new IllegalArgumentException("Expected twelve traits");
        return new EvolutionTraits(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10], v[11]);
    }
}
