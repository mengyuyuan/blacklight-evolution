package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.TheaterView.Billet;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.Container;
import net.minecraft.world.phys.AABB;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleRegistry;

/** Billets are establishment, not spawned bodies. Only reported identities count towards a muster. */
final class ServiceCompany {
    enum Duty { STATION, FLIGHT, LINE }
    final Map<UUID,Duty> names=new LinkedHashMap<>();
    final Set<UUID> lost=new HashSet<>();
    private final Map<UUID,BlockPos> benches=new LinkedHashMap<>();
    boolean commissioned;
    void assign(UUID id,Duty duty){names.put(id,duty);}
    boolean knows(UUID id){return names.containsKey(id);}
    void maintain(ServerLevel l,DistrictCampaign.Post post){if(!commissioned&&benches.isEmpty()||post.retreat>0||l.getGameTime()%100!=0||!l.isPositionEntityTicking(post.box)||MilitaryCampaignData.get(l).occupied(post.box))return;
        if(post.box.equals(HarborLayout.post(true))&&HarborCondition.unavailable(l,false)){
            for(var entry:names.entrySet())if(entry.getValue()==Duty.STATION&&!lost.contains(entry.getKey())
                    &&l.getEntity(entry.getKey()) instanceof MilitarySoldier tech&&tech.tacticsAvailable()&&tech.getTarget()==null){
                ShipDamageControl.attendMooredShip(l,post,tech);
            }
            return;
        }
        if(post.box.equals(WingStation.ESCORT)&&HarborCondition.unavailable(l,true))return;
        if(!benches.isEmpty())relieve(l,MilitaryCampaignData.get(l),post);
        var claimedFrames=new HashSet<UUID>();
        for(var entry:names.entrySet())if(!lost.contains(entry.getKey())&&l.getEntity(entry.getKey()) instanceof MilitarySoldier tech&&tech.tacticsAvailable()&&tech.getTarget()==null){
            var bench=benches.get(entry.getKey());if(bench!=null){if(!l.isPositionEntityTicking(bench)||!l.getBlockState(bench).is(entry.getValue()==Duty.LINE?Blocks.SMITHING_TABLE:Blocks.CARTOGRAPHY_TABLE))continue;
                if(tech.distanceToSqr(bench.getCenter())>64){if(tech.distanceToSqr(bench.getCenter())<=48*48)tech.getNavigation().moveTo(bench.getX()+.5,bench.getY(),bench.getZ()+.5,.9);continue;}
                if(entry.getValue()==Duty.STATION&&l.getBlockEntity(bench.east()) instanceof Container bin){for(var gun:l.getEntitiesOfClass(MilitaryVehicle.class,new AABB(bench).inflate(10),v->v.fieldEquipment().armed()&&v.playerOwner()==null&&!v.controlLocked()&&v.driveLoad()==0&&v.faction()==tech.faction()&&tech.hasLineOfSight(v))){String ammo=gun.fieldEquipment()==com.codex.blacklight.military.vehicle.FieldEquipment.AIR_DEFENCE||gun.fieldEquipment()==com.codex.blacklight.military.vehicle.FieldEquipment.RECON_HUMVEE?"autocannon_round":"tank_he_shell";int slot=find(bin,VehicleRegistry.item(ammo));if(slot>=0&&gun.inventory().addAmmunition(ammo,1)==1){bin.removeItem(slot,1);bin.setChanged();gun.syncVehicleState();break;}}}}
            if(entry.getValue()==Duty.STATION&&("navy".equals(post.service)||"escort".equals(post.service))){
                ShipDamageControl.attendMooredShip(l,post,tech);
            }
            if(entry.getValue()==Duty.LINE){
                var frames=new LinkedHashSet<>(post.aircraft.keySet());
                if(post.reliefPlane!=null)frames.add(post.reliefPlane);
                frames.addAll(post.extraReliefPlanes.values());
                var planes=frames.stream().map(l::getEntity)
                    .filter(com.codex.blacklight.military.aircraft.WingAircraft.class::isInstance)
                    .map(com.codex.blacklight.military.aircraft.WingAircraft.class::cast)
                    .filter(p->p.isAlive()&&p.status().equals("berth"))
                    .sorted(Comparator.comparing((com.codex.blacklight.military.aircraft.WingAircraft p)->claimedFrames.contains(p.getUUID()))
                            .thenComparingDouble(p->p.getHealth()/p.getMaxHealth())).toList();
                boolean serviced=false;
                for(var plane:planes)if(plane.serviceAtBerth(l,tech)){claimedFrames.add(plane.getUUID());serviced=true;break;}
                if(!serviced)for(var plane:planes)if(plane.prepareStore(l,tech)){claimedFrames.add(plane.getUUID());break;}
            }
        }}
    private void relieve(ServerLevel l,MilitaryCampaignData data,DistrictCampaign.Post post){
        long shift=l.getGameTime()/12000;
        for(var entry:Map.copyOf(benches).entrySet()){
            var id=entry.getKey();var at=entry.getValue();var duty=names.get(id);
            if(!l.isPositionEntityTicking(at)||!l.getBlockState(at).is(duty==Duty.LINE?Blocks.SMITHING_TABLE:Blocks.CARTOGRAPHY_TABLE))continue;
            var old=l.getEntity(id) instanceof MilitarySoldier s?s:null;
            if(!lost.contains(id)){
                if(old==null||!old.tacticsAvailable()||old.getTarget()!=null||old.distanceToSqr(at.getCenter())>64)continue;
                var tag=old.getPersistentData();
                if(!tag.contains("BlacklightWatch")){tag.putLong("BlacklightWatch",shift);continue;}
                if(tag.getLong("BlacklightWatch")==shift)continue;
            }
            var next=volunteer(l,data,at);if(next==null)continue;
            if(!lost.contains(id)){names.remove(id);old.getNavigation().stop();old.setAutomaticUnitJoin(true);}
            benches.remove(id);next.setPersistenceRequired();next.setAutomaticUnitJoin(false);
            next.getPersistentData().putLong("BlacklightWatch",shift);
            assign(next.getUUID(),duty);benches.put(next.getUUID(),at);data.setDirty();
        }
    }
    static boolean release(ServerLevel l,MilitaryCampaignData data,CommandAccess.Office office,DistrictCampaign.Post post,BlockPos bench){
        if(office==null||!office.commands(post)||post.retreat>0||data.occupied(post.box)||!l.isPositionEntityTicking(post.box))return false;
        var roll=post.company;
        for(var it=roll.benches.entrySet().iterator();it.hasNext();){
            var entry=it.next();if(!entry.getValue().equals(bench)||roll.lost.contains(entry.getKey()))continue;
            if(!(l.getEntity(entry.getKey()) instanceof MilitarySoldier soldier)||!soldier.isAlive()||soldier.isPassenger())continue;
            it.remove();roll.names.remove(entry.getKey());soldier.getNavigation().stop();soldier.setAutomaticUnitJoin(true);
            data.setDirty();return true;
        }
        return false;
    }
    private static int find(Container bin,net.minecraft.world.item.Item item){for(int i=0;i<bin.getContainerSize();i++)if(bin.getItem(i).is(item))return i;return -1;}
    static boolean expand(ServerLevel l,MilitaryCampaignData data,CommandAccess.Office office,DistrictCampaign.Post post,BlockPos bench,Duty duty){
        if(office==null||!office.commands(post)||post.watch||data.occupied(post.box)||post.retreat>0||!l.isPositionEntityTicking(bench)||!l.isPositionEntityTicking(post.box)||post.box.distSqr(bench)>112*112||duty==Duty.FLIGHT)return false;
        boolean line=duty==Duty.LINE;if(!post.service.equals("navy")&&!(line?post.service.equals("air"):post.service.equals("escort")))return false;
        if(!l.getBlockState(bench).is(line?Blocks.SMITHING_TABLE:Blocks.CARTOGRAPHY_TABLE)||!(l.getBlockEntity(bench.east()) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity bin))return false;
        if(line&&post.aircraft.values().stream().noneMatch(p->p.distSqr(bench)<=12*12)
                &&(post.reliefPad==null||post.reliefPad.distSqr(bench)>12*12)
                &&post.extraReliefPads.stream().noneMatch(p->p.distSqr(bench)<=12*12))return false;
        int slot=find(bin,VehicleRegistry.item("vehicle_repair_parts"));if(slot<0)return false;
        for(var route:data.lines)for(var site:route.posts)if(site.company.benches.entrySet().stream().anyMatch(e->e.getValue().equals(bench)&&!site.company.lost.contains(e.getKey())))return false;
        var roll=post.company;var tally=roll.report(l,post.service).stream().filter(b->b.duty().equals(duty.name())).findFirst().orElse(null);if(tally==null||tally.authorized()>=0&&tally.present()+tally.unknown()>=tally.authorized())return false;
        var recruit=volunteer(l,data,bench);if(recruit==null)return false;
        bin.removeItem(slot,1);bin.setChanged();recruit.setPersistenceRequired();recruit.setAutomaticUnitJoin(false);roll.assign(recruit.getUUID(),duty);roll.benches.put(recruit.getUUID(),bench.immutable());data.setDirty();return true;}
    private static MilitarySoldier volunteer(ServerLevel l,MilitaryCampaignData data,BlockPos bench){
        var crew=l.getEntitiesOfClass(MilitarySoldier.class,new AABB(bench).inflate(7),s->s.tacticsAvailable()&&!s.isTrafficCrew()&&!s.isLeashed()&&!s.isVehicle()&&s.getTarget()==null&&s.faction()==com.codex.blacklight.military.MilitaryFaction.MILITARY&&s.commandRole()==com.codex.blacklight.military.MilitaryRole.TROOPER&&!s.getPersistentData().contains(TheaterCommand.POSTING)&&!MilitaryHomeSystem.ordered(s)&&!MilitaryCampaignSystem.active(s)&&!data.theaters.values().stream().anyMatch(a->a.field.containsKey(s.getUUID())||a.officers.containsValue(s.getUUID()))&&data.lines.stream().noneMatch(c->s.getUUID().equals(c.driver)||c.posts.stream().anyMatch(p->p.guards.contains(s.getUUID())||p.company.knows(s.getUUID()))));
        return crew.stream().min(Comparator.comparingDouble(s->s.distanceToSqr(bench.getCenter()))).orElse(null);
    }
    static void pilot(MilitaryCampaignData data,DistrictCampaign.Post post,UUID frame,UUID who){
        if(who==null){if(post.pilots.remove(frame)!=null)data.setDirty();return;}
        if(who.equals(post.pilots.get(frame))&&post.company.names.get(who)==Duty.FLIGHT)return;
        for(var line:data.lines)for(var site:line.posts){site.pilots.values().removeIf(who::equals);if(site!=post&&!site.company.lost.contains(who))site.company.names.remove(who);}
        post.pilots.put(frame,who);post.company.assign(who,Duty.FLIGHT);data.setDirty();}
    List<Billet> report(ServerLevel l,String branch){int[] caps=switch(branch){case "air"->new int[]{10,2,18};case "navy"->new int[]{2650,2,22};case "escort"->new int[]{329,0,0};default->new int[0];};var out=new ArrayList<Billet>();
        for(int i=0;i<caps.length;i++){if(caps[i]==0)continue;var role=Duty.values()[i];int seen=0,away=0,dead=0;
            for(var e:names.entrySet())if(e.getValue()==role){if(lost.contains(e.getKey()))dead++;else if(l.getEntity(e.getKey()) instanceof MilitarySoldier m&&m.isAlive())seen++;else away++;}
            out.add(new Billet(role.name(),commissioned?caps[i]:-1,seen,away,dead));}return out;}
    CompoundTag save(){var n=new CompoundTag();n.putBoolean("commissioned",commissioned);var roll=new CompoundTag();names.forEach((id,d)->roll.putString(id.toString(),d.name()));n.put("names",roll);n.put("lost",DistrictCampaign.ids(lost));var stations=new CompoundTag();benches.forEach((id,p)->stations.putLong(id.toString(),p.asLong()));n.put("benches",stations);return n;}
    void load(CompoundTag n){commissioned=n.getBoolean("commissioned");var rows=n.getCompound("names");for(var k:rows.getAllKeys())names.put(UUID.fromString(k),Duty.valueOf(rows.getString(k)));var stations=n.getCompound("benches");for(var k:stations.getAllKeys())benches.put(UUID.fromString(k),BlockPos.of(stations.getLong(k)));DistrictCampaign.readIds(n,"lost",lost);}
}
