package com.codex.blacklight.infection;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.entity.BlacklightHive;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A settled sac can prove a zero vertical displacement from its current support.
 * Never remember a world or a block state between movement calls. */
public final class HiveSupport {
    private HiveSupport() {}

    static boolean restingStep(Vec3 step) {
        return step.x == 0 && step.z == 0 && step.y < 0 && step.y >= -.1;
    }

    static boolean centered(AABB bounds, BlockPos floor) {
        // A boundary tie or an offset support needs vanilla's nearest-block search.
        double x = (bounds.minX + bounds.maxX) * .5 - floor.getX();
        double z = (bounds.minZ + bounds.maxZ) * .5 - floor.getZ();
        return bounds.minY == floor.getY() + 1D && x > 0 && x < 1 && z > 0 && z < 1;
    }

    public static boolean restsOnBlock(BlacklightHive hive, Vec3 step) {
        return restingStep(step) && hive.verticalCollisionBelow && currentSupport(hive);
    }

    public static boolean currentSupport(BlacklightHive hive) {
        if (!(hive.level() instanceof ServerLevel level) || !hive.onGround()
                || hive.noPhysics || !hive.isAlive() || hive.isPassenger() || hive.isVehicle()
                || hive.fallDistance != 0 || hive.isNoGravity() || hive.isInFluidType()
                || hive.isInPowderSnow || MorphBodyManager.isMorphBody(hive)) return false;
        BlockPos pos = hive.mainSupportingBlockPos.orElse(null);
        if (pos == null || !centered(hive.getBoundingBox(), pos)) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var state = chunk.getBlockState(pos);
        return !state.isAir() && state.getFluidState().isEmpty() && !state.getBlock().hasDynamicShape()
                && state.isCollisionShapeFullBlock(level, pos);
    }
}
