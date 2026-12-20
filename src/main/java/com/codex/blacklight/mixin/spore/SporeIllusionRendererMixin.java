package com.codex.blacklight.mixin.spore;

import com.Harbinger.Spore.Client.Special.BaseInfectedRenderer;
import com.Harbinger.Spore.Sentities.BaseEntities.Infected;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** In Spore 2.2.0j a discarded illusion still constructs an entire mob, including its AI.
 * Keep the original renderer and its real getForm call whenever the illusion can be drawn. */
@Pseudo
@Mixin(targets = "com.Harbinger.Spore.Client.Special.BaseInfectedRenderer", remap = false)
abstract class SporeIllusionRendererMixin {
    @WrapOperation(
            method = {
                    "m_7392_(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
                    "render(Lnet/minecraft/world/entity/Mob;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"
            },
            at = @At(value = "INVOKE", target = "Lcom/Harbinger/Spore/Client/Special/BaseInfectedRenderer;getForm(Lcom/Harbinger/Spore/Sentities/BaseEntities/Infected;)Lnet/minecraft/world/entity/Entity;"),
            require = 0, allow = 1, remap = false)
    private Entity blacklight$visibleIllusion(BaseInfectedRenderer<?, ?> renderer, Infected target,
                                                Operation<Entity> original, @Local Player viewer,
                                                @Local MobEffectInstance madness) {
        if (madness == null || madness.getAmplifier() <= 0 || viewer.distanceTo(target) <= 30.0F) {
            return null;
        }
        return original.call(renderer, target);
    }
}
