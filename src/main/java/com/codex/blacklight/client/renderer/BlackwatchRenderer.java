package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BlackwatchModel;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;

/** Separate faction textures; no colour multiplier or permanently attached held-item layer. */
public final class BlackwatchRenderer extends MobRenderer<MilitarySoldier,BlackwatchModel> {
    private final ResourceLocation texture;
    private final PilotCanopy canopy=new PilotCanopy();
    private static final ResourceLocation SECOND=texture("textures/entity/blackwatch_soldier_issue2.png");
    private static final ResourceLocation[] CIVIC={null,texture("textures/entity/civic_police.png"),texture("textures/entity/civic_constabulary.png"),texture("textures/entity/civic_militia.png")};
    private static ResourceLocation texture(String path) { return ResourceLocation.fromNamespaceAndPath("blacklight",path); }
    public BlackwatchRenderer(EntityRendererProvider.Context context,boolean heavy) { this(context,heavy,false); }
    public BlackwatchRenderer(EntityRendererProvider.Context context,boolean heavy,boolean military) {
        super(context,new BlackwatchModel(BlackwatchModel.layer(heavy,military).bakeRoot(),military),.5F);
        texture=texture("textures/entity/"+(military?"military":"blackwatch")+"_soldier_layered.png");
    }
    @Override public ResourceLocation getTextureLocation(MilitarySoldier entity) { if(entity.civicUniform()>0)return CIVIC[entity.civicUniform()];return entity instanceof com.codex.blacklight.entity.BlackwatchSoldier bw&&bw.uniform()==2?SECOND:texture; }
    @Override public void render(MilitarySoldier soldier,float yaw,float partial,com.mojang.blaze3d.vertex.PoseStack pose,net.minecraft.client.renderer.MultiBufferSource buffers,int light){
        super.render(soldier,yaw,partial,pose,buffers,light);
        if(soldier.underCanopy()&&!soldier.isInvisible())canopy.render(pose,buffers,light);
    }
}
