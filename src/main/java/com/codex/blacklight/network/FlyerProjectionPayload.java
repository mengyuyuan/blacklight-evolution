package com.codex.blacklight.network;

import com.codex.blacklight.swarm.FlyerProjectionServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client-to-server Prototype Consciousness Projection control packet (bind/steer/aerial swarm orders/exit). */
public record FlyerProjectionPayload(
        String action,
        float yaw,
        float pitch,
        float forward,
        float strafe,
        float vertical,
        int targetEntityId,
        BlockPos groundPos) implements CustomPacketPayload {

    public static final Type<FlyerProjectionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "flyer_projection"));

    public static final StreamCodec<FriendlyByteBuf, FlyerProjectionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeUtf(v.action, 20);
                buf.writeFloat(v.yaw);
                buf.writeFloat(v.pitch);
                buf.writeFloat(v.forward);
                buf.writeFloat(v.strafe);
                buf.writeFloat(v.vertical);
                buf.writeVarInt(v.targetEntityId);
                buf.writeBlockPos(v.groundPos);
            },
            buf -> new FlyerProjectionPayload(
                    buf.readUtf(20),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readBlockPos()));

    public FlyerProjectionPayload {
        action = action == null ? "" : action;
        groundPos = groundPos == null ? BlockPos.ZERO : groundPos.immutable();
    }

    public static void sendStart() {
        PacketDistributor.sendToServer(new FlyerProjectionPayload("start", 0, 0, 0, 0, 0, -1, BlockPos.ZERO));
    }

    public static void sendStop() {
        PacketDistributor.sendToServer(new FlyerProjectionPayload("stop", 0, 0, 0, 0, 0, -1, BlockPos.ZERO));
    }

    public static void sendSteer(float yaw, float pitch, float forward, float strafe, float vertical) {
        PacketDistributor.sendToServer(new FlyerProjectionPayload("steer", yaw, pitch, forward, strafe, vertical, -1, BlockPos.ZERO));
    }

    public static void sendAerialOrder(String action, int targetEntityId, BlockPos groundPos) {
        PacketDistributor.sendToServer(new FlyerProjectionPayload(action, 0, 0, 0, 0, 0, targetEntityId,
                groundPos == null ? BlockPos.ZERO : groundPos));
    }

    public void handle(ServerPlayer player) {
        FlyerProjectionServer.handle(player, this);
    }

    @Override
    public Type<FlyerProjectionPayload> type() {
        return TYPE;
    }
}
