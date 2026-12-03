package com.codex.blacklight.military.logistics;

import com.codex.blacklight.city.CitySystem;
import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.CivicStadiumLayout;
import com.codex.blacklight.city.DualUseAirportLayout;
import com.codex.blacklight.city.EngineerBlueprintCatalog;
import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.city.HarborCondition;
import com.codex.blacklight.city.HarborLayout;
import com.codex.blacklight.city.MilitaryCampaignData;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.city.StrategicHubSystem;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.AirbaseCandidate;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.AirframeClass;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.BaseType;
import com.codex.blacklight.military.aircraft.WingOrdnanceLoadout;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Authoritative, chunk-safe Theater Ordnance & Airbase Network SavedData (R14 M1+M2 foundation,
 * extended by M3 overland/maritime supply & cook-off).
 *
 * Tracks every real military depot, airport, carrier flight deck, destroyer magazine, forward
 * helipad, and offscreen rearming aircraft without ever force-loading chunks.
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterOrdnanceLedger extends SavedData {
    private static final String DATA_NAME = "blacklight_theater_ordnance";
    private static final int MAX_NODES = 64;
    private static final int MAX_OFFSCREEN_SORTIES = 32;

    public static final String NODE_AIRPORT_MAIN = "futian_airport_main";
    public static final String NODE_HARBOR_AIRFIELD = "harbor_airfield";
    public static final String NODE_CVN78_CARRIER = "cvn78_carrier";
    public static final String NODE_DDG79_DESTROYER = "ddg79_destroyer";
    public static final String NODE_STADIUM_HQ = "stadium_hq_depot";
    public static final String NODE_FORTRESS_BASTION = "fortress_bastion_depot";

    /** Returns a clean localized player-facing name for any theater logistics node (never exposes raw snake_case IDs in alerts). */
    public static Component nodeDisplayName(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return Component.translatable("node.blacklight.unknown");
        }
        return switch (nodeId) {
            case NODE_AIRPORT_MAIN -> Component.translatable("node.blacklight.futian_airport_main");
            case NODE_HARBOR_AIRFIELD -> Component.translatable("node.blacklight.harbor_airfield");
            case NODE_CVN78_CARRIER -> Component.translatable("node.blacklight.cvn78_carrier");
            case NODE_DDG79_DESTROYER -> Component.translatable("node.blacklight.ddg79_destroyer");
            case NODE_STADIUM_HQ -> Component.translatable("node.blacklight.stadium_hq_depot");
            case NODE_FORTRESS_BASTION -> Component.translatable("node.blacklight.fortress_bastion_depot");
            default -> {
                if (nodeId.startsWith("eng_helipad_")) {
                    yield Component.translatable("node.blacklight.forward_helipad");
                }
                if (nodeId.startsWith("eng_depot_")) {
                    yield Component.translatable("node.blacklight.forward_depot");
                }
                yield Component.literal(nodeId);
            }
        };
    }

    public enum NodeKind {
        MAIN_AIRPORT,
        RELIEF_AIRFIELD,
        CARRIER_DECK,
        NAVAL_ESCORT,
        FORWARD_HELIPAD,
        ARMY_DEPOT,
        PORT_TERMINAL
    }

    public static final class LogisticsNode {
        public final String id;
        public NodeKind kind;
        public MilitaryFaction faction;
        public BlockPos pos;
        public boolean operational = true;
        public boolean destroyed;
        public int berthCapacity = 2;
        public int occupiedBerths;
        public int depotIntegrity = 100;
        public long lastStatusTick;
        public final EnumMap<OrdnanceType, Integer> stock = new EnumMap<>(OrdnanceType.class);

        public LogisticsNode(String id, NodeKind kind, MilitaryFaction faction, BlockPos pos) {
            this.id = id;
            this.kind = kind;
            this.faction = faction;
            this.pos = pos.immutable();
        }

        public int get(OrdnanceType type) {
            return stock.getOrDefault(type, 0);
        }

        public int totalOrdnance() {
            int sum = 0;
            for (int v : stock.values()) sum += Math.max(0, v);
            return sum;
        }

        public float totalCookoffEnergy() {
            float e = 0.0F;
            for (var entry : stock.entrySet()) {
                int c = Math.max(0, entry.getValue());
                if (c > 0) e += c * entry.getKey().cookoffWeight();
            }
            return e;
        }

        public boolean hasAirOrdnance() {
            return get(OrdnanceType.JDAM_BOMB) > 0
                    || get(OrdnanceType.AAM_MISSILE) > 0
                    || get(OrdnanceType.AGM_MISSILE) > 0
                    || get(OrdnanceType.GAU8_30MM) > 0
                    || hasHelicopterOrdnance();
        }

        public boolean hasHelicopterOrdnance() {
            return get(OrdnanceType.HELI_30MM) >= 30
                    || get(OrdnanceType.HELI_HELLFIRE) >= 1
                    || get(OrdnanceType.HELI_70MM) >= 8;
        }

        /** Active category-specific stock weight (excluding unspendable cross-category ballast). */
        public int primaryStockWeight() {
            return switch (kind) {
                case MAIN_AIRPORT, RELIEF_AIRFIELD, CARRIER_DECK ->
                        get(OrdnanceType.JDAM_BOMB) * 20 + get(OrdnanceType.AAM_MISSILE) * 15
                                + get(OrdnanceType.GAU8_30MM) * 6 + get(OrdnanceType.AGM_MISSILE) * 12
                                + get(OrdnanceType.HELI_30MM) / 2 + get(OrdnanceType.HELI_70MM) * 3
                                + get(OrdnanceType.HELI_HELLFIRE) * 20;
                case FORWARD_HELIPAD ->
                        get(OrdnanceType.HELI_30MM) + get(OrdnanceType.HELI_70MM) * 4
                                + get(OrdnanceType.HELI_HELLFIRE) * 25;
                case NAVAL_ESCORT -> get(OrdnanceType.NAVAL_127MM) * 4;
                default -> get(OrdnanceType.INFANTRY_AMMO) + get(OrdnanceType.MG_ROUND) / 4
                        + get(OrdnanceType.AUTOCANNON_ROUND) / 2 + get(OrdnanceType.VEHICLE_ROCKET) * 4
                        + get(OrdnanceType.TANK_HE) * 8 + get(OrdnanceType.TANK_AP) * 6
                        + get(OrdnanceType.ARTILLERY_HE) * 10;
            };
        }

        /** Nominal full-stock baseline for this node's primary mission role. */
        public int primaryNominalWeight() {
            return switch (kind) {
                case MAIN_AIRPORT, CARRIER_DECK -> 2200;
                case RELIEF_AIRFIELD -> 1100;
                case FORWARD_HELIPAD -> 520;
                case NAVAL_ESCORT -> 720;
                default -> (NODE_STADIUM_HQ.equals(id) || NODE_FORTRESS_BASTION.equals(id)) ? 2200 : 480;
            };
        }

        /** Normalized [0..1] readiness ratio for primary ordnance (bottlenecked by infantry ammo on major ground depots). */
        public double primaryStockRatio() {
            if (destroyed || !operational) return 0.0;
            double ratio = (double) primaryStockWeight() / Math.max(1, primaryNominalWeight());
            if (kind == NodeKind.ARMY_DEPOT) {
                int infNom = (NODE_STADIUM_HQ.equals(id) || NODE_FORTRESS_BASTION.equals(id)) ? 600 : 180;
                double infRatio = (double) get(OrdnanceType.INFANTRY_AMMO) / Math.max(1, infNom);
                ratio = Math.min(ratio, infRatio);
            }
            return Mth.clamp(ratio, 0.0, 1.0);
        }

        /** True when this operational hub is below 25% of its active category stock and must conserve munitions. */
        public boolean isConservingAmmo() {
            return operational && !destroyed && primaryStockRatio() < 0.25;
        }

        public int add(OrdnanceType type, int amount) {
            if (type == null || amount <= 0 || destroyed) return 0;
            int cur = stock.getOrDefault(type, 0);
            int cap = type.defaultDepotCap() * (kind == NodeKind.MAIN_AIRPORT || kind == NodeKind.CARRIER_DECK || kind == NodeKind.PORT_TERMINAL ? 3 : 2);
            int accepted = Math.min(amount, Math.max(0, cap - cur));
            if (accepted > 0) stock.put(type, cur + accepted);
            return accepted;
        }

        public int draw(OrdnanceType type, int requested) {
            if (type == null || requested <= 0 || !operational || destroyed) return 0;
            int cur = stock.getOrDefault(type, 0);
            int drawn = Math.min(cur, requested);
            if (drawn > 0) stock.put(type, cur - drawn);
            return drawn;
        }

        public BaseType toAirbaseType() {
            return switch (kind) {
                case MAIN_AIRPORT -> BaseType.MAIN_AIRPORT;
                case RELIEF_AIRFIELD -> BaseType.RELIEF_AIRFIELD;
                case CARRIER_DECK -> BaseType.CARRIER_DECK;
                case FORWARD_HELIPAD -> BaseType.FORWARD_HELIPAD;
                default -> null;
            };
        }
    }

    /** Tracks an aircraft that left loaded chunks to transit/rearm at an offscreen airbase or exfiltrate. */
    public static final class OffscreenAirRecord {
        public final UUID airframeId;
        public final AirframeClass airframeClass;
        public final MilitaryFaction faction;
        public final String targetBaseId;
        public final boolean exfiltrated;
        public final boolean fighter;
        public int remainingTicks;
        public int waitingTicks;
        public boolean rearmed;
        public CompoundTag airframeNbt;
        public CompoundTag pilotNbt;

        public OffscreenAirRecord(UUID airframeId, AirframeClass airframeClass, MilitaryFaction faction,
                                  String targetBaseId, boolean exfiltrated, boolean fighter, int remainingTicks) {
            this.airframeId = airframeId;
            this.airframeClass = airframeClass;
            this.faction = faction;
            this.targetBaseId = targetBaseId == null ? "" : targetBaseId;
            this.exfiltrated = exfiltrated;
            this.fighter = fighter;
            this.remainingTicks = Math.max(20, remainingTicks);
        }
    }

    private final Map<String, LogisticsNode> nodes = new LinkedHashMap<>();
    private final Map<UUID, OffscreenAirRecord> offscreenAir = new LinkedHashMap<>();
    private boolean initializedFutian;
    private int totalExfiltratedAircraft;
    private int totalRearmCycles;
    private transient long lastStrategicSyncTick = Long.MIN_VALUE;

    public TheaterOrdnanceLedger() {}

    public static TheaterOrdnanceLedger get(ServerLevel level) {
        TheaterOrdnanceLedger ledger = level.getDataStorage().computeIfAbsent(
                new Factory<>(TheaterOrdnanceLedger::new, TheaterOrdnanceLedger::load),
                DATA_NAME);
        if (!ledger.initializedFutian && level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level)) {
            ledger.seedFutianDefaultNetwork(level);
        }
        return ledger;
    }

    public static TheaterOrdnanceLedger getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(TheaterOrdnanceLedger::new, TheaterOrdnanceLedger::load),
                DATA_NAME);
    }

    public void seedFutianDefaultNetwork(ServerLevel level) {
        if (initializedFutian) return;
        initializedFutian = true;

        // 1) Dual-Use International Airport — primary land airbase & heavy ordnance hub
        LogisticsNode airport = registerOrGetNode(NODE_AIRPORT_MAIN, NodeKind.MAIN_AIRPORT,
                MilitaryFaction.MILITARY, DualUseAirportLayout.HUB_CENTER, 6);
        seedFullAirbaseStock(airport, 2);
        airport.add(OrdnanceType.ARTILLERY_HE, 64);
        airport.add(OrdnanceType.AA_FLAK, 320);
        airport.add(OrdnanceType.TANK_HE, 48);
        airport.add(OrdnanceType.TANK_AP, 32);
        airport.add(OrdnanceType.AUTOCANNON_ROUND, 360);
        airport.add(OrdnanceType.INFANTRY_AMMO, 600);

        // 2) Harbor Shore Airfield — secondary coastal strip + relief pads (exact LODESTONE pad Y=63)
        BlockPos shoreAir = HarborLayout.pad(false, 0);
        LogisticsNode harborAir = registerOrGetNode(NODE_HARBOR_AIRFIELD, NodeKind.RELIEF_AIRFIELD,
                MilitaryFaction.MILITARY, shoreAir, 4);
        seedFullAirbaseStock(harborAir, 1);

        // 3) USS Gerald R. Ford (CVN-78) Aircraft Carrier Flight Deck & Magazine (exact LODESTONE pad Y=83)
        BlockPos cvnPos = HarborLayout.pad(true, 0);
        LogisticsNode carrier = registerOrGetNode(NODE_CVN78_CARRIER, NodeKind.CARRIER_DECK,
                MilitaryFaction.MILITARY, cvnPos, 4);
        seedFullAirbaseStock(carrier, 2);
        carrier.add(OrdnanceType.HELI_30MM, 960);
        carrier.add(OrdnanceType.HELI_70MM, 168);
        carrier.add(OrdnanceType.HELI_HELLFIRE, 32);

        // 4) DDG-79 Destroyer Escort — 127mm Naval Gunfire Magazine
        BlockPos ddgPos = new BlockPos(537, 69, 1595);
        LogisticsNode ddg = registerOrGetNode(NODE_DDG79_DESTROYER, NodeKind.NAVAL_ESCORT,
                MilitaryFaction.MILITARY, ddgPos, 0);
        ddg.add(OrdnanceType.NAVAL_127MM, 180);
        ddg.add(OrdnanceType.AA_FLAK, 300);

        // 5) Civic Stadium HQ Logistics Depot
        LogisticsNode stadium = registerOrGetNode(NODE_STADIUM_HQ, NodeKind.ARMY_DEPOT,
                MilitaryFaction.MILITARY, CivicStadiumLayout.HUB_CENTER, 2);
        stadium.add(OrdnanceType.INFANTRY_AMMO, 900);
        stadium.add(OrdnanceType.MG_ROUND, 720);
        stadium.add(OrdnanceType.AUTOCANNON_ROUND, 420);
        stadium.add(OrdnanceType.VEHICLE_ROCKET, 32);
        stadium.add(OrdnanceType.TANK_HE, 48);
        stadium.add(OrdnanceType.TANK_AP, 32);
        stadium.add(OrdnanceType.ARTILLERY_HE, 72);
        stadium.add(OrdnanceType.AA_FLAK, 360);
        stadium.add(OrdnanceType.HELI_30MM, 480);
        stadium.add(OrdnanceType.HELI_70MM, 84);
        stadium.add(OrdnanceType.HELI_HELLFIRE, 16);

        // 6) South Fortress Bastion Fire Base
        LogisticsNode fortress = registerOrGetNode(NODE_FORTRESS_BASTION, NodeKind.ARMY_DEPOT,
                MilitaryFaction.BLACKWATCH, FortressBastionLayout.HUB_CENTER, 2);
        fortress.add(OrdnanceType.INFANTRY_AMMO, 720);
        fortress.add(OrdnanceType.AUTOCANNON_ROUND, 360);
        fortress.add(OrdnanceType.TANK_HE, 54);
        fortress.add(OrdnanceType.TANK_AP, 36);
        fortress.add(OrdnanceType.ARTILLERY_HE, 96);
        fortress.add(OrdnanceType.AA_FLAK, 420);
        fortress.add(OrdnanceType.HELI_30MM, 480);
        fortress.add(OrdnanceType.HELI_HELLFIRE, 16);

        setDirty();
    }

    private static void seedFullAirbaseStock(LogisticsNode node, int mult) {
        node.add(OrdnanceType.JDAM_BOMB, 12 * mult);
        node.add(OrdnanceType.AAM_MISSILE, 12 * mult);
        node.add(OrdnanceType.GAU8_30MM, 36 * mult);
        node.add(OrdnanceType.AGM_MISSILE, 16 * mult);
        node.add(OrdnanceType.HELI_70MM, 84 * mult);
        node.add(OrdnanceType.HELI_30MM, 480 * mult);
        node.add(OrdnanceType.HELI_HELLFIRE, 16 * mult);
    }

    public LogisticsNode registerOrGetNode(String id, NodeKind kind, MilitaryFaction faction, BlockPos pos, int berths) {
        LogisticsNode existing = nodes.get(id);
        if (existing != null) return existing;
        if (nodes.size() >= MAX_NODES) return null;
        LogisticsNode created = new LogisticsNode(id, kind, faction, pos);
        created.berthCapacity = Math.max(0, berths);
        nodes.put(id, created);
        setDirty();
        return created;
    }

    public LogisticsNode node(String id) {
        return id == null ? null : nodes.get(id);
    }

    public Map<String, LogisticsNode> allNodes() {
        return Map.copyOf(nodes);
    }

    public boolean hasNodes() {
        return !nodes.isEmpty();
    }

    public int drawFromNode(String nodeId, OrdnanceType type, int amount) {
        LogisticsNode n = nodes.get(nodeId);
        if (n == null || type == null || amount <= 0) return 0;
        int got = n.draw(type, amount);
        if (got > 0) setDirty();
        return got;
    }

    public int refundToNode(String nodeId, OrdnanceType type, int amount) {
        LogisticsNode n = nodes.get(nodeId);
        if (n == null || type == null || amount <= 0 || n.destroyed) return 0;
        int added = n.add(type, amount);
        if (added > 0) setDirty();
        return added;
    }

    public int totalExfiltratedAircraft() { return totalExfiltratedAircraft; }
    public int totalRearmCycles() { return totalRearmCycles; }
    public int offscreenAirCount() { return offscreenAir.size(); }

    /** Updates operational state of strategic nodes from StrategicHubSystem, HarborCondition & Engineer sites. */
    public void syncStrategicStates(ServerLevel level) {
        long now = level.getGameTime();
        lastStrategicSyncTick = now;
        boolean dirty = false;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (futian) {
            var hubs = StrategicHubSystem.get(level);
            LogisticsNode airport = nodes.get(NODE_AIRPORT_MAIN);
            if (airport != null) {
                boolean ok = !airport.destroyed && hubs.state(StrategicHubSystem.Hub.AIRPORT) != StrategicHubSystem.ControlState.INFECTED;
                if (airport.operational != ok) {
                    airport.operational = ok;
                    airport.lastStatusTick = now;
                    dirty = true;
                }
            }
            LogisticsNode stadium = nodes.get(NODE_STADIUM_HQ);
            if (stadium != null) {
                boolean ok = !stadium.destroyed && hubs.state(StrategicHubSystem.Hub.STADIUM) != StrategicHubSystem.ControlState.INFECTED;
                if (stadium.operational != ok) {
                    stadium.operational = ok;
                    stadium.lastStatusTick = now;
                    dirty = true;
                }
            }
            LogisticsNode fortress = nodes.get(NODE_FORTRESS_BASTION);
            if (fortress != null) {
                boolean ok = !fortress.destroyed && hubs.state(StrategicHubSystem.Hub.FORTRESS) != StrategicHubSystem.ControlState.INFECTED;
                if (fortress.operational != ok) {
                    fortress.operational = ok;
                    fortress.lastStatusTick = now;
                    dirty = true;
                }
            }

            // Harbor CVN-78 Carrier & DDG-79 Destroyer status from HarborCondition
            boolean carrierLost = HarborCondition.isShipLost(level, false);
            LogisticsNode cvn = nodes.get(NODE_CVN78_CARRIER);
            if (cvn != null) {
                if (carrierLost && !cvn.destroyed) {
                    cvn.destroyed = true;
                    cvn.operational = false;
                    cvn.lastStatusTick = now;
                    dirty = true;
                } else {
                    boolean ok = !cvn.destroyed && !carrierLost;
                    if (cvn.operational != ok) {
                        cvn.operational = ok;
                        cvn.lastStatusTick = now;
                        dirty = true;
                    }
                }
            }
            boolean ddgLost = HarborCondition.isShipLost(level, true);
            LogisticsNode ddg = nodes.get(NODE_DDG79_DESTROYER);
            if (ddg != null) {
                if (ddgLost && !ddg.destroyed) {
                    ddg.destroyed = true;
                    ddg.operational = false;
                    ddg.lastStatusTick = now;
                    dirty = true;
                } else {
                    boolean ok = !ddg.destroyed && !ddgLost;
                    if (ddg.operational != ok) {
                        ddg.operational = ok;
                        ddg.lastStatusTick = now;
                        dirty = true;
                    }
                }
            }

            var campaign = MilitaryCampaignData.get(level);
            LogisticsNode harborAir = nodes.get(NODE_HARBOR_AIRFIELD);
            if (harborAir != null) {
                boolean ok = !harborAir.destroyed && !campaign.occupied(harborAir.pos);
                if (harborAir.operational != ok) {
                    harborAir.operational = ok;
                    harborAir.lastStatusTick = now;
                    dirty = true;
                }
            }
        }

        // Sync completed Engineer Helipads & Military Barracks into the logistics network & prune removed sites
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            java.util.Set<String> liveEngIds = new java.util.HashSet<>();
            for (var site : mcs.allSites()) {
                if (site.percentComplete() < 80) continue;
                boolean loaded = level.isPositionEntityTicking(site.origin);
                if (site.kind == EngineerBlueprintCatalog.BlueprintKind.HELIPAD) {
                    String id = "eng_helipad_" + site.origin.getX() + "_" + site.origin.getZ();
                    liveEngIds.add(id);
                    LogisticsNode pad = registerOrGetNode(id, NodeKind.FORWARD_HELIPAD,
                            MilitaryFaction.MILITARY, site.center(), 2);
                    if (pad != null && pad.totalOrdnance() == 0 && pad.lastStatusTick == 0L) {
                        pad.add(OrdnanceType.HELI_30MM, 480);
                        pad.add(OrdnanceType.HELI_70MM, 84);
                        pad.add(OrdnanceType.HELI_HELLFIRE, 12);
                        pad.lastStatusTick = now;
                        dirty = true;
                    }
                    // Never mark an unloaded operational helipad LOST just because the player walked away!
                    if (pad != null && loaded) {
                        boolean ok = !pad.destroyed && (!site.isComplete() || mcs.isSiteOperational(level, site));
                        if (pad.operational != ok) {
                            pad.operational = ok;
                            pad.lastStatusTick = now;
                            dirty = true;
                        }
                    }
                } else if (site.kind == EngineerBlueprintCatalog.BlueprintKind.MILITARY_BARRACKS
                        || site.kind == EngineerBlueprintCatalog.BlueprintKind.BLACKWATCH_OUTPOST) {
                    String id = "eng_depot_" + site.origin.getX() + "_" + site.origin.getZ();
                    liveEngIds.add(id);
                    MilitaryFaction f = site.kind == EngineerBlueprintCatalog.BlueprintKind.BLACKWATCH_OUTPOST
                            ? MilitaryFaction.BLACKWATCH : MilitaryFaction.MILITARY;
                    LogisticsNode dep = registerOrGetNode(id, NodeKind.ARMY_DEPOT, f, site.center(), 0);
                    if (dep != null && dep.totalOrdnance() == 0 && dep.lastStatusTick == 0L) {
                        dep.add(OrdnanceType.INFANTRY_AMMO, 300);
                        dep.add(OrdnanceType.AUTOCANNON_ROUND, 180);
                        dep.add(OrdnanceType.TANK_HE, 24);
                        dep.add(OrdnanceType.ARTILLERY_HE, 24);
                        dep.add(OrdnanceType.AA_FLAK, 120);
                        dep.lastStatusTick = now;
                        dirty = true;
                    }
                    if (dep != null && loaded) {
                        boolean ok = !dep.destroyed && (!site.isComplete() || mcs.isSiteOperational(level, site));
                        if (dep.operational != ok) {
                            dep.operational = ok;
                            dep.lastStatusTick = now;
                            dirty = true;
                        }
                    }
                }
            }
            Iterator<Map.Entry<String, LogisticsNode>> pruneIt = nodes.entrySet().iterator();
            while (pruneIt.hasNext()) {
                String nid = pruneIt.next().getKey();
                if ((nid.startsWith("eng_helipad_") || nid.startsWith("eng_depot_")) && !liveEngIds.contains(nid)) {
                    pruneIt.remove();
                    dirty = true;
                }
            }
        }
        // Refresh live occupiedBerths counts for loaded airbases (using node-accurate apron radii) & decay stale unloaded counts
        for (LogisticsNode n : nodes.values()) {
            if (n.berthCapacity <= 0) continue;
            if (!level.isPositionEntityTicking(n.pos)) {
                int offscreenAtNode = 0;
                for (OffscreenAirRecord rec : offscreenAir.values()) {
                    if (n.id.equals(rec.targetBaseId) && rec.airframeNbt != null) offscreenAtNode++;
                }
                int maxStale = Math.max(offscreenAtNode, Math.min(n.occupiedBerths, Math.max(0, n.berthCapacity - 1)));
                if (n.occupiedBerths > maxStale) {
                    n.occupiedBerths = maxStale;
                    dirty = true;
                }
                continue;
            }
            double radius = switch (n.kind) {
                case MAIN_AIRPORT, RELIEF_AIRFIELD -> 144.0;
                case CARRIER_DECK -> 84.0;
                default -> 34.0;
            };
            net.minecraft.world.phys.AABB padArea = new net.minecraft.world.phys.AABB(n.pos).inflate(radius, 20.0, radius);
            int parkedWings = level.getEntitiesOfClass(
                    com.codex.blacklight.military.aircraft.WingAircraft.class, padArea,
                    w -> w.isAlive() && (w.leg() == com.codex.blacklight.military.aircraft.WingAircraft.Leg.BERTH
                            || w.leg() == com.codex.blacklight.military.aircraft.WingAircraft.Leg.REARMING)).size();
            int parkedHelis = level.getEntitiesOfClass(
                    com.codex.blacklight.entity.BlackwatchHelicopter.class, padArea,
                    h -> h.isAlive() && h.health() > 0
                            && (h.phase() == com.codex.blacklight.entity.BlackwatchHelicopter.Phase.IDLE
                                    || h.phase() == com.codex.blacklight.entity.BlackwatchHelicopter.Phase.REARM)).size();
            int occ = Math.min(n.berthCapacity, parkedWings + parkedHelis);
            if (n.occupiedBerths != occ) {
                n.occupiedBerths = occ;
                dirty = true;
            }
        }
        if (dirty) setDirty();
    }

    /** Builds airbase candidates for AirDiversionPolicy around an airborne aircraft. */
    public List<AirbaseCandidate> airbaseCandidates(Vec3 fromPos, String excludeBaseId) {
        List<AirbaseCandidate> out = new ArrayList<>();
        for (LogisticsNode n : nodes.values()) {
            if (excludeBaseId != null && excludeBaseId.equals(n.id)) continue;
            BaseType bt = n.toAirbaseType();
            if (bt == null && (NODE_STADIUM_HQ.equals(n.id) || NODE_FORTRESS_BASTION.equals(n.id))
                    && n.operational && !n.destroyed) {
                // Only major open-field strategic hubs (Stadium/Fortress) qualify as emergency landing strips, never small 15x13 engineer buildings!
                bt = BaseType.EMERGENCY_STRIP;
            }
            if (bt == null) continue;
            double d2 = fromPos.distanceToSqr(n.pos.getX() + 0.5, n.pos.getY() + 1.0, n.pos.getZ() + 0.5);
            boolean free = n.berthCapacity > 0 && n.occupiedBerths < n.berthCapacity;
            out.add(new AirbaseCandidate(n.id, bt, n.operational && !n.destroyed, free,
                    n.hasAirOrdnance(), d2, n.pos.getX(), n.pos.getY(), n.pos.getZ()));
        }
        return out;
    }

    /** Rearms a fixed-wing loadout honestly from a logistics node's actual ordnance stock. */
    public int rearmWingFromNode(String nodeId, WingOrdnanceLoadout loadout) {
        LogisticsNode n = node(nodeId);
        if (n == null || !n.operational || n.destroyed || loadout == null) return 0;
        int totalLoaded = 0;
        for (var def : loadout.deficits().entrySet()) {
            int drawn = n.draw(def.getKey(), def.getValue());
            if (drawn > 0) {
                int accepted = loadout.addOrdnance(def.getKey(), drawn);
                if (accepted < drawn) n.add(def.getKey(), drawn - accepted);
                totalLoaded += accepted;
            }
        }
        if (totalLoaded > 0) {
            totalRearmCycles++;
            setDirty();
        }
        return totalLoaded;
    }

    /** Rearms a BlackwatchHelicopter honestly from a logistics node's actual stock. */
    public int rearmHelicopterFromNode(String nodeId, int cannonNeed, int hellfireNeed, int rapidNeed,
                                       int[] outGranted) {
        LogisticsNode n = node(nodeId);
        if (n == null || !n.operational || n.destroyed) return 0;
        int c = cannonNeed > 0 ? n.draw(OrdnanceType.HELI_30MM, cannonNeed) : 0;
        int h = hellfireNeed > 0 ? n.draw(OrdnanceType.HELI_HELLFIRE, hellfireNeed) : 0;
        int r = rapidNeed > 0 ? n.draw(OrdnanceType.HELI_70MM, rapidNeed) : 0;
        if (outGranted != null && outGranted.length >= 3) {
            outGranted[0] = c;
            outGranted[1] = h;
            outGranted[2] = r;
        }
        int total = c + h + r;
        if (total > 0) {
            totalRearmCycles++;
            setDirty();
        }
        return total;
    }

    /** Draws ordnance from the nearest stocked operational node within maxRadius and returns its node ID for honest refunding. */
    public int drawNearestInRadius(BlockPos near, double maxRadius, MilitaryFaction preferredFaction,
                                   OrdnanceType type, int amount, String[] outNodeId) {
        if (type == null || amount <= 0 || near == null || maxRadius <= 0.0) return 0;
        double maxR2 = maxRadius * maxRadius;
        List<LogisticsNode> sorted = new ArrayList<>(nodes.values());
        sorted.sort((a, b) -> {
            int fa = (preferredFaction != null && a.faction == preferredFaction) ? 0 : 1;
            int fb = (preferredFaction != null && b.faction == preferredFaction) ? 0 : 1;
            if (fa != fb) return Integer.compare(fa, fb);
            return Double.compare(a.pos.distSqr(near), b.pos.distSqr(near));
        });
        for (LogisticsNode n : sorted) {
            if (!n.operational || n.destroyed || n.pos.distSqr(near) > maxR2) continue;
            int got = n.draw(type, amount);
            if (got > 0) {
                if (outNodeId != null && outNodeId.length > 0) outNodeId[0] = n.id;
                setDirty();
                return got;
            }
        }
        return 0;
    }

    /** Draws ordnance from the nearest operational node matching faction (or any operational node as allied fallback). */
    public int drawNearest(BlockPos near, MilitaryFaction preferredFaction, OrdnanceType type, int amount) {
        return drawNearestWithOrigin(near, preferredFaction, type, amount, null);
    }

    /** Draws ordnance from the nearest stocked operational node and outputs the primary firing node's position. */
    public int drawNearestWithOrigin(BlockPos near, MilitaryFaction preferredFaction, OrdnanceType type,
                                     int amount, BlockPos[] outOrigin) {
        if (type == null || amount <= 0) return 0;
        int remaining = amount;
        List<LogisticsNode> sorted = new ArrayList<>(nodes.values());
        sorted.sort((a, b) -> {
            int fa = (preferredFaction != null && a.faction == preferredFaction) ? 0 : 1;
            int fb = (preferredFaction != null && b.faction == preferredFaction) ? 0 : 1;
            if (fa != fb) return Integer.compare(fa, fb);
            if (near == null) return a.id.compareTo(b.id);
            return Double.compare(a.pos.distSqr(near), b.pos.distSqr(near));
        });
        for (LogisticsNode n : sorted) {
            if (!n.operational || n.destroyed) continue;
            int got = n.draw(type, remaining);
            if (got > 0) {
                if (outOrigin != null && outOrigin.length > 0 && outOrigin[0] == null) {
                    outOrigin[0] = n.pos;
                }
                remaining -= got;
                if (remaining <= 0) break;
            }
        }
        int drawn = amount - remaining;
        if (drawn > 0) setDirty();
        return drawn;
    }

    /** Finds the closest operational airbase suitable for dispatching a UCAV with actual AGM/70mm ordnance. */
    public LogisticsNode findDispatchAirbaseForUav(BlockPos target, boolean requireUavAmmo) {
        LogisticsNode best = null;
        double bestSq = Double.MAX_VALUE;
        for (LogisticsNode n : nodes.values()) {
            BaseType bt = n.toAirbaseType();
            if (bt == null || !n.operational || n.destroyed) continue;
            if (!AirDiversionPolicy.compatible(AirframeClass.STRIKE_UCAV, bt)) continue;
            if (requireUavAmmo && n.get(OrdnanceType.AGM_MISSILE) <= 0 && n.get(OrdnanceType.HELI_70MM) <= 0) continue;
            double d2 = target == null ? 0.0 : n.pos.distSqr(target);
            if (d2 < bestSq) {
                bestSq = d2;
                best = n;
            }
        }
        return best;
    }

    /** Draws air-support ordnance (GAU-8 / JDAM / AGM) from the closest operational fixed-wing airbase or carrier. */
    public LogisticsNode drawAirSupportOrdnance(BlockPos near, OrdnanceType type, int amount) {
        if (type == null || amount <= 0) return null;
        LogisticsNode best = null;
        double bestSq = Double.MAX_VALUE;
        for (LogisticsNode n : nodes.values()) {
            BaseType bt = n.toAirbaseType();
            if (bt == null || bt == BaseType.FORWARD_HELIPAD || !n.operational || n.destroyed) continue;
            if (n.get(type) < amount) continue;
            double d2 = near == null ? 0.0 : n.pos.distSqr(near);
            if (d2 < bestSq) {
                bestSq = d2;
                best = n;
            }
        }
        if (best != null && best.draw(type, amount) == amount) {
            setDirty();
            return best;
        }
        return null;
    }

    /** Draws 127mm naval gunfire shells strictly from an operational DDG-79 destroyer magazine. */
    public int drawNavalGunfire(ServerLevel level, int shells) {
        if (shells <= 0) return 0;
        syncStrategicStates(level);
        LogisticsNode ddg = nodes.get(NODE_DDG79_DESTROYER);
        if (ddg == null) {
            // Non-Futian test world fallback: only allow if a naval node exists or auto-create in lab
            return 0;
        }
        if (!ddg.operational || ddg.destroyed) return 0;
        int drawn = ddg.draw(OrdnanceType.NAVAL_127MM, shells);
        if (drawn > 0) setDirty();
        return drawn;
    }

    /** Draws up to {@code maxAmount} of an ordnance type from the nearest operational depot within {@code maxDist} blocks. */
    public int drawNearestOrdnance(BlockPos near, MilitaryFaction preferredFaction, OrdnanceType type, int maxAmount, double maxDist) {
        if (near == null || type == null || maxAmount <= 0 || maxDist <= 0.0) return 0;
        double maxSq = maxDist * maxDist;
        LogisticsNode best = null;
        double bestScore = Double.MAX_VALUE;
        for (LogisticsNode n : nodes.values()) {
            if (!n.operational || n.destroyed || n.get(type) <= 0) continue;
            double d2 = n.pos.distSqr(near);
            if (d2 > maxSq) continue;
            double score = d2 + (preferredFaction != null && n.faction != preferredFaction ? 1600.0 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = n;
            }
        }
        if (best == null) return 0;
        int drawn = best.draw(type, maxAmount);
        if (drawn > 0) setDirty();
        return drawn;
    }

    /** Finds the closest operational airbase suitable for dispatching a helicopter (including Stadium/Fortress heli pads). */
    public LogisticsNode findDispatchAirbase(BlockPos target, AirframeClass airframe, boolean requireAmmo) {
        LogisticsNode best = null;
        double bestSq = Double.MAX_VALUE;
        for (LogisticsNode n : nodes.values()) {
            if (!n.operational || n.destroyed) continue;
            BaseType bt = n.toAirbaseType();
            if (bt == null && airframe == AirframeClass.HELICOPTER
                    && n.kind == NodeKind.ARMY_DEPOT && n.berthCapacity > 0) {
                bt = BaseType.FORWARD_HELIPAD;
            }
            if (bt == null) continue;
            if (!AirDiversionPolicy.compatible(airframe, bt)) continue;
            if (requireAmmo) {
                boolean stocked = switch (airframe) {
                    case HELICOPTER -> n.hasHelicopterOrdnance();
                    case STRIKE_UCAV -> n.get(OrdnanceType.AGM_MISSILE) > 0 || n.get(OrdnanceType.HELI_70MM) > 0;
                    default -> n.hasAirOrdnance();
                };
                if (!stocked) continue;
            }
            double d2 = target == null ? 0.0 : n.pos.distSqr(target);
            if (d2 < bestSq) {
                bestSq = d2;
                best = n;
            }
        }
        return best;
    }

    /** Registers an airborne aircraft that transited out of loaded chunks or exfiltrated off-map. */
    public void recordOffscreenAir(UUID id, AirframeClass cls, MilitaryFaction faction,
                                   String targetBaseId, boolean exfiltrated, int transitTicks) {
        recordOffscreenAir(id, cls, faction, targetBaseId, exfiltrated, cls == AirframeClass.FIXED_WING_CARRIER,
                transitTicks, null, null);
    }

    /** Registers an offscreen transiting aircraft with optional full NBT snapshot so campaign airframes rehydrate losslessly. */
    public void recordOffscreenAir(UUID id, AirframeClass cls, MilitaryFaction faction,
                                   String targetBaseId, boolean exfiltrated, boolean fighter, int transitTicks,
                                   CompoundTag airframeNbt, CompoundTag pilotNbt) {
        if (id == null) return;
        if (exfiltrated) {
            totalExfiltratedAircraft++;
            setDirty();
            return;
        }
        if (offscreenAir.size() >= MAX_OFFSCREEN_SORTIES && !offscreenAir.containsKey(id)) return;
        OffscreenAirRecord rec = new OffscreenAirRecord(id, cls, faction, targetBaseId, false, fighter, transitTicks);
        rec.airframeNbt = airframeNbt == null ? null : airframeNbt.copy();
        rec.pilotNbt = pilotNbt == null ? null : pilotNbt.copy();
        offscreenAir.put(id, rec);
        setDirty();
    }

    public boolean markNodeDestroyed(String nodeId, long now) {
        LogisticsNode n = nodes.get(nodeId);
        if (n == null || n.destroyed) return false;
        n.destroyed = true;
        n.operational = false;
        n.depotIntegrity = 0;
        n.stock.clear();
        n.lastStatusTick = now;
        setDirty();
        return true;
    }

    public boolean setNodeOperational(String nodeId, boolean operational, long now) {
        LogisticsNode n = nodes.get(nodeId);
        if (n == null) return false;
        n.operational = operational;
        if (operational) {
            n.destroyed = false;
            if (n.depotIntegrity <= 0) n.depotIntegrity = 100;
        }
        n.lastStatusTick = now;
        setDirty();
        return true;
    }

    /** Restocks all operational nodes by a theater resupply increment (used by M3 convoys & admin tests). */
    public int resupplyNode(String nodeId, OrdnanceType type, int amount) {
        LogisticsNode n = nodes.get(nodeId);
        if (n == null || !n.operational || n.destroyed) return 0;
        int added = n.add(type, amount);
        if (added > 0) setDirty();
        return added;
    }

    public int totalStock(OrdnanceType type) {
        int sum = 0;
        for (LogisticsNode n : nodes.values()) {
            if (!n.destroyed) sum += n.get(type);
        }
        return sum;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 40L != 9L || level.players().isEmpty()) return;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        TheaterOrdnanceLedger ledger = futian ? get(level) : getIfPresent(level);
        if (ledger == null) return;
        ledger.syncStrategicStates(level);
        ledger.tickOffscreenAir(level);
    }

    private void tickOffscreenAir(ServerLevel level) {
        if (offscreenAir.isEmpty()) return;
        boolean changed = false;
        Iterator<Map.Entry<UUID, OffscreenAirRecord>> it = offscreenAir.entrySet().iterator();
        while (it.hasNext()) {
            OffscreenAirRecord rec = it.next().getValue();
            if (rec.remainingTicks > 0) {
                rec.remainingTicks -= 40;
                changed = true;
            }
            if (rec.remainingTicks <= 0) {
                LogisticsNode base = nodes.get(rec.targetBaseId);
                if (base != null && base.operational && !base.destroyed) {
                    if (!rec.rearmed) {
                        if (rec.airframeClass == AirframeClass.HELICOPTER) {
                            // Only draw rearm stock for persistent serialized airframes; stand-down support craft do not vaporize depot stock!
                            if (rec.airframeNbt != null) {
                                int[] got = new int[3];
                                rearmHelicopterFromNode(base.id, 120, 4, 28, got);
                                if (got[0] > 0 || got[1] > 0 || got[2] > 0) rec.rearmed = true;
                            } else {
                                rec.rearmed = true;
                            }
                        } else if (rec.airframeClass == AirframeClass.STRIKE_UCAV) {
                            if (rec.airframeNbt != null) {
                                int got = drawFromNode(base.id, OrdnanceType.AGM_MISSILE, 4);
                                if (got == 0) got = drawFromNode(base.id, OrdnanceType.HELI_70MM, 4);
                                if (got > 0) {
                                    totalRearmCycles++;
                                    rec.rearmed = true;
                                }
                            } else {
                                rec.rearmed = true;
                            }
                        } else if (rec.airframeClass == AirframeClass.FIXED_WING_CARRIER
                                || rec.airframeClass == AirframeClass.FIXED_WING_LAND) {
                            WingOrdnanceLoadout loadout = new WingOrdnanceLoadout(rec.fighter);
                            if (rec.airframeNbt != null && rec.airframeNbt.contains("WingOrdnance", 11)) {
                                loadout.fromIntArray(rec.airframeNbt.getIntArray("WingOrdnance"));
                            }
                            if (!loadout.isFull()) {
                                rearmWingFromNode(base.id, loadout);
                                if (rec.airframeNbt != null) {
                                    rec.airframeNbt.putIntArray("WingOrdnance", loadout.toIntArray());
                                }
                            }
                            // Only latch rearmed when aircraft actually attained sortie-ready ordnance (retry after future resupply if base was dry!)
                            if (loadout.readyForSortie()) {
                                rec.rearmed = true;
                            }
                        } else {
                            rec.rearmed = true;
                        }
                        changed = true;
                    }
                    // If this was a unique serialized campaign aircraft, wait until its exact spawn pad loads (with 15-min anti-strand release)
                    if (rec.airframeNbt != null) {
                        BlockPos spawnPad = resolveOffscreenSpawnPad(base, rec);
                        if (level.isPositionEntityTicking(spawnPad)) {
                            if (rehydrateOffscreenWing(level, base, rec, spawnPad)) {
                                it.remove();
                                changed = true;
                            }
                        } else {
                            rec.waitingTicks += 40;
                            if (rec.waitingTicks >= 18000) {
                                // Prevent permanent 32-slot stranding over 2-3h downtown play when airbase chunk stays unloaded
                                totalExfiltratedAircraft++;
                                it.remove();
                                changed = true;
                            }
                        }
                        continue;
                    }
                } else {
                    totalExfiltratedAircraft++;
                }
                it.remove();
                changed = true;
            }
        }
        if (changed) setDirty();
    }

    private static BlockPos resolveOffscreenSpawnPad(LogisticsNode base, OffscreenAirRecord rec) {
        if (rec.airframeNbt == null) return base.pos;
        boolean diverted = !rec.airframeNbt.getString("WingDivertNode").isEmpty();
        if (!diverted && rec.airframeNbt.contains("WingBerth")) {
            return BlockPos.of(rec.airframeNbt.getLong("WingBerth"));
        }
        // Offset diverted jets cleanly across apron slots so multiple airframes never stack on the same block!
        int slot = Math.floorMod(rec.airframeId.hashCode(), 4);
        int dx = (slot == 0 || slot == 2) ? -8 : 8;
        int dz = (slot < 2) ? -6 : 6;
        return base.pos.offset(dx, 0, dz);
    }

    private static boolean rehydrateOffscreenWing(ServerLevel level, LogisticsNode base, OffscreenAirRecord rec, BlockPos spawnPad) {
        if (rec.airframeNbt == null || level.getEntity(rec.airframeId) != null) return true;
        CompoundTag tag = rec.airframeNbt.copy();
        tag.putString("WingLeg", "BERTH");
        tag.remove("WingGoal");
        boolean diverted = !tag.getString("WingDivertNode").isEmpty();
        double spawnY;
        if (diverted || !tag.contains("WingBerth")) {
            tag.putLong("WingBerth", spawnPad.asLong());
            tag.putBoolean("WingDeck", base.kind == NodeKind.CARRIER_DECK);
            tag.remove("WingHull");
            tag.remove("WingSlot");
            tag.remove("WingAlternate");
            // Ground-level apron pad: stand flush on pavement if spawnPad is air above solid block, else +1 above lodestone pad!
            spawnY = level.getBlockState(spawnPad).isAir() ? spawnPad.getY() : spawnPad.getY() + 1.0;
        } else {
            spawnY = spawnPad.getY() + 1.0;
        }
        net.minecraft.world.entity.Entity restored = net.minecraft.world.entity.EntityType.loadEntityRecursive(
                tag, level, e -> {
                    e.setPos(spawnPad.getX() + 0.5, spawnY, spawnPad.getZ() + 0.5);
                    return e;
                });
        if (restored != null) {
            level.addFreshEntityWithPassengers(restored);
            return !restored.isRemoved();
        }
        return false;
    }

    /** Formats a live theater logistics report for `/blacklightcity logistics ...`. */
    public static int reportToPlayer(ServerPlayer player, String sub) {
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        TheaterOrdnanceLedger ledger = futian ? get(level) : getIfPresent(level);
        if (ledger == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        long now = level.getGameTime();
        if (ledger.lastStrategicSyncTick == Long.MIN_VALUE || now < ledger.lastStrategicSyncTick || now - ledger.lastStrategicSyncTick >= 40L) {
            ledger.syncStrategicStates(level);
        }
        String mode = sub == null ? "status" : sub.toLowerCase(java.util.Locale.ROOT);
        if ("ammo".equals(mode)) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.ammo_header"));
            net.minecraft.network.chat.MutableComponent row = Component.literal("  ");
            int inRow = 0;
            for (OrdnanceType t : OrdnanceType.values()) {
                int total = ledger.totalStock(t);
                if (inRow > 0) row.append(Component.literal(" | "));
                row.append(Component.translatable("item.blacklight." + t.itemId()))
                        .append(Component.literal("=" + total));
                if (++inRow >= 3) {
                    player.sendSystemMessage(row);
                    row = Component.literal("  ");
                    inRow = 0;
                }
            }
            if (inRow > 0) player.sendSystemMessage(row);
            return 1;
        }
        if ("bases".equals(mode) || "air".equals(mode)) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.bases_header",
                    ledger.nodes.size(), ledger.totalRearmCycles, ledger.totalExfiltratedAircraft));
            for (LogisticsNode n : ledger.nodes.values()) {
                Component st = n.destroyed
                        ? Component.translatable("message.blacklight.logistics.node_state_destroyed")
                        : (n.operational
                                ? Component.translatable("message.blacklight.logistics.node_state_op")
                                : Component.translatable("message.blacklight.logistics.node_state_lost"));
                int pct = (int) Math.round(n.primaryStockRatio() * 100.0);
                player.sendSystemMessage(Component.translatable("message.blacklight.logistics.base_row",
                        st, nodeDisplayName(n.id), pct, n.depotIntegrity, n.totalOrdnance(),
                        n.get(OrdnanceType.JDAM_BOMB), n.get(OrdnanceType.HELI_HELLFIRE),
                        n.get(OrdnanceType.ARTILLERY_HE), n.get(OrdnanceType.NAVAL_127MM)));
            }
            if ("air".equals(mode) && !ledger.offscreenAir.isEmpty()) {
                player.sendSystemMessage(Component.translatable("message.blacklight.logistics.air_offscreen_summary",
                        ledger.offscreenAir.size()));
            }
            return ledger.nodes.size();
        }
        int opNodes = (int) ledger.nodes.values().stream().filter(n -> n.operational && !n.destroyed).count();
        int totalOrd = ledger.nodes.values().stream().filter(n -> !n.destroyed).mapToInt(LogisticsNode::totalOrdnance).sum();
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.status",
                opNodes, ledger.nodes.size(), totalOrd, ledger.totalRearmCycles,
                ledger.offscreenAir.size(), ledger.totalExfiltratedAircraft));
        return 1;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("InitializedFutian", initializedFutian);
        tag.putInt("ExfiltratedAir", totalExfiltratedAircraft);
        tag.putInt("RearmCycles", totalRearmCycles);
        ListTag nodeList = new ListTag();
        for (LogisticsNode n : nodes.values()) {
            CompoundTag nt = new CompoundTag();
            nt.putString("Id", n.id);
            nt.putString("Kind", n.kind.name());
            nt.putString("Faction", n.faction.name());
            nt.putLong("Pos", n.pos.asLong());
            nt.putBoolean("Op", n.operational);
            nt.putBoolean("Destroyed", n.destroyed);
            nt.putInt("Berths", n.berthCapacity);
            nt.putInt("Occupied", n.occupiedBerths);
            nt.putInt("Integrity", n.depotIntegrity);
            nt.putLong("LastTick", n.lastStatusTick);
            CompoundTag st = new CompoundTag();
            for (var e : n.stock.entrySet()) {
                if (e.getValue() > 0) st.putInt(e.getKey().name(), e.getValue());
            }
            nt.put("Stock", st);
            nodeList.add(nt);
        }
        tag.put("Nodes", nodeList);

        ListTag offList = new ListTag();
        for (OffscreenAirRecord r : offscreenAir.values()) {
            CompoundTag rt = new CompoundTag();
            rt.putUUID("Id", r.airframeId);
            rt.putString("Class", r.airframeClass.name());
            rt.putString("Faction", r.faction.name());
            rt.putString("Base", r.targetBaseId);
            rt.putBoolean("Exfil", r.exfiltrated);
            rt.putBoolean("Fighter", r.fighter);
            rt.putBoolean("Rearmed", r.rearmed);
            rt.putInt("Ticks", r.remainingTicks);
            if (r.airframeNbt != null) rt.put("AirframeNbt", r.airframeNbt.copy());
            if (r.pilotNbt != null) rt.put("PilotNbt", r.pilotNbt.copy());
            offList.add(rt);
        }
        tag.put("OffscreenAir", offList);
        return tag;
    }

    public static TheaterOrdnanceLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        TheaterOrdnanceLedger ledger = new TheaterOrdnanceLedger();
        ledger.initializedFutian = tag.getBoolean("InitializedFutian");
        ledger.totalExfiltratedAircraft = Math.max(0, tag.getInt("ExfiltratedAir"));
        ledger.totalRearmCycles = Math.max(0, tag.getInt("RearmCycles"));
        ListTag nodeList = tag.getList("Nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_NODES, nodeList.size()); i++) {
            CompoundTag nt = nodeList.getCompound(i);
            String id = nt.getString("Id");
            if (id.isBlank()) continue;
            NodeKind kind = parseEnum(NodeKind.class, nt.getString("Kind"), NodeKind.ARMY_DEPOT);
            MilitaryFaction fac = parseEnum(MilitaryFaction.class, nt.getString("Faction"), MilitaryFaction.MILITARY);
            LogisticsNode n = new LogisticsNode(id, kind, fac, BlockPos.of(nt.getLong("Pos")));
            n.operational = nt.getBoolean("Op");
            n.destroyed = nt.getBoolean("Destroyed");
            n.berthCapacity = Math.max(0, nt.getInt("Berths"));
            n.occupiedBerths = Math.max(0, nt.getInt("Occupied"));
            n.depotIntegrity = Mth.clamp(nt.getInt("Integrity"), 0, 100);
            n.lastStatusTick = Math.max(0L, nt.getLong("LastTick"));
            CompoundTag st = nt.getCompound("Stock");
            for (String key : st.getAllKeys()) {
                OrdnanceType ot = OrdnanceType.byId(key);
                if (ot != null) {
                    int maxCap = Math.max(1, ot.defaultDepotCap() * 4);
                    int val = Mth.clamp(st.getInt(key), 0, maxCap);
                    if (val > 0) n.stock.put(ot, val);
                }
            }
            ledger.nodes.put(id, n);
        }
        ListTag offList = tag.getList("OffscreenAir", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(MAX_OFFSCREEN_SORTIES, offList.size()); i++) {
            CompoundTag rt = offList.getCompound(i);
            if (!rt.hasUUID("Id")) continue;
            AirframeClass cls = parseEnum(AirframeClass.class, rt.getString("Class"), AirframeClass.HELICOPTER);
            MilitaryFaction fac = parseEnum(MilitaryFaction.class, rt.getString("Faction"), MilitaryFaction.BLACKWATCH);
            UUID uid = rt.getUUID("Id");
            boolean fighter = rt.contains("Fighter") ? rt.getBoolean("Fighter") : cls == AirframeClass.FIXED_WING_CARRIER;
            OffscreenAirRecord rec = new OffscreenAirRecord(
                    uid, cls, fac, rt.getString("Base"), rt.getBoolean("Exfil"), fighter, rt.getInt("Ticks"));
            rec.rearmed = rt.getBoolean("Rearmed");
            if (rt.contains("AirframeNbt", Tag.TAG_COMPOUND)) rec.airframeNbt = rt.getCompound("AirframeNbt").copy();
            if (rt.contains("PilotNbt", Tag.TAG_COMPOUND)) rec.pilotNbt = rt.getCompound("PilotNbt").copy();
            ledger.offscreenAir.put(uid, rec);
        }
        return ledger;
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
