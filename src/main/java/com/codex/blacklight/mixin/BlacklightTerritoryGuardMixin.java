package com.codex.blacklight.mixin;

import com.codex.blacklight.apex.ApexTerrainSpread;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents rival parasite/infection mods (such as mutationcraft, epca, spore, sculkhorde,
 * phayriosisreborn, srpsystem) from directly overwriting Blacklight terrain or colonies via Level.setBlock,
 * and feeds intercepted boundary positions back into ApexTerrainSpread's counter-devour wavefront.
 */
@Mixin(Level.class)
public abstract class BlacklightTerritoryGuardMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void blacklight$guardTerritoryOverwrite(
            BlockPos pos, BlockState newState, int flags, int recursionLeft,
            CallbackInfoReturnable<Boolean> cir) {
        Level self = (Level) (Object) this;
        if (self.isClientSide || pos == null || newState == null || newState.isAir()) {
            return;
        }
        if (!ApexTerrainSpread.isRivalParasiteBlock(newState)) {
            return;
        }
        if (!(self instanceof ServerLevel serverLevel) || !serverLevel.hasChunkAt(pos)) {
            return;
        }
        BlockState existing = serverLevel.getBlockState(pos);
        if (!ApexTerrainSpread.isOwnBlacklightBlock(existing)) {
            return;
        }
        ApexTerrainSpread.onRivalOverwriteBlocked(serverLevel, pos);
        cir.setReturnValue(false);
    }
}
