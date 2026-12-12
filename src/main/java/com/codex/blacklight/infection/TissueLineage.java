package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCranium.*;

/** Anatomy is derived from the saved host and digested organs. No additional
 * state, random draws, timers, or synthetic organs are exchanged over the wire. */
public record TissueLineage(int kind,int side,float stretch,float old,float load,float spring,
                            float grip,float shell,float jaw,float heart,float radial,float upright,
                            float brace,float bulk,Style style) {
    public enum Style { STALK, BOUND, DRIVE, ANCHOR }
    public static int family(String id){
        return switch(id){
            case "minecraft:chicken" -> BIRD;
            case "minecraft:cow","minecraft:mooshroom","minecraft:goat" -> BULL;
            case "minecraft:pig","minecraft:hoglin","minecraft:zoglin" -> HOG;
            case "minecraft:zombie","minecraft:husk","minecraft:zombie_villager","minecraft:drowned" -> HUMAN;
            case "minecraft:wolf","minecraft:fox","minecraft:cat","minecraft:ocelot","minecraft:rabbit" -> HUNTER;
            default -> -1;
        };
    }
    public static float ramp(float n){
        float v=Math.max(0,Math.min(1,n));return v*v*(3-2*v);
    }
    private static float gene(TissueInheritance genes,TissueCore primary,TissueCore key){
        var organ=genes.organ(key);
        float weight=organ==null?0:(float)-Math.expm1(-organ.integrated()/39.0)
                *ramp(1-(float)(organ.maturityWork()/TissueInheritance.NEW_MATURITY_WORK));
        return Math.max(primary==key?.65F:0,weight);
    }
    private static float pair(TissueInheritance genes,TissueCore primary,TissueCore a,TissueCore b){
        return Math.max(gene(genes,primary,a),gene(genes,primary,b));
    }
    public static TissueLineage derive(String id,long seed,long age,TissueCore primary,TissueInheritance genes){
        int kind=family(id);
        if(kind<0||age<TissueGrowth.MATURITY_TICKS)return null;
        if(age<TissueGrowth.ANCIENT_TICKS&&genes.sources().values().stream().noneMatch(source->source.work()<=0))return null;
        return expression(kind,id,seed,age,primary,genes);
    }
    /** Shared organ expression for both full-body and native rig paths. The
     * caller chooses a structural bias after examining the host geometry. */
    public static TissueLineage expression(int kind,String id,long seed,long age,TissueCore primary,TissueInheritance genes){
        float radial=0,upright=0,ground=0,quick=0,heavy=0,predator=0;
        int matureKinds=0;long portions=0;
        for(var entry:genes.sources().entrySet()){
            var source=entry.getValue();
            float maturity=ramp(1-(float)(source.work()/TissueInheritance.NEW_MATURITY_WORK));
            if(maturity<=0)continue;
            if(source.work()<=0){matureKinds++;portions+=Math.min(32L,source.portions());}
            if(entry.getKey().equals(id))continue;
            float amount=maturity*(.43F+.57F*ramp((source.portions()-1)/5F));
            if(source.plan()==2)radial=Math.max(radial,amount);
            else if(source.plan()==0)upright=Math.max(upright,amount);
            else if(source.plan()==1)ground=Math.max(ground,amount);
            switch(entry.getKey()){
                case "minecraft:rabbit","minecraft:fox","minecraft:ocelot" -> quick=Math.max(quick,amount);
                case "minecraft:cow","minecraft:pig","minecraft:hoglin","minecraft:turtle" -> heavy=Math.max(heavy,amount);
                case "minecraft:wolf","minecraft:zombie","minecraft:polar_bear" -> predator=Math.max(predator,amount);
            }
        }

        float load=.42F*ramp(matureKinds/4F)+.58F*ramp(portions/16F);
        float stretch=.6F*ramp((age-48000)/66000F)+.4F*ramp((age-48000)/190000F);
        float old=ramp((age-144000)/540000F);
        float spring=Math.min(1,pair(genes,primary,TissueCore.TENDON,TissueCore.SADDLE)+quick*.55F);
        float grip=Math.min(1,Math.max(pair(genes,primary,TissueCore.GRASP,TissueCore.CHELA),
                pair(genes,primary,TissueCore.BLADE,TissueCore.HYDROSTAT))+.44F*radial+.22F*upright);
        float shell=Math.min(1,Math.max(pair(genes,primary,TissueCore.OSTEODERM,TissueCore.NACRE),
                pair(genes,primary,TissueCore.CARAPACE,TissueCore.HORN))+.42F*heavy);
        float jaw=Math.min(1,pair(genes,primary,TissueCore.JAW,TissueCore.PHARYNX)+.48F*predator);
        float heart=pair(genes,primary,TissueCore.HEART,TissueCore.VASCULAR);
        float gut=pair(genes,primary,TissueCore.FERMENT,TissueCore.GIZZARD);
        // The forward girdle takes load progressively. A young bird can still run on two legs.
        float brace=kind==BIRD||kind==HUMAN?ramp(.34F*stretch+.69F*old+.59F*load+.155F*grip+.12F*ground+.18F*radial):1;
        float bulk=Math.min(1,.56F*shell+.40F*load+.18F*old+.20F*gut+.16F*heavy);
        Style style=kind==BULL||kind==HOG?Style.DRIVE:bulk>.64F?Style.ANCHOR:
                kind==HUNTER||kind==BIRD||spring>.55F?Style.BOUND:Style.STALK;
        return new TissueLineage(kind,TissueOrgans.dominantArm(seed)==2?1:-1,stretch,old,load,spring,
                grip,shell,jaw,heart,radial,upright,brace,bulk,style);
    }
    /** Normalized clear space in front of the leading foot, measured in host widths.
     * Used by the active melee goal only. Keep path choice and melee range unchanged. */
    public double pursuit(double gap){
        float far=ramp((float)((gap-1.5)/4.5));
        float close=1-ramp((float)(gap/1.8));
        float change=switch(style){
            case DRIVE -> .105F*far-.12F*close;
            case BOUND -> (.09F+.08F*spring)*far-.055F*close;
            case ANCHOR -> -.045F-.12F*close;
            case STALK -> .09F*(1-far)*(1-close)-.065F*far-.08F*close;
        };
        return 1+change*(.36+.64*Math.max(load,stretch));
    }
}
