package com.codex.blacklight.client.renderer.layer;

import com.codex.blacklight.client.model.BlacklightPlayerModel;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;

public final class JacketLayer extends RenderLayer<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>> {
    public static final ResourceLocation FABRIC=ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/jacket_weave.png");
    public static final ResourceLocation DRAGON=FABRIC.withPath("textures/entity/twin_dragon.png");
    public JacketLayer(RenderLayerParent<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>> owner){super(owner);}
    @Override public void render(PoseStack stack,MultiBufferSource buffers,int light,AbstractClientPlayer player,
                                float swing,float amount,float partial,float age,float yaw,float pitch){
        if(!(getParentModel() instanceof BlacklightPlayerModel model))return;
        com.codex.blacklight.client.tuning.MercerAppearance.noteNativePreview(player);
        if(!model.hasClothing(player))return;
        model.renderJacket(player,stack,buffers,light);
    }
}
