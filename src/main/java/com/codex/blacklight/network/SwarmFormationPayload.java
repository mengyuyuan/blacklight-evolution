package com.codex.blacklight.network;

import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayList;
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

/**
 * Single bounded C2S formation command packet replacing per-unit formation fan-out.
 * The server independently verifies player state, selection ownership, command range,
 * world bounds, and snaps every multi-rank slot identically to SwarmFormationPlanner.
 */
public record SwarmFormationPayload(String action, int group, BlockPos start, BlockPos end, List<Integer> selected)
        implements CustomPacketPayload {
    public static final Type<SwarmFormationPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_formation"));
    public static final int MAX_SELECTION = SwarmCommandPayload.MAX_SELECTION;

    public static final StreamCodec<FriendlyByteBuf, SwarmFormationPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeUtf(value.action, 16);
                buf.writeByte(value.group);
                buf.writeBlockPos(value.start);
                buf.writeBlockPos(value.end);
                buf.writeCollection(value.selected, FriendlyByteBuf::writeVarInt);
            },
            buf -> new SwarmFormationPayload(
                    buf.readUtf(16),
                    buf.readUnsignedByte(),
                    buf.readBlockPos(),
                    buf.readBlockPos(),
                    buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_SELECTION),
                            FriendlyByteBuf::readVarInt)));

    private static final Map<ServerPlayer, Long> LAST_FORMATION = new WeakHashMap<>();
    private static int sentPacketCount;

    public SwarmFormationPayload {
        action = action == null ? "move" : action;
        start = start == null ? BlockPos.ZERO : start.immutable();
        end = end == null ? start : end.immutable();
        selected = selected == null ? List.of() : List.copyOf(selected);
        if (selected.size() > MAX_SELECTION) {
            throw new IllegalArgumentException("Too many swarm members in formation payload");
        }
    }

    public static int sentPacketCount() { return sentPacketCount; }
    public static void resetMetricsForTest() { sentPacketCount = 0; }

    public static void send(String action, int group, BlockPos start, BlockPos end, List<Integer> selected) {
        List<Integer> bounded = selected == null ? List.of()
                : selected.size() > MAX_SELECTION ? selected.subList(0, MAX_SELECTION) : selected;
        sentPacketCount++;
        PacketDistributor.sendToServer(new SwarmFormationPayload(action, group, start, end, bounded));
    }

    public void handle(ServerPlayer player) {
        if (player == null) return;
        long now = player.serverLevel().getGameTime();
        Long last = LAST_FORMATION.get(player);
        if (last != null && now >= last && now - last < 1L) return;
        LAST_FORMATION.put(player, now);
        SwarmController.handleFormation(player, action, group, start, end, selected);
        PacketDistributor.sendToPlayer(player, SwarmController.snapshot(player));
    }

    @Override
    public Type<SwarmFormationPayload> type() {
        return TYPE;
    }
}
