package com.codex.blacklight.movement;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.material.FlowingFluid;

/** Shared collision eligibility: running on exposed water and lava, never a solid lid above a swimmer. */
public final class WaterRunning {
    private WaterRunning() { }

    // CONSUMING spans the entire grab. Preserve the land movement rules for a running throw.
    private static boolean grabBlocksTraversal(Player player) {
        if (!ModAttachments.peekData(player, ModAttachments.CONSUMING, false)) return false;
        int stage = ModAttachments.peekData(player, ModAttachments.GRAB_STAGE, ConsumeVisual.NONE);
        return !ConsumeVisual.carrying(stage) && stage != ConsumeVisual.THROW;
    }

    public static boolean canRun(Player player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isFallFlying()
                || player.getAbilities().flying || player.isShiftKeyDown()) return false;
        // Spawn placement queries water collisions before the new player has a network connection.
        var state = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE, null);
        if (state == null || !state.isInfected() || !state.isPrototypeMode()) return false;
        var movement = ModAttachments.peekData(player, ModAttachments.MOVEMENT_STATE, null);
        if (!player.isSprinting() && (movement == null || !movement.sprinting() || !movement.forwardHeld())) return false;
        var weapon = ModAttachments.peekData(player, ModAttachments.WEAPON_VISUAL, null);
        if ((weapon != null && weapon.spec() != null) || grabBlocksTraversal(player)) return false;
        BlockPos pos = player.blockPosition();
        FluidState fluid = player.level().getFluidState(pos);
        // Surface support starts only after swimming/riseToSurface clears the fluid.
        return !runnable(fluid) || surface(player.level(), pos, fluid)
                && player.getY() >= pos.getY() + fluid.getHeight(player.level(), pos) - .025;
    }

    /** Sprint + forward swims upward, then the normal surface collision takes over.
     * No teleport, forged ground flag or collision bypass; sneak always releases it. */
    public static boolean riseToSurface(Player player) {
        var state=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        var movement=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.MOVEMENT_STATE);
        if(!state.isInfected() || !state.isPrototypeMode() || !player.isAlive()
                || !inFluid(player) || player.isSpectator()
                || player.isPassenger() || player.getAbilities().flying || player.isFallFlying()
                || player.isShiftKeyDown() || movement.wallInput().detach()
                || !movement.sprinting() || !movement.forwardHeld()
                || com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec()!=null
                || grabBlocksTraversal(player))return false;
        player.setSprinting(true);
        player.setSwimming(false);
        double up=.28;
        BlockPos feet=player.blockPosition();
        FluidState fluid=player.level().getFluidState(feet);
        if(surface(player.level(),feet,fluid))
            up=Math.min(up,Math.max(.035,feet.getY()+fluid.getHeight(player.level(),feet)+.035-player.getY()));
        var velocity=player.getDeltaMovement();
        var direction=net.minecraft.world.phys.Vec3.directionFromRotation(0,TraversalSteering.cameraYaw(player)
                +(float)Math.toDegrees(Math.atan2(movement.wallInput().sideways(),movement.wallInput().forward())));
        double speed=Math.min(.38,Math.max(.12,velocity.horizontalDistance()+.045));
        // Solid ceilings remain solid. Steer normally while waiting for an opening.
        if(!player.level().noCollision(player,player.getBoundingBox().move(0,up,0)))up=0;
        player.setDeltaMovement(direction.x*speed,up,direction.z*speed);
        player.resetFallDistance();
        if(!player.level().isClientSide)player.hurtMarked=true;
        return true;
    }

    // Vanilla source blocks and flowing levels use ninths. Keep shape construction off
    // the hot collision path while respecting custom modded heights and collision rules.
    private static final class Layers {
        private static final VoxelShape[] SHAPES = shapes();

        private static VoxelShape[] shapes() {
            VoxelShape[] result = new VoxelShape[9];
            for (int i = 1; i <= 8; i++) result[i] = Shapes.box(0, 0, 0, 1, i / 9F + .002, 1);
            return result;
        }
    }

    public static VoxelShape surfaceShape(float height) {
        int key = Math.round(height * 9F);
        if (key >= 1 && key <= 8 && height == key / 9F) return Layers.SHAPES[key];
        return Shapes.box(0, 0, 0, 1, height + .002, 1);
    }

    public static boolean inFluid(Player player) {
        return player.isInWater() || player.isInLava();
    }

    /** Use one gate for input, server locomotion and the client animation controller.
     * Fluid contact can lag one tick behind reaching the surface. */
    public static boolean submerged(Player player) {
        return inFluid(player) && !onSurface(player);
    }

    public static boolean runnable(FluidState fluid) {
        return fluid.is(FluidTags.WATER) || fluid.is(FluidTags.LAVA);
    }

    public static boolean surface(BlockGetter level, BlockPos pos, FluidState fluid) {
        return runnable(fluid)
                && !(fluid.hasProperty(FlowingFluid.FALLING) && fluid.getValue(FlowingFluid.FALLING))
                && level.getFluidState(pos.above()).isEmpty();
    }

    public static boolean onSurface(Player player) {
        return surfaceFluid(player) != null;
    }

    /** Null for ordinary ground. Read the contacted fluid only once for the footstep effect. */
    static FluidState surfaceFluid(Player player) {
        if (!canRun(player)) return null;
        BlockPos pos = player.blockPosition();
        for (int i = 0; i < 2; i++) {
            FluidState fluid = player.level().getFluidState(pos);
            if (surface(player.level(), pos, fluid)) {
                double gap = player.getY() - pos.getY() - fluid.getHeight(player.level(), pos);
                if (gap >= -.025 && gap <= .12) return fluid;
            }
            if (i == 0) pos = pos.below();
        }
        return null;
    }
}
