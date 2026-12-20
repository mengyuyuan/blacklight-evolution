package com.codex.blacklight.infection;

import java.util.*;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** One anatomical assignment per functional socket. Acquired powers remain in the server inventory. */
public final class TissueOrganLayout {
    private static final TissueCore[] CORES = TissueCore.values();
    private final Map<TissueCore,Set<String>> mounts;
    private final String body;
    private TissueOrganLayout(Map<TissueCore,Set<String>> mounts,String body){this.mounts=Map.copyOf(mounts);this.body=body;}
    public boolean mounted(TissueCore core,Bone bone){return mounts.getOrDefault(core,Set.of()).contains(bone.path());}
    public boolean fallback(TissueCore core,Bone bone){return mounts.getOrDefault(core,Set.of()).isEmpty()&&bone.path().equals(body);}
    public Set<String> sockets(TissueCore core){return mounts.getOrDefault(core,Set.of());}
    public static boolean oldDistalKit(String name){return name.startsWith("claw_")||name.startsWith("blade_")||name.equals("ulnar_blade");}
    public static int bladeSide(long seed){return TissueGrowth.sample(seed,1931)<.5F?-1:1;}
    /** Compact juvenile rigs reserve a few sockets for the dominant specialized organs.
     * No inventory mutation. Mature bodies incorporate all systems in their silhouette. */
    public static List<TissueCore> presentation(Set<TissueCore> organs,TissueCore primary){
        if(organs.size()<2)return List.copyOf(organs);
        var ordered=new ArrayList<>(organs);
        ordered.sort(Comparator.comparingInt((TissueCore c)->c==primary?-1:c.specialized()?0:1)
                .thenComparingInt(TissueCore::ordinal));
        int specialized=0;
        var visible=new ArrayList<TissueCore>();
        for(var c:ordered)if(!c.specialized()||++specialized<=4)visible.add(c);
        return List.copyOf(visible);
    }
    public static TissueOrganLayout fit(List<Bone> source,long seed){
        var bones=new ArrayList<Bone>(source.size());
        for(var b:source)if(b!=null&&b.box().usable())bones.add(b);
        if(bones.isEmpty())return new TissueOrganLayout(Map.of(),"");
        // Preserve the previous stable path order for ties, including mirrored rigs.
        bones.sort(Comparator.comparing(Bone::path));
        var fore=new ArrayList<Bone>();
        var hind=new ArrayList<Bone>();
        Bone trunk=null,head=null,tail=null;
        float mainVolume=0;
        for(var b:bones){
            float volume=b.box().volume(),score=volume*(b.role()==0?10:1);
            if(trunk==null||Float.compare(score,mainVolume)>0){trunk=b;mainVolume=score;}
            switch(b.role()){
                case 1 -> {if(head==null||Float.compare(volume,head.box().volume())>0)head=b;}
                case 2,3 -> fore.add(b);
                case 4,5 -> hind.add(b);
                case 6 -> {if(tailBone(b.path())&&(tail==null||Float.compare(volume,tail.box().volume())>0))tail=b;}
            }
        }
        float centre=trunk.modelCentre().x();int side=bladeSide(seed);
        Bone primary=pick(fore,side,centre,false),secondary=pick(fore,-side,centre,false);
        var assignments=new EnumMap<TissueCore,Set<String>>(TissueCore.class);
        put(assignments,TissueCore.BLADE,primary);
        put(assignments,TissueCore.CHELA,secondary);
        put(assignments,TissueCore.HYDROSTAT,tail==null?secondary:tail);
        var springs=new HashSet<String>();var support=hind.isEmpty()?fore:hind;
        for(int s:new int[]{-1,1}){var bone=pick(support,s,centre,true);if(bone!=null)springs.add(bone.path());}
        assignments.put(TissueCore.TENDON,Set.copyOf(springs));
        var hydraulic=new HashSet<String>();for(var bone:bones)if(bone.role()>=2&&bone.role()<=5)hydraulic.add(bone.path());
        assignments.put(TissueCore.HYDRAULIC,Set.copyOf(hydraulic));
        put(assignments,TissueCore.HORN,head);put(assignments,TissueCore.PHARYNX,head);
        put(assignments,TissueCore.SADDLE,secondary);
        put(assignments,TissueCore.CLUB,primary);
        put(assignments,TissueCore.TONGUE,head);
        put(assignments,TissueCore.CNIDOCYTE,secondary);
        for(var core:new TissueCore[]{TissueCore.GIZZARD,TissueCore.FERMENT,TissueCore.ABSORPTIVE,TissueCore.PANCREAS,TissueCore.FAT})put(assignments,core,trunk.role()==0?trunk:null);
        put(assignments,TissueCore.CROP,head);
        put(assignments,TissueCore.EXTRAORAL,head);put(assignments,TissueCore.GILL_RAKER,head);
        for(var core:CORES)if(core.vital())put(assignments,core,core==TissueCore.GILL_LAMELLA?head:trunk.role()==0?trunk:null);
        put(assignments,TissueCore.VASCULAR,trunk.role()==0?trunk:null);
        for(var core:CORES)if(core.defensive())put(assignments,core,trunk.role()==0?trunk:null);
        for(var core:CORES)if(core.specialized()){
            if(core.socketRole()==4){
                var pads=new TreeSet<String>();
                for(Bone b:hind)pads.add(b.path());
                if(pads.isEmpty())for(Bone b:fore)pads.add(b.path());
                assignments.put(core,Set.copyOf(pads));
            }else put(assignments,core,core.socketRole()==1?head:trunk.role()==0?trunk:null);
        }
        return new TissueOrganLayout(assignments,trunk.path());
    }
    private static void put(Map<TissueCore,Set<String>> map,TissueCore core,Bone bone){map.put(core,bone==null?Set.of():Set.of(bone.path()));}
    private static Bone pick(List<Bone> bones,int side,float centre,boolean rear){
        Bone best=null;
        boolean hasSide=false;
        float depth=0,volume=0;
        // The list is already in path order. Prefer the requested side, then
        // near/far Z, then the larger box. Equal scores keep the first path.
        for(var bone:bones){
            var centrePoint=bone.modelCentre();
            boolean own=side*(centrePoint.x()-centre)>.01F;
            if(hasSide&&!own)continue;
            float z=rear?-centrePoint.z():centrePoint.z(),size=bone.box().volume();
            int cmp=Float.compare(z,depth);
            if(best==null||own&&!hasSide||cmp<0||cmp==0&&Float.compare(size,volume)>0){
                best=bone;hasSide=own;depth=z;volume=size;
            }
        }
        return best;
    }
}
