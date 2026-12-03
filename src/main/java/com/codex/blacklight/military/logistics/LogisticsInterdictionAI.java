package com.codex.blacklight.military.logistics;

import com.codex.blacklight.city.WardSimLedger;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.ReconFireNet;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.LogisticsNode;
import com.codex.blacklight.swarm.SwarmController;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * R14 M3 Pure Organic Smart-Infected Logistics Interdiction AI (ZERO Scripted Spawns!):
 * - Real existing intelligent infected (ChoirMind arbiters, BlacklightHunters, WardSimLedger leader hunters,
 *   and heavy EncounterMob Juggernauts/Goliaths) detect nearby supply convoys & high-stock ammo depots/airfields/ports.
 * - They rally existing free nearby infected to ambush moving convoys or breach ammo depots, organically spiking
 *   corridor danger weights in TheaterLogisticsNetwork (forcing escorts, air cover, or sea/highway rerouting)
 *   and triggering AmmoDepotCookoffSystem if defenders fail to stop depot raids!
 */
@EventBusSubscriber(modid = "blacklight")
public final class LogisticsInterdictionAI {
    private static final double CONVOY_DETECT_RANGE = 72.0;
    private static final double DEPOT_RAID_RANGE = 88.0;
    private static final int MAX_RALLIED_PER_PULSE = 8;

    private static final DustParticleOptions INTERDICT_CRIMSON =
            new DustParticleOptions(new Vector3f(0.88F, 0.14F, 0.18F), 1.55F);
    private static final java.util.Map<ServerLevel, java.util.Map<UUID, Long>> SHRIEK_COOLDOWN = new java.util.WeakHashMap<>();

    private LogisticsInterdictionAI() {}

    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        SHRIEK_COOLDOWN.clear();
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getDifficulty() == Difficulty.PEACEFUL || level.players().isEmpty()) return;
        if (level.getGameTime() % 40L != 31L) return;

        tickConvoyInterdiction(level);
        tickDepotRaids(level);
    }

    /**
     * Pure organic ambush alerting for ArmoredConvoySystem & TheaterLogisticsNetwork:
     * NEVER spawns scripted zombies — rallies ONLY real existing intelligent & nearby infected!
     */
    public static int alertOrganicAmbush(ServerLevel level, Vec3 convoyPos, Vec3 destination, double detectRadius) {
        return alertOrganicAmbush(level, convoyPos, destination, detectRadius, null, null);
    }

    public static int alertOrganicAmbush(ServerLevel level, Vec3 convoyPos, Vec3 destination, double detectRadius,
                                         UUID shipmentKey, net.minecraft.world.entity.LivingEntity primaryTarget) {
        if (level == null || convoyPos == null || level.getDifficulty() == Difficulty.PEACEFUL) return 0;
        BlockPos bp = BlockPos.containing(convoyPos);
        if (!level.hasChunkAt(bp)) return 0;

        AABB scan = new AABB(convoyPos, convoyPos).inflate(detectRadius, 20.0, detectRadius);
        List<Mob> coordinators = level.getEntitiesOfClass(Mob.class, scan, LogisticsInterdictionAI::isSmartInterdictor);
        if (coordinators.isEmpty()) return 0;

        Vec3 intercept = convoyPos;
        if (destination != null) {
            Vec3 ahead = destination.subtract(convoyPos).multiply(1, 0, 1);
            if (ahead.lengthSqr() > 16.0) {
                intercept = convoyPos.add(ahead.normalize().scale(12.0));
            }
        }
        int rallied = 0;
        for (Mob boss : coordinators) {
            if (rallied >= 3) break;
            if (boss instanceof ChoirMind choir) {
                choir.direct(BlockPos.containing(intercept), false);
            } else {
                boss.getNavigation().moveTo(intercept.x, intercept.y, intercept.z, 1.28);
            }
            if (primaryTarget != null && primaryTarget.isAlive() && boss.getTarget() == null) {
                boss.setTarget(primaryTarget);
            }
            level.sendParticles(INTERDICT_CRIMSON, boss.getX(), boss.getY() + 2.0, boss.getZ(), 6, 0.4, 0.3, 0.4, 0.02);
            rallied++;
        }

        // Rally existing free nearby common/hunter infected around the lead coordinator toward the convoy intercept!
        Mob lead = coordinators.getFirst();
        AABB packBox = lead.getBoundingBox().inflate(32.0, 10.0, 32.0);
        int pack = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, packBox,
                e -> (e instanceof BlacklightCommonInfected || e instanceof BlacklightHunter)
                        && !coordinators.contains(e)
                        && e.isAlive() && !e.isNoAi() && !e.isPassenger() && !SwarmController.bound(e))) {
            m.getNavigation().moveTo(intercept.x, intercept.y, intercept.z, 1.26);
            if (primaryTarget != null && primaryTarget.isAlive() && m.getTarget() == null) {
                m.setTarget(primaryTarget);
            }
            if (++pack >= MAX_RALLIED_PER_PULSE) break;
        }

        if (rallied > 0) {
            // 18-second (360t) per-shipment/area shriek cooldown so 60-180m sieges never spam ZOMBIE_VILLAGER_CURE every 2s!
            long now = level.getGameTime();
            var cdMap = SHRIEK_COOLDOWN.computeIfAbsent(level, ignored -> new java.util.HashMap<>());
            if (cdMap.size() > 64) cdMap.values().removeIf(t -> t <= now);
            UUID cdKey = shipmentKey != null ? shipmentKey : lead.getUUID();
            if (now >= cdMap.getOrDefault(cdKey, 0L)) {
                cdMap.put(cdKey, now + 360L);
                level.playSound(null, bp, SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.HOSTILE, 0.95F, 0.72F);
            }
            // Publish lead smart interdictor once (priority 88 is shared theater-wide across factions!)
            ReconFireNet.publish(level, lead, false, UUID.randomUUID(), 88);
        }
        return rallied + pack;
    }

    private static void tickConvoyInterdiction(ServerLevel level) {
        var net = TheaterLogisticsNetwork.getIfPresent(level);
        if (net == null) return;
        for (var shipment : net.activeShipments().values()) {
            if (!shipment.hydrated) continue;
            if (shipment.bargeUuid != null && level.getEntity(shipment.bargeUuid) instanceof com.codex.blacklight.entity.NavalSupplyBarge barge
                    && !barge.isRemoved() && !barge.isSinking()) {
                BlockPos nextWp = shipment.waypoints.isEmpty() ? barge.blockPosition()
                        : shipment.waypoints.get(Math.min(shipment.waypoints.size() - 1, shipment.waypointIndex));
                int engaged = alertOrganicAmbush(level, barge.position(), Vec3.atBottomCenterOf(nextWp), CONVOY_DETECT_RANGE, shipment.id, null);
                if (engaged > 0) {
                    net.recordAmbushDanger(shipment.corridor, barge.blockPosition(), 6);
                }
                continue;
            }
            if (shipment.cargoTruckUuid == null) continue;
            if (!(level.getEntity(shipment.cargoTruckUuid) instanceof MilitaryVehicle truck)
                    || truck.isRemoved() || truck.health() <= 0) {
                continue;
            }
            net.minecraft.world.entity.LivingEntity driverTarget = null;
            for (var p : truck.getPassengers()) {
                if (p instanceof net.minecraft.world.entity.LivingEntity le && le.isAlive()
                        && !(le instanceof net.minecraft.world.entity.player.Player pl && (pl.isCreative() || pl.isSpectator()))) {
                    driverTarget = le;
                    break;
                }
            }
            BlockPos nextWp = shipment.waypoints.isEmpty() ? truck.blockPosition()
                    : shipment.waypoints.get(Math.min(shipment.waypoints.size() - 1, shipment.waypointIndex));
            int engaged = alertOrganicAmbush(level, truck.position(), Vec3.atBottomCenterOf(nextWp), CONVOY_DETECT_RANGE, shipment.id, driverTarget);
            if (engaged > 0) {
                net.recordAmbushDanger(shipment.corridor, truck.blockPosition(), 6);
            }
        }
    }

    private static void tickDepotRaids(ServerLevel level) {
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || !ledger.hasNodes()) return;
        var net = TheaterLogisticsNetwork.getIfPresent(level);

        for (LogisticsNode node : ledger.allNodes().values()) {
            if (node.destroyed || !node.operational || node.totalOrdnance() <= 0) continue;
            if (!level.isPositionEntityTicking(node.pos)) continue;

            // Check if real intelligent infected are within raiding awareness radius of this ammo depot/airfield/port
            AABB raidScan = new AABB(node.pos).inflate(DEPOT_RAID_RANGE, 18.0, DEPOT_RAID_RANGE);
            List<Mob> smart = level.getEntitiesOfClass(Mob.class, raidScan, LogisticsInterdictionAI::isSmartInterdictor);
            if (!smart.isEmpty()) {
                Mob leader = smart.getFirst();
                if (leader instanceof ChoirMind choir) {
                    choir.direct(node.pos, false);
                } else {
                    leader.getNavigation().moveTo(node.pos.getX() + 0.5, node.pos.getY(), node.pos.getZ() + 0.5, 1.22);
                }
                int pack = 0;
                for (Mob m : level.getEntitiesOfClass(Mob.class, leader.getBoundingBox().inflate(28.0, 10.0, 28.0),
                        e -> (e instanceof BlacklightCommonInfected || e instanceof BlacklightHunter)
                                && !smart.contains(e)
                                && e.isAlive() && !e.isNoAi() && !e.isPassenger() && !SwarmController.bound(e))) {
                    m.getNavigation().moveTo(node.pos.getX() + 0.5, node.pos.getY(), node.pos.getZ() + 0.5, 1.24);
                    if (++pack >= 6) break;
                }
                ReconFireNet.publish(level, leader, node.faction == MilitaryFaction.BLACKWATCH, UUID.randomUUID(), 90);
            }

            // Organic depot breaching: real free infected physically reaching within 6.5m of the depot tear into crates/barrels!
            AABB breachBox = new AABB(node.pos).inflate(6.5, 4.0, 6.5);
            List<Mob> breachers = level.getEntitiesOfClass(Mob.class, breachBox,
                    m -> m.isAlive() && !m.isNoAi() && !m.isPassenger() && !SwarmController.bound(m)
                            && BlacklightInfectionSystem.isInfected(m));
            if (!breachers.isEmpty()) {
                int dmg = 0;
                for (Mob b : breachers) {
                    dmg += isSmartInterdictor(b) ? 10 : 3;
                }
                node.depotIntegrity = Math.max(0, node.depotIntegrity - Math.min(28, dmg));
                ledger.setDirty();
                if (net != null) net.recordAmbushDanger(null, node.pos, 8);
                if (node.depotIntegrity <= 15 && node.totalCookoffEnergy() >= 8.0F) {
                    if (!AmmoDepotCookoffSystem.triggerNodeCookoff(level, node.id) && node.depotIntegrity == 0) {
                        ledger.markNodeDestroyed(node.id, level.getGameTime());
                    }
                } else if (node.depotIntegrity == 0) {
                    ledger.markNodeDestroyed(node.id, level.getGameTime());
                }
            }
        }
    }

    public static boolean isSmartInterdictor(Mob m) {
        if (m == null || !m.isAlive() || m.isNoAi() || m.isPassenger() || SwarmController.bound(m)) return false;
        if (m instanceof ChoirMind) return true;
        if (m instanceof BlacklightHunter) return true;
        if (m.getPersistentData().getBoolean(WardSimLedger.TAG_LEADER_HUNTER)) return true;
        if (m instanceof EncounterMob em) {
            return em.kind() == EncounterKind.GOLIATH || em.kind() == EncounterKind.JUGGERNAUT;
        }
        return false;
    }
}
