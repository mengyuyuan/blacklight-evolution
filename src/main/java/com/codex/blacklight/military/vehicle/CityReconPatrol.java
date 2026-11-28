package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.city.UrbanSurvey;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.MilitaryFaction;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Scout orders live on the original patrol chassis and use the normal driving and resupply system. */
final class CityReconPatrol {
    private static final String GOAL="ReconDestination",START="ReconDeparture",UNTIL="ReconExpires",NEXT="ReconNext",WING="ReconWing";
    private CityReconPatrol(){}
    static boolean step(ServerLevel level,VehicleFleet fleet,MilitaryVehicle lead){
        if(!CityTravel.isCity(level.dimension())||fleet.supplyReturn())return false;
        var tag=lead.getPersistentData();long now=level.getGameTime();
        if(tag.contains(GOAL)){
            var to=BlockPos.of(tag.getLong(GOAL));var from=BlockPos.of(tag.getLong(START));
            boolean assigned=(fleet.mission()==VehicleFleet.Mission.MOVE||fleet.mission()==VehicleFleet.Mission.CLEAR_AREA)
                    &&fleet.target()!=null&&to.distToCenterSqr(fleet.target().x(),fleet.target().y(),fleet.target().z())<2;
            if(assigned&&now<=tag.getLong(UNTIL)&&fleet.status()!=VehicleFleet.Status.BLOCKED){
                boolean humvee=lead.fieldEquipment()==FieldEquipment.RECON_HUMVEE;
                if(humvee){
                    boolean watch=lead.faction()==MilitaryFaction.BLACKWATCH;
                    net.minecraft.world.entity.Mob spotter=lead.occupant(VehicleDefinition.Job.DRIVER) instanceof net.minecraft.world.entity.Mob m?m:null;
                    level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,lead.getBoundingBox().inflate(40),
                            t->t.isAlive()&&!t.isRemoved()&&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(t)
                                    &&(!(t instanceof net.minecraft.world.entity.player.Player p)||(!p.isCreative()&&!p.isSpectator()
                                    &&(spotter!=null?!com.codex.blacklight.disguise.DisguiseSystem.fooled(spotter,p):!p.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE).isDisguised())))
                                    &&VehicleDamageBridge.loaded(level,lead.getEyePosition(),t.getBoundingBox().getCenter())
                                    &&level.clip(new net.minecraft.world.level.ClipContext(lead.getEyePosition(),t.getBoundingBox().getCenter(),
                                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,lead)).getType()==net.minecraft.world.phys.HitResult.Type.MISS)
                            .stream().min(Comparator.comparingDouble(lead::distanceToSqr))
                            .ifPresent(contact->com.codex.blacklight.military.ReconFireNet.publish(level,contact,watch,lead.getUUID(),84));
                }
                if(to.closerToCenterThan(lead.position(),8)&&from.distSqr(lead.blockPosition())>=12*12
                        && Math.floorDiv(to.getX(),256)==Math.floorDiv(lead.getBlockX(),256)&&Math.floorDiv(to.getZ(),256)==Math.floorDiv(lead.getBlockZ(),256)){
                    int arrived=humvee?2:1;
                    if(tag.hasUUID(WING)&&level.getEntity(tag.getUUID(WING)) instanceof MilitaryVehicle wing&&wing.distanceToSqr(lead)<24*24
                            &&VehiclePatrolSystem.eligible(level,wing)&&VehicleFleetSavedData.get(level).vehicleFleet(wing.getUUID())
                            .filter(f->f.automaticPatrol()&&!f.supplyReturn()&&f.mission()==VehicleFleet.Mission.MOVE).isPresent())arrived++;
                    UrbanSurvey.reportRecon(level,from,lead.blockPosition(),arrived,lead.faction()==MilitaryFaction.BLACKWATCH);
                }else return true;
            }
            tag.remove(GOAL);tag.remove(WING);tag.putLong(NEXT,now+(lead.fieldEquipment()==FieldEquipment.RECON_HUMVEE?260:400));
            if(assigned)VehicleFleetSystem.automaticMission(level,fleet.id(),"GUARD",lead.blockPosition());
            return assigned;
        }
        if(now<tag.getLong(NEXT)||fleet.status()==VehicleFleet.Status.BLOCKED||fleet.mission()==VehicleFleet.Mission.RETURN)return false;
        return assign(level,fleet,lead,null);
    }
    static boolean request(ServerLevel level,VehicleFleet fleet,MilitaryVehicle lead,BlockPos sector){
        if(lead.getPersistentData().contains(GOAL)||fleet.supplyReturn()||lead.getPersistentData().getLong(NEXT)>level.getGameTime())return false;
        return assign(level,fleet,lead,sector);
    }
    private static boolean assign(ServerLevel level,VehicleFleet fleet,MilitaryVehicle lead,BlockPos sector){
        long now=level.getGameTime();var tag=lead.getPersistentData();
        var origin=lead.position();
        int first=Math.floorMod(lead.getUUID().hashCode()+(int)(now/400),4);
        for(int i=0;i<4;i++){
            double angle=Math.toRadians(lead.getYRot()+90*((first+i)%4));
            var dest=origin.add(Math.sin(angle)*32,0,Math.cos(angle)*32);
            if(sector!=null&&(Math.floorDiv(lead.getBlockX(),256)!=Math.floorDiv(sector.getX(),256)||Math.floorDiv(lead.getBlockZ(),256)!=Math.floorDiv(sector.getZ(),256))){
                int x=Math.floorDiv(sector.getX(),256)*256,z=Math.floorDiv(sector.getZ(),256)*256;
                dest=new net.minecraft.world.phys.Vec3(Math.clamp(origin.x+(i==1?16:i==2?-16:0),x+12,x+243),origin.y,
                        Math.clamp(origin.z+(i==3?16:0),z+12,z+243));
                angle=Math.atan2(dest.x-origin.x,dest.z-origin.z);
            }
            if(sector!=null&&(Math.floorDiv(BlockPos.containing(dest).getX(),256)!=Math.floorDiv(sector.getX(),256)
                    ||Math.floorDiv(BlockPos.containing(dest).getZ(),256)!=Math.floorDiv(sector.getZ(),256)))continue;
            if(!level.isPositionEntityTicking(BlockPos.containing(dest))||!VehicleGarageService.lane(level,lead,origin,dest))continue;
            var goal=BlockPos.containing(dest);
            boolean watch=lead.faction()==MilitaryFaction.BLACKWATCH;
            boolean sweep=!lead.chassisId().equals("truck")&&UrbanSurvey.reportedHot(level,goal,watch);
            if(!VehicleFleetSystem.automaticMission(level,fleet.id(),sweep?"CLEAR_AREA":"MOVE",goal))return false;
            tag.putLong(GOAL,goal.asLong());tag.putLong(START,lead.blockPosition().asLong());tag.putLong(UNTIL,now+Math.max(900,(int)origin.distanceTo(dest)*12));
            var followers=level.getEntitiesOfClass(MilitaryVehicle.class,lead.getBoundingBox().inflate(40),v->v!=lead&&v.faction()==lead.faction()
                    &&!v.getPersistentData().contains(GOAL)&&v.getPersistentData().getLong(NEXT)<=now&&VehiclePatrolSystem.free(level,v,now));
            followers.sort(Comparator.comparingDouble(lead::distanceToSqr));
            for(var v:followers){
                var station=BlockPos.containing(dest.add(-Math.sin(angle)*10,0,-Math.cos(angle)*10));
                var wing=VehicleFleetSavedData.get(level).vehicleFleet(v.getUUID()).orElse(null);
                if(wing==null||!VehicleGarageService.lane(level,v,v.position(),station.getBottomCenter())
                        ||!VehicleFleetSystem.automaticMission(level,wing.id(),"MOVE",station))continue;
                v.getPersistentData().putLong(NEXT,now+900);tag.putUUID(WING,v.getUUID());break;
            }
            UrbanSurvey.depart(level,lead.blockPosition(),goal,tag.hasUUID(WING)?2:1,sweep,watch);return true;
        }
        if(sector==null)tag.putLong(NEXT,now+200);return false;
    }
}
