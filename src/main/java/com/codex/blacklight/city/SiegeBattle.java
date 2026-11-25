package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.network.CityFrontView.Event;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;

/** A siege uses aggregate turns only offscreen. An elite is always its original saved mob or its loaded entity. */
final class SiegeBattle {
    private SiegeBattle(){}
    static int embark(ServerPlayer player,StrategicHorde wing){
        return embark(player,wing,null);
    }
    static int embark(ServerPlayer player,StrategicHorde wing,UUID requested){
        if(wing==null||wing.operation==null||wing.stationed||wing.rally!=null||wing.travel<=0)return 0;
        var l=player.serverLevel();var roster=SwarmRoster.get(l);int n=0;
        for(var id:roster.members(player.getUUID())){
            if(requested!=null&&!id.equals(requested))continue;
            if(wing.elites.size()>=3)break;
            if(!(l.getEntity(id) instanceof Mob m) || !com.codex.blacklight.swarm.SwarmUnits.isEligible(m)||com.codex.blacklight.swarm.SwarmUnits.anchored(m)||m instanceof BlacklightInfectedHost h&&h.isMetamorphosing()
                    ||!m.isAlive()||m.isNoAi()||m.isLeashed()||m.isPassenger()||m.isVehicle()||m.getTarget()!=null
                    ||!SwarmController.bound(m)||m.distanceToSqr(player)>16*16||!player.hasLineOfSight(m)
                    ||com.codex.blacklight.infection.TissueCompetition.controls(m)||com.codex.blacklight.combat.ConsumeControl.ownsMotion(m))continue;
            var tag=new CompoundTag();
            if(m.save(tag)&&wing.elites.putIfAbsent(id,tag)==null){wing.eliteHome=player.blockPosition();m.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);n++;}
        }
        if(n>0)MilitaryCampaignData.get(l).setDirty();return n;
    }
    static int land(ServerLevel level,MilitaryCampaignData data,StrategicHorde h,UUID owner,BlockPos at){
        if(h.elites.isEmpty()||at==null||!level.isPositionEntityTicking(at)||!SwarmFieldBattle.observed(level,at))return 0;
        var slots=SwarmFieldBattle.ground(level,at);
        if(slots.isEmpty())return 0;
        for(var it=h.elites.entrySet().iterator();it.hasNext();){
            var entry=it.next();
            if(SwarmCampaignSystem.existing(level,entry.getKey())!=null||!owner.equals(SwarmRoster.get(level).owner(entry.getKey())))continue;
            var tag=entry.getValue().copy();var pos=new ListTag();
            var stand=slots.getFirst().getBottomCenter();for(double a:new double[]{stand.x,stand.y,stand.z})pos.add(DoubleTag.valueOf(a));tag.put("Pos",pos);
            if(!(EntityType.create(tag,level).orElse(null) instanceof Mob m))continue;
            for(var site:slots){
                m.setPos(site.getBottomCenter());if(!level.noCollision(m)||!level.getEntitiesOfClass(LivingEntity.class,m.getBoundingBox()).isEmpty())continue;
                if(!BattlefieldBudget.take(level.getServer()))return 0;
                var order=SwarmController.order(m);order.putString("Order","hold");order.putLong("Pos",site.asLong());
                order.remove("Target");order.remove("GuardTarget");order.remove("StanceRetreat");order.remove("StanceEngagedAt");
                if(h.operation!=null){order.putString("Stance","defend");order.putLong("StanceAnchor",site.asLong());
                    order.putLong("StanceHome",site.asLong());order.putString("StanceDimension",level.dimension().location().toString());order.putBoolean("StancePaused",false);}
                if(level.addFreshEntity(m)){it.remove();if(h.elites.isEmpty())h.eliteHome=null;data.setDirty();return 1;}return 0;
            }
        }
        return 0;
    }
    static boolean far(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,StrategicHorde h,int local){
        var a=d.theaters.get(p.watch);var f=a==null?null:a.fronts.get(p.id);
        if(f==null)return h.skirmish(local);
        mobilize(l,d,p,h,a,f);
        int defenders=local+f.committed(),elites=h.elites.size();
        var route=d.lineFor(p.id);
        if(route!=null && !route.paused&&!route.destroyed && route.depotStock>0)
            a.depot.supply(f.arms,f.committed());
        SiegeVehicles.fireParked(f,h.contact,h.marching);
        int eligible=Math.max(0,f.committed()-2*f.arms.vehicles());
        int engaged=Math.min(eligible,StrategicHorde.FRONTAGE*(1+f.readiness));
        int toll=f.arms.fire(h.contact,engaged,h.marching,false,p.watch);
        toll=h.exposed(toll);
        h.loseMarching(toll);h.contactLoss+=toll;h.contact+=20;
        int breach=Math.max(0,Math.min(h.marching,StrategicHorde.FRONTAGE*(1+elites)+Math.min(StrategicHorde.FRONTAGE/2,h.brood.assault()/16))-toll);
        if(breach>0){
            if(f.readiness>0 && (h.contact%80==0||elites>0))f.readiness--;
            a.casualty(f,Math.max(1,breach/(10+f.readiness*4)));
        }
        if(h.contact==20)d.report(Event.WALL_CONTACT,p.box,p.box,defenders,l.getGameTime());
        boolean broken=h.contact>=200&&f.readiness==0&&h.marching>=Math.max(1,local)
                &&(f.committed()==0||!f.arms.canFireGround()||f.committed()<512&&breach>0);
        if(h.marching==0||broken){h.lastRetreat=broken?local:0;h.lastBattleLoss=h.contactLoss;}
        return broken;
    }
    static void mobilize(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,StrategicHorde h,TheaterArmy a,TheaterArmy.Front f){
        if(h.siegeCommitted)return;
        var grade=h.marching>=100000?TheaterArmy.Grade.CORPS:h.marching>=8192?TheaterArmy.Grade.DIVISION:
                h.marching>=1024?TheaterArmy.Grade.BRIGADE:TheaterArmy.Grade.BATTALION;
        if(grade==TheaterArmy.Grade.DIVISION&&!a.covers(grade,f.leaf,f.leaf))grade=TheaterArmy.Grade.BRIGADE;
        int sent=a.mobilize(f,grade,h.marching);h.siegeCommitted=true;
        var route=d.lineFor(p.id);
        if(route!=null&&!route.paused&&!route.destroyed&&route.depotStock>0)a.depot.supply(f.arms,f.committed());
        d.report(Event.MOBILIZED,p.box,p.box,sent,l.getGameTime());
    }
    static int reinforce(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,BlockPos at,StrategicHorde h,int budget){
        if(p==null||d.occupied(at))return 0;
        var a=d.theaters.get(p.watch);var f=a==null?null:a.fronts.get(p.id);
        if(f==null)return 0;
        mobilize(l,d,p,h,a,f);int n=SiegeVehicles.issue(l,d,p,a,f,budget);
        if(n>0)return n;
        if(f.committed()==0||p.guards.stream().filter(id->!p.lost.contains(id)&&a.field.containsKey(id)).count()>=8)return 0;
        for(var site:SwarmFieldBattle.ground(l,at.north(5))){
            var s=(p.watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);if(s==null)return 0;
            s.setPos(site.getBottomCenter());if(!l.noCollision(s)||!l.getEntitiesOfClass(LivingEntity.class,s.getBoundingBox()).isEmpty())continue;
            if(!BattlefieldBudget.take(l.getServer()))return 0;
            s.setPersistenceRequired();int issue=Math.min(f.arms.rounds[0],CorpsStores.Asset.RIFLE.load()),mag=Math.min(30,issue);
            s.initializeLoadout(new com.codex.blacklight.military.MilitaryLoadoutProfile(com.codex.blacklight.military.MilitaryLoadoutProfile.Duty.RIFLE,
                    new com.codex.blacklight.military.MilitaryLoadoutProfile.Gun("military_rifle",mag,issue-mag),null),"district-reserve");
            if(l.addFreshEntity(s)&&a.embody(f,s.getUUID())){f.arms.rounds[0]-=issue;p.guards.add(s.getUUID());d.setDirty();return 1;}return 0;
        }
        return 0;
    }
}
