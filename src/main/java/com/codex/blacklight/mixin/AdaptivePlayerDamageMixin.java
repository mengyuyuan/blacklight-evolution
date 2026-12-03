package com.codex.blacklight.mixin;

import com.codex.blacklight.power.AdaptivePassiveSystem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The fourth read is the final HP damage, after all absorption callbacks and golden-heart consumption. */
@Mixin(Player.class)
public abstract class AdaptivePlayerDamageMixin {
    @WrapOperation(method="actuallyHurt", at=@At(value="INVOKE",
            target="Lnet/neoforged/neoforge/common/damagesource/DamageContainer;getNewDamage()F", ordinal=3, remap=false))
    private float blacklight$adaptiveFinalDamage(DamageContainer container, Operation<Float> original) {
        float incoming = original.call(container);
        float result = AdaptivePassiveSystem.finalDamage((Player)(Object)this, container.getSource(), incoming);
        container.setNewDamage(result);
        return result;
    }
}
