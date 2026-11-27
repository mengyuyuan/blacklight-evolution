package com.codex.blacklight.city;

import com.codex.blacklight.network.CityFrontView.Transit;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;

/** A dimension's supply line. Each post keeps the original teams, including the IDs of confirmed losses. */
final class DistrictCampaign {
    static final int LOAD = 8, MAX_POSTS=4;
    static final class Post {
        final UUID id;
        final BlockPos box;
        final boolean watch;
        final Set<UUID> guards = new LinkedHashSet<>(), raiders = new LinkedHashSet<>(), lost = new LinkedHashSet<>();
        final Set<UUID> mobileSquad = new LinkedHashSet<>();
        final Map<UUID,Boolean> campBeds=new LinkedHashMap<>(); // false while walking, true after physical arrival
        int stock = -1, delivered, retreat, hunger, pendingSiegeDrain;
        FieldDirective human, swarm;
        int residents, waiting, sheltered, serviceStock;
        int ward;
        long wardAt=-1,civicQuietUntil;
        int promisedMeals(){return (int)campBeds.values().stream().filter(v->!v).count();}
        boolean residentsIssued;
        boolean staffConfirmed;
        int shelterRotation=-1,missingMaterial;
        String service="";UUID specialist,lastAirSigner,lastAirframe;long airOrderAt=-1;boolean automaticAir,escortRegistered;
        final Map<UUID,BlockPos> aircraft=new LinkedHashMap<>();
        BlockPos reliefPad;
        UUID reliefPlane;
        final List<BlockPos> extraReliefPads = new ArrayList<>();
        final Map<BlockPos, UUID> extraReliefPlanes = new LinkedHashMap<>();
        BlockPos defenseStakeStart, defenseStakeEnd;
        final Map<UUID,UUID> pilots=new HashMap<>();final ServiceCompany company=new ServiceCompany();
        UUID support;
        String equipment="";
        long censusAt=Long.MIN_VALUE;
        Post(UUID id, BlockPos box, boolean watch) { this.id=id; this.box=box.immutable(); this.watch=watch; }
        int living(Set<UUID> ids) { return (int)ids.stream().filter(id -> !lost.contains(id)).count(); }
        int need() {
            if (stock < 0 || living(guards) == 0 || retreat > 0) return 0;
            return Math.max(0, LOAD + Math.min(LOAD, living(raiders) + hunger / 60 + Math.max(waiting,campBeds.size())) - stock);
        }
        CompoundTag save() {
            var t = new CompoundTag(); t.putUUID("id",id); t.putLong("box",box.asLong()); t.putBoolean("watch",watch);
            t.put("guards",ids(guards)); t.put("raiders",ids(raiders)); t.put("lost",ids(lost));
            t.put("mobileSquad",ids(mobileSquad));
            var camp=new CompoundTag();campBeds.forEach((id,arrived)->camp.putBoolean(id.toString(),arrived));t.put("civilCamp",camp);t.putLong("civicQuietUntil",civicQuietUntil);
            t.putInt("stock",stock); t.putInt("delivered",delivered); t.putInt("retreat",retreat); t.putInt("hunger",hunger);
            if(pendingSiegeDrain>0)t.putInt("pendingSiegeDrain",pendingSiegeDrain);
            if(human!=null)t.put("humanCommand",human.save());
            if(swarm!=null)t.put("swarmCommand",swarm.save());
            t.putBoolean("residentsIssued",residentsIssued);
            t.putBoolean("staffConfirmed",staffConfirmed);
            t.putInt("shelterRotation",shelterRotation);t.putInt("missingMaterial",missingMaterial);
            t.putString("service",service);t.putBoolean("escortRegistered",escortRegistered);if(specialist!=null)t.putUUID("specialist",specialist);
            var frames=new CompoundTag();aircraft.forEach((id,p)->frames.putLong(id.toString(),p.asLong()));t.put("airframes",frames);
            if(reliefPad!=null)t.putLong("reliefPad",reliefPad.asLong());if(reliefPlane!=null)t.putUUID("reliefPlane",reliefPlane);
            if(!extraReliefPads.isEmpty())t.putLongArray("extraReliefPads",extraReliefPads.stream().mapToLong(BlockPos::asLong).toArray());
            if(!extraReliefPlanes.isEmpty()){var ep=new CompoundTag();extraReliefPlanes.forEach((pad,plane)->ep.putUUID(Long.toString(pad.asLong()),plane));t.put("extraReliefPlanes",ep);}
            if(defenseStakeStart!=null&&defenseStakeEnd!=null){t.putLong("stakeA",defenseStakeStart.asLong());t.putLong("stakeB",defenseStakeEnd.asLong());}
            var crew=new CompoundTag();pilots.forEach((id,who)->crew.putUUID(id.toString(),who));t.put("pilots",crew);t.put("company",company.save());
            if(lastAirSigner!=null){t.putUUID("airSigner",lastAirSigner);t.putUUID("airframe",lastAirframe);t.putLong("airTime",airOrderAt);t.putBoolean("autoAir",automaticAir);}
            return t;
        }
        static Post read(CompoundTag t) {
            var p=new Post(t.getUUID("id"),BlockPos.of(t.getLong("box")),t.getBoolean("watch"));
            readIds(t,"guards",p.guards); readIds(t,"raiders",p.raiders); readIds(t,"lost",p.lost);
            readIds(t,"mobileSquad",p.mobileSquad);
            var camp=t.getCompound("civilCamp");for(String id:camp.getAllKeys())p.campBeds.put(UUID.fromString(id),camp.getBoolean(id));p.civicQuietUntil=t.getLong("civicQuietUntil");
            p.stock=t.getInt("stock"); p.delivered=t.getInt("delivered"); p.retreat=t.getInt("retreat"); p.hunger=t.getInt("hunger");
            p.pendingSiegeDrain=Math.max(0,t.getInt("pendingSiegeDrain"));
            p.human=FieldDirective.load(t.getCompound("humanCommand"));
            p.swarm=FieldDirective.load(t.getCompound("swarmCommand"));
            p.residentsIssued=t.getBoolean("residentsIssued");
            p.staffConfirmed=t.getBoolean("staffConfirmed");
            p.shelterRotation=t.contains("shelterRotation")?t.getInt("shelterRotation"):0;p.missingMaterial=t.getInt("missingMaterial");
            p.service=t.getString("service");p.escortRegistered=t.getBoolean("escortRegistered");if(t.hasUUID("specialist"))p.specialist=t.getUUID("specialist");
            var frames=t.getCompound("airframes");for(String id:frames.getAllKeys())p.aircraft.put(UUID.fromString(id),BlockPos.of(frames.getLong(id)));
            if(t.contains("reliefPad",4))p.reliefPad=BlockPos.of(t.getLong("reliefPad"));if(t.hasUUID("reliefPlane"))p.reliefPlane=t.getUUID("reliefPlane");
            for(long lp:t.getLongArray("extraReliefPads"))p.extraReliefPads.add(BlockPos.of(lp));
            var ep=t.getCompound("extraReliefPlanes");for(String k:ep.getAllKeys())if(ep.hasUUID(k))p.extraReliefPlanes.put(BlockPos.of(Long.parseLong(k)),ep.getUUID(k));
            if(t.contains("stakeA",4)&&t.contains("stakeB",4)){p.defenseStakeStart=BlockPos.of(t.getLong("stakeA"));p.defenseStakeEnd=BlockPos.of(t.getLong("stakeB"));}
            var crew=t.getCompound("pilots");for(String id:crew.getAllKeys())if(crew.hasUUID(id))p.pilots.put(UUID.fromString(id),crew.getUUID(id));p.company.load(t.getCompound("company"));
            if(t.hasUUID("airSigner")&&t.hasUUID("airframe")){p.lastAirSigner=t.getUUID("airSigner");p.lastAirframe=t.getUUID("airframe");p.airOrderAt=t.getLong("airTime");p.automaticAir=t.getBoolean("autoAir");}
            return p;
        }
    }
    BlockPos depot;
    final UUID id;
    UUID manager;
    boolean paused, retiring;
    BlockPos movingTo;
    int trip, deliveredTotal;
    UUID requestedPost;
    UUID truck, driver, fleet;
    final List<Post> posts = new ArrayList<>(2);
    BlockPos position;
    UUID target;
    UUID relief, donor, recipient;
    boolean returning, destroyed;
    boolean natural,civilianSupply,headquarters;
    long replaceAfter;
    int cargo, ammoCargo, ammoSourceTheater = -1, depotStock, lostCargo, pendingDepotDrain;
    long lastTick=Long.MIN_VALUE;
    Transit transit=Transit.WAITING;
    // While offscreen this tag, including passengers and carried supplies, owns the vehicle.
    CompoundTag travellingBody;
    DistrictCampaign(BlockPos depot, UUID truck, UUID driver, UUID fleet, BlockPos position) {
        this(depot,truck,driver,fleet,position,fleet);
    }
    private DistrictCampaign(BlockPos depot, UUID truck, UUID driver, UUID fleet, BlockPos position,UUID id) {
        this.depot=depot.immutable(); this.truck=truck; this.driver=driver; this.fleet=fleet; this.position=position.immutable();
        this.id=id;
    }
    Post post(UUID id) { return posts.stream().filter(p->p.id.equals(id)).findFirst().orElse(null); }
    int demand(MilitaryCampaignData data,Post p){
        int ordinary=p.need();
        if(!civilianSupply||p.retreat>0||p.living(p.guards)==0||p.stock<0)return ordinary;
        long district=DistrictTerritory.cell(p.box);
        int household=data.households.nextMealShortfall(district,DistrictTerritory.cell(depot)!=district?512:LOAD);
        return household==0?ordinary:Math.max(ordinary,Math.max(0,LOAD+p.promisedMeals()+household-p.stock));
    }
    Post choose(MilitaryCampaignData data) { return posts.stream().filter(p->!data.occupied(p.box)&&demand(data,p)>0).max(Comparator.<Post>comparingInt(p->demand(data,p))
            .thenComparingInt(p->-p.delivered)).orElse(null); }
    Post dispatchChoice(MilitaryCampaignData data) {
        var preferred=post(requestedPost);
        return preferred!=null&&!data.occupied(preferred.box)&&demand(data,preferred)>0?preferred:choose(data);
    }
    BlockPos goal() { var p=post(target); return returning ? depot : movingTo!=null ? movingTo : p==null ? null : p.box; }
    CompoundTag save() {
        var t=new CompoundTag(); t.putUUID("truck",truck); t.putUUID("driver",driver); t.putUUID("fleet",fleet);
        t.putUUID("routeId",id);if(manager!=null)t.putUUID("manager",manager);
        t.putBoolean("paused",paused);t.putBoolean("retiring",retiring);t.putInt("trip",trip);t.putInt("deliveredTotal",deliveredTotal);
        if(requestedPost!=null)t.putUUID("requestedPost",requestedPost);
        if(movingTo!=null)t.putLong("movingTo",movingTo.asLong());
        t.putLong("depot",depot.asLong()); t.putLong("pos",position.asLong()); t.putLong("tick",lastTick);
        if(target!=null)t.putUUID("target",target);
        if(relief!=null){t.putUUID("relief",relief);t.putUUID("donor",donor);t.putUUID("recipient",recipient);}
        if(travellingBody!=null)t.put("body",travellingBody.copy());
        t.putBoolean("returning",returning); t.putBoolean("destroyed",destroyed); t.putInt("cargo",cargo);
        if(ammoCargo>0){
            t.putInt("ammoCargo",ammoCargo);
            if(ammoSourceTheater>=0)t.putInt("ammoSourceTheater",ammoSourceTheater);
        }
        if(pendingDepotDrain>0)t.putInt("pendingDepotDrain",pendingDepotDrain);
        t.putBoolean("natural",natural);t.putBoolean("civilianSupply",civilianSupply);t.putLong("replaceAfter",replaceAfter);
        t.putBoolean("headquarters",headquarters);
        t.putInt("stock",depotStock); t.putInt("lostCargo",lostCargo); t.putString("status",transit.name());
        var rows=new ListTag(); posts.forEach(p->rows.add(p.save())); t.put("posts",rows); return t;
    }
    static DistrictCampaign load(CompoundTag t) {
        if(!t.hasUUID("truck")||!t.hasUUID("driver")||!t.hasUUID("fleet"))return null;
        var c=new DistrictCampaign(BlockPos.of(t.getLong("depot")),t.getUUID("truck"),t.getUUID("driver"),
                t.getUUID("fleet"),BlockPos.of(t.getLong("pos")),t.hasUUID("routeId")?t.getUUID("routeId"):t.getUUID("fleet"));
        for(var entry:t.getList("posts",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)entry;
            if(c.posts.size()<MAX_POSTS && row.hasUUID("id") && c.post(row.getUUID("id"))==null)c.posts.add(Post.read(row));
        }
        if(t.hasUUID("target"))c.target=t.getUUID("target");
        if(t.hasUUID("manager"))c.manager=t.getUUID("manager");
        c.paused=t.getBoolean("paused");c.retiring=t.getBoolean("retiring");c.trip=t.getInt("trip");
        c.deliveredTotal=t.contains("deliveredTotal")?t.getInt("deliveredTotal"):c.posts.stream().mapToInt(p->p.delivered).sum();
        if(t.hasUUID("requestedPost"))c.requestedPost=t.getUUID("requestedPost");
        if(t.contains("movingTo",Tag.TAG_LONG))c.movingTo=BlockPos.of(t.getLong("movingTo"));
        if(t.hasUUID("relief")&&t.hasUUID("donor")&&t.hasUUID("recipient")){
            c.relief=t.getUUID("relief");c.donor=t.getUUID("donor");c.recipient=t.getUUID("recipient");
        }
        if(t.contains("body",Tag.TAG_COMPOUND))c.travellingBody=t.getCompound("body").copy();
        c.returning=t.getBoolean("returning"); c.destroyed=t.getBoolean("destroyed"); c.cargo=t.getInt("cargo");
        c.ammoCargo=Math.max(0,t.getInt("ammoCargo"));
        c.ammoSourceTheater=(c.ammoCargo>0&&t.contains("ammoSourceTheater"))?Math.clamp(t.getInt("ammoSourceTheater"),-1,1):-1;
        c.pendingDepotDrain=Math.max(0,t.getInt("pendingDepotDrain"));
        c.natural=t.getBoolean("natural");c.civilianSupply=t.getBoolean("civilianSupply");c.replaceAfter=t.getLong("replaceAfter");
        c.headquarters=t.getBoolean("headquarters");
        c.depotStock=t.getInt("stock"); c.lostCargo=t.getInt("lostCargo"); c.lastTick=t.getLong("tick");
        for(var status:Transit.values())if(status.name().equals(t.getString("status")))c.transit=status;
        return c;
    }
    static ListTag ids(Set<UUID> source) {
        var out=new ListTag(); source.forEach(id->out.add(NbtUtils.createUUID(id))); return out;
    }
    static void readIds(CompoundTag row,String key,Set<UUID> out) {
        for(var entry:row.getList(key,Tag.TAG_INT_ARRAY))if(((IntArrayTag)entry).size()==4)out.add(NbtUtils.loadUUID(entry));
    }
}
