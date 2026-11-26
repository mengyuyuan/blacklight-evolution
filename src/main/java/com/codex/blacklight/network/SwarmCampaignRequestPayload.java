package com.codex.blacklight.network;

import com.codex.blacklight.city.SwarmCampaignSystem;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public record SwarmCampaignRequestPayload(Action action, int group, @Nullable UUID operation,@Nullable net.minecraft.core.BlockPos sector,@Nullable UUID receiver)
        implements CustomPacketPayload {
    public SwarmCampaignRequestPayload(Action action,int group,UUID operation){this(action,group,operation,null);}
    public SwarmCampaignRequestPayload(Action action,int group,UUID operation,net.minecraft.core.BlockPos sector){this(action,group,operation,sector,null);}
    public enum Action {
        REFRESH, GATHER, AUTO_ON, AUTO_OFF, CALL, DISPATCH_SQUAD, DISPATCH_HOST, RECALL_SQUAD, RECALL_HOST,
        HORDE_LINK, HORDE_UNLINK, HORDE_VANGUARD, HORDE_MARCH, HORDE_RALLY, HORDE_RECALL, CITY_MAP, HORDE_HALF, HORDE_GUARD,
        ROUTE_PAUSE, ROUTE_RESUME, ROUTE_REMOVE_POST, ROUTE_MOVE_DEPOT, ROUTE_RETIRE,
        STATION_ONE, STATION_SQUAD, STATION_COMPANY, HQ_AUTO,HQ_HOLD,HQ_RELIEF,HQ_CLEAR,HORDE_ELITES,HQ_WORKS,
        ARMY_DESK, MILITARY_ATLAS, PERSONAL_ATLAS, HQ_WARD, HQ_RECON, HQ_SWEEP,
        CIVIL_ROUTINE,CIVIL_HOME,CIVIL_CAMP,CIVIL_EVACUATE,CIVIL_RATIONS,TRACE_SCOUT,HQ_OUTSIDE,HQ_REROUTE,HQ_RETURN,CIVIL_FALLBACK,HQ_AIR,HQ_COVER,HQ_GUNS,CIVIL_CAMP_PAIR,CIVIL_EVAC_PAIR,CIVIL_MORE,CIVIL_NETWORK,
        HORDE_DOCTRINE_OVERWHELM, HORDE_DOCTRINE_STARVE, HORDE_DOCTRINE_CONSOLIDATE, HORDE_REROUTE
    }

    public static final Type<SwarmCampaignRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "swarm_campaign_request"));
    public static final StreamCodec<FriendlyByteBuf, SwarmCampaignRequestPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeEnum(value.action);
                buf.writeByte(value.group);
                buf.writeNullable(value.operation, (out, id) -> out.writeUUID(id));
                buf.writeNullable(value.sector,(out,at)->out.writeBlockPos(at));
                buf.writeNullable(value.receiver,(out,id)->out.writeUUID(id));
            },
            buf -> new SwarmCampaignRequestPayload(buf.readEnum(Action.class), buf.readUnsignedByte(),
                    buf.readNullable(in -> in.readUUID()),buf.readNullable(in->in.readBlockPos()),buf.readNullable(in->in.readUUID())));

    public void handle(ServerPlayer player) {
        if (group >= 1 && group <= 4)
            PacketDistributor.sendToPlayer(player, SwarmCampaignSystem.control(player, this));
    }

    @Override public Type<SwarmCampaignRequestPayload> type() { return TYPE; }
}
