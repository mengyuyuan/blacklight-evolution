package com.codex.blacklight.mixin;

import com.codex.blacklight.combat.CrossModCombat;
import com.codex.blacklight.combat.GuardContact;
import com.codex.blacklight.power.UtilityPowerSystem;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
public abstract class CrossModLivingDamageMixin {
    @Shadow protected float lastHurt;

    // NeoForge stops at LivingIncomingDamageEvent. On Forge an event cancellation
    // inside actuallyHurt alone still launches the defender and marks a body hit.
    @Inject(method="hurt", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LivingEntity;actuallyHurt(Lnet/minecraft/world/damagesource/DamageSource;F)V",
            shift=At.Shift.AFTER), cancellable=true)
    private void blacklight$finishGuard(DamageSource source, float amount, CallbackInfoReturnable<Boolean> result) {
        if (!((Object)this instanceof ServerPlayer player)) return;
        var hit = GuardContact.stoppedVanilla(player,source);
        if (hit == null) return;
        // Restore only vanilla's new cooldown. Preserve a pre-existing wound or
        // a timer installed by a different mod while the hit was being resolved.
        if (player.invulnerableTime == 20 && lastHurt == amount) {
            player.invulnerableTime = hit.priorCooldown();
            lastHurt = hit.priorDamage();
        }
        result.setReturnValue(false);
    }

    @WrapMethod(method="hurt")
    private boolean blacklight$nativeExternalAttack(DamageSource source, float amount, Operation<Boolean> original) {
        var target=(LivingEntity)(Object)this;
        if(source==null||!Float.isFinite(amount))return false;
        var observation=com.codex.blacklight.combat.NativeHitObservation.begin(target,source,amount);
        boolean accepted;
        if (target instanceof ServerPlayer player && UtilityPowerSystem.shieldReady(player)) {
            try (var hit = GuardContact.openVanilla(player,source,lastHurt)) {
                accepted=original.call(source,amount);
            }
        } else if(com.codex.blacklight.compat.ParasiteSupremacy.shouldBoostApexHit(target,source))
            accepted=com.codex.blacklight.compat.ParasiteSupremacy.applyApexHit(target,source,amount,(s,a)->original.call(s,a));
        else
            accepted=CrossModCombat.enhanced(target,source)
                    ?original.call(CrossModCombat.offensiveSource(source),CrossModCombat.offensiveAmount(amount))
                    :original.call(source,amount);
        return observation==null?accepted:observation.finish(accepted);
    }
    @WrapMethod(method="actuallyHurt")
    private void blacklight$nativeLivingArmour(DamageSource source,float amount,Operation<Void> original){
        var entity=(LivingEntity)(Object)this;
        if(!(entity instanceof net.minecraft.world.entity.Mob mob)||!com.codex.blacklight.infection.NativeTissueVitals.eligible(mob)){
            original.call(source,amount);return;
        }
        // This point receives the accepted cooldown difference. Continue the
        // source/vanilla armour, effect and damage-event chain exactly once.
        var decision=com.codex.blacklight.infection.NativeTissueDefense.incoming(mob,source,amount);
        float health=mob.getHealth(),absorption=mob.getAbsorptionAmount(),maximum=mob.getMaxHealth();
        original.call(source,decision.damage());
        if(mob.getHealth()<health||mob.getAbsorptionAmount()<absorption){
            com.codex.blacklight.infection.NativeTissueDefense.accepted(mob,decision,maximum);
            if(mob.getHealth()<health){
                com.codex.blacklight.infection.TissueRemodeling.nativeReceipt(mob,source);
                com.codex.blacklight.infection.TissueSpecialized.injured(mob,source,health-mob.getHealth());
            }
        }
    }
}
