package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client Military Drone Optical Pod telemetry & confirmed strike ETA sync. */
public record DroneStatePayload(boolean active, int droneEntityId, int ammo, boolean armedUcav,
                                int strikeEtaTicks, int strikeMode)
        implements CustomPacketPayload {

    public DroneStatePayload(boolean active, int droneEntityId, int ammo, boolean armedUcav) {
        this(active, droneEntityId, ammo, armedUcav, 0, -1);
    }

    public static final Type<DroneStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "drone_recon_state"));

    public static final StreamCodec<FriendlyByteBuf, DroneStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeBoolean(v.active);
                buf.writeVarInt(v.droneEntityId);
                buf.writeVarInt(v.ammo);
                buf.writeBoolean(v.armedUcav);
                buf.writeVarInt(v.strikeEtaTicks);
                buf.writeVarInt(v.strikeMode);
            },
            buf -> new DroneStatePayload(
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt()));

    @Override
    public Type<DroneStatePayload> type() {
        return TYPE;
    }
}
