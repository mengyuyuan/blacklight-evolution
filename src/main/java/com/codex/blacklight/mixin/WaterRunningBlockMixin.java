package com.codex.blacklight.mixin;

import com.codex.blacklight.movement.WaterRunning;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LiquidBlock.class)
public abstract class WaterRunningBlockMixin {
    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void blacklight$surfaceCollision(BlockState state, BlockGetter level, BlockPos pos,
                                             CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        if (!(context instanceof EntityCollisionContext entityContext)
                || !(entityContext.getEntity() instanceof Player player)
                || !WaterRunning.canRun(player)) return;
        var fluid = state.getFluidState();
        if (!WaterRunning.surface(level, pos, fluid)) return;
        // Use the visible height for source and shallow flows. Ordinary solid
        // block collisions remain intact; falling and submerged fluids stay passable.
        // A tiny separation avoids floating-point fluid-contact flicker at the feet.
        var shape = WaterRunning.surfaceShape(fluid.getHeight(level, pos));
        if (context.isAbove(shape, pos, false)) cir.setReturnValue(shape);
    }
}
