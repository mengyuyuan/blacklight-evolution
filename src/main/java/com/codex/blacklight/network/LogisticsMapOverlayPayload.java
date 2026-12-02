package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * R14.1 compact client overlay snapshot for the City Operations War Map (MapLayer.LOGISTICS & District Cards):
 * carries live ordnance hub fill levels, in-transit land/sea/air shipments, corridor ambush danger,
 * 10-district power grid blackout state, approaching macro-horde fronts, and disaster wreck / hospital telemetry.
 */
public record LogisticsMapOverlayPayload(
        ResourceLocation dimension,
        List<NodeSnap> nodes,
        List<ShipmentSnap> shipments,
        int[] corridorDanger,
        byte[] districtPower,
        byte[] districtIntegrity,
        List<HordeFrontSnap> macroHordes,
        int totalWrecks,
        int hydratedWrecks,
        int collapsedHospitals,
        int activeLatent,
        int verticalClearOrders,
        int deliveredConvoys,
        int lostConvoys,
        int totalCasevac) implements CustomPacketPayload {

    public static final int MAX_NODES = 24;
    public static final int MAX_SHIPMENTS = 16;
    public static final int MAX_CORRIDORS = 7;
    public static final int MAX_DISTRICTS = 10;
    public static final int MAX_HORDES = 12;

    public record NodeSnap(
            String id,
            BlockPos pos,
            int kindOrd,
            boolean operational,
            boolean destroyed,
            int stockPct,
            int totalOrdnance,
            int integrity) {}

    public record ShipmentSnap(
            int corridorOrd,
            boolean land,
            boolean sea,
            boolean air,
            boolean returning,
            boolean hydrated,
            int escortOrd,
            int cargoCount,
            int casevacCount,
            BlockPos currentPos,
            BlockPos targetPos,
            String targetNodeId) {}

    public record HordeFrontSnap(BlockPos anchor, int reserve, int hydrated) {
        public int living() { return Math.max(0, reserve) + Math.max(0, hydrated); }
    }

    public static final Type<LogisticsMapOverlayPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "logistics_map_overlay"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LogisticsMapOverlayPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.dimension);
                int nCnt = Math.clamp(p.nodes.size(), 0, MAX_NODES);
                buf.writeVarInt(nCnt);
                for (int i = 0; i < nCnt; i++) {
                    NodeSnap n = p.nodes.get(i);
                    buf.writeUtf(n.id(), 48);
                    buf.writeBlockPos(n.pos());
                    buf.writeByte(n.kindOrd());
                    int flags = (n.operational() ? 1 : 0) | (n.destroyed() ? 2 : 0);
                    buf.writeByte(flags);
                    buf.writeByte(Math.clamp(n.stockPct(), 0, 100));
                    buf.writeVarInt(Math.max(0, n.totalOrdnance()));
                    buf.writeByte(Math.clamp(n.integrity(), 0, 100));
                }
                int sCnt = Math.clamp(p.shipments.size(), 0, MAX_SHIPMENTS);
                buf.writeVarInt(sCnt);
                for (int i = 0; i < sCnt; i++) {
                    ShipmentSnap s = p.shipments.get(i);
                    buf.writeByte(s.corridorOrd());
                    int flags = (s.land() ? 1 : 0) | (s.sea() ? 2 : 0) | (s.air() ? 4 : 0)
                            | (s.returning() ? 8 : 0) | (s.hydrated() ? 16 : 0);
                    buf.writeByte(flags);
                    buf.writeByte(s.escortOrd());
                    buf.writeVarInt(Math.max(0, s.cargoCount()));
                    buf.writeVarInt(Math.max(0, s.casevacCount()));
                    buf.writeBlockPos(s.currentPos());
                    buf.writeBlockPos(s.targetPos());
                    buf.writeUtf(s.targetNodeId(), 48);
                }
                int cLen = Math.clamp(p.corridorDanger.length, 0, MAX_CORRIDORS);
                buf.writeVarInt(cLen);
                for (int i = 0; i < cLen; i++) buf.writeByte(Math.clamp(p.corridorDanger[i], 0, 100));

                int dLen = Math.clamp(p.districtPower.length, 0, MAX_DISTRICTS);
                buf.writeVarInt(dLen);
                for (int i = 0; i < dLen; i++) {
                    buf.writeByte(p.districtPower[i]);
                    buf.writeByte(i < p.districtIntegrity.length ? p.districtIntegrity[i] : 100);
                }
                int hCnt = Math.clamp(p.macroHordes.size(), 0, MAX_HORDES);
                buf.writeVarInt(hCnt);
                for (int i = 0; i < hCnt; i++) {
                    HordeFrontSnap h = p.macroHordes.get(i);
                    buf.writeBlockPos(h.anchor());
                    buf.writeVarInt(Math.max(0, h.reserve()));
                    buf.writeVarInt(Math.max(0, h.hydrated()));
                }
                buf.writeVarInt(Math.max(0, p.totalWrecks));
                buf.writeVarInt(Math.max(0, p.hydratedWrecks));
                buf.writeVarInt(Math.max(0, p.collapsedHospitals));
                buf.writeVarInt(Math.max(0, p.activeLatent));
                buf.writeVarInt(Math.max(0, p.verticalClearOrders));
                buf.writeVarInt(Math.max(0, p.deliveredConvoys));
                buf.writeVarInt(Math.max(0, p.lostConvoys));
                buf.writeVarInt(Math.max(0, p.totalCasevac));
            },
            buf -> {
                ResourceLocation dim = buf.readResourceLocation();
                int nCnt = Math.clamp(buf.readVarInt(), 0, MAX_NODES);
                List<NodeSnap> nodes = new ArrayList<>(nCnt);
                for (int i = 0; i < nCnt; i++) {
                    String id = buf.readUtf(48);
                    BlockPos pos = buf.readBlockPos();
                    int kindOrd = buf.readUnsignedByte();
                    int flags = buf.readUnsignedByte();
                    int stockPct = buf.readUnsignedByte();
                    int tot = buf.readVarInt();
                    int integ = buf.readUnsignedByte();
                    nodes.add(new NodeSnap(id, pos, kindOrd, (flags & 1) != 0, (flags & 2) != 0, stockPct, tot, integ));
                }
                int sCnt = Math.clamp(buf.readVarInt(), 0, MAX_SHIPMENTS);
                List<ShipmentSnap> ships = new ArrayList<>(sCnt);
                for (int i = 0; i < sCnt; i++) {
                    int corOrd = buf.readUnsignedByte();
                    int flags = buf.readUnsignedByte();
                    int escOrd = buf.readUnsignedByte();
                    int cargo = buf.readVarInt();
                    int cas = buf.readVarInt();
                    BlockPos cur = buf.readBlockPos();
                    BlockPos tgt = buf.readBlockPos();
                    String tgtId = buf.readUtf(48);
                    ships.add(new ShipmentSnap(corOrd, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0,
                            (flags & 8) != 0, (flags & 16) != 0, escOrd, cargo, cas, cur, tgt, tgtId));
                }
                int cLen = Math.clamp(buf.readVarInt(), 0, MAX_CORRIDORS);
                int[] danger = new int[MAX_CORRIDORS];
                for (int i = 0; i < cLen; i++) danger[i] = buf.readUnsignedByte();

                int dLen = Math.clamp(buf.readVarInt(), 0, MAX_DISTRICTS);
                byte[] power = new byte[MAX_DISTRICTS];
                byte[] integ = new byte[MAX_DISTRICTS];
                for (int i = 0; i < MAX_DISTRICTS; i++) integ[i] = 100;
                for (int i = 0; i < dLen; i++) {
                    power[i] = buf.readByte();
                    integ[i] = buf.readByte();
                }
                int hCnt = Math.clamp(buf.readVarInt(), 0, MAX_HORDES);
                List<HordeFrontSnap> hordes = new ArrayList<>(hCnt);
                for (int i = 0; i < hCnt; i++) {
                    hordes.add(new HordeFrontSnap(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt()));
                }
                return new LogisticsMapOverlayPayload(dim, nodes, ships, danger, power, integ, hordes,
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
            });

    public LogisticsMapOverlayPayload {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        shipments = shipments == null ? List.of() : List.copyOf(shipments);
        corridorDanger = corridorDanger == null ? new int[MAX_CORRIDORS] : corridorDanger.clone();
        districtPower = districtPower == null ? new byte[MAX_DISTRICTS] : districtPower.clone();
        districtIntegrity = districtIntegrity == null ? new byte[MAX_DISTRICTS] : districtIntegrity.clone();
        macroHordes = macroHordes == null ? List.of() : List.copyOf(macroHordes);
    }

    public int districtPowerState(int districtIdOneBased) {
        int idx = districtIdOneBased - 1;
        return idx >= 0 && idx < districtPower.length ? Byte.toUnsignedInt(districtPower[idx]) : 0;
    }

    public int districtIntegrityPct(int districtIdOneBased) {
        int idx = districtIdOneBased - 1;
        return idx >= 0 && idx < districtIntegrity.length ? Byte.toUnsignedInt(districtIntegrity[idx]) : 100;
    }

    public int corridorDangerAt(int corridorOrd) {
        return corridorOrd >= 0 && corridorOrd < corridorDanger.length ? corridorDanger[corridorOrd] : 0;
    }

    public int blackoutDistrictCount() {
        int cnt = 0;
        for (byte b : districtPower) if (b == 2) cnt++;
        return cnt;
    }

    public int totalMacroLiving() {
        int sum = 0;
        for (HordeFrontSnap h : macroHordes) sum += h.living();
        return sum;
    }

    public NodeSnap findNode(String id) {
        if (id == null) return null;
        for (NodeSnap n : nodes) if (id.equals(n.id())) return n;
        return null;
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
