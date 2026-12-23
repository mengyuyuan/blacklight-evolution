package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.TissueCore;
import net.minecraft.server.level.ServerPlayer;
import java.util.EnumSet;

/** Functional traits of the captured body. Never written back to the donor or the normal player body. */
final class MorphPhysiology {
    enum Function {
        FORCE("近战出力"), ARMOR("护甲"), TOUGH("韧性"), ANCHOR("抗击退"),
        SPRING("移动效率"), VITAL("生命储备"), RESERVE("组织储能"), SENSE("攻击触及"),
        WATER("水下适应"), LUNG("储氧"), REPAIR("组织恢复"), COLD("抗冻"),
        FILTER("中毒恢复"), IMMUNE("负面状态恢复"), GRIP("抓握范围"), ADRENAL("濒危机动"),
        BREATH("水下呼吸"), WALL("贴墙攀爬"), ACTION("主动技能");
        final String label;
        Function(String label){this.label=label;}
    }
    static Function function(TissueCore c) {
        return switch(c) {
            case MUSCLE, JAW, PHARYNX, CHELA, SADDLE, EXTRAORAL -> Function.FORCE;
            case CARAPACE, OSTEODERM -> Function.ARMOR;
            case NACRE, MUCUS_SHEATH -> Function.TOUGH;
            case VESTIBULAR_ORGAN, ADHESIVE_PAPILLA -> Function.ANCHOR;
            case HYDROSTAT, AIRFLOW, TRACHEA -> Function.SPRING;
            case SPLEEN, HEART, VASCULAR, BROOD_POUCH -> Function.VITAL;
            case GIZZARD, FERMENT, ABSORPTIVE, PANCREAS, CROP, FAT -> Function.RESERVE;
            case CREST, COMPOUND_EYE, INFRARED_PIT, ALARM_GLAND -> Function.SENSE;
            case BRANCHIAL_HEART, LATERAL_LINE, GILL_RAKER, ELECTRORECEPTOR, SALT_GLAND -> Function.WATER;
            case LUNG, BOOK_LUNG -> Function.LUNG;
            case HEMATOPOIETIC_MARROW, BUDDING_DISC -> Function.REPAIR;
            case COUNTERCURRENT_RETE -> Function.COLD;
            case HEPATIC_LOBE, NEPHRIC_FILTER, MALPIGHIAN_TUBULE -> Function.FILTER;
            case THYMIC_ORGAN, LYMPH_NODE_CHAIN, ECDYSIAL_COMPLEX -> Function.IMMUNE;
            case GRASP, SPINNERET -> Function.GRIP;
            case ADRENAL_COMPLEX, AUTOTOMY_RING -> Function.ADRENAL;
            case GILL_LAMELLA -> Function.BREATH;
            case SETAL_PAD -> Function.WALL;
            case TENDON, OLFACTORY_TURBINATE, HORN, PATAGIAL_WING, CAUDAL_PROPULSOR, HYDRAULIC, BLADE,
                    CLUB, TONGUE, CNIDOCYTE, ELECTRIC_ORGAN, QUILL_FIELD, VENOM_GLAND, CORROSIVE_GLAND,
                    BIPARTITE_REACTOR, SILK_GLAND, INK_SAC, ROLLING_SHIELD, CHROMATOPHORE, ECHOLOCATION,
                    BLASTEMA_NICHE -> Function.ACTION;
        };
    }

    static final MorphPhysiology EMPTY=new MorphPhysiology(EnumSet.noneOf(TissueCore.class));
    private final int[] counts=new int[Function.values().length];
    private MorphPhysiology(EnumSet<TissueCore> cores) {
        for(var c:cores)counts[function(c).ordinal()]++;
    }
    static MorphPhysiology resolve(DisguiseIdentity identity){
        if(!identity.profile().stats().nativeInfected() || !MorphGrafts.eligible(identity.appearance()))return EMPTY;
        var set=MorphGrafts.grafts(identity.appearance());
        var base=MorphGrafts.nativeCore(identity.appearance());
        if(base!=null)set.add(base);
        return set.isEmpty()?EMPTY:new MorphPhysiology(set);
    }
    int count(Function group){return counts[group.ordinal()];}
    float attack(){return 1 + count(Function.FORCE)*.04F;}
    float armor(){return count(Function.ARMOR)*2;}
    float toughness(){return count(Function.TOUGH)*1.5F;}
    float stability(){return count(Function.ANCHOR)*.10F;}
    float endurance(){return 1 + count(Function.VITAL)*.0375F + count(Function.RESERVE)*.015F;}
    double reach(){return count(Function.GRIP)*.18 + count(Function.SENSE)*.06;}
    double speed(boolean water, boolean critical) {
        return count(Function.SPRING)*.035 + (water?count(Function.WATER)*.04:0)
                + (critical?count(Function.ADRENAL)*.07:0);
    }

    // Once per second on the active server body only. No scans, potion loops, or per-tick NBT deserialization.
    void support(ServerPlayer p) {
        if(this==EMPTY || !p.isAlive() || p.isSpectator())return;
        int oxygen=count(Function.LUNG)*4+count(Function.WATER)*2;
        if(oxygen>0 && p.isUnderWater() && p.getAirSupply()<p.getMaxAirSupply())
            p.setAirSupply(Math.min(p.getMaxAirSupply(),p.getAirSupply()+oxygen));
        if(count(Function.COLD)>0 && p.getTicksFrozen()>0)p.setTicksFrozen(Math.max(0,p.getTicksFrozen()-32));
        // Only clear the tail of a short effect. Persistent and amplified curses keep their original source.
        if(count(Function.FILTER)>0) {
            var poison=p.getEffect(net.minecraft.world.effect.MobEffects.POISON);
            if(poison!=null && poison.getDuration()>0 && poison.getDuration()<=count(Function.FILTER)*15
                    && poison.getAmplifier()<2)p.removeEffect(net.minecraft.world.effect.MobEffects.POISON);
        }
        if(count(Function.IMMUNE)>0) {
            var weak=p.getEffect(net.minecraft.world.effect.MobEffects.WEAKNESS);
            if(weak!=null && weak.getDuration()>0 && weak.getDuration()<=count(Function.IMMUNE)*16
                    && weak.getAmplifier()<2)p.removeEffect(net.minecraft.world.effect.MobEffects.WEAKNESS);
        }
        if(count(Function.REPAIR)>0 && p.tickCount%100==0 && p.getHealth()<p.getMaxHealth()
                && p.hurtTime==0 && p.getFoodData().getFoodLevel()>6) {
            p.heal(.5F*count(Function.REPAIR));
            p.causeFoodExhaustion(.45F*count(Function.REPAIR));
        }
    }
}
