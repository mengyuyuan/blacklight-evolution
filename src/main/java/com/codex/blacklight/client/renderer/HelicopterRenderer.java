package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.HelicopterModel;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

public final class HelicopterRenderer extends EntityRenderer<BlackwatchHelicopter> {
    private final HelicopterModel model=new HelicopterModel();
    public HelicopterRenderer(EntityRendererProvider.Context context){super(context);shadowRadius=3.6F*com.codex.blacklight.military.vehicle.VehicleDisplayScale.HELICOPTER;}
    @Override public ResourceLocation getTextureLocation(BlackwatchHelicopter entity){return ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/blackwatch_helicopter.png");}
    @Override public void render(BlackwatchHelicopter entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        float s=com.codex.blacklight.military.vehicle.VehicleDisplayScale.HELICOPTER;
        pose.pushPose();pose.mulPose(Axis.YP.rotationDegrees(yaw));pose.mulPose(Axis.ZP.rotationDegrees(entity.bank()));pose.scale(s,s,s);
        var mc=net.minecraft.client.Minecraft.getInstance();
        boolean localFirstPerson=mc.options.getCameraType().isFirstPerson()
                &&mc.player!=null&&mc.getCameraEntity()==mc.player
                &&mc.player.getVehicle()==entity
                &&!entity.pilot().hijack().actor(mc.player.getUUID());
        model.pose(entity,partial);
        model.openCockpitGlass(localFirstPerson);
        model.render(pose,buffers.getBuffer(RenderType.entityCutout(getTextureLocation(entity))),light,OverlayTexture.NO_OVERLAY,entity.dents());
        pose.popPose();ropes(entity,partial,pose,buffers);super.render(entity,yaw,partial,pose,buffers,light);
    }
    @Override public boolean shouldRender(BlackwatchHelicopter entity,net.minecraft.client.renderer.culling.Frustum frustum,double x,double y,double z){
        return super.shouldRender(entity,frustum,x,y,z)||entity.deploymentData().getIntArray("Troops").length>0&&frustum.isVisible(entity.getBoundingBox().expandTowards(0,-20,0));
    }
    private static void ropes(BlackwatchHelicopter craft,float partial,PoseStack pose,MultiBufferSource buffers){
        int[] ids=craft.deploymentData().getIntArray("Troops"),sides=craft.deploymentData().getIntArray("Sides");
        var origin=craft.getPosition(partial);var lines=buffers.getBuffer(RenderType.lines());
        for(int i=0;i<Math.min(ids.length,sides.length);i++){
            var troop=craft.level().getEntity(ids[i]);if(!(troop instanceof com.codex.blacklight.entity.MilitarySoldier)||!troop.isAlive())continue;
            float yaw=net.minecraft.util.Mth.rotLerp(partial,craft.yRotO,craft.getYRot());
            // Keep rope horizontal X/Z aligned straight over HelicopterRappel.anchor (side*3.6, -0.5) while top height matches scaled cabin gantry!
            float s=com.codex.blacklight.military.vehicle.VehicleDisplayScale.HELICOPTER;
            var from=new net.minecraft.world.phys.Vec3(sides[i]*3.6,1.7*s,-.5).yRot((float)Math.toRadians(yaw));
            var to=troop.getPosition(partial).add(0,1.55,0).subtract(origin);var normal=to.subtract(from).normalize();
            lines.addVertex(pose.last(),(float)from.x,(float)from.y,(float)from.z).setColor(75,71,56,255).setNormal(pose.last(),(float)normal.x,(float)normal.y,(float)normal.z);
            lines.addVertex(pose.last(),(float)to.x,(float)to.y,(float)to.z).setColor(75,71,56,255).setNormal(pose.last(),(float)normal.x,(float)normal.y,(float)normal.z);
        }
    }
}
