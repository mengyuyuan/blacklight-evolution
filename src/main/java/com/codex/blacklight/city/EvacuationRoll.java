package com.codex.blacklight.city;

import com.codex.blacklight.network.TheaterView;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

/** One entry per original applicant. Only off-camera travellers on a mapped road are held here as bodies. */
final class EvacuationRoll {
    enum State { WAIT, ROAD, WALK, CAMP, LOST }
    private record Entry(long home,UUID office,State state,long time){}
    private final Map<UUID,Entry> entries=new HashMap<>();
    private final Map<UUID,Trip> journeys=new LinkedHashMap<>();
    private static final class Trip {
        final CompoundTag body;List<BlockPos> path;int step;long due;UUID camp;
        Trip(CompoundTag body,List<BlockPos> path,int step,long due,UUID camp){this.body=body;this.path=path;this.step=step;this.due=due;this.camp=camp;}
        BlockPos at(){return path.get(step);}
    }
    void note(MilitaryCampaignData d,CityResident resident,long now,State state){
        var home=resident.residence();var o=d.civil.at(home);var id=resident.getUUID();var old=entries.get(id);
        if(o==null){if(old!=null&&!journeys.containsKey(id)){entries.remove(id);d.setDirty();}return;}
        if(state==State.LOST&&old==null)return;
        long cell=DistrictTerritory.cell(home);if(old!=null&&old.home==cell&&old.office.equals(o.post())&&old.state==state&&now-old.time<200)return;
        entries.put(id,new Entry(cell,o.post(),state,now));d.setDirty();
    }
    TheaterView.Roll summary(long cell,UUID office){int[] counts=new int[State.values().length];long last=-1;
        for(var r:entries.values())if(r.home==cell&&r.office.equals(office)){counts[r.state.ordinal()]++;last=Math.max(last,r.time);}
        return new TheaterView.Roll(counts[0]+counts[1],counts[2],counts[3],counts[4],counts[1],last);}
    private static boolean watched(ServerLevel l,BlockPos pos){return l.players().stream().anyMatch(p->p.isAlive()&&pos.closerToCenterThan(p.position(),64));}
    private static List<BlockPos> route(BlockPos from,BlockPos to){if(Math.abs(from.getY()-64)>4||Math.abs(to.getY()-64)>4)return List.of();var road=ReliefRoads.between(from,to);
        if(road.isEmpty()||road.getFirst().distSqr(from)>12*12||road.getLast().distSqr(to)>12*12)return List.of();return road;}
    boolean depart(ServerLevel l,MilitaryCampaignData d,CityResident r,DistrictCampaign.Post dest){
        if(!OutsideRelief.supported(l)||r.distanceToSqr(dest.box.getCenter())<48*48||watched(l,r.blockPosition())||r.isPassenger()||r.isVehicle()||r.isLeashed()||r.isNoAi()||r.hurtTime>0||!r.isAlive())return false;
        UUID id=r.getUUID();if(journeys.containsKey(id)||!Boolean.FALSE.equals(dest.campBeds.get(id)))return false;
        var path=route(r.blockPosition(),dest.box);if(path.size()<3)return false;
        var body=r.saveWithoutId(new CompoundTag());journeys.put(id,new Trip(body,path,0,l.getGameTime()+20,dest.id));note(d,r,l.getGameTime(),State.WALK);r.parkForJourney();d.setDirty();return true;
    }
    void sendRegistered(ServerLevel l,MilitaryCampaignData d,BlockPos gate,DistrictCampaign.Post dest,CivilProtection.Order o){long cell=DistrictTerritory.cell(gate);var counts=d.households.counts(cell);if(counts==null||counts[0]==0||CivilProtection.openings(l,d,dest)<=0)return;
        var path=route(gate,dest.box);if(path.size()<3)return;var citizen=d.households.next(cell,l.getDayTime());if(citizen==null)return;var r=ModEntities.CITY_RESIDENT.get().create(l);r.setUUID(citizen.id());r.setPos(gate.getBottomCenter());r.setPersistenceRequired();var body=r.saveWithoutId(new CompoundTag());var id=r.getUUID();
        body.putLong("Residence",gate.asLong());body.putLong("MeetingPlace",gate.asLong());body.putUUID("CivilCamp",dest.id);body.putLong("NextMeal",l.getGameTime()+2400);body.putInt("CityRegisterState",CityHouseholds.ROAD);
        body.putInt("CityRosterSlot",citizen.serial());if(citizen.hungry())body.putLong("NextMeal",l.getGameTime());
        if(watched(l,gate)){if(!l.isPositionEntityTicking(gate)||!l.noCollision(r)||!l.getEntities(r,r.getBoundingBox()).isEmpty()||!l.getBlockState(gate.below()).isFaceSturdy(l,gate.below(),net.minecraft.core.Direction.UP))return;
            r.load(body);if(!l.addFreshEntity(r))return;
        }else journeys.put(id,new Trip(body,path,0,l.getGameTime()+20,dest.id));
        d.households.move(cell,0,CityHouseholds.ROAD);dest.campBeds.put(id,false);entries.put(id,new Entry(cell,o.post(),State.WALK,l.getGameTime()));d.setDirty();}
    void tick(ServerLevel l,MilitaryCampaignData d){long now=l.getGameTime();if(now%20!=0)return;if(d.households.advance(now))d.setDirty();d.civil.sendHouseholds(l,d);
        for(var it=journeys.entrySet().iterator();it.hasNext();){var pair=it.next();UUID id=pair.getKey();var t=pair.getValue();if(now<t.due)continue;t.due=now+20;
            var home=BlockPos.of(t.body.getLong("Residence"));var order=d.civil.at(home);var dest=DistrictOperations.post(d,t.camp);var at=t.at();
            if(SwarmCampaignSystem.existing(l,id)!=null){it.remove();d.setDirty();continue;}
            boolean valid=order!=null&&dest!=null&&order.network().contains(dest.id)&&Boolean.FALSE.equals(dest.campBeds.get(id))&&CivilProtection.honors(l,d,dest,id);
            if(!valid&&order!=null&&!order.network().isEmpty()){
                var alternate=CivilProtection.destination(l,d,order,home);var path=alternate==null?List.<BlockPos>of():route(at,alternate.box);
                if(!path.isEmpty()){if(dest!=null)dest.campBeds.remove(id);alternate.campBeds.put(id,false);t.camp=alternate.id;t.body.putUUID("CivilCamp",t.camp);t.path=path;t.step=0;valid=true;d.setDirty();}}
            if(!valid||watched(l,at)||t.step+1>=t.path.size()){
                if(!valid){var record=entries.get(id);if(record!=null&&record.state!=State.WAIT){entries.put(id,new Entry(record.home,record.office,State.WAIT,now));d.setDirty();}}
                if(!l.isPositionEntityTicking(at))continue;
                var r=ModEntities.CITY_RESIDENT.get().create(l);if(r==null)continue;r.load(t.body);
                for(var spot:List.of(at,at.east(),at.west(),at.north(),at.south())){if(!l.isPositionEntityTicking(spot))continue;r.setPos(spot.getBottomCenter());
                    if(l.getBlockState(spot.below()).isFaceSturdy(l,spot.below(),net.minecraft.core.Direction.UP)&&l.noCollision(r)&&l.getEntities(r,r.getBoundingBox()).isEmpty()&&l.addFreshEntity(r)){it.remove();d.setDirty();break;}}continue;
            }
            var next=t.path.get(t.step+1);if(d.occupied(next)||l.isPositionEntityTicking(next)&&(!l.getBlockState(next).getCollisionShape(l,next).isEmpty()||!l.getBlockState(next.above()).getCollisionShape(l,next.above()).isEmpty())){
                var row=entries.get(id);if(row!=null)entries.put(id,new Entry(row.home,row.office,State.ROAD,now));var diversion=ReliefRoads.bypass(at,dest.box,next,d);if(diversion.size()>1){t.path=diversion;t.step=0;}else t.due=now+200;d.setDirty();continue;}
            t.step++;var row=entries.get(id);if(row!=null)entries.put(id,new Entry(row.home,row.office,State.WALK,now));d.setDirty();
        }}
    CompoundTag save(){var tag=new CompoundTag();var rows=new ListTag();entries.forEach((id,r)->{var n=new CompoundTag();n.putUUID("id",id);n.putUUID("office",r.office);n.putLong("home",r.home);n.putString("state",r.state.name());n.putLong("time",r.time);rows.add(n);});tag.put("people",rows);
        var trips=new ListTag();journeys.forEach((id,t)->{var n=new CompoundTag();n.put("body",t.body.copy());n.putUUID("camp",t.camp);n.putLongArray("road",t.path.stream().mapToLong(BlockPos::asLong).toArray());n.putInt("step",t.step);n.putLong("due",t.due);trips.add(n);});tag.put("road",trips);return tag;}
    void load(CompoundTag tag){for(var v:tag.getList("people",10)){var n=(CompoundTag)v;entries.put(n.getUUID("id"),new Entry(n.getLong("home"),n.getUUID("office"),State.valueOf(n.getString("state")),n.getLong("time")));}
        for(var v:tag.getList("road",10)){var n=(CompoundTag)v;var body=n.getCompound("body");var path=Arrays.stream(n.getLongArray("road")).mapToObj(BlockPos::of).toList();journeys.put(body.getUUID("UUID"),new Trip(body.copy(),path,n.getInt("step"),n.getLong("due"),n.getUUID("camp")));}}
}
