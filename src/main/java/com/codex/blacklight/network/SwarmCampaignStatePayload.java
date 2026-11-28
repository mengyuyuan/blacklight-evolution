package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SwarmCampaignStatePayload(int group, boolean unlocked, boolean battleEnabled, int home, int away,
                                        int capacity, boolean recruiting, List<Target> targets,
                                        @Nullable UUID squadMission, @Nullable UUID hostMission,
                                        @Nullable BlockPos squadPos, @Nullable BlockPos hostPos,
                                        SwarmCampaignRequestPayload.Action action, int affected, Horde horde, CityFrontView city)
        implements CustomPacketPayload {
    public record Target(UUID id, BlockPos pos, int frontline, int reserves) {}
    public record Horde(int ready, int marching, int wounded, int field, long losses, @Nullable BlockPos hatch,
                        @Nullable UUID mission, @Nullable BlockPos target, int fieldLimit, int lastRetreat, int lastBattleLoss,
                        String doctrine, List<Integer> broodReady) {
        public Horde {
            broodReady = broodReady == null ? List.of() : List.copyOf(broodReady);
        }
        public Horde(int ready, int marching, int wounded, int field, long losses, @Nullable BlockPos hatch,
                     @Nullable UUID mission, @Nullable BlockPos target, int fieldLimit, int lastRetreat, int lastBattleLoss,
                     String doctrine) {
            this(ready, marching, wounded, field, losses, hatch, mission, target, fieldLimit, lastRetreat, lastBattleLoss, doctrine, List.of());
        }
        public Horde(int ready, int marching, int wounded, int field, long losses, @Nullable BlockPos hatch,
                     @Nullable UUID mission, @Nullable BlockPos target, int fieldLimit, int lastRetreat, int lastBattleLoss) {
            this(ready, marching, wounded, field, losses, hatch, mission, target, fieldLimit, lastRetreat, lastBattleLoss, "march", List.of());
        }
        public static final Horde EMPTY = new Horde(0, 0, 0, 0, 0L, null, null, null, 0, -1, 0, "march", List.of());
    }
    public SwarmCampaignStatePayload(int group, boolean unlocked, boolean battleEnabled, int home, int away,
                                     int capacity, boolean recruiting, List<Target> targets, UUID squadMission,
                                     UUID hostMission, BlockPos squadPos, BlockPos hostPos,
                                     SwarmCampaignRequestPayload.Action action, int affected) {
        this(group, unlocked, battleEnabled, home, away, capacity, recruiting, targets, squadMission, hostMission,
                squadPos, hostPos, action, affected, Horde.EMPTY, CityFrontView.EMPTY);
    }
    public SwarmCampaignStatePayload(int group, boolean unlocked, boolean battleEnabled, int home, int away,
                                     int capacity, boolean recruiting, List<Target> targets, UUID squadMission,
                                     UUID hostMission, BlockPos squadPos, BlockPos hostPos,
                                     SwarmCampaignRequestPayload.Action action, int affected, Horde horde) {
        this(group,unlocked,battleEnabled,home,away,capacity,recruiting,targets,squadMission,hostMission,
                squadPos,hostPos,action,affected,horde,CityFrontView.EMPTY);
    }
    public static final int MAX_TARGETS = 8;
    public static final Type<SwarmCampaignStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_campaign_state"));
    public static final StreamCodec<FriendlyByteBuf, SwarmCampaignStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeByte(value.group);
                buf.writeBoolean(value.unlocked);
                buf.writeBoolean(value.battleEnabled);
                buf.writeVarInt(value.home);
                buf.writeVarInt(value.away);
                buf.writeVarInt(value.capacity);
                buf.writeBoolean(value.recruiting);
                buf.writeCollection(value.targets, (out, target) -> {
                    out.writeUUID(target.id);
                    out.writeBlockPos(target.pos);
                    out.writeVarInt(target.frontline);
                    out.writeVarInt(target.reserves);
                });
                buf.writeNullable(value.squadMission, (out, id) -> out.writeUUID(id));
                buf.writeNullable(value.hostMission, (out, id) -> out.writeUUID(id));
                buf.writeNullable(value.squadPos, (out, pos) -> out.writeBlockPos(pos));
                buf.writeNullable(value.hostPos, (out, pos) -> out.writeBlockPos(pos));
                buf.writeEnum(value.action);
                buf.writeVarInt(value.affected);
                var h = value.horde;
                buf.writeVarInt(h.ready);
                buf.writeVarInt(h.marching);
                buf.writeVarInt(h.wounded);
                buf.writeVarInt(h.field);
                buf.writeVarLong(h.losses);
                buf.writeNullable(h.hatch, (out, pos) -> out.writeBlockPos(pos));
                buf.writeNullable(h.mission, (out, id) -> out.writeUUID(id));
                buf.writeNullable(h.target, (out, pos) -> out.writeBlockPos(pos));
                buf.writeVarInt(h.fieldLimit);
                buf.writeVarInt(h.lastRetreat);
                buf.writeVarInt(h.lastBattleLoss);
                buf.writeUtf(h.doctrine == null ? "march" : h.doctrine, 24);
                buf.writeCollection(h.broodReady, FriendlyByteBuf::writeVarInt);
                value.city.write(buf);
            },
            buf -> new SwarmCampaignStatePayload(buf.readUnsignedByte(), buf.readBoolean(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                    buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_TARGETS),
                            in -> new Target(in.readUUID(), in.readBlockPos(), in.readVarInt(), in.readVarInt())),
                    buf.readNullable(in -> in.readUUID()), buf.readNullable(in -> in.readUUID()),
                    buf.readNullable(in -> in.readBlockPos()), buf.readNullable(in -> in.readBlockPos()),
                    buf.readEnum(SwarmCampaignRequestPayload.Action.class), buf.readVarInt(),
                    new Horde(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(),
                            buf.readNullable(in -> in.readBlockPos()), buf.readNullable(in -> in.readUUID()),
                            buf.readNullable(in -> in.readBlockPos()), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                            buf.readUtf(24), buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 16), FriendlyByteBuf::readVarInt)),
                    CityFrontView.read(buf)));

    public SwarmCampaignStatePayload {
        targets = List.copyOf(targets);
        if (targets.size() > MAX_TARGETS) throw new IllegalArgumentException("Too many campaign targets");
    }

    @Override public Type<SwarmCampaignStatePayload> type() { return TYPE; }
}
