package com.codex.blacklight.city;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.ReconFireNet;
import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * World War Z / Prototype-grade Physical Zombie Pyramid Climbing, Blast Avalanche & Helicopter Cling Drag-Down:
 * - Density-tiered zombie pyramid climbing up 3 / 6 / 9 / 12-block walls with continuous inter-tick climb sustain
 *   so climbers genuinely scale full height and vault crests (hard-capped at 12 blocks).
 * - Explosives blasting climbing zombies trigger a kinetic pyramid avalanche that tumbles peers off the wall.
 * - Low-hovering BlackwatchHelicopters (< 14m or over a climbing pyramid) are physically leaped onto and gripped
 *   along exterior skids by up to 6 infected/Hunters (pure volatile tracking, zero orphan NBT), dragging lift,
 *   denting airframes, sparking metal, and forcing pilots to whip-turn / dive-accelerate / shoot clingers off.
 */
@EventBusSubscriber(modid = "blacklight")
public final class BodyPileClimbSystem {
    public record LowHoverRisk(float damage, boolean shouldAbort) {}
    public record MobPoint(int id, double x, double y, double z) {}
    private record WallClusterStat(int count, double minBaseY, int fullWallHeight, BlockState wallState) {}
    private record ActiveClimber(double boostVy, double pushX, double pushZ, double maxY, long expiresAt) {}

    public static final int MIN_CLUSTER_SIZE = 5;
    public static final int MIN_WALL_HEIGHT = 1;
    public static final int MAX_WALL_HEIGHT = 3;
    public static final int WWZ_MAX_WALL_HEIGHT = 12;
    public static final double MAX_CLIMB_HEIGHT_ABOVE_BASE = 3.5;
    public static final double WWZ_MAX_CLIMB_HEIGHT_ABOVE_BASE = 12.5;
    public static final int HORIZONTAL_BUCKET_STRIDE = 3;
    public static final double CLUSTER_HORIZONTAL_RADIUS = 2.5;
    public static final double CLUSTER_HORIZONTAL_RADIUS_SQ = CLUSTER_HORIZONTAL_RADIUS * CLUSTER_HORIZONTAL_RADIUS;
    public static final double WWZ_CLUSTER_RADIUS = 3.6;
    public static final double WWZ_CLUSTER_RADIUS_SQ = WWZ_CLUSTER_RADIUS * WWZ_CLUSTER_RADIUS;
    public static final double CLIMB_VY_BOOST = 0.28;
    public static final double WWZ_TALL_CLIMB_VY_BOOST = 0.36;
    public static final int ANTI_PILE_PRIORITY_BONUS = 40;
    public static final float HELI_MAX_HEALTH = 360.0F;
    public static final int MAX_HELI_CLINGERS = 6;
    public static final String TAG_CLIMBING_UNTIL = "BlacklightWwzClimbUntil";
    public static final String TAG_CLING_HELI = "BlacklightWwzClingHeli";
    private static final String TAG_CLING_NO_GRAVITY = "BlacklightWwzClingNoGrav";

    private static final DustParticleOptions CRIMSON_BIOMASS =
            new DustParticleOptions(new Vector3f(0.68F, 0.06F, 0.08F), 1.35F);
    private static final DustParticleOptions DARK_ICHOR =
            new DustParticleOptions(new Vector3f(0.18F, 0.03F, 0.04F), 1.65F);

    // Exterior stub-wing, cabin-door rail & elevated tail-boom offsets matched to 1.42x VehicleDisplayScale.HELICOPTER!
    private static final double[][] HELI_CLING_OFFSETS = {
            {-3.32,  0.34,  1.78}, // port rocket-pod / stub-wing hang (scaled 1.42x)
            { 3.32,  0.34,  1.78}, // starboard rocket-pod / stub-wing hang
            {-2.78,  0.24, -0.64}, // port cabin doorway rail grip
            { 2.78,  0.24, -0.64}, // starboard cabin doorway rail grip
            {-1.12,  1.42, -5.82}, // mid tail-boom port flank grip
            { 1.06,  1.76, -7.46}  // aft tail-boom starboard grip ahead of tail rotor
    };

    private static double[] clingerLocalOffset(int slotIndex, Mob mob) {
        double[] base = HELI_CLING_OFFSETS[slotIndex % HELI_CLING_OFFSETS.length];
        if (mob instanceof BlacklightHunter) {
            // Bulky ~2.4m-tall Hunters hang cleanly OUTBOARD and BELOW stub-wings/door rails/tail-boom
            // so raised claws grip undersides without embedding their torso inside weapon pods or hull!
            int s = slotIndex % HELI_CLING_OFFSETS.length;
            double extraX = (s <= 1) ? 0.95 : (s <= 3 ? 0.72 : 0.62);
            double dropY = (s <= 1) ? -0.92 : (s <= 3 ? -0.88 : -0.95);
            double zShift = (s <= 1) ? -0.35 : 0.0;
            return new double[]{
                    base[0] + Math.signum(base[0]) * extraX,
                    base[1] + dropY,
                    base[2] + zShift
            };
        }
        return base;
    }

    private static final class ClingerSlot {
        final UUID mobId;
        final int slotIndex;
        final long attachedAt;
        int whipTicks;

        ClingerSlot(UUID mobId, int slotIndex, long attachedAt) {
            this.mobId = mobId;
            this.slotIndex = slotIndex;
            this.attachedAt = attachedAt;
        }
    }

    // 100% volatile in-memory state: zero orphan NBT across save/reload or chunk unloads!
    private static final Map<ServerLevel, Map<UUID, List<ClingerSlot>>> HELI_CLINGERS = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, UUID>> CLINGER_TO_HELI = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, ActiveClimber>> ACTIVE_CLIMBERS = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, Long>> AVALANCHE_COOLDOWNS = new WeakHashMap<>();

    private static int lastEntityQueryCount;
    private static int lastCandidateMobCount;

    private BodyPileClimbSystem() {}

    public static void resetCounters() {
        lastEntityQueryCount = 0;
        lastCandidateMobCount = 0;
    }

    public static int lastEntityQueryCount() { return lastEntityQueryCount; }
    public static int lastCandidateMobCount() { return lastCandidateMobCount; }

    /** Pure headless-testable WWZ density tier -> max climbable wall height in blocks (preserves 5..11 -> 3 blocks). */
    public static int maxWallHeightForCluster(int clusterSize) {
        if (clusterSize < MIN_CLUSTER_SIZE) return 0;
        if (clusterSize < 12) return MAX_WALL_HEIGHT;
        if (clusterSize < 22) return 6;
        if (clusterSize < 35) return 9;
        return WWZ_MAX_WALL_HEIGHT;
    }

    /** Pure headless-testable WWZ density tier -> max climb height above pile base in meters. */
    public static double maxClimbHeightForCluster(int clusterSize) {
        int maxWall = maxWallHeightForCluster(clusterSize);
        return maxWall <= 0 ? 0.0 : maxWall + 0.5;
    }

    /** Pure headless-testable downward vertical drag factor exerted by zombies clinging to a helicopter. */
    public static double computeClingerDrag(int clingerCount) {
        if (clingerCount <= 0) return 0.0;
        return Math.min(0.11, clingerCount * 0.018);
    }

    /** Pure headless-testable high-G evasive shake-off test reachable by real helicopter flight limits (2.5-3.0 deg/t). */
    public static boolean shouldShakeOffClinger(double heliSpeed, float yawRateDeg, int clingAgeTicks) {
        if (clingAgeTicks < 15) return false;
        float absYaw = Math.abs(yawRateDeg);
        return heliSpeed >= 0.56 || (absYaw >= 2.2F && heliSpeed >= 0.22) || absYaw >= 11.0F;
    }

    /** Pure headless-testable pyramid avalanche gate on explosive hits. */
    public static boolean shouldTriggerAvalanche(boolean isExplosion, boolean targetClimbing, float damage) {
        return isExplosion && targetClimbing && damage >= 3.0F;
    }

    /** Pure headless-testable helicopter grab phase/altitude eligibility (also allows low-hovering/grounded IDLE helicopters < 10m). */
    public static boolean canGrabHelicopterPhase(boolean terminalPhase, boolean isIdle,
                                                 double altitudeAboveGround, boolean creativePilot) {
        if (terminalPhase || creativePilot) return false;
        if (isIdle) return altitudeAboveGround < 10.0;
        return true;
    }

    /** True when entity {@code mob} is physically clinging to {@code heli} (exempts it from helicopter self-collision). */
    public static boolean isClingingTo(Entity mob, BlackwatchHelicopter heli) {
        if (mob == null || heli == null) return false;
        if (!(mob.level() instanceof ServerLevel sl)) return false;
        var rev = CLINGER_TO_HELI.get(sl);
        return rev != null && heli.getUUID().equals(rev.get(mob.getUUID()));
    }

    /** True when entity {@code mob} is currently clinging to any helicopter in its ServerLevel. */
    public static boolean isClingingAny(Entity mob) {
        if (mob == null || !(mob.level() instanceof ServerLevel sl)) return false;
        var rev = CLINGER_TO_HELI.get(sl);
        return rev != null && rev.containsKey(mob.getUUID());
    }

    /** Active clinger count currently weighing down {@code heliId} in {@code level}. */
    public static int clingerCount(ServerLevel level, UUID heliId) {
        if (level == null || heliId == null) return 0;
        var map = HELI_CLINGERS.get(level);
        if (map == null) return 0;
        var list = map.get(heliId);
        return list == null ? 0 : list.size();
    }

    private static void restoreClingerGravity(Entity entity) {
        if (entity == null) return;
        if (entity.getPersistentData().getBoolean(TAG_CLING_NO_GRAVITY)) {
            if (!entity.getPersistentData().hasUUID("GreeneMoltOwner")) {
                entity.setNoGravity(false);
            }
            entity.getPersistentData().remove(TAG_CLING_NO_GRAVITY);
        }
        entity.getPersistentData().remove(TAG_CLING_HELI);
    }

    /** Cleanly releases all zombies clinging to a helicopter (e.g. on crash/removal), flinging them outward. */
    public static void releaseClingers(ServerLevel level, UUID heliId, boolean flingOutward) {
        if (level == null || heliId == null) return;
        var map = HELI_CLINGERS.get(level);
        if (map == null) return;
        var list = map.remove(heliId);
        if (list == null || list.isEmpty()) return;
        var rev = CLINGER_TO_HELI.get(level);
        Entity heli = level.getEntity(heliId);
        Vec3 center = heli != null ? heli.position() : null;
        for (var slot : list) {
            if (rev != null) rev.remove(slot.mobId);
            Entity raw = level.getEntity(slot.mobId);
            if (raw != null) {
                restoreClingerGravity(raw);
                if (flingOutward && raw instanceof LivingEntity mob && mob.isAlive()) {
                    Vec3 out = center != null ? mob.position().subtract(center).multiply(1, 0, 1) : Vec3.ZERO;
                    if (out.lengthSqr() < 1e-3) out = new Vec3(1, 0, 0);
                    out = out.normalize();
                    mob.setDeltaMovement(out.x * 0.55, 0.22, out.z * 0.55);
                    mob.hurtMarked = true;
                }
            }
        }
    }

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

    /** Pure deterministic WWZ density-tiered climb impulse calculator (100% compatible with legacy 5..11 -> 3-block tests!). */
    public static double computeClimbBoost(int clusterSize, boolean blockedByWall, int wallHeightBlocks, double heightAboveBase) {
        if (!blockedByWall || wallHeightBlocks < MIN_WALL_HEIGHT) return 0.0;
        int allowedWall = maxWallHeightForCluster(clusterSize);
        if (allowedWall <= 0 || wallHeightBlocks > allowedWall) return 0.0;
        double maxClimb = Math.min(maxClimbHeightForCluster(clusterSize), wallHeightBlocks + 1.5);
        if (heightAboveBase > maxClimb) return 0.0;
        return wallHeightBlocks <= MAX_WALL_HEIGHT ? CLIMB_VY_BOOST : WWZ_TALL_CLIMB_VY_BOOST;
    }

    /** Pure anti-pile soldier target priority bonus (+40 for barricade stack, +80 for towering WWZ pyramid). */
    public static int antiPileTargetPriority(int clusterSize) {
        if (clusterSize >= 22) return ANTI_PILE_PRIORITY_BONUS * 2;
        return clusterSize >= MIN_CLUSTER_SIZE ? ANTI_PILE_PRIORITY_BONUS : 0;
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        Entity e = event.getEntity();
        if (e.getPersistentData().getBoolean(TAG_CLING_NO_GRAVITY) && !isClingingAny(e)) {
            restoreClingerGravity(e);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (var entry : HELI_CLINGERS.entrySet()) {
            ServerLevel sl = entry.getKey();
            if (sl == null) continue;
            for (var list : entry.getValue().values()) {
                for (var slot : list) {
                    restoreClingerGravity(sl.getEntity(slot.mobId));
                }
            }
        }
        HELI_CLINGERS.clear();
        CLINGER_TO_HELI.clear();
        ACTIVE_CLIMBERS.clear();
        AVALANCHE_COOLDOWNS.clear();
    }

    /** Prototype-grade Blast Pyramid Avalanche: explosives hitting a climbing zombie collapse surrounding climbers off the wall! */
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof BlacklightCommonInfected victim)) return;
        if (!(victim.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        var climbers = ACTIVE_CLIMBERS.get(level);
        boolean climbing = victim.getPersistentData().getLong(TAG_CLIMBING_UNTIL) >= now
                || (climbers != null && climbers.containsKey(victim.getUUID()));
        if (!shouldTriggerAvalanche(event.getSource().is(DamageTypeTags.IS_EXPLOSION), climbing, event.getNewDamage())) {
            return;
        }
        victim.getPersistentData().remove(TAG_CLIMBING_UNTIL);
        if (climbers != null) climbers.remove(victim.getUUID());

        var cdMap = AVALANCHE_COOLDOWNS.computeIfAbsent(level, k -> new HashMap<>());
        long regKey = bucketKey(victim.getBlockX() >> 2, victim.getBlockY() >> 2, victim.getBlockZ() >> 2);
        if (cdMap.getOrDefault(regKey, 0L) > now) return;
        cdMap.put(regKey, now + 15L);
        if (cdMap.size() > 64) cdMap.entrySet().removeIf(e -> e.getValue() <= now);

        Vec3 epic = victim.position();
        int tumbled = 0;
        for (var peer : level.getEntitiesOfClass(BlacklightCommonInfected.class, new AABB(epic, epic).inflate(4.5),
                m -> m != victim && m.isAlive() && !m.isNoAi() && !m.isPassenger()
                        && !isClingingAny(m)
                        && !ConsumeControl.ownsMotion(m) && !ImpactControl.stunned(m)
                        && (m.getPersistentData().getLong(TAG_CLIMBING_UNTIL) >= now
                        || (climbers != null && climbers.containsKey(m.getUUID()))))) {
            peer.getPersistentData().remove(TAG_CLIMBING_UNTIL);
            if (climbers != null) climbers.remove(peer.getUUID());
            Vec3 away = peer.position().subtract(epic).multiply(1, 0, 1);
            if (away.lengthSqr() < 1e-3) away = new Vec3(0.5, 0, 0.5);
            away = away.normalize();
            peer.setDeltaMovement(away.x * 0.62, -0.35, away.z * 0.62);
            peer.hurtMarked = true;
            if (++tumbled >= 16) break;
        }
        if (tumbled > 0) {
            level.sendParticles(CRIMSON_BIOMASS, epic.x, epic.y + 1.0, epic.z, 18, 1.4, 1.1, 1.4, 0.08);
            level.sendParticles(DARK_ICHOR, epic.x, epic.y + 0.8, epic.z, 12, 1.2, 0.9, 1.2, 0.06);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, epic.x, epic.y + 1.0, epic.z, 10, 1.2, 0.8, 1.2, 0.04);
            level.playSound(null, victim.blockPosition(), SoundEvents.GENERIC_BIG_FALL, SoundSource.HOSTILE, 1.35F, 0.72F);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();

        // 1. 20Hz smooth physical positioning, hull-tearing & shake-off for active helicopter clingers
        tickHelicopterClingers(level, now);

        // 2. Inter-pulse continuous pyramid climb sustain (every 3 ticks) so vanilla gravity never resets climbers to base
        if (now % 3L == 0L) {
            tickActiveClimbers(level, now);
        }

        // 3. 4Hz helicopter grab/leap scan over low-hovering helicopters
        if (now % 5L == 0L && !level.players().isEmpty()) {
            scanHelicopterGrabs(level, now);
        }

        // 4. 4Hz WWZ Zombie Pyramid Climb across merged player boxes
        if (now % 5L != 2L || level.players().isEmpty()) return;

        var rawBoxes = new ArrayList<AABB>(level.players().size());
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            rawBoxes.add(player.getBoundingBox().inflate(64.0, 28.0, 64.0));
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
                    m -> m.isAlive() && !m.isNoAi() && !m.isPassenger() && m.getTarget() != null
                            && !isClingingAny(m)
                            && !ConsumeControl.ownsMotion(m) && !ImpactControl.stunned(m))) {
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

        var activeMap = ACTIVE_CLIMBERS.computeIfAbsent(level, k -> new HashMap<>());
        var alertedRegions = new java.util.HashSet<Long>();
        var boostedPerBucket = new HashMap<Long, Integer>();
        var columnCache = new HashMap<Long, WallClusterStat>();

        for (var mob : allMobs) {
            var target = mob.getTarget();
            if (target == null || !target.isAlive()) continue;
            int bx = Math.floorDiv(mob.getBlockX(), HORIZONTAL_BUCKET_STRIDE);
            int by = Math.floorDiv(mob.getBlockY(), 4);
            int bz = Math.floorDiv(mob.getBlockZ(), HORIZONTAL_BUCKET_STRIDE);
            long selfKey = bucketKey(bx, by, bz);
            if (boostedPerBucket.getOrDefault(selfKey, 0) >= 6) continue;

            Vec3 dir = target.position().subtract(mob.position()).multiply(1, 0, 1);
            if (dir.lengthSqr() < 0.04) continue;
            Vec3 norm = dir.normalize();
            BlockPos aheadPos = BlockPos.containing(mob.getX() + norm.x * 1.15, Math.floor(mob.getY()), mob.getZ() + norm.z * 1.15);
            if (!level.hasChunkAt(aheadPos)) continue;

            // Require an actual wall surface ahead at foot or chest height (or right at the top lip)
            boolean wallAhead = !level.getBlockState(aheadPos).getCollisionShape(level, aheadPos).isEmpty()
                    || !level.getBlockState(aheadPos.above()).getCollisionShape(level, aheadPos.above()).isEmpty()
                    || !level.getBlockState(aheadPos.below()).getCollisionShape(level, aheadPos.below()).isEmpty();
            if (!wallAhead) continue;

            // Cache per horizontal column (wallX, wallZ, baseBucketY) so base-to-crest climbers measure the SAME full wall!
            long colKey = bucketKey(aheadPos.getX(), by >> 1, aheadPos.getZ());
            WallClusterStat stat = columnCache.get(colKey);
            if (stat == null) {
                double cx = aheadPos.getX() + 0.5;
                double cy = aheadPos.getY();
                double cz = aheadPos.getZ() + 0.5;
                int wbx = Math.floorDiv(aheadPos.getX(), HORIZONTAL_BUCKET_STRIDE);
                int wby = Math.floorDiv(aheadPos.getY(), 4);
                int wbz = Math.floorDiv(aheadPos.getZ(), HORIZONTAL_BUCKET_STRIDE);
                var neighborIds = new java.util.HashSet<Integer>();
                double minBaseY = Double.POSITIVE_INFINITY;
                // [-2..+2] at stride 3 covers >= 4.5m horizontal radius (fully encloses WWZ_CLUSTER_RADIUS = 3.6m!)
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -3; dy <= 1; dy++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            var list = buckets.get(bucketKey(wbx + dx, wby + dy, wbz + dz));
                            if (list == null) continue;
                            for (var other : list) {
                                double ox = other.getX() - cx;
                                double oz = other.getZ() - cz;
                                double oy = cy - other.getY();
                                if (ox * ox + oz * oz <= WWZ_CLUSTER_RADIUS_SQ
                                        && oy >= -3.5 && oy <= WWZ_MAX_CLIMB_HEIGHT_ABOVE_BASE) {
                                    if (neighborIds.add(other.getId()) && other.getY() < minBaseY) {
                                        minBaseY = other.getY();
                                    }
                                }
                            }
                        }
                    }
                }
                int count = neighborIds.size();
                if (!Double.isFinite(minBaseY)) minBaseY = cy;
                BlockPos trueWallBase = new BlockPos(aheadPos.getX(), Mth.floor(minBaseY), aheadPos.getZ());
                int fullWallHeight = measureWallHeight(level, trueWallBase);
                BlockState wallState = level.getBlockState(trueWallBase);
                stat = new WallClusterStat(count, minBaseY, fullWallHeight, wallState);
                columnCache.put(colKey, stat);
            }

            int clusterSize = stat.count();
            if (clusterSize < MIN_CLUSTER_SIZE) continue;
            int fullWallHeight = stat.fullWallHeight();
            double heightAboveBase = mob.getY() - stat.minBaseY();
            boolean atTopLip = level.getBlockState(aheadPos).getCollisionShape(level, aheadPos).isEmpty()
                    && !level.getBlockState(aheadPos.below()).getCollisionShape(level, aheadPos.below()).isEmpty()
                    && heightAboveBase >= Math.max(0.8, fullWallHeight - 0.5);
            boolean blocked = fullWallHeight >= MIN_WALL_HEIGHT
                    && (mob.horizontalCollision || atTopLip
                    || !level.getBlockState(aheadPos).getCollisionShape(level, aheadPos).isEmpty());
            double boost = computeClimbBoost(clusterSize, blocked, fullWallHeight, heightAboveBase);
            if (boost > 0.0) {
                boolean atCrest = heightAboveBase >= Math.max(0.8, fullWallHeight - 1.15);
                double fwdPush = atCrest ? 0.34 : 0.18;
                Vec3 vel = mob.getDeltaMovement();
                mob.setDeltaMovement(vel.x * 0.45 + norm.x * fwdPush, Math.max(vel.y, boost), vel.z * 0.45 + norm.z * fwdPush);
                mob.hurtMarked = true;
                mob.fallDistance = 0.0F;
                mob.getPersistentData().putLong(TAG_CLIMBING_UNTIL, now + 18L);
                if (activeMap.size() < 256) {
                    activeMap.put(mob.getUUID(), new ActiveClimber(
                            boost, norm.x * fwdPush, norm.z * fwdPush, stat.minBaseY() + fullWallHeight + 0.85, now + 10L));
                }
                boostedPerBucket.merge(selfKey, 1, Integer::sum);

                long regionKey = bucketKey(bx >> 1, by, bz >> 1);
                if (alertedRegions.add(regionKey)) {
                    if (!stat.wallState().isAir()) {
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, stat.wallState()),
                                mob.getX(), mob.getY() + 0.7, mob.getZ(),
                                clusterSize >= 12 ? 8 : 4, 0.55, 0.5, 0.55, 0.08);
                    }
                    level.sendParticles(CRIMSON_BIOMASS, mob.getX(), mob.getY() + 0.9, mob.getZ(),
                            clusterSize >= 12 ? 7 : 4, 0.5, 0.45, 0.5, 0.02);
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, mob.getX(), mob.getY() + 0.6, mob.getZ(),
                            3, 0.45, 0.35, 0.45, 0.015);
                    if (clusterSize >= 12 && Math.floorMod((now / 5L) + bx, 4L) == 0L) {
                        level.playSound(null, mob.blockPosition(), SoundEvents.ZOMBIE_AMBIENT, SoundSource.HOSTILE, 0.85F, 0.62F);
                        level.playSound(null, mob.blockPosition(), SoundEvents.STONE_HIT, SoundSource.HOSTILE, 0.75F, 0.75F);
                    }

                    int prio = antiPileTargetPriority(clusterSize);
                    if (prio > 0) {
                        int maxAlert = clusterSize >= 22 ? 8 : 4;
                        AABB defenseBox = mob.getBoundingBox().inflate(clusterSize >= 12 ? 32.0 : 24.0);
                        int alerted = 0;
                        UUID spotterId = null;
                        for (var soldier : level.getEntitiesOfClass(MilitarySoldier.class, defenseBox,
                                s -> s.isAlive() && !s.isTrafficCrew() && s.tacticsAvailable() && !s.isPassenger())) {
                            if (soldier.validTarget(mob) && soldier.hasLineOfSight(mob)) {
                                soldier.setTarget(mob);
                                if (spotterId == null) spotterId = soldier.getUUID();
                                if (++alerted >= maxAlert) break;
                            }
                        }
                        if (clusterSize >= 12 && alerted > 0 && spotterId != null) {
                            // Only broadcast onto ReconFireNet when a real military spotter visually spots the pyramid!
                            ReconFireNet.publish(level, mob, false, spotterId, 60);
                            ReconFireNet.publish(level, mob, true, spotterId, 60);
                        }
                    }
                }
            }
        }
    }

    /** Lightweight 6.7Hz vertical sustain on active climbers so vanilla MC gravity never drops them back to base mid-climb. */
    private static void tickActiveClimbers(ServerLevel level, long now) {
        var map = ACTIVE_CLIMBERS.get(level);
        if (map == null || map.isEmpty()) return;
        Iterator<Map.Entry<UUID, ActiveClimber>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var state = entry.getValue();
            if (state.expiresAt() < now) {
                it.remove();
                continue;
            }
            Entity raw = level.getEntity(entry.getKey());
            if (!(raw instanceof BlacklightCommonInfected mob) || !mob.isAlive() || mob.isRemoved()
                    || mob.isNoAi() || mob.isPassenger() || isClingingAny(mob)
                    || ConsumeControl.ownsMotion(mob) || ImpactControl.stunned(mob)
                    || mob.getY() >= state.maxY()) {
                it.remove();
                continue;
            }
            Vec3 vel = mob.getDeltaMovement();
            mob.setDeltaMovement(vel.x * 0.5 + state.pushX() * 0.65, Math.max(vel.y, state.boostVy()), vel.z * 0.5 + state.pushZ() * 0.65);
            mob.hurtMarked = true;
            mob.fallDistance = 0.0F;
        }
    }

    private static boolean isEligibleClinger(Mob m, BlackwatchHelicopter heli) {
        if (!(m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter)) return false;
        if (!m.isAlive() || m.isRemoved() || m.isNoAi() || m.isPassenger() || isClingingAny(m)) return false;
        if (ConsumeControl.ownsMotion(m) || ImpactControl.stunned(m)) return false;
        // Exempt AggregateFormation solid-body zombies so they never freeze helicopter collision sweeps
        if (m instanceof BlacklightCommonInfected ci && ci.aggregateSlot() >= 0) return false;
        // Exempt incapacitated / captive Hunters
        if (m instanceof BlacklightHunter h && (h.parasiteLocked() || h.isBeingConsumed() || h.isConsumeRemains()
                || h.getPersistentData().hasUUID("GreeneMoltOwner"))) {
            return false;
        }
        return swarmPermitsHelicopter(m, heli);
    }

    /** Respects SwarmController player-owned allegiance, PvP settings, and active HOLD/FOLLOW orders. */
    private static boolean swarmPermitsHelicopter(Mob m, BlackwatchHelicopter heli) {
        if (!SwarmController.bound(m)) return true;
        UUID heliOwnerId = heli.pilot().owner();
        if (heliOwnerId != null) {
            var order = SwarmController.order(m);
            UUID swarmOwnerId = order.hasUUID("Owner") ? order.getUUID("Owner")
                    : (m.level() instanceof ServerLevel sl ? com.codex.blacklight.swarm.SwarmRoster.get(sl).owner(m.getUUID()) : null);
            if (swarmOwnerId != null) {
                if (swarmOwnerId.equals(heliOwnerId)) return false;
                if (m.level() instanceof ServerLevel sl) {
                    if (!sl.getServer().isPvpAllowed()) return false;
                    ServerPlayer swarmOwner = sl.getServer().getPlayerList().getPlayer(swarmOwnerId);
                    ServerPlayer heliOwner = sl.getServer().getPlayerList().getPlayer(heliOwnerId);
                    if (swarmOwner == null || (heliOwner != null && !swarmOwner.canHarmPlayer(heliOwner))) {
                        return false;
                    }
                }
            }
        }
        boolean permittedPassenger = false;
        for (Entity passenger : heli.getPassengers()) {
            if (passenger instanceof ServerPlayer pilotPlayer && !SwarmController.permits(m, pilotPlayer)) {
                return false;
            }
            if (passenger instanceof LivingEntity living && SwarmController.permits(m, living)) {
                permittedPassenger = true;
            }
        }
        return permittedPassenger;
    }

    /** Scans low-hovering BlackwatchHelicopters for ground/pyramid-crest zombies leaping to grab the skids! */
    private static void scanHelicopterGrabs(ServerLevel level, long now) {
        var helis = BlackwatchHelicopter.activeIn(level);
        if (helis.isEmpty()) return;
        var map = HELI_CLINGERS.computeIfAbsent(level, k -> new HashMap<>());
        var rev = CLINGER_TO_HELI.computeIfAbsent(level, k -> new HashMap<>());

        for (var heli : helis) {
            if (heli.isRemoved() || heli.health() <= 0 || heli.isInvulnerable()) continue;
            var phase = heli.phase();
            boolean terminalPhase = phase == BlackwatchHelicopter.Phase.CRASH
                    || phase == BlackwatchHelicopter.Phase.RETURN
                    || phase == BlackwatchHelicopter.Phase.REARM
                    || phase == BlackwatchHelicopter.Phase.EMERGENCY_LAND
                    || phase == BlackwatchHelicopter.Phase.EXFIL
                    || phase == BlackwatchHelicopter.Phase.HIJACK
                    || phase == BlackwatchHelicopter.Phase.SPIN_UP;
            boolean creativePilot = heli.getPassengers().stream()
                    .anyMatch(e -> e instanceof Player p && (p.isCreative() || p.isSpectator()));
            double altAboveGround = measureDownwardGroundClearance(level, heli.blockPosition());
            if (!canGrabHelicopterPhase(terminalPhase, phase == BlackwatchHelicopter.Phase.IDLE,
                    altAboveGround, creativePilot)) {
                continue;
            }
            if (heli.getDeltaMovement().length() >= 0.52) continue;

            var list = map.computeIfAbsent(heli.getUUID(), k -> new ArrayList<>(MAX_HELI_CLINGERS));
            if (list.size() >= MAX_HELI_CLINGERS) continue;

            AABB grabZone = new AABB(
                    heli.getX() - 9.0, heli.getY() - 13.0, heli.getZ() - 9.0,
                    heli.getX() + 9.0, heli.getY() + 2.5, heli.getZ() + 9.0);
            var candidates = level.getEntitiesOfClass(Mob.class, grabZone, m -> isEligibleClinger(m, heli));
            if (candidates.size() < 4 && candidates.stream().noneMatch(BlacklightHunter.class::isInstance)) {
                if (list.isEmpty()) map.remove(heli.getUUID());
                continue;
            }

            Vec3 bellyTarget = heli.position().add(0, 0.35, 0);
            int leaps = 0;
            for (var mob : candidates) {
                if (list.size() >= MAX_HELI_CLINGERS || heli.isRemoved() || heli.health() <= 0
                        || heli.phase() == BlackwatchHelicopter.Phase.CRASH || map.get(heli.getUUID()) != list) {
                    break;
                }
                // LOS check prevents zombies inside sealed buildings from tele-latching through solid roofs!
                if (level.clip(new ClipContext(mob.getEyePosition(), bellyTarget,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob)).getType() != HitResult.Type.MISS) {
                    continue;
                }
                double distSq = mob.position().distanceToSqr(bellyTarget);
                if (distSq <= 4.0 * 4.0) {
                    int freeSlot = findFreeSlot(list, mob);
                    if (freeSlot >= 0) {
                        list.add(new ClingerSlot(mob.getUUID(), freeSlot, now));
                        rev.put(mob.getUUID(), heli.getUUID());
                        mob.getNavigation().stop();
                        mob.setTarget(null);
                        mob.setAggressive(false);
                        mob.setNoGravity(true);
                        mob.getPersistentData().putBoolean(TAG_CLING_NO_GRAVITY, true);
                        double[] off = clingerLocalOffset(freeSlot, mob);
                        Vec3 attachPos = heli.local(off[0], off[1], off[2]);
                        double wy = heli.onGround() ? Math.max(heli.getY(), attachPos.y) : attachPos.y;
                        if (level.getWorldBorder().isWithinBounds(attachPos.x, attachPos.z)) {
                            mob.setPos(attachPos.x, wy, attachPos.z);
                        }
                        mob.setDeltaMovement(heli.getDeltaMovement());
                        mob.setOnGround(false);
                        mob.hurtMarked = true;
                        mob.fallDistance = 0.0F;
                        heli.applyClingerDamage(mob, mob instanceof BlacklightHunter ? 6.0F : 3.0F, mob.position());
                        level.sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + 1.0, mob.getZ(), 8, 0.4, 0.3, 0.4, 0.16);
                        level.sendParticles(CRIMSON_BIOMASS, mob.getX(), mob.getY() + 0.9, mob.getZ(), 6, 0.35, 0.3, 0.35, 0.04);
                        level.playSound(null, heli.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.75F, 0.55F);
                        if (heli.isRemoved() || heli.health() <= 0 || heli.phase() == BlackwatchHelicopter.Phase.CRASH
                                || map.get(heli.getUUID()) != list) {
                            break;
                        }
                    }
                } else if (leaps < 3 && mob.getY() < heli.getY() + 0.5
                        && (mob.onGround() || mob.getPersistentData().getLong(TAG_CLIMBING_UNTIL) >= now)) {
                    Vec3 aim = bellyTarget.subtract(mob.position());
                    double hLen = Math.max(0.5, Math.hypot(aim.x, aim.z));
                    double leapY = Mth.clamp(0.50 + Math.max(0.0, aim.y) * 0.048, 0.50, 0.84);
                    mob.setDeltaMovement((aim.x / hLen) * 0.44, leapY, (aim.z / hLen) * 0.44);
                    mob.hurtMarked = true;
                    mob.fallDistance = -3.0F; // Cushion missed helicopter leaps against instant suicide fall damage
                    level.sendParticles(CRIMSON_BIOMASS, mob.getX(), mob.getY() + 0.5, mob.getZ(), 4, 0.3, 0.2, 0.3, 0.04);
                    leaps++;
                }
            }
            if (list.isEmpty() && map.get(heli.getUUID()) == list) {
                map.remove(heli.getUUID());
            }
        }
    }

    /** 20Hz physical pinning, hull-clawing, smoke/sparks, and high-G evasive shake-off for clinging zombies (CME-safe!). */
    private static void tickHelicopterClingers(ServerLevel level, long now) {
        var map = HELI_CLINGERS.get(level);
        if (map == null || map.isEmpty()) return;
        var rev = CLINGER_TO_HELI.computeIfAbsent(level, k -> new HashMap<>());

        // Snapshot heli UUIDs so releaseClingers() triggered on helicopter death NEVER throws CME!
        for (UUID heliId : List.copyOf(map.keySet())) {
            var list = map.get(heliId);
            if (list == null) continue;
            Entity rawHeli = level.getEntity(heliId);
            if (!(rawHeli instanceof BlackwatchHelicopter heli) || heli.isRemoved() || heli.health() <= 0
                    || heli.isInvulnerable()
                    || heli.phase() == BlackwatchHelicopter.Phase.CRASH
                    || heli.phase() == BlackwatchHelicopter.Phase.HIJACK
                    || heli.phase() == BlackwatchHelicopter.Phase.RETURN
                    || heli.phase() == BlackwatchHelicopter.Phase.REARM
                    || heli.phase() == BlackwatchHelicopter.Phase.EMERGENCY_LAND
                    || heli.phase() == BlackwatchHelicopter.Phase.EXFIL
                    || heli.getPassengers().stream().anyMatch(p -> p instanceof Player pl && (pl.isCreative() || pl.isSpectator()))) {
                for (var slot : list) {
                    rev.remove(slot.mobId);
                    restoreClingerGravity(level.getEntity(slot.mobId));
                }
                map.remove(heliId);
                continue;
            }

            double speed = heli.getDeltaMovement().length();
            float yawRate = Math.abs(Mth.wrapDegrees(heli.getYRot() - heli.yRotO));
            double yawRad = Math.toRadians(heli.getYRot());
            double cos = Math.cos(yawRad), sin = Math.sin(yawRad);
            int activeIdx = 0;

            Iterator<ClingerSlot> slotIt = list.iterator();
            while (slotIt.hasNext()) {
                var slot = slotIt.next();
                Entity rawMob = level.getEntity(slot.mobId);
                if (!(rawMob instanceof Mob mob) || !mob.isAlive() || mob.isRemoved() || mob.isPassenger() || mob.isNoAi()
                        || ConsumeControl.ownsMotion(mob) || ImpactControl.stunned(mob)
                        || (mob instanceof BlacklightCommonInfected ci && ci.aggregateSlot() >= 0)
                        || (mob instanceof BlacklightHunter h && (h.parasiteLocked() || h.isBeingConsumed() || h.isConsumeRemains()
                                || h.getPersistentData().hasUUID("GreeneMoltOwner")))
                        || !swarmPermitsHelicopter(mob, heli)) {
                    rev.remove(slot.mobId);
                    restoreClingerGravity(rawMob);
                    slotIt.remove();
                    continue;
                }
                int clingAge = (int) Math.max(0L, now - slot.attachedAt);
                if (yawRate >= 1.85F) slot.whipTicks++;
                else if (slot.whipTicks > 0) slot.whipTicks--;

                double[] off = clingerLocalOffset(slot.slotIndex, mob);
                Vec3 worldOff = heli.local(off[0], off[1], off[2]);
                double wx = worldOff.x;
                double wy = heli.onGround() ? Math.max(heli.getY(), worldOff.y) : worldOff.y;
                double wz = worldOff.z;
                BlockPos targetPos = BlockPos.containing(wx, wy + 0.8, wz);
                boolean wallScraped = !level.hasChunkAt(targetPos)
                        || !level.getWorldBorder().isWithinBounds(wx, wz)
                        || level.getBlockState(targetPos).isSuffocating(level, targetPos);

                // High-G climb/whip-turn shake-off, friendly gunfire, or scraping a skyscraper wall dislodges clingers!
                if (mob.hurtTime > 0 || wallScraped || slot.whipTicks >= 10
                        || shouldShakeOffClinger(speed, yawRate, clingAge)) {
                    rev.remove(slot.mobId);
                    restoreClingerGravity(mob);
                    double ox = off[0] * cos + off[2] * sin;
                    double oz = off[2] * cos - off[0] * sin;
                    double len = Math.max(0.5, Math.hypot(ox, oz));
                    mob.setDeltaMovement((ox / len) * 0.58, -0.18, (oz / len) * 0.58);
                    mob.hurtMarked = true;
                    level.sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + 0.8, mob.getZ(), 6, 0.3, 0.3, 0.3, 0.14);
                    slotIt.remove();
                    continue;
                }

                // Pin mob cleanly to exterior airframe slot with NoGravity (prevents client-side gravity sag!)
                if (!mob.isNoGravity()) {
                    mob.setNoGravity(true);
                    mob.getPersistentData().putBoolean(TAG_CLING_NO_GRAVITY, true);
                }
                mob.setPos(wx, wy, wz);
                mob.setDeltaMovement(heli.getDeltaMovement());
                mob.setOnGround(false);
                mob.hurtMarked = true;
                mob.fallDistance = 0.0F;
                // Face directly INWARD toward the helicopter hull/tail-boom centerline while clawing!
                Vec3 hullAxis = heli.local(0.0, off[1], off[2]);
                float inwardYaw = (float) Math.toDegrees(Math.atan2(-(hullAxis.x - wx), hullAxis.z - wz));
                mob.setYRot(inwardYaw);
                mob.setYBodyRot(inwardYaw);
                mob.setYHeadRot(inwardYaw);
                mob.setTarget(null);
                mob.setAggressive(false);
                mob.getNavigation().stop();

                boolean firstAlive = (activeIdx == 0);
                activeIdx++;
                if ((now + slot.slotIndex * 3L) % 20L == 0L) {
                    mob.swing(InteractionHand.MAIN_HAND, true);
                    float tearDmg = mob instanceof BlacklightHunter ? 5.5F : 2.5F;
                    heli.applyClingerDamage(mob, tearDmg, mob.position());
                    level.sendParticles(ParticleTypes.LAVA, wx, wy + 0.9, wz, 2, 0.25, 0.2, 0.25, 0.05);
                    level.sendParticles(ParticleTypes.CRIT, wx, wy + 0.9, wz, 4, 0.3, 0.25, 0.3, 0.12);
                    level.sendParticles(CRIMSON_BIOMASS, wx, wy + 0.7, wz, 4, 0.3, 0.25, 0.3, 0.02);
                    if (firstAlive) {
                        level.playSound(null, heli.blockPosition(), SoundEvents.IRON_GOLEM_HURT, SoundSource.HOSTILE, 0.95F, 0.58F);
                    }
                    // If applyClingerDamage crashed the helicopter and called releaseClingers(), stop immediately!
                    if (heli.isRemoved() || heli.health() <= 0F || heli.phase() == BlackwatchHelicopter.Phase.CRASH
                            || map.get(heliId) != list) {
                        break;
                    }
                }
            }

            if (map.get(heliId) != list) continue;
            if (list.isEmpty()) {
                map.remove(heliId);
            } else {
                if (now % 6L == 0L && list.size() >= 2) {
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, heli.getX(), heli.getY() + 2.4, heli.getZ(),
                            Math.min(5, list.size()), 0.9, 0.35, 0.9, 0.02);
                }
                if (now % 20L == 0L) {
                    for (Entity passenger : heli.getPassengers()) {
                        if (passenger instanceof ServerPlayer pilotPlayer && pilotPlayer.connection != null) {
                            pilotPlayer.displayClientMessage(
                                    Component.translatable("message.blacklight.wwz.heli_clingers", list.size()), true);
                        }
                    }
                }
            }
        }
    }

    /** Downward solid-block clearance scan (safe under roofs, bridges, Stadium canopies & ceilinged dimensions!). */
    private static double measureDownwardGroundClearance(ServerLevel level, BlockPos base) {
        for (int dy = 1; dy <= 12; dy++) {
            BlockPos p = base.below(dy);
            if (p.getY() <= level.getMinBuildHeight()) return 12.0;
            if (!level.hasChunkAt(p)) return 12.0;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) {
                return dy - 1.0;
            }
        }
        return 12.0;
    }

    private static int findFreeSlot(List<ClingerSlot> occupied, Mob mob) {
        // Assign bulky Hunters to wide outboard stub-wing / aft tail-boom slots first!
        int[] order = (mob instanceof BlacklightHunter)
                ? new int[]{0, 1, 4, 5, 2, 3}
                : new int[]{2, 3, 4, 5, 0, 1};
        for (int idx : order) {
            if (occupied.stream().noneMatch(s -> s.slotIndex == idx)) return idx;
        }
        return -1;
    }

    private static int measureWallHeight(ServerLevel level, BlockPos base) {
        int startOffset = 0;
        if (level.getBlockState(base).getCollisionShape(level, base).isEmpty()
                && !level.getBlockState(base.above()).getCollisionShape(level, base.above()).isEmpty()) {
            // Tolerate a 1-block recessed curb/gutter overhang at ground level
            startOffset = 1;
        }
        int h = 0;
        for (int dy = startOffset; dy <= WWZ_MAX_WALL_HEIGHT + 1; dy++) {
            BlockPos p = base.above(dy);
            if (level.isOutsideBuildHeight(p)) break;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) {
                h++;
            } else {
                break;
            }
        }
        return h > 0 ? startOffset + h : 0;
    }
}
