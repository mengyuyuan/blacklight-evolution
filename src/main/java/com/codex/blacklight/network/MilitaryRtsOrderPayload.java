package com.codex.blacklight.network;

import com.codex.blacklight.military.MilitaryRtsServer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client-to-server Military Commander 3D RTS tactical order payload.
 * Covers combined-arms unit movement/formation lines, focus fire, live Combat Engineer fortification placement,
 * and tactical fire/air/naval support call-ins (all strictly server-authoritative).
 */
public record MilitaryRtsOrderPayload(
        String action,
        BlockPos startPos,
        BlockPos endPos,
        int targetEntityId,
        int param,
        List<Integer> selectedUnits) implements CustomPacketPayload {

    public static final int MAX_UNITS = 64;
    public static final Type<MilitaryRtsOrderPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "military_rts_order"));

    public static final StreamCodec<FriendlyByteBuf, MilitaryRtsOrderPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeUtf(value.action, 24);
                buf.writeBlockPos(value.startPos);
                buf.writeBlockPos(value.endPos);
                buf.writeVarInt(value.targetEntityId);
                buf.writeVarInt(value.param);
                buf.writeCollection(value.selectedUnits, FriendlyByteBuf::writeVarInt);
            },
            buf -> new MilitaryRtsOrderPayload(
                    buf.readUtf(24),
                    buf.readBlockPos(),
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_UNITS), FriendlyByteBuf::readVarInt)));

    public MilitaryRtsOrderPayload {
        action = action == null ? "" : action;
        startPos = startPos == null ? BlockPos.ZERO : startPos.immutable();
        endPos = endPos == null ? BlockPos.ZERO : endPos.immutable();
        selectedUnits = selectedUnits == null ? List.of() : List.copyOf(selectedUnits);
        if (selectedUnits.size() > MAX_UNITS) {
            throw new IllegalArgumentException("Too many selected military units: " + selectedUnits.size());
        }
    }

    public static void send(String action, BlockPos startPos, BlockPos endPos, int targetEntityId, int param, List<Integer> selectedUnits) {
        List<Integer> bounded = selectedUnits == null ? List.of()
                : (selectedUnits.size() > MAX_UNITS ? selectedUnits.subList(0, MAX_UNITS) : selectedUnits);
        PacketDistributor.sendToServer(new MilitaryRtsOrderPayload(action, startPos, endPos, targetEntityId, param, bounded));
    }

    public void handle(ServerPlayer player) {
        MilitaryRtsServer.handle(player, this);
    }

    @Override
    public Type<MilitaryRtsOrderPayload> type() {
        return TYPE;
    }
}
