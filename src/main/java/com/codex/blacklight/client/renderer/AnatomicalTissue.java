package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.animation.ReceiverModelPose;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.mixin.client.ModelPartChildrenAccessor;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.joml.Quaternionf;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Generated tissue shape keys fitted to native joints; an authored cow is an opt-in reference.
 * Shared definitions are immutable;
 * matrices and growth belong to this render only. Native UVs survive body reconstruction. */
public final class AnatomicalTissue {
    static final ResourceLocation MATERIAL = new ResourceLocation("blacklight", "textures/entity/tissue_anatomy.png");
    private static final Map<String, Optional<JsonObject>> SOURCES = new HashMap<>();
    private static final Set<String> DUMPED=new HashSet<>();
    private static final TissueCore[] LEGACY_CORES=Arrays.stream(TissueCore.values()).filter(TissueCore::legacy).toArray(TissueCore[]::new);
    private static final TissueCore[] DISTAL={TissueCore.BLADE,TissueCore.CHELA,TissueCore.HYDROSTAT,TissueCore.CLUB};
    private static boolean legacyOwns(String name){
        for(var core:LEGACY_CORES)if(TissueGraftLayout.owns(core,name))return true;
        return false;
    }
    /** QA only: colour each tissue system/organ family so screenshots identify the source. */
    static final boolean DEBUG_TINT=Boolean.getBoolean("blacklight.debugTint");
    private static int debugTint(String name,boolean skin){
        if(skin)return 0xffe040; // yellow: procedural skin shell
        if(name.startsWith("shoulder_crest")||name.startsWith("scapular"))return 0xff2020; // red
        if(name.startsWith("claw")||name.startsWith("blade_")||name.startsWith("ulnar")||name.startsWith("cutting"))return 0xff8a00; // orange
        if(name.startsWith("fang")||name.startsWith("cheek")||name.startsWith("palate"))return 0xc040ff; // purple
        if(name.startsWith("costal"))return 0xff70c0; // pink
        return 0xffffff; // white: other organs
    }
    private static final Map<EntityModel<?>, Map<String, List<Region>>> CACHE = new WeakHashMap<>();
    private record ModuleKey(TissueCore core,int plan,boolean fallback,int side){
        @Override public int hashCode(){return ((core.ordinal()*31+plan)*2+(fallback?1:0))*3+side;}
        @Override public boolean equals(Object o){
            return o instanceof ModuleKey k&&core==k.core&&plan==k.plan&&fallback==k.fallback&&side==k.side;
        }
    }
    // Each bound region owns a particular rest frame. Weak identity keys let
    // it go with the model and avoid recursively hashing every clearance vector.
    private static final Map<TissueMorphogenesis.Bone,Map<ModuleKey,List<Mesh>>> MODULES=
            new com.google.common.collect.MapMaker().concurrencyLevel(1).weakKeys().makeMap();
    // Each native cube has a fixed UV basis, shared by all of its growth stages.
    private static final class Face {
        final Vector3f origin,ab,ad,normal;
        final float[] uv;
        final float ab2,ad2;
        Face(float[] p,float[] uv,Vector3f normal){
            origin=new Vector3f(p[0],p[1],p[2]);
            ab=new Vector3f(p[3],p[4],p[5]).sub(origin);
            ad=new Vector3f(p[9],p[10],p[11]).sub(origin);
            ab2=ab.lengthSquared();ad2=ad.lengthSquared();
            this.uv=uv;this.normal=normal;
        }
    }
    // Only skin meshes ever use the host's UVs. Variants of one cube share its rest faces.
    private static final float[][] NO_UVS=new float[0][];
    private static final Map<ModelPart.Cube,List<Face>> REST_FACES=new WeakHashMap<>();
    private record Mesh(String name, boolean skin, int phase, float[][] pivots, float[][] parentPivots, String motion, Vector3f axis,
                        float[][] stages, float[][] faces, float[][] uv) {}
    private record Region(String name, ModelPart part, ModelPart.Cube cube, int anatomy, List<Mesh> meshes, float[][] outlet,TissueMorphogenesis.Bone frame,boolean groundSupport) {
        boolean hasSkin(){
            for(int i=0;i<meshes.size();i++)if(meshes.get(i).skin)return true;
            return false;
        }
    }
    private record Pending(Region region, PoseStack.Pose pose, int light, int overlay, int color) {}
    private final BlacklightInfectedHost host;
    private List<Region> regions;
    private record Graft(Mesh previous,float progress,float gain,TissueCore core,TissueMorphogenesis.Bone motionFrame){
        Graft(Mesh previous,float progress,float gain,TissueCore core){this(previous,progress,gain,core,null);}
    }
    private final Map<Mesh,Graft> grafts=new IdentityHashMap<>();
    private final Map<Mesh,Float> retiring=new IdentityHashMap<>();
    private record Resolved(List<Region> source,long revision,TissueCore core,TissueCore known,int plan,
                            long seed,long growthKey,List<Region> regions,Map<Mesh,Graft> grafts){}
    private static final Map<UUID,Resolved> RESOLVED_GRAFTS=new LinkedHashMap<>(32,.75F,true){
        @Override protected boolean removeEldestEntry(Map.Entry<UUID,Resolved> entry){return size()>64;}
    };
    private final Map<Region, Pending> pending = new IdentityHashMap<>();
    private final ResourceLocation skin;
    private final boolean metadataOnly;
    private final long seed;
    private final float growth, partial,overgrowth;
    private final boolean procedural,organsOnly;
    private final TissueEvolution.State evolution;
    private final TissueMotion.State[] motionStates=new TissueMotion.State[4];
    private org.joml.Matrix4f worldRelativePose;
    private final net.minecraft.nbt.CompoundTag digestiveState;
    private final TissueDigestion.Profile digestiveProfile;
    private final TissueVitals.Profile vitalProfile;
    private final net.minecraft.nbt.CompoundTag vitalState;
    private final float vitalClock;
    private final float combatCharge;
    private final TissueCore core;
    private record EmissiveQuad(float x0,float y0,float z0,float x1,float y1,float z1,float x2,float y2,float z2,float x3,float y3,float z3,
                                float u0,float v0,float u1,float v1,float u2,float v2,float u3,float v3,float nx,float ny,float nz,int overlay,int color){}
    private static final int[] EYE_SIGNS={-1,1};
    private static final class FloatPool{
        private int[] sizesA=new int[16],sizesB=new int[16];
        private float[][] bufsA=new float[16][],bufsB=new float[16][];
        private int countA,countB;
        float[] primary(int size){
            for(int i=0;i<countA;i++)if(sizesA[i]==size)return bufsA[i];
            float[] arr=new float[size];
            if(countA<sizesA.length){sizesA[countA]=size;bufsA[countA++]=arr;}
            return arr;
        }
        float[] secondary(int size){
            for(int i=0;i<countB;i++)if(sizesB[i]==size)return bufsB[i];
            float[] arr=new float[size];
            if(countB<sizesB.length){sizesB[countB]=size;bufsB[countB++]=arr;}
            return arr;
        }
    }
    private static final ThreadLocal<FloatPool> FLOAT_POOL=ThreadLocal.withInitial(FloatPool::new);
    private final List<EmissiveQuad> emissiveQuads=new ArrayList<>();
    private final Map<TissueMorphogenesis.Bone,TissueVitalMotion.Field> vitalFields=new IdentityHashMap<>();
    private final PoseStack scratchPose=new PoseStack();
    private final Quaternionf scratchQuat=new Quaternionf();
    private final org.joml.Matrix4f scratchTongueMat=new org.joml.Matrix4f();
    private final FloatPool floatPool=FLOAT_POOL.get();
    void worldPose(org.joml.Matrix4f pose){worldRelativePose=new org.joml.Matrix4f(pose);}

    private AnatomicalTissue(BlacklightInfectedHost host, List<Region> regions, ResourceLocation skin, float partial,boolean procedural,boolean organsOnly,boolean metadataOnly) {
        this.metadataOnly=metadataOnly;
        this.host = host; this.regions = regions; this.skin = skin; this.partial = partial;
        digestiveState=host.digestiveVisual();
        digestiveProfile=host.digestiveProfile();
        vitalProfile=host.vitalsProfile();vitalState=host.vitalsVisual();vitalClock=TissueVitalMotion.clock(host.level().getGameTime(),partial);
        seed = host.tissueSeed(); growth = organsOnly?TissueEvolution.attachmentGrowth(host.tissueAge()):
                host.hostData().getBoolean("NativeVisual")?.24F+.76F*TissueGrowth.progress(host.tissueAge()):TissueGrowth.progress(host.tissueAge());
        this.procedural=procedural;this.organsOnly=organsOnly;
        var rawEvo=organsOnly?ChimeraTissue.receiverEvolution(host,true,partial):procedural?ChimeraTissue.receiverEvolution(host,false,partial):TissueEvolution.sample(seed,0);
        if(metadataOnly&&rawEvo.active()){
            var a=rawEvo.aggregate();
            evolution=new TissueEvolution.State(rawEvo.generation(),
                    rawEvo.muscle()*.35F,rawEvo.carapace()*.35F,rawEvo.jaw()*.35F,rawEvo.grasp()*.35F,rawEvo.crest()*.35F,
                    new TissueAggregate.Form(a.amount()*.25F,a.radial(),a.quadruped(),a.upright(),a.handedness()));
        }else{
            evolution=rawEvo;
        }
        float rawOvergrowth=procedural&&!organsOnly?TissueGrowth.overgrowth(host.tissueAge()):0;
        overgrowth=metadataOnly?rawOvergrowth*.25F:rawOvergrowth;
        float elapsed=host.tissueStrikeElapsed(partial);
        float melee=elapsed<0?(float)Math.sin(Math.PI*host.getAttackAnim(partial)):0;
        float strike=TissueOrgans.extension(elapsed);
        float effort=host.organActionCore()!=null?TissueOrganCycle.cycle(host.organActionCore()).effort(host.organActionElapsed(partial)):0F;
        float aggro=(host.isAggressive()||host.getTarget()!=null)?.22F:0F;
        this.combatCharge=Math.min(1F,Math.max(aggro,Math.max(Math.max(melee,strike)*.85F,effort)));
        this.core=host.nativeTissueCore();
        for(int phase=0;phase<motionStates.length;phase++)motionStates[phase]=TissueMotion.sample(seed,
                host.level().getGameTime()+partial,TissueAnatomy.local(seed,growth,phase),melee,elapsed);
    }
    private static final Map<EntityModel<?>,Map<String,List<Region>>> PREPARED=new WeakHashMap<>();

    private record Warm(String species,java.lang.ref.WeakReference<EntityModel<?>> model,int variant){}
    private static final Deque<Warm> QUEUE=new ArrayDeque<>();
    private static int delay;
    // One cold layout per quiet frame. Never build live model parts on a worker thread.
    static void warmNext(){
        if(delay>0){delay--;return;}
        if(QUEUE.isEmpty())return;
        long begin=System.nanoTime();
        var job=QUEUE.removeFirst();
        var model=job.model.get();
        if(model==null)return;
        String key="procedural#"+job.variant;
        try{
            var cache=CACHE.computeIfAbsent(model,k->new HashMap<>());
            if(!cache.containsKey(key)){
                var regions=build(job.species,model,false,true,job.variant,false);
                if(!regions.isEmpty()){
                    cache.put(key,regions);
                    PREPARED.computeIfAbsent(model,k->new HashMap<>()).put(key,regions);
                }
            }
        }catch(RuntimeException error){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Skipping optional infection variant for {}",job.species,error);
            QUEUE.removeIf(p->p.model.get()==model);
        }
        if(System.nanoTime()-begin>3_000_000L)delay=3;
    }

    // Forge loads many other models at the same time. Keep one growth layout
    // per common host ready, then cover each structural family in quiet frames.
    static int prepare(String species,EntityModel<?> model){
        int variant=TissueCore.visualSeed(0L);
        var regions=build(species,model,false,true,variant,false);
        if(regions.isEmpty())return 0;
        String key="procedural#"+variant;
        PREPARED.put(model,new HashMap<>(Map.of(key,regions)));
        ReceiverModelPose.root(model);
        var reference=new java.lang.ref.WeakReference<EntityModel<?>>(model);
        // Warm one representative per structural bias. The other variants stay on demand.
        for(var core:LEGACY_CORES){
            int seed=TissueCore.visualSeed(core,0);
            if(seed!=variant)QUEUE.addLast(new Warm(species,reference,seed));
        }
        CACHE.computeIfAbsent(model,k->new HashMap<>()).put(key,regions);
        return 1;
    }
    static void clearPrepared(){PREPARED.clear();QUEUE.clear();delay=0;}
    static void reload() {
        REST_FACES.clear(); SOURCES.clear(); CACHE.clear(); RESOLVED_GRAFTS.clear(); MODULES.clear();
        ChimeraTissue.reload(); EvolvedBodyRenderer.reload();
        PREPARED.forEach((model,entries)->CACHE.put(model,new HashMap<>(entries)));
    }
    public static void clearClientState() { RESOLVED_GRAFTS.clear(); DUMPED.clear(); }
    static TissueChimera.Body donorBody(EntityModel<?> model,TissueInheritance.BodySource source){
        var nativeBody=ProceduralTissueBlueprint.snapshot(model);var core=TissueCore.byId(source.nativeCore());if(nativeBody==null||core==null)return null;
        var regions=build("",model,false,true,TissueCore.visualSeed(core,source.variant()),false);var result=new ArrayList<TissueChimera.Part>();
        for(var region:regions){var matrix=nativeBody.transforms().get(region.part);if(matrix==null||region.frame==null)continue;
            var points=new ArrayList<TissueMorphogenesis.V>();var faces=new ArrayList<int[]>();var colors=new ArrayList<Integer>();
            for(var mesh:region.meshes){
                if(!core.legacy()&&!mesh.skin&&legacyOwns(mesh.name))continue;
                float g=TissueAnatomy.local(source.variant(),TissueGrowth.progress(source.age()),mesh.phase);float[] vertices=new float[mesh.stages[0].length];
                for(int i=0;i<vertices.length;i++)vertices[i]=TissueAnatomy.coordinate(mesh.stages,i,g,TissueGrowth.overgrowth(source.age()));
                TissueEvolution.organ(vertices,region.frame,mesh.name,source.procedural(),region.groundSupport);
                for(var face:mesh.faces){int material=(int)face[4];
                    int start=points.size();for(int j=0;j<4;j++){int i=(int)face[j]*3;var v=matrix.transformPosition(new Vector3f(vertices[i],vertices[i+1],vertices[i+2]));points.add(new TissueMorphogenesis.V(v.x,v.y,v.z));}
                    faces.add(new int[]{start,start+1,start+2,start+3});colors.add(0xff000000|switch(material){case 2,5->0x73272d;case 3,6->0x251f22;default->0x443033;});
                }
            }
            if(!points.isEmpty())result.add(new TissueChimera.Part("evolved_"+region.name,region.anatomy,new TissueMorphogenesis.V(matrix.m30(),matrix.m31(),matrix.m32()),List.copyOf(points),List.copyOf(faces),Collections.nCopies(faces.size(),new float[]{0,0,1,0,1,1,0,1}),List.copyOf(colors)));
        }
        return result.isEmpty()?null:new TissueChimera.Body(List.copyOf(result),TissueChimera.bounds(result.stream().flatMap(p->p.vertices().stream()).toList()),nativeBody.anchorBox());
    }
    static AnatomicalTissue bind(BlacklightInfectedHost host, EntityModel<?> model, ResourceLocation skin, float partial) {
        return bind(host,model,skin,partial,false);
    }
    private static AnatomicalTissue bind(BlacklightInfectedHost host,EntityModel<?> model,ResourceLocation skin,float partial,boolean coat) {
        return bind(host,model,skin,partial,coat,false);
    }
    static AnatomicalTissue grafts(BlacklightInfectedHost host,EntityModel<?> model,ResourceLocation skin,float partial){
        return host.tissueAge()<=12000?null:bind(host,model,skin,partial,false,true);
    }
    private static AnatomicalTissue bind(BlacklightInfectedHost host,EntityModel<?> model,ResourceLocation skin,float partial,boolean coat,boolean organsOnly) {
        if(model==null||host.hasMultipartBody())return null;
        boolean authored=!organsOnly&&!coat&&Boolean.getBoolean("blacklight.authoredCowTissue")&&host.speciesId().equals("minecraft:cow")&&!host.isBaby();
        int variant=TissueCore.visualSeed(host.nativeTissueCore(),host.tissueSeed());
        String key=authored?host.speciesId()+(TissueOrgans.dominantArm(host.tissueSeed())==ConsumeAnatomy.RIGHT_ARM?"#right":"#left")
                :"procedural#"+variant+(coat?"#coat":"");
        var regions=CACHE.computeIfAbsent(model,k->new HashMap<>()).computeIfAbsent(key,k->build(host.speciesId(),model,authored&&k.endsWith("#right"),!authored,variant,coat));
        if(regions.isEmpty())return null;
        var result=new AnatomicalTissue(host,regions,skin,partial,!authored,organsOnly,model instanceof NativeGeometryMetadata);
        if(!coat)result.inherit(model);
        return result;
    }
    /** Replace each named organ once, interpolating from its current surface to the donor's profile.
     * Cached profiles are shared and immutable; this entity never edits a native model or another host. */
    private void inherit(EntityModel<?> model){
        var genome=host.tissueInheritance();TissueCore nativeCore=host.nativeTissueCore();
        if(genome.organs().isEmpty()&&nativeCore.legacy())return;
        // A developing host without donors has the same grafts for the whole
        // growth tick. Never cache an interpolating molt or an immature donor.
        boolean nativeOnly=genome.organs().isEmpty()&&genome.sources().isEmpty();
        boolean mature=(nativeCore.legacy()||TissueEvolution.attachmentGrowth(host.tissueAge())>=.999F)
                &&(nativeOnly||genome.organs().values().stream().allMatch(TissueInheritance.Organ::mature));
        boolean reuse=(nativeOnly||mature)&&!host.hostData().contains(TissueAdaptationState.KEY);
        long growthKey=mature?-1:host.tissueAge();
        var original=regions;
        var cached=reuse?RESOLVED_GRAFTS.get(host.getUUID()):null;
        if(cached!=null&&cached.source==original&&cached.revision==genome.revision()&&cached.core==nativeCore
                &&cached.known==host.knownNativeTissueCore()&&cached.plan==host.nativeTissuePlan()
                &&cached.seed==seed&&cached.growthKey==growthKey){
            regions=cached.regions;grafts.putAll(cached.grafts);return;
        }
        if(!nativeCore.legacy()){
            var stripped=new ArrayList<Region>();for(var r:regions){
                var kept=new ArrayList<Mesh>(r.meshes.size());
                for(var m:r.meshes)if(m.skin||TissueEvolution.supportingMesh(nativeCore,m.name)||!legacyOwns(m.name))kept.add(m);
                var meshes=List.copyOf(kept);
                stripped.add(new Region(r.name,r.part,r.cube,r.anatomy,meshes,r.outlet,r.frame,r.groundSupport));
            }regions=List.copyOf(stripped);
        }
        for(var entry:genome.organs().entrySet()){
            TissueCore core=entry.getKey();var organ=entry.getValue();
            if(!core.legacy()||core==nativeCore||core==TissueCore.MUSCLE)continue;
            float progress=TissueGraftLayout.growth(organ,host.tissueInheritanceVisualWork(partial));if(progress<=.0001F)continue;
            int variant=TissueCore.visualSeed(core,organ.variant());String key="procedural#"+variant+"#donor"+organ.donorPlan();
            var donors=CACHE.computeIfAbsent(model,k->new HashMap<>()).computeIfAbsent(key,k->build(host.speciesId(),model,false,true,variant,false,organ.donorPlan()));
            var resolved=new ArrayList<Region>();
            for(var region:regions){
                var donor=donors.stream().filter(r->r.part==region.part&&r.cube==region.cube).findFirst().orElse(null);
                if(donor==null){resolved.add(region);continue;}
                var meshes=new LinkedHashMap<String,Mesh>();region.meshes.forEach(mesh->meshes.put(TissueGraftLayout.key(core,mesh.name),mesh));
                var donorKeys=new HashSet<String>();
                for(var mesh:donor.meshes)if(TissueGraftLayout.owns(core,mesh.name)){
                    // A donor's digits replace the receiving digit set, even if one profile calls them blades.
                    String meshKey=TissueGraftLayout.key(core,mesh.name);donorKeys.add(meshKey);Mesh previous=meshes.get(meshKey);
                    meshes.put(meshKey,mesh);grafts.put(mesh,new Graft(previous,progress,TissueGraftLayout.gain(organ),core));
                }
                for(var mesh:region.meshes)if(TissueGraftLayout.owns(core,mesh.name)&&!donorKeys.contains(TissueGraftLayout.key(core,mesh.name))){
                    if(progress>=.999F)meshes.remove(TissueGraftLayout.key(core,mesh.name));
                    else grafts.put(mesh,new Graft(null,1-progress,1,nativeCore));
                }
                resolved.add(new Region(region.name,region.part,region.cube,region.anatomy,List.copyOf(meshes.values()),region.outlet,region.frame,region.groundSupport));
            }
            regions=List.copyOf(resolved);
        }
        var bones=new ArrayList<TissueMorphogenesis.Bone>(regions.size());
        int faceBudget=2400;
        for(var region:regions){
            if(region.frame!=null)bones.add(region.frame);
            for(var mesh:region.meshes)faceBudget-=mesh.faces.length;
        }
        var layout=TissueOrganLayout.fit(bones,seed);
        var expressed=java.util.EnumSet.noneOf(TissueCore.class);
        for(var core:genome.organs().keySet())if(!core.legacy())expressed.add(core);
        if(host.knownNativeTissueCore()!=null&&!host.knownNativeTissueCore().legacy())expressed.add(host.knownNativeTissueCore());
        var presentation=TissueOrganLayout.presentation(expressed,nativeCore);
        int pieces=0;
        var functional=new ArrayList<Region>(regions.size());
        for(var r:regions){var meshes=new ArrayList<>(r.meshes);
            float replaced=0;
            if(r.frame!=null)for(var weapon:DISTAL)
                if(!ChimeraTissue.routed(host,weapon)&&(layout.mounted(weapon,r.frame)||layout.fallback(weapon,r.frame)))replaced=Math.max(replaced,host.organExpression(weapon,partial));
            if(replaced>.0001F){
                for(var iterator=meshes.iterator();iterator.hasNext();){var mesh=iterator.next();if(mesh.skin||!TissueOrganLayout.oldDistalKit(mesh.name))continue;
                    if(replaced>=.999F){iterator.remove();grafts.remove(mesh);faceBudget+=mesh.faces.length;}
                    else retiring.put(mesh,1-replaced);
                }
            }
            if(r.frame!=null)for(var core:presentation){
                if(ChimeraTissue.routed(host,core))continue;
                float expression=host.organExpression(core,partial);if(expression<=.0001F)continue;
                boolean fallback=layout.fallback(core,r.frame);
                if(!fallback&&!layout.mounted(core,r.frame))continue;
                var modules=MODULES.computeIfAbsent(r.frame,k->new HashMap<>()).computeIfAbsent(new ModuleKey(core,host.nativeTissuePlan(),fallback,fallback?TissueOrganLayout.bladeSide(seed):0),k->{
                    var source=fallback?TissueMorphogenesis.functionalFallback(core,r.frame,host.nativeTissuePlan(),seed):TissueMorphogenesis.functional(core,r.frame,host.nativeTissuePlan(),seed);
                    var result=new ArrayList<Mesh>();for(var m:source)
                        result.add(new Mesh(m.name(),false,m.phase(),m.pivots(),null,m.motion(),new Vector3f(m.axis()),m.stages(),m.faces(),NO_UVS));
                    return List.copyOf(result);
                });
                var acquired=genome.organ(core);float gain=acquired==null?1:TissueGraftLayout.gain(acquired);
                var motionFrame=fallback?TissueMorphogenesis.functionalMount(core,r.frame,seed):r.frame;
                for(var mesh:modules)if(pieces<56&&faceBudget>=mesh.faces.length){pieces++;faceBudget-=mesh.faces.length;meshes.add(mesh);grafts.put(mesh,new Graft(null,expression,gain,core,motionFrame));}
            }
            functional.add(new Region(r.name,r.part,r.cube,r.anatomy,List.copyOf(meshes),r.outlet,r.frame,r.groundSupport));
        }regions=List.copyOf(functional);
        if(Boolean.getBoolean("blacklight.chimeraDump")&&DUMPED.add(host.getUUID()+"|"+expressed)){System.out.println("[organs] host="+host.speciesId()+" uuid="+host.getUUID()+" expressed="+expressed);
            for(var r:regions)for(var m:r.meshes){var g=grafts.get(m);if(!m.skin)System.out.println("[organs]  "+r.name+" "+m.name+" faces="+m.faces.length+(g==null?"":" core="+g.core()+" expr="+g.progress()));}}
        if(reuse)RESOLVED_GRAFTS.put(host.getUUID(),new Resolved(original,genome.revision(),nativeCore,
                host.knownNativeTissueCore(),host.nativeTissuePlan(),seed,growthKey,regions,new IdentityHashMap<>(grafts)));
    }
    AnatomicalTissue coat(EntityModel<?> model,ResourceLocation texture){return bind(host,model,texture,partial,true);}
    boolean owns(ModelPart part){for(var r:regions)if(r.part==part)return true;return false;}
    Vector3f tendrilRoot(ModelPart part){for(var r:regions)if(r.part==part&&r.outlet!=null)return sample(r.outlet,TissueAnatomy.local(seed,growth,0),r);return null;}
    boolean procedural(){return procedural;}
    boolean isMetadataOnly(){return metadataOnly;}
    Vector3f tentacleRoot(ModelPart part,float side,float front) {
        for(var r:regions)if(r.part==part&&r.frame!=null) {
            var b=r.frame;var box=b.box();
            var point=box.centre().add(b.right().mul((Math.abs(b.right().x())*box.span(0)+Math.abs(b.right().y())*box.span(1)+Math.abs(b.right().z())*box.span(2))*.43F*side))
                    .add(b.forward().mul((Math.abs(b.forward().x())*box.span(0)+Math.abs(b.forward().y())*box.span(1)+Math.abs(b.forward().z())*box.span(2))*.32F*front));
            point=TissueEvolution.develop(b,point,evolution,r.groundSupport);
            return new Vector3f(point.x(),point.y(),point.z());
        }
        return null;
    }
    /** Replace only the selected cube, preserving udder, horns, equipment and child parts. */
    boolean renderSkin(ModelPart part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color) {
        Region first=null,body=null;
        for(var r:regions){
            if(r.part!=part)continue;
            if(first==null)first=r;
            if(r.frame!=null&&!r.hasSkin()){body=r;break;}
        }
        if(first==null)return false;
        var posed=pose(first,pose);
        var grown=grown(body,posed);
        // A model part can contain several cubes. Skin replacement is per cube.
        cubes: for(var cube:((ModelPartChildrenAccessor)(Object)part).blacklight$cubes()){
            for(var r:regions)if(r.part==part&&r.cube==cube&&r.hasSkin())continue cubes;
            cube.compile(grown,out,light,overlay,(color>>>16&255)/255F,(color>>>8&255)/255F,
                    (color&255)/255F,(color>>>24)/255F);
        }
        for(var r:regions)if(r.part==part&&!pending.containsKey(r))
            pending.put(r,new Pending(r,r==first?posed:pose(r,pose),light,overlay,color));
        return true;
    }
    /** Per-axis affine of the region's real cube under the evolution field.
     * The field is separable, so the grown block is still a block. */
    private PoseStack.Pose grown(Region r,PoseStack.Pose posed){
        if(!procedural||organsOnly||!evolution.active())return posed;
        if(r==null)return posed;var c=r.cube;
        float[] lo={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY},hi={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        var field=new TissueEvolution.GrowthField(r.frame,evolution,r.groundSupport);
        for(int i=0;i<8;i++){
            var v=field.point(new TissueMorphogenesis.V((i&1)==0?c.minX:c.maxX,(i&2)==0?c.minY:c.maxY,(i&4)==0?c.minZ:c.maxZ));
            for(int k=0;k<3;k++){
                float value=v.get(k);
                if(!Float.isFinite(value))return posed;
                lo[k]=Math.min(lo[k],value);hi[k]=Math.max(hi[k],value);
            }
        }
        float[] oldLo={c.minX,c.minY,c.minZ},oldHi={c.maxX,c.maxY,c.maxZ},scale=new float[3];
        for(int k=0;k<3;k++){float span=oldHi[k]-oldLo[k];scale[k]=span<.01F?1:com.codex.blacklight.forge.WingMath.clamp((hi[k]-lo[k])/span,.5F,3F);if(span<.01F)lo[k]=oldLo[k];}
        if(Math.abs(scale[0]-1)<.002F&&Math.abs(scale[1]-1)<.002F&&Math.abs(scale[2]-1)<.002F&&Math.abs(lo[0]-oldLo[0])+Math.abs(lo[1]-oldLo[1])+Math.abs(lo[2]-oldLo[2])<.01F)return posed;
        var stack=new PoseStack();stack.last().pose().set(posed.pose());stack.last().normal().set(posed.normal());
        stack.translate(lo[0]/16,lo[1]/16,lo[2]/16);stack.scale(scale[0],scale[1],scale[2]);stack.translate(-oldLo[0]/16,-oldLo[1]/16,-oldLo[2]/16);
        return stack.last();
    }
    void capture(ModelPart part, PoseStack.Pose pose, int light, int overlay, int color) {
        for (var r : regions) if(r.part==part&&!pending.containsKey(r))pending.put(r,new Pending(r,pose(r,pose),light,overlay,color));
    }
    private PoseStack.Pose pose(Region r, PoseStack.Pose original) {
        if(organsOnly)return original; // The dedicated body already folded this limb once.
        var stack = new PoseStack(); stack.last().pose().set(original.pose()); stack.last().normal().set(original.normal());
        if(procedural) {
            if(r.groundSupport&&r.frame!=null) {
                var box=r.frame.box();int axis=box.span(0)>box.span(1)&&box.span(0)>box.span(2)?0:box.span(1)>box.span(2)?1:2;
                float fold=1-.65F*host.tissueTentacles();
                stack.scale(axis==0?fold:1,axis==1?fold:1,axis==2?fold:1);
            }
            float late=Math.min(1F,overgrowth*.65F+(evolution.active()?.35F:0F));
            if(late>.01F&&r.frame!=null&&r.anatomy==TissueOrgans.dominantArm(seed)){
                var c=r.frame.box().centre();var along=r.frame.up();
                int major=Math.abs(along.x())>Math.abs(along.y())&&Math.abs(along.x())>Math.abs(along.z())?0:Math.abs(along.y())>Math.abs(along.z())?1:2;
                float rootY=major==1?(along.y()<0?r.frame.box().low().y():r.frame.box().high().y()):c.y();
                float thickness=1+.16F*late,lengthScale=1+.05F*late;
                stack.translate(c.x()/16,rootY/16,c.z()/16);
                stack.scale(major==0?lengthScale:thickness,major==1?lengthScale:thickness,major==2?lengthScale:thickness);
                stack.translate(-c.x()/16,-rootY/16,-c.z()/16);
            }
            return stack.last();
        }
        if (r.name.equals("head")) {
            float headGrowth = TissueAnatomy.local(seed, growth, 0);
            stack.translate(0, 3 * headGrowth / 16, -2.6F * headGrowth / 16);
        } else if (r.name.contains("front")) {
            int phase = r.name.startsWith("dominant") ? 1 : 2;
            float g = TissueAnatomy.local(seed, growth, phase);
            // Move the rotation centre into the growing shoulder; preserve the native walk clock.
            float shoulder = TissueAnatomy.coordinate(0,-3.5F,-7,g);
            stack.mulPose(Axis.XP.rotation(-r.part.xRot));
            stack.translate(0, shoulder / 16, 0);
            float strike = TissueOrgans.extension(host.tissueStrikeElapsed(partial));
            float melee=host.tissueStrikeElapsed(partial)<0?(float)Math.sin(Math.PI*host.getAttackAnim(partial)):0;
            stack.mulPose(Axis.XP.rotation(r.part.xRot * (1 - .38F * g) - .16F * strike * g
                    -(r.name.startsWith("dominant")?.85F:.24F)*melee*g));
            stack.translate(0, -shoulder / 16, 0);
        }
        return stack.last();
    }
    boolean flush(MultiBufferSource buffers) {
        if (pending.isEmpty()) return false;
        // Emit complete passes. Requesting another buffer may end the previous builder.
        if(!organsOnly&&!metadataOnly&&skin!=null){
            var nativeOut = buffers.getBuffer(RenderType.entityCutoutNoCull(skin));
            try(var batch=beginQuads(nativeOut)){
                for(var p:pending.values())try(var owner=AdaptiveRagdoll.attachment(p.region.part)){
                    for(var m:p.region.meshes)if(m.skin)draw(p,m,nativeOut,batch,false);
                }
            }
        }
        var tissueOut = BattleFrames.solid(buffers,RenderType.entityCutoutNoCull(MATERIAL));
        try(var batch=beginQuads(tissueOut)){
            for(var p:pending.values())try(var owner=AdaptiveRagdoll.attachment(p.region.part)){
                for(var m:p.region.meshes)if(!metadataOnly||!m.skin)draw(p,m,tissueOut,batch,true);
            }
        }
        if(!emissiveQuads.isEmpty()){
            var glowOut=buffers.getBuffer(RenderType.entityTranslucentEmissive(MATERIAL));
            for(var eq:emissiveQuads){
                float cr=((eq.color>>>16)&255)/255F,cg=((eq.color>>>8)&255)/255F,cb=(eq.color&255)/255F,ca=((eq.color>>>24)&255)/255F;
                glowOut.vertex(eq.x0,eq.y0,eq.z0,cr,cg,cb,ca,eq.u0,eq.v0,eq.overlay,LightTexture.FULL_BRIGHT,eq.nx,eq.ny,eq.nz);
                glowOut.vertex(eq.x1,eq.y1,eq.z1,cr,cg,cb,ca,eq.u1,eq.v1,eq.overlay,LightTexture.FULL_BRIGHT,eq.nx,eq.ny,eq.nz);
                glowOut.vertex(eq.x2,eq.y2,eq.z2,cr,cg,cb,ca,eq.u2,eq.v2,eq.overlay,LightTexture.FULL_BRIGHT,eq.nx,eq.ny,eq.nz);
                glowOut.vertex(eq.x3,eq.y3,eq.z3,cr,cg,cb,ca,eq.u3,eq.v3,eq.overlay,LightTexture.FULL_BRIGHT,eq.nx,eq.ny,eq.nz);
            }
            emissiveQuads.clear();
        }
        if(procedural&&!organsOnly&&growth>=.22F&&!DEBUG_TINT
                &&!com.codex.blacklight.client.ShaderPackCompat.shadowPass()&&!EvolvedDonorCapture.capturing()){
            emitPredatorEyes(buffers);
        }
        pending.clear();
        return true;
    }
    private static boolean isWeaponMesh(String name,Graft graft){
        if(graft!=null&&!graft.core.legacy()&&graft.core!=TissueCore.OSTEODERM&&graft.core!=TissueCore.NACRE&&!graft.core.vital())return true;
        return name.contains("blade")||name.contains("claw")||name.contains("fang")||name.contains("horn")
                ||name.contains("crest")||name.contains("club")||name.contains("chela")||name.contains("mandible")
                ||name.contains("cutting")||name.contains("ulnar")||name.contains("hydrostat")||name.contains("tongue")
                ||name.contains("saddle")||name.contains("cnidocyte");
    }
    private static float axisSpan(TissueMorphogenesis.Box box,TissueMorphogenesis.V dir){
        return Math.abs(dir.x())*box.span(0)+Math.abs(dir.y())*box.span(1)+Math.abs(dir.z())*box.span(2);
    }
    private void emitPredatorEyes(MultiBufferSource buffers){
        Pending head=null;float bestVol=0F;
        for(var p:pending.values())if(p.region.anatomy==ConsumeAnatomy.HEAD&&p.region.frame!=null){
            float vol=p.region.frame.box().volume();
            if(head==null||vol>bestVol){bestVol=vol;head=p;}
        }
        if(head==null)return;
        var frame=head.region.frame;var box=frame.box();
        float hw=axisSpan(box,frame.right())*.5F,hh=axisSpan(box,frame.up())*.5F,hd=axisSpan(box,frame.forward())*.5F;
        if(hw<1.2F||hh<1.2F||hd<1.2F)return;
        int baseAlpha=(head.color>>>24)&255;if(baseAlpha<16)return;
        float reveal=com.codex.blacklight.forge.WingMath.clamp((growth-.22F)/.35F,0,1);
        float beat=TissueShading.heartbeat(host.level().getGameTime()+partial,TissueGrowth.sample(seed,977));
        float flare=.76F+.24F*beat+.22F*combatCharge;
        var c=box.centre();var r=frame.right();var u=frame.up();var f=frame.forward();
        float frontReach=hd;
        for(var cube:((ModelPartChildrenAccessor)(Object)head.region.part).blacklight$cubes()){
            float minUp=Float.POSITIVE_INFINITY,maxUp=Float.NEGATIVE_INFINITY,cubeFront=Float.NEGATIVE_INFINITY;
            for(int ci=0;ci<8;ci++){
                float vx=((ci&1)==0?cube.minX:cube.maxX)-c.x(),vy=((ci&2)==0?cube.minY:cube.maxY)-c.y(),vz=((ci&4)==0?cube.minZ:cube.maxZ)-c.z();
                float projUp=vx*u.x()+vy*u.y()+vz*u.z();
                minUp=Math.min(minUp,projUp);maxUp=Math.max(maxUp,projUp);
                cubeFront=Math.max(cubeFront,vx*f.x()+vy*f.y()+vz*f.z());
            }
            if(maxUp<0F||minUp>hh*.90F)continue;
            frontReach=Math.max(frontReach,Math.min(hd+1.4F,cubeFront));
        }
        var browOut=buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        int browCol=(baseAlpha<<24)|0x110e15;
        for(int sign:EYE_SIGNS){
            var anchor=c.add(r.mul(sign*hw*.45F)).add(u.mul(hh*.30F)).add(f.mul(frontReach));
            if(!metadataOnly&&evolution.active())anchor=TissueEvolution.develop(frame,anchor,evolution,false);
            anchor=anchor.add(f.mul(.14F));
            float bw=Math.max(.55F,hw*.34F)*(.55F+.45F*reveal),bh=Math.max(.14F,hh*.065F);
            emitOrientedQuad(browOut,head.pose,anchor,r,u,f,sign,bw,bh,.14F,browCol,head.light,head.overlay);
        }
        var eyeOut=buffers.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
        int outerAlpha=Math.min(245,Math.round(baseAlpha*reveal*Math.min(1F,flare)));
        int innerAlpha=Math.min(255,Math.round(baseAlpha*reveal));
        int outerCol=(outerAlpha<<24)|(Math.min(255,Math.round(235*Math.min(1.08F,flare)))<<16)|(Math.min(255,Math.round(26+24*combatCharge))<<8)|38;
        int innerCol=(innerAlpha<<24)|(255<<16)|(Math.min(255,Math.round(95+85*combatCharge+40*beat))<<8)|Math.min(255,Math.round(80+50*combatCharge));
        for(int sign:EYE_SIGNS){
            var anchor=c.add(r.mul(sign*hw*.45F)).add(u.mul(hh*.12F)).add(f.mul(frontReach));
            if(!metadataOnly&&evolution.active())anchor=TissueEvolution.develop(frame,anchor,evolution,false);
            anchor=anchor.add(f.mul(.22F));
            float ew=Math.max(.50F,hw*.30F)*(.5F+.5F*reveal),eh=Math.max(.18F,hh*.085F);
            emitOrientedQuad(eyeOut,head.pose,anchor,r,u,f,sign,ew,eh,.16F,outerCol,LightTexture.FULL_BRIGHT,head.overlay);
            emitOrientedQuad(eyeOut,head.pose,anchor.add(f.mul(.04F)),r,u,f,sign,ew*.58F,eh*.46F,.16F,innerCol,LightTexture.FULL_BRIGHT,head.overlay);
            if(host.tissueAge()>=TissueGrowth.ANCIENT_TICKS||host.tissueInheritance().acquiredOrgans()>=2){
                var upperAnchor=c.add(r.mul(sign*hw*.66F)).add(u.mul(hh*.38F)).add(f.mul(frontReach));
                if(!metadataOnly&&evolution.active())upperAnchor=TissueEvolution.develop(frame,upperAnchor,evolution,false);
                upperAnchor=upperAnchor.add(f.mul(.22F));
                emitOrientedQuad(eyeOut,head.pose,upperAnchor,r,u,f,sign,ew*.58F,eh*.56F,.20F,outerCol,LightTexture.FULL_BRIGHT,head.overlay);
            }
        }
    }
    private static void emitOrientedQuad(VertexConsumer out,PoseStack.Pose pose,TissueMorphogenesis.V center,TissueMorphogenesis.V right,TissueMorphogenesis.V up,TissueMorphogenesis.V forward,int sideSign,float halfW,float halfH,float slant,int color,int light,int overlay){
        var inward=right.mul(sideSign);
        var o0=center.sub(inward.mul(halfW)).sub(up.mul(halfH*(1+slant)));
        var o1=center.add(inward.mul(halfW)).sub(up.mul(halfH*(1-slant)));
        var o2=center.add(inward.mul(halfW)).add(up.mul(halfH*(1+slant)));
        var o3=center.sub(inward.mul(halfW)).add(up.mul(halfH*(1-slant)));
        if(sideSign<0){var tmp=o0;o0=o1;o1=tmp;tmp=o3;o3=o2;o2=tmp;}
        var p0=o0;var p1=o1;var p2=o2;var p3=o3;
        var pm=pose.pose();var nm=pose.normal();
        float nx=nm.m00()*forward.x()+nm.m10()*forward.y()+nm.m20()*forward.z();
        float ny=nm.m01()*forward.x()+nm.m11()*forward.y()+nm.m21()*forward.z();
        float nz=nm.m02()*forward.x()+nm.m12()*forward.y()+nm.m22()*forward.z();
        float cr=((color>>>16)&255)/255F,cg=((color>>>8)&255)/255F,cb=(color&255)/255F,ca=((color>>>24)&255)/255F;
        TissueMorphogenesis.V[] corners={p0,p1,p2,p3};
        for(var corner:corners){
            float sx=corner.x()*.0625F,sy=corner.y()*.0625F,sz=corner.z()*.0625F;
            out.vertex(Math.fma(pm.m00(),sx,Math.fma(pm.m10(),sy,Math.fma(pm.m20(),sz,pm.m30()))),
                    Math.fma(pm.m01(),sx,Math.fma(pm.m11(),sy,Math.fma(pm.m21(),sz,pm.m31()))),
                    Math.fma(pm.m02(),sx,Math.fma(pm.m12(),sy,Math.fma(pm.m22(),sz,pm.m32()))),
                    cr,cg,cb,ca,.5F,.5F,overlay,light,nx,ny,nz);
        }
    }
    // One scope per render type. Wrapped skins, capture and detached limbs
    // need their original per-vertex callbacks, including the glow copy.
    private static ShaderQuads beginQuads(VertexConsumer out){
        if(AdaptiveRagdoll.hasActiveFrame()||EvolvedDonorCapture.capturing())return null;
        return ShaderQuads.begin(out);
    }
    private void draw(Pending p, Mesh mesh, VertexConsumer out, ShaderQuads batch, boolean tissue) {
        var graft=grafts.get(mesh);
        // Authored quadrupeds already have posed feet. The supplementary
        // organ pass must not add an unrelated row of procedural fingers.
        // Keep acquired modules and the native grasp specialization.
        if(organsOnly&&graft==null&&mesh.motion.equals("toe")&&TissueOrganLayout.oldDistalKit(mesh.name)
                &&host.quadruped()&&host.nativeTissueCore()!=TissueCore.GRASP)return;
        boolean mandible=organsOnly&&mesh.name.equals("mandible")&&(host.nativeTissueCore()==TissueCore.JAW||graft!=null&&graft.core==TissueCore.JAW);
        if(organsOnly&&((mesh.skin&&!mandible)||mesh.name.equals("tendril_gland")))return;
        if (out instanceof ConsumeAnatomy.Consumer c) c.anatomy(p.region.anatomy);
        EvolvedDonorCapture.mesh(p.region.part,mesh.name);
        float g = TissueAnatomy.local(seed, growth, mesh.phase);
        if (tissue && g <= 0) return;
        int size = mesh.stages[0].length;
        float[] vertices = floatPool.primary(size);
        for (int i = 0; i < size; i++) vertices[i] = TissueAnatomy.coordinate(mesh.stages,i,g,overgrowth);
        if(graft!=null){
            // The mandible, palate and teeth share the head's deformation field.
            // Scaling each around a separate root would detach teeth from the enlarged jaw.
            float donorGain=graft.core==TissueCore.JAW?1:(1+(TissueSkin.organGain(graft.core,mesh.name)-1)*g)*graft.gain;
            TissueSkin.focus(vertices,donorGain);
            if(graft.previous!=null&&graft.previous.stages[0].length==size){
                float[] previous=floatPool.secondary(size);
                for(int i=0;i<size;i++)previous[i]=TissueAnatomy.coordinate(graft.previous.stages,i,g,overgrowth);
                if(organsOnly)TissueSkin.focus(previous,1+(TissueSkin.organGain(host.nativeTissueCore(),graft.previous.name)-1)*g);
                for(int i=0;i<size;i++){
                    vertices[i]=previous[i]+(vertices[i]-previous[i])*graft.progress;
                }
            }else{
                // New ribs/digits emerge from a buried root; no instant fully-sized attachment.
                TissueSkin.rootedScale(vertices,graft.progress);
            }
        }else if(organsOnly)TissueSkin.focus(vertices,1+(TissueSkin.organGain(host.nativeTissueCore(),mesh.name)-1)*g);
        if(retiring.containsKey(mesh))TissueSkin.rootedScale(vertices,retiring.get(mesh));
        var graftShift=new TissueMorphogenesis.V(0,0,0);
        if(organsOnly&&p.region.frame!=null){
            var root=new TissueMorphogenesis.V(0,0,0);for(int i=0;i<24;i+=3)root=root.add(new TissueMorphogenesis.V(vertices[i],vertices[i+1],vertices[i+2]));
            graftShift=TissueSilhouette.attachmentShift(p.region.frame,root.mul(.125F));
            TissueSilhouette.graft(vertices,graftShift);
        }
        if(procedural&&p.region.frame!=null)TissueEvolution.organ(vertices,p.region.frame,mesh.name,evolution,p.region.groundSupport);
        if(procedural)TissueDigestiveMotion.surface(vertices,p.region.frame,digestiveProfile,digestiveState,TissueDigestiveMotion.clock(host.level().getGameTime(),partial));
        if(procedural&&vitalProfile.active()){
            var field=vitalFields.computeIfAbsent(p.region.frame,b->TissueVitalMotion.field(b,vitalProfile,vitalState,vitalClock));if(field!=null)field.apply(vertices);
        }
        if(graft!=null&&!graft.core.legacy()){
            float time=host.organActionCore()==graft.core?host.organActionElapsed(partial):-1;
            float feeding=host.cannibalStarted()<0?0:com.codex.blacklight.forge.WingMath.clamp((host.level().getGameTime()-host.cannibalStarted()+partial-TissueCompetition.COVER_TICKS)/(host.cannibalDuration()-TissueCompetition.COVER_TICKS),0,1);
            TissueFunctionalMotion.apply(vertices,graft.motionFrame==null?p.region.frame:graft.motionFrame,mesh.name,graft.core,time,feeding);
            if(graft.core.digestive())TissueDigestiveMotion.apply(vertices,graft.motionFrame==null?p.region.frame:graft.motionFrame,graft.core,
                    TissueDigestiveMotion.clock(host.level().getGameTime(),partial),TissueDigestiveMotion.active(graft.core,digestiveState),TissueDigestiveMotion.load(graft.core,digestiveState));
            if(graft.core.vital())TissueVitalMotion.module(vertices,graft.motionFrame==null?p.region.frame:graft.motionFrame,graft.core,vitalState,vitalClock);
            if(graft.core.defensive())TissueDefense.deform(vertices,graft.core,host.defenseVisual(),(double)host.level().getGameTime()+partial);
            if(graft.core.colonial()&&host.hasVascularVisual()){var link=host.vascularVisual();com.codex.blacklight.infection.TissueVascular.pulse(vertices,link,host.level().getGameTime()-link.getLong("Started")+partial);}
        }
        if(graft!=null&&TissueMorphogenesis.blockContour(graft.core))
            TissueMorphogenesis.blockSteps(vertices);
        float elapsed=host.tissueStrikeElapsed(partial);
        float melee=elapsed<0?(float)Math.sin(Math.PI*host.getAttackAnim(partial)):0;
        var motion=motionStates[mesh.phase>=0&&mesh.phase<4?mesh.phase:0];
        if(procedural&&(mesh.name.startsWith("tissue_")||mesh.name.equals("tendril_gland")))
            TissueMotion.flex(vertices,8,motion.pulse(),mesh.skin);
        float widthVariation=mesh.phase==1||mesh.phase==2?1+(TissueGrowth.sample(seed,520+mesh.phase)-.5F)*.12F*g:1;
        if(widthVariation!=1)for(int i=0;i<size;i+=3)vertices[i]*=widthVariation;
        var posed = scratchPose; posed.setIdentity(); posed.last().pose().set(p.pose.pose()); posed.last().normal().set(p.pose.normal());
        if (mesh.motion.equals("jaw")||mesh.motion.equals("hook")||mesh.motion.equals("split")||mesh.motion.equals("toe")) {
            // This is a head-local hinge, independent of the forelimb gait. It
            // inherits the real look pose but cannot pull the skull or neck apart.
            float strike = TissueOrgans.extension(host.tissueStrikeElapsed(partial));
            float breath = .5F + .5F * (float)Math.sin((host.tickCount + partial) * .11F
                    + TissueGrowth.sample(seed, 531) * Math.PI * 2);
            float angle=procedural?switch(mesh.motion) {
                case "jaw"->motion.jaw();case "split"->motion.split();case "toe"->motion.toe();default->motion.hook();
            }:g*(mesh.motion.equals("jaw")?.018F+.025F*breath+.38F*melee+.23F*strike:.20F*melee+.08F*strike);
            var pivot = sample(mesh.pivots, g,p.region,graftShift);
            pivot.x*=widthVariation;
            posed.translate(pivot.x / 16, pivot.y / 16, pivot.z / 16);
            posed.mulPose(scratchQuat.rotationAxis(angle,mesh.axis.x,mesh.axis.y,mesh.axis.z));
            posed.translate(-pivot.x / 16, -pivot.y / 16, -pivot.z / 16);
        } else if (!mesh.motion.isEmpty()) {
            float bend = Math.max(0, -p.region.part.xRot) * .6F * g;
            float strike = TissueOrgans.extension(host.tissueStrikeElapsed(partial));
            if (mesh.parentPivots != null) {
                var parentPivot=sample(mesh.parentPivots,g,p.region,graftShift);
                parentPivot.x*=widthVariation;
                // Digits inherit the forearm, then curl at their own knuckles.
                posed.translate(parentPivot.x/16,parentPivot.y/16,parentPivot.z/16);
                posed.mulPose(Axis.XP.rotation(bend+.12F*strike*g));
                posed.translate(-parentPivot.x/16,-parentPivot.y/16,-parentPivot.z/16);
            }
            bend=mesh.motion.equals("digit")?bend*-.45F-.24F*strike*g:bend+.12F*strike*g;
            var pivot=sample(mesh.pivots,g,p.region,graftShift);
            pivot.x*=widthVariation;
            posed.translate(pivot.x / 16, pivot.y / 16, pivot.z / 16);
            posed.mulPose(Axis.XP.rotation(bend));
            posed.translate(-pivot.x / 16, -pivot.y / 16, -pivot.z / 16);
        }
        if(graft!=null&&(graft.core==TissueCore.TONGUE||graft.core==TissueCore.EXTRAORAL))
            TissueTongueRender.aim(host,partial,vertices,scratchTongueMat.set(posed.last().pose()).scale(1/16F),worldRelativePose);
        float beat=TissueShading.heartbeat(host.level().getGameTime()+partial,TissueGrowth.sample(seed,977));
        var lastPose = posed.last();
        var pm = lastPose.pose();
        var nm = lastPose.normal();
        float m00 = pm.m00(), m10 = pm.m10(), m20 = pm.m20(), m30 = pm.m30();
        float m01 = pm.m01(), m11 = pm.m11(), m21 = pm.m21(), m31 = pm.m31();
        float m02 = pm.m02(), m12 = pm.m12(), m22 = pm.m22(), m32 = pm.m32();
        float n00 = nm.m00(), n10 = nm.m10(), n20 = nm.m20();
        float n01 = nm.m01(), n11 = nm.m11(), n21 = nm.m21();
        float n02 = nm.m02(), n12 = nm.m12(), n22 = nm.m22();
        int nameHash = mesh.name.hashCode();
        int nameHash17 = nameHash * 17;
        int nameHash31 = nameHash * 31;
        boolean weapon = isWeaponMesh(mesh.name, graft);
        boolean emitGlow = tissue && !DEBUG_TINT && !com.codex.blacklight.client.ShaderPackCompat.shadowPass() && !EvolvedDonorCapture.capturing();
        for (int f = 0; f < mesh.faces.length; f++) {
            float[] face = mesh.faces[f]; int material = mandible?Math.max(1,(int)face[4]):(int)face[4];
            if (tissue && material == 0) continue;
            float shift=(TissueGrowth.sample(seed,nameHash31+f/3)-.5F)*.08F;
            float start=face[5]<0?face[5]:com.codex.blacklight.forge.WingMath.clamp(face[5]+shift,0,.98F);
            float end=com.codex.blacklight.forge.WingMath.clamp(face[6]+shift,start+.01F,1);
            if (!tissue && material > 0 && TissueAnatomy.reveal(g, start, end) >= 1) continue;
            float reveal = tissue ? TissueAnatomy.reveal(g, start, end) : 1;
            if (reveal <= 0) continue;
            int i0 = (int)face[0] * 3, i1 = (int)face[1] * 3, i2 = (int)face[2] * 3, i3 = (int)face[3] * 3;
            float x0 = vertices[i0], y0 = vertices[i0+1], z0 = vertices[i0+2];
            float x1 = vertices[i1], y1 = vertices[i1+1], z1 = vertices[i1+2];
            float x2 = vertices[i2], y2 = vertices[i2+1], z2 = vertices[i2+2];
            float x3 = vertices[i3], y3 = vertices[i3+1], z3 = vertices[i3+2];
            float e1x = x1 - x0, e1y = y1 - y0, e1z = z1 - z0;
            float e2x = x2 - x0, e2y = y2 - y0, e2z = z2 - z0;
            float nx = e1y * e2z - e1z * e2y;
            float ny = e1z * e2x - e1x * e2z;
            float nz = e1x * e2y - e1y * e2x;
            float lenSq = nx * nx + ny * ny + nz * nz;
            if (lenSq < 1e-10F) continue;
            float invLen = (float)(1.0 / Math.sqrt(lenSq));
            nx *= invLen; ny *= invLen; nz *= invLen;
            float tnx = Math.fma(n00, nx, Math.fma(n10, ny, n20 * nz));
            float tny = Math.fma(n01, nx, Math.fma(n11, ny, n21 * nz));
            float tnz = Math.fma(n02, nx, Math.fma(n12, ny, n22 * nz));
            float cx = (x0 + x1 + x2 + x3) * .25F;
            float cy = (y0 + y1 + y2 + y3) * .25F;
            float cz = (z0 + z1 + z2 + z3) * .25F;
            float faceJitter = tissue ? TissueGrowth.sample(seed, nameHash17 + f) : 0F;
            float spanU = 0F, spanV = 0F, offsetU = 0F, offsetV = 0F;
            int tile = material - 1;
            if (tissue) {
                spanU = com.codex.blacklight.forge.WingMath.clamp((float)Math.sqrt(e1x * e1x + e1y * e1y + e1z * e1z), 1F, 15F);
                float dx03 = x3 - x0, dy03 = y3 - y0, dz03 = z3 - z0;
                spanV = com.codex.blacklight.forge.WingMath.clamp((float)Math.sqrt(dx03 * dx03 + dy03 * dy03 + dz03 * dz03), 1F, 15F);
                int uvKey = nameHash31 + f / 8;
                offsetU = TissueGrowth.sample(seed, uvKey) * (15F - spanU);
                offsetV = TissueGrowth.sample(seed, uvKey + 711) * (15F - spanV);
            }
            int debug = tissue && DEBUG_TINT ? debugTint(mesh.name, mesh.skin) : 0;
            float[] faceUv = tissue ? null : mesh.uv[f];
            boolean morphSkin = tissue && mesh.skin;
            var organCore=graft==null?core:graft.core;
            var up=p.region.frame==null?null:p.region.frame.up();
            float shadeNormal=up==null?ny:-(nx*up.x()+ny*up.y()+nz*up.z());
            int glowColor = emitGlow ? TissueShading.emissive(p.color, material, reveal, faceJitter, beat, combatCharge, weapon, organCore) : 0;
            if (glowColor != 0 && !mesh.skin) glowColor = (Math.round(((glowColor >>> 24) & 255) * .58F) << 24) | (glowColor & 0x00ffffff);
            int even=debug!=0?(p.color&0xff000000)|debug:tissue
                    ?TissueShading.shade(p.color,material,shadeNormal,mesh.skin?.35F:.55F,reveal,faceJitter,beat,combatCharge,organCore)
                    :p.color;
            int odd=mesh.skin&&tissue&&debug==0
                    ?TissueShading.shade(p.color,material,shadeNormal,1F,reveal,faceJitter,beat,combatCharge,organCore)
                    :even;
            float qx0 = 0, qy0 = 0, qz0 = 0, qx1 = 0, qy1 = 0, qz1 = 0, qx2 = 0, qy2 = 0, qz2 = 0, qx3 = 0, qy3 = 0, qz3 = 0;
            float qu0 = 0, qv0 = 0, qu1 = 0, qv1 = 0, qu2 = 0, qv2 = 0, qu3 = 0, qv3 = 0;
            for (int j = 0; j < 4; j++) {
                float vx = j == 0 ? x0 : j == 1 ? x1 : j == 2 ? x2 : x3;
                float vy = j == 0 ? y0 : j == 1 ? y1 : j == 2 ? y2 : y3;
                float vz = j == 0 ? z0 : j == 1 ? z1 : j == 2 ? z2 : z3;
                if (morphSkin) {
                    vx = cx + (vx - cx) * reveal + .025F * nx;
                    vy = cy + (vy - cy) * reveal + .025F * ny;
                    vz = cz + (vz - cz) * reveal + .025F * nz;
                }
                float sx = vx * .0625F, sy = vy * .0625F, sz = vz * .0625F;
                float u, w;
                if (!tissue) {
                    u = faceUv[j * 2]; w = faceUv[j * 2 + 1];
                } else if (debug != 0) {
                    u = (3 * 16 + 8F) / 128F; w = 8F / 32F;
                } else {
                    u = (tile * 16 + .5F + offsetU + (j == 1 || j == 2 ? spanU : 0F)) / 128F;
                    w = (.5F + offsetV + (j >= 2 ? spanV : 0F)) / 32F;
                }
                int col=(j&1)==0?even:odd;
                float px = Math.fma(m00, sx, Math.fma(m10, sy, Math.fma(m20, sz, m30)));
                float py = Math.fma(m01, sx, Math.fma(m11, sy, Math.fma(m21, sz, m31)));
                float pz = Math.fma(m02, sx, Math.fma(m12, sy, Math.fma(m22, sz, m32)));
                if(batch!=null)batch.vertex(px,py,pz,col,u,w,p.overlay,p.light,tnx,tny,tnz);
                else out.vertex(px,py,pz,((col>>>16)&255)/255F,((col>>>8)&255)/255F,(col&255)/255F,
                        ((col>>>24)&255)/255F,u,w,p.overlay,p.light,tnx,tny,tnz);
                if (glowColor != 0) {
                    if (j == 0) { qx0 = px; qy0 = py; qz0 = pz; qu0 = u; qv0 = w; }
                    else if (j == 1) { qx1 = px; qy1 = py; qz1 = pz; qu1 = u; qv1 = w; }
                    else if (j == 2) { qx2 = px; qy2 = py; qz2 = pz; qu2 = u; qv2 = w; }
                    else { qx3 = px; qy3 = py; qz3 = pz; qu3 = u; qv3 = w; }
                }
            }
            if (glowColor != 0) {
                float off = .0014F;
                emissiveQuads.add(new EmissiveQuad(
                        qx0 + tnx * off, qy0 + tny * off, qz0 + tnz * off,
                        qx1 + tnx * off, qy1 + tny * off, qz1 + tnz * off,
                        qx2 + tnx * off, qy2 + tny * off, qz2 + tnz * off,
                        qx3 + tnx * off, qy3 + tny * off, qz3 + tnz * off,
                        qu0, qv0, qu1, qv1, qu2, qv2, qu3, qv3, tnx, tny, tnz, p.overlay, glowColor));
            }
        }
    }
    private static List<Region> build(String species, EntityModel<?> model, boolean mirror,boolean procedural,int variant,boolean coat) {
        return build(species,model,mirror,procedural,variant,coat,-1);
    }
    private static List<Region> build(String species,EntityModel<?> model,boolean mirror,boolean procedural,int variant,boolean coat,int donorPlan) {
        List<Region> result=new ArrayList<>();
        try {
            Map<String,ModelPart> parts;
            List<ProceduralTissueBlueprint.RegionSpec> specs;
            if(procedural){
                var generated=ProceduralTissueBlueprint.generate(model,variant,coat,donorPlan);
                specs=generated.regions();
                parts=generated.parts();
            }else{
                var source=SOURCES.computeIfAbsent(species,AnatomicalTissue::load);
                if(source.isEmpty())return List.of();
                ModelPart root=ReceiverModelPose.root(model);if(root==null)return List.of();
                parts=new HashMap<>();collect(root,"root",parts);
                specs=authoredRegions(source.get(),mirror);
            }
            int totalFaces=0;
            var projection=new Projection();
            for(var spec:specs){
                var region=spec.data();
                String target=targetPart(region.part(),mirror);
                var part=parts.get(target); if(part==null) return List.of();
                var cubes=((ModelPartChildrenAccessor)(Object)part).blacklight$cubes();
                int slot=spec.cubeSlot();
                if(slot>=cubes.size())throw new IllegalArgumentException("Invalid source cube slot");
                var cube=slot>=0?cubes.get(slot):cubes.stream().max(Comparator.comparingDouble(c->(c.maxX-c.minX)*(c.maxY-c.minY)*(c.maxZ-c.minZ))).orElseThrow();
                float[] reference=region.reference();
                if(reference.length!=6)throw new IllegalArgumentException("Invalid reference bounds");
                for(int i=0;i<3;i++)if(!Float.isFinite(reference[i])||!Float.isFinite(reference[i+3])||reference[i+3]<=reference[i])throw new IllegalArgumentException("Empty reference bounds");
                float[] low={cube.minX,cube.minY,cube.minZ}, high={cube.maxX,cube.maxY,cube.maxZ};
                List<Mesh> meshes=new ArrayList<>();
                List<Face> nativeFaces=null;
                for(var m:region.meshes()){
                    int count=m.stages().length;
                    if(count!=3&&count!=5)throw new IllegalArgumentException("Invalid number of shape keys");
                    // Procedural plans are fresh for this bind. Only the skeleton is
                    // cached. Keep authored shape keys immutable, even when mirrored.
                    float[][] stages=procedural?m.stages():new float[count][];
                    for(int stage=0;stage<count;stage++) {
                        if(!procedural)stages[stage]=m.stages()[stage].clone();
                        if(stages[stage].length%3!=0||stages[stage].length>12288||stage>0&&stages[stage].length!=stages[0].length)throw new IllegalArgumentException("Invalid shape keys");
                        for(int i=0;i<stages[stage].length;i++) {
                            int axis=i%3;float v=stages[stage][i];if(!Float.isFinite(v)||Math.abs(v)>80)throw new IllegalArgumentException("Invalid vertex");
                            if(mirror&&axis==0)v=-v;
                            stages[stage][i]=low[axis]+(v-reference[axis])*(high[axis]-low[axis])/(reference[axis+3]-reference[axis]);
                        }
                    }
                    var fs=m.faces();totalFaces+=fs.length;if(totalFaces>1800)throw new IllegalArgumentException("Anatomy face budget exceeded");
                    float[][] faces=mirror?new float[fs.length][]:fs,uv=m.skin()?new float[fs.length][]:NO_UVS;
                    if(m.skin()&&nativeFaces==null)nativeFaces=REST_FACES.computeIfAbsent(cube,AnatomicalTissue::nativeFaces);
                    for(int i=0;i<faces.length;i++) {
                        if(mirror)faces[i]=fs[i].clone();
                        if(faces[i].length!=7)throw new IllegalArgumentException("Invalid face");
                        for(int j=0;j<4;j++)if(faces[i][j]<0||faces[i][j]>=stages[0].length/3||faces[i][j]!=(int)faces[i][j])throw new IllegalArgumentException("Invalid index");
                        if(faces[i][4]<0||faces[i][4]>7||faces[i][4]!=(int)faces[i][4]||!Float.isFinite(faces[i][5])||!Float.isFinite(faces[i][6])||faces[i][6]<=faces[i][5])throw new IllegalArgumentException("Invalid material or reveal interval");
                        if(mirror){float a=faces[i][1];faces[i][1]=faces[i][3];faces[i][3]=a;}
                        if(m.skin())uv[i]=projection.nativeUv(faces[i],stages[0],stages[2],nativeFaces);
                    }
                    float[][] pivots=pivots(m.pivots(),reference,low,high,mirror);
                    var parent=spec.parents().get(m);
                    float[][] parents=parent==null?null:pivots(parent,reference,low,high,mirror);
                    var axis=new Vector3f(1,0,0);
                    if(m.axis()!=null){
                        if(m.axis().length!=3)throw new IllegalArgumentException("Invalid motion axis");
                        axis.set(m.axis());
                        if(!axis.isFinite()||axis.lengthSquared()<1e-8F)throw new IllegalArgumentException("Invalid motion axis");
                        axis.normalize();
                    }
                    meshes.add(new Mesh(m.name(),m.skin(),m.phase(),pivots,parents,m.motion()==null?"":m.motion(),axis,stages,faces,uv));
                }
                float[][] outlet=region.outlet()==null?null:pivots(region.outlet(),reference,low,high,mirror);
                result.add(new Region(region.name(),part,cube,region.anatomy(),List.copyOf(meshes),outlet,region.frame(),region.groundSupport()));
            }
            BlacklightNeoMod.LOGGER.debug("Bound {} tissue growth {}: {} regions, {} source faces, variant={}, coat={}",procedural?"procedural":"authored",species,result.size(),totalFaces,variant,coat);
            return List.copyOf(result);
        } catch(Exception ex){BlacklightNeoMod.LOGGER.error("Cannot bind tissue anatomy {}",species,ex);return List.of();}
    }
    private static float[] floats(JsonArray a){float[] values=new float[a.size()];for(int i=0;i<values.length;i++)values[i]=a.get(i).getAsFloat();return values;}
    private static float[][] rows(JsonArray array){
        float[][] result=new float[array.size()][];
        for(int i=0;i<result.length;i++)result[i]=floats(array.get(i).getAsJsonArray());
        return result;
    }
    private static float[][] keys(JsonObject m,String field,String fallback){
        if(m.has(field))return rows(m.getAsJsonArray(field));
        var single=m.has(fallback)?floats(m.getAsJsonArray(fallback)):new float[3];
        return new float[][]{single,single,single};
    }
    private static String targetPart(String path,boolean mirror){
        return mirror?path.replace("left","TEMP").replace("right","left").replace("TEMP","right"):path;
    }
    // File-backed anatomy can also specify parent pivots and single-key fallbacks.
    // Both sources use the same coordinate, shape, face and material validation below.
    private static List<ProceduralTissueBlueprint.RegionSpec> authoredRegions(JsonObject source,boolean mirror){
        if(source.get("format").getAsInt()!=1)throw new IllegalArgumentException("Unsupported anatomy format");
        var result=new ArrayList<ProceduralTissueBlueprint.RegionSpec>();
        int total=0;
        for(var entry:source.getAsJsonArray("regions")){
            var r=entry.getAsJsonObject();
            var meshes=new ArrayList<TissueMorphogenesis.Mesh>();
            var parents=new IdentityHashMap<TissueMorphogenesis.Mesh,float[][]>();
            for(var item:r.getAsJsonArray("meshes")){
                var m=item.getAsJsonObject();
                var faces=m.getAsJsonArray("faces");
                total+=faces.size();
                if(total>1800)throw new IllegalArgumentException("Anatomy face budget exceeded");
                var mesh=new TissueMorphogenesis.Mesh(m.get("name").getAsString(),m.has("skin")&&m.get("skin").getAsBoolean(),
                        m.get("phase").getAsInt(),m.has("motion")?m.get("motion").getAsString():"",
                        m.has("axis")?floats(m.getAsJsonArray("axis")):new float[]{1,0,0},
                        keys(m,"pivots","pivot"),rows(m.getAsJsonArray("stages")),rows(faces));
                if(m.has("parentPivots")||m.has("parentPivot"))parents.put(mesh,keys(m,"parentPivots","parentPivot"));
                meshes.add(mesh);
            }
            String part=r.get("part").getAsString();
            int anatomy=r.has("anatomy")?r.get("anatomy").getAsInt():ConsumeAnatomy.named(targetPart(part,mirror),ConsumeAnatomy.BODY);
            var region=new TissueMorphogenesis.Region(r.get("name").getAsString(),part,anatomy,floats(r.getAsJsonArray("reference")),
                    List.copyOf(meshes),r.has("outlet")?keys(r,"outlet","outletFallback"):null,
                    r.has("frame")?new Gson().fromJson(r.get("frame"),TissueMorphogenesis.Bone.class):null,
                    r.has("groundSupport")&&r.get("groundSupport").getAsBoolean());
            result.add(new ProceduralTissueBlueprint.RegionSpec(region,r.has("cubeSlot")?r.get("cubeSlot").getAsInt():-1,parents));
        }
        return result;
    }
    private static float[][] pivots(float[][] keys,float[] reference,float[] low,float[] high,boolean mirror){
        int count=keys==null?3:keys.length;
        if(count!=3&&count!=5)throw new IllegalArgumentException("Invalid number of joint keys");
        float[][] result=new float[count][];
        for(int k=0;k<count;k++){
            result[k]=keys==null?new float[3]:keys[k].clone();
            if(result[k].length!=3)throw new IllegalArgumentException("Invalid joint pivot");
            for(float value:result[k])if(!Float.isFinite(value)||Math.abs(value)>80)throw new IllegalArgumentException("Invalid joint coordinate");
            for(int axis=0;axis<3;axis++){float v=mirror&&axis==0?-result[k][axis]:result[k][axis];result[k][axis]=low[axis]+(v-reference[axis])*(high[axis]-low[axis])/(reference[axis+3]-reference[axis]);}
        }return result;
    }
    private Vector3f sample(float[][] keys,float g,Region region){
        return sample(keys,g,region,new TissueMorphogenesis.V(0,0,0));
    }
    private Vector3f sample(float[][] keys,float g,Region region,TissueMorphogenesis.V shift){
        var point=new TissueMorphogenesis.V(TissueAnatomy.coordinate(keys,0,g,overgrowth),TissueAnatomy.coordinate(keys,1,g,overgrowth),TissueAnatomy.coordinate(keys,2,g,overgrowth)).add(shift);
        if(procedural&&region.frame!=null)point=TissueEvolution.develop(region.frame,point,evolution,region.groundSupport);
        return new Vector3f(point.x(),point.y(),point.z());
    }
    private static void collect(ModelPart p,String name,Map<String,ModelPart> parts){parts.put(name,p);((ModelPartChildrenAccessor)(Object)p).blacklight$children().forEach((n,c)->collect(c,n,parts));}
    private static Optional<JsonObject> load(String species) {
        var id=ResourceLocation.tryParse(species);if(id==null)return Optional.empty();
        var r=Minecraft.getInstance().getResourceManager().getResource(new ResourceLocation("blacklight","tissue_blueprints/"+id.getPath()+".json"));
        if(r.isEmpty())return Optional.empty();
        try(var reader=new InputStreamReader(r.get().open(),StandardCharsets.UTF_8)){return Optional.of(JsonParser.parseReader(reader).getAsJsonObject());}
        catch(Exception ex){BlacklightNeoMod.LOGGER.error("Cannot load tissue anatomy {}",species,ex);return Optional.empty();}
    }
    private static List<Face> nativeFaces(ModelPart.Cube cube) {
        List<Face> result=new ArrayList<>();
        cube.compile(new PoseStack().last(),new com.codex.blacklight.forge.ForgeVertexConsumer(){
            float[] positions=new float[12],uv=new float[8];int index;
            @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
                positions[index*3]=x*16;positions[index*3+1]=y*16;positions[index*3+2]=z*16;uv[index*2]=u;uv[index*2+1]=v;
                if(++index==4){result.add(new Face(positions,uv,new Vector3f(nx,ny,nz)));index=0;positions=new float[12];uv=new float[8];}
            }
            @Override public VertexConsumer addVertex(float x,float y,float z){throw new UnsupportedOperationException();}
            @Override public VertexConsumer setColor(int r,int g,int b,int a){return this;}
            @Override public VertexConsumer setUv(float u,float v){return this;}
            @Override public VertexConsumer setUv1(int u,int v){return this;}
            @Override public VertexConsumer setUv2(int u,int v){return this;}
            @Override public VertexConsumer setNormal(float x,float y,float z){return this;}
        },0,0,1,1,1,1);return result;
    }
    private static final class Projection {
        private final Vector3f a=new Vector3f(),b=new Vector3f(),c=new Vector3f();
        private static Vector3f read(Vector3f out,float[] positions,int index){
            int i=index*3;
            return out.set(positions[i],positions[i+1],positions[i+2]);
        }
        private Vector3f normal(float[] vertices,float[] face){
            read(a,vertices,(int)face[0]);
            read(b,vertices,(int)face[1]).sub(a);
            return b.cross(read(c,vertices,(int)face[2]).sub(a));
        }
        float[] nativeUv(float[] face,float[] vertices,float[] mature,List<Face> nativeFaces){
            Vector3f n=normal(vertices,face);
            // Bevels can collapse onto box edges in the first growth stage.
            if(n.lengthSquared()<1e-8)n=normal(mature,face);
            if(n.lengthSquared()<1e-8)n.set(0,1,0);else n.normalize();
            Face match=nativeFaces.get(0);
            float best=n.dot(match.normal);
            for(int i=1;i<nativeFaces.size();i++){
                var candidate=nativeFaces.get(i);
                float score=n.dot(candidate.normal);
                if(Float.compare(score,best)>0){match=candidate;best=score;}
            }
            float[] uv=new float[8];
            for(int j=0;j<4;j++){
                var v=read(a,vertices,(int)face[j]).sub(match.origin);
                float s=com.codex.blacklight.forge.WingMath.clamp(v.dot(match.ab)/match.ab2,0,1);
                float t=com.codex.blacklight.forge.WingMath.clamp(v.dot(match.ad)/match.ad2,0,1);
                uv[j*2]=match.uv[0]+s*(match.uv[2]-match.uv[0])+t*(match.uv[6]-match.uv[0]);
                uv[j*2+1]=match.uv[1]+s*(match.uv[3]-match.uv[1])+t*(match.uv[7]-match.uv[1]);
            }
            return uv;
        }
    }
}
