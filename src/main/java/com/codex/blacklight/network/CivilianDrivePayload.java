package com.codex.blacklight.network;

import com.codex.blacklight.entity.CivilianVehicle;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Client-to-server driving, handbrake/drift & horn/siren input for CivilianVehicle. */
public record CivilianDrivePayload(int entityId, float forward, float steer, boolean handbrake, boolean horn) implements CustomPacketPayload {
    public static final Type<CivilianDrivePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "civilian_drive"));

    public static final StreamCodec<FriendlyByteBuf, CivilianDrivePayload> STREAM_CODEC = StreamCodec.of(
            (buf, msg) -> {
                buf.writeVarInt(msg.entityId);
                buf.writeFloat(msg.forward);
                buf.writeFloat(msg.steer);
                buf.writeBoolean(msg.handbrake);
                buf.writeBoolean(msg.horn);
            },
            buf -> new CivilianDrivePayload(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readBoolean())
    );

    @Override
    public Type<CivilianDrivePayload> type() {
        return TYPE;
    }

    public void handle(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        if (player.getVehicle() instanceof CivilianVehicle car && car.getId() == entityId) {
            car.applyPlayerInput(player, forward, steer, handbrake, horn);
        }
    }
}
