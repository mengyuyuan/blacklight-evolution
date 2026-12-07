package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.AdaptiveRagdoll;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.*;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.util.RenderUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Captures the real animated Gecko bone without changing its controller or shared model. */
@Mixin(value=GeoEntityRenderer.class,remap=false)
public abstract class GeoRagdollMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method="actuallyRender(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/Entity;Lsoftware/bernie/geckolib/cache/object/BakedGeoModel;Lnet/minecraft/client/renderer/RenderType;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZFIIFFFF)V",
            at=@At("HEAD"),require=0)
    private void blacklight$consumePose(PoseStack stack,net.minecraft.world.entity.Entity animatable,
            software.bernie.geckolib.cache.object.BakedGeoModel bakedModel,net.minecraft.client.renderer.RenderType renderType,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,VertexConsumer buffer,boolean isReRender,
            float partialTick,int packedLight,int packedOverlay,float red,float green,float blue,float alpha,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(isReRender||com.codex.blacklight.client.ShaderPackCompat.shadowPass()||!(animatable instanceof net.minecraft.world.entity.LivingEntity living))return;
        if((Object)this instanceof com.codex.blacklight.client.renderer.AnatomicalGeoRenderer<?>
                ||living instanceof com.codex.blacklight.entity.BlacklightHunter
                ||living instanceof com.codex.blacklight.entity.BlacklightInfectedHost)return;
        var model=((GeoEntityRenderer<?>)(Object)this).getGeoModel();
        if(model!=null)com.codex.blacklight.client.animation.NativeGeckoConsume.apply(model,living,partialTick);
    }
    @WrapOperation(method="renderRecursively(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/Entity;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lnet/minecraft/client/renderer/RenderType;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZFIIFFFF)V",
            at=@At(value="INVOKE",target="Lsoftware/bernie/geckolib/renderer/GeoEntityRenderer;renderCubesOfBone(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"),
            require=0)
    private void blacklight$bone(GeoEntityRenderer<?> renderer,PoseStack stack,GeoBone bone,VertexConsumer out,int light,int overlay,float red,float green,float blue,float alpha,Operation<Void> original){
        if(!AdaptiveRagdoll.hasActiveFrame()){original.call(renderer,stack,bone,out,light,overlay,red,green,blue,alpha);return;}
        stack.pushPose();
        try{RenderUtils.translateToPivotPoint(stack,bone);AdaptiveRagdoll.bone(bone,bone.getParent(),stack.last().pose(),bone.getName());}
        finally{stack.popPose();}
        try{original.call(renderer,stack,bone,out,light,overlay,red,green,blue,alpha);}
        finally{AdaptiveRagdoll.clearPart();}
    }
}
