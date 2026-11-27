package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.city.*;
import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.OutbreakData;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import com.codex.blacklight.network.CityFrontView.Intent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;

/** Server-owned street patrols and existing native garage vehicles share a bounded fleet budget. */
public final class VehiclePatrolSystem {
    private static final Map<ServerLevel,Long> LAST=new WeakHashMap<>();
    private static final Map<ServerLevel,Integer> CURSORS=new WeakHashMap<>();
    private static final String POST="BlacklightServicePost", UNTIL="BlacklightServiceUntil";
    private VehiclePatrolSystem(){}

    static boolean eligible(ServerLevel level,MilitaryVehicle vehicle){
        if(level==null||!level.getServer().isSameThread()||vehicle==null||vehicle.level()!=level
                ||level.getEntity(vehicle.getUUID())!=vehicle||vehicle.isRemoved()||vehicle.health()<=0
                ||!automatic(vehicle)||!level.isPositionEntityTicking(vehicle.blockPosition()))return false;
        if(!RedZoneVehicleSpawns.automatic(vehicle)){
        var garage=VehicleGarageService.data(level).garage(vehicle.currentHome()).orElse(null);
        if(garage==null||!garage.baseId().equals(vehicle.nativeOrigin())||garage.faction()!=vehicle.faction()
                ||!garage.dimension().equals(level.dimension().location().toString()))return false;
        var slot=garage.slots().get(vehicle.chassisId());
        if(slot==null||slot.state()!=VehicleGarageData.State.ISSUED||!vehicle.getUUID().equals(slot.vehicle()))return false;
        var base=MilitaryBaseAccess.find(level,garage.baseId()).orElse(null);
        if(base==null||!base.operational())return false;
        }
        if(!(vehicle.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver)
                ||driver.faction()!=vehicle.faction()||!MilitaryVehicle.crewOperational(driver))return false;
        if(!vehicle.chassisId().equals("truck")&&!(vehicle.occupant(VehicleDefinition.Job.GUNNER) instanceof MilitarySoldier))return false;
        return vehicle.getPassengers().stream().allMatch(p->p instanceof MilitarySoldier s
                &&s.faction()==vehicle.faction()&&MilitaryVehicle.crewOperational(s)&&!MilitaryHomeSystem.ordered(s));
    }
    private static boolean automatic(MilitaryVehicle vehicle){return VehicleGarageService.automatic(vehicle)||RedZoneVehicleSpawns.automatic(vehicle);}
    static boolean free(ServerLevel level,MilitaryVehicle vehicle,long now){
        return eligible(level,vehicle)&&vehicle.getPersistentData().getLong(UNTIL)<=now&&VehicleFleetSavedData.get(level)
                .vehicleFleet(vehicle.getUUID()).filter(f->f.automaticPatrol()&&!f.supplyReturn()&&f.mission()!=VehicleFleet.Mission.RETURN).isPresent();
    }
    public static boolean survey(ServerLevel level,BlockPos post,boolean watch,BlockPos sector){
        if(!allowed(level)||!CityTravel.isCity(level.dimension())||!level.isPositionEntityTicking(post))return false;
        var vehicles=level.getEntitiesOfClass(MilitaryVehicle.class,new net.minecraft.world.phys.AABB(post).inflate(96),
                v->(v.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH)==watch&&free(level,v,level.getGameTime()));
        vehicles.sort(Comparator.comparingDouble(v->v.distanceToSqr(post.getCenter())));
        for(var v:vehicles){
            var fleet=VehicleFleetSavedData.get(level).vehicleFleet(v.getUUID()).orElse(null);
            if(fleet!=null&&CityReconPatrol.request(level,fleet,v,sector))return true;
        }return false;
    }
    static boolean allowed(ServerLevel level){
        return MilitaryCampaignSystem.enabled(level)&&MilitaryCampaignConfig.VEHICLE_PATROLS.get()
                &&OutbreakData.get(level.getServer()).active()
                &&level.getDifficulty()!=Difficulty.PEACEFUL&&level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
    }
    /** The district may borrow one available NPC patrol. Manual fleet orders revoke automatic authority. */
    public static MilitaryVehicle districtSupport(ServerLevel level,UUID post,BlockPos point,boolean watch,Intent order,long now){
        if(!allowed(level) || order==Intent.HOLD || order==Intent.FALLBACK)return null;
        var fleets=VehicleFleetSavedData.get(level);
        var candidates=level.getEntitiesOfClass(MilitaryVehicle.class,new net.minecraft.world.phys.AABB(point).inflate(96),
                v->(v.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH)==watch && !v.emplacement()&&v.playerOwner()==null && !v.controlLocked());
        candidates.sort(Comparator.comparingDouble(v->v.distanceToSqr(point.getCenter())));
        for(var v:candidates){
            var fleet=fleets.vehicleFleet(v.getUUID()).orElse(null);
            if(fleet==null||!fleet.automaticPatrol()||fleet.supplyReturn()||!eligible(level,v))continue;
            var tag=v.getPersistentData();
            boolean retained=tag.hasUUID(POST)&&post.equals(tag.getUUID(POST))&&tag.getLong(UNTIL)>now;
            if(!retained && tag.getLong(UNTIL)>now)continue;
            boolean useful=switch(order){
                case AID -> v.fieldEquipment()==FieldEquipment.KITCHEN && v.serviceStock()>0;
                case TRIAGE -> v.fieldEquipment()==FieldEquipment.MEDICAL && v.serviceStock()>0;
                case RECOVER -> v.fieldEquipment()==FieldEquipment.WORKSHOP && v.serviceStock()>0;
                case PROTECT -> v.fieldEquipment()==FieldEquipment.MEDICAL && v.serviceStock()>0 || v.chassisId().equals("apc");
                case AIR_WATCH->v.fieldEquipment()==FieldEquipment.AIR_DEFENCE&&v.serviceStock()>0;
                case FIRE_SUPPORT->v.fieldEquipment()==FieldEquipment.HOWITZER&&v.serviceStock()>0;
                case CLEAR,ESCORT,SCREEN -> !v.chassisId().equals("truck")&&(!v.fieldEquipment().armed()||v.fieldEquipment()==FieldEquipment.RECON_HUMVEE);
                default -> false;
            };
            if(!useful)continue;
            var destination=order==Intent.RECOVER?point.south(4):point.south(5);
            var old=fleet.target();
            boolean changed=old==null||destination.distToCenterSqr(old.x(),old.y(),old.z())>36;
            if((!retained||changed) && !VehicleFleetSystem.automaticMission(level,fleet.id(),"MOVE",destination))continue;
            tag.putUUID(POST,post);tag.putLong(UNTIL,now+100);return v;
        }
        return null;
    }
    /** Budgeted loaded-world queries. Ambient reinforcements never require a base or request terrain. */
    public static void tick(ServerLevel level){
        if(level==null||!level.getServer().isSameThread()||level.getGameTime()%100!=0
                ||Objects.equals(LAST.put(level,level.getGameTime()),level.getGameTime()))return;
        var data=VehicleFleetSavedData.get(level);boolean allowed=allowed(level);int active=0;
        for(var fleet:data.fleets())if(fleet.automaticPatrol()){
            if(fleet.vehicles().size()!=1){fleet.automaticPatrol(false);data.setDirty();continue;}
            if(!(level.getEntity(fleet.vehicles().getFirst()) instanceof MilitaryVehicle vehicle))continue;
            if(!automatic(vehicle)||vehicle.getPassengers().stream().anyMatch(p->p instanceof MilitarySoldier s&&MilitaryHomeSystem.ordered(s))){
                fleet.automaticPatrol(false);data.setDirty();continue;
            }
            boolean ready=allowed&&active<MilitaryCampaignConfig.VEHICLE_PATROL_LIMIT.get()&&eligible(level,vehicle);
            if(!ready){
                if(fleet.mission()!=VehicleFleet.Mission.GUARD)VehicleFleetSystem.automaticMission(level,fleet.id(),"GUARD",vehicle.blockPosition());
                continue;
            }
            active++;
            var service=vehicle.getPersistentData();
            if(service.getLong(UNTIL)>level.getGameTime())continue;
            if(service.hasUUID(POST)){
                service.remove(POST);service.remove(UNTIL);
                VehicleFleetSystem.automaticMission(level,fleet.id(),"GUARD",vehicle.blockPosition());
            }
            if(CityReconPatrol.step(level,fleet,vehicle))continue;
            if((fleet.mission()==VehicleFleet.Mission.GUARD||fleet.status()==VehicleFleet.Status.BLOCKED||fleet.status()==VehicleFleet.Status.COMPLETE)&&!fleet.supplyReturn()){
                var garage=VehicleGarageService.data(level).garage(vehicle.currentHome()).orElse(null);
                (fleet.ambientPatrol()?RedZoneVehicleSpawns.destination(level,vehicle):VehicleGarageService.patrolDestination(level,vehicle,garage))
                        .ifPresent(at->VehicleFleetSystem.automaticMission(level,fleet.id(),"PATROL",at));
            }
        }
        if(!allowed||level.players().isEmpty())return;
        RedZoneVehicleSpawns.tick(level,active);
        active=(int)data.fleets().stream().filter(VehicleFleet::automaticPatrol).filter(f->f.ambientPatrol()||f.vehicles().stream().anyMatch(id->level.getEntity(id) instanceof MilitaryVehicle v&&eligible(level,v))).count();
        if(active>=MilitaryCampaignConfig.VEHICLE_PATROL_LIMIT.get())return;
        var garages=VehicleGarageService.data(level).garages();if(garages.isEmpty())return;
        int first=Math.floorMod(CURSORS.getOrDefault(level,0),garages.size());CURSORS.put(level,(first+4)%garages.size());
        for(int i=0;i<Math.min(4,garages.size())&&active<MilitaryCampaignConfig.VEHICLE_PATROL_LIMIT.get();i++){
            var garage=garages.get((first+i)%garages.size());
            for(String chassis:List.of("apc","tank","truck")){
                if(active>=MilitaryCampaignConfig.VEHICLE_PATROL_LIMIT.get())break;
                var slot=garage.slots().get(chassis);
                if(slot.vehicle()==null||!(level.getEntity(slot.vehicle()) instanceof MilitaryVehicle vehicle)
                        ||data.vehicleFleet(vehicle.getUUID()).isPresent()||!eligible(level,vehicle)
                        ||!VehicleSupplyRules.readyToResume(vehicle.definition(),vehicle.inventory(),vehicle.health())
                        ||level.players().stream().noneMatch(p->!p.isSpectator()&&p.distanceToSqr(vehicle)<256*256))continue;
                var target=VehicleGarageService.patrolDestination(level,vehicle,garage);if(target.isEmpty())continue;
                var fleet=VehicleFleetSystem.createAutomaticPatrol(level,vehicle);if(fleet.isEmpty())continue;
                if(VehicleFleetSystem.automaticMission(level,fleet.get(),"PATROL",target.get()))active++;
            }
        }
    }
}
