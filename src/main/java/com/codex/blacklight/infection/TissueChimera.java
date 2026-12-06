package com.codex.blacklight.infection;

import java.util.*;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** Donor anatomy changes body topology. No entity IDs select a pre-authored monster. */
public final class TissueChimera {
    public static final int APEX_CROWN=1,APEX_DORSAL_RIDGE=2,APEX_REACTOR_CORE=4,APEX_SERAPH_WINGS=8,APEX_FLOATING_SPINES=16,APEX_TWIN_TAILS=32;
    public static final int APEX_ALL_ORGANS=APEX_CROWN|APEX_DORSAL_RIDGE|APEX_REACTOR_CORE|APEX_SERAPH_WINGS|APEX_FLOATING_SPINES|APEX_TWIN_TAILS;
    public static final int APEX_CARAPACE_WRAP=64,APEX_KAIJU_SPIRES=128,APEX_ABYSSAL_CROWN=256,APEX_BEHEMOTH_HORNS=512;
    public static final int ARCHETYPE_SERAPH=0,ARCHETYPE_KAIJU=1,ARCHETYPE_ABYSSAL=2;
    public record Palette(int armorTint,int veinRgb,int coreRgb,int auraRgb){}
    public static Palette apexPalette(int archetype,String speciesId,long seed){
        String sp=speciesId==null?"":speciesId.toLowerCase(Locale.ROOT);
        if(archetype==ARCHETYPE_ABYSSAL)return new Palette(0xff221830,0xb838ff,0xec90ff,0x8e20f0);
        if(archetype==ARCHETYPE_KAIJU){
            if(sp.contains("sculk")||sp.contains("warden")||sp.contains("guardian")||sp.contains("ice")||sp.contains("polar"))
                return new Palette(0xff1c2632,0x18d8ff,0x88f8ff,0x0cb0ff);
            return new Palette(0xff281e1c,0xff6e18,0xffd248,0xff5410);
        }
        if(sp.contains("zombie")||sp.contains("blacklight")||sp.contains("villager")||sp.contains("husk")||sp.contains("drowned"))
            return new Palette(0xff241c26,0xff2840,0xff6830,0xff2038);
        return new Palette(0xff282422,0xffc030,0xfff2a8,0xff9e18);
    }
    private static final java.util.regex.Pattern APPENDAGE=java.util.regex.Pattern.compile("(?:^|_)(?:tentacle|tendril|pseudopod|appendage)_?([0-9]*)(?:_|$)");
    public static int appendageRole(String path,int fallback){
        String leaf=path.substring(path.lastIndexOf('/')+1).replaceAll("([a-z])([A-Z])","$1_$2").toLowerCase(Locale.ROOT);
        var match=APPENDAGE.matcher(leaf);if(!match.find())return fallback;
        String index=match.group(1);int side=index.isEmpty()?path.hashCode():index.charAt(index.length()-1)-'0';
        return 2+(side&1);
    }
    public record Part(String name,int role,V pivot,List<V> vertices,List<int[]> faces,List<float[]> uv,List<Integer> colors,int material) {
        public Part(String name,int role,V pivot,List<V> vertices,List<int[]> faces,List<float[]> uv,List<Integer> colors){this(name,role,pivot,vertices,faces,uv,colors,-1);}
        public Part(String name,int role,V pivot,List<V> vertices,List<int[]> faces){this(name,role,pivot,vertices,faces,Collections.nCopies(faces.size(),new float[]{0,0,1,0,1,1,0,1}),Collections.nCopies(faces.size(),-1));}
        public Part(String name,int role,V pivot,List<V> vertices,List<int[]> faces,List<float[]> uv){this(name,role,pivot,vertices,faces,uv,Collections.nCopies(faces.size(),-1));}
    }
    public record Body(List<Part> parts,Box bounds,Box trunk) {
        public Body(List<Part> parts,Box bounds){this(parts,bounds,parts.stream().filter(p->p.role()==0).max(Comparator.comparingDouble(TissueChimera::volume)).map(p->TissueChimera.bounds(p.vertices())).orElse(bounds));}
    }
    public record Donor(String species,TissueInheritance.BodySource source,Body body) {}
    public record Piece(String species,String name,int role,V pivot,V root,List<V> vertices,List<int[]> faces,List<float[]> uv,List<Integer> colors,int material) {}
    public record Mapping(V origin,V root,float scale){public V point(V p){return root.add(p.sub(origin).mul(scale));}}
    public record Assembly(List<Piece> pieces,Set<String> species,boolean uprightUpper,Mapping upper) {}
    private TissueChimera(){}
    /** The new upper body already contains the donor's evolved bulk. Keep the
     * receiver's supporting anatomy readable instead of growing it twice.
     * This is a render field only; the saved genes and combat state are intact. */
    public static TissueEvolution.State receiverEvolution(TissueEvolution.State nativeState,TissueEvolution.State inherited,float upperGrowth){
        float g=com.codex.blacklight.forge.WingMath.clamp(upperGrowth,0,1),share=1-.82F*g;
        var a=inherited.aggregate();
        var aggregate=g>=1?TissueAggregate.Form.NONE:new TissueAggregate.Form(a.amount()*(1-g),a.radial(),a.quadruped(),a.upright(),a.handedness());
        return new TissueEvolution.State(inherited.generation(),nativeState.muscle()+(inherited.muscle()-nativeState.muscle())*share,
                nativeState.carapace()+(inherited.carapace()-nativeState.carapace())*share,
                nativeState.jaw()+(inherited.jaw()-nativeState.jaw())*share,
                nativeState.grasp()+(inherited.grasp()-nativeState.grasp())*share,
                nativeState.crest()+(inherited.crest()-nativeState.crest())*share,aggregate);
    }
    public static float growth(TissueInheritance.BodySource source,double visualWork){
        float t=(float)com.codex.blacklight.forge.WingMath.clamp((TissueInheritance.NEW_MATURITY_WORK-Math.max(0,source.work()-com.codex.blacklight.forge.WingMath.clamp(visualWork,0,20)))/600,0,1);
        return t*t*(3-2*t);
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input){
        return assemble(host,hostPlan,input,null);
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input,Box hostThorax){
        return assemble(host,hostPlan,input,hostThorax,host.high().y()+host.span(1)*.5F);
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input,Box hostThorax,float floor){
        return assemble(host,hostPlan,input,hostThorax,floor,8);
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input,Box hostThorax,float floor,int accessorySockets){
        return assemble(host,hostPlan,input,hostThorax,floor,accessorySockets,false);
    }
    public static int apexTier(TissueInheritance genes){
        if(genes==null)return 0;
        long meals=genes.meals(),organs=genes.acquiredOrgans();int species=genes.sources().size();
        if(meals>=16||organs>=9||species>=4)return 2;
        if(meals>=10||organs>=7||species>=3)return 1;
        return 0;
    }
    public static int apexMask(TissueInheritance genes){
        int tier=apexTier(genes);
        if(tier<=0)return 0;
        int mask=0;long meals=genes.meals();int species=genes.sources().size();
        if(hasAnyCore(genes,TissueCore.HORN,TissueCore.CREST,TissueCore.OSTEODERM)||meals>=10)mask|=APEX_CROWN;
        if(hasAnyCore(genes,TissueCore.CARAPACE,TissueCore.OSTEODERM,TissueCore.NACRE)||species>=2)mask|=APEX_DORSAL_RIDGE;
        if(hasAnyCore(genes,TissueCore.HEART,TissueCore.BRANCHIAL_HEART,TissueCore.VASCULAR,TissueCore.LUNG,TissueCore.MUSCLE)||meals>=12)mask|=APEX_REACTOR_CORE;
        if(tier>=2&&(meals>=16||species>=3))mask|=APEX_SERAPH_WINGS;
        if(tier>=2&&(hasAnyCore(genes,TissueCore.BLADE,TissueCore.CNIDOCYTE,TissueCore.TONGUE,TissueCore.EXTRAORAL,TissueCore.CHELA)||meals>=18))mask|=APEX_FLOATING_SPINES;
        if(tier>=2&&(meals>=20||species>=3))mask|=APEX_TWIN_TAILS;
        return mask;
    }
    public static int apexArchetype(int hostPlan,TissueInheritance genes){
        if(hostPlan==2)return ARCHETYPE_ABYSSAL;
        if(hostPlan==1)return ARCHETYPE_KAIJU;
        if(genes!=null&&hasAnyCore(genes,TissueCore.HYDROSTAT,TissueCore.CNIDOCYTE)&&!hasAnyCore(genes,TissueCore.BLADE,TissueCore.HORN))return ARCHETYPE_ABYSSAL;
        if(genes!=null&&hasAnyCore(genes,TissueCore.CARAPACE,TissueCore.OSTEODERM)&&!hasAnyCore(genes,TissueCore.BLADE)
                &&genes.sources().keySet().stream().noneMatch(s->s.contains("hippogryph")||s.contains("dragon")||s.contains("bat")||s.contains("phantom")||s.contains("bird")))
            return ARCHETYPE_KAIJU;
        return ARCHETYPE_SERAPH;
    }
    public static int apexMask(int hostPlan,TissueInheritance genes){
        int mask=apexMask(genes);
        if(mask==0)return 0;
        int archetype=apexArchetype(hostPlan,genes);
        if(archetype==ARCHETYPE_KAIJU){
            mask&=~(APEX_CROWN|APEX_SERAPH_WINGS|APEX_FLOATING_SPINES|APEX_TWIN_TAILS);
            mask|=APEX_BEHEMOTH_HORNS|APEX_KAIJU_SPIRES|APEX_DORSAL_RIDGE|APEX_REACTOR_CORE|APEX_CARAPACE_WRAP;
        }else if(archetype==ARCHETYPE_ABYSSAL){
            mask&=~(APEX_CROWN|APEX_SERAPH_WINGS|APEX_CARAPACE_WRAP|APEX_DORSAL_RIDGE);
            mask|=APEX_ABYSSAL_CROWN|APEX_FLOATING_SPINES|APEX_REACTOR_CORE|APEX_TWIN_TAILS;
        }else{
            mask&=~(APEX_TWIN_TAILS|APEX_KAIJU_SPIRES|APEX_ABYSSAL_CROWN|APEX_BEHEMOTH_HORNS);
            mask|=APEX_CARAPACE_WRAP|APEX_CROWN|APEX_REACTOR_CORE;
        }
        return mask;
    }
    public static float colossalAnimTimeScale(float bodyScale){
        if(!Float.isFinite(bodyScale)||bodyScale<=1F)return 1F;
        return (float)(1.0/(1.0+0.45*Math.log1p(bodyScale-1F)));
    }
    private static boolean hasAnyCore(TissueInheritance genes,TissueCore... cores){
        for(var c:cores){var o=genes.organ(c);if(o!=null&&o.integrated()+o.pending()>0)return true;}
        return false;
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input,Box hostThorax,float floor,int accessorySockets,boolean hostWinged){
        return assemble(host,hostPlan,input,hostThorax,floor,accessorySockets,hostWinged,0,0);
    }
    public static Assembly assemble(Box host,int hostPlan,List<Donor> input,Box hostThorax,float floor,int accessorySockets,boolean hostWinged,int apexTier,int apexMask){
        var donors=input.stream().filter(d->d.body()!=null&&!d.body().parts().isEmpty()).sorted(Comparator.comparing(Donor::species)).toList();
        var pieces=new ArrayList<Piece>();var expressed=new TreeSet<String>();
        V centre=host.centre();float width=host.span(0),height=host.span(1),depth=host.span(2);
        boolean upright=false,softBody=false,winged=false,radialLimbs=false,tailed=false,heavyArms=false;Mapping upperMapping=null;
        Donor upperDonor=null;Box upperTorsoBox=null;
        if(hostPlan==2){
            for(var d:donors){
                if(d.source.plan()!=0)continue;
                var parts=d.body.parts;
                var torso=parts.stream().filter(p->p.role==0).max(Comparator.comparingDouble(TissueChimera::volume)).orElse(null);
                if(torso==null)continue;
                Box trunk=d.body.trunk;V waist=new V(trunk.centre().x(),trunk.high().y(),trunk.centre().z());
                var upper=parts.stream().filter(p->p.role>=0&&p.role<=3).toList();
                var selected=bounds(upper.stream().flatMap(p->p.vertices.stream()).toList());
                float scale=Math.max(width*.95F,height*.85F)/Math.max(1,trunk.span(1));
                scale=Math.min(scale,width*3/Math.max(1,waist.y()-selected.low().y()));
                scale=com.codex.blacklight.forge.WingMath.clamp(scale,.45F,1.35F);
                // Body tissue carries the fusion. A head joint is never an attachment socket.
                Box thorax=hostThorax==null?host:hostThorax;
                V root=new V(thorax.centre().x(),thorax.low().y()+thorax.span(1)*.05F,thorax.low().z()+thorax.span(2)*.30F);
                int beforeUpper=pieces.size();
                for(var p:upper)add(pieces,d,p,waist,root,scale,0);
                var torsoVerts=pieces.subList(beforeUpper,pieces.size()).stream().filter(p->p.role()==0).flatMap(p->p.vertices().stream()).toList();
                upperTorsoBox=torsoVerts.isEmpty()?bounds(pieces.subList(beforeUpper,pieces.size()).stream().flatMap(p->p.vertices().stream()).toList()):bounds(torsoVerts);
                upperMapping=new Mapping(waist,root,scale);
                connector(pieces,d.species,"upper_body_fusion",root.add(new V(0,height*.45F,depth*.16F)),root,width*.32F,depth*.30F);
                upright=true;upperDonor=d;expressed.add(d.species);
                break;
            }
        }
        boolean hasWings=donors.stream().anyMatch(d->!(d.source.plan()==0&&hostPlan==2)&&d.body.parts.stream().anyMatch(TissueChimera::isWingPart));
        boolean kaijuProfile=apexTier>0&&(apexMask&APEX_KAIJU_SPIRES)!=0;
        boolean abyssalProfile=apexTier>0&&(apexMask&APEX_ABYSSAL_CROWN)!=0;
        boolean seraphProfile=apexTier>0&&(apexMask&APEX_SERAPH_WINGS)!=0&&(apexMask&APEX_CARAPACE_WRAP)!=0;
        boolean suppressDonorWings=kaijuProfile||abyssalProfile;
        boolean suppressTendrils=kaijuProfile||seraphProfile;
        boolean suppressArachnidLegs=kaijuProfile||seraphProfile;
        float capturedWingSpan=0F;
        for(var d:donors){
            int before=pieces.size();var parts=d.body.parts;var body=d.body.bounds;
            boolean usedAsUpper=d==upperDonor;
            if(!usedAsUpper&&!suppressTendrils&&(d.source.plan()==1||d.source.plan()==0)&&parts.stream().noneMatch(p->p.role==1)&&!softBody){
                // Keep every material/surface on each appendage. A long trunk
                // is not a tentacle, and eight mesh batches are not eight limbs.
                var sockets=new LinkedHashMap<V,List<Part>>();
                for(var p:parts)if(p.role>=2&&p.role<=5&&!isWingPart(p))sockets.computeIfAbsent(p.pivot,k->new ArrayList<>()).add(p);
                int budget=com.codex.blacklight.forge.WingMath.clamp(accessorySockets,0,8);
                var limbs=sockets.values().stream().limit(budget).flatMap(List::stream).toList();
                if(!limbs.isEmpty()){
                    var names=limbs.stream().map(Part::name).toList();
                    TissueChimeraSculpt.buildTendrilWhips(pieces,d.species,host,hostPlan,floor,names,hasWings);
                    softBody=true;
                }
            }
            if(!usedAsUpper&&!winged&&!suppressDonorWings){
                var wings=parts.stream().filter(TissueChimera::isWingPart).toList();
                if(!wings.isEmpty()){
                    Box wb=boundsParts(wings);
                    float wingSpan=Math.max(wb.span(0),Math.max(wb.span(1),wb.span(2)));
                    capturedWingSpan=wingSpan;
                    TissueChimeraSculpt.buildWings(pieces,d.species,upperTorsoBox!=null?upperTorsoBox:host,wingSpan,floor);
                    winged=true;
                }
            }
            if(!usedAsUpper&&!suppressArachnidLegs&&(hostPlan==0||hostPlan==1)&&d.source.plan()==2&&!radialLimbs){
                var legs=parts.stream().filter(p->p.role>=2&&p.role<=5&&!isWingPart(p)).toList();
                if(!legs.isEmpty()){
                    int pairBudget=Math.min(3,Math.max(2,com.codex.blacklight.forge.WingMath.clamp(accessorySockets,2,6)/2));
                    TissueChimeraSculpt.buildArachnidLegs(pieces,d.species,host,hostPlan,hostWinged,floor,pairBudget,hasWings);
                    radialLimbs=true;
                }
            }
            if(!usedAsUpper&&!kaijuProfile&&!abyssalProfile&&hostPlan==0&&d.source.plan()==1&&!heavyArms&&parts.stream().anyMatch(p->p.role==1)){
                if(parts.stream().anyMatch(p->(p.role==2||p.role==3)&&!isWingPart(p))){
                    TissueChimeraSculpt.buildBruteSubArms(pieces,d.species,host,floor,hasWings);
                    heavyArms=true;
                }
            }
            if(!usedAsUpper&&!seraphProfile&&!abyssalProfile&&!tailed){
                if(parts.stream().anyMatch(p->p.role==6&&p.name.toLowerCase(Locale.ROOT).contains("tail"))){
                    TissueChimeraSculpt.buildArmoredTail(pieces,d.species,host,floor);
                    tailed=true;
                }
            }
            if(pieces.size()>before)expressed.add(d.species);
        }
        if(apexTier>0&&apexMask!=0&&!donors.isEmpty()){
            String apexSpecies=donors.get(0).species;
            Box apexHost=upperTorsoBox!=null?upperTorsoBox:host;
            if((apexMask&APEX_CROWN)!=0)TissueChimeraSculpt.buildSovereignCrown(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_DORSAL_RIDGE)!=0)TissueChimeraSculpt.buildDorsalRidge(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_REACTOR_CORE)!=0)TissueChimeraSculpt.buildBioReactorCore(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_SERAPH_WINGS)!=0)TissueChimeraSculpt.buildSeraphPinions(pieces,apexSpecies,apexHost,capturedWingSpan>0?capturedWingSpan:Math.max(apexHost.span(0)*2.2F,24F),floor);
            if((apexMask&APEX_FLOATING_SPINES)!=0)TissueChimeraSculpt.buildFloatingSpines(pieces,apexSpecies,apexHost,floor,apexTier>=2?6:4);
            if((apexMask&APEX_TWIN_TAILS)!=0)TissueChimeraSculpt.buildTwinWhipTails(pieces,apexSpecies,host,floor);
            if((apexMask&APEX_CARAPACE_WRAP)!=0)TissueChimeraSculpt.buildApexCarapaceWrap(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_BEHEMOTH_HORNS)!=0)TissueChimeraSculpt.buildBehemothHorns(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_KAIJU_SPIRES)!=0)TissueChimeraSculpt.buildKaijuDorsalSpire(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            if((apexMask&APEX_KAIJU_SPIRES)!=0&&!tailed)TissueChimeraSculpt.buildArmoredTail(pieces,apexSpecies,host,floor);
            if((apexMask&APEX_ABYSSAL_CROWN)!=0)TissueChimeraSculpt.buildAbyssalTendrilCrown(pieces,apexSpecies,apexHost,upperTorsoBox!=null?0:hostPlan,floor);
            expressed.add(apexSpecies);
        }
        return new Assembly(List.copyOf(pieces),Set.copyOf(expressed),upright,upperMapping);
    }
    public static boolean isWingPart(Part p){
        String n=p.name.toLowerCase(Locale.ROOT);
        return n.contains("wing")||n.contains("pinion")||n.contains("feather");
    }
    private static boolean isLeftSide(Part p,V trunkCentre){
        int hash=p.name.indexOf('#');String clean=hash>=0?p.name.substring(0,hash):p.name;
        String norm=clean.replaceAll("([a-z])([A-Z])","$1_$2").replaceAll("([a-zA-Z])([0-9])","$1_$2").replaceAll("([0-9])([a-zA-Z])","$1_$2").toLowerCase(Locale.ROOT);
        Set<String> words=new HashSet<>(Arrays.asList(norm.split("[^a-z0-9]+")));
        boolean l=!Collections.disjoint(words,Set.of("left","l","fl","bl","rl"));
        boolean r=!Collections.disjoint(words,Set.of("right","r","fr","br","rr"));
        if(l!=r)return l;
        if(p.role==3||p.role==5)return true;
        if(p.role==2||p.role==4)return false;
        return bounds(p.vertices).centre().x()>=trunkCentre.x();
    }
    private static V shallowestPivot(List<Part> group){
        return group.stream().min(Comparator.comparingInt((Part p)->slashCount(p.name())).thenComparing(Comparator.comparingDouble(TissueChimera::volume).reversed())).orElse(group.get(0)).pivot;
    }
    private static int slashCount(String s){int c=0;for(int i=0;i<s.length();i++)if(s.charAt(i)=='/')c++;return c;}
    private static Box boundsParts(List<Part> group){return bounds(group.stream().flatMap(p->p.vertices.stream()).toList());}
    private static float[] groupAverage(List<Part> group,V origin){
        float sx=0,sy=0,sz=0;int n=0;
        for(var p:group)for(var v:p.vertices){sx+=v.x()-origin.x();sy+=v.y()-origin.y();sz+=v.z()-origin.z();n++;}
        return n==0?new float[]{0,0,0}:new float[]{sx/n,sy/n,sz/n};
    }
    private static V orientWing(V v,float yawOpen,float zLift){
        if(yawOpen!=0){float cy=(float)Math.cos(yawOpen),sy=(float)Math.sin(yawOpen);v=new V(v.x()*cy+v.z()*sy,v.y(),v.z()*cy-v.x()*sy);}
        if(zLift!=0){float cz=(float)Math.cos(zLift),sz=(float)Math.sin(zLift);v=new V(v.x()*cz-v.y()*sz,v.x()*sz+v.y()*cz,v.z());}
        return v;
    }
    private static void addWingRigid(List<Piece> out,Donor d,Part p,V origin,V root,float scale,float yawOpen,float zLift,int role){
        var points=p.vertices.stream().map(v->root.add(orientWing(v.sub(origin),yawOpen,zLift).mul(scale))).toList();
        out.add(new Piece(d.species,p.name,role,root,root,points,p.faces,p.uv,p.colors,p.material));
    }
    private static float limbElevation(List<Part> group,V origin,int side){
        float sx=0,sy=0;int n=0;
        for(var p:group)for(var v:p.vertices){sx+=v.x()-origin.x();sy+=v.y()-origin.y();n++;}
        if(n==0)return 0;
        float dx=(sx/n)*side,dy=sy/n;
        return Math.abs(dx)<.01F&&Math.abs(dy)<.01F?0:(float)Math.atan2(dy,Math.max(.5F,Math.abs(dx)));
    }
    private static float tailLift(List<Part> group,V origin){
        float sz=0,sy=0;int n=0;
        for(var p:group)for(var v:p.vertices){sz+=v.z()-origin.z();sy+=v.y()-origin.y();n++;}
        if(n==0)return 0;
        float pitch=(float)Math.atan2(sy/n,Math.max(.5F,sz/n));
        return Math.max(0F,pitch+.18F);
    }
    private static float clampAboveFloor(List<Part> group,V origin,float socketY,float floor,float scale,float zRot,float xRot){
        float down=group.stream().flatMap(p->p.vertices.stream()).map(v->orient(v.sub(origin),zRot,xRot,0F).y()).max(Float::compare).orElse(0F);
        return down>0&&socketY+down*scale>floor-.35F?Math.min(scale,Math.max(.15F,(floor-socketY-.35F)/down)):scale;
    }
    private static V orient(V v,float zRot,float xRot,float yaw){
        if(zRot!=0){float cz=(float)Math.cos(zRot),sz=(float)Math.sin(zRot);v=new V(v.x()*cz-v.y()*sz,v.x()*sz+v.y()*cz,v.z());}
        if(xRot!=0){float cx=(float)Math.cos(xRot),sx=(float)Math.sin(xRot);v=new V(v.x(),v.y()*cx-v.z()*sx,v.y()*sx+v.z()*cx);}
        if(yaw!=0){float cy=(float)Math.cos(yaw),sy=(float)Math.sin(yaw);v=new V(v.x()*cy+v.z()*sy,v.y(),v.z()*cy-v.x()*sy);}
        return v;
    }
    private static void add(List<Piece> out,Donor d,Part p,V origin,V root,float scale,float yaw,float zRot,float xRot){
        var points=p.vertices.stream().map(v->root.add(orient(v.sub(origin),zRot,xRot,yaw).mul(scale))).toList();
        out.add(new Piece(d.species,p.name,p.role,root.add(orient(p.pivot.sub(origin),zRot,xRot,yaw).mul(scale)),root,points,p.faces,p.uv,p.colors,p.material));
    }
    private static void addRigid(List<Piece> out,Donor d,Part p,V origin,V root,float scale,float yaw,float zRot,float xRot,int role){
        var points=p.vertices.stream().map(v->root.add(orient(v.sub(origin),zRot,xRot,yaw).mul(scale))).toList();
        out.add(new Piece(d.species,p.name,role,root,root,points,p.faces,p.uv,p.colors,p.material));
    }
    private static void add(List<Piece> out,Donor d,Part p,V origin,V root,float scale,float yaw){
        add(out,d,p,origin,root,scale,yaw,0F,0F);
    }
    private static double volume(Part p){var b=bounds(p.vertices);return b.span(0)*b.span(1)*b.span(2);}
    private static V place(V p,V origin,V root,float scale,float yaw){return root.add(orient(p.sub(origin),0F,0F,yaw).mul(scale));}
    private static void connector(List<Piece> out,String species,String name,V buried,V end,float w,float d){
        var points=new ArrayList<V>();var faces=new ArrayList<int[]>();
        for(int ring=0;ring<3;ring++){
            float t=ring/2F,r=1-.25F*t;V c=buried.mul(1-t).add(end.mul(t));
            for(int i=0;i<8;i++){float a=i*(float)Math.PI/4;points.add(c.add(new V((float)Math.cos(a)*w*r,0,(float)Math.sin(a)*d*r)));}
        }
        for(int ring=0;ring<2;ring++)for(int i=0;i<8;i++)faces.add(new int[]{ring*8+i,ring*8+(i+1)%8,(ring+1)*8+(i+1)%8,(ring+1)*8+i});
        out.add(new Piece(species,name,0,end,buried,List.copyOf(points),List.copyOf(faces),Collections.nCopies(faces.size(),new float[]{.05F,.05F,.23F,.05F,.23F,.23F,.05F,.23F}),Collections.nCopies(faces.size(),-1),-1));
    }
    public static List<V> pose(Piece piece,float growth,float walk,float speed,float attack,float age,float headYaw){
        float angle=0,zRot=0,yaw=0;
        if(piece.role==1)yaw=com.codex.blacklight.forge.WingMath.clamp(headYaw,-.5F,.5F);
        else if(piece.role==2||piece.role==3)angle=(piece.role==2?1:-1)*(.15F*(float)Math.sin(walk)*speed)-attack*1.1F;
        else if(piece.role==4||piece.role==5)angle=(piece.role==4?1:-1)*.28F*(float)Math.sin(walk)*speed;
        else if(piece.role==6)yaw=.20F*(float)Math.sin(age*.12F+walk*.5F);
        else if(piece.role==7||piece.role==8){
            float lift=.14F*(float)Math.sin(age*.14F)+attack*.22F;
            zRot=(piece.role==7?1:-1)*lift;
        }else if(piece.role==9||piece.role==10){
            float phase=(piece.pivot.y()+piece.pivot.z())*.35F;
            float lift=.12F*(float)Math.sin(age*.16F+phase)+attack*.22F;
            zRot=(piece.role==9?1:-1)*lift;
            angle=(piece.role==9?1:-1)*.12F*(float)Math.cos(age*.16F+phase);
        }else if(piece.role==11){
            float phase=piece.pivot.x()*.25F;
            angle=.10F*(float)Math.sin(age*.15F+phase)+attack*.18F;
            yaw=.06F*(float)Math.cos(age*.12F+phase);
        }else if(piece.role==12){
            float lift=.11F*(float)Math.sin(age*.14F-.6F)+attack*.26F;
            zRot=(piece.pivot.x()<0?1:-1)*lift;
        }else if(piece.role==13){
            yaw=(piece.pivot.x()<0?-1F:1F)*.14F*(float)Math.sin(age*.14F);
        }
        float a=angle,c=(float)Math.cos(a),s=(float)Math.sin(a),cz=(float)Math.cos(zRot),sz=(float)Math.sin(zRot);
        float cy=(float)Math.cos(yaw),sy=(float)Math.sin(yaw);
        return piece.vertices.stream().map(p->{
            V v=p.sub(piece.pivot);
            if(sz!=0)v=new V(v.x()*cz-v.y()*sz,v.x()*sz+v.y()*cz,v.z());
            if(s!=0)v=new V(v.x(),v.y()*c-v.z()*s,v.y()*s+v.z()*c);
            if(sy!=0)v=new V(v.x()*cy+v.z()*sy,v.y(),v.z()*cy-v.x()*sy);
            return piece.root.add(v.add(piece.pivot).sub(piece.root).mul(growth));
        }).toList();
    }
    public static Box bounds(List<V> points){
        float x=Float.POSITIVE_INFINITY,y=x,z=x,X=-x,Y=-x,Z=-x;
        for(var p:points){x=Math.min(x,p.x());y=Math.min(y,p.y());z=Math.min(z,p.z());X=Math.max(X,p.x());Y=Math.max(Y,p.y());Z=Math.max(Z,p.z());}
        return new Box(new V(x,y,z),new V(X,Y,Z));
    }
}
