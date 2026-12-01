package com.codex.blacklight.military;

import com.codex.blacklight.entity.BlackwatchSquadSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import com.codex.blacklight.military.vehicle.VehicleKinematics;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Short-lived & tactical Defilade cover intent. Scans blocks and vehicle wrecks without unbudgeted pathing. */
public final class MilitaryCover {
    public enum CoverType { NONE, FULL_WALL, CORNER_PEEK, CHEST_DEFILADE }
    public static final double COVER_RAY_MAX_DIST = 3.0;
    public static final double COVER_RAY_MAX_DIST_SQ = COVER_RAY_MAX_DIST * COVER_RAY_MAX_DIST;
    public static final int CANDIDATE_BUDGET_PER_SCAN = 24;

    private static final int[][] CANDIDATE_OFFSETS = buildCandidateOffsets();
    private static long totalCandidatesEvaluated;
    private static long totalRayClips;
    private static long totalVehicleQueries;
    private static long totalScanTicks;

    public record Metrics(long candidatesEvaluated, long rayClips, long vehicleQueries, long scanTicks) {}

    public static Metrics metricsSnapshot() {
        return new Metrics(totalCandidatesEvaluated, totalRayClips, totalVehicleQueries, totalScanTicks);
    }

    public static void resetMetricsForTest() {
        totalCandidatesEvaluated = 0;
        totalRayClips = 0;
        totalVehicleQueries = 0;
        totalScanTicks = 0;
    }

    public static int totalCandidateRingSize() { return CANDIDATE_OFFSETS.length; }

    /** Clamp cover raycasts and vehicle cover queries strictly to the effective 3-block Defilade check reach. */
    public static Vec3 clampRayToCoverReach(Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        double lenSq = delta.lengthSqr();
        if (lenSq <= COVER_RAY_MAX_DIST_SQ || lenSq < 1.0e-9) return to;
        return from.add(delta.scale(COVER_RAY_MAX_DIST / Math.sqrt(lenSq)));
    }

    private static int[][] buildCandidateOffsets() {
        var list = new ArrayList<int[]>();
        for (int x = -6; x <= 6; x += (Math.abs(x) <= 3 ? 1 : 3)) {
            for (int z = -6; z <= 6; z += (Math.abs(z) <= 3 ? 1 : 3)) {
                if (x == 0 && z == 0) continue;
                if (Math.abs(x) <= 3 && Math.abs(z) <= 3 && ((x + z) & 1) != 0) continue;
                for (int y : new int[]{0, 1, -1}) {
                    list.add(new int[]{x, y, z});
                }
            }
        }
        list.sort(Comparator.comparingInt((int[] o) -> o[0] * o[0] + o[2] * o[2])
                .thenComparingInt(o -> Math.abs(o[1]))
                .thenComparingInt(o -> o[0])
                .thenComparingInt(o -> o[2]));
        return list.toArray(int[][]::new);
    }

    private record Claim(Vec3 feet,long until){}
    private static final Map<ServerLevel,Map<UUID,Claim>> CLAIMS=new WeakHashMap<>();
    private final MilitarySoldier soldier;
    private final Set<BlockPos> rejected=new HashSet<>();
    private BlockPos destination;private Vec3 threat;private UUID target;
    private CoverType coverType=CoverType.NONE;
    private long observedAt,selectedAt,nextScan,progressAt;private double bestDistance;private boolean planned,arrived;
    private int selections,replans;
    private int scanCursor;
    private BlockPos pendingBest;
    private double pendingBestScore = Double.POSITIVE_INFINITY;
    private CoverType pendingBestKind = CoverType.NONE;
    public MilitaryCover(MilitarySoldier soldier){this.soldier=soldier;}
    public BlockPos destination(){return destination;}
    public Vec3 lastThreat(){return threat;}
    public boolean arrived(){return arrived;}
    public CoverType coverType(){return coverType;}
    public int selections(){return selections;}public int replans(){return replans;}
    private void resetPendingScan(){scanCursor=0;pendingBest=null;pendingBestScore=Double.POSITIVE_INFINITY;pendingBestKind=CoverType.NONE;}
    public void clear(){
        release();if(destination!=null)soldier.getNavigation().stop();
        destination=null;threat=null;target=null;coverType=CoverType.NONE;rejected.clear();observedAt=selectedAt=nextScan=progressAt=0;planned=arrived=false;
        resetPendingScan();
    }
    private void release(){if(soldier.level() instanceof ServerLevel level){var claims=CLAIMS.get(level);if(claims!=null)claims.remove(soldier.getUUID());}}
    private void reject(long now){
        if(destination!=null)rejected.add(destination);release();destination=null;planned=arrived=false;nextScan=now;replans++;soldier.getNavigation().stop();
    }
    private static Map<UUID,Claim> claims(ServerLevel level){
        var claims=CLAIMS.computeIfAbsent(level,ignored->new HashMap<>());long now=level.getGameTime();
        claims.entrySet().removeIf(e->e.getValue().until()<now||!(level.getEntity(e.getKey()) instanceof MilitarySoldier s)||!s.tacticsAvailable());return claims;
    }
    private boolean free(Map<UUID,Claim> claims,Vec3 feet){
        for(var entry:claims.entrySet())if(!entry.getKey().equals(soldier.getUUID())&&entry.getValue().feet().distanceToSqr(feet)<2.25)return false;
        return true;
    }
    private boolean standing(ServerLevel level,Vec3 feet){
        var box=soldier.getDimensions(Pose.STANDING).makeBoundingBox(feet);var below=BlockPos.containing(feet.add(0,-.05,0));
        return VehicleKinematics.loaded(level,box.inflate(1))&&level.getWorldBorder().isWithinBounds(box)
                &&BlackwatchSquadSystem.withinTerritory(soldier,feet)&&level.getBlockState(below).isFaceSturdy(level,below,Direction.UP)
                &&!level.containsAnyLiquid(box)&&level.noCollision(soldier,box)
                &&level.getEntitiesOfClass(LivingEntity.class,box.inflate(.15),e->e!=soldier&&e.isAlive()).isEmpty();
    }
    /** Pure cover quality bonus used by Defilade 3-state selection and unit tests. */
    public static double coverQualityBonus(CoverType type) {
        return switch (type) {
            case CHEST_DEFILADE -> 30.0;
            case CORNER_PEEK -> 20.0;
            case FULL_WALL -> 10.0;
            case NONE -> 0.0;
        };
    }

    private boolean rayBlocked(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 end = clampRayToCoverReach(from, to);
        if (!VehicleDamageBridge.loaded(level, from, end)) return false;
        totalRayClips++;
        var hit = level.clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, soldier));
        if (hit.getType() == HitResult.Type.BLOCK && from.distanceToSqr(hit.getLocation()) <= COVER_RAY_MAX_DIST_SQ) return true;
        // Destroyed or stationary military vehicles within the clamped 3-block cover segment act as real Defilade cover.
        totalVehicleQueries++;
        var segBox = new AABB(from, end).inflate(0.5);
        for (var veh : level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class, segBox,
                v -> v.health() <= 0 || v.getDeltaMovement().horizontalDistanceSqr() < 0.01)) {
            if (veh.getBoundingBox().clip(from, end).filter(p -> from.distanceToSqr(p) <= COVER_RAY_MAX_DIST_SQ).isPresent()) return true;
        }
        return false;
    }

    private CoverType classifyCover(ServerLevel level, Vec3 feet) {
        if (threat == null) return CoverType.NONE;
        Vec3 chest = feet.add(0, 0.85, 0);
        Vec3 eye = feet.add(0, Math.max(1.6, soldier.getEyeHeight()), 0);
        boolean chestBlocked = rayBlocked(level, chest, threat);
        boolean eyeBlocked = rayBlocked(level, eye, threat);
        if (chestBlocked && !eyeBlocked) return CoverType.CHEST_DEFILADE;
        if (eyeBlocked) {
            Vec3 toThreat = threat.subtract(eye).multiply(1, 0, 1);
            if (toThreat.lengthSqr() > 0.04) {
                Vec3 side = new Vec3(-toThreat.z, 0, toThreat.x).normalize();
                if (!rayBlocked(level, eye.add(side), threat) || !rayBlocked(level, eye.subtract(side), threat)) {
                    return CoverType.CORNER_PEEK;
                }
            }
            return CoverType.FULL_WALL;
        }
        return CoverType.NONE;
    }

    private boolean shielded(ServerLevel level, Vec3 feet) {
        return classifyCover(level, feet) != CoverType.NONE;
    }
    private boolean observe(LivingEntity enemy,long now){
        if(!enemy.getUUID().equals(target)){clear();target=enemy.getUUID();}
        Vec3 seen=null;long at=0;
        if(soldier.hasLineOfSight(enemy)){seen=enemy.getEyePosition();at=now;}
        else {var contact=BlackwatchSquadSystem.contact(soldier).filter(c->c.target().equals(enemy.getUUID()));if(contact.isPresent()){seen=BlackwatchSquadSystem.vector(contact.get().position()).add(0,1.5,0);at=contact.get().observedAt();}}
        if(seen!=null&&at>=observedAt){
            if(threat!=null&&threat.distanceToSqr(seen)>9){rejected.clear();nextScan=0;resetPendingScan();}
            threat=seen;observedAt=at;
        }
        return threat!=null&&now-observedAt<com.codex.blacklight.entity.BlackwatchSquad.CONTACT_TICKS;
    }
    /** True owns the movement intent, including while its FIFO path job is still waiting. */
    public boolean move(LivingEntity enemy){
        if(!(soldier.level() instanceof ServerLevel level)||!soldier.tacticsAvailable()||!soldier.validTarget(enemy)){clear();return false;}
        long now=level.getGameTime();if(!observe(enemy,now)){clear();return false;}
        var claims=claims(level);
        if(destination!=null&&((now+soldier.getId())%4==0||!arrived)){var feet=Vec3.atBottomCenterOf(destination);if(!standing(level,feet)||!free(claims,feet)||!shielded(level,feet))reject(now);}
        if(destination==null){
            if(now<nextScan)return false;
            totalScanTicks++;
            int evaluated = 0;
            int total = CANDIDATE_OFFSETS.length;
            BlockPos origin = soldier.blockPosition();
            while (scanCursor < total && evaluated < CANDIDATE_BUDGET_PER_SCAN) {
                int[] off = CANDIDATE_OFFSETS[scanCursor++];
                evaluated++;
                totalCandidatesEvaluated++;
                var point = origin.offset(off[0], off[1], off[2]);
                if (rejected.contains(point)) continue;
                var feet = Vec3.atBottomCenterOf(point);
                if (!free(claims, feet) || !standing(level, feet)) continue;
                CoverType kind = classifyCover(level, feet);
                if (kind == CoverType.NONE) continue;
                double cost = feet.distanceToSqr(soldier.position()) + Math.abs(off[1]) * 2.0 - coverQualityBonus(kind);
                if (cost < pendingBestScore) {
                    pendingBest = point;
                    pendingBestScore = cost;
                    pendingBestKind = kind;
                }
            }
            if (pendingBest != null && (pendingBestKind == CoverType.CHEST_DEFILADE || scanCursor >= total)) {
                destination = pendingBest;
                coverType = pendingBestKind;
                resetPendingScan();
                nextScan = now + 14;
                selections++;selectedAt=progressAt=now;bestDistance=Double.POSITIVE_INFINITY;planned=arrived=false;
            } else if (scanCursor >= total) {
                resetPendingScan();
                nextScan = now + 14;
                return false;
            } else {
                // Continue next 24-candidate slice shortly without stalling the whole server tick.
                nextScan = now + 4;
                return false;
            }
        }
        Vec3 feet=Vec3.atBottomCenterOf(destination);claims.put(soldier.getUUID(),new Claim(feet,now+20));
        soldier.getLookControl().setLookAt(threat.x,threat.y,threat.z,30,30);
        double distance=feet.distanceToSqr(soldier.position());
        if(distance<.64&&shielded(level,soldier.position())){arrived=true;soldier.getNavigation().stop();return true;}
        if(distance+.05<bestDistance){bestDistance=distance;progressAt=now;}
        if(planned&&now-progressAt>=30){reject(now);return true;}
        MilitaryFormationSystem.navigateExact(soldier,destination,1.15);
        var result=MilitaryFormationSystem.lastPlan(soldier).filter(r->r.at()>=selectedAt&&r.requested().distanceToSqr(feet)<.001);
        if(result.isPresent()){
            if(!result.get().reachable()){reject(now);return true;}
            if(!planned){planned=true;progressAt=now;}
        }
        return true;
    }
}
