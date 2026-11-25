package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A bounded observation of actors and relationships, not a global species hierarchy. */
public record MindWeb(List<Node> nodes,List<Edge> edges,Strength strength,List<WingRoll> wings) implements CustomPacketPayload {
    public MindWeb(List<Node> nodes,List<Edge> edges,Strength strength){this(nodes,edges,strength,List.of());}
    /** Bodies, not command points. Strategic field bodies already belong to the strategic total. */
    public record Strength(int seen,boolean limited,int owned,int reserve,int away,int ready,int marching,int field,int wounded,List<Integer> special){
        public Strength{special=List.copyOf(special);}
        public Strength(int seen,boolean limited,int owned,int reserve,int away,int ready,int marching,int field,int wounded){
            this(seen,limited,owned,reserve,away,ready,marching,field,wounded,List.of());
        }
        public int horde(){return ready+marching+field+wounded;}
    }
    public MindWeb(List<Node> nodes,List<Edge> edges){this(nodes,edges,new Strength(0,false,-1,0,0,0,0,0,0));}
    public static final Type<MindWeb> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","mind_observation"));
    public static final StreamCodec<FriendlyByteBuf,MindWeb> CODEC=StreamCodec.of((buf,web)->web.write(buf),MindWeb::read);
    @Override public Type<MindWeb> type(){return TYPE;}
    public enum Query implements CustomPacketPayload {
        INSTANCE;
        public static final Type<Query> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","listen"));
        public static final StreamCodec<FriendlyByteBuf,Query> CODEC=StreamCodec.unit(INSTANCE);
        @Override public Type<Query> type(){return TYPE;}
    }
    public enum Mind { PROTOTYPE, BROOD_MOTHER, INDEPENDENT, EVOLVED, BROOD, ALPHA, SENSOR, RELAY, PACK, PREDATOR, INSTINCT }
    public enum Tie { DIRECT, DELEGATE, SIGNAL, BROOD, HUNT, ASSIMILATE }
    public record Node(UUID id,BlockPos pos,String name,Mind mind,long meals,boolean changing,int hp,int max,int organs,int mature,int entity,int group,String order,String species,String claim,int followers) {public boolean recruitable(){return claim.equals("ready");}}
    public record Edge(UUID from,UUID to,Tie tie) {}
    public static final MindWeb EMPTY=new MindWeb(List.of(),List.of());
    public MindWeb {nodes=List.copyOf(nodes);edges=List.copyOf(edges);wings=List.copyOf(wings);}
    public void write(FriendlyByteBuf b){
        b.writeCollection(nodes,(o,n)->{o.writeUUID(n.id);o.writeBlockPos(n.pos);o.writeUtf(n.name,128);o.writeEnum(n.mind);o.writeVarLong(n.meals);o.writeBoolean(n.changing);
            o.writeVarInt(n.hp);o.writeVarInt(n.max);o.writeVarInt(n.organs);o.writeVarInt(n.mature);o.writeVarInt(n.entity);o.writeByte(n.group);o.writeUtf(n.order,32);o.writeUtf(n.species,180);o.writeUtf(n.claim,24);o.writeVarInt(n.followers);});
        b.writeCollection(edges,(o,e)->{o.writeUUID(e.from);o.writeUUID(e.to);o.writeEnum(e.tie);});
        var s=strength;b.writeVarInt(s.seen);b.writeBoolean(s.limited);for(int n:new int[]{s.owned,s.reserve,s.away,s.ready,s.marching,s.field,s.wounded})b.writeVarInt(n);
        b.writeCollection(s.special,(out,n)->out.writeVarInt(n));
        b.writeCollection(wings,(out,wing)->wing.write(out));
    }
    public static MindWeb read(FriendlyByteBuf b){
        return new MindWeb(b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,65),o->new Node(o.readUUID(),o.readBlockPos(),o.readUtf(128),
                o.readEnum(Mind.class),o.readVarLong(),o.readBoolean(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readUnsignedByte(),o.readUtf(32),o.readUtf(180),o.readUtf(24),o.readVarInt())),
                 b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,96),o->new Edge(o.readUUID(),o.readUUID(),o.readEnum(Tie.class))),new Strength(b.readVarInt(),b.readBoolean(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,12),in->in.readVarInt())),b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,8),WingRoll::read));
    }
}
