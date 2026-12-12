package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.animation.ConsumeVictimPose;
import com.codex.blacklight.client.renderer.BioBombReaction;
import com.codex.blacklight.client.renderer.LivingRenderScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Apply only after vanilla has set the species pose; restore shared model parts after rendering. */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingConsumePoseMixin {
    @Shadow protected EntityModel<?> model;
    @Inject(method="getOverlayCoords",at=@At("HEAD"),cancellable=true)
    private static void blacklight$corpseOverlay(LivingEntity entity,float white,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> ci){
        if(com.codex.blacklight.client.animation.RagdollDrive.showingConsumeWound(entity)){
            ci.setReturnValue(net.minecraft.client.renderer.texture.OverlayTexture.pack(white,false));
            return;
        }
        if(entity.isDeadOrDying()&&(com.codex.blacklight.client.animation.ImpactRagdoll.active(entity)||com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(entity)))
            ci.setReturnValue(net.minecraft.client.renderer.texture.OverlayTexture.pack(white,com.codex.blacklight.client.animation.RagdollDrive.hurtFlash(entity)));
    }
    @Inject(method="setupRotations",at=@At("HEAD"),cancellable=true)
    private void blacklight$physicalRoot(LivingEntity entity,PoseStack stack,float bob,float bodyYaw,float partial,CallbackInfo ci){
        com.codex.blacklight.client.renderer.QuillOrganRenderer.contractHost(entity,stack,partial);
        float pressure=com.codex.blacklight.combat.PlayerGazeField.squeeze(entity,partial);
        if(pressure>0){
            stack.translate(0,entity.getBbHeight()*.12F*pressure,0);
            stack.scale(1-.19F*pressure,1-.27F*pressure,1-.16F*pressure);
        }
        if(com.codex.blacklight.client.animation.ImpactRagdoll.active(entity)||com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(entity)){
            stack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-bodyYaw));ci.cancel();
        }
    }
    @WrapMethod(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void blacklight$scope(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffer,int light,Operation<Void> original) {
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass()) {
            original.call(entity, yaw, partial, stack, buffer, light);
            return;
        }
        com.codex.blacklight.client.renderer.AdaptiveRagdoll.bindModel(entity,model);
        boolean hasTissue = entity instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                || (entity instanceof net.minecraft.world.entity.Mob m && com.codex.blacklight.infection.NativeInfection.active(m));
        try (var actor = com.codex.blacklight.client.renderer.NativeRenderScope.enter(entity);
             var severed = com.codex.blacklight.client.renderer.DismemberVisuals.scope(entity);
             var scope = LivingRenderScope.begin(stack);
             var tissue = hasTissue ? com.codex.blacklight.client.renderer.NativeInfectionVisuals.begin(entity,model,
                     ()->((LivingEntityRenderer)(Object)this).getTextureLocation(entity),stack,partial) : null) {
            try { original.call(entity,yaw,partial,stack,tissue==null?buffer:com.codex.blacklight.client.renderer.NativeInfectionVisuals.buffers(buffer),light); }
            finally { BioBombReaction.restore(model); ConsumeVictimPose.restore(model); }
        }
    }
    @Inject(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",shift=At.Shift.AFTER))
    private void blacklight$victim(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffer,int light,CallbackInfo ci) {
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass()) return;
        ConsumeVictimPose.vanilla(model,entity,partial);
        BioBombReaction.apply(model,entity,partial);
        com.codex.blacklight.client.renderer.DismemberVisuals.pose(model,entity,partial);
    }
    @Inject(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void blacklight$citadelCapture(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffer,int light,CallbackInfo ci) {
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass()) return;
        com.codex.blacklight.client.renderer.CitadelNativeGeometry.capture(entity,model,stack,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
    }
    @Inject(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",at=@At("RETURN"))
    private void blacklight$restore(LivingEntity entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffer,int light,CallbackInfo ci) {
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass()) return;
        if (com.codex.blacklight.client.renderer.InfectedMorphology.hasActiveContext())
            com.codex.blacklight.client.renderer.InfectedMorphology.flush(entity,buffer);
        BioBombReaction.restore(model); ConsumeVictimPose.restore(model);
    }
}
