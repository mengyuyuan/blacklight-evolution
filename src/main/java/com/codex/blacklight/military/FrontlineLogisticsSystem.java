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
            tickVehicleTheaterOrdnanceRearm(level, vehicle);
        } else if ("tank".equals(vehicle.chassisId()) || vehicle.emplacement()) {
            assistArmoredReconFire(level, vehicle);
            tickVehicleTheaterOrdnanceRearm(level, vehicle);
        }
    }

    /** Organic ground-armor & emplacement ledger consumer: rearms low-ammo vehicles from operational theater depots or nearby WORKSHOP trucks. */
    private static void tickVehicleTheaterOrdnanceRearm(ServerLevel level, MilitaryVehicle vehicle) {
        if ((vehicle.tickCount + vehicle.getId()) % 160 != 0) return;
        var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || !ledger.hasNodes()) return;
        // Require either proximity to an operational depot (<=72m) or a friendly WORKSHOP supply truck (<=18m)
        boolean nearSupportTruck = !level.getEntitiesOfClass(MilitaryVehicle.class, vehicle.getBoundingBox().inflate(18.0),
                v -> v != vehicle && !v.isRemoved() && v.health() > 0 && "truck".equals(v.chassisId())
                        && v.faction() == vehicle.faction()).isEmpty();
        double maxDepotDist = nearSupportTruck ? 280.0 : 72.0;
        var inv = vehicle.inventory();
        boolean rearmedAny = false;
        for (var entry : vehicle.definition().ammunitionCapacities().entrySet()) {
            String ammoId = entry.getKey();
            int cap = entry.getValue();
            int cur = inv.ammunition(ammoId);
            if (cap <= 0 || cur * 4 >= cap * 3) continue; // only draw when below 75%
            var ordType = mapVehicleAmmoToOrdnance(vehicle, ammoId);
            if (ordType == null) continue;
            int want = Math.min(cap - cur, Math.max(2, cap / 4));
            int drawn = ledger.drawNearestOrdnance(vehicle.blockPosition(), vehicle.faction(), ordType, want, maxDepotDist);
            if (drawn > 0) {
                inv.addAmmunition(ammoId, drawn);
                rearmedAny = true;
            }
        }
        if (rearmedAny) {
            vehicle.syncVehicleState();
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, vehicle.getX(), vehicle.getY() + 1.8, vehicle.getZ(), 2, 0.4, 0.2, 0.4, 0.01);
        }
    }

    private static com.codex.blacklight.military.logistics.OrdnanceType mapVehicleAmmoToOrdnance(
            MilitaryVehicle vehicle, String ammoId) {
        var equip = vehicle.fieldEquipment();
        if (equip == com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER && "tank_he_shell".equals(ammoId)) {
            return com.codex.blacklight.military.logistics.OrdnanceType.ARTILLERY_HE;
        }
        if (equip == com.codex.blacklight.military.vehicle.FieldEquipment.AIR_DEFENCE && "autocannon_round".equals(ammoId)) {
            return com.codex.blacklight.military.logistics.OrdnanceType.AA_FLAK;
        }
        return com.codex.blacklight.military.logistics.OrdnanceType.byId(ammoId);
    }

    /** Wargame recon-to-armor fire link: assign active ReconFireNet priority target to idle tank/APC/gunner crews within 56 blocks. */
    private static void assistArmoredReconFire(ServerLevel level, MilitaryVehicle vehicle) {
        if (!(vehicle.occupant(VehicleDefinition.Job.GUNNER) instanceof MilitarySoldier gunner)) return;
        if (!MilitaryVehicle.crewOperational(gunner) || gunner.validTarget(gunner.getTarget())) return;
        boolean watch = vehicle.faction() == MilitaryFaction.BLACKWATCH;
        LivingEntity marked = ReconFireNet.resolveHighestPriority(level, vehicle.position(), 56.0, watch);
        if (marked != null && gunner.validTarget(marked)) {
            gunner.setTarget(marked);
        }
    }

    /**
     * Supply trucks within 16 blocks honestly provide role-matched frontline support:
     * - WORKSHOP trucks spend 1 repair-part stock to field-repair damaged vehicles,
     * - MEDICAL trucks spend 1 honey-kit stock to triage injured soldiers,
     * - Active military convoy trucks with real cargo spend 1 cargo lot to rearm low-ammo soldiers (never bread/honey alchemy).
     */
    private static void tickSupplyTruck(ServerLevel level, MilitaryVehicle truck) {
        var equip = truck.fieldEquipment();
        // 1) WORKSHOP repair-parts field armor repair (consumes 1 repair kit only if repair actually heals hull)
        if (equip == com.codex.blacklight.military.vehicle.FieldEquipment.WORKSHOP && truck.serviceStock() > 0) {
            for (var allyVeh : level.getEntitiesOfClass(MilitaryVehicle.class, truck.getBoundingBox().inflate(SUPPLY_RADIUS),
                    v -> v != truck && v.health() > 0 && v.health() < v.maxHealth() * 0.85F && v.faction() == truck.faction())) {
                float repaired = allyVeh.repair(18.0F);
                if (repaired > 0.1F) {
                    truck.consumeServiceStock(1);
                    level.sendParticles(ParticleTypes.WAX_ON, allyVeh.getX(), allyVeh.getY() + 1.5, allyVeh.getZ(), 4, 0.6, 0.4, 0.6, 0.02);
                    return;
                }
            }
        }
        // 2) MEDICAL truck 16m field triage for wounded soldiers (consumes 1 medical kit only if patient heals)
        if (equip == com.codex.blacklight.military.vehicle.FieldEquipment.MEDICAL && truck.serviceStock() > 0) {
            for (var patient : level.getEntitiesOfClass(MilitarySoldier.class, truck.getBoundingBox().inflate(SUPPLY_RADIUS),
                    s -> s.isAlive() && !s.isTrafficCrew() && !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(s)
                            && !CasualtyRescueSystem.isDowned(s)
                            && s.faction() == truck.faction() && s.getHealth() < s.getMaxHealth() * 0.85F)) {
                float before = patient.getHealth();
                patient.heal(6.0F);
                if (patient.getHealth() > before + 0.1F) {
                    truck.consumeServiceStock(1);
                    level.sendParticles(ParticleTypes.HEART, patient.getX(), patient.getY() + 1.4, patient.getZ(), 2, 0.25, 0.2, 0.25, 0.02);
                    return;
                }
            }
        }
        // 3) Honest convoy ammo rearm: active military supply trucks carrying dedicated ammunition stock (never rations/bread)
        // rearm ONLY soldiers matching the ammo's source theater faction (preventing cross-faction ammo leakage on mixed routes).
        if (com.codex.blacklight.city.MilitaryCampaignData.hasConvoyAmmo(level, truck.getUUID())) {
            int ammoTheater = com.codex.blacklight.city.MilitaryCampaignData.convoyAmmoTheater(level, truck.getUUID());
            MilitaryFaction ammoFaction = ammoTheater == 1 ? MilitaryFaction.BLACKWATCH
                    : ammoTheater == 0 ? MilitaryFaction.MILITARY : truck.faction();
            for (var soldier : level.getEntitiesOfClass(MilitarySoldier.class, truck.getBoundingBox().inflate(SUPPLY_RADIUS),
                    s -> s.isAlive() && !s.isTrafficCrew() && !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(s)
                            && !CasualtyRescueSystem.isDowned(s)
                            && s.faction() == ammoFaction && !s.isPassenger() && s.ammoDeficit() > 0 && s.reserveAmmo() < 30)) {
                int want = Math.min(30, soldier.ammoDeficit());
                int granted = com.codex.blacklight.city.MilitaryCampaignData.spendConvoyAmmo(level, truck.getUUID(), want);
                if (granted > 0) {
                    soldier.receiveAmmo(granted);
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, soldier.getX(), soldier.getY() + 1.4, soldier.getZ(), 2, 0.2, 0.2, 0.2, 0.02);
                    return;
                }
            }
        }
    }

    /** Pure Broken Arrow APC dismount guard: never eject core crew seats, officers/commanders, fleet-managed APCs, or fast-moving hulls. */
    public static boolean isDismountablePassenger(
            MilitaryRole role,
            boolean isCoreCrewSeat,
            boolean inFleet,
            double horizSpeedSq) {
        if (isCoreCrewSeat || inFleet || horizSpeedSq > 0.0025) return false;
        return role != MilitaryRole.OFFICER && role != MilitaryRole.COMMANDER;
    }

    /** Broken Arrow IFV/APC doctrine: dismount riding riflemen at contact edge (14-36m) and publish ReconFireNet target for gunner overwatch. */
    private static void tickApcDismountOverwatch(ServerLevel level, MilitaryVehicle apc) {
        var passengers = apc.getPassengers();
        if (passengers.size() <= 2) return; // keep driver + gunner aboard
        double horizSpeedSq = apc.getDeltaMovement().horizontalDistanceSqr();
        if (horizSpeedSq > 0.0025) return; // wait until the APC has safely halted
        boolean inFleet = com.codex.blacklight.military.vehicle.VehicleFleetSystem.fleets(level)
                .stream().anyMatch(f -> f.vehicles().contains(apc.getUUID()));
        if (inFleet) return; // let VehicleFleetSystem manage its own safe-park combat dismount & recall

        LivingEntity threat = level.getEntitiesOfClass(LivingEntity.class, apc.getBoundingBox().inflate(36.0),
                e -> e.isAlive() && BlacklightInfectionSystem.isInfected(e)
                        && apc.distanceToSqr(e) >= APC_DISMOUNT_MIN_SQ && apc.distanceToSqr(e) <= APC_DISMOUNT_MAX_SQ)
                .stream().min(java.util.Comparator.comparingDouble(apc::distanceToSqr)).orElse(null);
        if (threat == null) return;

        var driver = apc.occupant(VehicleDefinition.Job.DRIVER);
        var gunner = apc.occupant(VehicleDefinition.Job.GUNNER);
        var officer = apc.occupant(VehicleDefinition.Job.OFFICER);
        var commander = apc.occupant(VehicleDefinition.Job.COMMANDER);
        int dismounted = 0;
        for (var entity : java.util.List.copyOf(passengers)) {
            if (!(entity instanceof MilitarySoldier trooper)) continue;
            boolean coreCrew = trooper == driver || trooper == gunner || trooper == officer || trooper == commander;
            if (!isDismountablePassenger(trooper.commandRole(), coreCrew, inFleet, horizSpeedSq)) continue;
            if (trooper.faction() != apc.faction() || !MilitaryVehicle.crewOperational(trooper) || !trooper.validTarget(threat)) continue;
            trooper.stopRiding();
            trooper.adoptFieldPost();
            trooper.setTarget(threat);
            // Trigger immediate cover-seeking upon dismount
            trooper.getPersistentData().putLong("SuppressedUntil", level.getGameTime() + 60);
            dismounted++;
        }
        if (dismounted > 0) {
            // Publish threat on shared ReconFireNet so dismounted squad + APC gunner coordinate fire
            ReconFireNet.publish(level, threat, apc.faction() == MilitaryFaction.BLACKWATCH, apc.getUUID(), 75);
            if (gunner instanceof MilitarySoldier gun && MilitaryVehicle.crewOperational(gun) && gun.validTarget(threat)) {
                gun.setTarget(threat);
            }
        }
    }
}
