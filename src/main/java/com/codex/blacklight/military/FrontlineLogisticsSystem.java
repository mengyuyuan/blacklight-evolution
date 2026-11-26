package com.codex.blacklight.military;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Wargame 16-block frontline supply-truck rearm/repair + Broken Arrow APC/IFV dismount-and-overwatch synergy.
 */
@EventBusSubscriber(modid = "blacklight")
public final class FrontlineLogisticsSystem {
    public static final double SUPPLY_RADIUS = 16.0;
    public static final double APC_DISMOUNT_MIN_SQ = 14.0 * 14.0;
    public static final double APC_DISMOUNT_MAX_SQ = 36.0 * 36.0;

    private FrontlineLogisticsSystem() {}

    @SubscribeEvent
    public static void onVehicleTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof MilitaryVehicle vehicle) || !(vehicle.level() instanceof ServerLevel level)) return;
        if (vehicle.isRemoved() || vehicle.health() <= 0 || vehicle.playerOwner() != null || vehicle.controlLocked()) return;
        if ((vehicle.tickCount + vehicle.getId()) % 40 != 0) return;

        if ("truck".equals(vehicle.chassisId())) {
            tickSupplyTruck(level, vehicle);
        } else if ("apc".equals(vehicle.chassisId())) {
            tickApcDismountOverwatch(level, vehicle);
            assistArmoredReconFire(level, vehicle);
        } else if ("tank".equals(vehicle.chassisId()) || vehicle.emplacement()) {
            assistArmoredReconFire(level, vehicle);
        }
    }

    /** Wargame recon-to-armor fire link: assign active ReconFireNet priority target to idle tank/APC/gunner crews within 56 blocks. */
    private static void assistArmoredReconFire(ServerLevel level, MilitaryVehicle vehicle) {
        if (!(vehicle.occupant(VehicleDefinition.Job.GUNNER) instanceof MilitarySoldier gunner)) return;
        if (!gunner.isAlive() || !gunner.tacticsAvailable() || gunner.validTarget(gunner.getTarget())) return;
        boolean watch = vehicle.faction() == MilitaryFaction.BLACKWATCH;
        LivingEntity marked = ReconFireNet.resolveHighestPriority(level, vehicle.position(), 56.0, watch);
        if (marked != null && gunner.validTarget(marked)) {
            gunner.setTarget(marked);
        }
    }

    /** Supply trucks within 16 blocks honestly rearm low-ammo infantry and field-repair damaged vehicles, consuming finite serviceStock. */
    private static void tickSupplyTruck(ServerLevel level, MilitaryVehicle truck) {
        if (truck.fieldEquipment().armed() || truck.serviceStock() <= 0) return;

        boolean acted = false;
        // 1) Rearm nearby same-faction soldiers running low on reserve ammo
        for (var soldier : level.getEntitiesOfClass(MilitarySoldier.class, truck.getBoundingBox().inflate(SUPPLY_RADIUS),
                s -> s.isAlive() && s.faction() == truck.faction() && !s.isPassenger() && s.ammoDeficit() > 0 && s.reserveAmmo() < 30)) {
            int deficit = Math.min(30, soldier.ammoDeficit());
            if (deficit > 0 && truck.consumeServiceStock(1)) {
                int given = soldier.receiveAmmo(deficit);
                if (given > 0) {
                    acted = true;
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, soldier.getX(), soldier.getY() + 1.4, soldier.getZ(), 2, 0.2, 0.2, 0.2, 0.02);
                    break;
                }
            }
        }
        // 2) Field-repair nearby same-faction damaged armored vehicles
        if (!acted) {
            for (var allyVeh : level.getEntitiesOfClass(MilitaryVehicle.class, truck.getBoundingBox().inflate(SUPPLY_RADIUS),
                    v -> v != truck && v.health() > 0 && v.health() < v.maxHealth() * 0.85F && v.faction() == truck.faction())) {
                if (truck.consumeServiceStock(1)) {
                    float repaired = allyVeh.repair(18.0F);
                    if (repaired > 0.1F) {
                        level.sendParticles(ParticleTypes.WAX_ON, allyVeh.getX(), allyVeh.getY() + 1.5, allyVeh.getZ(), 4, 0.6, 0.4, 0.6, 0.02);
                        break;
                    }
                }
            }
        }
    }

    /** Broken Arrow IFV/APC doctrine: dismount riding riflemen at contact edge (14-36m), then back off slightly for direct-fire overwatch. */
    private static void tickApcDismountOverwatch(ServerLevel level, MilitaryVehicle apc) {
        var passengers = apc.getPassengers();
        if (passengers.size() <= 2) return; // keep driver + gunner aboard

        LivingEntity threat = level.getEntitiesOfClass(LivingEntity.class, apc.getBoundingBox().inflate(36.0),
                e -> e.isAlive() && BlacklightInfectionSystem.isInfected(e)
                        && apc.distanceToSqr(e) >= APC_DISMOUNT_MIN_SQ && apc.distanceToSqr(e) <= APC_DISMOUNT_MAX_SQ)
                .stream().min(java.util.Comparator.comparingDouble(apc::distanceToSqr)).orElse(null);
        if (threat == null) return;

        var driver = apc.occupant(VehicleDefinition.Job.DRIVER);
        var gunner = apc.occupant(VehicleDefinition.Job.GUNNER);
        int dismounted = 0;
        for (var entity : java.util.List.copyOf(passengers)) {
            if (!(entity instanceof MilitarySoldier trooper) || trooper == driver || trooper == gunner) continue;
            if (trooper.faction() != apc.faction() || !trooper.tacticsAvailable()) continue;
            trooper.stopRiding();
            trooper.adoptFieldPost();
            trooper.setTarget(threat);
            // Trigger immediate cover-seeking upon dismount
            trooper.getPersistentData().putLong("SuppressedUntil", level.getGameTime() + 60);
            dismounted++;
        }
        if (dismounted > 0) {
            // Publish threat on shared ReconFireNet so dismounted squad + APC coordinate fire
            ReconFireNet.publish(level, threat, apc.faction() == MilitaryFaction.BLACKWATCH, apc.getUUID(), 75);
            Vec3 away = apc.position().subtract(threat.position()).multiply(1, 0, 1);
            if (away.lengthSqr() > 0.01) {
                Vec3 step = away.normalize().scale(0.35);
                apc.setDeltaMovement(apc.getDeltaMovement().add(step.x, 0, step.z));
            }
        }
    }
}
