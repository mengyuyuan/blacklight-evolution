package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

/** Positions are world X/Z. Negative stock means that the place has not been surveyed. */
public record CityFrontView(List<Marker> markers,List<Route> routes,List<Force> forces,List<Report> reports,
                           List<Chain> chains,List<Garrison> garrisons,Briefing chapter,List<Community> communities,TheaterView theater) {
    public enum Kind { ARMY_BASE, WATCH_BASE, ARMY_ORDER, WATCH_ORDER, UNKNOWN_ORDER, ARMY_POST, WATCH_POST, HIVE, DEPOT, TRUCK, DETACHMENT, OCCUPATION, SWARM_UNIT }
    public enum Transit { NONE, WAITING, OUTBOUND, RETURNING, UNLOADED, BLOCKED, LOST, REMOTE, NO_DRIVER, FULL, DIVERTED, PAUSED, MOVING_DEPOT, RETIRING }
    public enum Event { DEPARTED, DELIVERED, REROUTED, RETURNED, TRUCK_LOST, REPLACED, CAPTURED, COUNTERATTACK, RECLAIMED, REPULSED,
        STOP_REMOVED, DEPOT_MOVED, SERVICE_PAUSED, SERVICE_RESUMED, ROUTE_RETIRED, GARRISON_SET, GARRISON_HELD,
        ARMY_ESCORT, ARMY_HOLD, ARMY_AID, WATCH_SCREEN, WATCH_FALLBACK, SWARM_SCOUT, SWARM_SHELTER, SWARM_MUSTER,
        CIVIL_PROTECTION, VEHICLE_ASSIGNED, ARMY_FALLBACK, RECOVERY_REQUEST, CLINIC_REQUEST, MOBILIZED, WALL_CONTACT, CLEARANCE,
        RECON_SENT, RECON_REPORT, SWEEP_SENT, SOURCE_CLEARED, WARD_OPEN, CORDON_OPEN, WARD_LAPSED, SOURCE_SIGHTED, SQUAD_SENT, SQUAD_END }
    public enum Intent { HOLD, ESCORT, AID, SCREEN, FALLBACK, SCOUT, SHELTER, MUSTER, PROTECT, RECOVER, TRIAGE, CLEAR, AIR_WATCH, FIRE_SUPPORT }
    public record Community(UUID post,int residents,int hungry,int sheltering,String vehicle,int supplies) {}
    public record Chain(UUID post,boolean infected,UUID chief,UUID captain,int followers,Intent intent,BlockPos goal,
                        String chiefName,String captainName,boolean acting) {}
    public record Garrison(UUID post,BlockPos pos,int ranks,boolean canStation) {}
    public record Briefing(String step,BlockPos goal,int progress,int required) {
        public static final Briefing NONE=new Briefing("",null,0,0);
    }
    public record Report(Event event,BlockPos from,BlockPos to,int amount,long time,int side) {
        public Report(Event event,BlockPos from,BlockPos to,int amount,long time){this(event,from,to,amount,time,0);}
    }
    public record Force(UUID order,BlockPos from,BlockPos at,BlockPos to,int strength,boolean guarding,String mandate){
        public Force(UUID order,BlockPos from,BlockPos at,BlockPos to,int strength,boolean guarding){
            this(order,from,at,to,strength,guarding,"march");
        }
    }
    public record Route(UUID fleet, List<UUID> posts, BlockPos depot, BlockPos truck, BlockPos destination,
                        int depotStock,int cargo,int delivered,int lostCargo,Transit transit,BlockPos reliefFrom,BlockPos reliefTo,
                        UUID id,boolean paused,boolean retiring,boolean moving,boolean manageable){}
    public record Marker(Kind kind, UUID id, BlockPos pos, int strength, int hostile, int stock, int losses,
                         boolean targetable, boolean withdrawing,boolean occupied) {
        public Marker(Kind k,UUID id,BlockPos p,int strength,int hostile,int stock,int losses,boolean targetable,boolean withdrawing){
            this(k,id,p,strength,hostile,stock,losses,targetable,withdrawing,false);
        }
    }
    public static final CityFrontView EMPTY = new CityFrontView(List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),Briefing.NONE,List.of(),TheaterView.EMPTY);
    public CityFrontView { markers=List.copyOf(markers);routes=List.copyOf(routes);forces=List.copyOf(forces);reports=List.copyOf(reports);
        chains=List.copyOf(chains);garrisons=List.copyOf(garrisons);communities=List.copyOf(communities); }
    public Route route(Marker m){
        if(m!=null&&m.id!=null)for(var r:routes)if(r.fleet.equals(m.id)||r.posts.contains(m.id))return r;
        return routes.size()==1?routes.getFirst():null;
    }
    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(markers, (b, m) -> {
            b.writeEnum(m.kind); b.writeNullable(m.id, (out,id)->out.writeUUID(id)); b.writeBlockPos(m.pos);
            b.writeVarInt(m.strength); b.writeVarInt(m.hostile); b.writeVarInt(m.stock); b.writeVarInt(m.losses);
            b.writeBoolean(m.targetable); b.writeBoolean(m.withdrawing);b.writeBoolean(m.occupied);
        });
        buf.writeCollection(routes,(b,r)->{b.writeUUID(r.fleet);b.writeCollection(r.posts,(out,id)->out.writeUUID(id));
            b.writeBlockPos(r.depot);b.writeBlockPos(r.truck);b.writeNullable(r.destination,(out,p)->out.writeBlockPos(p));
            b.writeVarInt(r.depotStock);b.writeVarInt(r.cargo);b.writeVarInt(r.delivered);b.writeVarInt(r.lostCargo);b.writeEnum(r.transit);
            b.writeNullable(r.reliefFrom,(out,p)->out.writeBlockPos(p));b.writeNullable(r.reliefTo,(out,p)->out.writeBlockPos(p));
            b.writeUUID(r.id);b.writeBoolean(r.paused);b.writeBoolean(r.retiring);b.writeBoolean(r.moving);b.writeBoolean(r.manageable);});
        buf.writeCollection(forces,(b,f)->{b.writeUUID(f.order);b.writeBlockPos(f.from);b.writeBlockPos(f.at);b.writeBlockPos(f.to);
            b.writeVarInt(f.strength);b.writeBoolean(f.guarding);b.writeUtf(f.mandate==null?"march":f.mandate,24);});
        buf.writeCollection(reports,(b,r)->{b.writeEnum(r.event);b.writeBlockPos(r.from);b.writeBlockPos(r.to);b.writeVarInt(r.amount);b.writeVarLong(r.time);b.writeByte(r.side);});
        buf.writeCollection(chains,(b,c)->{b.writeUUID(c.post);b.writeBoolean(c.infected);b.writeUUID(c.chief);b.writeUUID(c.captain);
            b.writeVarInt(c.followers);b.writeEnum(c.intent);b.writeBlockPos(c.goal);b.writeUtf(c.chiefName,128);b.writeUtf(c.captainName,128);b.writeBoolean(c.acting);});
        buf.writeCollection(garrisons,(b,o)->{b.writeUUID(o.post);b.writeBlockPos(o.pos);b.writeVarInt(o.ranks);b.writeBoolean(o.canStation);});
        buf.writeUtf(chapter.step,40);buf.writeNullable(chapter.goal,(out,p)->out.writeBlockPos(p));buf.writeVarInt(chapter.progress);buf.writeVarInt(chapter.required);
        buf.writeCollection(communities,(b,c)->{b.writeUUID(c.post);b.writeVarInt(c.residents);b.writeVarInt(c.hungry);
            b.writeVarInt(c.sheltering);b.writeUtf(c.vehicle,32);b.writeVarInt(c.supplies);});
        theater.write(buf);
    }
    public static CityFrontView read(FriendlyByteBuf buf) {
        return new CityFrontView(buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 6200),
                b -> new Marker(b.readEnum(Kind.class), b.readNullable(in->in.readUUID()), b.readBlockPos(),
                        b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readBoolean(),b.readBoolean())),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,8),b->new Route(b.readUUID(),
                        b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,4),in->in.readUUID()),b.readBlockPos(),b.readBlockPos(),
                        b.readNullable(in->in.readBlockPos()),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readEnum(Transit.class),
                        b.readNullable(in->in.readBlockPos()),b.readNullable(in->in.readBlockPos()),b.readUUID(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean())),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,4),b->new Force(b.readUUID(),b.readBlockPos(),b.readBlockPos(),b.readBlockPos(),b.readVarInt(),b.readBoolean(),b.readUtf(24))),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,16),b->new Report(b.readEnum(Event.class),b.readBlockPos(),b.readBlockPos(),b.readVarInt(),b.readVarLong(),b.readUnsignedByte())),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,64),b->new Chain(b.readUUID(),b.readBoolean(),b.readUUID(),b.readUUID(),
                        b.readVarInt(),b.readEnum(Intent.class),b.readBlockPos(),b.readUtf(128),b.readUtf(128),b.readBoolean())),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,2048),b->new Garrison(b.readUUID(),b.readBlockPos(),b.readVarInt(),b.readBoolean())),
                new Briefing(buf.readUtf(40),buf.readNullable(in->in.readBlockPos()),buf.readVarInt(),buf.readVarInt()),
                buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,32),b->new Community(b.readUUID(),b.readVarInt(),b.readVarInt(),
                        b.readVarInt(),b.readUtf(32),b.readVarInt())),TheaterView.read(buf));
    }
}
