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
                int count = Math.min(MAX_ENTRIES, v.kills.size());
                buf.writeVarInt(count);
                int written = 0;
                for (var entry : v.kills.entrySet()) {
                    if (written++ >= count) break;
                    buf.writeUtf(entry.getKey(), 48);
                    buf.writeVarInt(Math.max(0, entry.getValue()));
                }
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
        if (kills == null || kills.isEmpty()) {
            kills = Map.of();
        } else {
            Map<String, Integer> capped = new LinkedHashMap<>(Math.min(MAX_ENTRIES, kills.size()));
            for (var e : kills.entrySet()) {
                if (capped.size() >= MAX_ENTRIES) break;
                if (e.getKey() == null || e.getKey().isEmpty()) continue;
                String key = e.getKey().length() > 48 ? e.getKey().substring(0, 48) : e.getKey();
                capped.put(key, Math.max(0, e.getValue() == null ? 0 : e.getValue()));
            }
            kills = Map.copyOf(capped);
        }
    }

    @Override
    public Type<BestiarySyncPayload> type() {
        return TYPE;
    }
}
