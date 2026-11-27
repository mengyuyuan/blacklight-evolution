package com.codex.blacklight.client.renderer;

import com.codex.blacklight.city.CityResident;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public final class CityResidentRenderer extends MobRenderer<CityResident,PlayerModel<CityResident>> {
    private static final ResourceLocation[] SKINS=java.util.stream.Stream.of("efe","kai","sunny","steve","ari","makena")
            .map(name->ResourceLocation.withDefaultNamespace("textures/entity/player/wide/"+name+".png")).toArray(ResourceLocation[]::new);
    public CityResidentRenderer(EntityRendererProvider.Context context) {
        super(context,new ResidentModel(context.bakeLayer(ModelLayers.PLAYER)),.4F);
        addLayer(new net.minecraft.client.renderer.entity.layers.ItemInHandLayer<>(this,context.getItemInHandRenderer()));
    }
    @Override public ResourceLocation getTextureLocation(CityResident resident) {
        return SKINS[Math.floorMod(resident.getUUID().hashCode(),SKINS.length)];
    }
    private static final class ResidentModel extends PlayerModel<CityResident> {
        ResidentModel(ModelPart root) { super(root, false); }
        @Override public void setupAnim(CityResident entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
            super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
            if (entity.isPanicked()) {
                float flail = Mth.sin(ageInTicks * 0.65F + entity.getId()) * 0.28F;
                this.rightArm.xRot = -2.25F + flail;
                this.leftArm.xRot = -2.25F - flail;
                this.rightArm.zRot = 0.28F;
                this.leftArm.zRot = -0.28F;
                this.rightSleeve.copyFrom(this.rightArm);
                this.leftSleeve.copyFrom(this.leftArm);
            }
        }
    }
}
