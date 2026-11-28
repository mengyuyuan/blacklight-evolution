package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.CityFrontView.Event;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** Control survives the retreat timer. A relief expedition has to pay and bring real allied people back. */
final class DistrictTerritory {
    final UUID post;
    BlockPos anchor;
    UUID victor;
    boolean watch;
    int captureStrength;
    boolean occupied;
    int changes,resistance,progress;
    long nextAttempt,started;
    UUID source;
    final Set<UUID> party=new LinkedHashSet<>();
    DistrictTerritory(UUID post){this.post=post;}
    static long cell(BlockPos at){return ChunkPos.asLong(Math.floorDiv(at.getX(),256),Math.floorDiv(at.getZ(),256));}
    static void capture(ServerLevel level,MilitaryCampaignData data,DistrictCampaign.Post p,int attackers,int defenders){
        if(data.occupied(p.box))return;
        long key=cell(p.box),now=level.getGameTime();
        var old=data.territories.get(key);var t=new DistrictTerritory(p.id);
        t.anchor=p.box;t.watch=p.watch;t.captureStrength=attackers;
        t.changes=(old==null?0:old.changes)+1;t.occupied=true;
        long retryDelay=1200L;
        int resist=Math.clamp(1+attackers/1000,1,3);
        if(CitySystem.futian(level)){
            var dist=FutianDistricts.at(p.box);
            if(dist!=null){
                var roleBonus=DistrictRoleBonuses.forRole(dist.role());
                retryDelay=Math.max(600L,Math.round(1200.0/Math.max(0.5,roleBonus.cordonDefense()*roleBonus.supplyRate())));
                resist=Math.clamp((int)Math.round(resist*roleBonus.outbreakSurge()),1,4);
            }
        }
        t.nextAttempt=now+retryDelay;
        t.resistance=resist;
        data.territories.put(key,t);
        for(var same:DistrictOperations.sector(data,p.box)){
            same.retreat=1200;same.pendingSiegeDrain=0;var a=data.theaters.get(same.watch);
            if(a!=null&&a.fronts.containsKey(same.id))a.standDown(a.fronts.get(same.id));
        }
        for(var line:data.lines){
            if(cell(line.depot)==key)line.pendingDepotDrain=0;
        }
        data.report(Event.CAPTURED,p.box,p.box,defenders,now);
    }
    static boolean assigned(MilitaryCampaignData d,UUID id){return d.territories.values().stream().anyMatch(t->t.party.contains(id));}
    static void attempt(ServerLevel level,MilitaryCampaignData d,DistrictTerritory t,DistrictCampaign.Post p,long now){
        if(!t.occupied||t.source!=null||now<t.nextAttempt)return;
        boolean civic=CrisisDistrict.lab(level.dimension());
        var candidates=d.posts().filter(s->!d.occupied(s.box)&&s.stock>=4
                && s.box.distSqr(p.box)<=512*512 && s.living(s.guards)>=(civic?2:4)&&(!civic||s.watch==p.watch))
                .sorted(Comparator.comparingDouble(s->s.box.distSqr(p.box))).toList();
        for(var donor:candidates){
            var store=DistrictOperations.box(level,donor.box);if(DistrictOperations.stock(store)-donor.promisedMeals()<4)continue;
            var route=d.lineFor(donor.id);
            if(civic&&(ReliefRoads.between(donor.box,p.box).isEmpty()||!level.isPositionEntityTicking(donor.box)))continue;
            long atHome=donor.guards.stream().filter(id->!donor.lost.contains(id)&&!assigned(d,id)).count();
            var eligible=donor.guards.stream().filter(id->!donor.lost.contains(id)&&!assigned(d,id)&&(route==null||!id.equals(route.relief)))
                    .map(level::getEntity).filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                    .filter(s->s.tacticsAvailable()&&s.getTarget()==null&&!MilitaryHomeSystem.ordered(s)
                            &&s.distanceToSqr(donor.box.getCenter())<=32*32)
                    .limit(Math.clamp(atHome-(civic?1:2),0,4)).toList();
            if(eligible.size()<(civic?1:2))continue;
            int firearmHolders=(int)eligible.stream().filter(s->s.getMainHandItem().getItem() instanceof com.codex.blacklight.firearms.FirearmItem).count();
            int armedEligible=firearmHolders==0?eligible.size():(int)eligible.stream().filter(MilitarySoldier::hasBattleAmmunition).count();
            int donorStock=DistrictOperations.stock(store);
            if(!TheaterStrategyPlanner.canLaunchCounterattack(donor.watch,firearmHolders==0?eligible.size():firearmHolders,armedEligible,donorStock,donor.hunger,route==null?0:route.depotStock))continue;
            DistrictOperations.transfer(store,4,false);donor.stock=DistrictOperations.stock(store);
            t.source=donor.id;t.started=now;t.progress=0;eligible.forEach(s->t.party.add(s.getUUID()));
            d.report(Event.COUNTERATTACK,donor.box,p.box,t.party.size(),now);return;
        }
    }
    static void step(ServerLevel level,MilitaryCampaignData d){
        long now=level.getGameTime();
        boolean civic=CrisisDistrict.lab(level.dimension());
        for(var t:d.territories.values().stream().filter(t->t.occupied).sorted(Comparator.comparingInt((DistrictTerritory t)->civic&&CrisisDistrict.get(level).freight.demand(CrisisDistrict.get(level).ward(t.anchor))>0?0:1).thenComparingLong(t->t.nextAttempt)).toList()){
            if(!t.occupied||now<t.nextAttempt)continue;
            var actual=DistrictOperations.post(d,t.post);
            var p=actual!=null?actual:new DistrictCampaign.Post(t.post,t.anchor,t.watch);
            if(t.source==null){
                if(now%100==0)attempt(level,d,t,p,now);
                continue;
            }
            var donor=DistrictOperations.post(d,t.source);
            if(donor!=null)t.party.removeAll(donor.lost);
            if(donor==null||d.occupied(donor.box)||t.party.size()<(civic?1:2)||now-t.started>3600){t.abort(d,donor,p,now);continue;}
            int arrived=0;
            for(var id:t.party)if(level.getEntity(id) instanceof MilitarySoldier s&&s.isAlive()&&!s.isPassenger()&&!MilitaryHomeSystem.ordered(s)){
                if(s.getTarget()==null && level.hasChunkAt(p.box)){
                    BlockPos step=s.distanceToSqr(p.box.getCenter())>36*36?ReliefRoads.nextStep(s.blockPosition(),p.box,14):null;
                    s.marchForDistrict(step!=null?step:p.box,step!=null?4:5);
                }
                if(s.distanceToSqr(p.box.getCenter())<=8*8)arrived++;
            }
            if(arrived!=t.party.size() || !level.hasChunkAt(p.box)){t.progress=0;continue;}
            if((t.progress+=20)<200)continue;
            var guard=StrategicHordeSystem.garrison(d,t);
            if(guard!=null&&guard.held()>=arrived){
                d.report(Event.GARRISON_HELD,donor.box,p.box,guard.held(),now);
                t.abort(d,donor,p,now);continue;
            }
            if(t.victor==null&&arrived<t.resistance||p.living(p.raiders)>arrived){t.abort(d,donor,p,now);continue;}
            if(guard!=null){
                if(!guard.field.isEmpty()){t.progress=180;continue;}
                guard.loseMarching(guard.marching);guard.withdraw();
            }
            if(actual!=null)for(UUID id:t.party){donor.guards.remove(id);p.guards.add(id);
                if(level.getEntity(id) instanceof MilitarySoldier s){
                    var army=d.theaters.get(p.watch);
                    var pfront=army==null?null:army.fronts.get(p.id);
                    if(army!=null&&pfront!=null&&s.getPersistentData().contains(TheaterCommand.POSTING)){
                        var ptag=s.getPersistentData().getCompound(TheaterCommand.POSTING);
                        int grade=ptag.contains("grade")?ptag.getInt("grade"):-1;
                        army.career.record(s.getUUID(),now,OfficerCareerLedger.Kind.TRANSFERRED,grade,pfront.leaf,p.box,null,"reclaimed");
                    }
                    if(civic){
                        var wards=CrisisDistrict.get(level);var from=wards.known(donor.box);var to=wards.known(p.box);
                        if(from!=null&&to!=null)from.street.transferGuard(to,s,p.watch);
                    }
                }}
            t.occupied=false;t.changes++;t.source=null;t.party.clear();t.progress=0;t.resistance=0;
            long reclaimedKey=cell(p.box);
            for(var same:DistrictOperations.sector(d,p.box)){same.retreat=0;same.pendingSiegeDrain=0;}
            for(var line:d.lines){if(cell(line.depot)==reclaimedKey)line.pendingDepotDrain=0;}
            d.report(Event.RECLAIMED,donor.box,p.box,arrived,now);
        }
    }
    private void abort(MilitaryCampaignData d,DistrictCampaign.Post donor,DistrictCampaign.Post p,long now){
        d.report(Event.REPULSED,donor==null?p.box:donor.box,p.box,party.size(),now);
        source=null;party.clear();progress=0;nextAttempt=now+1200;
    }
    CompoundTag save(){var t=new CompoundTag();t.putUUID("post",post);t.putBoolean("occupied",occupied);t.putInt("changes",changes);
        if(anchor!=null)t.putLong("anchor",anchor.asLong());if(victor!=null)t.putUUID("victor",victor);t.putBoolean("watch",watch);
        t.putInt("captureStrength",captureStrength);
        t.putInt("resistance",resistance);t.putInt("progress",progress);t.putLong("next",nextAttempt);t.putLong("started",started);
        if(source!=null)t.putUUID("source",source);var ids=new ListTag();party.forEach(id->ids.add(NbtUtils.createUUID(id)));t.put("party",ids);return t;}
    static DistrictTerritory load(CompoundTag t){if(!t.hasUUID("post"))return null;var d=new DistrictTerritory(t.getUUID("post"));
        if(t.contains("anchor",Tag.TAG_LONG))d.anchor=BlockPos.of(t.getLong("anchor"));if(t.hasUUID("victor"))d.victor=t.getUUID("victor");
        d.watch=t.getBoolean("watch");d.captureStrength=t.contains("captureStrength")?t.getInt("captureStrength"):32;
        d.occupied=t.getBoolean("occupied");d.changes=t.getInt("changes");d.resistance=t.getInt("resistance");d.progress=t.getInt("progress");
        d.nextAttempt=t.getLong("next");d.started=t.getLong("started");if(t.hasUUID("source"))d.source=t.getUUID("source");
        for(var id:t.getList("party",Tag.TAG_INT_ARRAY))if(((IntArrayTag)id).size()==4 && d.party.size()<4)d.party.add(NbtUtils.loadUUID(id));return d;}
}
