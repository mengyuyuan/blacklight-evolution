package com.codex.blacklight.military.logistics;

import com.codex.blacklight.city.CityPowerGridSystem;
import com.codex.blacklight.city.CitySystem;
import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.HordeHydrationBridge;
import com.codex.blacklight.city.PersistentDisasterSiteLedger;
import com.codex.blacklight.city.UrbanOutbreakDeepeningSystem;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyCorridor;
import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.HordeFrontSnap;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.NodeSnap;
import com.codex.blacklight.network.LogisticsMapOverlayPayload.ShipmentSnap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Periodically broadcasts compact {@link LogisticsMapOverlayPayload} snapshots (every 40 ticks)
 * to players in Futian City or any dimension with active logistics/outbreak ledgers so the
 * City Operations War Map renders real-time ammo stocks, convoys, barges, ambush danger,
 * blackouts, and approaching macro-hordes.
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterLogisticsSync {
    private TheaterLogisticsSync() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.players().isEmpty()) return;
        if (level.getGameTime() % 40L != 3L) return;
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (!futian
                && TheaterOrdnanceLedger.getIfPresent(level) == null
                && TheaterLogisticsNetwork.getIfPresent(level) == null
                && CityPowerGridSystem.getIfPresent(level) == null
                && HordeHydrationBridge.getIfPresent(level) == null) {
            return;
        }
        LogisticsMapOverlayPayload payload = buildSnapshot(level);
        for (ServerPlayer sp : level.players()) {
            if (sp instanceof net.neoforged.neoforge.common.util.FakePlayer || sp.connection == null) continue;
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    /** Immediately pushes the latest theater logistics snapshot to one player (login / dimension swap / command). */
    public static void syncPlayerNow(ServerPlayer player) {
        if (player == null || player instanceof net.neoforged.neoforge.common.util.FakePlayer || player.connection == null) return;
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (!futian
                && TheaterOrdnanceLedger.getIfPresent(level) == null
                && TheaterLogisticsNetwork.getIfPresent(level) == null
                && CityPowerGridSystem.getIfPresent(level) == null
                && HordeHydrationBridge.getIfPresent(level) == null) {
            return;
        }
        PacketDistributor.sendToPlayer(player, buildSnapshot(level));
    }

    /** Sends a prebuilt snapshot to a single live non-fake player without rebuilding per recipient. */
    public static void sendSnapshotToPlayer(ServerPlayer player, LogisticsMapOverlayPayload payload) {
        if (player == null || payload == null
                || player instanceof net.neoforged.neoforge.common.util.FakePlayer
                || player.connection == null) {
            return;
        }
        PacketDistributor.sendToPlayer(player, payload);
    }

    /** Builds an authoritative read-only snapshot without creating empty SavedData on non-Futian levels. */
    public static LogisticsMapOverlayPayload buildSnapshot(ServerLevel level) {
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        var ord = futian ? TheaterOrdnanceLedger.get(level) : TheaterOrdnanceLedger.getIfPresent(level);
        var net = futian ? TheaterLogisticsNetwork.get(level) : TheaterLogisticsNetwork.getIfPresent(level);
        var grid = futian ? CityPowerGridSystem.get(level) : CityPowerGridSystem.getIfPresent(level);
        var wrecks = PersistentDisasterSiteLedger.getIfPresent(level);
        var outbreak = UrbanOutbreakDeepeningSystem.getIfPresent(level);
        var horde = HordeHydrationBridge.getIfPresent(level);

        List<NodeSnap> nodes = new ArrayList<>();
        if (ord != null) {
            for (var n : ord.allNodes().values()) {
                if (nodes.size() >= LogisticsMapOverlayPayload.MAX_NODES) break;
                int nominal = nominalStockFor(n.kind);
                int tot = n.totalOrdnance();
                int pct = n.destroyed ? 0 : Mth.clamp((int) Math.round(tot * 100.0 / Math.max(1, nominal)), 0, 100);
                nodes.add(new NodeSnap(n.id, n.pos, n.kind.ordinal(), n.operational, n.destroyed, pct, tot, n.depotIntegrity));
            }
        }

        List<ShipmentSnap> shipments = new ArrayList<>();
        int[] danger = new int[SupplyCorridor.values().length];
        int delivered = 0, lost = 0, casevac = 0;
        if (net != null) {
            for (SupplyCorridor c : SupplyCorridor.values()) {
                danger[c.ordinal()] = net.corridorDanger(c);
            }
            delivered = net.totalDeliveredShipments();
            lost = net.totalLostShipments();
            casevac = net.totalBackhaulEvacuated();
            for (var s : net.activeShipments().values()) {
                if (shipments.size() >= LogisticsMapOverlayPayload.MAX_SHIPMENTS) break;
                boolean isAir = s.corridor == SupplyCorridor.AIR_VERTREP;
                boolean isSea = s.isOnSeaLeg() || (!s.returning && !s.corridor.land && !isAir && s.seaLegEndIndex < 0);
                var targetNode = ord == null ? null : ord.node(s.targetNodeId);
                net.minecraft.core.BlockPos destPos;
                if (s.returning) {
                    destPos = s.waypoints.isEmpty() ? s.currentPos : s.waypoints.get(s.returnEndIndex());
                } else {
                    destPos = targetNode != null ? targetNode.pos
                            : (s.waypoints.isEmpty() ? s.currentPos : s.waypoints.getLast());
                }
                shipments.add(new ShipmentSnap(
                        s.corridor.ordinal(), s.corridor.land, isSea, isAir,
                        s.returning, s.hydrated, s.escortTier.ordinal(),
                        s.totalCargoCount(), s.backhaulCasualties,
                        s.currentPos, destPos, s.targetNodeId));
            }
        }

        byte[] power = new byte[CityPowerGridSystem.DISTRICT_COUNT];
        byte[] integ = new byte[CityPowerGridSystem.DISTRICT_COUNT];
        for (int i = 0; i < integ.length; i++) integ[i] = 100;
        if (grid != null) {
            for (int i = 0; i < CityPowerGridSystem.DISTRICT_COUNT; i++) {
                power[i] = (byte) grid.districtState(i).ordinal();
                integ[i] = (byte) Mth.clamp(grid.substationIntegrity(i), 0, 100);
            }
        }

        List<HordeFrontSnap> hordes = new ArrayList<>();
        if (horde != null) {
            for (var p : horde.allPools().values()) {
                if (p.livingTotal() <= 0) continue;
                if (hordes.size() >= LogisticsMapOverlayPayload.MAX_HORDES) break;
                hordes.add(new HordeFrontSnap(p.anchor, p.reserve, p.hydrated));
            }
        }

        int totalWrecks = wrecks == null ? 0 : wrecks.totalSites();
        int hydratedWrecks = wrecks == null ? 0 : wrecks.hydratedCount();
        int collapsedHosp = outbreak == null ? 0 : outbreak.collapsedHospitalCount();
        int activeLatent = outbreak == null ? 0 : outbreak.activeLatentObserved();
        int vertOrders = outbreak == null ? 0 : outbreak.activeVerticalClearOrders();

        return new LogisticsMapOverlayPayload(
                level.dimension().location(),
                nodes, shipments, danger, power, integ, hordes,
                totalWrecks, hydratedWrecks, collapsedHosp, activeLatent, vertOrders,
                delivered, lost, casevac);
    }

    private static int nominalStockFor(TheaterOrdnanceLedger.NodeKind kind) {
        return switch (kind) {
            case MAIN_AIRPORT, CARRIER_DECK -> 2200;
            case RELIEF_AIRFIELD -> 1400;
            case NAVAL_ESCORT -> 600;
            case FORWARD_HELIPAD -> 900;
            case ARMY_DEPOT, PORT_TERMINAL -> 1800;
        };
    }
}
