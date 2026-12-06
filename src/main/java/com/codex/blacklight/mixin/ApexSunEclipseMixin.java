package com.codex.blacklight.mixin;

import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stage II+ Sun Eclipse rule: as Blacklight celestial tentacles shroud the sun,
 * Blacklight units, infected mobs, and live morphed symbiont bodies no longer burn in daylight.
 */
@Mixin(Mob.class)
public abstract class ApexSunEclipseMixin {
    @Inject(method = "isSunBurnTick()Z", at = @At("HEAD"), cancellable = true)
    private void blacklight$suppressSunBurnWhenEclipsed(CallbackInfoReturnable<Boolean> cir) {
        Mob self = (Mob) (Object) this;
        if (!(self.level() instanceof ServerLevel sl)) {
            return;
        }
        boolean protectedMob = ParasiteSupremacy.isBlacklightUnit(self)
                || BlacklightInfectionSystem.isInfected(self)
                || self.getPersistentData().getBoolean("BlacklightMorphBody");
        if (protectedMob && ApexWorldData.get(sl).effectiveSkyStage() >= 2) {
            cir.setReturnValue(false);
        }
    }
}
