package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.TissueCompetition;
import com.codex.blacklight.network.MindWeb;
import com.codex.blacklight.network.MindWeb.*;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

public final class InfectedIntelligence {
    private InfectedIntelligence(){}
    public static MindWeb listen(ServerPlayer viewer){
        var level=viewer.serverLevel();
        if(!viewer.isAlive()||viewer.isSpectator())return MindWeb.EMPTY;
        boolean observer=MilitaryCampaignSystem.enabled(level)&&(CityTravel.isCity(level.dimension())
                ||com.codex.blacklight.disguise.DisguiseSystem.acceptedIdentity(viewer)
                ||viewer.getMainHandItem().is(net.minecraft.world.item.Items.COMPASS));
        return SwarmController.active(viewer)||observer?observe(viewer,MilitaryCampaignData.get(level)):MindWeb.EMPTY;
    }
    static Mind kind(Mob m){
        if(m instanceof BlacklightSupremeHunter)return Mind.INDEPENDENT;
        if(m instanceof EncounterMob e)return switch(e.kind()){
            case ELIZABETH_GREENE->Mind.BROOD_MOTHER;case ALEX_MERCER->Mind.PROTOTYPE;
            case ARCHER,ROLAND,GALLOWAY,KOENIG->Mind.EVOLVED;case LEADER_HUNTER->Mind.ALPHA;case BRAWLER->Mind.PACK;default->Mind.INSTINCT;
        };
        if(m instanceof BlacklightInfectedHost h && h.isEvolved())return Mind.EVOLVED;
        if(m instanceof BlacklightHive)return Mind.BROOD;
        if(m instanceof ChoirMind c)return c.arbiter()?Mind.ALPHA:Mind.SENSOR;
        if(m instanceof RelayHost)return Mind.RELAY;
        if(m instanceof BlacklightHunter)return Mind.PACK;
        if(TissueCompetition.participant(m))return Mind.PREDATOR;
        return Mind.INSTINCT;
    }
    static MindWeb observe(ServerPlayer viewer,MilitaryCampaignData data){
        var level=viewer.serverLevel();var roster=SwarmRoster.get(level);
        var seen=new ArrayList<Mob>();var area=viewer.getBoundingBox().inflate(48);
        java.util.function.Predicate<Mob> visible=m->m.isAlive()&&m.distanceToSqr(viewer)<=48*48&&(viewer.getUUID().equals(roster.owner(m.getUUID()))||viewer.hasLineOfSight(m));
        // Fill named slots round-robin across witnessed species: a crowd of common bodies must not
        // displace a visible hunter or flyer. A capped sample is a lower bound, not a global census.
        var strains=new LinkedHashMap<String,List<Mob>>();boolean capped=false;
        for(var m:level.getEntitiesOfClass(Mob.class,area,BlacklightInfectionSystem::isInfected)){
            var key=m instanceof BlacklightInfectedHost h?(h.isEvolved()?h.evolvedArchetype().id():h.speciesId()):m.getType().getDescriptionId();
            var bucket=strains.get(key);if(bucket!=null&&bucket.size()>=65){capped=true;continue;}
            if(visible.test(m))strains.computeIfAbsent(key,k->new ArrayList<>()).add(m);
        }
        for(var bucket:strains.values())bucket.sort(Comparator.comparingDouble(viewer::distanceToSqr));
        var buckets=strains.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();int sampled=strains.values().stream().mapToInt(List::size).sum();
        for(int i=0;seen.size()<Math.min(sampled,64);i++)for(var b:buckets)if(i<b.getValue().size()&&seen.size()<64)seen.add(b.getValue().get(i));
        seen.sort(Comparator.comparing(InfectedIntelligence::kind).thenComparingDouble(viewer::distanceToSqr).thenComparing(Mob::getUUID));
        var nodes=new LinkedHashMap<UUID,Node>();
        if(SwarmController.active(viewer))nodes.put(viewer.getUUID(),new Node(viewer.getUUID(),viewer.blockPosition(),"mind.blacklight.prototype",Mind.PROTOTYPE,0,false,
                  (int)Math.ceil(viewer.getHealth()),(int)Math.ceil(viewer.getMaxHealth()),-1,-1,viewer.getId(),0,"","mind.blacklight.prototype","self",roster.count(viewer.getUUID())));
        var bodies=seen.stream().limit(64).toList();
        for(var m:bodies){
            var h=m instanceof BlacklightInfectedHost host?host:null;
            var subject=com.codex.blacklight.infection.TissueSubject.of(m);
            var tissue=subject==null?null:subject.inheritance();
            boolean owned=viewer.getUUID().equals(roster.owner(m.getUUID()));
            nodes.put(m.getUUID(),new Node(m.getUUID(),m.blockPosition(),h!=null&&h.isEvolved()?h.evolvedArchetype().translation():m.getType().getDescriptionId(),
                    kind(m),tissue==null?0:tissue.meals(),h!=null&&h.isMetamorphosing(),(int)Math.ceil(m.getHealth()),(int)Math.ceil(m.getMaxHealth()),
                    tissue==null?-1:tissue.organs().size(),tissue==null?-1:(int)tissue.organs().values().stream().filter(o->o.mature()&&o.pending()==0).count(),
                     m.getId(),owned?SwarmController.groupOf(m):0,owned?SwarmController.order(m).getString("Order"):"",h==null?m.getType().getDescriptionId():net.minecraft.world.entity.EntityType.byString(h.speciesId()).map(net.minecraft.world.entity.EntityType::getDescriptionId).orElse(m.getType().getDescriptionId()),SwarmController.claimStatus(viewer,m),owned?roster.count(m.getUUID()):-1));
        }
        var edges=new LinkedHashSet<Edge>();
        for(var m:bodies){
            var id=m.getUUID();var owner=roster.owner(id);
            if(owner!=null)add(nodes,edges,owner,id,owner.equals(viewer.getUUID())?Tie.DIRECT:Tie.DELEGATE);
            var fieldLeader=StrategicHordeSystem.fieldLeader(m);
            if(fieldLeader!=null)add(nodes,edges,fieldLeader,id,fieldLeader.equals(viewer.getUUID())?Tie.DIRECT:Tie.DELEGATE);
            var tag=m.getPersistentData();
            for(String key:List.of("BlacklightGreeneOwner","BlacklightHiveGuard","EncounterOwner"))
                if(tag.hasUUID(key))add(nodes,edges,tag.getUUID(key),id,Tie.BROOD);
            if(m instanceof BlacklightCommonInfected rank){
                if(rank.chorusLeader()!=null)add(nodes,edges,rank.chorusLeader(),id,Tie.SIGNAL);
                if(rank.wildRelay!=null)add(nodes,edges,rank.wildRelay.getUUID(),id,Tie.SIGNAL);
                add(nodes,edges,EvolvedFieldCommand.commanderOf(rank),id,Tie.DELEGATE);
            }
            var predator=TissueCompetition.claimant(m);
            if(predator!=null)add(nodes,edges,predator.getUUID(),id,Tie.ASSIMILATE);
            else if(m.getTarget() instanceof Mob prey && TissueCompetition.contender(m,prey))add(nodes,edges,id,prey.getUUID(),Tie.HUNT);
        }
        for(var line:data.lines)for(var post:line.posts)if(post.swarm!=null&&post.swarm.until()>=level.getGameTime())
            add(nodes,edges,post.swarm.chief(),post.swarm.captain(),Tie.SIGNAL);
        var owner=viewer.getUUID();boolean active=SwarmController.active(viewer);var reserve=active?data.hosts.get(owner):null;var h=active?data.hordes.get(owner):null;
        var groups=h==null?List.<StrategicHorde>of():h.wings();
        var rolls=new ArrayList<com.codex.blacklight.network.WingRoll>();
        for(var group:groups)if(group.operation!=null){
            boolean cut=group.captain==null?group.previous!=null:!group.field.isEmpty()&&(!(level.getEntity(group.captain) instanceof ChoirMind chief)
                    ||group.field.stream().anyMatch(id->!id.equals(chief.getUUID())&&level.getEntity(id) instanceof Mob member
                    &&!(member instanceof ChoirMind)&&StrategicHordeSystem.fieldLeader(member)==null));
            rolls.add(group.roll(cut,false));
        }
        if(h!=null)rolls.addAll(h.archive.reversed());
        return new MindWeb(List.copyOf(nodes.values()),List.copyOf(edges),new MindWeb.Strength(sampled,capped,active?roster.count(owner):-1,
                reserve==null?0:reserve.bodies.size(),active?SwarmHostReserve.away(data,owner):0,groups.stream().mapToInt(g->g.ready).sum(),groups.stream().mapToInt(g->g.marching).sum(),
                 groups.stream().mapToInt(g->g.field.size()).sum(),groups.stream().mapToInt(g->g.wounded).sum(),
                 java.util.stream.Stream.concat(
                         java.util.Arrays.stream(HordeBrood.Kind.values()).map(k->groups.stream().mapToInt(g->g.brood.count(k)).sum()),
                         java.util.Arrays.stream(HordeBrood.Kind.values()).map(k->groups.stream().mapToInt(g->g.brood.lost(k)).sum())).toList()),rolls);
    }
    private static void add(Map<UUID,Node> nodes,Set<Edge> edges,UUID a,UUID b,Tie tie){
        if(a!=null && !a.equals(b)&&nodes.containsKey(a)&&nodes.containsKey(b)&&edges.size()<96)edges.add(new Edge(a,b,tie));
    }
}
