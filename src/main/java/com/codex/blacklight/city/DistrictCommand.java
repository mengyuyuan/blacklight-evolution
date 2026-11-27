package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.MilitaryOrganizationSystem;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.network.CityFrontView.Event;
import com.codex.blacklight.network.CityFrontView.Intent;
import com.codex.blacklight.swarm.SwarmController;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

final class DistrictCommand {
    private static final Comparator<MilitarySoldier> PRECEDENCE=Comparator
            .comparingInt((MilitarySoldier s)->s.rank().ordinal()).reversed().thenComparing(MilitarySoldier::getUUID);
    private DistrictCommand(){}

    static void decide(ServerLevel level, MilitaryCampaignData data, DistrictCampaign line, DistrictCampaign.Post post) {
        long now=level.getGameTime();
        if((now/20+post.id.hashCode())%2!=0||!level.isPositionEntityTicking(post.box))return;
        var neighbours=level.getEntitiesOfClass(CityResident.class,new AABB(post.box).inflate(48),
                r->r.isAlive() && r.registeredAt(post.id) && !BlacklightInfectionSystem.isInfected(r));
        post.residents=neighbours.size();
        post.waiting=(int)neighbours.stream().filter(CityResident::hungry).count();
        post.sheltered=(int)neighbours.stream().filter(CityResident::sheltering).count();
        post.censusAt=now;
        post.equipment="";post.serviceStock=0;
        humans(level,data,line,post,neighbours,now);
        swarm(level,data,line,post,now);
    }
    private static List<MilitarySoldier> guards(ServerLevel l,DistrictCampaign.Post p) {
        return p.guards.stream().filter(id->!p.lost.contains(id)).map(l::getEntity).filter(MilitarySoldier.class::isInstance)
                .map(MilitarySoldier.class::cast).filter(s->(s.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH)==p.watch
                        &&s.tacticsAvailable()&&!s.isPassenger()&&!MilitaryHomeSystem.ordered(s)
                        && !MilitaryCampaignSystem.active(s)).sorted(PRECEDENCE).toList();
    }
    private static void humans(ServerLevel l,MilitaryCampaignData d,DistrictCampaign line,DistrictCampaign.Post p,List<CityResident> residents,long now){
        var local=guards(l,p).stream().filter(s->s.distanceToSqr(p.box.getCenter())<=48*48).toList();
        updateWard(l,d,p,local.size(),now);
        if(local.isEmpty()){p.human=null;p.support=null;return;}
        // A general can hear an allied post in radio range. Its actual senior officer signs the regional order.
        MilitarySoldier chief=null;
        for(var route:d.lines)for(var nearby:route.posts){
            if(nearby.watch!=p.watch||nearby.box.distSqr(p.box)>128*128)continue;
            for(var officer:guards(l,nearby)){
                if(officer.distanceToSqr(p.box.getCenter())>128*128||officer.commandRole()==MilitaryRole.TROOPER)continue;
                if(chief==null||PRECEDENCE.compare(officer,chief)<0)chief=officer;
            }
        }
        var senior=TheaterCommand.senior(l,d,p);if(senior!=null)chief=senior;
        if(chief==null)chief=local.getFirst();
        MilitarySoldier captain=null;
        for(var member:local)if(member!=chief){
            if(captain==null)captain=member;
            if(member.unitId()!=null && MilitaryOrganizationSystem.commander(l,member.unitId()).filter(member.getUUID()::equals).isPresent()){
                captain=member;break;
            }
        }
        if(captain==null)captain=chief;
        var threats=l.getEntitiesOfClass(Mob.class,new AABB(p.box).inflate(32),m->m.isAlive()&&BlacklightInfectionSystem.isInfected(m)
                && local.stream().anyMatch(s->s.distanceToSqr(m)<28*28&&s.hasLineOfSight(m)));
        boolean hurt=local.stream().filter(s->s.getHealth()<s.getMaxHealth()*.45F).count()*2>=local.size();
        var policy=TheaterCommand.direction(l,d,p,threats.size(),hurt?local.size():0);
        boolean convoy=line.cargo>0&&!line.destroyed&&l.getEntity(line.truck) instanceof MilitaryVehicle v
                && local.stream().anyMatch(s->s.distanceToSqr(v)<48*48&&s.hasLineOfSight(v));
        var damaged=l.getEntitiesOfClass(MilitaryVehicle.class,new AABB(p.box).inflate(32),v->v.health()>0&&v.health()<v.maxHealth()*.7
                &&v.faction()==local.getFirst().faction() && local.stream().anyMatch(s->s.hasLineOfSight(v))).stream()
                .min(Comparator.comparingDouble(v->v.health()/v.maxHealth())).orElse(null);
        var intent=Intent.HOLD;var goal=p.box;
        if(!threats.isEmpty() && (hurt||threats.size()>local.size()*2)){intent=Intent.FALLBACK;goal=line.depot;}
        else if(!threats.isEmpty() && (p.watch||p.ward==2)){intent=Intent.SCREEN;goal=p.box;}
        else if(p.sheltered>0 && !p.watch){
            var caller=residents.stream().filter(CityResident::sheltering).filter(r->local.stream().anyMatch(s->s.distanceToSqr(r)<28*28&&s.hasLineOfSight(r)))
                    .min(Comparator.comparingDouble(captain::distanceToSqr)).orElse(null);
            if(caller!=null){intent=Intent.PROTECT;goal=caller.residence();}
        }
        else if(convoy && !threats.isEmpty()){intent=Intent.ESCORT;goal=line.position;}
        else if(hurt){intent=Intent.TRIAGE;}
        else if(damaged!=null){intent=Intent.RECOVER;goal=damaged.blockPosition();}
        else if(p.stock>=0 && (p.stock<3||p.waiting>0) && !d.occupied(p.box)){intent=Intent.AID;
            if(line.requestedPost==null && p.waiting>0)line.requestedPost=p.id;}
        var theater=d.theaters.get(p.watch);
        var front=theater==null?null:theater.fronts.get(p.id);
        int firearmHolders=(int)local.stream().filter(s->s.getMainHandItem().getItem() instanceof com.codex.blacklight.firearms.FirearmItem).count();
        int armed=firearmHolders==0?local.size():(int)local.stream().filter(MilitarySoldier::hasBattleAmmunition).count();
        var geo=FutianDistricts.at(p.box);
        var strategy=TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                p.watch,firearmHolders==0?local.size():firearmHolders,armed,front!=null&&front.committed()>0?front.arms.ammunition():-1,
                line.depotStock,p.stock,p.hunger,p.waiting,threats.size(),convoy,
                !threats.isEmpty()&&threats.size()>=local.size(),geo==null?null:geo.role()));
        boolean manual=theater!=null&&front!=null&&theater.policy(front,now)!=TheaterArmy.Policy.AUTO;
        if(!manual&&!p.watch&&theater!=null&&p.ward==2&&!residents.isEmpty()&&!threats.isEmpty()&&d.civil.at(p.box)==null&&now>=p.civicQuietUntil){
            var tag=chief.getPersistentData().getCompound(TheaterCommand.POSTING);int grade=tag.getInt("grade");
            if(grade>=1&&grade<TheaterArmy.Grade.values().length&&tag.hasUUID("army")&&theater.id.equals(tag.getUUID("army"))){var office=new CommandAccess.Office(theater,TheaterArmy.Grade.values()[grade],tag.getInt("leaf"),p.watch);
                if(d.lines.stream().flatMap(line2->line2.posts.stream()).anyMatch(other->other!=p&&office.commands(other)&&other.box.distSqr(p.box)<=384*384&&CivilProtection.openings(l,d,other)>0))d.civil.network(d,office,p,p.box,chief.getUUID(),now);}}
        if(!manual&&p.ward==1&&threats.isEmpty()){var old=d.civil.at(p.box);if(old!=null&&old.npc()!=null&&p.id.equals(old.post())&&now-old.signed()>=600)d.civil.finishAutomatic(d,p);}
        if(!manual&&intent==Intent.HOLD&&convoy&&strategy.priority()==TheaterStrategyPlanner.Priority.ESCORT_CONVOY){
            intent=Intent.ESCORT;goal=line.position;
        }
        if(manual || intent==Intent.HOLD || intent==Intent.SCREEN){
            if(policy==TheaterArmy.Policy.RELIEF){intent=Intent.AID;goal=p.box;line.requestedPost=p.id;}
            if(policy==TheaterArmy.Policy.HOLD){intent=Intent.HOLD;goal=p.box;}
            if(policy==TheaterArmy.Policy.CLEAR && !threats.isEmpty()){
                if(!manual&&!strategy.allowOffensive()){
                    if(convoy){intent=Intent.ESCORT;goal=line.position;}
                    else if(p.stock>=0&&p.stock<=1&&!d.occupied(p.box)){intent=Intent.AID;goal=p.box;if(line.requestedPost==null)line.requestedPost=p.id;}
                    else{intent=Intent.HOLD;goal=p.box;}
                }else{
                    intent=Intent.CLEAR;var contact=threats.stream().min(Comparator.comparingDouble(captain::distanceToSqr)).orElseThrow();
                    goal=contact.blockPosition();
                    for(var s:local)if(s.hasLineOfSight(contact)&&s.validTarget(contact))s.setTarget(contact);
                }
            }
        }
        var previous=p.human;
        if(!manual&&!threats.isEmpty())TheaterCommand.callWing(l,d,p,chief,threats.stream().anyMatch(FieldEquipment.AIR_DEFENCE::accepts));
        int ranks=local.size()-(local.contains(chief)?1:0)-(captain!=chief?1:0);
        p.human=FieldDirective.issue(chief,captain,intent,goal,ranks,now);
        if(!d.occupied(p.box)){
            var request=threats.stream().anyMatch(FieldEquipment.AIR_DEFENCE::accepts)?Intent.AIR_WATCH:
                    intent==Intent.CLEAR&&threats.size()>=3?Intent.FIRE_SUPPORT:intent;
            var support=VehiclePatrolSystem.districtSupport(l,p.id,goal,p.watch,request,now);
            if(support!=null){
                p.equipment=support.fieldEquipment()==FieldEquipment.NONE?support.chassisId():support.fieldEquipment().id();
                p.serviceStock=support.serviceStock();
                if(!support.getUUID().equals(p.support))d.report(Event.VEHICLE_ASSIGNED,support.blockPosition(),p.box,1,now);
            }
            p.support=support==null?null:support.getUUID();
        }
        if(changed(previous,p.human))d.report(switch(intent){
            case FALLBACK->p.watch?Event.WATCH_FALLBACK:Event.ARMY_FALLBACK;case PROTECT->Event.CIVIL_PROTECTION;case SCREEN->Event.WATCH_SCREEN;case ESCORT->Event.ARMY_ESCORT;
            case AID->Event.ARMY_AID;case CLEAR->Event.CLEARANCE;case RECOVER->Event.RECOVERY_REQUEST;case TRIAGE->Event.CLINIC_REQUEST;
            default->Event.ARMY_HOLD;},p.box,goal,local.size(),now);
    }
    private static void updateWard(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,int guards,long now){
        var army=d.theaters.get(p.watch);
        var f=army==null?null:army.fronts.get(p.id);
        int previous=p.ward;
        p.ward=0;p.wardAt=now;
        if(guards>=2&&f!=null&&f.built>=2&&p.retreat==0&&!d.occupied(p.box)
                &&DistrictOperations.stock(DistrictOperations.box(l,p.box))>0){
            var zone=CityEcology.zone(l,p.box);
            boolean unsafe=zone==DistrictThreat.Zone.RED||f.pressure>0;
            p.ward=f.wardPlan==2?2:f.wardPlan==1&&unsafe?0:unsafe?2:1;
        }
        if(previous!=p.ward)d.report(p.ward==1?Event.WARD_OPEN:p.ward==2?Event.CORDON_OPEN:Event.WARD_LAPSED,p.box,p.box,guards,now);
    }
    static int ward(DistrictCampaign.Post p,long now){return p!=null&&p.wardAt>=0&&now-p.wardAt<=80?p.ward:0;}
    private static boolean changed(FieldDirective old,FieldDirective fresh){
        return old==null||old.intent()!=fresh.intent()||!old.chief().equals(fresh.chief())||!old.captain().equals(fresh.captain());
    }
    static BlockPos slot(BlockPos at,BlockPos post,BlockPos depot,int index){
        // Separate groups around the objective; leave a corridor between their footprints.
        int wing=index/8,lane=index%4,row=index/4%2;
        int side=(wing%2==0?-1:1)*(3+lane*3),depth=2+row*4+(wing/2)*9+(lane%2);
        int dx=post.getX()-depot.getX(),dz=post.getZ()-depot.getZ();
        if(Math.abs(dx)>Math.abs(dz))return at.offset(-Integer.signum(dx)*depth,0,side);
        return at.offset(side,0,-(dz<0?-1:1)*depth);
    }
    /** Threat-aware firing-line slot orienting the 2-row garrison perpendicular to an active incoming threat. */
    static BlockPos slotFacingThreat(BlockPos at,BlockPos post,BlockPos depot,BlockPos threat,int index){
        if(threat==null||threat.equals(post))return slot(at,post,depot,index);
        int dx=threat.getX()-post.getX(),dz=threat.getZ()-post.getZ();
        if(dx*dx+dz*dz<9)return slot(at,post,depot,index);
        int wing=index/8,lane=index%4,row=index/4%2;
        int side=(wing%2==0?-1:1)*(2+lane*3),depth=2+row*4+(wing/2)*8+(lane%2);
        if(Math.abs(dx)>Math.abs(dz))return at.offset(-Integer.signum(dx)*depth,0,side);
        return at.offset(side,0,-Integer.signum(dz)*depth);
    }
    static BlockPos station(ServerLevel l,DistrictCampaign.Post p,MilitarySoldier unit,BlockPos fallback,int index){
        var order=p.human;
        if(order==null||l.getGameTime()>order.until() || !(l.getEntity(order.chief()) instanceof MilitarySoldier chief)
                || !(l.getEntity(order.captain()) instanceof MilitarySoldier captain)||!captain.tacticsAvailable()||!chief.tacticsAvailable()
                ||MilitaryHomeSystem.ordered(chief)||MilitaryHomeSystem.ordered(captain))return fallback;
        if(order.intent()==Intent.FALLBACK)return order.goal();
        if(unit==chief)return p.box;
        if(unit!=captain && (unit.distanceToSqr(captain)>36*36||index<1))return fallback;
        return switch(order.intent()){case SCREEN,ESCORT,PROTECT,CLEAR->order.goal();case HOLD->p.box;default->fallback;};
    }
    private static void swarm(ServerLevel l,MilitaryCampaignData d,DistrictCampaign line,DistrictCampaign.Post p,long now){
        // Attach each wild mind to its nearest registered post, so one creature never issues two conflicting orders.
        var minds=l.getEntitiesOfClass(ChoirMind.class,new AABB(p.box).inflate(38),m->m.isAlive()&&!m.isNoAi()&&!m.isPassenger()
                && !SwarmController.bound(m)&&!com.codex.blacklight.combat.ImpactControl.stunned(m)
                && d.lines.stream().flatMap(c->c.posts.stream()).min(Comparator.comparingDouble(post->post.box.distToCenterSqr(m.position()))).orElse(null)==p);
        minds.sort(Comparator.comparing((ChoirMind m)->!m.arbiter()).thenComparing(ChoirMind::getUUID));
        if(minds.isEmpty()){if(p.swarm!=null&&p.swarm.until()<now)p.swarm=null;return;}
        var chief=minds.getFirst();
        if(!chief.arbiter()&&p.swarm==null)return;
        var captain=minds.stream().filter(m->m!=chief && chief.distanceToSqr(m)<=36*36&&chief.hasLineOfSight(m)).findFirst().orElse(null);
        // A human-form Evolved has its own decisions; the pack cannot conscript it as a relay.
        Mob relay=captain;
        if(relay==null)relay=l.getEntitiesOfClass(RelayHost.class,chief.getBoundingBox().inflate(24),
                m->m.isAlive()&&!SwarmController.bound(m)&&!m.isNoAi()&&chief.hasLineOfSight(m))
                .stream().min(Comparator.comparingDouble(chief::distanceToSqr)).orElse(null);
        if(relay==null){
            if(p.swarm==null||chief.arbiter())return;
            relay=chief; // Last local commander can act until a second mind arrives.
        }
        var reporter=relay;
        var seen=l.getEntitiesOfClass(MilitarySoldier.class,new AABB(p.box).inflate(36),s->s.isAlive()
                && (reporter.distanceToSqr(s)<30*30&&reporter.hasLineOfSight(s)||chief.distanceToSqr(s)<30*30&&chief.hasLineOfSight(s)));
        var contact=seen.stream().min(Comparator.comparingDouble(reporter::distanceToSqr)).orElse(null);
        if(contact!=null)chief.notice(contact.blockPosition());var last=chief.lastSight();
        var intent=chief.getHealth()<chief.getMaxHealth()*.45F || seen.size()>p.living(p.raiders)+2?Intent.SHELTER:contact==null?Intent.SCOUT:Intent.MUSTER;
        var goal=intent==Intent.SHELTER?p.box.south(12):intent==Intent.SCOUT?(last!=null?last:p.box.north(9)):contact.blockPosition();
        chief.direct(intent==Intent.SHELTER?goal:p.box.south(7),intent==Intent.SHELTER);
        if(captain!=null)captain.direct(goal,intent==Intent.SHELTER);
        int accepted=0;
        for(var id:p.raiders)if(l.getEntity(id) instanceof BlacklightCommonInfected rank && rank.distanceToSqr(reporter)<30*30
                && reporter.hasLineOfSight(rank)&&rank.receiveChorus(reporter,goal,intent==Intent.MUSTER?contact:null,intent==Intent.SHELTER)){
            if(++accepted>=6)break;
        }
        var old=p.swarm;p.swarm=FieldDirective.issue(chief,reporter,intent,goal,accepted,now);
        if(changed(old,p.swarm))d.report(switch(intent){case SCOUT->Event.SWARM_SCOUT;case SHELTER->Event.SWARM_SHELTER;default->Event.SWARM_MUSTER;},
                p.box,goal,accepted,now);
    }
}
