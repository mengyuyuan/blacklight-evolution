package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.*;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.AABB;
import static com.codex.blacklight.city.CorpsStores.Asset;

final class SiegeVehicles {
    private SiegeVehicles(){}
    static int issue(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,TheaterArmy a,TheaterArmy.Front f,int budget){
        if(f.vehicle!=null||f.committed()<2||budget<3||BattlefieldBudget.remaining(l.getServer())<3||l.getGameTime()<f.nextVehicle)return 0;
        f.nextVehicle=l.getGameTime()+60;
        Asset pick=null;
        for(var k:List.of(Asset.HOWITZER,Asset.TANK,Asset.APC))if(f.arms.hulls[k.ordinal()]>0&&f.arms.rounds[k.ordinal()]>0){pick=k;break;}
        if(pick==null)return 0;
        var faction=p.watch?MilitaryFaction.BLACKWATCH:MilitaryFaction.MILITARY;
        var v=VehicleRegistry.type(faction,pick.type()).create(l);
        if(v==null)return 0;
        for(var at:SwarmFieldBattle.ground(l,p.box.north(9))){
            v.setPos(at.getBottomCenter());v.setYRot(0);
            if(!VehicleKinematics.placementReady(v)||!l.getEntities(v,v.getBoundingBox().inflate(.5)).isEmpty())continue;
            if(!BattlefieldBudget.take(l.getServer(),3))return 0;
            var driver=(p.watch?ModEntities.BLACKWATCH_OFFICER:ModEntities.MILITARY_OFFICER).get().create(l);
            var gunner=(p.watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);
            if(driver==null||gunner==null)return 0;
            var crew=List.<MilitarySoldier>of(driver,gunner);
            if(!l.addFreshEntity(v))return 0;
            int crewRounds=Math.min(48,f.arms.rounds[Asset.RIFLE.ordinal()]);
            int remaining=crewRounds;
            for(var s:crew){s.setPos(v.position());s.setPersistenceRequired();s.setAutomaticUnitJoin(false);
                int issued=s==driver?(crewRounds+1)/2:remaining;remaining-=issued;
                s.initializeLoadout(new MilitaryLoadoutProfile(MilitaryLoadoutProfile.Duty.CARBINE,
                        new MilitaryLoadoutProfile.Gun("military_carbine",issued,0),null),"corps-crew");
                if(!l.addFreshEntity(s)||!s.startRiding(v,true)){crew.forEach(Entity::discard);v.discard();return 0;}}
            var fleet=VehicleFleetSystem.create(l,List.of(v),driver.getUUID());
            if(fleet.isEmpty()){crew.forEach(Entity::discard);v.discard();return 0;}
            for(var s:crew)a.embody(f,s.getUUID());
            f.arms.draw(Asset.RIFLE,crewRounds);
            f.gun=pick;f.fleet=fleet.get();f.vehicle=v.getUUID();f.arms.hulls[pick.ordinal()]--;
            f.serial=f.arms.drawSerial(pick,a.packages[f.leaf/64]);
            int ammo=f.arms.draw(pick,pick.load());v.inventory().addAmmunition(pick.profile().ammoId(),ammo);
            for(var ex:CorpsStores.Extra.values())if(ex.asset==pick){
                int i=ex.ordinal(),n=Math.min(ex.load,f.arms.extras[i]);f.arms.extras[i]-=v.inventory().addAmmunition(ex.gun.ammoId(),n);
            }
            v.syncVehicleState();
            VehicleFleetSystem.setMission(l,f.fleet,"GUARD",at);d.setDirty();return 3;
        }
        return 0;
    }
    static void step(ServerLevel l,MilitaryCampaignData d){
        for(var army:d.theaters.values())for(var it=army.fronts.values().iterator();it.hasNext();){
            var f=it.next();
            if(f.parked!=null){
                var pos=f.parked.getList("Pos",Tag.TAG_DOUBLE);var at=BlockPos.containing(pos.getDouble(0),pos.getDouble(1),pos.getDouble(2));
                if(!SwarmFieldBattle.observed(l,at)||SwarmCampaignSystem.existing(l,f.vehicle)!=null)continue;
                boolean duplicate=false;
                for(var row:f.parked.getList("Passengers",Tag.TAG_COMPOUND))
                    if(SwarmCampaignSystem.existing(l,((CompoundTag)row).getUUID("UUID"))!=null)duplicate=true;
                if(duplicate||!BattlefieldBudget.take(l.getServer(),3))continue;
                var restored=EntityType.loadEntityRecursive(f.parked.copy(),l,e->e);
                if(!(restored instanceof MilitaryVehicle v))continue;
                if(!clearBay(l,v)){
                    boolean found=false;
                    for(var spot:SwarmFieldBattle.ground(l,at)){
                        if(spot.distSqr(at)>42)continue;
                        v.setPos(spot.getBottomCenter());if(clearBay(l,v)){found=true;break;}
                    }
                    if(!found)continue;
                    for(var crew:v.getPassengers())crew.setPos(v.position());
                }
                if(!l.tryAddFreshEntityWithPassengers(v))continue;
                f.parked=null;d.setDirty();
            }else if(f.vehicle!=null && l.getEntity(f.vehicle) instanceof MilitaryVehicle v
                    && !f.released && !SwarmFieldBattle.observed(l,v.blockPosition()) && v.playerOwner()==null && !v.controlLocked()
                    && v.getPassengers().size()==2 && v.getPassengers().stream().allMatch(s->s instanceof MilitarySoldier soldier
                    &&army.field.containsKey(s.getUUID())&&!MilitaryHomeSystem.ordered(soldier)&&MilitaryVehicle.crewOperational(soldier))){
                var fleet=VehicleFleetSavedData.get(l).fleet(f.fleet).orElse(null);
                if(fleet==null||fleet.mission()!=VehicleFleet.Mission.GUARD||fleet.target()==null
                        ||v.distanceToSqr(fleet.target().x(),fleet.target().y(),fleet.target().z())>16*16)continue;
                var tag=new CompoundTag();if(!v.save(tag))continue;
                f.parked=tag;
                for(var s:List.copyOf(v.getPassengers()))s.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
                v.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);d.setDirty();
            }
            if(f.released&&f.vehicle==null){it.remove();d.setDirty();}
        }
    }
    private static boolean clearBay(ServerLevel l,MilitaryVehicle v){
        return VehicleKinematics.placementReady(v)&&l.getEntities(v,v.getBoundingBox(),e->e.isAlive()&&(e instanceof LivingEntity||e instanceof MilitaryVehicle)).isEmpty();
    }
    static void removed(MilitaryCampaignData d,MilitaryVehicle v){
        var a=d.theaters.get(v.faction()==MilitaryFaction.BLACKWATCH);if(a==null)return;
        for(var f:a.fronts.values())if(v.getUUID().equals(f.vehicle)){
            if(f.serial>=0&&v.health()<=0)a.destroyedVehicles.set(f.serial);
            f.serial=-1;
            VehicleFleetSystem.remove((ServerLevel)v.level(),f.fleet);f.vehicle=f.fleet=null;f.gun=null;f.parked=null;d.setDirty();return;
        }
    }
    static void fireParked(TheaterArmy.Front f,int tick,int foes){
        if(f.parked==null||f.gun==null||f.gun==Asset.AIR_DEFENCE||f.parked.getList("Passengers",Tag.TAG_COMPOUND).size()!=2)return;
        var weapon=f.gun.profile();var ammo=f.parked.getCompound("VehicleInventory").getCompound("Ammunition");
        int stock=ammo.getInt(weapon.ammoId()),shots=Math.min(stock,(tick+20)/weapon.cooldownTicks()-tick/weapon.cooldownTicks());
        ammo.putInt(weapon.ammoId(),stock-shots);f.arms.spent+=shots;
        f.arms.carry+=shots*weapon.damage()*(foes>=StrategicHorde.FRONTAGE?1+(int)weapon.radius()/2:1);
        for(var ex:CorpsStores.Extra.values())if(ex.asset==f.gun&&(ex!=CorpsStores.Extra.TANK_AP||stock==0)){
            var gun=ex.gun;int have=ammo.getInt(gun.ammoId()),n=Math.min(have,(tick+20)/gun.cooldownTicks()-tick/gun.cooldownTicks());
            ammo.putInt(gun.ammoId(),have-n);f.arms.spent+=n;f.arms.carry+=n*gun.damage()*(foes>=StrategicHorde.FRONTAGE?1+(int)gun.radius()/2:1);
        }
    }
}
