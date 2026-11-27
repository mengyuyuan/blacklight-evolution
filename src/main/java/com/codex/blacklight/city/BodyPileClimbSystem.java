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
    public static final int HORIZONTAL_BUCKET_STRIDE = 3;
    public static final double CLUSTER_HORIZONTAL_RADIUS = 2.5;
    public static final double CLUSTER_HORIZONTAL_RADIUS_SQ = CLUSTER_HORIZONTAL_RADIUS * CLUSTER_HORIZONTAL_RADIUS;
    public static final double CLIMB_VY_BOOST = 0.28;
    public static final int ANTI_PILE_PRIORITY_BONUS = 40;
    public static final float HELI_MAX_HEALTH = 360.0F;

    private static int lastEntityQueryCount;
    private static int lastCandidateMobCount;

    public record LowHoverRisk(float damage, boolean shouldAbort) {}
    public record MobPoint(int id, double x, double y, double z) {}
    private record WallClusterStat(int count, double minBaseY, int wallHeight) {}

    private BodyPileClimbSystem() {}

    public static int lastEntityQueryCount() { return lastEntityQueryCount; }
    public static int lastCandidateMobCount() { return lastCandidateMobCount; }

    /** Exact per-player box membership guard preventing merged AABB bounding envelopes from admitting out-of-range corner mobs. */
    public static boolean inAnyBox(List<AABB> rawBoxes, AABB mobBox) {
        if (rawBoxes == null || mobBox == null) return false;
        for (var box : rawBoxes) {
            if (box != null && box.intersects(mobBox)) return true;
        }
        return false;
    }

    public static boolean inAnyBox(List<AABB> rawBoxes, double x, double y, double z) {
        if (rawBoxes == null) return false;
        for (var box : rawBoxes) {
            if (box != null && box.contains(x, y, z)) return true;
        }
        return false;
    }

    private static long bucketKey(int bx, int by, int bz) {
        return (((long) (bx & 0x3FFFFF)) << 42) | (((long) (by & 0xFFFFF)) << 22) | (bz & 0x3FFFFFL);
    }

    /** Merge overlapping player search boxes so co-located players execute a single shared entity query. */
    public static List<AABB> mergePlayerBoxes(List<AABB> boxes) {
        var merged = new ArrayList<AABB>();
        if (boxes == null || boxes.isEmpty()) return merged;
        for (var box : boxes) {
            if (box == null) continue;
            AABB cur = box;
            boolean absorbed;
            do {
                absorbed = false;
                for (int i = 0; i < merged.size(); i++) {
                    if (merged.get(i).intersects(cur)) {
                        cur = merged.get(i).minmax(cur);
                        merged.remove(i);
                        absorbed = true;
                        break;
                    }
                }
            } while (absorbed);
            merged.add(cur);
        }
        return merged;
    }

    /** Pure cross-bucket neighbor counter probing 3x3x3 adjacent 3x4x3 buckets within true radius <= 2.5m centered on a point. */
    public static int countClusterAtObstruction(List<MobPoint> points, double centerX, double centerY, double centerZ) {
        if (points == null || points.isEmpty()) return 0;
        Map<Long, List<MobPoint>> buckets = new HashMap<>();
        var seenAll = new java.util.HashSet<Integer>();
        for (var p : points) {
            if (!seenAll.add(p.id())) continue;
            long key = bucketKey(Math.floorDiv((int) Math.floor(p.x()), HORIZONTAL_BUCKET_STRIDE),
                    Math.floorDiv((int) Math.floor(p.y()), 4),
                    Math.floorDiv((int) Math.floor(p.z()), HORIZONTAL_BUCKET_STRIDE));
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>(8)).add(p);
        }
        int bx = Math.floorDiv((int) Math.floor(centerX), HORIZONTAL_BUCKET_STRIDE);
        int by = Math.floorDiv((int) Math.floor(centerY), 4);
        int bz = Math.floorDiv((int) Math.floor(centerZ), HORIZONTAL_BUCKET_STRIDE);
        var counted = new java.util.HashSet<Integer>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    var list = buckets.get(bucketKey(bx + dx, by + dy, bz + dz));
                    if (list == null) continue;
                    for (var other : list) {
                        double ox = other.x() - centerX;
                        double oz = other.z() - centerZ;
                        double oy = Math.abs(other.y() - centerY);
                        if (ox * ox + oz * oz <= CLUSTER_HORIZONTAL_RADIUS_SQ && oy <= MAX_CLIMB_HEIGHT_ABOVE_BASE) {
                            counted.add(other.id());
                        }
                    }
                }
            }
        }
        return counted.size();
    }

    /** Pure cross-bucket neighbor counter probing 3x3x3 adjacent buckets within true radius <= 2.5m and ID dedup. */
    public static int countNeighborsAcrossBuckets(List<MobPoint> points, int selfIndex) {
        if (points == null || selfIndex < 0 || selfIndex >= points.size()) return 0;
        var self = points.get(selfIndex);
        return countClusterAtObstruction(points, self.x(), self.y(), self.z());
    }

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

        // Merge overlapping player search boxes before querying so co-located players share a single section scan.
        var rawBoxes = new ArrayList<AABB>(level.players().size());
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            rawBoxes.add(player.getBoundingBox().inflate(64.0, 24.0, 64.0));
        }
        var searchBoxes = mergePlayerBoxes(rawBoxes);
        lastEntityQueryCount = searchBoxes.size();
        if (searchBoxes.isEmpty()) {
            lastCandidateMobCount = 0;
            return;
        }

        Map<Long, List<BlacklightCommonInfected>> buckets = new HashMap<>();
        var allMobs = new ArrayList<BlacklightCommonInfected>();
        var seenIds = new java.util.HashSet<Integer>();
        for (var area : searchBoxes) {
            for (var mob : level.getEntitiesOfClass(BlacklightCommonInfected.class, area,
                    m -> m.isAlive() && !m.isNoAi() && !m.isPassenger() && m.getTarget() != null)) {
                if (!inAnyBox(rawBoxes, mob.getBoundingBox())) continue;
                if (!seenIds.add(mob.getId())) continue;
                allMobs.add(mob);
                int bx = Math.floorDiv(mob.getBlockX(), HORIZONTAL_BUCKET_STRIDE);
                int by = Math.floorDiv(mob.getBlockY(), 4);
                int bz = Math.floorDiv(mob.getBlockZ(), HORIZONTAL_BUCKET_STRIDE);
                buckets.computeIfAbsent(bucketKey(bx, by, bz), ignored -> new ArrayList<>(8)).add(mob);
            }
        }
        lastCandidateMobCount = allMobs.size();
        if (allMobs.isEmpty()) return;

        var alertedRegions = new java.util.HashSet<Long>();
        var boostedPerBucket = new HashMap<Long, Integer>();
        var wallCache = new HashMap<Long, WallClusterStat>();
        for (var mob : allMobs) {
            var target = mob.getTarget();
            if (target == null || !target.isAlive()) continue;
            int bx = Math.floorDiv(mob.getBlockX(), HORIZONTAL_BUCKET_STRIDE);
            int by = Math.floorDiv(mob.getBlockY(), 4);
            int bz = Math.floorDiv(mob.getBlockZ(), HORIZONTAL_BUCKET_STRIDE);
            long selfKey = bucketKey(bx, by, bz);
            if (boostedPerBucket.getOrDefault(selfKey, 0) >= 4) continue;

            Vec3 dir = target.position().subtract(mob.position()).multiply(1, 0, 1);
            if (dir.lengthSqr() < 0.04) continue;
            Vec3 norm = dir.normalize();
            BlockPos wallBase = BlockPos.containing(mob.getX() + norm.x * 1.15, Math.floor(mob.getY()), mob.getZ() + norm.z * 1.15);
            if (!level.hasChunkAt(wallBase)) continue;

            // Count once per obstruction block within true radius <= 2.5m across 3x3x3 neighbor buckets (O(1) reuse for dense piles).
            long wallKey = wallBase.asLong();
            WallClusterStat stat = wallCache.get(wallKey);
            if (stat == null) {
                int wallHeight = measureWallHeight(level, wallBase);
                int count = 0;
                double minBaseY = wallBase.getY();
                if (wallHeight >= MIN_WALL_HEIGHT && wallHeight <= MAX_WALL_HEIGHT) {
                    double cx = wallBase.getX() + 0.5;
                    double cy = wallBase.getY();
                    double cz = wallBase.getZ() + 0.5;
                    int wbx = Math.floorDiv(wallBase.getX(), HORIZONTAL_BUCKET_STRIDE);
                    int wby = Math.floorDiv(wallBase.getY(), 4);
                    int wbz = Math.floorDiv(wallBase.getZ(), HORIZONTAL_BUCKET_STRIDE);
                    var neighborIds = new java.util.HashSet<Integer>();
                    minBaseY = Double.POSITIVE_INFINITY;
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                var list = buckets.get(bucketKey(wbx + dx, wby + dy, wbz + dz));
                                if (list == null) continue;
                                for (var other : list) {
                                    double ox = other.getX() - cx;
                                    double oz = other.getZ() - cz;
                                    double oy = Math.abs(other.getY() - cy);
                                    if (ox * ox + oz * oz <= CLUSTER_HORIZONTAL_RADIUS_SQ && oy <= MAX_CLIMB_HEIGHT_ABOVE_BASE) {
                                        if (neighborIds.add(other.getId()) && other.getY() < minBaseY) {
                                            minBaseY = other.getY();
                                        }
                                    }
                                }
                            }
                        }
                    }
                    count = neighborIds.size();
                    if (!Double.isFinite(minBaseY)) minBaseY = cy;
                }
                stat = new WallClusterStat(count, minBaseY, wallHeight);
                wallCache.put(wallKey, stat);
            }
            int clusterSize = stat.count();
            if (clusterSize < MIN_CLUSTER_SIZE) continue;

            int wallHeight = stat.wallHeight();
            boolean blocked = wallHeight >= MIN_WALL_HEIGHT && (mob.horizontalCollision || wallHeight <= MAX_WALL_HEIGHT);
            double boost = computeClimbBoost(clusterSize, blocked, wallHeight, mob.getY() - stat.minBaseY());
            if (boost > 0.0) {
                Vec3 vel = mob.getDeltaMovement();
                mob.setDeltaMovement(vel.x * 0.5 + norm.x * 0.16, Math.max(vel.y, boost), vel.z * 0.5 + norm.z * 0.16);
                mob.hurtMarked = true;
                mob.fallDistance = 0.0F;
                boostedPerBucket.merge(selfKey, 1, Integer::sum);

                long regionKey = bucketKey(bx >> 1, by, bz >> 1);
                if (alertedRegions.add(regionKey)) {
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            mob.getX(), mob.getY() + 0.6, mob.getZ(),
                            3, 0.4, 0.3, 0.4, 0.015);
                    level.sendParticles(ParticleTypes.CRIMSON_SPORE,
                            mob.getX(), mob.getY() + 0.85, mob.getZ(),
                            4, 0.45, 0.35, 0.45, 0.02);
                    level.sendParticles(ParticleTypes.CLOUD,
                            mob.getX(), mob.getY() + 0.45, mob.getZ(),
                            2, 0.3, 0.2, 0.3, 0.01);
                    if (antiPileTargetPriority(clusterSize) > 0) {
                        AABB defenseBox = mob.getBoundingBox().inflate(24.0);
                        int alerted = 0;
                        for (var soldier : level.getEntitiesOfClass(MilitarySoldier.class, defenseBox,
                                s -> s.isAlive() && s.tacticsAvailable() && !s.isPassenger())) {
                            if (soldier.validTarget(mob) && soldier.hasLineOfSight(mob)) {
                                soldier.setTarget(mob);
                                if (++alerted >= 4) break;
                            }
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
