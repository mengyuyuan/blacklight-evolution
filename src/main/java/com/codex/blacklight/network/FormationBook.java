package com.codex.blacklight.network;

import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A single selected battalion. A paper slot conveys no intelligence about the actual vehicle. */
public record FormationBook(UUID post,int battalion,Kit kit,List<Hull> hulls,int ready,int deployed,
                            int nextKit,int exchanged) implements CustomPacketPayload {
    public enum Type { APC,TANK,AA,SPG,AIR,TRUCK,HUMVEE,GUN,HELI,RECON_UAV,STRIKE_UAV }
    public enum Station { PAPER,DEPOT,ASSIGNED,FIELD,PARKED,UNKNOWN,LOST }
    public enum Kit {
        ARMOR(Type.TANK,Type.TANK,Type.TANK,Type.TANK,Type.APC,Type.APC),
        MOTOR(Type.APC,Type.APC,Type.APC,Type.APC), GUNS(Type.SPG,Type.SPG,Type.APC), SUPPORT(Type.AA,Type.AA,Type.APC,Type.AIR);
        public final List<Type> slots;
        Kit(Type... slots){this.slots=List.of(slots);}
        public static Kit ofPackage(int id){return values()[id%4];}
    }
    public record Hull(int serial,Type kind,Station state,int hp,int max,int rounds,int crew,UUID body){}
    public FormationBook{hulls=List.copyOf(hulls);}
    public static final CustomPacketPayload.Type<FormationBook> TYPE=new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","formation_book"));
    public static final StreamCodec<FriendlyByteBuf,FormationBook> CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.post);b.writeVarInt(p.battalion);b.writeEnum(p.kit);
        b.writeCollection(p.hulls,(o,h)->{o.writeVarInt(h.serial);o.writeEnum(h.kind);o.writeEnum(h.state);o.writeVarInt(h.hp);o.writeVarInt(h.max);
            o.writeVarInt(h.rounds);o.writeVarInt(h.crew);o.writeNullable(h.body,(buf,id)->buf.writeUUID(id));});
        b.writeVarInt(p.ready);b.writeVarInt(p.deployed);b.writeByte(p.nextKit);b.writeVarInt(p.exchanged);
    },b->new FormationBook(b.readUUID(),b.readVarInt(),b.readEnum(Kit.class),
            b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,16),o->new Hull(o.readVarInt(),o.readEnum(Type.class),o.readEnum(Station.class),
                    o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readNullable(buf->buf.readUUID()))),b.readVarInt(),b.readVarInt(),b.readByte(),b.readVarInt()));
    @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type(){return TYPE;}

    public record Query(UUID post,int battalion,int kit) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Query> TYPE=new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","formation_query"));
        public static final StreamCodec<FriendlyByteBuf,Query> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.post);b.writeVarInt(p.battalion);b.writeByte(p.kit);},
                b->new Query(b.readUUID(),b.readVarInt(),b.readByte()));
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
}
