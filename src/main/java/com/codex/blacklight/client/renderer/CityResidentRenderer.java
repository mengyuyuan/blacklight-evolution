package com.codex.blacklight.client.renderer;

import com.codex.blacklight.city.CityResident;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public final class CityResidentRenderer extends MobRenderer<CityResident,PlayerModel<CityResident>> {
    private static final ResourceLocation[] SKINS=java.util.stream.Stream.of("efe","kai","sunny","steve","ari","makena")
            .map(name->ResourceLocation.withDefaultNamespace("textures/entity/player/wide/"+name+".png")).toArray(ResourceLocation[]::new);
    public CityResidentRenderer(EntityRendererProvider.Context context) {
        super(context,new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER),false),.4F);
        addLayer(new net.minecraft.client.renderer.entity.layers.ItemInHandLayer<>(this,context.getItemInHandRenderer()));
    }
    @Override public ResourceLocation getTextureLocation(CityResident resident) {
        return SKINS[Math.floorMod(resident.getUUID().hashCode(),SKINS.length)];
    }
}
