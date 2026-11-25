package com.codex.blacklight.network;

import java.util.UUID;
import com.codex.blacklight.entity.MilitarySoldier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Read-only observation made by interacting with the actual soldier. */
public record SoldierFilePayload(int entity,UUID subject,int training,int composure,int pressure,boolean shaken,
        String decision,int rounds,int reserve,boolean reload,int companions,int intel,int age) implements CustomPacketPayload {
    public static final Type<SoldierFilePayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","personnel_file"));
    public static final StreamCodec<FriendlyByteBuf,SoldierFilePayload> CODEC=StreamCodec.of((b,p)->{
        b.writeVarInt(p.entity);b.writeUUID(p.subject);b.writeByte(p.training);b.writeByte(p.composure);b.writeByte(p.pressure);
        b.writeBoolean(p.shaken);b.writeUtf(p.decision,20);b.writeVarInt(p.rounds);b.writeVarInt(p.reserve);b.writeBoolean(p.reload);b.writeVarInt(p.companions);b.writeByte(p.intel);b.writeVarInt(p.age);
    },b->new SoldierFilePayload(b.readVarInt(),b.readUUID(),b.readUnsignedByte(),b.readUnsignedByte(),b.readUnsignedByte(),b.readBoolean(),b.readUtf(20),
            b.readVarInt(),b.readVarInt(),b.readBoolean(),b.readVarInt(),b.readUnsignedByte(),b.readVarInt()));
    public static SoldierFilePayload of(MilitarySoldier s,boolean reload){var t=s.temper();
        boolean sight=s.validTarget(s.getTarget())&&s.hasLineOfSight(s.getTarget());
        int age=sight?0:t.contactAge(s.level().getGameTime());
        var peers=new java.util.ArrayList<MilitarySoldier>();
        ((net.minecraft.server.level.ServerLevel)s.level()).getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(MilitarySoldier.class),s.getBoundingBox().inflate(9,4,9),
                ally->ally!=s&&ally.faction()==s.faction()&&ally.tacticsAvailable()&&s.hasLineOfSight(ally),peers,12);
        return new SoldierFilePayload(s.getId(),s.getUUID(),t.training,t.composure,t.pressure(),t.shaken(),t.decision(),s.magazineAmmo(),s.reserveAmmo(),reload,peers.size(),
                sight?1:age<0?0:t.relayed()?3:2,Math.max(0,age));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
