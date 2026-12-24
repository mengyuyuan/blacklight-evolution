package com.codex.blacklight.client.renderer;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.cache.object.GeoBone;

public abstract class AnatomicalGeoRenderer<T extends LivingEntity & GeoEntity> extends GeoEntityRenderer<T>{
    protected AnatomicalGeoRenderer(EntityRendererProvider.Context context,GeoModel<T> model){super(context,model);}
    private final org.joml.Vector3f facing=new org.joml.Vector3f(),corner=new org.joml.Vector3f();
    @Override public void renderCube(PoseStack stack,software.bernie.geckolib.cache.object.GeoCube cube,VertexConsumer out,
                                     int light,int overlay,float r,float g,float b,float a){
        var size=cube.size();
        if(a!=1F||!(getAnimatable() instanceof com.codex.blacklight.entity.BlacklightMutant)
                ||size.x<=0||size.y<=0||size.z<=0||cube.quads().length!=6||cube.inflate()<0
                ||!CrowdDetail.distant(out,stack.last().pose())){
            super.renderCube(stack,cube,out,light,overlay,r,g,b,a);return;
        }
        for(var quad:cube.quads())if(quad==null||quad.vertices().length!=4){
            super.renderCube(stack,cube,out,light,overlay,r,g,b,a);return;
        }
        if(cube.rotation().lengthSqr()>0){
            software.bernie.geckolib.util.RenderUtils.translateToPivotPoint(stack,cube);
            software.bernie.geckolib.util.RenderUtils.rotateMatrixAroundCube(stack,cube);
            software.bernie.geckolib.util.RenderUtils.translateAwayFromPivotPoint(stack,cube);
        }
        var pose=stack.last();
        for(var quad:cube.quads()){
            pose.normal().transform(quad.normal(),facing);
            for(int j=0;j<4;j++){
                var v=quad.vertices()[j];
                pose.pose().transformPosition(v.position(),corner);
                if(j==0&&CrowdDetail.backFacing(facing.x,facing.y,facing.z,corner.x,corner.y,corner.z))break;
                out.vertex(corner.x,corner.y,corner.z,r,g,b,a,v.texU(),v.texV(),overlay,light,facing.x,facing.y,facing.z);
            }
        }
    }
    // GeckoLib owns these bone instances. Keep only the three common models'
    // immutable rest geometry for this pack, never a live actor or animation.
    private static final java.util.IdentityHashMap<GeoBone,RigidGeoParts> PREPARED=new java.util.IdentityHashMap<>();
    static void clearPrepared(){PREPARED.clear();}
    static void prepareCommon(){
        var library=software.bernie.geckolib.cache.GeckoLibCache.getBakedModels();
        var bones=new java.util.ArrayDeque<GeoBone>();
        int cubes=0;
        for(String name:new String[]{"stalker","spitter","brute"}){
            var id=new net.minecraft.resources.ResourceLocation("blacklight","geo/blacklight_"+name+"_mc.geo.json");
            var model=library.get(id);
            if(model==null)continue;
            bones.addAll(model.topLevelBones());
            while(!bones.isEmpty()){
                var bone=bones.removeFirst();
                if(PREPARED.containsKey(bone))continue;
                cubes+=bone.getCubes().size();
                if(PREPARED.size()>=64||cubes>512)return;
                PREPARED.put(bone,RigidGeoParts.bake(bone,null));
                bones.addAll(bone.getChildBones());
            }
        }
        com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Prepared {} rigid bones ({} cubes)",PREPARED.size(),cubes);
    }
    private final java.util.IdentityHashMap<GeoBone,RigidGeoParts> rigid=new java.util.IdentityHashMap<>();
    // Only group an uninterrupted native entity pass. An attached layer may
    // switch materials between two bones, so its batches must end at the bone.
    private ShaderQuads hierarchy;
    private VertexConsumer modelTarget;

    @Override public void actuallyRender(PoseStack stack,T entity,
            software.bernie.geckolib.cache.object.BakedGeoModel model,
            net.minecraft.client.renderer.RenderType type,net.minecraft.client.renderer.MultiBufferSource buffers,
            VertexConsumer out,boolean reRender,float partial,int light,int overlay,float red,float green,float blue,float alpha) {
        boolean nativeModel=!reRender && alpha==1F && type!=null && out instanceof BufferBuilder
                && (this instanceof BlacklightCreatureRenderer<?> || entity instanceof com.codex.blacklight.entity.BlacklightHunter)
                && type.format()==DefaultVertexFormat.NEW_ENTITY && type.mode()==VertexFormat.Mode.QUADS
                && !AdaptiveRagdoll.hasActiveFrame() && !InfectedMorphology.hasActiveContext();
        var previous=hierarchy;
        var previousTarget=modelTarget;
        try (var page=nativeModel&&getRenderLayers().isEmpty()?ShaderQuads.beginEntity(type,out):null) {
            modelTarget=nativeModel?out:null;
            hierarchy=page;
            super.actuallyRender(stack,entity,model,type,buffers,out,reRender,partial,light,overlay,red,green,blue,alpha);
        } finally {
            hierarchy=previous;
            modelTarget=previousTarget;
        }
    }

    @Override public void renderCubesOfBone(PoseStack stack,GeoBone bone,VertexConsumer out,int light,int overlay,float red,float green,float blue,float alpha){
        // Match GeckoLib's own visibility gate even for cached geometry.
        if(bone.isHidden())return;
        String name=bone.getName();
        if((name.regionMatches(true,name.length()-7,"forearm",0,7)
                ||name.regionMatches(true,name.length()-4,"hand",0,4)
                ||name.regionMatches(true,name.length()-4,"claw",0,4))
                &&!com.codex.blacklight.client.ShaderPackCompat.shadowPass()
                &&getAnimatable() instanceof net.minecraft.world.entity.Mob mob
                &&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob))
            InfectedLimbTrails.capture(mob,name.toLowerCase(java.util.Locale.ROOT).hashCode(),stack.last(),new net.minecraft.world.phys.Vec3(0,-.18,0));
        if(out instanceof ConsumeAnatomy.Consumer consumer){
            int id=-1;for(GeoBone b=bone;b!=null&&id<0;b=b.getParent())id=ConsumeAnatomy.named(b.getName(),-1);
            consumer.anatomy(Math.max(0,id));
        }
        if(modelTarget!=null&&out==modelTarget&&alpha==1F&&!bone.getCubes().isEmpty()){
            boolean grouped=hierarchy!=null&&ShaderQuads.writing(out);
            try(var page=grouped||out instanceof CrowdStream?null:ShaderQuads.beginModel(out)){
                var mesh=rigid.get(bone);
                if(mesh==null){
                    if(rigid.size()>=64)rigid.clear();
                    mesh=PREPARED.get(bone);
                    if(mesh==null)mesh=RigidGeoParts.bake(bone,null);
                    rigid.put(bone,mesh);
                }
                // The original distant culling rules are specific to solid
                // mutants. Keep both sides on hives, hunters and encounter mobs.
                var actor=getAnimatable();
                boolean mutant=actor instanceof com.codex.blacklight.entity.BlacklightMutant;
                boolean cull=mutant&&BattleFrames.shaderView()&&CrowdDetail.distant(out,stack.last().pose());
                boolean sun=mutant&&!cull&&BattleFrames.trimShadow(actor)
                        &&CrowdDetail.sunlight(stack.last().pose(),com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
                if(mesh.draw(stack.last(),out,light,overlay,red,green,blue,false,cull,sun))return;
            }
        }
        if (hierarchy!=null) ShaderQuads.beforeVanilla(out);
        super.renderCubesOfBone(stack,bone,out,light,overlay,red,green,blue,alpha);
    }
}
