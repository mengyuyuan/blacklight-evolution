package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client command opener for R12 RTS modes, Drone/Director cameras, and 3-Faction 3D Bestiary. */
public record TacticalModeOpenPayload(String mode) implements CustomPacketPayload {
    public static final Type<TacticalModeOpenPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "tactical_mode_open"));

    public static final StreamCodec<FriendlyByteBuf, TacticalModeOpenPayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> buf.writeUtf(v.mode, 24),
            buf -> new TacticalModeOpenPayload(buf.readUtf(24)));

    public TacticalModeOpenPayload {
        mode = mode == null ? "" : mode;
    }

    @Override
    public Type<TacticalModeOpenPayload> type() {
        return TYPE;
    }
}
