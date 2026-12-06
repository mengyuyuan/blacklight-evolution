package com.codex.blacklight.mixin;

import com.codex.blacklight.power.BiomassSystem;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class BiomassPlayerMixin {
    /** Fatal recovery is a last chance to seek prey, not another low-health combat body. */
    @Inject(method="hurt",at=@At("HEAD"),cancellable=true)
    private void blacklight$deathSlimeProtection(net.minecraft.world.damagesource.DamageSource source,float amount,CallbackInfoReturnable<Boolean> ci){
        var state=BiomassSystem.state((Player)(Object)this);
        if(state.active()&&state.fatal()&&!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
            ci.setReturnValue(false);
    }

    @Inject(method="getDimensions",at=@At("HEAD"),cancellable=true)
    private void blacklight$liquidSize(Pose pose,CallbackInfoReturnable<EntityDimensions> ci){
        Player p=(Player)(Object)this;
        if(p instanceof net.minecraft.server.level.ServerPlayer sp&&sp.connection==null)return;
        if(BiomassSystem.active(p)){ci.setReturnValue(EntityDimensions.scalable(com.codex.blacklight.power.BiomassEvolution.width(p),com.codex.blacklight.power.BiomassEvolution.height(p)));return;}
        if(com.codex.blacklight.disguise.DisguiseSystem.active(p)){
            EntityDimensions dims=com.codex.blacklight.disguise.MorphBodyManager.morphDimensions(p,pose);
            if(dims!=null)ci.setReturnValue(dims);
        }
    }
    @Inject(method="getStandingEyeHeight",at=@At("HEAD"),cancellable=true)
    private void blacklight$liquidEye(Pose pose,EntityDimensions size,CallbackInfoReturnable<Float> ci){
        Player p=(Player)(Object)this;
        if(BiomassSystem.active(p)){ci.setReturnValue(com.codex.blacklight.power.BiomassEvolution.height(p)*.77F);return;}
        if(com.codex.blacklight.disguise.DisguiseSystem.active(p)){
            Float eye=com.codex.blacklight.disguise.MorphBodyManager.morphEyeHeight(p,pose);
            if(eye!=null)ci.setReturnValue(eye);
        }
    }
    @Inject(method="getSpeed",at=@At("HEAD"),cancellable=true)
    private void blacklight$liquidSpeed(CallbackInfoReturnable<Float> ci){
        var state=BiomassSystem.state((Player)(Object)this);
        if(state.active())ci.setReturnValue(state.immobilized()?0F:com.codex.blacklight.power.ConsumeProgression.crawlSpeed((Player)(Object)this));
    }
}
