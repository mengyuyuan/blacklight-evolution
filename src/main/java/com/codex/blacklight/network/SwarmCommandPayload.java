package com.codex.blacklight.network;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import com.codex.blacklight.swarm.SwarmController;

public record SwarmCommandPayload(String action, int group, int targetId, BlockPos pos, List<Integer> selected)
        implements CustomPacketPayload {
    public static final Type<SwarmCommandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_command"));
    public static final int MAX_SELECTION = com.codex.blacklight.swarm.SwarmRoster.MAX_COMMAND_POINTS;
    public static final StreamCodec<FriendlyByteBuf, SwarmCommandPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeUtf(value.action, 16);
                buf.writeByte(value.group);
                buf.writeVarInt(value.targetId);
                buf.writeBlockPos(value.pos);
                buf.writeCollection(value.selected, FriendlyByteBuf::writeVarInt);
            },
            buf -> new SwarmCommandPayload(buf.readUtf(16), buf.readUnsignedByte(), buf.readVarInt(),
                    buf.readBlockPos(), buf.readCollection(FriendlyByteBuf.limitValue(java.util.ArrayList::new, MAX_SELECTION),
                            FriendlyByteBuf::readVarInt)));

    public SwarmCommandPayload {
        selected = List.copyOf(selected);
        if (selected.size() > MAX_SELECTION) throw new IllegalArgumentException("Too many swarm members");
    }

    private static final Map<ServerPlayer, Long> LAST_STATUS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_ORDER = new WeakHashMap<>();

    public static void send(String action, int group, int targetId, BlockPos pos, List<Integer> selected) {
        PacketDistributor.sendToServer(new SwarmCommandPayload(action, group, targetId,
                pos == null ? BlockPos.ZERO : pos, selected));
    }

    public void handle(ServerPlayer player) {
        boolean status = "status".equals(action);
        var times = status ? LAST_STATUS : LAST_ORDER;
        long now = player.serverLevel().getGameTime();
        Long last = times.get(player);
        if (last != null && now >= last && now - last < (status ? 5 : 1)) return;
        times.put(player, now);
        if (!status) SwarmController.handle(player, action, group, targetId, pos, selected);
        PacketDistributor.sendToPlayer(player, SwarmController.snapshot(player));
    }

    @Override public Type<SwarmCommandPayload> type() { return TYPE; }
}
