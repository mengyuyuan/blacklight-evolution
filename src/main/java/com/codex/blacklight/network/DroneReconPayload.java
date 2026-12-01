package com.codex.blacklight.network;

import com.codex.blacklight.military.DroneReconServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client-to-server Military Drone Optical Pod (RQ-7 / MQ-9) control & Laser Designator packet. */
public record DroneReconPayload(String action, int strikeMode, int targetEntityId, BlockPos targetPos)
        implements CustomPacketPayload {

    public static final int STRIKE_ARTILLERY = 0;
    public static final int STRIKE_A10 = 1;
    public static final int STRIKE_F35 = 2;
    public static final int STRIKE_NAVAL = 3;

    public static final Type<DroneReconPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "drone_recon"));

    public static final StreamCodec<FriendlyByteBuf, DroneReconPayload> STREAM_CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeUtf(v.action, 20);
                buf.writeVarInt(v.strikeMode);
                buf.writeVarInt(v.targetEntityId);
                buf.writeBlockPos(v.targetPos);
            },
            buf -> new DroneReconPayload(
                    buf.readUtf(20),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBlockPos()));

    public DroneReconPayload {
        action = action == null ? "" : action;
        targetPos = targetPos == null ? BlockPos.ZERO : targetPos.immutable();
    }

    public static void sendLaunchPod() {
        PacketDistributor.sendToServer(new DroneReconPayload("launch_pod", 0, -1, BlockPos.ZERO));
    }

    public static void sendStop() {
        PacketDistributor.sendToServer(new DroneReconPayload("stop", 0, -1, BlockPos.ZERO));
    }

    public static void sendLaserDesignate(int strikeMode, int targetEntityId, BlockPos targetPos) {
        PacketDistributor.sendToServer(new DroneReconPayload("laser_designate", strikeMode, targetEntityId,
                targetPos == null ? BlockPos.ZERO : targetPos));
    }

    public void handle(ServerPlayer player) {
        DroneReconServer.handle(player, this);
    }

    @Override
    public Type<DroneReconPayload> type() {
        return TYPE;
    }
}
