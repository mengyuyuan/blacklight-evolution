package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.HiveVariantModel;
import com.codex.blacklight.entity.HiveVariant;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

public final class HiveVariantRenderer<T extends HiveVariant> extends MobRenderer<T,HiveVariantModel<T>> {
    private final ResourceLocation skin;
    public HiveVariantRenderer(EntityRendererProvider.Context context, HiveVariantModel.Shape shape, String id) {
        super(context,new HiveVariantModel<>(shape),shape==HiveVariantModel.Shape.LURKER?.48F:.65F);
        skin=ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/"+id+".png");
    }
    @Override public ResourceLocation getTextureLocation(T entity) { return skin; }
}
