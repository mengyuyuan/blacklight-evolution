package com.codex.blacklight.military.logistics;

import com.codex.blacklight.city.CitySystem;
import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.FutianMap;
import com.codex.blacklight.city.HarborCondition;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.city.ReliefRoads;
import com.codex.blacklight.city.WardSimLedger;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.NavalSupplyBarge;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.CasualtyRescueSystem;
import com.codex.blacklight.military.FieldMedicalEvacSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRtsServer;
import com.codex.blacklight.military.aircraft.HelicopterSupport;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.CorridorCandidate;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.EscortTier;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyCorridor;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.LogisticsNode;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * R14 M3 Bidirectional Off-Map Land & Sea Logistics & Backhaul CASEVAC Network (SavedData).
 * - Dispatches real ordnance & armor replacement convoys from Futian highway gates (#4,#6,#7,#10)
 *   and maritime ports/CVN-78 Ro-Ro/VERTREP (#9,#11) toward needy military bases, airfields & frontline depots.
 * - Dynamically escalates escorts (APC / MBT / Air Cover) and reroutes along danger-weighted ReliefRoads
 *   or shifts to sea/VERTREP lanes when intelligent infected ambush highways.
 * - Seamlessly hydrates real MilitaryVehicle columns within 92m of players and dehydrates >120m away with zero loss.
 * - Supply trucks backhaul wounded soldiers awaiting CASEVAC on their return trip to Field Hospitals / HQs!
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterLogisticsNetwork extends SavedData {
    private static final String DATA_NAME = "blacklight_theater_logistics";
    public static final String TAG_LOGISTICS_SHIPMENT = "BlacklightLogisticsShipment";
    public static final String TAG_LOGISTICS_TRUCK = "BlacklightLogisticsCargoTruck";
    public static final String TAG_LOGISTICS_BARGE = "BlacklightLogisticsNavalBarge";
    private static final int MAX_ACTIVE_SHIPMENTS = 8;
    private static final int MAX_HYDRATED_SHIPMENTS = 3;

    /** Western Ro-Ro shipping lane through Futian Harbor (clear of CVN-78 X=384..462 and DDG-79 X=530..550). */
    private static final List<BlockPos> FUTIAN_HARBOR_CHANNEL = List.of(
            new BlockPos(500, 63, 1772),
            new BlockPos(500, 63, 1660),
            new BlockPos(500, 63, 1545),
            new BlockPos(500, 63, 1425),
            new BlockPos(504, 63, 1312)
    );
    /** Western open-water port barge lane inside Futian Harbor basin (X=332..383, 26m clear of CVN-78 at X=384..461). */
    private static final List<BlockPos> FUTIAN_PORT_CHANNEL = List.of(
            new BlockPos(358, 63, 1772),
            new BlockPos(358, 63, 1660),
            new BlockPos(358, 63, 1545),
            new BlockPos(358, 63, 1425),
            new BlockPos(358, 63, 1312)
    );
    /** Seawall Ro-Ro quays right next to ramp drop points (Z=1296 is solid dry seawall 4m north of Z=1300 water edge!). */
    private static final BlockPos FUTIAN_RORO_QUAY = new BlockPos(504, 64, 1296);
    private static final BlockPos FUTIAN_PORT_QUAY = new BlockPos(358, 64, 1296);
    private static final BlockPos FUTIAN_RORO_PIER_LANDING = new BlockPos(644, 64, 1212);

    public static final class Shipment {
        public final UUID id;
        public final SupplyCorridor corridor;
        public final String targetNodeId;
        public final MilitaryFaction faction;
        public final EscortTier escortTier;
        public final EnumMap<OrdnanceType, Integer> cargo = new EnumMap<>(OrdnanceType.class);
        public final List<BlockPos> waypoints = new ArrayList<>();
        public int waypointIndex;
        public BlockPos currentPos;
        public boolean returning;
        public boolean hydrated;
        public int seaLegEndIndex = -1;
        public UUID cargoTruckUuid;
        public UUID bargeUuid;
        public final List<UUID> escortVehicleUuids = new ArrayList<>();
        public final List<UUID> crewUuids = new ArrayList<>();
        public int backhaulCasualties;
        public int stuckTicks;
        public long createdTick;
        public boolean airCoverRequested;
        public transient long rehydrateCooldownUntil;
        public transient int pierUnloadTicks;

        public boolean isOnSeaLeg() {
            return !returning && seaLegEndIndex >= 0 && waypointIndex <= seaLegEndIndex;
        }

        /** Onshore returning CASEVAC trucks stop at the Ro-Ro pier landing instead of driving back into open harbor water! */
        public int returnEndIndex() {
            if (seaLegEndIndex >= 0 && !waypoints.isEmpty()) {
                return Math.min(waypoints.size() - 1, seaLegEndIndex + 1);
            }
            return 0;
        }

        public Shipment(UUID id, SupplyCorridor corridor, String targetNodeId,
                        MilitaryFaction faction, EscortTier escortTier, BlockPos startPos, long createdTick) {
            this.id = id;
            this.corridor = corridor;
            this.targetNodeId = targetNodeId;
            this.faction = faction;
            this.escortTier = escortTier;
            this.currentPos = startPos.immutable();
            this.createdTick = createdTick;
        }

        public float cargoCookoffEnergy() {
            float e = 0.0F;
            for (var entry : cargo.entrySet()) {
                int c = Math.max(0, entry.getValue());
                if (c > 0) e += c * entry.getKey().cookoffWeight();
            }
            return e;
        }

        public int totalCargoCount() {
            int sum = 0;
            for (int v : cargo.values()) sum += Math.max(0, v);
            return sum;
        }
    }

    private final Map<UUID, Shipment> shipments = new LinkedHashMap<>();
    private final EnumMap<SupplyCorridor, Integer> corridorDanger = new EnumMap<>(SupplyCorridor.class);
    private final Map<Long, Integer> sectorDanger = new LinkedHashMap<>();
    private int totalDeliveredShipments;
    private int totalLostShipments;
    private int totalBackhaulEvacuated;
    private int totalArmorReinforced;
    private long lastAutoDispatchTick;

    public TheaterLogisticsNetwork() {
        for (SupplyCorridor c : SupplyCorridor.values()) {
            corridorDanger.put(c, 0);
        }
    }

    public static TheaterLogisticsNetwork get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(TheaterLogisticsNetwork::new, TheaterLogisticsNetwork::load),
                DATA_NAME);
    }

    public static TheaterLogisticsNetwork getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(TheaterLogisticsNetwork::new, TheaterLogisticsNetwork::load),
                DATA_NAME);
    }

    public Map<UUID, Shipment> activeShipments() { return Map.copyOf(shipments); }
    public int corridorDanger(SupplyCorridor c) { return corridorDanger.getOrDefault(c, 0); }
    public int totalDeliveredShipments() { return totalDeliveredShipments; }
    public int totalLostShipments() { return totalLostShipments; }
    public int totalBackhaulEvacuated() { return totalBackhaulEvacuated; }
    public int totalArmorReinforced() { return totalArmorReinforced; }

    /** Deterministic cleanup helper for isolated GameTests (never leaves poisoned corridor danger across batches). */
    public void clearAllForTest(ServerLevel level) {
        if (level != null) {
            for (Shipment s : List.copyOf(shipments.values())) {
                dehydrateShipment(level, s);
            }
        }
        shipments.clear();
        for (SupplyCorridor c : SupplyCorridor.values()) corridorDanger.put(c, 0);
        sectorDanger.clear();
        setDirty();
    }

    /** Reconciles or prunes disk-loaded logistics convoy vehicles/crews to prevent ghost duplicates across chunk unloads & restarts. */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel sl)) return;
        Entity e = event.getEntity();
        if (e == null) return;
        var tag = e.getPersistentData();
        if (!tag.hasUUID(TAG_LOGISTICS_SHIPMENT)) return;
        if (e instanceof MilitaryVehicle mv && (mv.playerOwner() != null || mv.getPassengers().stream().anyMatch(Player.class::isInstance))) {
            tag.remove(TAG_LOGISTICS_SHIPMENT);
            tag.remove(TAG_LOGISTICS_TRUCK);
            return;
        }
        TheaterLogisticsNetwork net = getIfPresent(sl);
        UUID sid = tag.getUUID(TAG_LOGISTICS_SHIPMENT);
        Shipment s = net == null ? null : net.shipments.get(sid);
        if (e instanceof NavalSupplyBarge barge) {
            if (s == null || !s.hydrated || !s.isOnSeaLeg()) {
                e.discard();
                event.setCanceled(true);
                return;
            }
            if (s.bargeUuid == null) s.bargeUuid = barge.getUUID();
            else if (!s.bargeUuid.equals(barge.getUUID())) { e.discard(); event.setCanceled(true); }
            return;
        }
        if (s == null || !s.hydrated) {
            if (e instanceof MilitaryVehicle mv) {
                boolean offscreenCasevac = s != null && s.returning && s.backhaulCasualties > 0;
                for (Entity rider : List.copyOf(mv.getPassengers())) {
                    if (rider instanceof MilitarySoldier sol && sol.getPersistentData().getBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER)) {
                        if (offscreenCasevac) {
                            sol.discard();
                        } else {
                            sol.stopRiding();
                            sol.getPersistentData().remove(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER);
                        }
                    }
                }
            }
            e.discard();
            event.setCanceled(true);
            return;
        }
        if (e instanceof MilitaryVehicle mv) {
            if (tag.getBoolean(TAG_LOGISTICS_TRUCK)) {
                if (s.cargoTruckUuid == null) s.cargoTruckUuid = mv.getUUID();
                else if (!s.cargoTruckUuid.equals(mv.getUUID())) { e.discard(); event.setCanceled(true); }
            } else if (!s.escortVehicleUuids.contains(mv.getUUID())) {
                s.escortVehicleUuids.add(mv.getUUID());
            }
        } else if (e instanceof MilitarySoldier sol && !s.crewUuids.contains(sol.getUUID())) {
            s.crewUuids.add(sol.getUUID());
        }
    }

    /** Called directly from MilitaryVehicle.destroyOnce() so real combat destruction triggers cargo cook-off without chunk-unload false positives. */
    public static void onLogisticsTruckDestroyed(ServerLevel level, MilitaryVehicle truck) {
        if (level == null || truck == null) return;
        var tag = truck.getPersistentData();
        if (!tag.hasUUID(TAG_LOGISTICS_SHIPMENT)) return;
        TheaterLogisticsNetwork net = getIfPresent(level);
        if (net == null) return;
        UUID sid = tag.getUUID(TAG_LOGISTICS_SHIPMENT);
        Shipment s = net.shipments.remove(sid);
        if (s == null) return;
        if (!s.returning && s.totalCargoCount() > 0) {
            net.totalLostShipments++;
            net.recordAmbushDanger(s.corridor, truck.blockPosition(), 32);
            AmmoDepotCookoffSystem.triggerVehicleCargoCookoff(level, truck.blockPosition(), s.cargoCookoffEnergy());
            for (ServerPlayer sp : level.players()) {
                if (sp.blockPosition().distSqr(truck.blockPosition()) <= 160.0 * 160.0) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.logistics.convoy_destroyed",
                            TheaterOrdnanceLedger.nodeDisplayName(s.targetNodeId)), true);
                }
            }
        }
        // Strip CASEVAC passenger flag from surviving riders so they aren't permanently stuck if no Field Hospital is nearby
        for (Entity rider : List.copyOf(truck.getPassengers())) {
            if (rider instanceof MilitarySoldier sol && sol.getPersistentData().getBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER)) {
                sol.getPersistentData().remove(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER);
            }
        }
        net.releaseOrCleanupEscorts(level, s, false);
        net.setDirty();
    }

    /** Called directly from NavalSupplyBarge.beginSinking() when combat fire sinks an active sea-lane supply barge! */
    public static void onNavalBargeSunk(ServerLevel level, NavalSupplyBarge barge) {
        if (level == null || barge == null) return;
        var tag = barge.getPersistentData();
        if (!tag.hasUUID(TAG_LOGISTICS_SHIPMENT)) return;
        TheaterLogisticsNetwork net = getIfPresent(level);
        if (net == null) return;
        UUID sid = tag.getUUID(TAG_LOGISTICS_SHIPMENT);
        Shipment s = net.shipments.remove(sid);
        if (s == null) return;
        if (!s.returning && s.totalCargoCount() > 0) {
            net.totalLostShipments++;
            net.recordAmbushDanger(s.corridor, barge.blockPosition(), 38);
            com.codex.blacklight.network.LogisticsMapOverlayPayload snap = null;
            for (ServerPlayer sp : level.players()) {
                if (sp.blockPosition().distSqr(barge.blockPosition()) <= 240.0 * 240.0) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.logistics.barge_sunk",
                            TheaterOrdnanceLedger.nodeDisplayName(s.targetNodeId)), true);
                    if (!(sp instanceof net.neoforged.neoforge.common.util.FakePlayer) && sp.connection != null) {
                        if (snap == null) snap = TheaterLogisticsSync.buildSnapshot(level);
                        TheaterLogisticsSync.sendSnapshotToPlayer(sp, snap);
                    }
                }
            }
        }
        net.releaseOrCleanupEscorts(level, s, false);
        net.setDirty();
    }

    /** Spawns & immediately hydrates a physical NavalSupplyBarge in Futian Harbor (or along a custom water lane for tests). */
    public NavalSupplyBarge spawnHarborBarge(ServerLevel level, String targetNodeId) {
        if (level == null || shipments.size() >= MAX_ACTIVE_SHIPMENTS) return null;
        String resolvedTarget = (targetNodeId == null || targetNodeId.isBlank())
                ? TheaterOrdnanceLedger.NODE_STADIUM_HQ : targetNodeId;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        var ledger = futian ? TheaterOrdnanceLedger.get(level) : TheaterOrdnanceLedger.getIfPresent(level);
        LogisticsNode target = ledger == null ? null : ledger.node(resolvedTarget);
        if (target == null || target.destroyed || !target.operational) return null;

        // If an active inbound shipment already targets this node, return its live barge if hydrated or hydrate it.
        for (Shipment existing : shipments.values()) {
            if (!existing.returning && resolvedTarget.equals(existing.targetNodeId) && existing.isOnSeaLeg()) {
                if (!existing.hydrated) hydrateShipment(level, existing);
                if (existing.bargeUuid != null && level.getEntity(existing.bargeUuid) instanceof NavalSupplyBarge b
                        && !b.isRemoved() && !b.isSinking()) {
                    return b;
                }
            }
        }

        BlockPos midChannel = new BlockPos(500, 63, 1545);
        Shipment shipment = new Shipment(UUID.randomUUID(), SupplyCorridor.SEA_HARBOR_RORO, target.id, target.faction,
                LogisticsConvoyRules.computeEscortTier(corridorDanger(SupplyCorridor.SEA_HARBOR_RORO), true),
                midChannel, level.getGameTime());
        populateManifest(shipment, target);
        if (shipment.cargo.isEmpty()) return null;

        if (futian) {
            buildFutianMaritimeRoute(shipment, target, true);
            // If player is watching from another harbor segment (or mid-channel chunk hasn't reached EntityTicking yet),
            // start at the closest currently entity-ticking water waypoint on the sea leg!
            if (!level.isPositionEntityTicking(shipment.waypoints.getFirst())) {
                int bestIdx = -1;
                double bestDistSq = Double.MAX_VALUE;
                int seaLimit = Math.min(shipment.seaLegEndIndex, shipment.waypoints.size() - 1);
                List<Vec3> viewers = collectViewerAnchors(level);
                for (int wi = 0; wi <= seaLimit; wi++) {
                    BlockPos wp = shipment.waypoints.get(wi);
                    if (level.hasChunkAt(wp) && level.isPositionEntityTicking(wp)) {
                        double d2 = viewers.isEmpty() ? 0.0 : nearestAnchorDistSq(viewers, wp);
                        if (d2 < bestDistSq) {
                            bestDistSq = d2;
                            bestIdx = wi;
                        }
                    }
                }
                if (bestIdx > 0) {
                    shipment.waypointIndex = bestIdx;
                }
            }
        } else {
            shipment.waypoints.add(target.pos);
            shipment.seaLegEndIndex = 0;
        }
        shipment.currentPos = shipment.waypoints.get(Mth.clamp(shipment.waypointIndex, 0, shipment.waypoints.size() - 1)).immutable();
        shipments.put(shipment.id, shipment);
        if (!hydrateShipment(level, shipment)) {
            shipments.remove(shipment.id);
            return null;
        }
        setDirty();
        return shipment.bargeUuid != null && level.getEntity(shipment.bargeUuid) instanceof NavalSupplyBarge b
                && !b.isRemoved() && !b.isSinking() ? b : null;
    }

    /** Deterministic water-lane barge spawner for isolated flat/harbor GameTests. */
    public NavalSupplyBarge spawnBargeOnWaterLane(ServerLevel level, BlockPos waterStart, BlockPos waterEnd, String targetNodeId) {
        if (level == null || waterStart == null || waterEnd == null || shipments.size() >= MAX_ACTIVE_SHIPMENTS) return null;
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        LogisticsNode target = ledger == null ? null : ledger.node(targetNodeId);
        if (target == null || target.destroyed || !target.operational) return null;
        Shipment shipment = new Shipment(UUID.randomUUID(), SupplyCorridor.SEA_HARBOR_RORO, target.id, target.faction,
                EscortTier.NONE, waterStart, level.getGameTime());
        populateManifest(shipment, target);
        if (shipment.cargo.isEmpty()) return null;
        shipment.waypoints.add(waterStart.immutable());
        shipment.waypoints.add(waterEnd.immutable());
        shipment.seaLegEndIndex = 1;
        shipment.currentPos = waterStart.immutable();
        shipments.put(shipment.id, shipment);
        if (!hydrateShipment(level, shipment)) {
            shipments.remove(shipment.id);
            return null;
        }
        setDirty();
        return shipment.bargeUuid != null && level.getEntity(shipment.bargeUuid) instanceof NavalSupplyBarge b
                && !b.isRemoved() && !b.isSinking() ? b : null;
    }

    public boolean hasInboundShipment(String nodeId) {
        if (nodeId == null) return false;
        for (Shipment s : shipments.values()) {
            if (!s.returning && nodeId.equals(s.targetNodeId)) return true;
        }
        return false;
    }

    /** Records an organic ambush or raid along a logistics corridor or city sector so subsequent convoys reroute & escalate escorts! */
    public void recordAmbushDanger(SupplyCorridor corridor, BlockPos pos, int delta) {
        if (delta <= 0) return;
        if (corridor != null) {
            int next = Mth.clamp(corridorDanger.getOrDefault(corridor, 0) + delta, 0, 100);
            corridorDanger.put(corridor, next);
        }
        if (pos != null) {
            long skey = sectorKey(pos);
            int cur = sectorDanger.getOrDefault(skey, 0);
            if (sectorDanger.size() < 256 || sectorDanger.containsKey(skey)) {
                sectorDanger.put(skey, Mth.clamp(cur + delta, 0, 100));
            }
        }
        setDirty();
    }

    public int sectorDangerAt(BlockPos pos) {
        if (pos == null) return 0;
        return sectorDanger.getOrDefault(sectorKey(pos), 0);
    }

    public int sectorDangerAtCoords(int wx, int wz) {
        long skey = (((long) (wx >> 6)) << 32) | ((wz >> 6) & 0xFFFFFFFFL);
        return sectorDanger.getOrDefault(skey, 0);
    }

    private static long sectorKey(BlockPos pos) {
        return (((long) (pos.getX() >> 6)) << 32) | ((pos.getZ() >> 6) & 0xFFFFFFFFL);
    }

    /** Dispatches an urgent resupply shipment toward a needy operational logistics node. */
    public Shipment requestUrgentResupply(ServerLevel level, String targetNodeId) {
        return dispatchShipment(level, targetNodeId, null);
    }

    /**
     * Plans and dispatches a real land highway, sea Ro-Ro/barge, or CVN-78 VERTREP resupply shipment.
     * Passing {@code forcedMode} ("land", "sea", "air") overrides automatic corridor scoring for QA/commander orders.
     */
    public Shipment dispatchShipment(ServerLevel level, String targetNodeId, String forcedMode) {
        if (level == null || targetNodeId == null || shipments.size() >= MAX_ACTIVE_SHIPMENTS) return null;
        if (hasInboundShipment(targetNodeId)) return null;
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null) return null;
        LogisticsNode target = ledger.node(targetNodeId);
        if (target == null || target.destroyed || !target.operational) return null;

        boolean seaCarrierOk = !HarborCondition.isShipLost(level, false);
        boolean harborNodeOk = ledger.node(TheaterOrdnanceLedger.NODE_CVN78_CARRIER) == null
                || (ledger.node(TheaterOrdnanceLedger.NODE_CVN78_CARRIER).operational
                        && !ledger.node(TheaterOrdnanceLedger.NODE_CVN78_CARRIER).destroyed);
        boolean maritimeAvailable = seaCarrierOk && harborNodeOk;
        boolean preferMaritime = "sea".equalsIgnoreCase(forcedMode) || "air".equalsIgnoreCase(forcedMode)
                || target.kind == TheaterOrdnanceLedger.NodeKind.CARRIER_DECK
                || target.kind == TheaterOrdnanceLedger.NodeKind.NAVAL_ESCORT
                || target.kind == TheaterOrdnanceLedger.NodeKind.MAIN_AIRPORT
                || target.kind == TheaterOrdnanceLedger.NodeKind.RELIEF_AIRFIELD;

        List<CorridorCandidate> candidates = new ArrayList<>();
        for (SupplyCorridor c : SupplyCorridor.values()) {
            if ("land".equalsIgnoreCase(forcedMode) && !c.land) continue;
            if ("sea".equalsIgnoreCase(forcedMode) && (c.land || c == SupplyCorridor.AIR_VERTREP)) continue;
            if ("air".equalsIgnoreCase(forcedMode) && c != SupplyCorridor.AIR_VERTREP) continue;
            boolean op = c.land || maritimeAvailable;
            if (c == SupplyCorridor.AIR_VERTREP && target.toAirbaseType() == null
                    && !TheaterOrdnanceLedger.NODE_STADIUM_HQ.equals(target.id)) {
                op = false;
            }
            double dist = Math.hypot(c.x - target.pos.getX(), c.z - target.pos.getZ());
            candidates.add(new CorridorCandidate(c, op, corridorDanger(c), dist));
        }

        SupplyCorridor chosen = LogisticsConvoyRules.pickBestCorridor(candidates, preferMaritime);
        if (chosen == null) return null;

        BlockPos startPos = new BlockPos(chosen.x, chosen.y, chosen.z);
        boolean highValue = target.kind == TheaterOrdnanceLedger.NodeKind.MAIN_AIRPORT
                || target.kind == TheaterOrdnanceLedger.NodeKind.CARRIER_DECK
                || target.kind == TheaterOrdnanceLedger.NodeKind.NAVAL_ESCORT;
        int theaterMaxDanger = 0;
        for (int dv : corridorDanger.values()) theaterMaxDanger = Math.max(theaterMaxDanger, dv);
        int effectiveDanger = Math.max(corridorDanger(chosen), (theaterMaxDanger * 3) / 4);
        EscortTier escort = chosen == SupplyCorridor.AIR_VERTREP
                ? EscortTier.NONE
                : LogisticsConvoyRules.computeEscortTier(effectiveDanger, highValue);

        Shipment shipment = new Shipment(UUID.randomUUID(), chosen, target.id, target.faction,
                escort, startPos, level.getGameTime());
        populateManifest(shipment, target);
        if (shipment.cargo.isEmpty()) return null;

        // Build danger-weighted road path in Futian (or Harbor open-water NavalSupplyBarge channel + shore handoff!)
        boolean isFutian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (!chosen.land && chosen != SupplyCorridor.AIR_VERTREP && isFutian) {
            buildFutianMaritimeRoute(shipment, target, false);
        } else if (chosen != SupplyCorridor.AIR_VERTREP && isFutian && FutianMap.inside(startPos.getX(), startPos.getZ())) {
            appendFutianDepotLeg(shipment, startPos, target);
        }
        if (shipment.waypoints.isEmpty()) {
            buildInterpolatedWaypoints(startPos, target.pos, shipment.waypoints);
        }
        clampWaypointsToLimit(shipment, 128);
        shipment.currentPos = shipment.waypoints.getFirst().immutable();
        shipments.put(shipment.id, shipment);
        setDirty();
        return shipment;
    }

    private void buildFutianMaritimeRoute(Shipment shipment, LogisticsNode target, boolean startMidChannel) {
        if (TheaterOrdnanceLedger.NODE_CVN78_CARRIER.equals(target.id)) {
            if (!startMidChannel) {
                shipment.waypoints.add(FUTIAN_HARBOR_CHANNEL.get(0));
                shipment.waypoints.add(FUTIAN_HARBOR_CHANNEL.get(1));
            }
            shipment.waypoints.add(new BlockPos(500, 63, 1545));
            shipment.waypoints.add(new BlockPos(482, 63, 1545));
            shipment.seaLegEndIndex = shipment.waypoints.size() - 1;
            return;
        }
        if (TheaterOrdnanceLedger.NODE_DDG79_DESTROYER.equals(target.id)) {
            if (!startMidChannel) {
                shipment.waypoints.add(FUTIAN_HARBOR_CHANNEL.get(0));
                shipment.waypoints.add(FUTIAN_HARBOR_CHANNEL.get(1));
            }
            shipment.waypoints.add(new BlockPos(500, 63, 1558));
            shipment.waypoints.add(new BlockPos(514, 63, 1558));
            shipment.seaLegEndIndex = shipment.waypoints.size() - 1;
            return;
        }
        boolean westPortLane = shipment.corridor == SupplyCorridor.SEA_PORT_BARGE && !startMidChannel;
        List<BlockPos> channel = westPortLane ? FUTIAN_PORT_CHANNEL : FUTIAN_HARBOR_CHANNEL;
        BlockPos quay = westPortLane ? FUTIAN_PORT_QUAY : FUTIAN_RORO_QUAY;
        int startIdx = startMidChannel ? 2 : 0;
        for (int i = startIdx; i < channel.size(); i++) {
            shipment.waypoints.add(channel.get(i));
        }
        shipment.seaLegEndIndex = shipment.waypoints.size() - 1;
        // Immediate seawall quay handoff (16m from ramp drop!) -> smooth shore leg to Futian street network!
        shipment.waypoints.add(quay);
        buildInterpolatedWaypoints(quay, FUTIAN_RORO_PIER_LANDING, shipment.waypoints);
        appendFutianDepotLeg(shipment, FUTIAN_RORO_PIER_LANDING, target);
        clampWaypointsToLimit(shipment, 128);
    }

    /** Routes ground convoys cleanly onto street-level approaches for BOTH inside-Futian and southern waterfront hubs (z >= 1232). */
    private void appendFutianDepotLeg(Shipment shipment, BlockPos from, LogisticsNode target) {
        if (TheaterOrdnanceLedger.NODE_STADIUM_HQ.equals(target.id)) {
            BlockPos southStaging = new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.SOUTH + 24);
            appendFutianRoadLeg(shipment, from, southStaging);
            appendUniqueWaypoint(shipment.waypoints, southStaging);
            return;
        }
        if (TheaterOrdnanceLedger.NODE_AIRPORT_MAIN.equals(target.id)) {
            // Route along ReliefRoads to Airport North Gate approach (1008,64,1212), then straight through North Gate (z=1346)!
            BlockPos gateApproach = new BlockPos(1008, 64, 1212);
            appendFutianRoadLeg(shipment, from, gateApproach);
            buildInterpolatedWaypoints(gateApproach, new BlockPos(1008, 64, 1356), shipment.waypoints);
            buildInterpolatedWaypoints(new BlockPos(1008, 64, 1356), new BlockPos(1008, 64, 1456), shipment.waypoints);
            buildInterpolatedWaypoints(new BlockPos(1008, 64, 1456), new BlockPos(1056, 64, 1488), shipment.waypoints);
            return;
        }
        if (TheaterOrdnanceLedger.NODE_FORTRESS_BASTION.equals(target.id)) {
            // Ground-level western coastal road to Fortress staging apron at Y=64 (NEVER curtain wall-top Y=72!)
            BlockPos coastGate = new BlockPos(160, 64, 1212);
            appendFutianRoadLeg(shipment, from, coastGate);
            buildInterpolatedWaypoints(coastGate, new BlockPos(160, 64, 1540), shipment.waypoints);
            return;
        }
        if (TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD.equals(target.id)) {
            BlockPos pierApproach = new BlockPos(644, 64, 1212);
            appendFutianRoadLeg(shipment, from, pierApproach);
            buildInterpolatedWaypoints(pierApproach, new BlockPos(652, 64, 1442), shipment.waypoints);
            return;
        }
        if (FutianMap.inside(target.pos.getX(), target.pos.getZ())) {
            appendFutianRoadLeg(shipment, from, target.pos);
        } else {
            BlockPos southEdge = new BlockPos(Mth.clamp(target.pos.getX(), 32, 1408), 64, 1212);
            appendFutianRoadLeg(shipment, from, southEdge);
            buildInterpolatedWaypoints(southEdge, new BlockPos(target.pos.getX(), 64, target.pos.getZ()), shipment.waypoints);
        }
    }

    private static void appendUniqueWaypoint(List<BlockPos> out, BlockPos wp) {
        if (out.isEmpty() || !out.getLast().equals(wp)) {
            out.add(wp.immutable());
        }
    }

    /** Downsamples long detoured routes cleanly to <= maxWps while strictly preserving start, seaLegEndIndex, and destination! */
    private static void clampWaypointsToLimit(Shipment s, int maxWps) {
        if (s.waypoints.size() <= maxWps) return;
        int n = s.waypoints.size();
        int seaEnd = s.seaLegEndIndex;
        List<BlockPos> kept = new ArrayList<>(maxWps);
        if (seaEnd >= 0 && seaEnd < n - 1) {
            for (int i = 0; i <= seaEnd && kept.size() < maxWps - 2; i++) {
                kept.add(s.waypoints.get(i));
            }
            s.seaLegEndIndex = kept.size() - 1;
            int remStart = seaEnd + 1;
            int remSlots = maxWps - kept.size();
            int remCount = n - remStart;
            for (int k = 0; k < remSlots; k++) {
                int idx = remStart + (remSlots <= 1 ? remCount - 1 : (int) Math.round((double) k * (remCount - 1) / (remSlots - 1)));
                appendUniqueWaypoint(kept, s.waypoints.get(Mth.clamp(idx, remStart, n - 1)));
            }
        } else {
            for (int k = 0; k < maxWps; k++) {
                int idx = (int) Math.round((double) k * (n - 1) / (maxWps - 1));
                appendUniqueWaypoint(kept, s.waypoints.get(Mth.clamp(idx, 0, n - 1)));
            }
            if (s.seaLegEndIndex >= kept.size()) {
                s.seaLegEndIndex = kept.size() - 1;
            }
        }
        s.waypoints.clear();
        s.waypoints.addAll(kept);
    }

    private void appendFutianRoadLeg(Shipment shipment, BlockPos from, BlockPos to) {
        List<BlockPos> road = ReliefRoads.weightedBetween(from, to, tileIdx -> {
            int wx = (tileIdx % ReliefRoads.W) * 4 + 2;
            int wz = (tileIdx / ReliefRoads.W) * 4 + 2;
            int penalty = CivicStadiumLayout.bounds(wx, wz) ? 4096 : 0;
            int d = sectorDangerAtCoords(wx, wz);
            return penalty + (d > 0 ? d / 4 : 0);
        });
        if (!road.isEmpty()) {
            for (int i = 0; i < road.size(); i += 6) {
                BlockPos wp = road.get(i);
                if (shipment.waypoints.isEmpty() || !shipment.waypoints.getLast().equals(wp)) {
                    shipment.waypoints.add(wp);
                }
            }
            if (!shipment.waypoints.getLast().equals(road.getLast())) {
                shipment.waypoints.add(road.getLast());
            }
        }
    }

    private static void buildInterpolatedWaypoints(BlockPos from, BlockPos to, List<BlockPos> out) {
        double dist = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
        int steps = Mth.clamp((int) Math.ceil(dist / 24.0), 2, 48);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int x = (int) Math.round(Mth.lerp(t, from.getX(), to.getX()));
            int y = (int) Math.round(Mth.lerp(t, from.getY(), to.getY()));
            int z = (int) Math.round(Mth.lerp(t, from.getZ(), to.getZ()));
            appendUniqueWaypoint(out, new BlockPos(x, y, z));
        }
    }

    private static void populateManifest(Shipment s, LogisticsNode target) {
        int seaMult = (!s.corridor.land && s.corridor != SupplyCorridor.AIR_VERTREP) ? 2 : 1;
        switch (target.kind) {
            case MAIN_AIRPORT, RELIEF_AIRFIELD, CARRIER_DECK -> {
                s.cargo.put(OrdnanceType.JDAM_BOMB, 4 * seaMult);
                s.cargo.put(OrdnanceType.AAM_MISSILE, 4 * seaMult);
                s.cargo.put(OrdnanceType.GAU8_30MM, 12 * seaMult);
                s.cargo.put(OrdnanceType.AGM_MISSILE, 6 * seaMult);
                s.cargo.put(OrdnanceType.HELI_30MM, 240 * seaMult);
                s.cargo.put(OrdnanceType.HELI_70MM, 42 * seaMult);
                s.cargo.put(OrdnanceType.HELI_HELLFIRE, 8 * seaMult);
            }
            case NAVAL_ESCORT -> {
                s.cargo.put(OrdnanceType.NAVAL_127MM, 48 * seaMult);
                s.cargo.put(OrdnanceType.AA_FLAK, 120 * seaMult);
            }
            case FORWARD_HELIPAD -> {
                s.cargo.put(OrdnanceType.HELI_30MM, 240);
                s.cargo.put(OrdnanceType.HELI_70MM, 56);
                s.cargo.put(OrdnanceType.HELI_HELLFIRE, 8);
            }
            default -> {
                s.cargo.put(OrdnanceType.INFANTRY_AMMO, 300 * seaMult);
                s.cargo.put(OrdnanceType.MG_ROUND, 240 * seaMult);
                s.cargo.put(OrdnanceType.AUTOCANNON_ROUND, 180 * seaMult);
                s.cargo.put(OrdnanceType.TANK_HE, 18 * seaMult);
                s.cargo.put(OrdnanceType.TANK_AP, 12 * seaMult);
                s.cargo.put(OrdnanceType.ARTILLERY_HE, 18 * seaMult);
                s.cargo.put(OrdnanceType.AA_FLAK, 96 * seaMult);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.players().isEmpty()) return;
        long now = level.getGameTime();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        TheaterLogisticsNetwork net = futian ? get(level) : getIfPresent(level);
        if (net == null) return;

        // 20Hz live driving for hydrated convoys near players
        net.tickHydratedVehicles(level, now);

        // 40-tick simulation pulse: advance offscreen shipments, hydrate/dehydrate, decay danger, auto-dispatch needy bases
        if (now % 40L == 17L) {
            net.tickSimulationPulse(level, now, futian, collectViewerAnchors(level));
        }
    }

    /** Public deterministic pulse entry point for live ticks & server GameTests. */
    public void tickSimulationStep(ServerLevel level, long now, List<Vec3> viewerAnchors) {
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        tickSimulationPulse(level, now, futian, viewerAnchors == null ? List.of() : viewerAnchors);
    }

    /** Forces hydration of a specific shipment at its current loaded position (useful for GameTests). */
    public boolean forceHydrateShipment(ServerLevel level, UUID shipmentId) {
        Shipment s = shipmentId == null ? null : shipments.get(shipmentId);
        if (s == null || s.hydrated) return s != null && s.hydrated;
        boolean ok = hydrateShipment(level, s);
        if (ok) setDirty();
        return ok;
    }

    private void tickSimulationPulse(ServerLevel level, long now, boolean futian, List<Vec3> viewerAnchors) {
        boolean dirty = false;
        // 1) Slowly decay corridor & sector danger over time (slower -2/600t so escort escalations persist organically!)
        if (now % 600L == 17L) {
            for (SupplyCorridor c : SupplyCorridor.values()) {
                int cur = corridorDanger.getOrDefault(c, 0);
                if (cur > 0) {
                    corridorDanger.put(c, LogisticsConvoyRules.decayDanger(cur, 2));
                    dirty = true;
                }
            }
            Iterator<Map.Entry<Long, Integer>> sit = sectorDanger.entrySet().iterator();
            while (sit.hasNext()) {
                var e = sit.next();
                int next = LogisticsConvoyRules.decayDanger(e.getValue(), 3);
                if (next <= 0) sit.remove();
                else e.setValue(next);
                dirty = true;
            }
        }

        // 2) Auto-dispatch land/sea/air replenishment when any operational Futian node drops below 45% active primary stock!
        if (futian && now - lastAutoDispatchTick >= 600L && shipments.size() < 4
                && level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            var ledger = TheaterOrdnanceLedger.get(level);
            LogisticsNode neediest = null;
            double lowestRatio = 0.45;
            for (LogisticsNode n : ledger.allNodes().values()) {
                if (n.destroyed || !n.operational || hasInboundShipment(n.id)) continue;
                double ratio = n.primaryStockRatio();
                if (ratio < lowestRatio) {
                    lowestRatio = ratio;
                    neediest = n;
                }
            }
            if (neediest != null) {
                if (dispatchShipment(level, neediest.id, null) != null) {
                    lastAutoDispatchTick = now;
                    dirty = true;
                }
            }
        }

        // 3) Advance offscreen shipments, hydrate near players, dehydrate when players depart
        int hydratedCount = 0;
        for (Shipment s : shipments.values()) if (s.hydrated) hydratedCount++;

        Iterator<Map.Entry<UUID, Shipment>> it = shipments.entrySet().iterator();
        while (it.hasNext()) {
            Shipment s = it.next().getValue();
            if (now - s.createdTick > 14400L) {
                dehydrateShipment(level, s);
                it.remove();
                dirty = true;
                continue;
            }
            if (s.hydrated) {
                double minDistSq = nearestAnchorDistSq(viewerAnchors, s.currentPos);
                if (minDistSq > 124.0 * 124.0) {
                    dehydrateShipment(level, s);
                    hydratedCount = Math.max(0, hydratedCount - 1);
                    if (s.returning && s.backhaulCasualties <= 0) {
                        it.remove();
                    }
                    dirty = true;
                }
                continue;
            }
            // Check if player approached a loaded road waypoint -> hydrate real convoy vehicles (keep returning CASEVAC offscreen to prevent passenger loss!)
            double minDistSq = nearestAnchorDistSq(viewerAnchors, s.currentPos);
            if (!s.returning && s.corridor != SupplyCorridor.AIR_VERTREP
                    && now >= s.rehydrateCooldownUntil
                    && !s.waypoints.isEmpty()
                    && minDistSq <= 88.0 * 88.0 && hydratedCount < MAX_HYDRATED_SHIPMENTS
                    && level.isPositionEntityTicking(s.currentPos)
                    && level.getDifficulty() != Difficulty.PEACEFUL
                    && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
                if (hydrateShipment(level, s)) {
                    hydratedCount++;
                    dirty = true;
                    continue;
                }
            }
            // Offscreen advancement (2 waypoints per 40-tick pulse for air VERTREP, 1 waypoint for road/sea)
            int stepCount = s.corridor == SupplyCorridor.AIR_VERTREP ? 2 : 1;
            if (!s.returning) {
                s.waypointIndex = Math.min(Math.max(0, s.waypoints.size() - 1), s.waypointIndex + stepCount);
                if (!s.waypoints.isEmpty()) s.currentPos = s.waypoints.get(s.waypointIndex);
                if (s.corridor == SupplyCorridor.AIR_VERTREP && level.isPositionEntityTicking(s.currentPos)) {
                    level.sendParticles(ParticleTypes.CLOUD, s.currentPos.getX() + 0.5, s.currentPos.getY() + 18.0,
                            s.currentPos.getZ() + 0.5, 6, 1.5, 0.4, 1.5, 0.02);
                }
                if (s.waypointIndex >= s.waypoints.size() - 1) {
                    completeDelivery(level, s, null);
                    it.remove();
                    dirty = true;
                } else {
                    dirty = true;
                }
            } else {
                int returnEnd = s.returnEndIndex();
                s.waypointIndex = Math.max(returnEnd, s.waypointIndex - stepCount);
                if (!s.waypoints.isEmpty()) s.currentPos = s.waypoints.get(s.waypointIndex);
                if (s.waypointIndex <= returnEnd) {
                    completeReturnBackhaul(level, s, null);
                    it.remove();
                    dirty = true;
                } else {
                    dirty = true;
                }
            }
        }
        if (dirty) setDirty();
    }

    private void tickHydratedVehicles(ServerLevel level, long now) {
        if (shipments.isEmpty()) return;
        boolean dirty = false;
        Iterator<Map.Entry<UUID, Shipment>> it = shipments.entrySet().iterator();
        while (it.hasNext()) {
            Shipment s = it.next().getValue();
            if (!s.hydrated) continue;

            // Sea-lane hydrated NavalSupplyBarge steering, bow Ro-Ro ramp drop, and pier-to-shore handoff!
            if (s.bargeUuid != null) {
                Entity rawBarge = level.getEntity(s.bargeUuid);
                if (rawBarge == null) {
                    if (!level.hasChunkAt(s.currentPos) || !level.isPositionEntityTicking(s.currentPos)) {
                        s.hydrated = false;
                        s.bargeUuid = null;
                        dirty = true;
                        continue;
                    }
                    if (!s.returning && s.totalCargoCount() > 0) {
                        totalLostShipments++;
                        recordAmbushDanger(s.corridor, s.currentPos, 38);
                        AmmoDepotCookoffSystem.triggerVehicleCargoCookoff(level, s.currentPos, s.cargoCookoffEnergy());
                    }
                    it.remove();
                    dirty = true;
                    continue;
                }
                if (!(rawBarge instanceof NavalSupplyBarge barge) || barge.isRemoved()) {
                    it.remove();
                    dirty = true;
                    continue;
                }
                if (barge.isSinking()) {
                    // beginSinking already triggered cook-off and onNavalBargeSunk; remove cleanly if still present
                    it.remove();
                    dirty = true;
                    continue;
                }
                s.currentPos = barge.blockPosition();
                BlockPos goalWp = s.waypoints.isEmpty() ? s.currentPos
                        : s.waypoints.get(Mth.clamp(s.waypointIndex, 0, s.waypoints.size() - 1));
                double gx = goalWp.getX() + 0.5;
                double gz = goalWp.getZ() + 0.5;
                double hdx = gx - barge.getX();
                double hdz = gz - barge.getZ();
                double horizDistSq = hdx * hdx + hdz * hdz;
                Vec3 goalVec = new Vec3(gx, barge.getY(), gz);
                if (s.waypointIndex >= s.seaLegEndIndex && horizDistSq <= 22.0 * 22.0 && !barge.isRampDown()) {
                    barge.setRampDown(true);
                }
                if (horizDistSq <= 10.0 * 10.0) {
                    s.stuckTicks = 0;
                    if (s.waypointIndex >= s.waypoints.size() - 1) {
                        // Direct naval delivery to CVN-78 / DDG-79 alongside mooring (visible 30t ramp-down offload)!
                        if (s.pierUnloadTicks == 0) {
                            barge.setRampDown(true);
                            barge.setCargoLoad(35);
                            level.playSound(null, barge.blockPosition(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.5F, 0.72F);
                        }
                        if (++s.pierUnloadTicks < 30) {
                            continue;
                        }
                        barge.setCargoLoad(0);
                        completeDelivery(level, s, null);
                        barge.discard();
                        s.bargeUuid = null;
                        s.hydrated = false;
                        it.remove();
                        dirty = true;
                        continue;
                    }
                    if (s.waypointIndex >= s.seaLegEndIndex) {
                        // Pier-to-Shore Ro-Ro Handoff: drop ramp visibly for 40t, offload deck cargo, then hydrate shore truck!
                        if (s.pierUnloadTicks == 0) {
                            barge.setRampDown(true);
                            barge.setCargoLoad(35);
                            level.playSound(null, barge.blockPosition(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.5F, 0.72F);
                            level.sendParticles(ParticleTypes.CLOUD, barge.getX(), barge.getY() + 1.5, barge.getZ(), 14, 1.8, 0.5, 1.8, 0.04);
                        }
                        if (++s.pierUnloadTicks < 40) {
                            if (s.pierUnloadTicks == 20) barge.setCargoLoad(0);
                            continue;
                        }
                        barge.discard();
                        s.bargeUuid = null;
                        s.hydrated = false;
                        s.pierUnloadTicks = 0;
                        s.waypointIndex = Math.min(s.waypoints.size() - 1, s.seaLegEndIndex + 1);
                        s.currentPos = s.waypoints.get(s.waypointIndex);
                        if (level.isPositionEntityTicking(s.currentPos)) {
                            hydrateShipment(level, s);
                        }
                        dirty = true;
                        continue;
                    }
                    s.waypointIndex++;
                    dirty = true;
                } else {
                    barge.steerToward(goalVec, 0.28);
                    if (barge.lastActualMoveSq() >= 1.0E-4) {
                        s.stuckTicks = 0;
                    } else if (++s.stuckTicks > 160) {
                        dehydrateShipment(level, s);
                        if (!s.waypoints.isEmpty()) {
                            s.waypointIndex = Math.min(s.waypoints.size() - 1, s.waypointIndex + 1);
                            s.currentPos = s.waypoints.get(s.waypointIndex);
                        }
                        s.rehydrateCooldownUntil = now + 120L;
                        s.stuckTicks = 0;
                        dirty = true;
                    }
                }
                continue;
            }

            Entity rawTruck = s.cargoTruckUuid == null ? null : level.getEntity(s.cargoTruckUuid);
            if (rawTruck == null) {
                // Chunk unloaded while player departed: preserve returning CASEVAC for offscreen completion!
                if (!level.hasChunkAt(s.currentPos) || !level.isPositionEntityTicking(s.currentPos)) {
                    releaseOrCleanupEscorts(level, s, true, true);
                    s.hydrated = false;
                    s.cargoTruckUuid = null;
                    s.escortVehicleUuids.clear();
                    s.crewUuids.clear();
                    if (s.returning && s.backhaulCasualties <= 0) {
                        it.remove();
                    }
                    dirty = true;
                    continue;
                }
                // Entity vanished inside an actively ticking chunk (e.g. kill command / already destroyed)
                if (!s.returning && s.totalCargoCount() > 0) {
                    totalLostShipments++;
                    recordAmbushDanger(s.corridor, s.currentPos, 32);
                    AmmoDepotCookoffSystem.triggerVehicleCargoCookoff(level, s.currentPos, s.cargoCookoffEnergy());
                }
                releaseOrCleanupEscorts(level, s, false);
                it.remove();
                dirty = true;
                continue;
            }
            if (!(rawTruck instanceof MilitaryVehicle truck) || truck.isRemoved() || truck.health() <= 0) {
                if (!s.returning && s.totalCargoCount() > 0) {
                    totalLostShipments++;
                    recordAmbushDanger(s.corridor, s.currentPos, 32);
                    AmmoDepotCookoffSystem.triggerVehicleCargoCookoff(level, s.currentPos, s.cargoCookoffEnergy());
                    for (ServerPlayer sp : level.players()) {
                        if (sp.blockPosition().distSqr(s.currentPos) <= 160.0 * 160.0) {
                            sp.displayClientMessage(Component.translatable("message.blacklight.logistics.convoy_destroyed",
                                    TheaterOrdnanceLedger.nodeDisplayName(s.targetNodeId)), true);
                        }
                    }
                }
                releaseOrCleanupEscorts(level, s, false);
                it.remove();
                dirty = true;
                continue;
            }
            // If player boarded or RTS-ordered the truck, release from automated logistics loop and untag escorts cleanly!
            if (truck.playerOwner() != null || truck.getPassengers().stream().anyMatch(Player.class::isInstance)
                    || MilitaryRtsServer.hasActiveRtsVehicleOrder(level, truck.getUUID())) {
                truck.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                truck.getPersistentData().remove(TAG_LOGISTICS_TRUCK);
                releaseOrCleanupEscorts(level, s, false);
                s.hydrated = false;
                it.remove();
                dirty = true;
                continue;
            }
            s.currentPos = truck.blockPosition();

            // Emit organic diesel/convoy sound signature every 40t so nearby intelligent infected can detect & ambush!
            if (now % 40L == 0L) {
                com.codex.blacklight.city.UrbanTrafficDisasterSystem.reportNoiseAttraction(level, s.currentPos, 36.0);
                // If escort tier requests air cover and convoy took damage, summon organic HelicopterSupport!
                if (s.escortTier.requestAirCover && !s.airCoverRequested && truck.health() < truck.maxHealth() * 0.85F) {
                    if (HelicopterSupport.requestAt(level, truck, truck.position(), null)) {
                        s.airCoverRequested = true;
                        dirty = true;
                    }
                }
            }

            BlockPos goalWp = s.waypoints.isEmpty() ? s.currentPos
                    : s.waypoints.get(Mth.clamp(s.waypointIndex, 0, s.waypoints.size() - 1));
            Vec3 goalVec = Vec3.atBottomCenterOf(goalWp);
            if (truck.position().distanceToSqr(goalVec) <= 12.0 * 12.0) {
                s.stuckTicks = 0;
                if (!s.returning) {
                    if (s.waypointIndex >= s.waypoints.size() - 1) {
                        completeDelivery(level, s, truck);
                        if (s.backhaulCasualties > 0) {
                            // Turn around with CASEVAC casualties back toward rear hospital/gate (never below returnEndIndex into water)!
                            s.returning = true;
                            s.waypointIndex = Math.max(s.returnEndIndex(), s.waypoints.size() - 2);
                        } else {
                            dehydrateShipment(level, s);
                            it.remove();
                        }
                        dirty = true;
                        continue;
                    }
                    s.waypointIndex++;
                } else {
                    int returnEnd = s.returnEndIndex();
                    if (s.waypointIndex <= returnEnd) {
                        completeReturnBackhaul(level, s, truck);
                        dehydrateShipment(level, s);
                        it.remove();
                        dirty = true;
                        continue;
                    }
                    s.waypointIndex--;
                }
            } else {
                // Never ghost-drive a cargo truck whose driver is dead or engine is stopped!
                boolean moved = truck.engineRunning() && !truck.controlLocked() && driveLogisticsVehicle(truck, goalVec, 0.70);
                if (!moved) {
                    if (++s.stuckTicks > 160) {
                        // Advance offscreen cleanly past pileup/terrain & cool down rehydration so it never loops in place!
                        dehydrateShipment(level, s);
                        if (s.returning && s.backhaulCasualties <= 0) {
                            it.remove();
                        } else {
                            if (!s.waypoints.isEmpty()) {
                                int step = s.returning ? -1 : 1;
                                int minWp = s.returning ? s.returnEndIndex() : 0;
                                s.waypointIndex = Mth.clamp(s.waypointIndex + step, minWp, s.waypoints.size() - 1);
                                s.currentPos = s.waypoints.get(s.waypointIndex);
                            }
                            s.rehydrateCooldownUntil = now + 120L;
                            s.stuckTicks = 0;
                        }
                        dirty = true;
                        continue;
                    }
                } else {
                    s.stuckTicks = 0;
                }
            }

            // Drive escort APC/Tank in staggered security formation around the cargo truck (respecting driver & engine!)
            for (int i = 0; i < s.escortVehicleUuids.size(); i++) {
                Entity rawEsc = level.getEntity(s.escortVehicleUuids.get(i));
                if (rawEsc instanceof MilitaryVehicle esc && !esc.isRemoved() && esc.health() > 0
                        && esc.engineRunning() && !esc.controlLocked()
                        && esc.playerOwner() == null && esc.getPassengers().stream().noneMatch(Player.class::isInstance)
                        && !MilitaryRtsServer.hasActiveRtsVehicleOrder(level, esc.getUUID())) {
                    double offset = i == 0 ? 11.0 : -10.0;
                    Vec3 slot = com.codex.blacklight.military.ArmoredConvoySystem.computeSlotTarget(
                            truck.position(), goalVec, offset);
                    driveLogisticsVehicle(esc, slot, 0.80);
                }
            }
        }
        if (dirty) setDirty();
    }

    private boolean hydrateShipment(ServerLevel level, Shipment s) {
        BlockPos bp = s.currentPos;
        if (!level.hasChunkAt(bp) || !level.isPositionEntityTicking(bp)
                || !level.getWorldBorder().isWithinBounds(bp)) {
            return false;
        }
        // Maritime sea-lane leg: hydrate physical attackable & sinkable NavalSupplyBarge (LCU)!
        if (s.isOnSeaLeg()) {
            AABB scan = new AABB(bp).inflate(48.0, 16.0, 48.0);
            for (NavalSupplyBarge existing : level.getEntitiesOfClass(NavalSupplyBarge.class, scan,
                    b -> !b.isRemoved() && !b.isSinking()
                            && b.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)
                            && s.id.equals(b.getPersistentData().getUUID(TAG_LOGISTICS_SHIPMENT)))) {
                s.bargeUuid = existing.getUUID();
                s.hydrated = true;
                return true;
            }
            NavalSupplyBarge barge = ModEntities.NAVAL_SUPPLY_BARGE.get().create(level);
            if (barge == null) return false;
            BlockPos nextWp = s.waypoints.isEmpty() ? bp.north(8)
                    : s.waypoints.get(Mth.clamp(s.waypointIndex + 1, 0, s.waypoints.size() - 1));
            float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-(nextWp.getX() - bp.getX()), nextWp.getZ() - bp.getZ())));
            double spawnY = resolveWaterSurfaceY(level, bp);
            barge.moveTo(bp.getX() + 0.5, spawnY, bp.getZ() + 0.5, yaw, 0.0F);
            barge.configure(s.id, s.targetNodeId, s.faction == MilitaryFaction.BLACKWATCH, 100, Math.max(60.0F, s.cargoCookoffEnergy()));
            if (!level.addFreshEntity(barge)) return false;
            s.bargeUuid = barge.getUUID();
            s.cargoTruckUuid = null;
            s.hydrated = true;
            return true;
        }
        // Reconcile any previously saved truck AND escorts with matching shipment UUID to prevent duplicates/orphans!
        AABB scan = new AABB(bp).inflate(48.0, 16.0, 48.0);
        MilitaryVehicle existingTruck = null;
        List<MilitaryVehicle> existingEscorts = new ArrayList<>();
        for (MilitaryVehicle existing : level.getEntitiesOfClass(MilitaryVehicle.class, scan,
                v -> !v.isRemoved() && v.health() > 0
                        && v.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)
                        && s.id.equals(v.getPersistentData().getUUID(TAG_LOGISTICS_SHIPMENT)))) {
            if (existing.getPersistentData().getBoolean(TAG_LOGISTICS_TRUCK)) {
                existingTruck = existing;
            } else {
                existingEscorts.add(existing);
            }
        }
        if (existingTruck != null) {
            s.cargoTruckUuid = existingTruck.getUUID();
            s.escortVehicleUuids.clear();
            s.crewUuids.clear();
            for (Entity p : existingTruck.getPassengers()) s.crewUuids.add(p.getUUID());
            for (MilitaryVehicle esc : existingEscorts) {
                s.escortVehicleUuids.add(esc.getUUID());
                for (Entity p : esc.getPassengers()) s.crewUuids.add(p.getUUID());
            }
            s.hydrated = true;
            return true;
        }
        // Discard any stray orphaned escorts from a prior partial unload before spawning fresh convoy escorts
        for (MilitaryVehicle stray : existingEscorts) {
            if (stray.playerOwner() == null && stray.getPassengers().stream().noneMatch(Player.class::isInstance)) {
                for (Entity p : List.copyOf(stray.getPassengers())) {
                    if (p instanceof MilitarySoldier sol && sol.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)) {
                        sol.discard();
                    }
                }
                stray.discard();
            }
        }
        boolean watch = s.faction == MilitaryFaction.BLACKWATCH;
        var truckType = watch ? ModEntities.BLACKWATCH_TRUCK.get() : ModEntities.MILITARY_TRUCK.get();
        BlockPos nextWp = s.waypoints.isEmpty() ? bp.south(8)
                : s.waypoints.get(Mth.clamp(s.waypointIndex + (s.returning ? -1 : 1), 0, s.waypoints.size() - 1));
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(nextWp.getX() - bp.getX(), nextWp.getZ() - bp.getZ())));

        MilitaryVehicle truck = spawnLogisticsVehicle(level, truckType, bp, yaw, FieldEquipment.WORKSHOP, watch, s.id, true);
        if (truck == null) return false;
        s.cargoTruckUuid = truck.getUUID();
        s.escortVehicleUuids.clear();
        s.crewUuids.clear();
        for (Entity p : truck.getPassengers()) s.crewUuids.add(p.getUUID());

        if (s.escortTier.escortVehicles >= 1) {
            var apcType = watch ? ModEntities.BLACKWATCH_APC.get() : ModEntities.MILITARY_APC.get();
            BlockPos leadBp = bp.offset(Mth.floor(Math.sin(Math.toRadians(yaw)) * 9), 0, Mth.floor(Math.cos(Math.toRadians(yaw)) * 9));
            MilitaryVehicle apc = spawnLogisticsVehicle(level, apcType, leadBp, yaw, null, watch, s.id, false);
            if (apc != null) {
                s.escortVehicleUuids.add(apc.getUUID());
                for (Entity p : apc.getPassengers()) s.crewUuids.add(p.getUUID());
            }
        }
        if (s.escortTier.escortVehicles >= 2) {
            var tankType = watch ? ModEntities.BLACKWATCH_TANK.get() : ModEntities.MILITARY_TANK.get();
            BlockPos rearBp = bp.offset(-Mth.floor(Math.sin(Math.toRadians(yaw)) * 9), 0, -Mth.floor(Math.cos(Math.toRadians(yaw)) * 9));
            MilitaryVehicle tank = spawnLogisticsVehicle(level, tankType, rearBp, yaw, null, watch, s.id, false);
            if (tank != null) {
                s.escortVehicleUuids.add(tank.getUUID());
                for (Entity p : tank.getPassengers()) s.crewUuids.add(p.getUUID());
            }
        }
        s.hydrated = true;
        return true;
    }

    private static final int[][] STREET_SCAN_OFFSETS = {
            {0, 0}, {6, 0}, {-6, 0}, {0, 6}, {0, -6}, {6, 6}, {-6, 6}, {6, -6}, {-6, -6},
            {12, 0}, {-12, 0}, {0, 12}, {0, -12}
    };

    private static MilitaryVehicle spawnLogisticsVehicle(ServerLevel level,
                                                         net.minecraft.world.entity.EntityType<MilitaryVehicle> type,
                                                         BlockPos approx, float yaw, FieldEquipment equip,
                                                         boolean watch, UUID shipmentId, boolean isCargoTruck) {
        MilitaryVehicle trial = type.create(level);
        if (trial == null) return null;
        MilitaryVehicle v = null;
        for (int[] off : STREET_SCAN_OFFSETS) {
            BlockPos cand = approx.offset(off[0], 0, off[1]);
            if (!level.hasChunkAt(cand) || !level.isPositionEntityTicking(cand)
                    || !level.getWorldBorder().isWithinBounds(cand)) {
                continue;
            }
            int gy = MilitaryRtsServer.resolveStreetVehicleGroundY(level, cand);
            if (gy == Integer.MIN_VALUE) {
                continue;
            }
            BlockPos groundBelow = new BlockPos(cand.getX(), gy - 1, cand.getZ());
            BlockPos spawnCell = new BlockPos(cand.getX(), gy, cand.getZ());
            // Never hydrate ground cargo trucks or armor onto open water/ocean or high rooftops!
            if (!level.getFluidState(groundBelow).isEmpty() || !level.getFluidState(spawnCell).isEmpty()) {
                continue;
            }
            trial.moveTo(cand.getX() + 0.5, gy, cand.getZ() + 0.5, yaw, 0.0F);
            if (!level.noCollision(trial)) continue;
            v = trial;
            break;
        }
        if (v == null) return null;
        if (equip != null) {
            v.fitEquipment(equip);
            v.loadServiceStock(FieldEquipment.CAPACITY);
        }
        v.inventory().issueInitialLoadout();
        v.getPersistentData().putUUID(TAG_LOGISTICS_SHIPMENT, shipmentId);
        v.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
        if (isCargoTruck) v.getPersistentData().putBoolean(TAG_LOGISTICS_TRUCK, true);
        if (!level.addFreshEntity(v)) return null;
        v.syncVehicleState();

        var crewType = watch ? ModEntities.BLACKWATCH_SOLDIER.get() : ModEntities.MILITARY_SOLDIER.get();
        int crewNeed = "truck".equals(v.chassisId()) ? 1 : 2;
        for (int i = 0; i < crewNeed; i++) {
            MilitarySoldier crew = crewType.create(level);
            if (crew == null) continue;
            crew.moveTo(v.getX(), v.getY(), v.getZ(), yaw, 0.0F);
            crew.initializeWeapon();
            crew.getPersistentData().putUUID(TAG_LOGISTICS_SHIPMENT, shipmentId);
            crew.getPersistentData().putBoolean("BlacklightAssimilationSettled", true);
            if (level.addFreshEntity(crew)) {
                crew.startRiding(v, true);
            }
        }
        return v;
    }

    private void dehydrateShipment(ServerLevel level, Shipment s) {
        if (!s.hydrated) return;
        if (s.bargeUuid != null && level.getEntity(s.bargeUuid) instanceof NavalSupplyBarge barge && !barge.isRemoved() && !barge.isSinking()) {
            barge.discard();
        }
        s.bargeUuid = null;
        s.pierUnloadTicks = 0;
        releaseOrCleanupEscorts(level, s, true, true);
        s.hydrated = false;
        s.cargoTruckUuid = null;
        s.escortVehicleUuids.clear();
        s.crewUuids.clear();
    }

    private void releaseOrCleanupEscorts(ServerLevel level, Shipment s, boolean removeTruck) {
        releaseOrCleanupEscorts(level, s, removeTruck, false);
    }

    private void releaseOrCleanupEscorts(ServerLevel level, Shipment s, boolean removeTruck, boolean preserveOffscreenCasevac) {
        int dehydratedCasevac = 0;
        if (removeTruck && s.cargoTruckUuid != null && level.getEntity(s.cargoTruckUuid) instanceof MilitaryVehicle truck) {
            boolean playerAboard = truck.playerOwner() != null || truck.getPassengers().stream().anyMatch(Player.class::isInstance);
            for (Entity rider : List.copyOf(truck.getPassengers())) {
                if (rider instanceof MilitarySoldier sol && sol.getPersistentData().getBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER)) {
                    if (preserveOffscreenCasevac && !playerAboard && s.returning) {
                        // Seamlessly transition CASEVAC riders into offscreen transit (discard live mob cleanly, preserve count!)
                        sol.discard();
                        dehydratedCasevac++;
                    } else {
                        sol.stopRiding();
                        sol.getPersistentData().remove(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER);
                    }
                } else if (!playerAboard && rider instanceof MilitarySoldier sol && sol.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)) {
                    sol.discard();
                } else if (playerAboard && rider instanceof MilitarySoldier sol) {
                    sol.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                }
            }
            if (playerAboard) {
                truck.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                truck.getPersistentData().remove(TAG_LOGISTICS_TRUCK);
            } else {
                truck.discard();
            }
        }
        if (removeTruck) {
            if (preserveOffscreenCasevac && s.returning) {
                s.backhaulCasualties = Math.max(s.backhaulCasualties, dehydratedCasevac);
            } else {
                s.backhaulCasualties = 0;
            }
        }
        for (UUID escId : s.escortVehicleUuids) {
            if (!(level.getEntity(escId) instanceof MilitaryVehicle esc) || esc.isRemoved()) continue;
            boolean playerAboard = esc.playerOwner() != null || esc.getPassengers().stream().anyMatch(Player.class::isInstance);
            if (!removeTruck || playerAboard) {
                // On combat loss or player occupancy, release surviving escorts organically instead of deleting them!
                esc.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                for (Entity rider : List.copyOf(esc.getPassengers())) {
                    rider.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                }
            } else {
                for (Entity rider : List.copyOf(esc.getPassengers())) {
                    if (rider instanceof MilitarySoldier sol && sol.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)) {
                        sol.discard();
                    }
                }
                esc.discard();
            }
        }
    }

    /** Honestly delivers shipment ordnance manifest into TheaterOrdnanceLedger & checks Backhaul CASEVAC! */
    private void completeDelivery(ServerLevel level, Shipment s, MilitaryVehicle hydratedTruck) {
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        var node = ledger == null ? null : ledger.node(s.targetNodeId);
        // If target depot was destroyed or fell mid-transit, do NOT credit delivery or detach armor into a dead ruin!
        if (node == null || node.destroyed || !node.operational) {
            s.cargo.clear();
            return;
        }
        int deliveredTotal = 0;
        for (var entry : s.cargo.entrySet()) {
            deliveredTotal += ledger.resupplyNode(s.targetNodeId, entry.getKey(), entry.getValue());
        }
        s.cargo.clear();
        if (deliveredTotal <= 0) return;
        totalDeliveredShipments++;
        // Replenishing a depot with fresh pallets & engineering supplies also repairs +10 depotIntegrity!
        if (node.depotIntegrity < 100) {
            node.depotIntegrity = Math.min(100, node.depotIntegrity + 10);
            ledger.setDirty();
        }
        BlockPos destPos = node.pos;
        var wardSim = WardSimLedger.getIfPresent(level);
        if (wardSim != null && FutianMap.inside(destPos.getX(), destPos.getZ())) {
            wardSim.addAmmo(destPos, Math.min(250, Math.max(25, deliveredTotal / 4)), level.getGameTime());
        }
        if (level.hasChunkAt(destPos)) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, destPos.getX() + 0.5, destPos.getY() + 1.5, destPos.getZ() + 0.5,
                    16, 1.5, 0.8, 1.5, 0.03);
            level.playSound(null, destPos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.2F, 1.15F);
        }
        // Armor Reinforcement: when a hydrated heavy/sea convoy delivers to an under-strength base, detach 1 escort APC on garrison duty!
        BlockPos unloadPos = hydratedTruck != null ? hydratedTruck.blockPosition() : destPos;
        if (hydratedTruck != null && !s.escortVehicleUuids.isEmpty()
                && (level.isPositionEntityTicking(destPos) || level.isPositionEntityTicking(unloadPos))) {
            int aroundDest = level.isPositionEntityTicking(destPos)
                    ? level.getEntitiesOfClass(MilitaryVehicle.class, new AABB(destPos).inflate(48.0, 14.0, 48.0),
                            v -> !v.isRemoved() && v.health() > 0 && !"truck".equals(v.chassisId())
                                    && !v.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)).size()
                    : 0;
            int aroundUnload = unloadPos.distSqr(destPos) > 16.0 * 16.0
                    ? level.getEntitiesOfClass(MilitaryVehicle.class, new AABB(unloadPos).inflate(48.0, 14.0, 48.0),
                            v -> !v.isRemoved() && v.health() > 0 && !"truck".equals(v.chassisId())
                                    && !v.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)).size()
                    : aroundDest;
            int localArmor = Math.max(aroundDest, aroundUnload);
            if (localArmor < 2) {
                Iterator<UUID> eit = s.escortVehicleUuids.iterator();
                while (eit.hasNext()) {
                    UUID escId = eit.next();
                    Entity rawEsc = level.getEntity(escId);
                    if (rawEsc instanceof MilitaryVehicle esc && !esc.isRemoved() && esc.health() > 0) {
                        eit.remove();
                        esc.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                        for (Entity rider : esc.getPassengers()) {
                            rider.getPersistentData().remove(TAG_LOGISTICS_SHIPMENT);
                        }
                        totalArmorReinforced++;
                        break;
                    } else if (rawEsc == null || rawEsc.isRemoved()) {
                        eit.remove();
                    }
                }
            }
        }
        // Backhaul CASEVAC: empty supply truck picks up up to 2 wounded same-faction soldiers within 32m!
        if (hydratedTruck != null && !hydratedTruck.isRemoved() && hydratedTruck.health() > 0) {
            s.backhaulCasualties = boardBackhaulCasualties(level, hydratedTruck);
        }
    }

    /** Boards up to 2 wounded same-faction non-combat soldiers within 32m onto an empty returning supply truck for CASEVAC! */
    public static int boardBackhaulCasualties(ServerLevel level, MilitaryVehicle supplyTruck) {
        if (level == null || supplyTruck == null || supplyTruck.isRemoved() || supplyTruck.health() <= 0) return 0;
        int maxSeats = supplyTruck.definition().seats().size();
        if (supplyTruck.getPassengers().size() >= maxSeats) return 0;
        AABB box = supplyTruck.getBoundingBox().inflate(32.0, 8.0, 32.0);
        int boarded = 0;
        for (MilitarySoldier wounded : level.getEntitiesOfClass(MilitarySoldier.class, box,
                s -> s.isAlive() && !s.isRemoved() && !s.isPassenger() && !s.isTrafficCrew()
                        && s.faction() == supplyTruck.faction()
                        && s.tacticsAvailable() && s.getTarget() == null && !s.hasActiveRtsOrder()
                        && !s.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                        && !BlacklightInfectionSystem.isInfected(s) && !CasualtyRescueSystem.isDowned(s)
                        && !s.getPersistentData().hasUUID(TAG_LOGISTICS_SHIPMENT)
                        && (s.getHealth() < s.getMaxHealth() * 0.75F
                                || s.getPersistentData().getLong(FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE) > 0L))) {
            if (boarded >= 2 || supplyTruck.getPassengers().size() >= maxSeats) break;
            if (wounded.startRiding(supplyTruck, false) && wounded.getVehicle() == supplyTruck) {
                wounded.getPersistentData().putBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER, true);
                wounded.heal(4.0F); // immediate en-route field stabilization
                level.sendParticles(ParticleTypes.HEART, wounded.getX(), wounded.getY() + 1.5, wounded.getZ(), 3, 0.25, 0.2, 0.25, 0.02);
                boarded++;
            }
        }
        return boarded;
    }

    private void completeReturnBackhaul(ServerLevel level, Shipment s, MilitaryVehicle hydratedTruck) {
        int rescued = 0;
        if (hydratedTruck != null) {
            for (Entity rider : List.copyOf(hydratedTruck.getPassengers())) {
                if (rider instanceof MilitarySoldier sol && sol.getPersistentData().getBoolean(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER)) {
                    sol.stopRiding();
                    sol.getPersistentData().remove(FieldMedicalEvacSystem.TAG_CASEVAC_PASSENGER);
                    sol.getPersistentData().remove(FieldMedicalEvacSystem.TAG_AWAITING_CASEVAC_SINCE);
                    sol.setHealth(sol.getMaxHealth());
                    level.sendParticles(ParticleTypes.HEART, sol.getX(), sol.getY() + 1.5, sol.getZ(), 8, 0.4, 0.3, 0.4, 0.02);
                    rescued++;
                }
            }
        } else {
            rescued = s.backhaulCasualties;
        }
        s.backhaulCasualties = 0;
        if (rescued > 0) {
            totalBackhaulEvacuated += rescued;
        }
    }

    private static boolean driveLogisticsVehicle(MilitaryVehicle v, Vec3 target, double speedFactor) {
        Vec3 delta = target.subtract(v.position());
        if (delta.x * delta.x + delta.z * delta.z <= 4.0 * 4.0) return true;
        float desiredYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.x, delta.z)));
        float yawDiff = Mth.wrapDegrees(desiredYaw - v.getYRot());
        float yawStep = Mth.clamp(yawDiff, -5.0F, 5.0F);
        double speed = Math.abs(yawDiff) > 50.0F ? 0.04 : v.definition().maxSpeed() * speedFactor;
        Vec3 before = v.position();
        float beforeYaw = v.getYRot();
        v.moveVehicle(speed, yawStep);
        if (Math.abs(yawDiff) > 50.0F) {
            return Math.abs(Mth.wrapDegrees(v.getYRot() - beforeYaw)) >= 0.5F
                    || v.position().distanceToSqr(before) >= 1e-4;
        }
        return v.position().distanceToSqr(before) >= 1e-4;
    }

    private static double resolveWaterSurfaceY(ServerLevel level, BlockPos bp) {
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos p = bp.offset(0, dy, 0);
            if (level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER) && level.getFluidState(p.above()).isEmpty()) {
                return p.getY() + 0.05;
            }
        }
        return bp.getY() + 0.05;
    }

    private static List<Vec3> collectViewerAnchors(ServerLevel level) {
        List<Vec3> anchors = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) anchors.add(p.position());
        }
        return anchors;
    }

    private static double nearestAnchorDistSq(List<Vec3> anchors, BlockPos pos) {
        double best = Double.MAX_VALUE;
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        for (Vec3 a : anchors) {
            double d2 = a.distanceToSqr(x, y, z);
            if (d2 < best) best = d2;
        }
        return best;
    }

    public static int reportConvoysToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        TheaterLogisticsNetwork net = futian ? get(level) : getIfPresent(level);
        if (net == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.convoys_header",
                net.shipments.size(), net.totalDeliveredShipments, net.totalLostShipments, net.totalBackhaulEvacuated));
        for (Shipment s : net.shipments.values()) {
            Component dir = Component.translatable(s.returning
                    ? "message.blacklight.logistics.dir_return"
                    : "message.blacklight.logistics.dir_inbound");
            Component esc = Component.translatable("message.blacklight.logistics.escort_"
                    + s.escortTier.name().toLowerCase(java.util.Locale.ROOT));
            Component hyd = Component.translatable(s.hydrated
                    ? "message.blacklight.logistics.state_live"
                    : "message.blacklight.logistics.state_transit");
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.convoy_row",
                    dir, TheaterOrdnanceLedger.nodeDisplayName(s.targetNodeId), esc,
                    s.totalCargoCount(), s.waypointIndex, s.waypoints.size(), hyd, s.backhaulCasualties));
        }
        return net.shipments.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Delivered", totalDeliveredShipments);
        tag.putInt("Lost", totalLostShipments);
        tag.putInt("BackhaulEvac", totalBackhaulEvacuated);
        tag.putInt("ArmorReinforced", totalArmorReinforced);
        tag.putLong("LastAuto", lastAutoDispatchTick);

        CompoundTag cd = new CompoundTag();
        for (var e : corridorDanger.entrySet()) {
            if (e.getValue() > 0) cd.putInt(e.getKey().name(), e.getValue());
        }
        tag.put("CorridorDanger", cd);

        if (!sectorDanger.isEmpty()) {
            int n = Math.min(256, sectorDanger.size());
            long[] keys = new long[n];
            int[] vals = new int[n];
            int idx = 0;
            for (var e : sectorDanger.entrySet()) {
                if (idx >= n) break;
                keys[idx] = e.getKey();
                vals[idx] = e.getValue();
                idx++;
            }
            tag.putLongArray("SectorDangerKeys", keys);
            tag.putIntArray("SectorDangerVals", vals);
        }

        ListTag sList = new ListTag();
        for (Shipment s : shipments.values()) {
            CompoundTag st = new CompoundTag();
            st.putUUID("Id", s.id);
            st.putString("Corridor", s.corridor.name());
            st.putString("Target", s.targetNodeId);
            st.putString("Faction", s.faction.name());
            st.putString("Escort", s.escortTier.name());
            st.putLong("Pos", s.currentPos.asLong());
            st.putInt("WpIdx", s.waypointIndex);
            st.putInt("SeaLegEnd", s.seaLegEndIndex);
            st.putBoolean("Ret", s.returning);
            st.putInt("Casevac", s.backhaulCasualties);
            st.putLong("Created", s.createdTick);
            st.putBoolean("AirCover", s.airCoverRequested);
            long[] wps = new long[s.waypoints.size()];
            for (int i = 0; i < s.waypoints.size(); i++) wps[i] = s.waypoints.get(i).asLong();
            st.putLongArray("Wps", wps);
            CompoundTag cg = new CompoundTag();
            for (var ce : s.cargo.entrySet()) {
                if (ce.getValue() > 0) cg.putInt(ce.getKey().name(), ce.getValue());
            }
            st.put("Cargo", cg);
            sList.add(st);
        }
        tag.put("Shipments", sList);
        return tag;
    }

    public static TheaterLogisticsNetwork load(CompoundTag tag, HolderLookup.Provider registries) {
        TheaterLogisticsNetwork net = new TheaterLogisticsNetwork();
        net.totalDeliveredShipments = Math.max(0, tag.getInt("Delivered"));
        net.totalLostShipments = Math.max(0, tag.getInt("Lost"));
        net.totalBackhaulEvacuated = Math.max(0, tag.getInt("BackhaulEvac"));
        net.totalArmorReinforced = Math.max(0, tag.getInt("ArmorReinforced"));
        net.lastAutoDispatchTick = Math.max(0L, tag.getLong("LastAuto"));
        CompoundTag cd = tag.getCompound("CorridorDanger");
        for (SupplyCorridor c : SupplyCorridor.values()) {
            if (cd.contains(c.name())) {
                net.corridorDanger.put(c, Mth.clamp(cd.getInt(c.name()), 0, 100));
            }
        }
        long[] sKeys = tag.getLongArray("SectorDangerKeys");
        int[] sVals = tag.getIntArray("SectorDangerVals");
        for (int i = 0; i < Math.min(256, Math.min(sKeys.length, sVals.length)); i++) {
            int v = Mth.clamp(sVals[i], 0, 100);
            if (v > 0) net.sectorDanger.put(sKeys[i], v);
        }
        ListTag sList = tag.getList("Shipments", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_ACTIVE_SHIPMENTS, sList.size()); i++) {
            CompoundTag st = sList.getCompound(i);
            if (!st.hasUUID("Id")) continue;
            SupplyCorridor cor = parseEnum(SupplyCorridor.class, st.getString("Corridor"), SupplyCorridor.LAND_NW_GATE);
            MilitaryFaction fac = parseEnum(MilitaryFaction.class, st.getString("Faction"), MilitaryFaction.MILITARY);
            EscortTier esc = parseEnum(EscortTier.class, st.getString("Escort"), EscortTier.NONE);
            Shipment s = new Shipment(st.getUUID("Id"), cor, st.getString("Target"), fac, esc,
                    BlockPos.of(st.getLong("Pos")), Math.max(0L, st.getLong("Created")));
            // Returning CASEVAC shipments with active offscreen count persist across reload; empty returns drop cleanly!
            boolean ret = st.getBoolean("Ret");
            int savedCasevac = Mth.clamp(st.getInt("Casevac"), 0, 4);
            if (ret && savedCasevac <= 0) continue;
            long[] wpsArr = st.getLongArray("Wps");
            if (wpsArr.length == 0) continue;
            int maxWps = Math.min(128, wpsArr.length);
            for (int w = 0; w < maxWps; w++) s.waypoints.add(BlockPos.of(wpsArr[w]));
            s.waypointIndex = Mth.clamp(st.getInt("WpIdx"), 0, s.waypoints.size() - 1);
            s.seaLegEndIndex = st.contains("SeaLegEnd") ? Mth.clamp(st.getInt("SeaLegEnd"), -1, s.waypoints.size() - 1) : -1;
            s.returning = ret;
            s.backhaulCasualties = savedCasevac;
            s.airCoverRequested = st.getBoolean("AirCover");
            CompoundTag cg = st.getCompound("Cargo");
            for (String k : cg.getAllKeys()) {
                OrdnanceType ot = OrdnanceType.byId(k);
                if (ot != null) {
                    int val = Mth.clamp(cg.getInt(k), 0, ot.defaultDepotCap() * 2);
                    if (val > 0) s.cargo.put(ot, val);
                }
            }
            net.shipments.put(s.id, s);
        }
        return net;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> cls, String raw, E fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Enum.valueOf(cls, raw);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
