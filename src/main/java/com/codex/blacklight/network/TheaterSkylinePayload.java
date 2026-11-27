package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Compact low-frequency (< 0.2 KB/s) theater skyline summary driving City Massing blackout lights,
 * Tier 3 battle smoke / naval tracer arcs / searchlight helicopters, and Crisis Atmosphere tinting.
 * Carries zero entity references and imposes zero extra server TPS cost.
 */
public record TheaterSkylinePayload(
        ResourceLocation dimension,
        int crisisStage,
        int[] districtStates,
        List<Hotspot> hotspots) implements CustomPacketPayload {

    public static final int DISTRICT_GREEN = 0;
    public static final int DISTRICT_YELLOW = 1;
    public static final int DISTRICT_CONTESTED = 2;
    public static final int DISTRICT_RED = 3;
    public static final int DISTRICT_BLACKOUT = 4;

    public static final int HOTSPOT_BATTLE_SMOKE = 0;
    public static final int HOTSPOT_RED_SPORE = 1;
    public static final int HOTSPOT_ARTILLERY = 2;
    public static final int HOTSPOT_HELI_PATROL = 3;
    public static final int HOTSPOT_NAVAL_ORIGIN = 4;
    public static final int HOTSPOT_FORTRESS_SIEGE = 5;
    public static final int HOTSPOT_HUB_STATE = 6;

    public static final int MAX_HOTSPOTS = 24;

    public record Hotspot(int x, int y, int z, int kind, int intensity, int originX, int originZ) {}

    public static final Type<TheaterSkylinePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "theater_skyline"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TheaterSkylinePayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.dimension);
                buf.writeByte(p.crisisStage);
                int dCount = Math.clamp(p.districtStates.length, 0, 16);
                buf.writeVarInt(dCount);
                for (int i = 0; i < dCount; i++) buf.writeByte(p.districtStates[i]);
                int count = Math.clamp(p.hotspots.size(), 0, MAX_HOTSPOTS);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    var h = p.hotspots.get(i);
                    buf.writeVarInt(h.x());
                    buf.writeVarInt(h.y());
                    buf.writeVarInt(h.z());
                    buf.writeByte(h.kind());
                    buf.writeByte(h.intensity());
                    buf.writeVarInt(h.originX());
                    buf.writeVarInt(h.originZ());
                }
            },
            buf -> {
                var dim = buf.readResourceLocation();
                int stage = buf.readUnsignedByte();
                int dLen = Math.clamp(buf.readVarInt(), 0, 16);
                int[] states = new int[dLen];
                for (int i = 0; i < dLen; i++) states[i] = buf.readUnsignedByte();
                int hLen = Math.clamp(buf.readVarInt(), 0, MAX_HOTSPOTS);
                var spots = new ArrayList<Hotspot>(hLen);
                for (int i = 0; i < hLen; i++) {
                    spots.add(new Hotspot(
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                            buf.readUnsignedByte(), buf.readUnsignedByte(),
                            buf.readVarInt(), buf.readVarInt()));
                }
                return new TheaterSkylinePayload(dim, stage, states, spots);
            });

    public TheaterSkylinePayload {
        districtStates = districtStates == null ? new int[12] : districtStates.clone();
        hotspots = hotspots == null ? List.of() : List.copyOf(hotspots);
    }

    public int districtState(int districtId) {
        int idx = districtId - 1;
        return idx >= 0 && idx < districtStates.length ? districtStates[idx] : DISTRICT_GREEN;
    }

    /** Returns replicated StrategicHubSystem.ControlState ordinal (0=MILITARY, 1=CONTESTED, 2=INFECTED) for a hub id. */
    public int hubControlOrdinal(int hubId) {
        for (var h : hotspots) {
            if (h.kind() == HOTSPOT_HUB_STATE && h.x() == hubId) {
                return Math.clamp(h.y(), 0, 2);
            }
        }
        return 0;
    }

    /** Returns live Fortress Mega-Siege hotspot if active on this dimension, or null. */
    public Hotspot fortressSiegeHotspot() {
        for (var h : hotspots) {
            if (h.kind() == HOTSPOT_FORTRESS_SIEGE) return h;
        }
        return null;
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
