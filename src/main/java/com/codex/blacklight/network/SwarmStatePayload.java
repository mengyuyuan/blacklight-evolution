package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SwarmStatePayload(boolean active, int tier, int capacity, int ownedCount, int usedPoints, List<Member> members)
        implements CustomPacketPayload {
    public record Member(int entityId, int group, String order, @Nullable BlockPos destination, int targetId,
                         String stance, boolean paused, @Nullable BlockPos anchor, int subordinates,
                         int aggregateId, boolean anchored) {
        public Member(int entityId, int group, String order, @Nullable BlockPos destination, int targetId,
                      String stance, boolean paused, @Nullable BlockPos anchor, int subordinates) {
            this(entityId, group, order, destination, targetId, stance, paused, anchor, subordinates, -1, false);
        }
        public Member(int entityId, int group, String order, @Nullable BlockPos destination, int targetId,
                      String stance, boolean paused, @Nullable BlockPos anchor) {
            this(entityId, group, order, destination, targetId, stance, paused, anchor, -1, -1, false);
        }
        public Member(int entityId, int group, String order, @Nullable BlockPos destination, int targetId) {
            this(entityId, group, order, destination, targetId, "off", false, null, -1, -1, false);
        }
        public Member(int entityId, int group, String order) {
            this(entityId, group, order, null, -1, "off", false, null, -1, -1, false);
        }
    }
    public static final Type<SwarmStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_state"));
    public static final StreamCodec<FriendlyByteBuf, SwarmStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeBoolean(value.active);
                buf.writeByte(value.tier);
                buf.writeVarInt(value.capacity);
                buf.writeVarInt(value.ownedCount);
                buf.writeVarInt(value.usedPoints);
                buf.writeCollection(value.members, (out, member) -> {
                    out.writeVarInt(member.entityId);
                    out.writeByte(member.group);
                    out.writeUtf(member.order, 16);
                    out.writeNullable(member.destination, (destBuf, pos) -> destBuf.writeBlockPos(pos));
                    out.writeVarInt(member.targetId);
                    out.writeUtf(member.stance, 16);
                    out.writeBoolean(member.paused);
                    out.writeNullable(member.anchor, (anchorBuf, pos) -> anchorBuf.writeBlockPos(pos));
                    out.writeVarInt(member.subordinates);
                    out.writeVarInt(member.aggregateId);
                    out.writeBoolean(member.anchored);
                });
            },
            buf -> new SwarmStatePayload(buf.readBoolean(), buf.readUnsignedByte(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, SwarmCommandPayload.MAX_SELECTION),
                            in -> new Member(in.readVarInt(), in.readUnsignedByte(), in.readUtf(16),
                                    in.readNullable(destBuf -> destBuf.readBlockPos()), in.readVarInt(),
                                    in.readUtf(16), in.readBoolean(), in.readNullable(anchorBuf -> anchorBuf.readBlockPos()),
                                    in.readVarInt(), in.readVarInt(), in.readBoolean()))));

    public SwarmStatePayload { members = List.copyOf(members); }
    public SwarmStatePayload(boolean active, int tier, int capacity, int ownedCount, List<Member> members) {
        this(active, tier, capacity, ownedCount, ownedCount, members);
    }
    public SwarmStatePayload(boolean active, int tier, int capacity, List<Member> members) {
        this(active, tier, capacity, members.size(), members);
    }
    public boolean tactical() { return active && tier >= 2; }
    @Override public Type<SwarmStatePayload> type() { return TYPE; }
}
