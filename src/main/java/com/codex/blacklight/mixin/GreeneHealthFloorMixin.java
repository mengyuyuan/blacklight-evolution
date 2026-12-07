package com.codex.blacklight.mixin;

import com.codex.blacklight.entity.EncounterMob;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Guard only vanilla's actual-damage health write and external lethal conversions. */
@Mixin(LivingEntity.class)
public abstract class GreeneHealthFloorMixin {
    @Inject(method="setHealth",at=@At("HEAD"),cancellable=true)
    private void blacklight$guardExternalSetHealth(float nextHealth,CallbackInfo ci){
        LivingEntity self=(LivingEntity)(Object)this;
        if(self.level()==null||self.level().isClientSide||(self.tickCount<=0&&nextHealth>0F))return;
        if(com.codex.blacklight.compat.ParasiteSupremacy.blockExternalLethalHealthWrite(self,nextHealth)
                || com.codex.blacklight.apex.ApexNecrosisHandler.blockNecrosisHealWrite(self,nextHealth)
                || com.codex.blacklight.combat.QuillHarvest.blockHarvestHealWrite(self,nextHealth))
            ci.cancel();
    }
    @ModifyArg(method="actuallyHurt",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"),index=0)
    private float blacklight$greeneHealthFloor(float nextHealth){
        nextHealth = com.codex.blacklight.combat.ConsumeContactDamage.healthFloor((LivingEntity)(Object)this, nextHealth);
        if((Object)this instanceof EncounterMob owner&&owner.greeneOwnDamageActive()&&owner.isAlive()&&Float.isFinite(nextHealth))
            return owner.spiderHealthWrite(nextHealth);
        return nextHealth;
    }
}
