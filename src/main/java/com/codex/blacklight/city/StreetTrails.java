package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.network.TheaterView.*;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/** Personal impressions and signed station reports are snapshots, never tracking handles. */
public final class StreetTrails {
    private record Entry(UUID subject, Trace trace){}
    private final Map<UUID,LinkedHashMap<String,Entry>> pages=new HashMap<>();
    private void note(UUID book,UUID subject,Trace t){
        var rows=pages.computeIfAbsent(book,k->new LinkedHashMap<>());String key=t.source()+":"+subject;
        var preceding=rows.remove(key);
        // Field tallies remain one row per resident. Personal evidence may retain one earlier,
        // materially different impression, never an inferred connection between anonymous sounds.
        if(preceding!=null&&t.source()!=Source.FIELD&&t.source()!=Source.STEPS){var old=preceding.trace;
            if(old.phase()!=t.phase()||!Objects.equals(old.goal(),t.goal())||old.at().distSqr(t.at())>=16*16){rows.remove(key+":prior");rows.put(key+":prior",preceding);}}
        rows.put(key,new Entry(subject,t));while(rows.size()>64)rows.pollFirstEntry();
    }
    public static void sound(ServerPlayer p, Lurker witness,BlockPos at){
        var l=p.serverLevel();if(!SwarmController.active(p)||witness.level()!=l||!p.getUUID().equals(SwarmRoster.get(l).owner(witness.getUUID())))return;
        var data=MilitaryCampaignData.get(l);
        var cell=new BlockPos((at.getX()&~7)+4,at.getY(),(at.getZ()&~7)+4);
        data.trails.note(p.getUUID(),witness.getUUID(),new Trace(Source.STEPS,Phase.CONTACT,cell,null,null,l.getGameTime()));data.setDirty();
    }
    void personal(ServerLevel l,UUID owner,Mob observer,CityResident r){
        if(r.activity()!=CityResident.Activity.EVACUATE&&r.activity()!=CityResident.Activity.DISPLACED)return;
        note(owner,r.getUUID(),new Trace(observer instanceof RelayHost?Source.RELAY:Source.EYES,
                r.activity()==CityResident.Activity.DISPLACED?Phase.ARRIVED:Phase.MOVING,r.blockPosition(),null,null,l.getGameTime()));
    }
    public static void relay(ServerPlayer p,Mob contact){
        var d=MilitaryCampaignData.get(p.serverLevel());d.trails.note(p.getUUID(),contact.getUUID(),new Trace(Source.RELAY,Phase.CONTACT,contact.blockPosition(),null,null,p.level().getGameTime()));d.setDirty();
    }
    void field(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post issuer,CityResident r){
        var army=d.theaters.get(issuer.watch);if(army==null)return;
        var camp=DistrictOperations.post(d,r.camp());var order=d.civil.at(r.residence());
        boolean intake=camp!=null&&camp.watch==issuer.watch&&camp.id.equals(issuer.id);
        if(!intake&&(order==null||!order.post().equals(issuer.id)))return;
        Phase phase=r.obstruction()!=null?r.obstruction():r.activity()==CityResident.Activity.EVACUATE?Phase.MOVING:
                camp!=null&&Boolean.TRUE.equals(camp.campBeds.get(r.getUUID()))?Phase.ARRIVED:null;
        if(phase!=null)note(army.id,r.getUUID(),new Trace(Source.FIELD,phase,r.blockPosition(),r.residence(),camp==null?null:camp.box,l.getGameTime()));
        else{var rows=pages.get(army.id);if(rows!=null)rows.remove(Source.FIELD+":"+r.getUUID());}
    }
    void copy(UUID owner,MilitaryCampaignData d,CommandAccess.Office office){
        d.outside.remember(owner,d,office);
        for(var s:d.civil.view(d,office)){
            var home=new BlockPos(s.x()*256+128,64,s.z()*256+128);var o=d.civil.at(home);
            if(!s.network().isEmpty())continue; // Multiple eligible camps are not evidence of one household's actual destination.
            var camp=DistrictOperations.post(d,s.receiver()!=null?s.receiver():s.rule()==CivilRule.CAMP?s.post():null);
            if(o!=null&&o.signed()>=0&&camp!=null&&office.commands(camp))note(owner,UUID.nameUUIDFromBytes((office.army().id+":"+s.x()+":"+s.z()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),new Trace(Source.FILE,Phase.PLAN,home,null,camp.box,o.signed()));
        }
    }
    void plan(UUID owner,UUID key,BlockPos from,BlockPos to,long time){note(owner,key,new Trace(Source.FILE,Phase.PLAN,from,null,to,time));}
    void sightCarrier(UUID owner,MilitarySoldier s,boolean relay){note(owner,s.getUUID(),new Trace(relay?Source.RELAY:Source.EYES,Phase.CARRIER,s.blockPosition(),null,null,s.level().getGameTime()));}
    public static void checked(ServerPlayer owner,Mob scout){
        var level=owner.serverLevel();var d=MilitaryCampaignData.get(level);int seen=0;
        for(var mob:level.getEntitiesOfClass(Mob.class,scout.getBoundingBox().inflate(16),m->m.isAlive()&&scout.hasLineOfSight(m)&&scout.distanceToSqr(m)<=256)){
            if(mob instanceof CityResident r&&(r.activity()==CityResident.Activity.EVACUATE||r.activity()==CityResident.Activity.DISPLACED)){
                d.trails.personal(level,owner.getUUID(),scout,r);seen++;
            }else if(mob instanceof MilitarySoldier s){
                boolean carrier=s.getPersistentData().getBoolean("OutsideCarrier");
                d.trails.note(owner.getUUID(),s.getUUID(),new Trace(Source.EYES,carrier?Phase.CARRIER:Phase.CONTACT,s.blockPosition(),null,null,level.getGameTime()));seen++;
            }
        }
        if(seen==0)d.trails.note(owner.getUUID(),scout.getUUID(),new Trace(Source.EYES,Phase.NO_CONTACT,scout.blockPosition(),null,null,level.getGameTime()));
        owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("desk.blacklight.checked",seen),false);d.setDirty();
    }
    List<Trace> view(ServerPlayer p,CommandAccess.Office office){
        if(office==null&&!SwarmController.active(p))return List.of();
        var rows=pages.get(office==null?p.getUUID():office.army().id);if(rows==null)return List.of();var d=MilitaryCampaignData.get(p.serverLevel());
        return rows.values().stream().map(Entry::trace).filter(t->office==null||office.sector(d,t.home())&&office.sector(d,t.at()))
                .map(t->office!=null&&t.goal()!=null&&!office.sector(d,t.goal())?new Trace(t.source(),t.phase(),t.at(),t.home(),null,t.time()):t)
                .sorted(Comparator.comparingLong(Trace::time).reversed()).toList();
    }
    int investigate(ServerPlayer p,BlockPos at){
        if(at==null||!SwarmController.active(p)||SwarmController.tier(p)<1)return 0;
        if(view(p,null).stream().noneMatch(t->t.at().equals(at)||at.equals(t.goal())))return 0;
        return SwarmController.sendScout(p,at);
    }
    ListTag save(){var out=new ListTag();pages.forEach((owner,rows)->rows.values().forEach(e->{var n=new CompoundTag();var t=e.trace;
        n.putUUID("owner",owner);n.putUUID("subject",e.subject);n.putString("source",t.source().name());n.putString("phase",t.phase().name());n.putLong("at",t.at().asLong());n.putLong("time",t.time());
        if(t.home()!=null)n.putLong("home",t.home().asLong());if(t.goal()!=null)n.putLong("goal",t.goal().asLong());out.add(n);}));return out;}
    void load(ListTag rows){for(var item:rows){var n=(CompoundTag)item;note(n.getUUID("owner"),n.getUUID("subject"),new Trace(Source.valueOf(n.getString("source")),Phase.valueOf(n.getString("phase")),BlockPos.of(n.getLong("at")),n.contains("home")?BlockPos.of(n.getLong("home")):null,n.contains("goal")?BlockPos.of(n.getLong("goal")):null,n.getLong("time")));}}
}
