package com.codex.blacklight.infection;

import net.minecraft.nbt.CompoundTag;

/** Unscaled, permanent values. Physical attribute limits are applied only by the engine. */
public record EvolutionGain(double health, double attack, double armor, double toughness, double regen, EvolutionTraits traits) {
    public static final EvolutionGain EMPTY = new EvolutionGain(0, 0, 0, 0, 0, EvolutionTraits.EMPTY);
    public static final EvolutionGain ZERO = EMPTY;

    public EvolutionGain {
        health = clean(health);
        attack = clean(attack);
        armor = clean(armor);
        toughness = clean(toughness);
        regen = clean(regen);
        if (traits == null) traits = EvolutionTraits.EMPTY;
    }

    static double clean(double value) {
        return Double.isFinite(value) && value > 0 ? value : 0;
    }

    public EvolutionGain plus(EvolutionGain other) {
        if (other == null || other == EMPTY) return this;
        return new EvolutionGain(sum(health, other.health), sum(attack, other.attack), sum(armor, other.armor), sum(toughness, other.toughness), sum(regen, other.regen), traits.plus(other.traits));
    }

    private static double sum(double a, double b) {
        return a > Double.MAX_VALUE - b ? Double.MAX_VALUE : a + b;
    }

    public EvolutionGain scale(double factor) {
        if (!(factor > 0) || !Double.isFinite(factor)) return EMPTY;
        return new EvolutionGain(health * factor, attack * factor, armor * factor, toughness * factor, regen * factor, traits.scale(factor));
    }

    public CompoundTag write() {
        var tag = new CompoundTag();
        tag.putDouble("health", health);
        tag.putDouble("attack", attack);
        tag.putDouble("armor", armor);
        tag.putDouble("toughness", toughness);
        tag.putDouble("regen", regen);
        tag.put("traits", traits.write());
        return tag;
    }

    public static EvolutionGain read(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return EMPTY;
        return new EvolutionGain(tag.getDouble("health"), tag.getDouble("attack"), tag.getDouble("armor"), tag.getDouble("toughness"), tag.getDouble("regen"), EvolutionTraits.read(tag.getCompound("traits")));
    }

    public double totalHealth() { return health + traits.healthBonus(); }
    public double totalAttack() { return attack + traits.attackBonus(); }
    public double totalArmor() { return armor + traits.armorBonus(); }
    public double totalRegen() { return regen + traits.regenBonus(); }
}
