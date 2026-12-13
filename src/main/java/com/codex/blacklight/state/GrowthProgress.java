package com.codex.blacklight.state;
import com.codex.blacklight.power.GrowthUpgrade;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.FriendlyByteBuf;
import com.codex.blacklight.forge.codec.*;
import com.codex.blacklight.infection.EvolutionGain;
import net.minecraft.nbt.CompoundTag;

/** One copy-on-death attachment owns both the consume count and the permanent gains.
 * Older saves have no inheritance field and receive no retroactive meals. */
public record GrowthProgress(int upgrades,int absorbed,EvolutionGain inheritance) {
    public GrowthProgress {
        upgrades&=GrowthUpgrade.knownMask();
        absorbed=com.codex.blacklight.util.MathCompat.clamp(absorbed,0,1000000);
        if(inheritance==null)inheritance=EvolutionGain.EMPTY;
    }
    public GrowthProgress(int upgrades,int absorbed){this(upgrades,absorbed,EvolutionGain.EMPTY);}
    public static final GrowthProgress EMPTY=new GrowthProgress(0,0);
    public static final Codec<GrowthProgress> CODEC=RecordCodecBuilder.create(i->i.group(
            Codec.INT.optionalFieldOf("upgrades",0).forGetter(GrowthProgress::upgrades),
            Codec.INT.optionalFieldOf("absorbed",0).forGetter(GrowthProgress::absorbed),
            CompoundTag.CODEC.xmap(EvolutionGain::read,EvolutionGain::write)
                    .optionalFieldOf("inheritance",EvolutionGain.EMPTY).forGetter(GrowthProgress::inheritance)
    ).apply(i,GrowthProgress::new));
    public static final StreamCodec<FriendlyByteBuf,GrowthProgress> STREAM_CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,GrowthProgress::upgrades,
            ByteBufCodecs.VAR_INT,GrowthProgress::absorbed,
            ByteBufCodecs.COMPOUND_TAG.map(EvolutionGain::read,EvolutionGain::write),GrowthProgress::inheritance,
            GrowthProgress::new);
    public boolean owns(GrowthUpgrade g){return (upgrades&g.bit)!=0;}
    public GrowthProgress buy(GrowthUpgrade g){return new GrowthProgress(upgrades|g.bit,absorbed,inheritance);}
    public GrowthProgress consume(){return consume(EvolutionGain.EMPTY);}
    public GrowthProgress consume(EvolutionGain meal){
        return new GrowthProgress(upgrades,absorbed+1,inheritance.plus(meal));
    }
}
