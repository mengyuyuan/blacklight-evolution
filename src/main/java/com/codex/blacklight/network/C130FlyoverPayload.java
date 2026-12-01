package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client broadcast triggering a 3D C-130 Hercules low-altitude paratroop flyover pass. */
public record C130FlyoverPayload(
        double startX,
        double startY,
        double startZ,
        double endX,
        double endY,
        double endZ,
        int durationTicks,
        boolean blackwatch) implements CustomPacketPayload {

    public static final Type<C130FlyoverPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "c130_flyover"));

    public static final StreamCodec<FriendlyByteBuf, C130FlyoverPayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeDouble(v.startX);
                buf.writeDouble(v.startY);
                buf.writeDouble(v.startZ);
                buf.writeDouble(v.endX);
                buf.writeDouble(v.endY);
                buf.writeDouble(v.endZ);
                buf.writeVarInt(v.durationTicks);
                buf.writeBoolean(v.blackwatch);
            },
            buf -> new C130FlyoverPayload(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readBoolean()));

    @Override
    public Type<C130FlyoverPayload> type() {
        return TYPE;
    }
}
