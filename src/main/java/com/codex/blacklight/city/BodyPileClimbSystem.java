package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.MilitarySoldier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Ebbtide-inspired physical Body-Pile Climbing for common infected hordes at barricades/walls (1-3 blocks high).
 * Uses O(N) 2x2 horizontal spatial buckets (never O(N^2)) evaluated every 10 ticks around active players.
 * Enforces a hard 3.5-block vertical climb cap above ground base so hordes breach trenches & sandbags without
 * ever scaling 20-story skyscrapers, and feeds +40 anti-pile fire priority to nearby MilitarySoldiers.
 */
@EventBusSubscriber(modid = "blacklight")
public final class BodyPileClimbSystem {
    public static final int MIN_CLUSTER_SIZE = 5;
    public static final int MIN_WALL_HEIGHT = 1;
    public static final int MAX_WALL_HEIGHT = 3;
    public static final double MAX_CLIMB_HEIGHT_ABOVE_BASE = 3.5;
    public static final double CLIMB_VY_BOOST = 0.28;
    public static final int ANTI_PILE_PRIORITY_BONUS = 40;
    public static final float HELI_MAX_HEALTH = 360.0F;

    public record LowHoverRisk(float damage, boolean shouldAbort) {}

    private BodyPileClimbSystem() {}

    /** Pure low-hover swarm risk rule (zero Entity bootstrap dependency): < 10m hover over dense swarm or leaping Hunters abrades hull and forces abort < 45% HP. */
    public static LowHoverRisk evaluateLowHoverRisk(boolean vulnerablePhase, double altitudeAboveGround,
                                                    int nearbyInfected, boolean hunterLeaping, float healthRatio) {
        if (!vulnerablePhase || altitudeAboveGround >= 10.0) return new LowHoverRisk(0F, false);
        if (nearbyInfected < 8 && !hunterLeaping) return new LowHoverRisk(0F, false);
        float dmg = (nearbyInfected >= 8 ? Math.min(14.0F, 6.0F + (nearbyInfected - 8) * 0.75F) : 0.0F)
                + (hunterLeaping ? 10.0F : 0.0F);
        boolean abort = (healthRatio - dmg / HELI_MAX_HEALTH) < 0.45F;
        return new LowHoverRisk(dmg, abort);
    }

    /** Pure deterministic climb impulse calculator for offline JUnit verification. */
    public static double computeClimbBoost(int clusterSize, boolean blockedByWall, int wallHeightBlocks, double heightAboveBase) {
        if (clusterSize < MIN_CLUSTER_SIZE || !blockedByWall) return 0.0;
        if (wallHeightBlocks < MIN_WALL_HEIGHT || wallHeightBlocks > MAX_WALL_HEIGHT) return 0.0;
        if (heightAboveBase > MAX_CLIMB_HEIGHT_ABOVE_BASE) return 0.0;
        return CLIMB_VY_BOOST;
    }

    /** Pure anti-pile soldier target priority bonus (+40 when infected form a climbing stack). */
    public static int antiPileTargetPriority(int clusterSize) {
        return clusterSize >= MIN_CLUSTER_SIZE ? ANTI_PILE_PRIORITY_BONUS : 0;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 10 != 2 || level.players().isEmpty()) return;

        // Collect unique common infected around loaded players (capped radius 64 blocks)
        Map<Long, List<BlacklightCommonInfected>> buckets = new HashMap<>();
        var seenIds = new java.util.HashSet<Integer>();
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            var area = player.getBoundingBox().inflate(64.0, 24.0, 64.0);
            for (var mob : level.getEntitiesOfClass(BlacklightCommonInfected.class, area,
                    m -> m.isAlive() && !m.isNoAi() && !m.isPassenger() && m.getTarget() != null)) {
                if (!seenIds.add(mob.getId())) continue;
                int bx = Math.floorDiv(mob.getBlockX(), 2);
                int by = Math.floorDiv(mob.getBlockY(), 4);
                int bz = Math.floorDiv(mob.getBlockZ(), 2);
                long key = (((long) (bx & 0x3FFFFF)) << 42) | (((long) (by & 0xFFFFF)) << 22) | (bz & 0x3FFFFFL);
                buckets.computeIfAbsent(key, ignored -> new ArrayList<>(8)).add(mob);
            }
        }
        if (buckets.isEmpty()) return;

        for (var cluster : buckets.values()) {
            if (cluster.size() < MIN_CLUSTER_SIZE) continue;
            double minBaseY = Double.MAX_VALUE;
            for (var mob : cluster) {
                if (mob.getY() < minBaseY) minBaseY = mob.getY();
            }
            BlacklightCommonInfected climberTarget = null;
            int boosted = 0;
            for (var mob : cluster) {
                var target = mob.getTarget();
                if (target == null || !target.isAlive()) continue;
                Vec3 dir = target.position().subtract(mob.position()).multiply(1, 0, 1);
                if (dir.lengthSqr() < 0.04) continue;
                Vec3 norm = dir.normalize();
                BlockPos wallBase = BlockPos.containing(mob.getX() + norm.x * 1.15, Math.floor(mob.getY()), mob.getZ() + norm.z * 1.15);
                if (!level.hasChunkAt(wallBase)) continue;
                int wallHeight = measureWallHeight(level, wallBase);
                boolean blocked = wallHeight >= MIN_WALL_HEIGHT && (mob.horizontalCollision || wallHeight <= MAX_WALL_HEIGHT);
                double boost = computeClimbBoost(cluster.size(), blocked, wallHeight, mob.getY() - minBaseY);
                if (boost > 0.0) {
                    Vec3 vel = mob.getDeltaMovement();
                    mob.setDeltaMovement(vel.x * 0.5 + norm.x * 0.16, Math.max(vel.y, boost), vel.z * 0.5 + norm.z * 0.16);
                    mob.hurtMarked = true;
                    mob.fallDistance = 0.0F;
                    climberTarget = mob;
                    if (++boosted >= 4) break;
                }
            }
            if (climberTarget != null) {
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        climberTarget.getX(), climberTarget.getY() + 0.6, climberTarget.getZ(),
                        2, 0.35, 0.25, 0.35, 0.01);
                // Alert nearby defenders to focus anti-pile fire on the forming stack
                if (antiPileTargetPriority(cluster.size()) > 0) {
                    AABB defenseBox = climberTarget.getBoundingBox().inflate(24.0);
                    int alerted = 0;
                    for (var soldier : level.getEntitiesOfClass(MilitarySoldier.class, defenseBox,
                            s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger())) {
                        if (soldier.validTarget(climberTarget) && soldier.hasLineOfSight(climberTarget)) {
                            soldier.setTarget(climberTarget);
                            if (++alerted >= 4) break;
                        }
                    }
                }
            }
        }
    }

    private static int measureWallHeight(ServerLevel level, BlockPos base) {
        int h = 0;
        for (int dy = 0; dy <= MAX_WALL_HEIGHT + 1; dy++) {
            BlockPos p = base.above(dy);
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) {
                h++;
            } else {
                break;
            }
        }
        return h;
    }
}
