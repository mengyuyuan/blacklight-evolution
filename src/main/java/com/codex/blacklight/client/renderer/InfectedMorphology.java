package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.TissueVitalMotion;
import com.codex.blacklight.mixin.client.ModelPartChildrenAccessor;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/** Procedural tissue on posed native parts, with legacy assets as a compatibility fallback. */
public final class InfectedMorphology implements AutoCloseable {
    public static final ResourceLocation TEXTURE = new ResourceLocation("blacklight","textures/entity/infected_morphology.png");
    private static final RenderType TYPE = RenderType.entityCutoutNoCull(TEXTURE);
    private static final ThreadLocal<InfectedMorphology> ACTIVE = new ThreadLocal<>();
    private static boolean anyActive;
    public static boolean hasActiveContext(){return anyActive;}
    private static final Map<EntityModel<?>,Map<String,Map<ModelPart,Attachment>>> CACHE = new WeakHashMap<>();
    private static final JsonObject DEFINITIONS = definitions();
    private record Bounds(float x,float y,float z,float w,float h,float d) {
        float volume(){return w*h*d;}
    }
    private record Box(float x,float y,float z,float w,float h,float d,int material) { }
    private record Attachment(int anatomy,List<Box> boxes,InfectedBite wound) { }
    private record Pending(Attachment attachment,PoseStack.Pose pose,int light,int overlay,int color) { }
    private final LivingEntity proxy;
    private final BlacklightInfectedHost trailHost;
    private final Map<ModelPart,Integer> trailParts;
    private final SurfaceTissue surface;
    private final ParasiticFrame.Skeleton skeleton;
    private final AdaptiveTissueRig adaptive;
    private final AnatomicalTissue anatomical;
    private final AnatomicalTissue lateOrgans;
    private final ChimeraTissue chimera;
    private final List<AnatomicalTissue> anatomicalCoats;
    private final float tissueGrowth;
    private final float partial;
    private final org.joml.Matrix4f rootPose;
    private final org.joml.Matrix3f rootNormal;
    private final long tissueSeed;
    private final String speciesId;
    private final AuthoredInfectionParts.Binding authored;
    private final java.util.Set<AuthoredInfectionParts.Binding> coats;
    private final String profile;
    private final InfectedMorphology previous;
    private final java.util.Set<AuthoredInfectionParts.Binding> coatGrowth;
    private Material materials;
    private RenderType lastRequest,lastTarget;
    private ResourceLocation lastGlow;
    private final Map<ResourceLocation,GlowMesh> glowMeshes=new HashMap<>();
    private final float apexSkinDarken;
    private boolean flushed;
    private int blightLevel,blightVariant;
    private final Map<ModelPart,Attachment> attachments;
    private final Map<ModelPart,Pending> pending;
    private final Map<ModelPart,PoseStack.Pose> nativeChimeraPoses;

    private static JsonObject definitions(){
        try(var stream=InfectedMorphology.class.getResourceAsStream("/assets/blacklight/models/infected_morphology.json")){
            if(stream==null)throw new IllegalStateException("Missing authored infection morphology");
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(Exception e){throw new IllegalStateException("Cannot load infection morphology",e);}
    }
    public InfectedMorphology(BlacklightInfectedHost host,LivingEntity proxy,EntityModel<?> model,ResourceLocation nativeTexture,PoseStack.Pose root,float partial,org.joml.Matrix4f worldRelativePose){
        this.proxy=proxy;this.partial=partial;trailHost=host;previous=ACTIVE.get();
        adaptive=AdaptiveTissueRig.bind(host,proxy,model,partial);
        if(adaptive!=null){
            // The host still renders its own animated cubes and all its layers.
            // Do not emit a second donor body on top of an unresolved rig.
            speciesId=host.speciesId();profile="adaptive";
            tissueSeed=host.tissueSeed();
            tissueGrowth=com.codex.blacklight.infection.TissueGrowth.progress(host.tissueAge());
            // This path captures animated joints directly. It has no authored or legacy layers.
            authored=null;attachments=Map.of();rootPose=null;rootNormal=null;
            trailParts=Map.of();anatomicalCoats=List.of();coats=Set.of();coatGrowth=Set.of();
            pending=Map.of();nativeChimeraPoses=Map.of();
            chimera=null;skeleton=null;anatomical=null;lateOrgans=null;surface=null;
            blightVariant=(int)(com.codex.blacklight.infection.TissueGrowth.mix(tissueSeed)&3);
            boolean external=!speciesId.startsWith("minecraft:");
            blightLevel=Math.min(external?4:7,InfectedWoundTextures.level(host.tissueAge()));
            apexSkinDarken=0;
            skin(nativeTexture,List.of());ACTIVE.set(this);anyActive=true;return;
        }
        trailParts=trailBindings(model);
        anatomicalCoats=new ArrayList<>();
        coats=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>(2));
        coatGrowth=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>(2));
        pending=new IdentityHashMap<>(6);
        nativeChimeraPoses=new IdentityHashMap<>(4);
        rootPose=new org.joml.Matrix4f(root.pose());rootNormal=new org.joml.Matrix3f(root.normal());
        chimera=ChimeraTissue.bind(host,model,partial);
        skeleton=chimera==null?ParasiticFrame.Skeleton.fit(host,model,proxy,partial):null;
        String type=host.hostData().getString("Type");speciesId=type;
        var approved=Boolean.getBoolean("blacklight.proceduralTissueOnly")?new AuthoredInfectionParts.Binding():AuthoredInfectionParts.bind(type,model);
        anatomical=approved.available()?null:AnatomicalTissue.bind(host,model,nativeTexture,partial);
        authored=approved;
        lateOrgans=authored.available()&&!Boolean.getBoolean("blacklight.noLateOrgans")?AnatomicalTissue.grafts(host,model,nativeTexture,partial):null;
        if(anatomical!=null)anatomical.worldPose(worldRelativePose);
        if(lateOrgans!=null)lateOrgans.worldPose(worldRelativePose);
        if(chimera!=null)chimera.worldPose(worldRelativePose);
        tissueGrowth=.12F+.88F*com.codex.blacklight.infection.TissueGrowth.progress(host.tissueAge());
        tissueSeed=host.tissueSeed();
        authored.growth(tissueGrowth,tissueSeed);
        authored.evolution(host.tissueAge(),host.tissueTentacles(),ChimeraTissue.receiverEvolution(host,true,partial));
        authored.digestion(host.digestiveProfile(),host.digestiveVisual(),com.codex.blacklight.infection.TissueDigestiveMotion.clock(host.level().getGameTime(),partial));
        authored.vitals(host.vitalsProfile(),host.vitalsVisual(),TissueVitalMotion.clock(host.level().getGameTime(),partial));
        float melee=(float)Math.sin(Math.PI*host.getAttackAnim(partial));
        float strike=com.codex.blacklight.infection.TissueOrgans.extension(host.tissueStrikeElapsed(partial));
        float effort=host.organActionCore()!=null?com.codex.blacklight.infection.TissueOrganCycle.cycle(host.organActionCore()).effort(host.organActionElapsed(partial)):0F;
        authored.pulse(host.level().getGameTime()+partial,Math.min(1F,Math.max(host.isAggressive()?.22F:0F,Math.max(Math.max(melee,strike)*.85F,effort))));
        surface=new SurfaceTissue(host,model,root,partial,anatomical,authored,skeleton);
        blightLevel=InfectedWoundTextures.level(host.tissueAge());
        // Evolved/devoured hosts are wholly blighted: chitin and exposed flesh, no vanilla skin patches.
        {var evo=ChimeraTissue.receiverEvolution(host,false,partial);if(evo!=null&&evo.active())blightLevel=InfectedWoundTextures.LEVELS+1;}blightVariant=(int)(com.codex.blacklight.infection.TissueGrowth.mix(tissueSeed)&3);
        int apexTier=com.codex.blacklight.infection.TissueChimera.apexTier(host.tissueInheritance());
        float apexBodyScale=host.tissueBodyScale();
        if(proxy instanceof net.minecraft.world.entity.Mob m&&!(m instanceof BlacklightInfectedHost))
            apexBodyScale=Math.max(apexBodyScale,com.codex.blacklight.infection.NativeInfection.bodyScale(m));
        apexSkinDarken=(apexTier>=2||apexBodyScale>=6.0F)?1.0F:(apexTier>=1||apexBodyScale>=3.5F)?0.65F:0.0F;
        skin(nativeTexture,authored.wounds());
        var species=DEFINITIONS.getAsJsonObject("species");
        profile=species.has(type)?species.get(type).getAsString():switch(type){
            case "minecraft:skeleton_horse","minecraft:zombie_horse"->"equine";
            case "minecraft:giant"->"humanoid";
            case "minecraft:shulker"->"shelled";
            case "minecraft:tadpole"->"aquatic";
            case "minecraft:blaze","minecraft:breeze"->"winged";
            default->host.family().equals("air")?"winged":host.family().equals("water")?"aquatic":
                    host.humanoid()?"humanoid":host.quadruped()?"bovine":"generic";
        };
        attachments=anatomical!=null||authored.available()?new IdentityHashMap<>(4):new IdentityHashMap<>(CACHE.computeIfAbsent(model,k->new HashMap<>()).computeIfAbsent(profile,k->bind(model,k)));
        ACTIVE.set(this);
        anyActive=true;
    }
    private void skin(ResourceLocation texture,List<AuthoredInfectionParts.Wound> wounds){
        if(texture==null)return;
        var blight=InfectedWoundTextures.blight(texture,speciesId,wounds,blightLevel,blightVariant);
        if(blight.texture()==null)return;
        if(texture.equals(blight.texture())&&blight.glow()==null)return;
        materials=new Material(texture,blight.texture(),blight.glow(),materials);
        lastRequest=null; // A copied skin layer may rebind the same atlas.
    }

    /** Keep the identity checks used by native renderers. Resolve only the redirection
     * actually requested by this draw, never a buffer or a vertex consumer. */
    private record Material(ResourceLocation source,ResourceLocation target,ResourceLocation glow,Material previous){
        RenderType match(RenderType requested){
            if(requested==RenderType.entityCutoutNoCull(source))return RenderType.entityCutoutNoCull(target);
            if(requested==RenderType.entityCutout(source))return RenderType.entityCutout(target);
            if(requested==RenderType.entitySolid(source))return RenderType.entitySolid(target);
            if(requested==RenderType.entityCutoutNoCull(source,false))return RenderType.entityCutoutNoCull(target,false);
            if(requested==RenderType.entityTranslucent(source))return RenderType.entityTranslucent(target);
            if(requested==RenderType.entityTranslucent(source,false))return RenderType.entityTranslucent(target,false);
            if(requested==RenderType.entityTranslucentCull(source))return RenderType.entityTranslucentCull(target);
            if(requested==RenderType.entitySmoothCutout(source))return RenderType.entitySmoothCutout(target);
            if(requested==RenderType.entityCutoutNoCullZOffset(source))return RenderType.entityCutoutNoCullZOffset(target);
            if(requested==RenderType.entityCutoutNoCullZOffset(source,false))return RenderType.entityCutoutNoCullZOffset(target,false);
            if(requested==RenderType.armorCutoutNoCull(source))return RenderType.armorCutoutNoCull(target);
            return null;
        }
    }
    private void resolve(RenderType requested){
        if(requested==lastRequest)return;
        lastRequest=requested;lastTarget=requested;lastGlow=null;
        for(var layer=materials;layer!=null;layer=layer.previous){
            var target=layer.match(requested);
            if(target==null)continue;
            if(lastGlow==null)lastGlow=layer.glow;
            if(lastTarget==requested)lastTarget=target;
            if(lastGlow!=null&&lastTarget!=requested)break;
        }
    }
    /** Darkens underlying vanilla proxy colors on late-game Apex Titans into deep chitin-crimson. */
    static float apexDarken(){
        var context=ACTIVE.get();
        return context!=null&&NativeRenderScope.owns(context.proxy,context.trailHost)?context.apexSkinDarken:0F;
    }
    /** Skin vertices sent to an infected texture are also kept for the
     * full-bright seam pass, so the glow follows every animated vertex. */
    static VertexConsumer glowSink(RenderType requested){
        var context=ACTIVE.get();if(context==null||context.materials==null||!NativeRenderScope.owns(context.proxy,context.trailHost))return null;
        context.resolve(requested);
        ResourceLocation glow=context.lastGlow;
        return glow==null?null:context.glowMeshes.computeIfAbsent(glow,k->new GlowMesh());
    }
    private void flushGlow(MultiBufferSource buffers){
        if(glowMeshes.isEmpty())return;
        float pulse=.78F+.22F*(float)Math.sin((proxy.tickCount+(tissueSeed&63))*.21F);
        for(var entry:glowMeshes.entrySet())entry.getValue().replay(buffers.getBuffer(RenderType.eyes(entry.getKey())),pulse);
        releaseGlow();
    }
    private void releaseGlow(){
        if(glowMeshes.isEmpty())return;
        for(var mesh:glowMeshes.values())mesh.release();
        glowMeshes.clear();
    }
    private static final class GlowMesh extends com.codex.blacklight.forge.ForgeVertexConsumer {
        // Lease only storage. A vertex consumer retained by another layer must never
        // start writing into the next actor. Nested renders can borrow separate arrays.
        private record Storage(float[] vertices,int[] colors,Object[] owners){}
        private static final ThreadLocal<ArrayDeque<Storage>> SPARE=ThreadLocal.withInitial(ArrayDeque::new);
        private float[] f;
        private int[] c;
        private Object[] owners;
        private int n=-1;
        private void acquire(){
            var storage=SPARE.get().pollFirst();
            if(storage==null){f=new float[8*256];c=new int[256];owners=new Object[256];}
            else{f=storage.vertices;c=storage.colors;owners=storage.owners;}
        }
        void release(){
            if(f==null)return;
            Arrays.fill(owners,0,n+1,null);
            if(c.length<=4096&&SPARE.get().size()<4)SPARE.get().addFirst(new Storage(f,c,owners));
            f=null;c=null;owners=null;n=-1;
        }
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,
                                        float nx,float ny,float nz){
            int o=reserve();
            f[o]=x;f[o+1]=y;f[o+2]=z;f[o+3]=u;f[o+4]=v;
            f[o+5]=nx;f[o+6]=ny;f[o+7]=nz;c[n]=color;
        }
        private int reserve(){
            if(f==null)acquire();
            if(++n>=c.length){
                f=Arrays.copyOf(f,f.length*2);c=Arrays.copyOf(c,c.length*2);owners=Arrays.copyOf(owners,owners.length*2);
            }
            owners[n]=AdaptiveRagdoll.attachmentOwner();
            return n*8;
        }
        @Override public VertexConsumer addVertex(float x,float y,float z){
            int o=reserve();
            f[o]=x;f[o+1]=y;f[o+2]=z;f[o+3]=f[o+4]=f[o+5]=f[o+7]=0;f[o+6]=1;c[n]=-1;
            return this;
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a){if(n>=0)c[n]=(a&255)<<24|(r&255)<<16|(g&255)<<8|(b&255);return this;}
        @Override public VertexConsumer setUv(float u,float v){if(n>=0){f[n*8+3]=u;f[n*8+4]=v;}return this;}
        @Override public VertexConsumer setUv1(int u,int v){return this;}
        @Override public VertexConsumer setUv2(int u,int v){return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){if(n>=0){int o=n*8;f[o+5]=x;f[o+6]=y;f[o+7]=z;}return this;}
        void replay(VertexConsumer out,float pulse){
            // Third-party renderers can leave partial primitives. Only batch whole quads.
            try(var page=(n+1)%4==0?ShaderQuads.begin(out):null){
                replay(out,pulse,page);
            }
        }
        private void replay(VertexConsumer out,float pulse,ShaderQuads page){
            int i=0;
            while(i<=n){
                Object part=owners[i];
                try(var owner=AdaptiveRagdoll.attachment(part)){
                    do{
                        int o=i*8,argb=c[i];
                        int r=Math.round((argb>>16&255)*pulse),g=Math.round((argb>>8&255)*pulse),b=Math.round((argb&255)*pulse);
                        if(page!=null)page.vertex(f[o],f[o+1],f[o+2],argb&0xff000000|r<<16|g<<8|b,f[o+3],f[o+4],
                                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                                net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,f[o+5],f[o+6],f[o+7]);
                        else out.vertex(f[o],f[o+1],f[o+2],r/255F,g/255F,b/255F,(argb>>>24)/255F,f[o+3],f[o+4],
                                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                                net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,f[o+5],f[o+6],f[o+7]);
                        i++;
                    }while(i<=n&&owners[i]==part);
                }
            }
        }
    }
    @Override public void close(){
        try{
            releaseGlow();
            if(authored!=null){
                pending.clear();authored.clear();
                coats.forEach(AuthoredInfectionParts.Binding::clear);
            }
        }finally{
            if(previous==null){ACTIVE.remove();anyActive=false;}
            else{ACTIVE.set(previous);anyActive=true;}
        }
    }
    /** Fur must reveal the same bite instead of covering it with an intact outer coat.
     * Only clip the copied coat; do not emit a second set of body mutations. */
    public static void copiedSkinLayer(LivingEntity entity,EntityModel<?> model,ResourceLocation texture){
        var context=ACTIVE.get();
        if(context==null||context.proxy!=entity)return;
        if(context.adaptive!=null){
            context.adaptive.coat(model);
            if(texture!=null&&texture.getPath().contains("sheep_fur"))context.skin(texture,List.of());
            return;
        }
        String path=texture.getPath();
        if(!path.contains("sheep_fur")&&!path.contains("slime")&&!path.contains("drowned_outer_layer")
                &&!path.contains("stray_overlay")&&!path.contains("bogged_overlay"))return;
        if(context.anatomical!=null){
            var coat=context.anatomical.coat(model,texture);if(coat!=null)context.anatomicalCoats.add(coat);
            return;
        }
        if(context.authored.available()){
            var coat=AuthoredInfectionParts.bind(context.speciesId,model,path.contains("sheep_fur"));coat.growth(context.tissueGrowth,context.tissueSeed);coat.evolution(context.authored.age(),context.authored.tentacles(),context.authored.development());coat.digestion(context.authored);coat.vitals(context.authored);context.coats.add(coat);
            if(path.contains("sheep_fur")||path.contains("slime"))context.coatGrowth.add(coat);
            context.skin(texture,coat.wounds());return;
        }
        var layer=CACHE.computeIfAbsent(model,k->new HashMap<>()).computeIfAbsent(context.profile,k->bind(model,k));
        layer.forEach((part,attachment)->context.attachments.putIfAbsent(part,
                new Attachment(attachment.anatomy,List.of(),attachment.wound)));
    }
    private static final Map<EntityModel<?>,Map<ModelPart,Integer>> TRAIL_BINDINGS=new WeakHashMap<>();

    static void clearTrailBindings(){TRAIL_BINDINGS.clear();}
    static void prepareTrails(EntityModel<?> model){
        // The registered vanilla models have fixed rest cubes. Adapters may
        // replace cubes at runtime, so only register known fixed skeletons.
        if(model.getClass().getName().startsWith("net.minecraft.client.model."))
            TRAIL_BINDINGS.put(model,selectTrails(model));
    }
    private static Map<ModelPart,Integer> trailBindings(EntityModel<?> model){
        var prepared=TRAIL_BINDINGS.get(model);
        return prepared==null?selectTrails(model):prepared;
    }
    private static Map<ModelPart,Integer> selectTrails(EntityModel<?> model){
        var chosen=new ModelPart[ConsumeAnatomy.COUNT];
        for(var item:ConsumeAnatomy.model(model).entrySet()){
            int role=item.getValue();
            if(role!=ConsumeAnatomy.RIGHT_ARM&&role!=ConsumeAnatomy.LEFT_ARM&&role!=ConsumeAnatomy.HEAD)continue;
            var part=item.getKey();
            var b=bounds(part);
            if(b!=null&&(chosen[role]==null||b.volume()>bounds(chosen[role]).volume()))chosen[role]=part;
        }
        var result=new IdentityHashMap<ModelPart,Integer>(3);
        for(int i=0;i<chosen.length;i++)if(chosen[i]!=null)result.put(chosen[i],i);
        return result;
    }
    private static Bounds bounds(ModelPart part){
        var cubes=((ModelPartChildrenAccessor)(Object)part).blacklight$cubes();
        if(cubes.isEmpty())return null;
        float x=Float.POSITIVE_INFINITY,y=x,z=x,X=-x,Y=-x,Z=-x;
        for(var c:cubes){x=Math.min(x,c.minX);y=Math.min(y,c.minY);z=Math.min(z,c.minZ);X=Math.max(X,c.maxX);Y=Math.max(Y,c.maxY);Z=Math.max(Z,c.maxZ);}
        return new Bounds(x,y,z,Math.max(.5F,X-x),Math.max(.5F,Y-y),Math.max(.5F,Z-z));
    }
    private static Map<ModelPart,Attachment> bind(EntityModel<?> model,String profile){
        var anatomy=ConsumeAnatomy.model(model);Map<Integer,ModelPart> largest=new HashMap<>();
        for(var entry:anatomy.entrySet()){
            Bounds b=bounds(entry.getKey());if(b==null)continue;
            ModelPart old=largest.get(entry.getValue());
            if(old==null||b.volume()>bounds(old).volume())largest.put(entry.getValue(),entry.getKey());
        }
        // The humanoid hat may have the same cube size as the head but be hidden.
        if(model instanceof HumanoidModel<?> h){largest.put(ConsumeAnatomy.HEAD,h.head);largest.put(ConsumeAnatomy.BODY,h.body);}
        else {
            ModelPart root=com.codex.blacklight.client.animation.ReceiverModelPose.root(model);
            if(root!=null){
                preferNamed(largest,root,"head",ConsumeAnatomy.HEAD);
                preferNamed(largest,root,"body",ConsumeAnatomy.BODY);
            }
        }
        var definition=DEFINITIONS.getAsJsonObject("profiles").getAsJsonObject(profile);
        Map<ModelPart,Attachment> result=new IdentityHashMap<>();
        for(var entry:largest.entrySet()){
            String role=switch(entry.getKey()){case ConsumeAnatomy.BODY->"body";case ConsumeAnatomy.HEAD->"head";case ConsumeAnatomy.TAIL->"tail";default->"limb";};
            Bounds b=bounds(entry.getValue());if(b==null)continue;
            boolean horizontalBody=entry.getKey()==ConsumeAnatomy.BODY
                    && Set.of("bovine","porcine","woolly","canine","feline","equine","small_quadruped").contains(profile)
                    && Math.abs(Math.sin(entry.getValue().getInitialPose().xRot))<.5;
            result.put(entry.getValue(),attachment(entry.getValue(),b,entry.getKey(),definition.getAsJsonArray(role),horizontalBody,profile));
        }
        // Spiders have eight articulated legs, not four humanoid limb slots.
        if(profile.equals("arthropod"))for(var entry:anatomy.entrySet()){
            if(entry.getValue()<ConsumeAnatomy.RIGHT_ARM||entry.getValue()>ConsumeAnatomy.LEFT_LEG)continue;
            Bounds b=bounds(entry.getKey());if(b!=null)result.put(entry.getKey(),attachment(entry.getKey(),b,entry.getValue(),definition.getAsJsonArray("limb"),false,profile));
        }
        // Native outer hats and coats use the same body animation, but must not
        // cover its bite with another intact quad or emit duplicate bone growth.
        if(model instanceof HumanoidModel<?> h&&!result.containsKey(h.hat))
            result.put(h.hat,new Attachment(ConsumeAnatomy.HEAD,List.of(),InfectedBite.create(h.hat,ConsumeAnatomy.HEAD,profile)));
        ModelPart root=com.codex.blacklight.client.animation.ReceiverModelPose.root(model);
        if(root!=null)bindCoats(root,result,anatomy,profile);
        return result;
    }
    private static void preferNamed(Map<Integer,ModelPart> largest,ModelPart root,String name,int anatomy){
        var children=((ModelPartChildrenAccessor)(Object)root).blacklight$children();
        ModelPart part=children.get(name);
        if(part!=null&&bounds(part)!=null){largest.put(anatomy,part);return;}
        for(var child:children.values())preferNamed(largest,child,name,anatomy);
    }
    private static void bindCoats(ModelPart root,Map<ModelPart,Attachment> result,Map<ModelPart,Integer> anatomy,String profile){
        for(var child:((ModelPartChildrenAccessor)(Object)root).blacklight$children().entrySet()){
            String name=child.getKey();ModelPart part=child.getValue();
            if(name.equals("hat")||name.equals("jacket")||name.endsWith("_sleeve")||name.endsWith("_pants")){
                int role=anatomy.getOrDefault(part,ConsumeAnatomy.BODY);
                if(!result.containsKey(part))result.put(part,new Attachment(role,List.of(),InfectedBite.create(part,role,profile)));
            }
            bindCoats(part,result,anatomy,profile);
        }
    }
    private static Attachment attachment(ModelPart part,Bounds b,int anatomy,JsonArray source,boolean horizontalBody,String profile){
        List<Box> boxes=new ArrayList<>();
        InfectedBite wound=InfectedBite.create(part,anatomy,profile);
        if(wound!=null)addWoundInterior(boxes,wound);
        return new Attachment(anatomy,List.copyOf(boxes),wound);
    }
    private static void addWoundInterior(List<Box> boxes,InfectedBite w){
        float depth=w.depth,edge=Math.max(.16F,Math.min(.4F,depth*.24F));
        for(int band=0;band<3;band++){
            float lowY=w.y0+(w.y1-w.y0)*(band==0?0:band==1?.25F:.75F);
            float highY=w.y0+(w.y1-w.y0)*(band==0?.25F:band==1?.75F:1);
            float lowZ=w.z0+(w.z1-w.z0)*(band==0?.16F:0);
            float highZ=w.z0+(w.z1-w.z0)*(band==2?.82F:1);
            float middleX=w.face+w.inward*depth*.5F;
            // The original skin is cut away. These are recessed surfaces inside
            // the removed volume, rather than a red plate hiding an intact face.
            boxes.add(new Box(w.face+w.inward*depth,(lowY+highY)*.5F,(lowZ+highZ)*.5F,.10F,highY-lowY,highZ-lowZ,1));
            boxes.add(new Box(middleX,lowY+edge*.5F,(lowZ+highZ)*.5F,depth,edge,highZ-lowZ,0));
            boxes.add(new Box(middleX,highY-edge*.5F,(lowZ+highZ)*.5F,depth,edge,highZ-lowZ,1));
            boxes.add(new Box(middleX,(lowY+highY)*.5F,lowZ+edge*.5F,depth,highY-lowY,edge,0));
            boxes.add(new Box(middleX,(lowY+highY)*.5F,highZ-edge*.5F,depth,highY-lowY,edge,1));
        }
        for(int i=0;i<2;i++)boxes.add(new Box(w.face+w.inward*depth*.55F,w.y0+(w.y1-w.y0)*(.40F+i*.23F),
                w.z0+(w.z1-w.z0)*(.35F+i*.27F),Math.max(.2F,depth*.42F),Math.max(.25F,(w.y1-w.y0)*.11F),
                Math.max(.3F,(w.z1-w.z0)*.32F),2));
    }
    /** Compile only selected native cubes through a local face cutter. No shared model mutation. */
    static boolean boundTo(LivingEntity entity){
        var c=ACTIVE.get();return c!=null&&c.proxy==entity;
    }
    public static void adaptPose(ModelPart part,PoseStack stack){
        var c=ACTIVE.get();
        if(c!=null&&c.adaptive!=null&&NativeRenderScope.owns(c.proxy,c.trailHost))c.adaptive.transform(part,stack);
    }
    public static boolean renderWounded(ModelPart part,PoseStack.Pose pose,VertexConsumer out,int light,int overlay,int color){
        var context=ACTIVE.get();if(context==null||!NativeRenderScope.owns(context.proxy,context.trailHost))return false;
        if(context.adaptive!=null){
            EvolvedDonorCapture.joint(part,pose);
            if(context.adaptive.rebuildPart(part,pose,light,overlay,color))return true;
            // Rebuilt heads and trunks have already submitted their own skin.
            // Other native limbs still need the same capture as the compile tail.
            if(!InfectedSkinBuffers.batchPart(part,pose,out,light,overlay,color))return false;
            capture(part,pose,light,overlay,color);
            return true;
        }
        var originalPose=pose;
        if(context.skeleton!=null)pose=context.skeleton.pose(part,pose);
        if(context.chimera!=null){if(context.chimera.nativeWeight(part)<=.0001F)return true;pose=context.chimera.nativePose(part,pose);context.nativeChimeraPoses.put(part,pose);}
        EvolvedDonorCapture.joint(part,pose);
        context.trail(part,pose);
        // The stock chicken leg texture includes a flat foot on its lower
        // face. Replace that region once, before any procedural claws bind.
        if(context.skeleton!=null&&context.skeleton.birdLeg(part)){
            context.surface.capture(part,pose,light,overlay,color);
            return true;
        }
        if(context.chimera!=null)context.chimera.capture(part,pose,light,overlay);
        if(context.anatomical!=null){
            boolean handled=context.anatomical.renderSkin(part,pose,out,light,overlay,color);
            if(handled)context.surface.capture(part,pose,light,overlay,color);
            if(!handled)for(var coat:context.anatomicalCoats)if(coat.renderSkin(part,pose,out,light,overlay,color))return true;
            if(!handled&&InfectedSkinBuffers.batchPart(part,pose,out,light,overlay,color)){
                capture(part,pose,light,overlay,color);
                return true;
            }
            if(!handled&&pose!=originalPose){for(var cube:((ModelPartChildrenAccessor)(Object)part).blacklight$cubes())cube.compile(pose,out,light,overlay,((color>>>16)&255)/255F,((color>>>8)&255)/255F,(color&255)/255F,((color>>>24)&255)/255F);capture(part,pose,light,overlay,color);return true;}
            return handled;
        }
        pose=context.surface.mutatedPose(part,pose);
        if(context.authored.renderSkin(part,pose,out,light,overlay,color)){
            if(context.lateOrgans!=null)context.lateOrgans.capture(part,context.authored.pose(part,pose),light,overlay,color);
            context.surface.capture(part,pose,light,overlay,color);return true;
        }
        for(var coat:context.coats)if(coat.renderSkin(part,pose,out,light,overlay,color)){if(!context.coatGrowth.contains(coat))coat.clear();return true;}
        Attachment attachment=context.attachments.get(part);
        // Slime's translucent shell bypasses RenderLayer's copied-cutout helper.
        // Its full cuboid is still a ModelPart: open the matching recess there,
        // keeping the slime's eyes/mouth and native transparency untouched.
        if(attachment==null&&context.proxy instanceof net.minecraft.world.entity.monster.Slime){
            Bounds b=bounds(part);
            if(b!=null&&b.volume()>=64){
                attachment=new Attachment(ConsumeAnatomy.BODY,List.of(),InfectedBite.create(part,ConsumeAnatomy.BODY,"soft"));
                context.attachments.put(part,attachment);
            }
        }
        if(attachment==null||attachment.wound==null){
            if(InfectedSkinBuffers.batchPart(part,pose,out,light,overlay,color)){
                capture(part,pose,light,overlay,color);
                return true;
            }
            if(pose==originalPose)return false;
            for(var cube:((ModelPartChildrenAccessor)(Object)part).blacklight$cubes())cube.compile(pose,out,light,overlay,((color>>>16)&255)/255F,((color>>>8)&255)/255F,(color&255)/255F,((color>>>24)&255)/255F);
            capture(part,pose,light,overlay,color);return true;
        }
        for(var cube:((ModelPartChildrenAccessor)(Object)part).blacklight$cubes()){
            if(cube==attachment.wound.cube)attachment.wound.compile(pose,out,light,overlay,color);
            else cube.compile(pose,out,light,overlay,((color>>>16)&255)/255F,((color>>>8)&255)/255F,(color&255)/255F,((color>>>24)&255)/255F);
        }
        // Cancelling ModelPart.compile skips its TAIL hook; record the exact same posed
        // attachment here so wound walls still participate in absorption/fracture.
        capture(part,pose,light,overlay,color);
        return true;
    }
    /** Called inside ModelPart.compile, after its complete animated transform. */
    public static void capture(ModelPart part,PoseStack.Pose pose,int light,int overlay,int color){
        var context=ACTIVE.get();if(context==null||!NativeRenderScope.owns(context.proxy,context.trailHost)||context.pending.containsKey(part))return;
        if(context.adaptive!=null){
            EvolvedDonorCapture.joint(part,pose);
            context.adaptive.capture(part,pose,light,overlay,color);return;
        }
        if(context.chimera!=null){if(context.chimera.nativeWeight(part)<=.0001F)return;var adjusted=context.nativeChimeraPoses.get(part);pose=adjusted==null?context.chimera.nativePose(part,pose):adjusted;}
        EvolvedDonorCapture.joint(part,pose);
        context.trail(part,pose);
        if(context.chimera!=null)context.chimera.capture(part,pose,light,overlay);
        if(context.anatomical!=null){
            context.anatomical.capture(part,pose,light,overlay,color);
            if(context.anatomical.owns(part))context.surface.capture(part,pose,light,overlay,color);
            for(var coat:context.anatomicalCoats)coat.capture(part,pose,light,overlay,color);return;
        }
        if(context.surface!=null)context.surface.capture(part,pose,light,overlay,color);
        context.authored.capture(part,pose,light,overlay,color);
        if(context.lateOrgans!=null)context.lateOrgans.capture(part,context.authored.pose(part,pose),light,overlay,color);
        for(var coat:context.coatGrowth)coat.capture(part,pose,light,overlay,color);
        Attachment attachment=context.attachments.get(part);if(attachment==null||attachment.boxes.isEmpty())return;
        PoseStack copy=new PoseStack();copy.last().pose().set(pose.pose());copy.last().normal().set(pose.normal());
        context.pending.put(part,new Pending(attachment,copy.last(),light,overlay,color));
    }
    private void trail(ModelPart part,PoseStack.Pose pose){var slot=trailParts.get(part);if(slot==null)return;var b=bounds(part);if(b!=null)InfectedLimbTrails.capture(trailHost,slot,pose,new net.minecraft.world.phys.Vec3(b.x/16,(b.y+b.h*.45F)/16,b.z/16));}
    /** Flush before the current renderer's consume fracture wrapper finishes.
     * Deferred emission avoids switching a live vanilla BufferBuilder midway
     * through its model; context never mutates the shared species skeleton. */
    public static void flush(LivingEntity entity,MultiBufferSource buffers){
        var context=ACTIVE.get();
        if(context==null||context.proxy!=entity||context.flushed)return;
        context.flushed=true;
        context.flushGlow(buffers);
        if(context.adaptive!=null){context.adaptive.flush(buffers);return;}
        if(context.chimera!=null)context.chimera.flush(buffers);
        if(context.anatomical!=null){
            boolean emitted=context.anatomical.flush(buffers);
            context.anatomicalCoats.forEach(coat->coat.flush(buffers));
            context.surface.flush(buffers);
            if(!emitted&&context.proxy instanceof net.minecraft.world.entity.Mob nativeMob&&com.codex.blacklight.infection.NativeInfection.active(nativeMob))
                NativeEnvelopeVisuals.render(nativeMob,context.trailHost,context.rootPose,context.rootNormal,context.partial,buffers);
            return;
        }
        context.authored.flush(buffers,!context.coatGrowth.isEmpty(),false);
        context.coatGrowth.forEach(coat->coat.flush(buffers,false,true));
        if(context.lateOrgans!=null)context.lateOrgans.flush(buffers);
        if(context.surface!=null)context.surface.flush(buffers);
        if(context.pending.isEmpty()){
            if(!context.authored.available()&&context.proxy instanceof net.minecraft.world.entity.Mob nativeMob&&com.codex.blacklight.infection.NativeInfection.active(nativeMob))
                NativeEnvelopeVisuals.render(nativeMob,context.trailHost,context.rootPose,context.rootNormal,context.partial,buffers);
            return;
        }
        var out=buffers.getBuffer(TYPE);
        for(var entry:context.pending.entrySet())try(var owner=AdaptiveRagdoll.attachment(entry.getKey())){var p=entry.getValue();
            if(out instanceof ConsumeAnatomy.Consumer consumer)consumer.anatomy(p.attachment.anatomy);
            for(var box:p.attachment.boxes)draw(box,p,out);
        }
        context.pending.clear();
    }
    public static RenderType skinType(RenderType type){
        var context=ACTIVE.get();if(context==null||context.materials==null||!NativeRenderScope.owns(context.proxy,context.trailHost))return type;
        context.resolve(type);
        return context.lastTarget;
    }
    private static final int[][] FACES={{0,3,2,1},{4,5,6,7},{1,2,6,5},{0,4,7,3},{3,7,6,2},{0,1,5,4}};
    private static final float[][] NORMALS={{0,0,-1},{0,0,1},{1,0,0},{-1,0,0},{0,1,0},{0,-1,0}};
    private static final int[][] CORNERS={{-1,-1,-1},{1,-1,-1},{1,1,-1},{-1,1,-1},{-1,-1,1},{1,-1,1},{1,1,1},{-1,1,1}};
    private static void draw(Box b,Pending p,VertexConsumer out){
        float u=(b.material*16+.25F)/64F,v=.25F/64F,span=15.5F/64F;
        for(int face=0;face<6;face++)for(int corner=0;corner<4;corner++){
            int[] c=CORNERS[FACES[face][corner]];float[] n=NORMALS[face];
            out.vertex(p.pose.pose(),(b.x+c[0]*b.w*.5F)/16,(b.y+c[1]*b.h*.5F)/16,(b.z+c[2]*b.d*.5F)/16)
                    .color(p.color).uv(u+(corner>=2?span:0),v+(corner==0||corner==3?span:0))
                    .overlayCoords(p.overlay).uv2(p.light).normal(p.pose.normal(),n[0],n[1],n[2]).endVertex();
        }
    }
}
