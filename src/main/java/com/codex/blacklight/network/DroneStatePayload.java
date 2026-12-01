package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client Military Drone Optical Pod telemetry sync. */
public record DroneStatePayload(boolean active, int droneEntityId, int ammo, boolean armedUcav)
        implements CustomPacketPayload {

    public static final Type<DroneStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "drone_recon_state"));

    public static final StreamCodec<FriendlyByteBuf, DroneStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeBoolean(v.active);
                buf.writeVarInt(v.droneEntityId);
                buf.writeVarInt(v.ammo);
                buf.writeBoolean(v.armedUcav);
            },
            buf -> new DroneStatePayload(
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean()));

    @Override
    public Type<DroneStatePayload> type() {
        return TYPE;
    }
}
