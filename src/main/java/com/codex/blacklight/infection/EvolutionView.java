package com.codex.blacklight.infection;

import net.minecraft.nbt.CompoundTag;

/** Small read-only projection, with no donor identities or raw mob data. */
public record EvolutionView(int stage, int quality, EvolutionTraits traits, double score, int tier, long meals, double phaseFood) {
    public EvolutionView(int stage,int quality,EvolutionTraits traits,double score,int tier,long meals) {
        this(stage,quality,traits,score,tier,meals,0);
    }
    CompoundTag write() {
        var data = new CompoundTag();
        data.putInt("stage", stage);
        data.putInt("quality", quality);
        data.put("traits", traits.write());
        data.putDouble("score", score);
        data.putInt("tier", tier);
        data.putLong("meals", meals);
        data.putDouble("phaseFood", phaseFood);
        return data;
    }

    static EvolutionView read(CompoundTag tag) {
        return tag.contains("tier") ? new EvolutionView(tag.getInt("stage"), tag.getInt("quality"),
                EvolutionTraits.read(tag.getCompound("traits")), tag.getDouble("score"),
                tag.getInt("tier"), tag.getLong("meals"), tag.getDouble("phaseFood")) : null;
    }
}
