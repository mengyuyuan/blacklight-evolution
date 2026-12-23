package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.BiomassCoatBuffers;
import com.codex.blacklight.client.renderer.AdaptiveRagdoll;
import com.codex.blacklight.power.BiomassState;
import com.codex.blacklight.power.BiomassSystem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.codex.blacklight.client.ClientCarryPlacement;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.registry.ModAttachments;

/** Includes custom/Gecko renderers which never fire RenderLivingEvent. */
@Mixin(EntityRenderDispatcher.class)
public abstract class BiomassEntityRenderMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method="shouldRender",at=@At("HEAD"),cancellable=true)
    private void blacklight$mobShadowRange(Entity entity,net.minecraft.client.renderer.culling.Frustum frustum,
                                          double x,double y,double z,
                                          org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result) {
        if(com.codex.blacklight.client.ShaderMobShadows.skip(entity,x,y,z))result.setReturnValue(false);
    }

    /** The detached Hunter leaves a body. Whole-body receivers instead
     * gather into the grip, so shrink only their vanilla ground shadow. */
    @ModifyVariable(method="renderShadow", at=@At("HEAD"), argsOnly=true, ordinal=2, require=0)
    private static float blacklight$consumeShadow(float radius, PoseStack pose, MultiBufferSource buffers,
            Entity entity, float opacity, float partial, net.minecraft.world.level.LevelReader level, float originalRadius) {
        if (!ClientCarryPlacement.hasActiveConsume() || !(entity instanceof LivingEntity mob)
                || mob instanceof BlacklightHunter) return radius;
        var scene = ModAttachments.peekData(mob, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        if (scene.stage() != ConsumeVisual.HUNTER_CONSUME) return radius;
        float t = HunterConsume.returnFraction(HunterConsume.seconds(scene, mob.level().getGameTime(), partial));
        return radius * Math.max(.01F, 1 - t*t*(3 - 2*t));
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="render",at=@At("HEAD"),cancellable=true)
    private void blacklight$hideFirstPersonMorphDispatcher(Entity entity,double x,double y,double z,
            float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(entity instanceof net.minecraft.world.entity.Mob && com.codex.blacklight.client.ClientMorphState.shouldHideInFirstPerson(entity)){
            ci.cancel();
        }
    }
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="render",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/renderer/entity/EntityRenderer;getRenderOffset(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/world/phys/Vec3;"))
    private net.minecraft.world.phys.Vec3 blacklight$carryOffset(net.minecraft.world.phys.Vec3 original,Entity entity,
            double x,double y,double z,float yaw,float partial){
        if(!(entity instanceof net.minecraft.world.entity.player.Player p))return original;
        var paired=com.codex.blacklight.combat.GoddessEncounter.paired(p);
        if(paired!=null){
            // Match the exact interpolation used by LevelRenderer.renderEntity, also for spectators and shader passes.
            var anchor=new net.minecraft.world.phys.Vec3(p.xOld,p.yOld,p.zOld).lerp(p.position(),partial);
            return p.getPosition(partial).add(paired.goddess.drawnActorOffset(p,partial)).subtract(anchor);
        }
        return original.add(com.codex.blacklight.client.animation.GoddessPressurePose.carryOffset(p,partial));
    }
    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void blacklight$coat(EntityRenderer<?> renderer,Entity entity,float yaw,float partial,
                                PoseStack stack,MultiBufferSource buffers,int light,Operation<Void> original){
        if(entity instanceof LivingEntity living && com.codex.blacklight.entity.QuillOrgan.consumedRemains(living))return;
        if(entity instanceof net.minecraft.world.entity.Mob && com.codex.blacklight.client.ClientMorphState.shouldHideInFirstPerson(entity))return;
        if (!(entity instanceof LivingEntity)) {
            try (var response = com.codex.blacklight.client.vehicle.HullKinetics.begin(entity, partial, stack, buffers)) {
                if (response != null) {
                    original.call(renderer, entity, yaw, partial, stack, response.buffers(), light);
                    return;
                }
            }
        }
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass()){
            if(entity instanceof net.minecraft.world.entity.Mob mob&&!(mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost)
                    &&com.codex.blacklight.infection.NativeInfection.active(mob)){
                float s=com.codex.blacklight.infection.NativeInfection.bodyScale(mob);
                if(s>1.001F){
                    stack.pushPose();
                    try{stack.scale(s,s,s);original.call(renderer,entity,yaw,partial,stack,buffers,light);}
                    finally{stack.popPose();}
                    return;
                }
            }
            original.call(renderer,entity,yaw,partial,stack,buffers,light);
            return;
        }
        boolean infectedHostOrNative = entity instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                || (entity instanceof net.minecraft.world.entity.Mob m && com.codex.blacklight.infection.NativeInfection.active(m));
        if(infectedHostOrNative){
            com.codex.blacklight.client.renderer.NativeInfectionVisuals.vascular(entity,stack,buffers,partial,light);
            com.codex.blacklight.client.renderer.NativeInfectionVisuals.combat(entity,stack,buffers,partial,light);
        }
        try(var renderScope=com.codex.blacklight.client.renderer.NativeRenderScope.enter(entity);
            var breath=infectedHostOrNative?com.codex.blacklight.client.renderer.NativeInfectionVisuals.breath(entity,stack,partial):null;
            var scene=infectedHostOrNative?com.codex.blacklight.client.renderer.NativeInfectionVisuals.competition(entity,stack,buffers,partial,light):null;
            var far=infectedHostOrNative?com.codex.blacklight.client.renderer.CrowdSkin.nativeMob(entity,renderer,stack,buffers):null;
            var tissue=infectedHostOrNative&&far==null?com.codex.blacklight.client.renderer.NativeInfectionVisuals.beginCustom(entity,renderer,stack,partial):null){
            var base=far!=null?far:scene==null?buffers:scene.buffers();
            var source=tissue==null?base:com.codex.blacklight.client.renderer.NativeInfectionVisuals.buffers(base);
            var owner=entity instanceof LivingEntity?BiomassSystem.claimant(entity):null;
            var extracting=entity instanceof LivingEntity living?com.codex.blacklight.entity.QuillOrgan.extracting(living):null;
            if(owner==null && extracting!=null){
                var mob=(LivingEntity)entity;
                var flow=new BiomassCoatBuffers(mob,stack,source,extracting,partial);
                try(var physics=AdaptiveRagdoll.begin(entity,stack,flow,partial)){
                    var output=physics==null?flow:physics.buffers();
                    original.call(renderer,entity,yaw,partial,stack,output,light);
                    if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush(mob,output);
                    if(physics!=null)physics.finish();
                }
                flow.finish();
                AdaptiveRagdoll.drawQuillTethers(mob,stack,source,light,partial);
                return;
            }
            boolean customConsumeMob=owner==null && entity instanceof LivingEntity
                    && !(renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?>)
                    && !(renderer instanceof com.codex.blacklight.client.renderer.AnatomicalGeoRenderer<?>)
                    && !(renderer instanceof com.codex.blacklight.client.renderer.InfectedHostRenderer)
                    && !(renderer instanceof com.codex.blacklight.client.renderer.SupremeHunterRenderer)
                    && !(renderer.getClass().getName().equals("com.codex.blacklight.client.renderer.EvolvedBodyRenderer"));
            if(customConsumeMob){
                var mob=(LivingEntity)entity;
                var cv=com.codex.blacklight.registry.ModAttachments.peekData(mob,com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);
                if(cv.stage()==com.codex.blacklight.combat.ConsumeVisual.MOUNT_CONSUME
                        ||cv.stage()==com.codex.blacklight.combat.ConsumeVisual.HUNTER_CONSUME){
                    stack.pushPose();
                    try{
                        com.codex.blacklight.client.animation.ConsumeVictimPose.body(mob,stack,partial);
                        var sink = cv.stage() == com.codex.blacklight.combat.ConsumeVisual.HUNTER_CONSUME
                                ? com.codex.blacklight.client.renderer.ConsumeAbsorptionFx.destination(mob, partial,
                                    com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob, partial))
                                : net.minecraft.world.phys.Vec3.ZERO;
                        var skin=new com.codex.blacklight.client.renderer.ConsumeFracture(mob,partial,stack,source,sink);
                        original.call(renderer,entity,yaw,partial,stack,skin,light);
                        if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush(mob,skin);
                        skin.finishMountedSurface();
                    }finally{stack.popPose();}
                    return;
                }
                if(cv.active()&&!AdaptiveRagdoll.active(mob)){
                    stack.pushPose();
                    try{
                        com.codex.blacklight.client.animation.ConsumeVictimPose.body(mob,stack,partial);
                        if(cv.consuming()&&com.codex.blacklight.client.renderer.ConsumeFracture.visible(mob,partial)){
                            var to=com.codex.blacklight.client.renderer.ConsumeAbsorptionFx.destination(mob,partial,
                                    com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob,partial));
                            var skin=new com.codex.blacklight.client.renderer.ConsumeFracture(mob,partial,stack,source,to);
                            original.call(renderer,entity,yaw,partial,stack,skin,light);
                            if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush(mob,skin);
                            skin.finish();
                        }else{
                            original.call(renderer,entity,yaw,partial,stack,source,light);
                            if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush(mob,source);
                        }
                    }finally{stack.popPose();}
                    return;
                }
            }
            if(owner==null){
                float[] morphCoat = entity instanceof net.minecraft.world.entity.Mob
                        ? com.codex.blacklight.client.ClientMorphState.morphCoatParams(entity, partial) : null;
                if(morphCoat != null && morphCoat[0] > 0.005F){
                    var mob=(LivingEntity)entity;
                    var coat=new BiomassCoatBuffers(mob,stack,source,morphCoat[0],morphCoat[1],entity.tickCount+partial);
                    original.call(renderer,entity,yaw,partial,stack,coat,light);
                    if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush(mob,coat);
                    coat.finish();
                    return;
                }
                var receiver=com.codex.blacklight.client.renderer.ChestConsumeReceiver.begin(entity,stack,source,partial);
                var skin=receiver==null?source:receiver;
                try(var physics=com.codex.blacklight.client.renderer.AdaptiveRagdoll.begin(entity,stack,skin,partial)){
                    var output=physics==null?skin:physics.buffers();
                    original.call(renderer,entity,yaw,partial,stack,output,light);
                    if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush((LivingEntity)entity,output);
                    if(physics!=null)physics.finish();
                }
                if(receiver!=null)receiver.finish();
                return;
            }
                float progress=BiomassSystem.state(owner).progress(entity.level().getGameTime()+partial,com.codex.blacklight.power.ConsumeProgression.absorbTicks(owner));
                var coat=new BiomassCoatBuffers((LivingEntity)entity,stack,source,
                        Math.min(1,progress*1.45F),com.codex.blacklight.client.renderer.BiomassSurfaceBounds.ease((progress-.65F)/.35F),entity.tickCount+partial);
                original.call(renderer,entity,yaw,partial,stack,coat,light);
                if(tissue!=null)com.codex.blacklight.client.renderer.InfectedMorphology.flush((LivingEntity)entity,coat);
                coat.finish();
        }
    }
}
