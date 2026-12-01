package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client state sync for Prototype Consciousness Projection into a controlled Flying Infected. */
public record FlyerProjectionStatePayload(boolean active, int flyerEntityId, float health, float maxHealth)
        implements CustomPacketPayload {

    public static final Type<FlyerProjectionStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "flyer_projection_state"));

    public static final StreamCodec<FriendlyByteBuf, FlyerProjectionStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeBoolean(v.active);
                buf.writeVarInt(v.flyerEntityId);
                buf.writeFloat(v.health);
                buf.writeFloat(v.maxHealth);
            },
            buf -> new FlyerProjectionStatePayload(
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readFloat(),
                    buf.readFloat()));

    @Override
    public Type<FlyerProjectionStatePayload> type() {
        return TYPE;
    }
}
