package com.codex.blacklight.network;

import com.codex.blacklight.city.TheaterSkylineSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Lightweight client -> server visual subscription toggle so the server skips
 * TheaterSkylineSync snapshot construction and packet transmission when all
 * players in a dimension disable battlefield visuals.
 */
public record BattlefieldVisualSubPayload(boolean subscribed) implements CustomPacketPayload {
    public static final Type<BattlefieldVisualSubPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "battlefield_visual_sub"));

    public static final StreamCodec<FriendlyByteBuf, BattlefieldVisualSubPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> buf.writeBoolean(value.subscribed),
            buf -> new BattlefieldVisualSubPayload(buf.readBoolean()));

    public static void send(boolean subscribed) {
        PacketDistributor.sendToServer(new BattlefieldVisualSubPayload(subscribed));
    }

    public void handle(ServerPlayer player) {
        if (player != null) {
            TheaterSkylineSync.setSubscribed(player.getUUID(), subscribed);
        }
    }

    @Override
    public Type<BattlefieldVisualSubPayload> type() {
        return TYPE;
    }
}
