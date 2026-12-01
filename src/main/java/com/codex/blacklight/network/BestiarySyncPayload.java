package com.codex.blacklight.network;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-to-client synchronization of per-player Bestiary encounter/kill medal tallies. */
public record BestiarySyncPayload(Map<String, Integer> kills) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 96;
    public static final Type<BestiarySyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "bestiary_sync"));

    public static final StreamCodec<FriendlyByteBuf, BestiarySyncPayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeVarInt(v.kills.size());
                v.kills.forEach((k, count) -> {
                    buf.writeUtf(k, 48);
                    buf.writeVarInt(count);
                });
            },
            buf -> {
                int n = Math.min(MAX_ENTRIES, Math.max(0, buf.readVarInt()));
                Map<String, Integer> map = new LinkedHashMap<>(n);
                for (int i = 0; i < n; i++) {
                    map.put(buf.readUtf(48), Math.max(0, buf.readVarInt()));
                }
                return new BestiarySyncPayload(map);
            });

    public BestiarySyncPayload {
        kills = kills == null ? Map.of() : Map.copyOf(kills);
    }

    @Override
    public Type<BestiarySyncPayload> type() {
        return TYPE;
    }
}
