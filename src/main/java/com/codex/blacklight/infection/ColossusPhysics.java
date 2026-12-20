package com.codex.blacklight.infection;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Colossal-scale traversal, foliage/fragile-block trampling, O(1) growth checks, and weak-point math. */
public final class ColossusPhysics {
    public static final float WEAKPOINT_MIN_SCALE = 5.0F;
    public static final float LEG_HIT_FRACTION = 0.28F;
    public static final float CHEST_HIT_MIN_FRACTION = 0.38F;
    public static final float CHEST_HIT_MAX_FRACTION = 0.82F;
    public static final float STAGGER_THRESHOLD_FRACTION = 0.15F;
    public static final float WEAKPOINT_MULTIPLIER = 1.75F;
    public static final int STAGGER_DURATION_TICKS = 100;

    public enum HitZone { NONE, LEGS, BODY, REACTOR_CORE }

    private ColossusPhysics() {}

    public static double stepHeightBonus(float bodyScale) {
        if (!Float.isFinite(bodyScale) || bodyScale <= 1.5F) return 0.0;
        return Math.min(7.4, 0.55 * (bodyScale - 1.0));
    }

    public static HitZone classifyHit(double entityY, double entityHeight, double impactY, float bodyScale) {
        if (!Float.isFinite(bodyScale) || bodyScale < WEAKPOINT_MIN_SCALE
                || !Double.isFinite(entityY) || !Double.isFinite(entityHeight) || !Double.isFinite(impactY)
                || entityHeight <= 0.1) {
            return HitZone.NONE;
        }
        double rel = (impactY - entityY) / entityHeight;
        if (rel <= LEG_HIT_FRACTION) return HitZone.LEGS;
        if (rel >= CHEST_HIT_MIN_FRACTION && rel <= CHEST_HIT_MAX_FRACTION) return HitZone.REACTOR_CORE;
        return HitZone.BODY;
    }

    public static float weakPointMultiplier(HitZone zone, boolean staggered) {
        if (zone == HitZone.NONE) return 1.0F;
        return (staggered || zone == HitZone.REACTOR_CORE) ? WEAKPOINT_MULTIPLIER : 1.0F;
    }

    /** Keep the finite damage contract even at the largest legal input. */
    public static float scaleHit(float amount, float multiplier) {
        if (!Float.isFinite(amount) || amount <= 0 || !Float.isFinite(multiplier) || multiplier <= 0) return 0;
        return (float)Math.min(Float.MAX_VALUE, (double)amount * multiplier);
    }

    public static boolean isTrampleable(BlockState state) {
        if (state == null || state.isAir() || state.hasBlockEntity()) return false;
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FENCES)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WALLS)
                || state.is(BlockTags.SNOW) || state.is(BlockTags.CROPS)
                || state.is(BlockTags.REPLACEABLE_BY_TREES)) {
            return true;
        }
        return state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE)
                || state.is(Blocks.TALL_GRASS) || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.BAMBOO) || state.is(Blocks.CACTUS) || state.is(Blocks.SUGAR_CANE);
    }

    /** Fast bounded collision guard so 8x-300x Titans never scan millions of blocks on growth. */
    public static boolean hasRoomToGrow(Level level, Entity entity, AABB candidate, float desiredScale) {
        if (level == null || candidate == null || !level.getWorldBorder().isWithinBounds(candidate)) return false;
        if (!Float.isFinite(desiredScale) || desiredScale < 8.0F) {
            return level.noCollision(entity, candidate);
        }
        double cx = (candidate.minX + candidate.maxX) * 0.5;
        double cz = (candidate.minZ + candidate.maxZ) * 0.5;
        double rx = Math.max(0.5, (candidate.maxX - candidate.minX) * 0.31);
        double rz = Math.max(0.5, (candidate.maxZ - candidate.minZ) * 0.31);
        double h = Math.max(2.0, candidate.maxY - candidate.minY);
        double[] xs = {cx, cx + rx, cx - rx, cx, cx};
        double[] zs = {cz, cz, cz, cz + rz, cz - rz};
        double[] ys = {candidate.minY + 1.5, candidate.minY + h * 0.35, candidate.minY + h * 0.70};
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (double y : ys) {
            for (int i = 0; i < xs.length; i++) {
                pos.set(Math.floor(xs[i]), Math.floor(y), Math.floor(zs[i]));
                if (!level.hasChunkAt(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isSolidRender(level, pos) && !isTrampleable(state)) return false;
            }
        }
        return true;
    }

    /** Heavy footstep rumble + ground dust + bounded foliage/fragile-block trampling for giant Titans. */
    public static void tickStride(Mob mob, ServerLevel level, float bodyScale) {
        if (mob == null || level == null || !Float.isFinite(bodyScale) || bodyScale < 6.0F
                || !mob.isAlive() || mob.isNoAi() || !mob.onGround()) {
            return;
        }
        if (mob.getDeltaMovement().horizontalDistanceSqr() <= 0.0025) return;

        int stepPeriod = Math.min(34, Math.max(16, (int) (14 + bodyScale * 0.45F)));
        if (mob.tickCount % stepPeriod == 0) {
            float vol = Math.min(4.0F, 1.0F + bodyScale * 0.12F);
            float pitch = Math.max(0.35F, 0.75F - bodyScale * 0.015F);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.RAVAGER_STEP, SoundSource.HOSTILE, vol, pitch);
            int dust = Math.min(16, 4 + (int) (bodyScale * 0.35F));
            double spread = Math.min(6.0, mob.getBbWidth() * 0.38);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    mob.getX(), mob.getY() + 0.15, mob.getZ(), dust, spread, 0.25, spread, 0.02);
        }

        if (mob.tickCount % 6 == 0 && EvolvedBalance.colossusTrampleBlocks()
                && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            int r = Math.min(8, Math.max(2, (int) Math.ceil(mob.getBbWidth() * 0.55)));
            int maxH = Math.min(8, Math.max(3, (int) Math.ceil(mob.getBbHeight() * 0.25)));
            int bx = (int) Math.floor(mob.getX()), by = (int) Math.floor(mob.getY()), bz = (int) Math.floor(mob.getZ());
            int broken = 0;
            final int limit = 24;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = 0; y <= maxH && broken < limit; y++) {
                for (int dx = -r; dx <= r && broken < limit; dx++) {
                    for (int dz = -r; dz <= r && broken < limit; dz++) {
                        pos.set(bx + dx, by + y, bz + dz);
                        if (!level.hasChunkAt(pos)) continue;
                        BlockState state = level.getBlockState(pos);
                        if (isTrampleable(state) && level.destroyBlock(pos, false, mob)) {
                            broken++;
                        }
                    }
                }
            }
        }
    }
}
