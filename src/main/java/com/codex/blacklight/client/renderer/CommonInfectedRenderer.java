package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.client.model.CommonInfectedModel;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;

/** Independent civilian appearance; old common_infected saves use it without replacing their entities. */
public final class CommonInfectedRenderer extends HumanoidMobRenderer<BlacklightCommonInfected,CommonInfectedModel> {
    private static final ResourceLocation[] TEXTURES=java.util.stream.IntStream.range(0,4)
            .mapToObj(i->ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/infected_civilian_"+i+".png")).toArray(ResourceLocation[]::new);
    static ResourceLocation skin(int appearance){return TEXTURES[appearance];}
    public CommonInfectedRenderer(EntityRendererProvider.Context context) {
        super(context,new CommonInfectedModel(CommonInfectedModel.layer().bakeRoot()),.45F);
    }
    @Override public ResourceLocation getTextureLocation(BlacklightCommonInfected entity) {
        return TEXTURES[entity.appearance()];
    }
    @Override public boolean shouldRender(BlacklightCommonInfected actor,net.minecraft.client.renderer.culling.Frustum frustum,double x,double y,double z){
        return super.shouldRender(actor,frustum,x,y,z)&&!CrowdOcclusion.hidden(actor,x,y,z,1.5);
    }
    @Override public void render(BlacklightCommonInfected e,float yaw,float partial,com.mojang.blaze3d.vertex.PoseStack pose,net.minecraft.client.renderer.MultiBufferSource buffers,int light){
        super.render(e,yaw,partial,pose,BattleFrames.actor(buffers,getTextureLocation(e)),light);
        if(e.attackStarted()<0)return;
        pose.pushPose();
        try{
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-net.minecraft.util.Mth.rotLerp(partial,e.yBodyRotO,e.yBodyRot)));pose.scale(-1,-1,1);pose.translate(0,-1.501,0);
            if(e.attackHand()==com.codex.blacklight.infection.CommonInfectedLeap.HAND){
                // Use the same rendered right wrist as the server contact, not the old left-hand fallback.
                model.rightArm.translateAndRotate(pose);model.rightArm.getChild("forearm").translateAndRotate(pose);
                InfectedLimbTrails.capture(e,e.attackHand(),pose.last(),new net.minecraft.world.phys.Vec3(-1/16D,6/16D,0));
            }else{
                model.translateToHand(e.attackHand()==0?net.minecraft.world.entity.HumanoidArm.RIGHT:net.minecraft.world.entity.HumanoidArm.LEFT,pose);
                InfectedLimbTrails.capture(e,e.attackHand(),pose.last(),new net.minecraft.world.phys.Vec3(0,.625,0));
            }
        }finally{pose.popPose();}
    }
}
