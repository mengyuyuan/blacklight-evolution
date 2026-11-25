package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleFleetSystem;
import com.codex.blacklight.registry.ModEntities;

/** Bread moves from a real barrel to the dispatch ledger, then to one load and one receiving barrel. */
final class CivicFreight {
    private static final class Exchange {
        int dispatch, demand, waiting;
        long inspectedUntil=-1;
    }
    private static final class Load {
        final long id, source, destination;
        final int cargo;
        long[] road;
        BlockPos loading,originalStop,stop;
        UUID vehicle,driver,originalDriver;
        int signed,returned;
        boolean returning;
        String reason="road";
        CivicCommodity commodity=CivicCommodity.BREAD;
        int step;
        boolean motor;
        long due;
        Load(long id,long source,long destination,int cargo,long[] road,long due){
            this.id=id;this.source=source;this.destination=destination;this.cargo=cargo;this.road=road;this.due=due;
        }
    }
    private final Map<Long,Exchange> offices=new LinkedHashMap<>();
    private final List<Load> loads=new ArrayList<>();
    private final Map<Long,DistrictCampaign> trucks=new LinkedHashMap<>();
    private final Deque<CompoundTag> receipts=new ArrayDeque<>();
    private long serial,last=-1;
    boolean carrier(UUID truck,UUID driver){return trucks.values().stream().anyMatch(c->!c.destroyed&&c.truck.equals(truck)&&c.driver.equals(driver));}
    BlockPos truckAt(ServerPlayer p,UUID id){for(var c:trucks.values())if(id.equals(c.truck)&&(UrbanSurvey.sees(p,c.position)||CrisisDistrict.sector(p.blockPosition())==CrisisDistrict.sector(c.depot)||p.getPersistentData().getCompound(SandboxWatch.TAG).hasUUID("id")&&id.equals(p.getPersistentData().getCompound(SandboxWatch.TAG).getUUID("id"))))return c.position;return null;}
    String truckState(UUID id){for(var e:trucks.entrySet())if(e.getValue().truck.equals(id)){if(e.getValue().destroyed)return "lost";return loads.stream().filter(t->t.source==e.getKey()).map(t->t.reason).findFirst().orElse("active");}return "signal";}
    void markers(ServerPlayer p,List<com.codex.blacklight.network.CityFrontView.Marker> marks){for(var c:trucks.values())if(truckAt(p,c.truck)!=null)
        marks.add(new com.codex.blacklight.network.CityFrontView.Marker(com.codex.blacklight.network.CityFrontView.Kind.TRUCK,c.truck,c.position,0,0,c.cargo,c.lostCargo,false,false));}
    void lost(UUID id){
        for(var c:trucks.values())if(c.truck.equals(id)){c.destroyed=true;c.lostCargo+=c.cargo;c.cargo=0;}
    }
    int demand(CrisisDistrict.Ward w){var e=offices.get(CrisisDistrict.sector(w.center));return e==null?0:e.demand;}
    int blockedLoadCount(long sectorKey){
        int n=0;
        for(var t:loads)if((t.source==sectorKey||t.destination==sectorKey)&&("checkpoint".equals(t.reason)||"no_route".equals(t.reason)))n++;
        return n;
    }
    private void file(Load t,String result){
        var r=new CompoundTag();r.putLong("bill",t.id);r.putLong("source",t.source);r.putLong("destination",t.destination);
        r.putString("result",result);r.putInt("loaded",t.cargo);r.putInt("signed",t.signed);r.putInt("returned",t.returned);
        r.putInt("lost",result.equals("lost")?t.cargo-t.signed-t.returned:0);
        if(t.vehicle!=null)r.putUUID("truck",t.vehicle);if(t.driver!=null)r.putUUID("driver",t.driver);
        if(t.originalDriver!=null)r.putUUID("originalDriver",t.originalDriver);
        if(t.loading!=null)r.putLong("loading",t.loading.asLong());if(t.stop!=null)r.putLong("stop",t.stop.asLong());
        if(t.originalStop!=null)r.putLong("originalStop",t.originalStop.asLong());receipts.addLast(r);
    }
    private DistrictCampaign truck(ServerLevel level,CrisisDistrict.Ward from){
        long key=CrisisDistrict.sector(from.center);var c=trucks.get(key);
        if((c==null||c.destroyed&&loads.stream().noneMatch(t->t.source==key))&&from.market!=null&&level.isPositionEntityTicking(from.market)&&from.street.isOpen(level,from)){
            var driver=from.street.availableDriver(level,from.market);if(driver==null)return null;
            if(c!=null){
                var spare=level.getEntitiesOfClass(MilitaryVehicle.class,new net.minecraft.world.phys.AABB(from.market).inflate(16),v->v.chassisId().equals("truck")&&v.playerOwner()==null&&!v.controlLocked()&&v.health()>0&&v.getPassengers().isEmpty()&&v.faction()==driver.faction()
                        &&com.codex.blacklight.military.vehicle.VehicleFleetSavedData.get(level).vehicleFleet(v.getUUID()).isEmpty()).stream().findFirst().orElse(null);
                if(spare==null||!driver.startRiding(spare,true))return null;
                var newFleet=VehicleFleetSystem.civicTransport(level,spare,driver).orElse(null);if(newFleet==null){driver.stopRiding();return null;}
                VehicleFleetSystem.remove(level,c.fleet);c.truck=spare.getUUID();c.driver=driver.getUUID();c.fleet=newFleet;
                c.destroyed=c.returning=false;c.position=spare.blockPosition();c.movingTo=null;
            }else{
            var v=ModEntities.MILITARY_TRUCK.get().create(level);if(v==null)return null;
            for(var at:SwarmFieldBattle.ground(level,from.market)){
                v.setPos(at.getBottomCenter());if(!level.noCollision(v)||!level.getEntities(v,v.getBoundingBox()).isEmpty())continue;
                if(!level.addFreshEntity(v))return null;
                var fleet=driver.startRiding(v,true)?VehicleFleetSystem.civicTransport(level,v,driver).orElse(null):null;
                if(fleet==null){driver.stopRiding();v.discard();return null;}
                c=new DistrictCampaign(from.market,v.getUUID(),driver.getUUID(),fleet,at);trucks.put(key,c);
                VehicleFleetSystem.setMission(level,fleet,"GUARD",at);break;
            }
            }
        }
        if(c!=null&&!c.destroyed&&c.travellingBody==null&&level.getEntity(c.truck) instanceof MilitaryVehicle parked
                &&parked.occupant(com.codex.blacklight.military.vehicle.VehicleDefinition.Job.DRIVER)==null&&parked.playerOwner()==null&&!parked.controlLocked()){
            var driver=from.street.availableDriver(level,parked.blockPosition());
            if(driver!=null&&driver.distanceToSqr(parked)<=36&&driver.startRiding(parked,true)){c.driver=driver.getUUID();c.movingTo=null;}
        }
        if(c==null||!from.street.isOpen(level,from)||c.returning||c.destroyed||c.cargo!=0||!(level.getEntity(c.truck) instanceof MilitaryVehicle v)
                ||!DistrictOperations.controllable(v,c)||v.distanceToSqr(c.depot.getCenter())>16*16)return null;
        return c;
    }
    private boolean move(ServerLevel l,DistrictCampaign c,BlockPos goal){
        if(c.travellingBody!=null)DistrictOperations.travel(l,c,goal);
        else if(l.getEntity(c.truck) instanceof MilitaryVehicle v&&DistrictOperations.controllable(v,c)){
            c.position=v.blockPosition();
            if(!DistrictOperations.seen(l,c.position))DistrictOperations.parkOffscreen(c,v);
            else if(!goal.equals(c.movingTo)||VehicleFleetSystem.status(l,c.fleet).equals("BLOCKED"))
                VehicleFleetSystem.setMission(l,c.fleet,"MOVE",goal);
        }else return false;
        c.movingTo=goal;
        return c.position.distSqr(goal)<=16;
    }
    void drive(ServerLevel l,CrisisDistrict district){
        for(var trip:loads){var c=trucks.get(trip.source);if(c==null||c.destroyed||!trip.motor)continue;
            if(trip.loading==null){trip.loading=c.depot;trip.vehicle=c.truck;trip.originalDriver=trip.driver=c.driver;}
            var to=district.known(trip.destination);var dest=trip.returning?c.depot:CrisisRelief.reception(to);
            if(dest==null){trip.reason="no_station";continue;}
            if(!dest.equals(trip.stop)){
                var path=ReliefRoads.between(c.position,dest);
                if(path.isEmpty()){trip.reason="no_route";continue;}
                trip.stop=dest;trip.road=route(path,dest);trip.step=0;
            }
            if(c.travellingBody==null&&l.getEntity(c.truck) instanceof MilitaryVehicle v&&!DistrictOperations.controllable(v,c)){
                trip.reason="driver";
                if(v.occupant(com.codex.blacklight.military.vehicle.VehicleDefinition.Job.DRIVER)!=null||v.playerOwner()!=null||v.controlLocked())continue;
                var local=district.known(v.blockPosition());
                var replacement=local==null?null:local.street.availableDriver(l,v.blockPosition());
                if(replacement==null||replacement.distanceToSqr(v)>36||!replacement.startRiding(v,true))continue;
                c.driver=trip.driver=replacement.getUUID();c.movingTo=null;
            }
            if(trip.step>=trip.road.length)continue;
            if(blocked(district,trip.road[trip.step],l.getGameTime())){
                trip.reason="checkpoint";
                if(l.getGameTime()%400==0){var path=ReliefRoads.between(c.position,dest,tile->!blocked(district,ReliefRoads.tile(tile).asLong(),l.getGameTime()));
                    if(!path.isEmpty()){trip.road=route(path,dest);trip.step=0;c.movingTo=null;}}
                continue;
            }
            trip.reason="road";
            var next=BlockPos.of(trip.road[trip.step]);next=trip.step==trip.road.length-1?DistrictOperations.dock(dest):new BlockPos(next.getX(),c.position.getY(),next.getZ());
            if(move(l,c,next))trip.step++;
        }
        for(var c:trucks.values())if(c.returning&&!c.destroyed&&move(l,c,DistrictOperations.dock(c.depot))&&c.travellingBody==null){
            c.returning=false;c.movingTo=null;VehicleFleetSystem.setMission(l,c.fleet,"GUARD",c.position);
        }
        if(!trucks.isEmpty())district.setDirty();
    }

    void observe(ServerLevel level,CrisisDistrict.Ward ward){
        if(ward.market==null)return;
        long key=CrisisDistrict.sector(ward.center);
        var office=offices.computeIfAbsent(key,k->new Exchange());
        if(ward.street.inspector(level,ward))office.inspectedUntil=level.getGameTime()+600;
        else if(ward.stage>=2)office.inspectedUntil=-1;
        var at=ward.stage>=3?ward.shelter:ward.market;
        if(at==null)return;
        var box=DistrictOperations.box(level,at);
        if(box==null)return;
        boolean staffed=ward.stage>=3?level.getEntitiesOfClass(CityResident.class,new net.minecraft.world.phys.AABB(at).inflate(6),
                r->r.isAlive()&&ward.street.onCall(r)).size()>0:ward.street.isOpen(level,ward);
        if(staffed&&office.waiting>0){
            int accepted=DistrictOperations.transfer(box,office.waiting,true);
            office.waiting-=accepted;
            var aid=ward.relief;
            if(aid.waiting>0){
                aid.waiting-=Math.min(aid.waiting,accepted);
                if(aid.waiting==0){aid.received=true;aid.announce(level,ward);}
            }
        }
        int stock=DistrictOperations.stock(box);
        if(staffed&&ward.stage<2&&stock>20&&office.dispatch<8){
            office.dispatch+=DistrictOperations.transfer(box,Math.min(stock-20,8-office.dispatch),false);
            stock=DistrictOperations.stock(box);
        }
        int previous=office.demand;
        office.demand=Math.max(0,(ward.stage>=3?24:12)-stock-office.waiting-incoming(key));
        if(level.dimension()==CrisisDistrict.SANDBOX&&previous==0&&office.demand>0&&stock==0&&staffed)ward.reopen("shortage");
        if(level.dimension()==CrisisDistrict.SANDBOX&&staffed&&office.demand>0)ward.aidRequested=true;
    }
    private int incoming(long key){return loads.stream().filter(t->!t.returning&&t.destination==key&&t.commodity==CivicCommodity.BREAD).mapToInt(t->t.cargo-t.signed).sum();}
    boolean blocked(CrisisDistrict district,long point,long now){
        var w=district.known(BlockPos.of(point));
        if(w==null||w.stage<2)return false;
        var station=offices.get(CrisisDistrict.sector(w.center));
        return station==null||station.inspectedUntil<now;
    }
    boolean advance(CrisisDistrict district,long now){
        return advance(null,district,now);
    }
    boolean advance(ServerLevel level,CrisisDistrict district,long now){
        if(offices.isEmpty()||now<=last||now%200!=0)return false;
        last=now;
        for(var it=loads.iterator();it.hasNext();){
            var trip=it.next();
            if(now<trip.due)continue;
            trip.due=now+200;
            var truck=trip.motor?trucks.get(trip.source):null;
            if(trip.motor&&(truck==null||truck.destroyed)){var aid=district.known(trip.destination).relief;
                if(aid.waybill==trip.id){aid.waybill=0;aid.supplier=null;aid.waiting=0;aid.arrived=false;}file(trip,"lost");it.remove();continue;}
            for(int n=0;!trip.motor&&n<5&&trip.step<trip.road.length;n++){
                if(blocked(district,trip.road[trip.step],now))break;
                trip.step++;
            }
            if(trip.step==trip.road.length){
                if(truck!=null){
                    var w=district.known(trip.returning?trip.source:trip.destination);var stop=trip.returning?truck.depot:CrisisRelief.reception(w);
                    if(level==null||trip.stop==null||!trip.stop.equals(stop)||!level.isPositionEntityTicking(stop)){trip.reason="no_station";continue;}
                    boolean staffed=stop.equals(w.market)?w.street.isOpen(level,w):level.getEntitiesOfClass(CityResident.class,new net.minecraft.world.phys.AABB(stop).inflate(6),r->r.isAlive()&&w.street.onCall(r)).size()>0;
                    if(!staffed){trip.reason="no_receiver";continue;}
                    int qty=DistrictOperations.transferItem(DistrictOperations.box(level,stop),trip.commodity.item(),truck.cargo,true);
                    truck.cargo-=qty;if(trip.returning)trip.returned+=qty;else trip.signed+=qty;trip.reason="full";
                    if(!trip.returning&&trip.id==w.relief.waybill){w.relief.arrived=true;w.relief.waiting=truck.cargo;w.relief.received=truck.cargo==0;}
                    if(truck.cargo>0)continue;
                    if(trip.returning){var aid=district.known(trip.destination).relief;if(aid.waybill==trip.id){aid.waybill=0;aid.waiting=0;aid.arrived=false;aid.supplier=null;}}
                    truck.returning=true;truck.movingTo=null;file(trip,trip.returning?"returned":"signed");it.remove();continue;
                }
                if(trip.commodity==CivicCommodity.BREAD){
                    offices.get(trip.destination).waiting+=trip.cargo;
                    var aid=district.known(trip.destination).relief;
                    if(trip.id==aid.waybill){aid.arrived=true;aid.waiting=trip.cargo;}
                    it.remove();
                }else if(level!=null){
                    var dstWard=district.known(trip.destination);
                    var stop=dstWard==null?null:CrisisRelief.reception(dstWard);
                    if(stop==null||!level.isPositionEntityTicking(stop))continue;
                    var dstBox=DistrictOperations.box(level,stop);
                    if(dstBox==null)continue;
                    int remaining=Math.max(0,trip.cargo-trip.signed);
                    int put=remaining>0?DistrictOperations.transferItem(dstBox,trip.commodity.item(),remaining,true):0;
                    trip.signed+=put;
                    if(trip.signed>=trip.cargo)it.remove();
                }
            }
        }
        // At most one new waybill each interval. Rotate receivers to avoid starving smaller districts.
        var requests=offices.entrySet().stream().filter(e->e.getValue().demand>0).toList();
        if(requests.isEmpty()){
            dispatchSupplemental(level,district,now);
            return true;
        }
        long turn=now/200;
        if(district.hotCommunities(now)>=2){
            boolean shelterTurn=turn%2==0;
            var priority=requests.stream().filter(e->{
                var ward=district.known(e.getKey());
                return (ward.stage>=3&&ward.shelter!=null)==shelterTurn;
            }).toList();
            if(!priority.isEmpty()){requests=priority;turn/=2;}
        }
        var request=requests.get(Math.floorMod(turn,requests.size()));
        var target=district.known(request.getKey());
        var station=CrisisRelief.reception(target);
        if(station==null){dispatchSupplemental(level,district,now);return true;}
        var donors=offices.entrySet().stream().filter(e->e.getValue().dispatch>0&&!e.getKey().equals(request.getKey())
                &&loads.stream().noneMatch(t->t.source==e.getKey())).sorted(Comparator
                        .<Map.Entry<Long,Exchange>,Boolean>comparing(e->district.known(e.getKey()).community!=target.community)
                        .thenComparingDouble(e->district.known(e.getKey()).center.distSqr(target.center))).toList();
        boolean booked=false;
        for(var donor:donors){
            var market=district.known(donor.getKey()).market;
            if(market==null)continue;
            var path=ReliefRoads.between(market,station);
            if(path.isEmpty())continue;
            int count=Math.min(4,Math.min(donor.getValue().dispatch,request.getValue().demand));
            var rig=level!=null&&level.dimension()==CrisisDistrict.SANDBOX?truck(level,district.known(donor.getKey())):null;
            if(level!=null&&level.dimension()==CrisisDistrict.SANDBOX&&rig==null)continue;
            donor.getValue().dispatch-=count;request.getValue().demand-=count;
            long bill=book(donor.getKey(),request.getKey(),station,path,count,now,rig);
            if(level!=null&&level.dimension()==CrisisDistrict.SANDBOX&&(target.reported||target.aidRequested)&&target.relief.waybill==0&&target.relief.ending==0){
                target.relief.waybill=bill;target.relief.supplier=market;
            }
            booked=true;
            break;
        }
        if(!booked)dispatchSupplemental(level,district,now);
        return true;
    }
    private void dispatchSupplemental(ServerLevel level,CrisisDistrict district,long now){
        if(level==null)return;
        for(var entry:offices.entrySet()){
            var target=district.known(entry.getKey());
            if(target==null||loads.stream().anyMatch(t->t.destination==entry.getKey()&&t.commodity!=CivicCommodity.BREAD))continue;
            CivicCommodity wanted=target.infra.medicalLoad()>=40?CivicCommodity.MEDICAL:target.infra.utilityStrain()>=40?CivicCommodity.PARTS:null;
            if(wanted==null)continue;
            var stop=CrisisRelief.reception(target);
            if(stop==null)continue;
            for(var donorKey:offices.keySet()){
                if(donorKey.equals(entry.getKey())||loads.stream().anyMatch(t->t.source==donorKey))continue;
                var donor=district.known(donorKey);
                if(donor==null||donor.stage>=2||donor.market==null)continue;
                var geo=FutianDistricts.at(donor.market);
                if(geo!=null&&!geo.supplyHub()&&geo.role()!=FutianDistricts.Role.COMMERCIAL)continue;
                var box=DistrictOperations.box(level,donor.market);
                int avail=DistrictOperations.stockOf(box,wanted.item());
                if(avail<3)continue;
                var path=ReliefRoads.between(donor.market,stop);
                if(path.isEmpty())continue;
                int qty=DistrictOperations.transferItem(box,wanted.item(),2,false);
                if(qty<=0)continue;
                var rig=level.dimension()==CrisisDistrict.SANDBOX?truck(level,donor):null;
                long id=book(donorKey,entry.getKey(),stop,path,qty,now,rig);
                for(var l:loads)if(l.id==id){l.commodity=wanted;break;}
                return;
            }
        }
    }

    private long book(long from,long to,BlockPos endpoint,List<BlockPos> path,int portions,long now,DistrictCampaign rig){
        var road=route(path,endpoint);
        var trip=new Load(++serial,from,to,portions,road,now+200);
        if(rig!=null){trip.motor=true;rig.cargo=portions;trip.loading=rig.depot;trip.originalStop=trip.stop=endpoint;trip.originalDriver=trip.driver=rig.driver;trip.vehicle=rig.truck;}
        loads.add(trip);return serial;
    }
    private static long[] route(List<BlockPos> path,BlockPos stop){return java.util.stream.Stream.concat(path.stream(),java.util.stream.Stream.of(stop)).mapToLong(BlockPos::asLong).toArray();}
    boolean returnBill(long id,long source){for(var t:loads)if(t.motor&&!t.returning&&id==t.id&&source==t.source){
        t.returning=true;return true;}return false;}
    long requestRelief(ServerLevel level,CrisisDistrict.Ward from,CrisisDistrict.Ward to){
        var dest=CrisisRelief.reception(to);
        if(to.relief.waybill!=0||dest==null||from.stage>=2||!from.street.isOpen(level,from))return 0;
        var path=ReliefRoads.between(from.market,dest);
        if(path.isEmpty())return 0;
        var stock=offices.computeIfAbsent(CrisisDistrict.sector(from.center),k->new Exchange());
        var box=DistrictOperations.box(level,from.market);
        int needed=Math.max(0,CrisisRelief.PORTIONS-stock.dispatch);
        if(box==null||needed>Math.max(0,DistrictOperations.stock(box)-12))return 0;
        boolean sandbox=level.dimension()==CrisisDistrict.SANDBOX;
        if(sandbox&&demand(to)<CrisisRelief.PORTIONS)return 0;
        var rig=sandbox?truck(level,from):null;if(sandbox&&rig==null)return 0;
        stock.dispatch+=DistrictOperations.transfer(box,needed,false);
        if(stock.dispatch<CrisisRelief.PORTIONS)return 0;
        stock.dispatch-=CrisisRelief.PORTIONS;
        long destination=CrisisDistrict.sector(to.center);
        var office=offices.computeIfAbsent(destination,k->new Exchange());
        office.demand=Math.max(0,office.demand-CrisisRelief.PORTIONS);
        to.relief.waybill=book(CrisisDistrict.sector(from.center),destination,dest,path,CrisisRelief.PORTIONS,level.getGameTime(),rig);
        return to.relief.waybill;
    }
    void report(ServerPlayer player,CrisisDistrict.Ward w){
        long key=CrisisDistrict.sector(w.center);var office=offices.get(key);if(office==null)return;
        player.sendSystemMessage(Component.translatable("street.blacklight.freight",office.demand,office.dispatch,incoming(key),office.waiting));
        for(var t:loads)if(t.destination==key||t.source==key)player.sendSystemMessage(Component.translatable("street.blacklight.bill",t.id,t.cargo-t.signed-t.returned,
                t.stop==null?"—":t.stop.toShortString(),Component.translatable("street.blacklight.bill_"+t.reason)));
        receipts.stream().filter(r->r.getLong("source")==key||r.getLong("destination")==key).reduce((a,b)->b).ifPresent(r->player.sendSystemMessage(Component.translatable("street.blacklight.receipt",r.getLong("bill"),r.getInt("signed"),r.getInt("loaded"),Component.translatable("street.blacklight.bill_"+r.getString("result")))));
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putLong("serial",serial);n.putLong("last",last);var stock=new CompoundTag();
        var fleet=new CompoundTag();trucks.forEach((k,v)->fleet.put(k.toString(),v.save()));n.put("carriers",fleet);
        var log=new ListTag();receipts.forEach(r->log.add(r.copy()));n.put("receipts",log);
        offices.forEach((key,v)->{var row=new CompoundTag();row.putIntArray("stock",new int[]{v.dispatch,v.demand,v.waiting});
            row.putLong("inspectedUntil",v.inspectedUntil);stock.put(key.toString(),row);});n.put("exchanges",stock);
        var trips=new ListTag();
        for(var t:loads){var row=new CompoundTag();row.putLong("id",t.id);row.putLong("from",t.source);row.putLong("to",t.destination);
            if(t.originalDriver!=null)row.putUUID("originalDriver",t.originalDriver);
            if(t.loading!=null)row.putLong("loading",t.loading.asLong());if(t.stop!=null)row.putLong("stop",t.stop.asLong());if(t.originalStop!=null)row.putLong("originalStop",t.originalStop.asLong());
            if(t.vehicle!=null)row.putUUID("vehicle",t.vehicle);if(t.driver!=null)row.putUUID("driver",t.driver);row.putInt("signed",t.signed);row.putInt("returned",t.returned);row.putBoolean("back",t.returning);row.putString("reason",t.reason);
            row.putInt("cargo",t.cargo);row.putBoolean("motor",t.motor);row.putLongArray("road",t.road);row.putInt("step",t.step);row.putLong("due",t.due);if(t.commodity!=CivicCommodity.BREAD)row.putString("commodity",t.commodity.id);trips.add(row);}
        n.put("loads",trips);return n;
    }
    void load(CompoundTag n){
        serial=n.getLong("serial");last=n.contains("last")?n.getLong("last"):-1;
        var fleet=n.getCompound("carriers");for(var k:fleet.getAllKeys())trucks.put(Long.parseLong(k),DistrictCampaign.load(fleet.getCompound(k)));
        for(var r:n.getList("receipts",Tag.TAG_COMPOUND))receipts.add((CompoundTag)r.copy());
        var stock=n.getCompound("exchanges");
        for(var key:stock.getAllKeys()){
            var row=stock.getCompound(key);var a=row.getIntArray("stock");
            if(a.length==3){var v=new Exchange();v.dispatch=a[0];v.demand=a[1];v.waiting=a[2];v.inspectedUntil=row.getLong("inspectedUntil");offices.put(Long.parseLong(key),v);}
            else{
                // `.29` pre-release snapshots stored only a checked bit; honor it for one lease window.
                a=stock.getIntArray(key);if(a.length==4){var v=new Exchange();v.dispatch=a[0];v.demand=a[1];v.waiting=a[2];v.inspectedUntil=a[3]!=0?n.getLong("last")+600:-1;offices.put(Long.parseLong(key),v);}
            }
        }
        for(var tag:n.getList("loads",Tag.TAG_COMPOUND)){var r=(CompoundTag)tag;
            var t=new Load(r.getLong("id"),r.getLong("from"),r.getLong("to"),r.getInt("cargo"),r.getLongArray("road"),r.getLong("due"));
            t.step=r.getInt("step");t.motor=r.getBoolean("motor");t.signed=r.getInt("signed");t.returned=r.getInt("returned");t.returning=r.getBoolean("back");
            t.loading=r.contains("loading")?BlockPos.of(r.getLong("loading")):null;
            t.stop=r.contains("stop")?BlockPos.of(r.getLong("stop")):t.road.length==0?null:BlockPos.of(t.road[t.road.length-1]);t.originalStop=r.contains("originalStop")?BlockPos.of(r.getLong("originalStop")):t.stop;
            if(r.hasUUID("vehicle"))t.vehicle=r.getUUID("vehicle");if(r.hasUUID("driver"))t.driver=r.getUUID("driver");t.originalDriver=r.hasUUID("originalDriver")?r.getUUID("originalDriver"):t.driver;if(r.contains("reason"))t.reason=r.getString("reason");if(r.contains("commodity"))t.commodity=CivicCommodity.byId(r.getString("commodity"));loads.add(t);}
    }
}
