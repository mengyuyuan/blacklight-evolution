package com.codex.blacklight.military;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Defilade-inspired reactive soldier survivability & squad buddy-rescue system:
 * 1) Incapacitated downed state (< 25% HP, non-lethal hit) with buddy drag + covering fire + field triage,
 * 2) Reactive dive/vault away from grenades/rockets, burning doomed vehicles, and diving Alex Mercer / apex threats.
 */
@EventBusSubscriber(modid = "blacklight")
public final class CasualtyRescueSystem {
    public static final String DOWNED_UNTIL = "BlacklightDownedUntil";
    public static final String DOWNED_CD = "BlacklightDownedCd";
    public static final String RESCUER_UUID = "BlacklightRescuer";
    public static final String RESCUE_PROGRESS = "BlacklightRescueTicks";
    public static final String DODGE_CD = "BlacklightDodgeCd";
    public static final String DODGE_POSE_UNTIL = "BlacklightDodgePoseUntil";
    public static final String PENDING_STAND = "BlacklightPendingStand";

    public static final int DOWNED_DURATION_TICKS = 160;
    public static final int RESCUE_STABILIZE_TICKS = 50;
    public static final int DODGE_COOLDOWN_TICKS = 100;
    public static final int DODGE_POSE_TICKS = 22;

    private CasualtyRescueSystem() {}

    public static boolean isDowned(MilitarySoldier soldier) {
        if (soldier == null || !soldier.isAlive()) return false;
        return soldier.getPersistentData().getLong(DOWNED_UNTIL) > soldier.level().getGameTime();
    }

    /** Pure danger detector for diving threats and explosive blast zones. */
    public static boolean shouldReactiveDodge(double threatDistSq, double threatVy, boolean explosiveNearby,
                                              long now, long dodgeCooldownUntil) {
        if (now < dodgeCooldownUntil) return false;
        if (explosiveNearby && threatDistSq <= 6.5 * 6.5) return true;
        return threatVy < -0.55 && threatDistSq <= 10.5 * 10.5;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onSoldierDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof MilitarySoldier soldier) || soldier.level().isClientSide()) return;
        if (!soldier.isAlive() || soldier.isPassenger()) return;
        long now = soldier.level().getGameTime();
        var tag = soldier.getPersistentData();
        if (tag.getLong(DOWNED_UNTIL) > now || tag.getLong(DOWNED_CD) > now) return;
        // Never intercept lethal hits or consume executions; only enter downed state on non-fatal severe wounds.
        float hp = soldier.getHealth();
        if (hp > 1.5F && hp <= soldier.getMaxHealth() * 0.25F) {
            tag.putLong(DOWNED_UNTIL, now + DOWNED_DURATION_TICKS);
            tag.putLong(DOWNED_CD, now + 600);
            tag.putInt(RESCUE_PROGRESS, 0);
            tag.remove(RESCUER_UUID);
            soldier.cancelRadio();
            soldier.setPose(Pose.CROUCHING);
            soldier.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, DOWNED_DURATION_TICKS, 3, false, false));
            if (soldier.level() instanceof ServerLevel sl) {
                // Pop an immediate concealment smoke puff and distress flare on severe wound knockdown.
                sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, soldier.getX(), soldier.getY() + 0.5, soldier.getZ(), 5, 0.55, 0.25, 0.55, 0.015);
                sl.sendParticles(ParticleTypes.CLOUD, soldier.getX(), soldier.getY() + 0.4, soldier.getZ(), 4, 0.45, 0.2, 0.45, 0.015);
                sl.sendParticles(ParticleTypes.FLAME, soldier.getX(), soldier.getY() + 1.1, soldier.getZ(), 3, 0.12, 0.2, 0.12, 0.02);
                sl.playSound(null, soldier.blockPosition(), net.minecraft.sounds.SoundEvents.FIREWORK_ROCKET_LAUNCH,
                        net.minecraft.sounds.SoundSource.NEUTRAL, 0.35F, 1.55F);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSoldierDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof MilitarySoldier soldier) || soldier.level().isClientSide()) return;
        var tag = soldier.getPersistentData();
        tag.remove(DOWNED_UNTIL);
        tag.remove(RESCUE_PROGRESS);
        tag.remove(RESCUER_UUID);
        tag.remove(PENDING_STAND);
    }

    @SubscribeEvent
    public static void onSoldierTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof MilitarySoldier soldier) || !(soldier.level() instanceof ServerLevel level)) return;
        if (!soldier.isAlive() || soldier.isPassenger()) return;
        long now = level.getGameTime();
        if (isDowned(soldier)) {
            tickDownedSoldier(level, soldier, now);
            return;
        }
        var tag = soldier.getPersistentData();
        // Clean up expired downed state: unattended downed soldiers bleed out and die once (never stand up on timeout).
        boolean needsStand = tag.getBoolean(PENDING_STAND) && tag.getLong(DODGE_POSE_UNTIL) <= now;
        if (tag.contains(DOWNED_UNTIL) && tag.getLong(DOWNED_UNTIL) <= now) {
            tag.remove(DOWNED_UNTIL);
            tag.remove(RESCUE_PROGRESS);
            tag.remove(RESCUER_UUID);
            tag.remove(PENDING_STAND);
            soldier.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            float lethal = Math.max(soldier.getHealth() + 10.0F, soldier.getMaxHealth());
            soldier.hurt(level.damageSources().genericKill(), lethal);
            if (soldier.isAlive()) {
                soldier.kill();
            }
            return;
        }
        if (tag.contains(DODGE_POSE_UNTIL) && tag.getLong(DODGE_POSE_UNTIL) <= now) {
            tag.remove(DODGE_POSE_UNTIL);
            needsStand = true;
        }
        if (needsStand) {
            if (soldier.getPose() != Pose.CROUCHING || restoreStandingIfClear(level, soldier)) {
                tag.remove(PENDING_STAND);
            } else {
                tag.putBoolean(PENDING_STAND, true);
            }
        }
        int dodgeCadence = soldier.getTarget() != null ? 4 : 10;
        if ((soldier.tickCount + soldier.getId()) % dodgeCadence == 0 && soldier.tacticsAvailable()) {
            tryReactiveDodge(level, soldier, now);
        }
    }

    private static boolean restoreStandingIfClear(ServerLevel level, MilitarySoldier soldier) {
        AABB standBox = soldier.getDimensions(Pose.STANDING).makeBoundingBox(soldier.position());
        if (level.noCollision(soldier, standBox)) {
            soldier.setPose(Pose.STANDING);
            return true;
        }
        return false;
    }

    /** True only when both soldiers belong to the same faction and same non-null tactical squad (unitId). */
    public static boolean sameSquad(MilitarySoldier a, MilitarySoldier b) {
        if (a == null || b == null || a == b) return false;
        if (a.faction() != b.faction()) return false;
        var unitA = a.unitId();
        var unitB = b.unitId();
        return unitA != null && unitA.equals(unitB);
    }

    /** True only if the rescuer has an unobstructed physical line of sight to the downed soldier (never through walls). */
    public static boolean hasUnobstructedRescueAccess(ServerLevel level, MilitarySoldier ally, MilitarySoldier patient) {
        if (level == null || ally == null || patient == null || !ally.isAlive() || !patient.isAlive()) return false;
        Vec3 fromEye = ally.getEyePosition();
        Vec3 toEye = patient.getEyePosition();
        if (level.clip(new ClipContext(fromEye, toEye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ally)).getType() != HitResult.Type.MISS) {
            return false;
        }
        Vec3 fromMid = ally.position().add(0, 0.75, 0);
        Vec3 toMid = patient.position().add(0, 0.55, 0);
        return level.clip(new ClipContext(fromMid, toMid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ally)).getType() == HitResult.Type.MISS;
    }

    /** True only if dragging the crouching casualty to targetPos is clear at feet, headroom, and entity collision hull. */
    public static boolean canDragTo(ServerLevel level, MilitarySoldier patient, Vec3 targetPos) {
        if (level == null || patient == null) return false;
        BlockPos feet = BlockPos.containing(targetPos);
        if (!level.hasChunkAt(feet)) return false;
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) return false;
        if (!level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) return false;
        AABB crouchBox = patient.getDimensions(Pose.CROUCHING).makeBoundingBox(targetPos);
        return level.noCollision(patient, crouchBox);
    }

    private static void tickDownedSoldier(ServerLevel level, MilitarySoldier patient, long now) {
        patient.setPose(Pose.CROUCHING);
        patient.getNavigation().stop();
        var tag = patient.getPersistentData();
        if ((patient.tickCount + patient.getId()) % 10 != 0) return;

        // Ongoing medevac distress smoke & flare shimmer so downed soldiers remain readable in chaotic street combat.
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, patient.getX(), patient.getY() + 0.65, patient.getZ(), 2, 0.35, 0.2, 0.35, 0.012);
        level.sendParticles(ParticleTypes.FLAME, patient.getX(), patient.getY() + 1.15, patient.getZ(), 1, 0.08, 0.15, 0.08, 0.015);

        var threat = patient.getLastHurtByMob();
        if (threat == null || !threat.isAlive()) threat = patient.getTarget();
        var allies = level.getEntitiesOfClass(MilitarySoldier.class, patient.getBoundingBox().inflate(16.0),
                ally -> ally != patient && ally.isAlive() && sameSquad(ally, patient)
                        && ally.tacticsAvailable() && !isDowned(ally) && !ally.isPassenger()
                        && hasUnobstructedRescueAccess(level, ally, patient));
        // Two-man same-squad buddy rescue: requires BOTH an unobstructed rescuer AND a second same-squad covering ally.
        if (allies.size() < 2) {
            tag.remove(RESCUER_UUID);
            return;
        }
        allies.sort(Comparator.comparingDouble(patient::distanceToSqr));

        MilitarySoldier rescuer = allies.get(0);
        // Second squadmate provides covering fire toward the threat while the rescuer drags & stabilizes.
        MilitarySoldier coverMan = allies.get(1);
        if (threat != null && threat.isAlive() && coverMan.validTarget(threat)) {
            coverMan.setTarget(threat);
            coverMan.getLookControl().setLookAt(threat, 35, 35);
        }

        double distSq = rescuer.distanceToSqr(patient);
        if (distSq > 2.4 * 2.4) {
            MilitaryFormationSystem.navigate(rescuer, patient.position(), 1.18);
            return;
        }

        // Drag patient away from threat toward cover/home; progress ONLY advances when drag is unobstructed or casualty is already safe in cover.
        Vec3 away = threat != null
                ? patient.position().subtract(threat.position()).multiply(1, 0, 1)
                : Vec3.atBottomCenterOf(patient.home()).subtract(patient.position()).multiply(1, 0, 1);
        boolean dragSucceeded = true;
        if (away.lengthSqr() > 0.04) {
            Vec3 pull = away.normalize().scale(0.55);
            Vec3 dest = patient.position().add(pull);
            if (canDragTo(level, patient, dest)) {
                patient.setDeltaMovement(pull.x * 0.45, patient.getDeltaMovement().y, pull.z * 0.45);
                rescuer.getNavigation().moveTo(dest.x, patient.getY(), dest.z, 0.85);
            } else {
                boolean screenedFromThreat = threat != null && threat.isAlive()
                        && level.clip(new ClipContext(threat.getEyePosition(), patient.getEyePosition(),
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, patient)).getType() != HitResult.Type.MISS;
                dragSucceeded = screenedFromThreat;
            }
        }
        if (!dragSucceeded) {
            return;
        }

        int progress = tag.getInt(RESCUE_PROGRESS) + 10;
        tag.putInt(RESCUE_PROGRESS, progress);
        tag.putUUID(RESCUER_UUID, rescuer.getUUID());
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, patient.getX(), patient.getY() + 0.9, patient.getZ(), 2, 0.25, 0.2, 0.25, 0.01);
        level.sendParticles(ParticleTypes.CLOUD, patient.getX(), patient.getY() + 0.5, patient.getZ(), 4, 0.65, 0.22, 0.65, 0.012);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, patient.getX(), patient.getY() + 0.7, patient.getZ(), 3, 0.75, 0.28, 0.75, 0.014);

        if (progress >= RESCUE_STABILIZE_TICKS) {
            tag.remove(DOWNED_UNTIL);
            tag.remove(RESCUE_PROGRESS);
            tag.remove(RESCUER_UUID);
            patient.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            if (!restoreStandingIfClear(level, patient)) {
                tag.putBoolean(PENDING_STAND, true);
            } else {
                tag.remove(PENDING_STAND);
            }
            patient.setHealth(Math.min(patient.getMaxHealth(), Math.max(patient.getHealth(), patient.getMaxHealth() * 0.45F)));
        }
    }

    /** Reactive dive & 1-block low-wall vault when sensing explosions, doomed burning vehicles, or diving threats. */
    public static boolean tryReactiveDodge(ServerLevel level, MilitarySoldier soldier, long now) {
        var tag = soldier.getPersistentData();
        long cd = tag.getLong(DODGE_CD);
        if (now < cd) return false;

        Vec3 hazardPos = null;
        boolean explosive = false;
        double threatVy = 0.0;

        // 1) Check critically damaged burning vehicle nearby
        for (var v : level.getEntitiesOfClass(MilitaryVehicle.class, soldier.getBoundingBox().inflate(6.5),
                veh -> veh.health() > 0 && veh.health() < veh.maxHealth() * 0.20F)) {
            hazardPos = v.position();
            explosive = true;
            break;
        }
        // 2) Check incoming hostile projectile / explosive nearby
        if (hazardPos == null) {
            for (var proj : level.getEntitiesOfClass(Projectile.class, soldier.getBoundingBox().inflate(6.0),
                    p -> p.isAlive() && p.getDeltaMovement().lengthSqr() > 0.08 && p.getOwner() != soldier
                            && !(p.getOwner() instanceof MilitarySoldier ally && ally.faction() == soldier.faction()))) {
                hazardPos = proj.position();
                explosive = true;
                break;
            }
        }
        // 3) Check high-speed diving Alex Mercer or apex infected overhead (direct level.players() loop avoids AABB section scan)
        if (hazardPos == null) {
            for (var player : level.players()) {
                if (player.isAlive() && !player.isSpectator() && !player.isCreative()
                        && player.getDeltaMovement().y < -0.55
                        && player.getY() > soldier.getY() + 1.5
                        && player.distanceToSqr(soldier) <= 10.0 * 10.0) {
                    hazardPos = player.position();
                    threatVy = player.getDeltaMovement().y;
                    break;
                }
            }
        }
        if (hazardPos == null) return false;

        double distSq = soldier.position().distanceToSqr(hazardPos);
        if (!shouldReactiveDodge(distSq, threatVy, explosive, now, cd)) return false;

        Vec3 fromHazard = soldier.position().subtract(hazardPos).multiply(1, 0, 1);
        if (fromHazard.lengthSqr() < 0.01) fromHazard = new Vec3(1, 0, 0);
        Vec3 dir = fromHazard.normalize();
        // Lateral roll perpendicular + slightly away from hazard
        double side = ((soldier.getId() & 1) == 0 ? 1.0 : -1.0);
        Vec3 dive = new Vec3(-dir.z * side * 0.65 + dir.x * 0.45, 0.28, dir.x * side * 0.65 + dir.z * 0.45);

        // Auto-vault over 1-block low obstacle if blocking the escape step
        BlockPos stepAhead = BlockPos.containing(soldier.position().add(dive.x * 1.4, 0.2, dive.z * 1.4));
        if (level.hasChunkAt(stepAhead)
                && !level.getBlockState(stepAhead).getCollisionShape(level, stepAhead).isEmpty()
                && level.getBlockState(stepAhead.above()).getCollisionShape(level, stepAhead.above()).isEmpty()) {
            dive = new Vec3(dive.x, 0.46, dive.z);
        }

        soldier.setDeltaMovement(dive);
        soldier.setPose(Pose.CROUCHING);
        tag.putLong(DODGE_CD, now + DODGE_COOLDOWN_TICKS);
        tag.putLong(DODGE_POSE_UNTIL, now + DODGE_POSE_TICKS);
        tag.putLong("SuppressedUntil", Math.max(tag.getLong("SuppressedUntil"), now + 30));
        return true;
    }

    /** Helper queried by smart infected AI to detect if nearby humans are dragging a downed casualty. */
    public static boolean hasDownedHumanNear(ServerLevel level, BlockPos center, double radius) {
        return !level.getEntitiesOfClass(MilitarySoldier.class, new AABB(center).inflate(radius),
                CasualtyRescueSystem::isDowned).isEmpty();
    }
}
