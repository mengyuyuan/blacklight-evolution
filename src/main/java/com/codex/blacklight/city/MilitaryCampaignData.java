package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Bounded, dimension-local records. UUID membership is server-owned; tags are not authority. */
public final class MilitaryCampaignData extends SavedData {
    static final int MAX_BASES=2048, MAX_OPERATIONS=8, MAX_PLANS=128, MAX_CLEARS=32768;
    enum Kind { COLONY, HIVE, CITY_HIVE, PATROL }
    enum Phase { ADVANCE, RETURN }
    static final class Base {
        int cooldown,sabotage;
        boolean destroyed,destructionRewarded,infiltrationRewarded;
        UUID actor;
    }
    static final class Operation {
        final UUID id;final String base;final Kind kind;final UUID entity;final int hive;
        BlockPos target,origin;Phase phase=Phase.ADVANCE;int work,returnWork,absent;
        boolean expedition,swarmEngaged;
        int side;
        boolean objectiveKilled;String result="";
        final List<UUID> members=new ArrayList<>();final Set<UUID> lost=new HashSet<>();
        final Set<UUID> fieldSwarm=new HashSet<>();
        final CampaignFormation formation = new CampaignFormation();
        Operation(UUID id,String base,Kind kind,BlockPos target,UUID entity,int hive){this.id=id;this.base=base;this.kind=kind;this.target=target.immutable();this.origin=this.target;this.entity=entity;this.hive=hive;}
    }
    record Infiltration(String base,int remaining) {}
    final Map<String,Base> bases=new LinkedHashMap<>();
    final Map<UUID,Operation> operations=new LinkedHashMap<>();
    final Map<UUID,SwarmSortie> sorties=new LinkedHashMap<>();
    final Map<UUID,SwarmHostReserve> hosts=new LinkedHashMap<>();
    final Map<UUID,StrategicHorde> hordes = new LinkedHashMap<>();
    boolean strategicScenarioUsed;
    static final int MAX_LINES=8;
    final List<DistrictCampaign> lines=new ArrayList<>();
    final Set<Long> issuedConvoys=new LinkedHashSet<>();
    final Map<UUID,ConvoyChapter> chapters=new LinkedHashMap<>();
    final Map<Boolean,TheaterArmy> theaters=new HashMap<>();
    final Map<UUID,DistrictCampaign.Post> crisisPosts=new LinkedHashMap<>();
    final Map<UUID,CompoundTag> retiredPosts=new LinkedHashMap<>();
    boolean roomForPost(UUID id){
        if(crisisPosts.containsKey(id)||crisisPosts.size()<64)return true;
        for(var p:List.copyOf(crisisPosts.values())){
            var a=theaters.get(p.watch);var f=a==null?null:a.fronts.get(p.id);
            if(p.guards.isEmpty()||p.living(p.guards)>0||!p.campBeds.isEmpty()||occupied(p.box)||StrategicHordeSystem.committed(this,p.id)
                    ||f!=null&&(f.committed()>0||f.vehicle!=null||a.seats.entrySet().stream().anyMatch(e->e.getValue()==f.leaf&&a.officers.containsKey(e.getKey()))))continue;
            retiredPosts.put(p.id,p.save());TheaterCommand.release(this,p);crisisPosts.remove(p.id);setDirty();return true;
        }return false;
    }
    java.util.stream.Stream<DistrictCampaign.Post> posts(){
        return java.util.stream.Stream.concat(lines.stream().flatMap(line->line.posts.stream()),crisisPosts.values().stream());
    }
    final UrbanSurvey survey=new UrbanSurvey();
    final CivilProtection civil=new CivilProtection();
    final EvacuationRoll evacuees=new EvacuationRoll();
    final CityHouseholds households=new CityHouseholds();
    final StreetTrails trails=new StreetTrails();
    final OutsideRelief outside=new OutsideRelief();
    final Map<Long,DistrictTerritory> territories=new LinkedHashMap<>();
    final SpatialLedgerMigrator.Ledger spatial=new SpatialLedgerMigrator.Ledger();
    public SpatialLedgerMigrator.Ledger spatialLedger(){return spatial;}
    long lastTerritoryStep=Long.MIN_VALUE;
    final Deque<com.codex.blacklight.network.CityFrontView.Report> reports=new ArrayDeque<>();
    private final Map<com.codex.blacklight.network.CityFrontView.Report,Set<UUID>> readers=new HashMap<>();
    private ServerLevel world;
    DistrictCampaign lineAt(BlockPos depot){return lines.stream().filter(c->c.depot.equals(depot)).findFirst().orElse(null);}
    DistrictCampaign lineFor(UUID post){return post==null?null:lines.stream().filter(c->c.post(post)!=null).findFirst().orElse(null);}
    DistrictCampaign line(UUID id){return id==null?null:lines.stream().filter(c->c.id.equals(id)).findFirst().orElse(null);}
    public boolean occupied(BlockPos at){var t=territories.get(DistrictTerritory.cell(at));return t!=null&&t.occupied;}
    void report(com.codex.blacklight.network.CityFrontView.Event event,BlockPos at,BlockPos to,int amount,long time){
        int side=0;
        switch(event){
            case SWARM_SCOUT,SWARM_SHELTER,SWARM_MUSTER,GARRISON_SET,GARRISON_HELD -> side=3;
            default -> {for(var line:lines)for(var post:line.posts)if(post.box.equals(at))side=post.watch?2:1;}
        }
        report(event,at,to,amount,time,side);
    }
    void report(com.codex.blacklight.network.CityFrontView.Event event,BlockPos at,BlockPos to,int amount,long time,int side){
        if(reports.size()==16)readers.remove(reports.removeFirst());
        var r=new com.codex.blacklight.network.CityFrontView.Report(event,at,to,amount,time,side);
        reports.addLast(r);
        if(world!=null)for(var viewer:world.players())if(viewer.isAlive()&&!viewer.isSpectator()&&UrbanSurvey.sees(viewer,at)&&UrbanSurvey.sees(viewer,to))
            recordReader(r,viewer.getUUID());
        setDirty();
    }
    void recordReader(com.codex.blacklight.network.CityFrontView.Report r,UUID viewer){readers.computeIfAbsent(r,k->new HashSet<>()).add(viewer);}
    boolean hasRead(com.codex.blacklight.network.CityFrontView.Report r,UUID viewer){return readers.getOrDefault(r,Set.of()).contains(viewer);}
    final Map<UUID,Infiltration> infiltration=new LinkedHashMap<>();
    final Map<UUID,BlockPos> hives=new LinkedHashMap<>();
    final Set<Long> cleared=new LinkedHashSet<>();
    private boolean fieldRosterChecked;
    public static MilitaryCampaignData get(ServerLevel level){
        var data = level.getDataStorage().computeIfAbsent(new Factory<>(()->{var fresh=new MilitaryCampaignData();if(level.dimension()==CityTravel.CITY&&CitySystem.futian(level))fresh.households.start(10_000_000);return fresh;},MilitaryCampaignData::load),"blacklight_military_campaign");
        data.world=level;
        if (!data.fieldRosterChecked) {
            data.fieldRosterChecked = true;
            var roster = com.codex.blacklight.swarm.SwarmRoster.get(level);
            for (var op : data.operations.values()) {
                if (op.fieldSwarm.removeIf(id -> roster.owner(id) == null)) data.setDirty();
            }
        }
        return data;
    }
    Base base(String id){
        if(id==null||id.isBlank()||id.length()>160)return null;
        if(!bases.containsKey(id)&&bases.size()>=MAX_BASES)return null;
        return bases.computeIfAbsent(id,k->new Base());
    }
    boolean rememberClear(BlockPos at){
        if(cleared.contains(at.asLong()))return false;
        if(cleared.size()>=MAX_CLEARS)cleared.remove(cleared.iterator().next());
        cleared.add(at.asLong());setDirty();return true;
    }
    static MilitaryCampaignData load(CompoundTag tag,HolderLookup.Provider registry){
        var d=new MilitaryCampaignData();
        d.survey.load(tag.getList("urbanSurvey",Tag.TAG_COMPOUND));
        d.survey.loadSites(tag.getCompound("observedPosts"));
        d.survey.loadTempSites(tag.getCompound("officerIntelSites"));
        d.civil.load(tag.getList("civilPolicies",Tag.TAG_COMPOUND));
        d.evacuees.load(tag.getCompound("evacuationRoll"));
        d.households.load(tag.getCompound("cityHouseholds"));
        d.trails.load(tag.getList("streetTrails",Tag.TAG_COMPOUND));
        d.outside.load(tag.getCompound("outsideRelief"));
        for(boolean watch:new boolean[]{false,true}){
            var row=tag.getCompound(watch?"watchTheater":"armyTheater");if(row.hasUUID("id"))d.theaters.put(watch,TheaterArmy.load(row));
        }
        for(var entry:tag.getList("crisisPosts",Tag.TAG_COMPOUND)){
            var post=DistrictCampaign.Post.read((CompoundTag)entry);d.crisisPosts.put(post.id,post);
        }
        for(var entry:tag.getList("retiredPosts",Tag.TAG_COMPOUND)){var row=(CompoundTag)entry;d.retiredPosts.put(row.getUUID("id"),row);}
        for(long pos:tag.getLongArray("issuedConvoys"))d.issuedConvoys.add(pos);
        for(var value:tag.getList("convoyChapters",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)value;
            if(row.hasUUID("player")&&row.hasUUID("line"))d.chapters.put(row.getUUID("player"),ConvoyChapter.load(row));
        }
        if(tag.contains("territoryTick"))d.lastTerritoryStep=tag.getLong("territoryTick");
        d.strategicScenarioUsed = tag.getBoolean("strategicScenarioUsed");
        var routes=tag.getList("districtSupplyLines",Tag.TAG_COMPOUND);
        if(!tag.contains("districtSupplyLines")&&tag.contains("districtSupplyLine",Tag.TAG_COMPOUND))routes.add(tag.getCompound("districtSupplyLine"));
        for(var row:routes){
            var c=DistrictCampaign.load((CompoundTag)row);
            if(c!=null&&d.lines.size()<MAX_LINES&&d.lineAt(c.depot)==null&&d.lines.stream().noneMatch(l->l.truck.equals(c.truck))){
                d.lines.add(c);if(c.natural&&!tag.contains("issuedConvoys"))d.issuedConvoys.add(c.depot.asLong());
            }
        }
        for(var row:tag.getList("territories",Tag.TAG_COMPOUND)){
            var t=DistrictTerritory.load((CompoundTag)row);
            if(t!=null){
                var post=DistrictOperations.post(d,t.post);
                if(t.anchor==null&&post!=null)t.anchor=post.box;
                if(t.anchor!=null)d.territories.put(DistrictTerritory.cell(t.anchor),t);
            }
        }
        for(var row:tag.getList("cityReports",Tag.TAG_COMPOUND)){
            var r=(CompoundTag)row;int event=r.getInt("event");
            if(event>=0&&event<com.codex.blacklight.network.CityFrontView.Event.values().length && d.reports.size()<16){
                d.reports.add(new com.codex.blacklight.network.CityFrontView.Report(com.codex.blacklight.network.CityFrontView.Event.values()[event],
                        BlockPos.of(r.getLong("at")),BlockPos.of(r.getLong("to")),r.getInt("amount"),r.getLong("time"),r.getInt("side")));
                for(var id:r.getList("readers",Tag.TAG_INT_ARRAY))d.recordReader(d.reports.getLast(),NbtUtils.loadUUID(id));
            }
        }
        for(var entry:tag.getList("bases",Tag.TAG_COMPOUND)){
            if(d.bases.size()>=MAX_BASES)break;
            var row=(CompoundTag)entry;var b=d.base(row.getString("id"));if(b==null)continue;
            b.cooldown=Math.clamp(row.getInt("cooldown"),0,2400000);b.sabotage=Math.clamp(row.getInt("sabotage"),0,2400000);
            b.destroyed=row.getBoolean("destroyed");b.destructionRewarded=row.getBoolean("destructionRewarded");b.infiltrationRewarded=row.getBoolean("infiltrationRewarded");
            if(row.hasUUID("actor"))b.actor=row.getUUID("actor");
        }
        var assigned=new HashSet<UUID>();
        for(var entry:tag.getList("operations",Tag.TAG_COMPOUND)){
            if(d.operations.size()>=MAX_OPERATIONS)break;var row=(CompoundTag)entry;
            if(!row.hasUUID("id")||d.operations.containsKey(row.getUUID("id"))||!row.contains("target",Tag.TAG_LONG))continue;
            String base=row.getString("base");if(!d.bases.containsKey(base))continue;
            int kind=row.getInt("kind");if(kind<0||kind>=Kind.values().length)continue;
            UUID entity=row.hasUUID("entity")?row.getUUID("entity"):null;int hive=row.getInt("hive");
            if(kind==Kind.HIVE.ordinal()&&entity==null||kind==Kind.CITY_HIVE.ordinal()&&(hive<0||hive>1))continue;
            var op=new Operation(row.getUUID("id"),base,Kind.values()[kind],BlockPos.of(row.getLong("target")),entity,hive);
            op.origin=row.contains("origin",Tag.TAG_LONG)?BlockPos.of(row.getLong("origin")):op.target;
            op.expedition=row.getBoolean("expedition");op.absent=Math.clamp(row.getInt("absent"),0,1200);
            op.swarmEngaged=row.getBoolean("swarmEngaged");
            op.side=row.getInt("side");
            op.phase=row.getInt("phase")==Phase.RETURN.ordinal()?Phase.RETURN:Phase.ADVANCE;
            op.work=Math.clamp(row.getInt("work"),0,240000);op.returnWork=Math.clamp(row.getInt("returnWork"),0,240000);
            op.objectiveKilled=row.getBoolean("killed");op.result=row.getString("result");
            for(var value:row.getList("fieldSwarm",Tag.TAG_INT_ARRAY)){
                if(((IntArrayTag)value).size()==4)op.fieldSwarm.add(NbtUtils.loadUUID(value));
            }
            for(var value:row.getList("members",Tag.TAG_COMPOUND)){
                if(op.members.size()>=CampaignFormation.CAPACITY)break;var member=(CompoundTag)value;
                if(!member.hasUUID("id"))continue;UUID id=member.getUUID("id");
                if(!op.members.contains(id)&&assigned.add(id)){op.members.add(id);if(member.getBoolean("lost"))op.lost.add(id);}
            }
            if(!op.members.isEmpty()&&!d.operations.containsKey(op.id)){
                op.formation.load(row.getCompound("formation"),op,assigned);
                d.operations.put(op.id,op);
            }
        }
        for(var entry:tag.getList("infiltration",Tag.TAG_COMPOUND)){
            if(d.infiltration.size()>=MAX_PLANS)break;var row=(CompoundTag)entry;
            String base=row.getString("base");int left=Math.clamp(row.getInt("remaining"),0,12000);
            if(row.hasUUID("player")&&d.bases.containsKey(base)&&left>0)d.infiltration.put(row.getUUID("player"),new Infiltration(base,left));
        }
        for(long pos:tag.getLongArray("cleared")){if(d.cleared.size()>=MAX_CLEARS)break;d.cleared.add(pos);}
        for(var entry:tag.getList("hosts",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)entry;
            if(row.hasUUID("owner"))d.hosts.put(row.getUUID("owner"),SwarmHostReserve.load(row));
        }
        for (var entry : tag.getList("strategicHordes", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)entry;
            if (row.hasUUID("owner")) d.hordes.putIfAbsent(row.getUUID("owner"), StrategicHorde.load(row));
        }
        for(var entry:tag.getList("sorties",Tag.TAG_COMPOUND)){
            var sortie=SwarmSortie.load((CompoundTag)entry);
            if(sortie!=null)d.sorties.putIfAbsent(sortie.operation,sortie);
        }
        for(var entry:tag.getList("hives",Tag.TAG_COMPOUND)){if(d.hives.size()>=MAX_BASES)break;var row=(CompoundTag)entry;if(row.hasUUID("id")&&row.contains("pos",Tag.TAG_LONG))d.hives.put(row.getUUID("id"),BlockPos.of(row.getLong("pos")));}
        if(SpatialLedgerMigrator.reconcileCampaign(tag,d))d.setDirty();
        return d;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){
        theaters.forEach((watch,army)->tag.put(watch?"watchTheater":"armyTheater",army.save()));
        if(!crisisPosts.isEmpty()){
            var posts=new ListTag();crisisPosts.values().forEach(post->posts.add(post.save()));tag.put("crisisPosts",posts);
        }
        var retired=new ListTag();retiredPosts.values().forEach(p->retired.add(p.copy()));tag.put("retiredPosts",retired);
        tag.put("urbanSurvey",survey.save());
        tag.put("observedPosts",survey.saveSites());
        var officerIntel=survey.saveTempSites();
        if(!officerIntel.isEmpty())tag.put("officerIntelSites",officerIntel);
        tag.put("civilPolicies",civil.save());
        tag.put("evacuationRoll",evacuees.save());
        tag.put("cityHouseholds",households.save());
        tag.put("streetTrails",trails.save());
        tag.put("outsideRelief",outside.save());
        var bs=new ListTag();for(var entry:bases.entrySet()){
            var b=entry.getValue();var row=new CompoundTag();row.putString("id",entry.getKey());row.putInt("cooldown",b.cooldown);row.putInt("sabotage",b.sabotage);
            row.putBoolean("destroyed",b.destroyed);row.putBoolean("destructionRewarded",b.destructionRewarded);row.putBoolean("infiltrationRewarded",b.infiltrationRewarded);
            if(b.actor!=null)row.putUUID("actor",b.actor);bs.add(row);
        }tag.put("bases",bs);
        var ops=new ListTag();for(var op:operations.values()){
            var row=new CompoundTag();row.putUUID("id",op.id);row.putString("base",op.base);row.putInt("kind",op.kind.ordinal());row.putLong("target",op.target.asLong());
            row.putLong("origin",op.origin.asLong());row.putBoolean("expedition",op.expedition);row.putInt("absent",op.absent);
            row.putBoolean("swarmEngaged",op.swarmEngaged);
            row.putInt("side",op.side);
            row.put("formation",op.formation.save());
            if(op.entity!=null)row.putUUID("entity",op.entity);row.putInt("hive",op.hive);row.putInt("phase",op.phase.ordinal());row.putInt("work",op.work);row.putInt("returnWork",op.returnWork);
            row.putBoolean("killed",op.objectiveKilled);row.putString("result",op.result);
            var field=new ListTag();for(var unit:op.fieldSwarm)field.add(NbtUtils.createUUID(unit));row.put("fieldSwarm",field);
            var members=new ListTag();for(var id:op.members){var m=new CompoundTag();m.putUUID("id",id);m.putBoolean("lost",op.lost.contains(id));members.add(m);}row.put("members",members);ops.add(row);
        }tag.put("operations",ops);
        var plans=new ListTag();for(var entry:infiltration.entrySet()){var row=new CompoundTag();row.putUUID("player",entry.getKey());row.putString("base",entry.getValue().base());row.putInt("remaining",entry.getValue().remaining());plans.add(row);}tag.put("infiltration",plans);
        var hs=new ListTag();for(var entry:hives.entrySet()){var row=new CompoundTag();row.putUUID("id",entry.getKey());row.putLong("pos",entry.getValue().asLong());hs.add(row);}tag.put("hives",hs);
        var hostsTag=new ListTag();hosts.forEach((owner,host)->{
            if(host.recruiting||!host.bodies.isEmpty()){var row=host.save();row.putUUID("owner",owner);hostsTag.add(row);}
        });tag.put("hosts",hostsTag);
        var armies = new ListTag();
        hordes.forEach((owner, horde) -> {
            var row = horde.save();
            row.putUUID("owner", owner);
            armies.add(row);
        });
        tag.put("strategicHordes", armies);
        tag.putBoolean("strategicScenarioUsed", strategicScenarioUsed);
        var routes=new ListTag();lines.forEach(c->routes.add(c.save()));tag.put("districtSupplyLines",routes);
        tag.putLongArray("issuedConvoys",issuedConvoys.stream().mapToLong(Long::longValue).toArray());
        var quests=new ListTag();chapters.forEach((player,chapter)->{var row=chapter.save();row.putUUID("player",player);quests.add(row);});tag.put("convoyChapters",quests);
        var sectors=new ListTag();territories.values().forEach(t->sectors.add(t.save()));tag.put("territories",sectors);
        if(!territories.isEmpty())tag.putLong("territoryTick",lastTerritoryStep);
        var journal=new ListTag();for(var r:reports){var row=new CompoundTag();row.putInt("event",r.event().ordinal());
            row.putLong("at",r.from().asLong());row.putLong("to",r.to().asLong());row.putInt("amount",r.amount());row.putLong("time",r.time());row.putInt("side",r.side());
            var known=new ListTag();for(var id:readers.getOrDefault(r,Set.of()))known.add(NbtUtils.createUUID(id));row.put("readers",known);
            journal.add(row);}tag.put("cityReports",journal);
        var sortiesTag=new ListTag();for(var sortie:sorties.values())sortiesTag.add(sortie.save());tag.put("sorties",sortiesTag);
        tag.putLongArray("cleared",cleared.stream().mapToLong(Long::longValue).toArray());tag.putInt("schema",4);
        SpatialLedgerMigrator.refreshCampaign(this);
        tag.putInt(SpatialLedgerMigrator.VERSION_TAG,SpatialLedgerMigrator.SCHEMA_VERSION);
        if(spatial.hasContent())tag.put(SpatialLedgerMigrator.LEDGER_TAG,spatial.save());
        return tag;
    }
    /** Return the theater that supplied this convoy's ammo (0 = Regular Army, 1 = Blackwatch, -1 = legacy/unknown). */
    public static int convoyAmmoTheater(ServerLevel level,UUID truckId){
        if(level==null||truckId==null)return -1;
        var data=get(level);
        for(var line:data.lines){
            if(!line.destroyed&&!line.civilianSupply&&line.travellingBody==null&&line.ammoCargo>0&&truckId.equals(line.truck)){
                CompoundTag hold = level.getEntity(truckId) instanceof com.codex.blacklight.entity.MilitaryVehicle truck
                        ? truck.getPersistentData() : null;
                int resolved = DistrictOperations.resolveAmmoSourceTheater(data, line, hold);
                if(resolved == 0 || resolved == 1){
                    if(line.ammoSourceTheater != resolved){
                        line.ammoSourceTheater = resolved;
                        if(hold != null) hold.putInt(DistrictOperations.AMMO_THEATER, resolved);
                        data.setDirty();
                    }
                    return resolved;
                }
                return -1;
            }
        }
        return -1;
    }
    /** True if the given truck UUID belongs to a live military (non-civilian) campaign convoy carrying dedicated ammunition. */
    public static boolean hasConvoyAmmo(ServerLevel level,UUID truckId){
        if(level==null||truckId==null)return false;
        if(!(level.getEntity(truckId) instanceof com.codex.blacklight.entity.MilitaryVehicle truck))return false;
        int liveNbt=truck.getPersistentData().getInt(DistrictOperations.AMMO_CARGO);
        if(liveNbt<=0)return false;
        var data=get(level);
        for(var line:data.lines){
            if(!line.destroyed&&!line.civilianSupply&&line.travellingBody==null&&line.ammoCargo>0&&truckId.equals(line.truck))return true;
        }
        return false;
    }
    /** Honestly spend up to requestedRounds from a live military convoy's dedicated ammunition cargo (never rations/bread). */
    public static int spendConvoyAmmo(ServerLevel level,UUID truckId,int requestedRounds){
        if(level==null||truckId==null||requestedRounds<=0)return 0;
        if(!(level.getEntity(truckId) instanceof com.codex.blacklight.entity.MilitaryVehicle truck))return 0;
        var data=get(level);
        for(var line:data.lines){
            if(line.destroyed||line.civilianSupply||line.travellingBody!=null||!truckId.equals(line.truck))continue;
            int live=Math.min(line.ammoCargo,truck.getPersistentData().getInt(DistrictOperations.AMMO_CARGO));
            if(live<=0)return 0;
            int granted=Math.min(requestedRounds,live);
            int next=live-granted;
            line.ammoCargo=next;
            truck.getPersistentData().putInt(DistrictOperations.AMMO_CARGO,next);
            if(next==0){
                line.ammoSourceTheater=-1;
                truck.getPersistentData().remove(DistrictOperations.AMMO_THEATER);
            }
            data.setDirty();
            return granted;
        }
        return 0;
    }
    /** Legacy bridge: queries dedicated military ammunition stock only (never bread rations). */
    public static boolean hasConvoyCargo(ServerLevel level,UUID truckId){
        return hasConvoyAmmo(level,truckId);
    }
    /** Legacy bridge: spends 30 rounds from dedicated military ammunition stock only (never bread rations). */
    public static boolean spendConvoyCargo(ServerLevel level,UUID truckId){
        return spendConvoyAmmo(level,truckId,30)>0;
    }
}
