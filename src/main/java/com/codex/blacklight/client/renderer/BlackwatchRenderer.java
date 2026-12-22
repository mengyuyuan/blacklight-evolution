package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BlackwatchModel;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;

/** Separate faction textures; no colour multiplier or permanently attached held-item layer. */
public final class BlackwatchRenderer extends MobRenderer<MilitarySoldier,BlackwatchModel> {
    private final ResourceLocation texture;
    private static ResourceLocation texture(String path) { return ResourceLocation.fromNamespaceAndPath("blacklight",path); }
    public BlackwatchRenderer(EntityRendererProvider.Context context,boolean heavy) { this(context,heavy,false); }
    public BlackwatchRenderer(EntityRendererProvider.Context context,boolean heavy,boolean military) {
        super(context,new BlackwatchModel(BlackwatchModel.layer(heavy,military).bakeRoot(),military),.5F);
        texture=texture("textures/entity/"+(military?"military":"blackwatch")+"_soldier_layered.png");
    }
    @Override public boolean shouldRender(MilitarySoldier actor,net.minecraft.client.renderer.culling.Frustum frustum,double x,double y,double z){
        return super.shouldRender(actor,frustum,x,y,z)&&!CrowdOcclusion.hidden(actor,x,y,z,2);
    }
    @Override public void render(MilitarySoldier actor,float yaw,float partial,com.mojang.blaze3d.vertex.PoseStack pose,
                                 net.minecraft.client.renderer.MultiBufferSource source,int light){
        var b=com.codex.blacklight.client.vehicle.BoardingPose.action(actor);
        if(b!=null&&b.absorbs()&&b.driver(actor.getUUID())){
            float t=b.time(actor.level().getGameTime(),partial);
            if(b.tank()||t>=b.extract())return;
        }
        super.render(actor,yaw,partial,pose,BattleFrames.actor(source,texture),light);
    }
    @Override public ResourceLocation getTextureLocation(MilitarySoldier entity) { return texture; }
}
