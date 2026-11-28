package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.BlockPos;

public record TheaterView(List<Post> posts,CensusAtlas atlas,List<Sector> policies,List<Trace> traces,Relief relief,List<Wing> wings,List<Station> stations,List<Population> population,List<Integer> hubStates) {
    public record Population(int x,int z,int homes,int local,int road,int camp,int removed,long food,long eaten,long missed){public int initial(){return homes+local+road+camp+removed;}}
    public record Wing(UUID id,UUID post,boolean fighter,boolean fleet,BlockPos berth,String status,UUID pilot,int hp,int max,boolean loaded){}
    public record Person(UUID id,String rank,String role,int grade,boolean present,int health,int max,int rounds,int reserve,String decision,BlockPos base,int leaf,UUID previous,List<String> career){
        public Person{career=career==null?List.of():List.copyOf(career);}
        public Person(UUID id,String rank,String role,int grade,boolean present,int health,int max,int rounds,int reserve,String decision,BlockPos base,int leaf,UUID previous){
            this(id,rank,role,grade,present,health,max,rounds,reserve,decision,base,leaf,previous,List.of());
        }
        void write(FriendlyByteBuf a){a.writeUUID(id);a.writeUtf(rank,20);a.writeUtf(role,24);a.writeByte(grade);a.writeBoolean(present);a.writeVarInt(health);a.writeVarInt(max);a.writeVarInt(rounds);a.writeVarInt(reserve);a.writeUtf(decision,24);a.writeNullable(base,(o,p)->o.writeBlockPos(p));a.writeVarInt(leaf);a.writeNullable(previous,(o,id)->o.writeUUID(id));a.writeCollection(career,(o,s)->o.writeUtf(s,64));}
        static Person read(FriendlyByteBuf a){return new Person(a.readUUID(),a.readUtf(20),a.readUtf(24),a.readByte(),a.readBoolean(),a.readVarInt(),a.readVarInt(),a.readVarInt(),a.readVarInt(),a.readUtf(24),a.readNullable(o->o.readBlockPos()),a.readVarInt(),a.readNullable(o->o.readUUID()),a.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,4),o->o.readUtf(64)));}
    }
    public record Billet(String duty,int authorized,int present,int unknown,int lost){}
    public record Station(UUID post,String service,List<Person> people,boolean escort,UUID escortPost,List<Billet> billets,UUID signed,UUID airframe,boolean automatic,long time,int hullReport,long hullTime){public Station{people=List.copyOf(people);billets=List.copyOf(billets);}}
    public Station station(UUID id){return stations.stream().filter(s->s.post.equals(id)).findFirst().orElse(null);}
    public TheaterView(List<Post> posts,CensusAtlas atlas,List<Sector> policies,List<Trace> traces,Relief relief){this(posts,atlas,policies,traces,relief,List.of(),List.of(),List.of(),List.of(0,0,0));}
    public TheaterView(List<Post> posts,CensusAtlas atlas,List<Sector> policies,List<Trace> traces,Relief relief,List<Wing> wings,List<Station> stations,List<Population> population){this(posts,atlas,policies,traces,relief,wings,stations,population,List.of(0,0,0));}
    public int hubControl(int hubId){return hubId>=0&&hubId<hubStates.size()?Math.clamp(hubStates.get(hubId),0,2):0;}
    public record Relief(int lots,BlockPos gate,BlockPos last,BlockPos to,int stage,int arrived,int lost,int food,int walls){
        public static final Relief NONE=new Relief(0,null,null,null,0,0,0,0,0);
    }
    public enum CivilRule { ROUTINE, HOME, CAMP, EVACUATE }
    public record Roll(int waiting,int moving,int arrived,int lost,int road,long time){}
    public record Sector(int x,int z,CivilRule rule,UUID post,UUID receiver,UUID fallback,int remaining,List<UUID> network,UUID npc,Roll roll){}
    public enum Source { STEPS, EYES, RELAY, INTAKE, FILE, FIELD }
    public enum Phase { MOVING, ARRIVED, NO_CAMP, FULL, NO_FOOD, ROAD, PLAN, CONTACT, CARRIER, NO_CONTACT }
    public record Trace(Source source,Phase phase,BlockPos at,BlockPos home,BlockPos goal,long time){}
    public record Post(UUID id,boolean watch,int leaf,int living,int available,int forward,int lost,int barriers,
                         int grade,String policy,List<Integer> staffed,int armor,int ammunition,int establishment,int built,int workState,int workMode,int wardPlan,
                         int campCapacity,int travelling,int arrived,boolean foodRequested,BlockPos nextDelivery,int fortBuilt,boolean crisis,
                         String strategy,String supplyState,int authorized,int pools) {
        public Post {
            staffed=List.copyOf(staffed);
            strategy=com.codex.blacklight.city.TheaterStrategyPlanner.normalizePriority(strategy);
            supplyState=com.codex.blacklight.city.TheaterStrategyPlanner.normalizeSupply(supplyState);
            authorized=Math.max(establishment,authorized);
            pools=Math.max(0,pools);
        }
        public Post(UUID id,boolean watch,int leaf,int living,int available,int forward,int lost,int barriers,
                    int grade,String policy,List<Integer> staffed,int armor,int ammunition,int establishment,int built,int workState,int workMode,int wardPlan,
                    int campCapacity,int travelling,int arrived,boolean foodRequested,BlockPos nextDelivery,int fortBuilt,boolean crisis,
                    String strategy,String supplyState) {
            this(id,watch,leaf,living,available,forward,lost,barriers,grade,policy,staffed,armor,ammunition,establishment,built,workState,workMode,wardPlan,
                    campCapacity,travelling,arrived,foodRequested,nextDelivery,fortBuilt,crisis,strategy,supplyState,establishment,0);
        }
        public Post(UUID id,boolean watch,int leaf,int living,int available,int forward,int lost,int barriers,
                    int grade,String policy,List<Integer> staffed,int armor,int ammunition,int establishment,int built,int workState,int workMode,int wardPlan,
                    int campCapacity,int travelling,int arrived,boolean foodRequested,BlockPos nextDelivery,int fortBuilt,boolean crisis) {
            this(id,watch,leaf,living,available,forward,lost,barriers,grade,policy,staffed,armor,ammunition,establishment,built,workState,workMode,wardPlan,
                    campCapacity,travelling,arrived,foodRequested,nextDelivery,fortBuilt,crisis,"DEFEND_BASE","HEALTHY",establishment,0);
        }
    }
    public static final TheaterView EMPTY=new TheaterView(List.of(),CensusAtlas.EMPTY,List.of(),List.of(),Relief.NONE);
    public TheaterView {posts=List.copyOf(posts);policies=List.copyOf(policies);traces=List.copyOf(traces);wings=List.copyOf(wings);stations=List.copyOf(stations);population=List.copyOf(population);hubStates=hubStates==null?List.of(0,0,0):List.copyOf(hubStates);}
    public void write(FriendlyByteBuf b){
        b.writeCollection(population,(o,p)->{o.writeInt(p.x);o.writeInt(p.z);for(int n:new int[]{p.homes,p.local,p.road,p.camp,p.removed})o.writeVarInt(n);o.writeVarLong(p.food);o.writeVarLong(p.eaten);o.writeVarLong(p.missed);});
        b.writeCollection(posts,(o,p)->{o.writeUUID(p.id);o.writeBoolean(p.watch);o.writeVarInt(p.leaf);o.writeVarInt(p.living);
            o.writeVarInt(p.available);o.writeVarInt(p.forward);o.writeVarInt(p.lost);o.writeVarInt(p.barriers);o.writeVarInt(p.grade);
            o.writeUtf(p.policy,16);o.writeCollection(p.staffed,(out,n)->out.writeVarInt(n));o.writeVarInt(p.armor);o.writeVarInt(p.ammunition);o.writeVarInt(p.establishment);
            o.writeByte(p.built);o.writeByte(p.workState);o.writeByte(p.workMode);o.writeByte(p.wardPlan);
             o.writeVarInt(p.campCapacity);o.writeVarInt(p.travelling);o.writeVarInt(p.arrived);o.writeBoolean(p.foodRequested);o.writeNullable(p.nextDelivery,(out,v)->out.writeBlockPos(v));o.writeVarInt(p.fortBuilt);o.writeBoolean(p.crisis);o.writeUtf(p.strategy,24);o.writeUtf(p.supplyState,24);o.writeVarInt(p.authorized);o.writeVarInt(p.pools);});atlas.write(b);
        b.writeCollection(policies,(o,s)->{o.writeInt(s.x);o.writeInt(s.z);o.writeEnum(s.rule);o.writeUUID(s.post);o.writeNullable(s.receiver,(out,id)->out.writeUUID(id));o.writeNullable(s.fallback,(out,id)->out.writeUUID(id));o.writeVarInt(s.remaining);o.writeCollection(s.network,(buf,id)->buf.writeUUID(id));o.writeNullable(s.npc,(buf,id)->buf.writeUUID(id));var r=s.roll;for(int n:new int[]{r.waiting,r.moving,r.arrived,r.lost,r.road})o.writeVarInt(n);o.writeVarLong(r.time);});
        b.writeCollection(traces,(o,t)->{o.writeEnum(t.source);o.writeEnum(t.phase);o.writeBlockPos(t.at);o.writeNullable(t.home,(out,v)->out.writeBlockPos(v));o.writeNullable(t.goal,(out,v)->out.writeBlockPos(v));o.writeVarLong(t.time);});
        b.writeVarInt(relief.lots);for(var pos:new BlockPos[]{relief.gate,relief.last,relief.to})b.writeNullable(pos,(out,v)->out.writeBlockPos(v));
        for(int n:new int[]{relief.stage,relief.arrived,relief.lost,relief.food,relief.walls})b.writeVarInt(n);
        b.writeCollection(wings,(o,v)->{o.writeUUID(v.id);o.writeUUID(v.post);o.writeBoolean(v.fighter);o.writeBoolean(v.fleet);o.writeBlockPos(v.berth);o.writeUtf(v.status,12);o.writeNullable(v.pilot,(b1,id)->b1.writeUUID(id));o.writeVarInt(v.hp);o.writeVarInt(v.max);o.writeBoolean(v.loaded);});
        b.writeCollection(stations,(o,s)->{o.writeUUID(s.post);o.writeUtf(s.service,12);o.writeCollection(s.people,(a,p)->p.write(a));o.writeBoolean(s.escort);o.writeNullable(s.escortPost,(a,id)->a.writeUUID(id));o.writeCollection(s.billets,(a,v)->{a.writeUtf(v.duty,12);a.writeVarInt(v.authorized);a.writeVarInt(v.present);a.writeVarInt(v.unknown);a.writeVarInt(v.lost);});o.writeNullable(s.signed,(a,id)->a.writeUUID(id));o.writeNullable(s.airframe,(a,id)->a.writeUUID(id));o.writeBoolean(s.automatic);o.writeLong(s.time);o.writeVarInt(s.hullReport);o.writeLong(s.hullTime);});
        b.writeCollection(hubStates,(o,n)->o.writeByte(n));
    }
    public static TheaterView read(FriendlyByteBuf b){
        var pop=b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,64),o->new Population(o.readInt(),o.readInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarLong(),o.readVarLong(),o.readVarLong()));
        return new TheaterView(b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,96),o->new Post(o.readUUID(),o.readBoolean(),
                o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readUtf(16),
                o.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,7),s->s.readVarInt()),o.readVarInt(),o.readVarInt(),o.readVarInt(),
                 o.readUnsignedByte(),o.readUnsignedByte(),o.readUnsignedByte(),o.readUnsignedByte(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readBoolean(),o.readNullable(in->in.readBlockPos()),o.readVarInt(),o.readBoolean(),o.readUtf(24),o.readUtf(24),o.readVarInt(),o.readVarInt())),CensusAtlas.read(b),
                  b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,288),o->new Sector(o.readInt(),o.readInt(),o.readEnum(CivilRule.class),o.readUUID(),o.readNullable(in->in.readUUID()),o.readNullable(in->in.readUUID()),o.readVarInt(),o.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,32),in->in.readUUID()),o.readNullable(in->in.readUUID()),new Roll(o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarLong()))),
                b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,64),o->new Trace(o.readEnum(Source.class),o.readEnum(Phase.class),o.readBlockPos(),o.readNullable(in->in.readBlockPos()),o.readNullable(in->in.readBlockPos()),o.readVarLong())),
                 new Relief(b.readVarInt(),b.readNullable(in->in.readBlockPos()),b.readNullable(in->in.readBlockPos()),b.readNullable(in->in.readBlockPos()),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt()),
                  b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,128),o->new Wing(o.readUUID(),o.readUUID(),o.readBoolean(),o.readBoolean(),o.readBlockPos(),o.readUtf(12),o.readNullable(in->in.readUUID()),o.readVarInt(),o.readVarInt(),o.readBoolean())),
                     b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,96),o->new Station(o.readUUID(),o.readUtf(12),o.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,64),Person::read),o.readBoolean(),o.readNullable(a->a.readUUID()),o.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,3),a->new Billet(a.readUtf(12),a.readVarInt(),a.readVarInt(),a.readVarInt(),a.readVarInt())),o.readNullable(a->a.readUUID()),o.readNullable(a->a.readUUID()),o.readBoolean(),o.readLong(),o.readVarInt(),o.readLong())),pop,
                     b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,8),in->(int)in.readUnsignedByte()));
    }
}
