package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Round ribbed fabric, with the lowest riser ends attached to the rider's shoulders. */
final class PilotCanopy {
    private static final ResourceLocation WHITE=ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private final ModelPart fabric,lines;
    PilotCanopy(){
        var cloth=new MeshDefinition();var cord=new MeshDefinition();
        for(int i=0;i<16;i++){
            float a=(float)(2*Math.PI*i/16);
            var rib=cloth.getRoot().addOrReplaceChild("rib"+i,CubeListBuilder.create(),PartPose.rotation(0,a,0));
            rib.addOrReplaceChild("panel",CubeListBuilder.create().addBox(-5,0,0,10,1,16),PartPose.offsetAndRotation(0,67,12,.43f,0,0));
            rib.addOrReplaceChild("edge",CubeListBuilder.create().addBox(-5.4f,0,0,10.8f,1,8),PartPose.offsetAndRotation(0,60.5f,26,.96f,0,0));
            var thread=cord.getRoot().addOrReplaceChild("cord"+i,CubeListBuilder.create(),PartPose.rotation(0,a,0));
            thread.addOrReplaceChild("riser",CubeListBuilder.create().addBox(-.3f,0,-.3f,.6f,39,.6f),PartPose.offsetAndRotation(0,23,3,.77f,0,0));
        }
        cloth.getRoot().addOrReplaceChild("crown",CubeListBuilder.create().addBox(-12,66,-12,24,2,24),PartPose.ZERO);
        fabric=LayerDefinition.create(cloth,64,64).bakeRoot();lines=LayerDefinition.create(cord,64,64).bakeRoot();
    }
    void render(PoseStack pose,MultiBufferSource buffers,int light){
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        fabric.render(pose,out,light,OverlayTexture.NO_OVERLAY,0xffb8bd98);
        lines.render(pose,out,light,OverlayTexture.NO_OVERLAY,0xff685e49);
    }
}
