package com.codex.blacklight.infection;

import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** The small, visible expression of server-side development. No block scans or ancestry
 * traversal from render code. Legacy phenotypes remain available until an actual molt. */
public record TissueAdaptationState(int branch,Trait trait,Habitat habitat,boolean armored,
        boolean elite,long started,String donor,int stage) {
    public enum Trait { NONE,RUSH,CRUSH,GRIP,VENOM }
    public enum Habitat { NONE,WATER,CAVE,FROST,NETHER }
    public static final int DURATION=64;
    public static final String KEY="Remodel";
    private static final Trait[] TRAITS=Trait.values();
    private static final Habitat[] HABITATS=Habitat.values();
    private static final TissueAdaptationState[] BASE={plain(0),plain(1),plain(2)};
    private static TissueAdaptationState plain(int i){return new TissueAdaptationState(i,Trait.NONE,Habitat.NONE,false,false,-1,"",0);}
    public static TissueAdaptationState baseline(String id,UUID uuid){return BASE[TissueVariation.select(id,uuid)];}
    public boolean active(){return stage>0;}
    public float progress(long now,float partial){
        if(!active()||started<0||now<started||now-started>=DURATION)return 1;
        return Math.min(1F,(now-started+(Float.isFinite(partial)?Math.max(0,Math.min(1,partial)):0))/DURATION);
    }
    public static int stage(long age){return age<TissueGrowth.MATURITY_TICKS?0:
        age<TissueGrowth.HYPERTROPHY_TICKS?1:age<TissueGrowth.ANCIENT_TICKS?2:3;}
    public static boolean rare(UUID id){
        long key=id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),27);
        return (TissueGrowth.mix(key^0x24b16ef13b8e520dL)&63L)==0;
    }
    public static Trait classify(String key,TissueInheritance.BodySource source){
        String species=key.substring(key.indexOf(':')+1);
        switch(species){
            case "rabbit","fox","wolf","horse","cat","ocelot","chicken","goat","dolphin","phantom","bat":return Trait.RUSH;
            case "cow","mooshroom","hoglin","iron_golem","ravager","turtle","polar_bear","shulker","armadillo":return Trait.CRUSH;
            case "squid","glow_squid","octopus","frog","slime","magma_cube","guardian","axolotl":return Trait.GRIP;
            case "pufferfish","cave_spider","spider","silverfish","bee","blaze","witch","wither_skeleton":return Trait.VENOM;
            default:break;
        }
        TissueCore core=TissueCore.byId(source.nativeCore());
        if(core!=null)switch(core){
            case OSTEODERM,NACRE,CLUB,HORN,CARAPACE,SADDLE:return Trait.CRUSH;
            case BLADE,PHARYNX,TONGUE,CHELA,GRASP,HYDROSTAT:return Trait.GRIP;
            case EXTRAORAL,TRACHEA,CNIDOCYTE,BOOK_LUNG:return Trait.VENOM;
            case HYDRAULIC,AIRFLOW,TENDON,MUSCLE:return Trait.RUSH;
            default:break;
        }
        return source.plan()==2?Trait.GRIP:source.plan()==0?Trait.CRUSH:Trait.RUSH;
    }
    /** Count integrated tissue only. Stable ties favour the current trait, then lexical
     * donor ID, independent of Map iteration, reloads and client language. */
    public record Diet(Trait trait,String donor) {}
    public static Diet diet(Map<String,TissueInheritance.BodySource> sources,Trait current){
        long[] score=new long[TRAITS.length],peak=new long[TRAITS.length];
        String[] donors=new String[TRAITS.length];
        for(var e:sources.entrySet()){
            var body=e.getValue();
            if(body.work()>0||!TissueInheritance.validSpecies(e.getKey()))continue;
            int i=classify(e.getKey(),body).ordinal();
            long portions=Math.min(1_000_000L,body.portions());
            score[i]+=portions;
            if(portions<=0)continue;
            if(peak[i]<portions||peak[i]==portions&&e.getKey().compareTo(donors[i])<0){
                peak[i]=portions;donors[i]=e.getKey();
            }
        }
        int winner=current.ordinal();
        for(int i=1;i<score.length;i++)if(score[i]>score[winner])winner=i;
        return score[winner]>0?new Diet(TRAITS[winner],donors[winner]):new Diet(Trait.NONE,"");
    }
    public static int direction(int inherited,Trait trait,Habitat biome,boolean plates){
        if(plates)return 2;
        if(trait!=Trait.NONE)return switch(trait){case RUSH,VENOM->1;case CRUSH->2;default->0;};
        return switch(biome){case WATER,NETHER->1;case FROST->2;case CAVE->0;default->inherited;};
    }
    public TissueCore specialty(boolean ground){
        return switch(trait){
            case RUSH->ground?TissueCore.TENDON:TissueCore.HYDROSTAT;
            case CRUSH->TissueCore.CLUB;
            case GRIP->TissueCore.TONGUE;
            case VENOM->TissueCore.CNIDOCYTE;
            default->null;
        };
    }
    /** An expressed phenotype is separate from the ledger of consumed organs.
     * Never count a learnt ability as a kill, organ, evolution point or donor. */
    public double expression(TissueCore core,boolean ground){
        if(!active()||core==null)return 0;
        if(armored&&core.defensive())return .94;
        if(elite&&(core==TissueCore.BLADE||core==TissueCore.CHELA))return 1.16;
        if(core==specialty(ground))return .86;
        return switch(habitat){
            case WATER->core==TissueCore.GILL_LAMELLA||core==TissueCore.HYDROSTAT?.78:0;
            case CAVE->core==TissueCore.TONGUE?.8:0;
            case FROST->core==TissueCore.NACRE||core==TissueCore.CLUB?.72:0;
            case NETHER->core==TissueCore.EXTRAORAL?.82:0;
            default->0;
        };
    }
    public CompoundTag write(){
        var out=new CompoundTag();
        out.putByte("Stage",(byte)stage);out.putByte("Branch",(byte)branch);
        out.putByte("Trait",(byte)trait.ordinal());out.putByte("Habitat",(byte)habitat.ordinal());
        out.putBoolean("Guard",armored);out.putBoolean("Elite",elite);out.putLong("Started",started);
        if(!donor.isEmpty())out.putString("Donor",donor);
        return out;
    }
    public static TissueAdaptationState read(CompoundTag parent,String id,UUID uuid){
        if(!parent.contains(KEY,10))return baseline(id,uuid);
        var t=parent.getCompound(KEY);
        int a=t.getInt("Stage"),b=t.getInt("Branch"),x=t.getInt("Trait"),y=t.getInt("Habitat");
        if(a<1||a>3||b<0||b>2||x<0||x>=TRAITS.length||y<0||y>=HABITATS.length)return baseline(id,uuid);
        var k=t.getString("Donor");
        return new TissueAdaptationState(b,TRAITS[x],HABITATS[y],t.getBoolean("Guard"),a==3&&t.getBoolean("Elite"),
                t.contains("Started",99)?Math.max(-1,t.getLong("Started")):-1,TissueInheritance.validSpecies(k)?k:"",a);
    }
}
