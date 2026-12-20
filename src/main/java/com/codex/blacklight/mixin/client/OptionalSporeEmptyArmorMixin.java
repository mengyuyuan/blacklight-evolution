package com.codex.blacklight.mixin.client;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Spore 2.2 animates every equipment model even when all six slots are empty.
 * Limit this shortcut to our own civilian, with a fresh slot check on every pass. */
@Pseudo
@Mixin(targets="com.Harbinger.Spore.Client.Layers.CustomArmorLayer",remap=false)
public abstract class OptionalSporeEmptyArmorMixin {
    @Inject(method={
            "handleArmorPartsRendering(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;ILnet/minecraft/client/renderer/MultiBufferSource;FFFFF)V",
            "handleArmorEnchantingPartsRendering(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;ILnet/minecraft/client/renderer/MultiBufferSource;FFFFF)V"
    },at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void blacklight$skipEmptyCivilian(LivingEntity actor,PoseStack stack,int light,MultiBufferSource buffers,
                                               float swing,float amount,float partial,float age,float yaw,CallbackInfo ci){
        if(actor instanceof BlacklightCommonInfected
                &&actor.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()
                &&actor.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty()
                &&actor.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                &&actor.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                &&actor.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                &&actor.getItemBySlot(EquipmentSlot.FEET).isEmpty())ci.cancel();
    }
}
