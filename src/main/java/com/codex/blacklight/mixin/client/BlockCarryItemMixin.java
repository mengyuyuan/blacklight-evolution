package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.renderer.WeaponMorphTracker;
import com.codex.blacklight.combat.BlockThrowSystem;
import com.codex.blacklight.item.SurvivalManualItem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public abstract class BlockCarryItemMixin {
    @Inject(method="renderArmWithItem", at=@At("HEAD"), cancellable=true)
    private void blacklight$carry(LivingEntity entity, ItemStack item, ItemDisplayContext context,
                                  HumanoidArm arm, PoseStack stack, MultiBufferSource buffer,
                                  int light, CallbackInfo ci) {
        if (!(entity instanceof Player p)) return;
        if (BlockThrowSystem.held(p) != null ||
                com.codex.blacklight.client.renderer.BioBombContact.occupies(p,arm)) {
            ci.cancel();
            return;
        }
        if (item.isEmpty() || !(p instanceof AbstractClientPlayer player)) return;
        // The fitting room poses the body independently of the live hands.
        if (com.codex.blacklight.client.tuning.MercerAppearance.fitting(player)) {
            ci.cancel();
            return;
        }
        // Respect a usable item while keeping the resting fist and occupied shield grips clear.
        if (!ModAttachments.available(player) || !ModAttachments.getData(player, ModAttachments.PLAYER_STATE).isPrototypeMode()) return;
        boolean occupied=com.codex.blacklight.power.UtilityPowerSystem.shieldReady(player)
                && (arm==HumanoidArm.LEFT || com.codex.blacklight.power.ShieldGuard.dual(player));
        if (!player.isUsingItem() && (occupied || item.getItem() instanceof SurvivalManualItem)) {
            ci.cancel();
            return;
        }
        if (!(item.getItem() instanceof SurvivalManualItem) && ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec() == null) return;
        var hand = arm == player.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        boolean using = player.isUsingItem() && player.getUsedItemHand() == hand;
        float partial = Minecraft.getInstance().getFrameTime();
        if (WeaponMorphTracker.sample(player, partial).coversGrip(arm == HumanoidArm.LEFT, using)) ci.cancel();
    }
}
