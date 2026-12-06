package com.codex.blacklight.mixin;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
public abstract class MorphBodyServerLevelMixin {
    @ModifyReturnValue(method = "getDragons()Ljava/util/List;", at = @At("RETURN"))
    private List<? extends EnderDragon> blacklight$excludeMorphDragons(List<? extends EnderDragon> original) {
        if (original == null || original.isEmpty()) {
            return original;
        }
        boolean hasMorph = false;
        for (EnderDragon d : original) {
            if (MorphBodyManager.isAnyMorphProxy(d)) {
                hasMorph = true;
                break;
            }
        }
        if (!hasMorph) {
            return original;
        }
        return original.stream().filter(d -> !MorphBodyManager.isAnyMorphProxy(d)).toList();
    }
}
