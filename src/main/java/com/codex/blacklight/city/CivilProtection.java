package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.TheaterView;
import com.codex.blacklight.network.TheaterView.CivilRule;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** An order applies to the sector of a household's original home, even while it is away. */
final class CivilProtection {
    record Order(UUID post,CivilRule rule,UUID receiver,UUID fallback,long signed,List<UUID> network,UUID npc){}
    private final Map<Long,Order> orders=new HashMap<>();
    private final Map<Long,Integer> allowance=new HashMap<>();
    boolean limited(BlockPos home){return allowance.containsKey(DistrictTerritory.cell(home));}
    private final Map<Long,java.util.Set<UUID>> cleared=new HashMap<>();
    boolean pass(BlockPos home,UUID who){long cell=DistrictTerritory.cell(home);if(!allowance.containsKey(cell))return true;
        var ids=cleared.get(cell);if(ids.contains(who))return true;if(allowance.get(cell)<=0)return false;
        ids.add(who);allowance.compute(cell,(k,v)->v-1);return true;}
    boolean batch(BlockPos sector,boolean more){long cell=DistrictTerritory.cell(sector);if(more&&allowance.getOrDefault(cell,-1)!=0)return false;
        allowance.put(cell,2);cleared.computeIfAbsent(cell,k->new java.util.HashSet<>());return true;}

    Order at(BlockPos home){return orders.get(DistrictTerritory.cell(home));}
    int citywide(MilitaryCampaignData d,CommandAccess.Office office,DistrictCampaign.Post signer,long now){
        if(office==null||office.grade()!=TheaterArmy.Grade.CORPS||!office.commands(signer)||d.occupied(signer.box)||signer.retreat>0)return 0;
        var sites=d.lines.stream().flatMap(c->c.posts.stream()).filter(office::commands).filter(p->p.retreat==0&&!d.occupied(p.box)).map(p->p.id).distinct().sorted().toList();
        if(sites.isEmpty())return 0;
        int issued=0;
        for(long cell:d.households.sectors()){
            var at=new BlockPos(ChunkPos.getX(cell)*256+128,64,ChunkPos.getZ(cell)*256+128);
            if(!office.sector(d,at))continue;
            var previous=orders.get(cell);
            if(previous!=null){var owner=DistrictOperations.post(d,previous.post);if(owner!=null&&!office.commands(owner))continue;}
            orders.put(cell,new Order(signer.id,CivilRule.EVACUATE,null,null,now,sites,null));allowance.remove(cell);cleared.remove(cell);issued++;
        }
        if(issued>0)d.setDirty();return issued;
    }
    void sendHouseholds(ServerLevel l,MilitaryCampaignData d){if(!d.households.enabled()||!OutsideRelief.supported(l)||l.getGameTime()%200!=0||!CityData.get(l).population||!l.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING))return;
        var active=orders.entrySet().stream().filter(e->!e.getValue().network.isEmpty()).sorted(Map.Entry.comparingByKey()).toList();
        for(int i=0;i<active.size();i++){var entry=active.get(Math.floorMod((int)(l.getGameTime()/200)+i,active.size()));long cell=entry.getKey();var o=entry.getValue();var gate=ReliefRoads.boarding(cell);if(gate==null)continue;
            var camp=destination(l,d,o,gate);if(camp!=null){var line=d.lineFor(camp.id);int lanes=1+(line!=null&&camp.id.equals(line.target)&&!line.paused&&!line.destroyed&&line.cargo>0?1:0);int slots=Math.min(4,Math.min(openings(l,d,camp),lanes+Math.max(0,capacity(l,d,camp)/8-1)));
                for(int n=0;n<slots;n++)d.evacuees.sendRegistered(l,d,gate,camp,o);}}}
    boolean issue(MilitaryCampaignData data,CommandAccess.Office office,DistrictCampaign.Post station,BlockPos sector,CivilRule rule,UUID receiver,long now){
        if(sector==null||!office.commands(station)||!office.sector(data,sector))return false;
        long cell=DistrictTerritory.cell(sector),from=DistrictTerritory.cell(station.box);
        if(Math.abs(ChunkPos.getX(cell)-ChunkPos.getX(from))>1||Math.abs(ChunkPos.getZ(cell)-ChunkPos.getZ(from))>1)return false;
        var old=orders.get(cell);
        var previous=old==null?null:DistrictOperations.post(data,old.post);
        if(previous!=null&&!office.commands(previous)&&!data.occupied(previous.box))return false;
        if(receiver!=null){
            var dest=DistrictOperations.post(data,receiver);
            if(dest==null||!office.commands(dest)||data.occupied(dest.box)||dest.box.distSqr(station.box)>768*768
                    ||rule!=CivilRule.CAMP&&rule!=CivilRule.EVACUATE||rule==CivilRule.EVACUATE&&DistrictTerritory.cell(dest.box)==cell)return false;
        }
        allowance.remove(cell);cleared.remove(cell);if(rule==CivilRule.ROUTINE){orders.remove(cell);station.civicQuietUntil=now+1200;}
        else orders.put(cell,new Order(station.id,rule,receiver,null,now,List.of(),null));
        data.setDirty();
        return true;
    }
    void finishAutomatic(MilitaryCampaignData d,DistrictCampaign.Post p){long cell=DistrictTerritory.cell(p.box);orders.remove(cell);allowance.remove(cell);cleared.remove(cell);d.setDirty();}
    boolean fallback(MilitaryCampaignData d,CommandAccess.Office office,DistrictCampaign.Post signer,BlockPos sector,UUID receiver,long now){
        if(sector==null||receiver==null||!office.commands(signer)||!office.sector(d,sector))return false;
        var o=at(sector);var dest=DistrictOperations.post(d,receiver);
        if(o==null||!o.post.equals(signer.id)||o.rule!=CivilRule.CAMP&&o.rule!=CivilRule.EVACUATE||dest==null||!office.commands(dest)
                ||d.occupied(dest.box)||dest.retreat>0||dest.box.distSqr(signer.box)>768*768||receiver.equals(o.receiver==null?o.post:o.receiver)
                ||receiver.equals(o.fallback)||o.rule==CivilRule.EVACUATE&&DistrictTerritory.cell(dest.box)==DistrictTerritory.cell(sector))return false;
        orders.put(DistrictTerritory.cell(sector),new Order(o.post,o.rule,o.receiver,receiver,o.signed,List.of(),null));d.setDirty();return true;
    }
    boolean network(MilitaryCampaignData d,CommandAccess.Office office,DistrictCampaign.Post signer,BlockPos sector,UUID npc,long now){
        if(sector==null||office==null||d.occupied(signer.box)||!office.commands(signer)||!office.sector(d,sector))return false;
        var previous=at(sector);if(npc!=null&&previous!=null)return false;
        var camps=d.lines.stream().flatMap(c->c.posts.stream()).filter(office::commands).filter(p->p.box.distSqr(signer.box)<=576*576).map(p->p.id).distinct().toList();
        if(camps.isEmpty()||previous!=null&&previous.npc==null&&previous.post.equals(signer.id)&&previous.network.equals(camps))return false;
        if(!issue(d,office,signer,sector,CivilRule.CAMP,null,now))return false;
        orders.put(DistrictTerritory.cell(sector),new Order(signer.id,CivilRule.CAMP,null,null,now,camps,npc));return true;
    }
    void retire(UUID post){orders.entrySet().removeIf(e->{if(!e.getValue().post.equals(post))return false;allowance.remove(e.getKey());cleared.remove(e.getKey());return true;});}
    List<TheaterView.Sector> view(MilitaryCampaignData data,CommandAccess.Office office){
        if(office==null)return List.of();
        return orders.entrySet().stream().filter(e->{
            var post=DistrictOperations.post(data,e.getValue().post);
            return post!=null&&office.commands(post);
        }).map(e->{var o=e.getValue();var camp=DistrictOperations.post(data,o.receiver);
            var second=DistrictOperations.post(data,o.fallback);
             var net=o.network.stream().filter(id->{var p=DistrictOperations.post(data,id);return p!=null&&office.commands(p);}).toList();
             return new TheaterView.Sector(ChunkPos.getX(e.getKey()),ChunkPos.getZ(e.getKey()),o.rule,o.post,camp!=null&&office.commands(camp)?camp.id:null,second!=null&&office.commands(second)?second.id:null,allowance.getOrDefault(e.getKey(),-1),net,o.npc,data.evacuees.summary(e.getKey(),o.post));}).toList();
    }
    static int capacity(ServerLevel level,MilitaryCampaignData data,DistrictCampaign.Post post){
        if(post==null||post.retreat>0||data.occupied(post.box)||!level.isPositionEntityTicking(post.box)
                ||DistrictCommand.ward(post,level.getGameTime())==2||CityEcology.zone(level,post.box)==DistrictThreat.Zone.RED)return 0;
        var army=data.theaters.get(post.watch);
        var front=army==null?null:army.fronts.get(post.id);
        if(front==null||front.built<2)return 0;
        int guards=(int)post.guards.stream().filter(id->!post.lost.contains(id)).map(level::getEntity)
                .filter(e->e instanceof MilitarySoldier s&&s.isAlive()&&s.tacticsAvailable()&&!s.isPassenger()
                        &&s.distanceToSqr(post.box.getCenter())<=48*48).count();
        return guards<2?0:4*Math.min(guards,front.built);
    }
    private static boolean admits(ServerLevel level,MilitaryCampaignData data,DistrictCampaign.Post p){
        if(p==null||p.campBeds.size()>=capacity(level,data,p))return false;
        long travelling=p.campBeds.values().stream().filter(inCamp->!inCamp).count();
        return DistrictOperations.stock(DistrictOperations.box(level,p.box))>travelling;
    }
    static int openings(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p){int beds=capacity(l,d,p)-p.campBeds.size();if(beds<=0)return 0;int transit=(int)p.campBeds.values().stream().filter(v->!v).count();return Math.max(0,Math.min(beds,DistrictOperations.stock(DistrictOperations.box(l,p.box))-transit));}
    static boolean honors(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,UUID id){
        if(d.occupied(p.box)||p.retreat>0||!p.campBeds.containsKey(id))return false;if(!l.isPositionEntityTicking(p.box))return true;
        int beds=capacity(l,d,p);if(beds==0)return false;if(Boolean.TRUE.equals(p.campBeds.get(id)))return true;
        int travelling=p.promisedMeals(),available=Math.min(beds-(p.campBeds.size()-travelling),DistrictOperations.stock(DistrictOperations.box(l,p.box)));
        if(available>=travelling)return true;return available>0&&p.campBeds.entrySet().stream().filter(e->!e.getValue()).map(Map.Entry::getKey).sorted().limit(available).anyMatch(id::equals);}
    static DistrictCampaign.Post destination(ServerLevel level,MilitaryCampaignData data,Order order,BlockPos home){
        return destination(level,data,order,home,null);
    }
    static DistrictCampaign.Post destination(ServerLevel level,MilitaryCampaignData data,Order order,BlockPos home,UUID roadBlocked){
        var station=DistrictOperations.post(data,order.post);
        if(station==null)return null;
        if(!order.network.isEmpty()){
            DistrictCampaign.Post best=null;int room=0;double distance=Double.MAX_VALUE;
            for(var id:order.network){var p=DistrictOperations.post(data,id);if(id.equals(roadBlocked)||p==null||p.watch!=station.watch)continue;
                double dist=p.box.distSqr(home);if(dist>384*384||order.rule==CivilRule.EVACUATE&&DistrictTerritory.cell(p.box)==DistrictTerritory.cell(home))continue;int slots=openings(level,data,p);
                if(slots>0&&(slots>room||slots==room&&dist<distance)){best=p;room=slots;distance=dist;}}
            return best;
        }
        if(order.receiver!=null||order.rule==CivilRule.CAMP||order.fallback!=null){
            var dest=order.receiver==null?station:DistrictOperations.post(data,order.receiver);
            if(dest!=null&&dest.watch==station.watch&&(order.rule!=CivilRule.EVACUATE||DistrictTerritory.cell(dest.box)!=DistrictTerritory.cell(home))&&home.distSqr(dest.box)<=384*384&&admits(level,data,dest))return dest;
            var other=DistrictOperations.post(data,order.fallback);return other!=null&&other.watch==station.watch&&home.distSqr(other.box)<=384*384&&admits(level,data,other)?other:null;
        }
        return data.lines.stream().flatMap(line->line.posts.stream()).filter(p->p.watch==station.watch
                &&(data.civil.at(p.box)==null||data.civil.at(p.box).rule()!=CivilRule.EVACUATE)
                &&DistrictTerritory.cell(home)!=DistrictTerritory.cell(p.box)&&p.box.distSqr(home)<=384*384&&admits(level,data,p))
                .min(Comparator.comparingDouble(p->p.box.distSqr(home))).orElse(null);
    }
    ListTag save(){
        var rows=new ListTag();
        orders.forEach((cell,o)->{var row=new CompoundTag();row.putLong("sector",cell);row.putUUID("post",o.post);row.putString("rule",o.rule.name());if(o.receiver!=null)row.putUUID("receiver",o.receiver);if(o.fallback!=null)row.putUUID("fallback",o.fallback);row.putLong("signed",o.signed);var sites=new ListTag();o.network.forEach(id->sites.add(NbtUtils.createUUID(id)));row.put("network",sites);if(o.npc!=null)row.putUUID("npc",o.npc);rows.add(row);});
        for(var item:rows){var r=(CompoundTag)item;long cell=r.getLong("sector");if(allowance.containsKey(cell)){r.putInt("batch",allowance.get(cell));var list=new ListTag();for(var id:cleared.get(cell))list.add(net.minecraft.nbt.NbtUtils.createUUID(id));r.put("cleared",list);}}return rows;
    }
    void load(ListTag rows){
        for(var item:rows){var r=(CompoundTag)item;if(r.contains("batch")){long key=r.getLong("sector");allowance.put(key,Math.clamp(r.getInt("batch"),0,2));var ids=new java.util.HashSet<UUID>();for(var tag:r.getList("cleared",11))ids.add(net.minecraft.nbt.NbtUtils.loadUUID(tag));cleared.put(key,ids);}}
        for(var item:rows){var r=(CompoundTag)item;if(r.hasUUID("post"))
            for(var rule:CivilRule.values())if(rule!=CivilRule.ROUTINE&&rule.name().equals(r.getString("rule")))
                 orders.put(r.getLong("sector"),new Order(r.getUUID("post"),rule,r.hasUUID("receiver")?r.getUUID("receiver"):null,r.hasUUID("fallback")?r.getUUID("fallback"):null,r.contains("signed")?r.getLong("signed"):-1,r.getList("network",11).stream().map(net.minecraft.nbt.NbtUtils::loadUUID).toList(),r.hasUUID("npc")?r.getUUID("npc"):null));}
    }
}
