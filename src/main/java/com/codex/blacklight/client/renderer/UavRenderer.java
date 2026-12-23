package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BlacklightCreatureModel;
import com.codex.blacklight.entity.MilitaryUav;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import software.bernie.geckolib.cache.texture.AutoGlowingTexture;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.cache.object.GeoBone;
import java.util.IdentityHashMap;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/** Single source-referenced ducted rotor and a bone-selected, emissive recognition lamp. */
public final class UavRenderer extends AnatomicalGeoRenderer<MilitaryUav> {
    private static final ResourceLocation DRONE=ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/recon_uav_mc.png");
    private static RigidGeoParts.Mask preparedMask;

    /** Resolve the same GeckoLib layer used by the live renderer after a pack reload.
     * The bit set is independent of the baked bones. No model, image or GPU handle is held here. */
    static void prepare(ResourceManager resources){
        lampPending=false;
        preparedMask=null;
        if(resources.getResource(DRONE).isEmpty())return;
        try{
            net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(DRONE);
            preparedMask=RigidGeoParts.mask(DRONE);
            lampPending=true;
        }catch(RuntimeException|LinkageError failure){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("UAV lamp preload unavailable",failure);
        }
    }

    private static boolean lampPending;
    static void finishReload(){
        if(!lampPending)return;
        // GeckoLib synchronously submits a texture lookup. Calling it inside a
        // reload task waits for the very task we are running. Use a normal frame.
        lampPending=false;
        try{AutoGlowingTexture.getRenderType(DRONE);}
        catch(RuntimeException|LinkageError failure){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("UAV lamp preparation unavailable",failure);
        }
    }

    public UavRenderer(EntityRendererProvider.Context context){
        super(context,new BlacklightCreatureModel<>(MilitaryUav::asset));shadowRadius=.9F;
        addRenderLayer(new AutoGlowingGeoLayer<>(this){
            @Override public void render(PoseStack pose,MilitaryUav drone,software.bernie.geckolib.cache.object.BakedGeoModel model,
                    net.minecraft.client.renderer.RenderType type,MultiBufferSource buffers,VertexConsumer out,
                    float partial,int light,int overlay){
                // The base geometry already casts the shadow, including its lamp.
                if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
                boolean previous=glow;
                glow=true;
                try{super.render(pose,drone,model,type,buffers,out,partial,light,overlay);}
                finally{glow=previous;}
            }
        });
    }

    private boolean glow;
    // The renderer and baked bones are recreated together on a resource reload.
    private final IdentityHashMap<GeoBone,RigidGeoParts> parts=new IdentityHashMap<>();
    private RigidGeoParts.Mask mask;

    @Override public void render(MilitaryUav actor,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        super.render(actor,yaw,partial,pose,BattleFrames.actor(buffers,getTextureLocation(actor)),light);
    }

    @Override public void renderCubesOfBone(PoseStack pose,GeoBone bone,VertexConsumer out,int light,int overlay,
                                            int color){
        boolean distant=(color>>>24)==255&&!glow&&CrowdDetail.distant(out,pose.last().pose());
        if((color>>>24)==255&&out instanceof BufferBuilder&&(distant||ShaderQuads.supportedPass()||ShaderQuads.plain(out))){
            if(mask==null){
                var texture=getTextureLocation(getAnimatable());
                mask=preparedMask!=null&&DRONE.equals(texture)?preparedMask:RigidGeoParts.mask(texture);
            }
            var mesh=parts.get(bone);
            if(mesh==null){
                if(parts.size()>=64)parts.clear();
                mesh=RigidGeoParts.bake(bone,mask);
                parts.put(bone,mesh);
            }
            try(var page=ShaderQuads.begin(out)){
                if((page!=null||distant||ShaderQuads.plain(out))&&mesh.draw(pose.last(),out,light,overlay,(color>>>16&255)/255F,(color>>>8&255)/255F,(color&255)/255F,glow,distant))return;
            }
        }
        super.renderCubesOfBone(pose,bone,out,light,overlay,color);
    }
}
