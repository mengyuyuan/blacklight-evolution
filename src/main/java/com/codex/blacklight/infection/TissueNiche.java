package com.codex.blacklight.infection;

import net.minecraft.nbt.CompoundTag;
import java.util.EnumMap;

/** Learned specializations. Only five evidence counters, the last paid generation and its bud
 * are saved. Organs themselves live exclusively in the existing inherited anatomy. */
public final class TissueNiche {
    private TissueNiche() {}
    public enum Path {
        HUNT(TissueCore.TENDON,TissueCore.TONGUE),
        GUARD(TissueCore.OSTEODERM,TissueCore.NACRE),
        WATER(TissueCore.GILL_LAMELLA,TissueCore.GILL_RAKER),
        FORAGE(TissueCore.GIZZARD,TissueCore.FERMENT),
        COLONY(TissueCore.VASCULAR,TissueCore.HEART);

        final TissueCore first,second;
        Path(TissueCore first,TissueCore second){this.first=first;this.second=second;}
        TissueCore next(TissueInheritance genes,TissueCore nativeCore,boolean ground){
            // A terrestrial leap requires grounded movement. A swimmer or flier uses a gripping organ.
            var a=this==HUNT&&!ground?TissueCore.TONGUE:first;
            var b=this==HUNT&&!ground?TissueCore.CHELA:second;
            if(a!=nativeCore&&genes.organ(a)==null)return a;
            if(b!=nativeCore&&genes.organ(b)==null)return b;
            for(var core:sequence())if(core!=nativeCore&&genes.organ(core)==null)return core;
            return null;
        }
        private java.util.List<TissueCore> sequence(){
            return switch(this){
                case HUNT->java.util.List.of(TissueCore.OLFACTORY_TURBINATE,TissueCore.ADRENAL_COMPLEX,TissueCore.VENOM_GLAND);
                case WATER->java.util.List.of(TissueCore.CAUDAL_PROPULSOR,TissueCore.LATERAL_LINE,TissueCore.ELECTRORECEPTOR,TissueCore.ELECTRIC_ORGAN);
                case GUARD->java.util.List.of(TissueCore.ROLLING_SHIELD,TissueCore.QUILL_FIELD,TissueCore.ECDYSIAL_COMPLEX);
                case FORAGE->java.util.List.of(TissueCore.HEPATIC_LOBE,TissueCore.NEPHRIC_FILTER,TissueCore.BLASTEMA_NICHE);
                case COLONY->java.util.List.of(TissueCore.ALARM_GLAND,TissueCore.BROOD_POUCH,TissueCore.BUDDING_DISC);
            };
        }
    }
    private static final Path[] PATHS=Path.values();
    private static final TissueCore[] CORES=TissueCore.values();
    public static final int COST=4;
    public enum Phase { LEARNING, IMMATURE, WAITING, HUNGRY, FORMING, ACTIVE, INTEGRATING }
    private static final Phase[] PHASES=Phase.values();
    public record Result(TissueInheritance genes,int reserve,int display,TissueCore bud) {}
    public record Status(Path path,TissueCore core,Phase phase,int percent) {
        public int pack(){
            return path.ordinal()+1|((core.ordinal()+1)<<4)|(phase.ordinal()<<12)|(clamp(percent)<<16);
        }
    }
    public static Status status(int packed){
        int path=(packed&15)-1,core=((packed>>>4)&255)-1,stage=(packed>>>12)&15;
        if(path<0||path>=PATHS.length||core<0||core>=CORES.length||stage>=PHASES.length)return null;
        return new Status(PATHS[path],CORES[core],PHASES[stage],clamp(packed>>>16));
    }
    private static int clamp(int n){return Math.min(100,Math.max(0,n));}
    private static int score(CompoundTag data,Path path){return clamp(data.getInt(path.name()));}
    public static void record(CompoundTag data,Path path,int amount){
        if(amount>0)data.putInt(path.name(),clamp(score(data,path)+clamp(amount)));
    }
    public static CompoundTag read(CompoundTag src){
        var data=new CompoundTag();
        for(Path p:PATHS)record(data,p,score(src,p));
        if(src.getLong("Generation")>0)data.putLong("Generation",src.getLong("Generation"));
        var core=TissueCore.byId(src.getString("Bud"));
        if(core!=null)for(Path p:PATHS)if(p.name().equals(src.getString("Path"))&&
                (core==p.first||core==p.second||p.sequence().contains(core)||p==Path.HUNT&&core==TissueCore.CHELA)){
            data.putString("Bud",core.key());data.putString("Path",p.name());
        }
        return data;
    }
    private static int previous(CompoundTag data,TissueInheritance genes){
        if(!data.contains("Bud"))return 0;
        TissueCore core=TissueCore.byId(data.getString("Bud"));
        var organ=core==null?null:genes.organ(core);
        if(organ==null)return 0;
        for(Path p:PATHS)if(p.name().equals(data.getString("Path"))){
            int percent=(int)Math.floor(100*(1-organ.maturityWork()/TissueInheritance.NEW_MATURITY_WORK));
            return new Status(p,core,organ.mature()?Phase.ACTIVE:Phase.FORMING,percent).pack();
        }
        return 0;
    }
    /** The mature host can pay for at most one new bud per growth generation.
     * No fabricated prey, meals, combat drops, research points or evolved-form credit. */
    public static Result develop(CompoundTag data,TissueInheritance genes,TissueCore nativeCore,long seed,
                                 long age,int reserve,boolean ground){
        int last=previous(data,genes);
        if(nativeCore==null||data.isEmpty())return new Result(genes,reserve,0,null);
        if(last!=0&&status(last).phase()==Phase.FORMING)return new Result(genes,reserve,last,null);
        Path path=null;TissueCore candidate=null;int best=0;
        int offset=(int)Math.floorMod(TissueGrowth.mix(seed), (long)PATHS.length);
        for(int i=0;i<PATHS.length;i++){
            Path p=PATHS[(i+offset)%PATHS.length];int n=score(data,p);
            if(n<=best)continue;
            var core=p.next(genes,nativeCore,ground);
            if(core!=null){path=p;candidate=core;best=n;}
        }
        if(path==null)return new Result(genes,reserve,last,null);
        long generation=TissueGrowth.generation(age);
        boolean used=generation>0&&generation<=data.getLong("Generation");
        if(last!=0&&used&&best<100)return new Result(genes,reserve,last,null);
        Phase phase=best<100?Phase.LEARNING:generation==0?Phase.IMMATURE:used?Phase.WAITING:
                TissueDevelopment.integrating(genes)?Phase.INTEGRATING:reserve<COST+2?Phase.HUNGRY:null;
        if(phase!=null)return new Result(genes,reserve,new Status(path,candidate,phase,best).pack(),null);
        var organs=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        organs.putAll(genes.organs());
        long variant=TissueGrowth.mix(seed^TissueGrowth.mix(candidate.key().hashCode()));
        organs.put(candidate,new TissueInheritance.Organ(0,55,TissueInheritance.DIGEST_WORK,
                TissueInheritance.NEW_MATURITY_WORK,0,variant,-1,OrganQuality.forSeed(seed,candidate)));
        var next=new TissueInheritance(organs,genes.meals(),genes.points(),genes.qualified(),genes.lastOperation(),
                TissueGrowth.advance(genes.revision(),1),genes.acquiredOrgans(),genes.dormant(),genes.sources());
        data.putLong("Generation",generation);
        data.putString("Bud",candidate.key());data.putString("Path",path.name());data.remove(path.name());
        return new Result(next,reserve-COST,new Status(path,candidate,Phase.FORMING,0).pack(),candidate);
    }
}
