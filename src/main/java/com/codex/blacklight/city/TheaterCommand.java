package com.codex.blacklight.city;

import com.codex.blacklight.city.TheaterArmy.*;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.network.CityFrontView.*;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.TheaterView;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;

public final class TheaterCommand {
    static final String POSTING="BlacklightPosting";
    private TheaterCommand(){}
    static Grade permission(ServerPlayer player,TheaterArmy army,Front front,boolean watch){
        if(army==null||front==null)return null;
        var office=CommandAccess.current(player);
        return office!=null&&office.army()==army&&office.watch()==watch&&army.covers(office.grade(),office.leaf(),front.leaf)?office.grade():null;
    }
    static boolean controls(ServerPlayer viewer,DistrictCampaign.Post p){
        var army=MilitaryCampaignData.get(viewer.serverLevel()).theaters.get(p.watch);
        return army!=null&&permission(viewer,army,army.fronts.get(p.id),p.watch)!=null;
    }
    private static void tagPosting(MilitarySoldier soldier,TheaterArmy army,Front front,Grade grade){
        var tag=new CompoundTag();tag.putUUID("army",army.id);tag.putInt("grade",grade.ordinal());tag.putInt("leaf",front.leaf);
        tag.putUUID("holder",soldier.getUUID());soldier.getPersistentData().put(POSTING,tag);
    }
    static void post(MilitarySoldier soldier,TheaterArmy army,Front front,Grade grade){
        tagPosting(soldier,army,front,grade);
        long now=soldier.level().getGameTime();
        int seat=army.appointment(front.leaf,grade);
        if(grade.ordinal()<2){army.localOffices.put(seat,soldier.getUUID());army.announced.put(seat,now);}
        recordPosting(army,soldier.getUUID(),now,grade,front.leaf,soldier.blockPosition(),seat);
    }
    private static void recordPosting(TheaterArmy army,UUID officerId,long now,Grade grade,int leaf,BlockPos pos,int seat){
        var prior=army.career.history(officerId);
        UUID predecessor=army.former.get(seat);
        if(officerId.equals(predecessor))predecessor=null;
        OfficerCareerLedger.Kind kind=OfficerCareerLedger.Kind.APPOINTED;
        if(!prior.isEmpty()){
            var last=prior.getLast();
            if(grade.ordinal()>last.grade())kind=OfficerCareerLedger.Kind.PROMOTED;
            else if(last.leaf()!=leaf)kind=OfficerCareerLedger.Kind.TRANSFERRED;
        }
        army.career.record(officerId,now,kind,grade.ordinal(),leaf,pos,predecessor,"");
        if(predecessor!=null&&kind==OfficerCareerLedger.Kind.APPOINTED){
            army.career.record(predecessor,now,OfficerCareerLedger.Kind.REPLACED,grade.ordinal(),leaf,pos,officerId,"");
        }
    }
    static CompoundTag basePosting(ServerLevel l,MilitarySoldier soldier){
        if(soldier.commandRole()==MilitaryRole.TROOPER)return null;
        var base=CityMilitaryData.get(l).bases.get(soldier.getPersistentData().getString(CityMilitaryService.BASE_TAG));
        if(base==null||!Arrays.asList(base.slots).contains(soldier.getUUID()))return null;
        var d=MilitaryCampaignData.get(l);var a=d.theaters.get(base.site.blackwatch());if(a==null)return null;
        var station=d.lines.stream().filter(line->line.natural||line.headquarters).flatMap(line->line.posts.stream())
                .filter(p->p.watch==base.site.blackwatch()&&a.fronts.containsKey(p.id)&&p.box.distToCenterSqr(MilitaryHomeSystem.center(base))<128*128)
                .min(Comparator.comparingDouble(p->p.box.distToCenterSqr(MilitaryHomeSystem.center(base)))).orElse(null);
        if(station==null)return null;
        var grade=soldier.commandRole()==MilitaryRole.COMMANDER?Grade.BATTALION:soldier.commandRole()==MilitaryRole.OFFICER?Grade.PLATOON:Grade.SECTION;
        var tag=new CompoundTag();tag.putUUID("army",a.id);tag.putInt("leaf",a.fronts.get(station.id).leaf);tag.putInt("grade",grade.ordinal());return tag;
    }
    static boolean handles(Action a){return switch(a){case HQ_AUTO,HQ_HOLD,HQ_CLEAR,HQ_RELIEF,HQ_WORKS,HQ_WARD,HQ_RECON,HQ_SWEEP,HQ_OUTSIDE,HQ_REROUTE,HQ_RETURN,CIVIL_FALLBACK,HQ_AIR,HQ_COVER,HQ_GUNS,CIVIL_ROUTINE,CIVIL_HOME,CIVIL_CAMP,CIVIL_EVACUATE,CIVIL_RATIONS,CIVIL_CAMP_PAIR,CIVIL_EVAC_PAIR,CIVIL_MORE,CIVIL_NETWORK->true;default->false;};}
    static int issue(ServerPlayer p,Action a,UUID target,BlockPos sector,UUID receiver){
        var d=MilitaryCampaignData.get(p.serverLevel());var post=DistrictOperations.post(d,target);
        if(post==null||!controls(p,post)||!CommandAccess.commandEnabled(p.serverLevel()))return 0;
        if(d.crisisPosts.containsKey(target)&&a!=Action.HQ_AUTO&&a!=Action.HQ_HOLD&&a!=Action.HQ_CLEAR&&a!=Action.HQ_RELIEF)return 0;
        var army=d.theaters.get(post.watch);var f=army.fronts.get(target);var grade=permission(p,army,f,post.watch);
        if(grade==Grade.SECTION){
            if(!post.box.closerToCenterThan(p.position(),32)||!(a==Action.HQ_HOLD||a==Action.HQ_CLEAR||a==Action.HQ_RELIEF))return 0;
            var home=CrisisDistrict.lab(p.level().dimension())?CrisisDistrict.get(p.serverLevel()).known(post.box):null;
            var spot=a==Action.HQ_CLEAR&&home!=null&&home.heardAt>=0&&p.level().getGameTime()-home.heardAt<=600?home.lastContact:
                    a==Action.HQ_RELIEF&&home!=null?home.shelter:a==Action.HQ_HOLD?post.box:null;
            if(spot==null)return 0;int n=0;for(var who:post.guards)if(p.serverLevel().getEntity(who) instanceof MilitarySoldier s&&s.tacticsAvailable()&&s.distanceToSqr(p)<32*32&&p.hasLineOfSight(s)&&!MilitaryHomeSystem.ordered(s)){
                s.holdDistrictSlot(spot,false);if(++n==8)break;}return n;
        }
        if(a==Action.HQ_OUTSIDE)return d.outside.request(p.serverLevel(),d,post)?1:0;
        if(a==Action.HQ_AIR||a==Action.HQ_COVER||a==Action.HQ_GUNS){var l=p.serverLevel();
            if(d.occupied(post.box)||post.retreat>0)return 0;
            if(a==Action.HQ_GUNS)return com.codex.blacklight.military.vehicle.VehiclePatrolSystem.districtSupport(l,post.id,post.box,post.watch,Intent.FIRE_SUPPORT,l.getGameTime())!=null?1:0;
            return dispatchWing(l,d,CommandAccess.current(p),p.getUUID(),post,receiver,a==Action.HQ_COVER,false)?1:0;}
        if(a==Action.HQ_REROUTE||a==Action.HQ_RETURN)return d.outside.divert(p.serverLevel(),d,CommandAccess.current(p),post,a==Action.HQ_RETURN)?1:0;
        if(a==Action.CIVIL_FALLBACK)return !d.occupied(post.box)&&d.civil.fallback(d,CommandAccess.current(p),post,sector,receiver,p.level().getGameTime())?1:0;
        if(a==Action.CIVIL_NETWORK)return d.civil.network(d,CommandAccess.current(p),post,sector,null,p.level().getGameTime())?1:0;
        var rule=switch(a){
            case CIVIL_ROUTINE->TheaterView.CivilRule.ROUTINE;
            case CIVIL_HOME->TheaterView.CivilRule.HOME;
            case CIVIL_CAMP,CIVIL_CAMP_PAIR->TheaterView.CivilRule.CAMP;
            case CIVIL_EVACUATE,CIVIL_EVAC_PAIR->TheaterView.CivilRule.EVACUATE;
            default->null;
        };
        if(a==Action.CIVIL_MORE){if(sector==null||d.occupied(post.box)||!CommandAccess.current(p).sector(d,sector))return 0;var order=d.civil.at(sector);if(order==null||!order.post().equals(post.id)||!d.civil.batch(sector,true))return 0;d.setDirty();return 1;}
        if(rule!=null){boolean pair=a==Action.CIVIL_CAMP_PAIR||a==Action.CIVIL_EVAC_PAIR;var old=sector==null?null:d.civil.at(sector);
            if(pair&&old!=null&&old.rule()==rule&&old.post().equals(post.id)&&Objects.equals(old.receiver(),receiver)&&d.civil.limited(sector))return 0;
            if(d.occupied(post.box)||!d.civil.issue(d,CommandAccess.current(p),post,sector,rule,receiver,p.level().getGameTime()))return 0;
            if(pair)d.civil.batch(sector,false);return 1;}
        if(a==Action.CIVIL_RATIONS){
            var line=d.lineFor(target);
            if(sector==null||DistrictTerritory.cell(sector)!=DistrictTerritory.cell(post.box)||d.occupied(post.box)||post.need()<=0
                    ||line.paused||line.retiring||line.destroyed||line.movingTo!=null||target.equals(line.requestedPost)||target.equals(line.target))return 0;
            line.requestedPost=target;d.setDirty();return 1;
        }
        if(a==Action.HQ_WORKS){f.worksPlan=(f.worksPlan+1)%4;f.nextWork=0;d.setDirty();return 1;}
        if(a==Action.HQ_WARD){f.wardPlan=(f.wardPlan+1)%3;d.setDirty();return 1;}
        if(a==Action.HQ_RECON||a==Action.HQ_SWEEP){
            if(sector==null||Math.abs((long)Math.floorDiv(post.box.getX(),256)-Math.floorDiv(sector.getX(),256))>1
                    ||Math.abs((long)Math.floorDiv(post.box.getZ(),256)-Math.floorDiv(sector.getZ(),256))>1)return 0;
            if(a==Action.HQ_RECON)return com.codex.blacklight.military.vehicle.VehiclePatrolSystem.survey(p.serverLevel(),post.box,post.watch,sector)?1:0;
            var office=CommandAccess.current(p);
            if(!d.survey.reconAt(d,office,sector))return 0;
            for(var r:d.reports.reversed())if(r.event()==Event.SOURCE_SIGHTED&&r.side()==(post.watch?2:1)
                    &&p.level().getGameTime()-r.time()<=1200&&DistrictTerritory.cell(r.to())==DistrictTerritory.cell(sector))
                return MilitaryCampaignSystem.dispatchSighting(p.serverLevel(),r.to(),post.watch,office)?1:0;
            return 0;
        }
        var policy=switch(a){case HQ_HOLD->Policy.HOLD;case HQ_CLEAR->Policy.CLEAR;case HQ_RELIEF->Policy.RELIEF;default->Policy.AUTO;};
        army.order(new Instruction(p.getUUID(),f.leaf,grade,policy,p.level().getGameTime()+1200));
        d.setDirty();return 1;
    }
    static void prepare(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c,DistrictCampaign.Post p){
        if(!c.natural&&!c.headquarters)return;
        prepare(l,d,p);
    }
    static void prepare(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p){
        boolean created=!d.theaters.containsKey(p.watch);
        var army=d.theaters.computeIfAbsent(p.watch,TheaterArmy::new);
        boolean newFront=!army.fronts.containsKey(p.id);
        var f=army.register(p.id,p.box);
        if(created||newFront)d.setDirty();
        if(!l.isPositionEntityTicking(p.box)||d.occupied(p.box)||l.getGameTime()%40!=0)return;
        // Muster a real unassigned Blackwatch specialist already present at the garrison.
        if(p.watch&&p.specialist==null){var supers=l.getEntitiesOfClass(com.codex.blacklight.entity.EncounterMob.class,new AABB(p.box).inflate(18),m->m.isAlive()&&m.kind()==com.codex.blacklight.entity.EncounterKind.SUPER_SOLDIER&&!m.getPersistentData().hasUUID("SpecialPost"));
            supers.stream().min(Comparator.comparingDouble(m->m.distanceToSqr(p.box.getCenter()))).ifPresent(m->{p.specialist=m.getUUID();m.getPersistentData().putUUID("SpecialPost",p.id);m.setPersistenceRequired();d.setDirty();});}
        if(!p.staffConfirmed){
            var local=p.guards.stream().filter(id->!p.lost.contains(id)).map(l::getEntity).filter(MilitarySoldier.class::isInstance)
                    .map(MilitarySoldier.class::cast).filter(s->s.tacticsAvailable()&&!MilitaryHomeSystem.ordered(s)
                            &&(s.faction()==MilitaryFaction.BLACKWATCH)==p.watch).sorted(Comparator.comparing(MilitarySoldier::getUUID)).toList();
            if(local.size()>=2){
                if(local.stream().noneMatch(s->s.commandRole()==MilitaryRole.OFFICER||s.commandRole()==MilitaryRole.COMMANDER))
                    local.getFirst().setCommandRole(MilitaryRole.OFFICER);
                if(local.stream().noneMatch(s->s.commandRole()==MilitaryRole.TEAM_LEADER))
                    local.stream().filter(s->s.commandRole()==MilitaryRole.TROOPER).findFirst().ifPresent(s->s.setCommandRole(MilitaryRole.TEAM_LEADER));
                p.staffConfirmed=true;d.setDirty();
            }
        }
        boolean posted=false;
        for(var id:p.guards)if(l.getEntity(id) instanceof MilitarySoldier s && !s.getPersistentData().contains(POSTING)
                && (s.faction()==MilitaryFaction.BLACKWATCH)==p.watch && s.commandRole()!=MilitaryRole.TROOPER){
            post(s,army,f,s.commandRole()==MilitaryRole.TEAM_LEADER?Grade.SECTION:Grade.PLATOON);
            posted=true;
        }
        if(posted)d.setDirty();
        if(l.getGameTime()%80!=0||!l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || !CityConfig.SPAWNS.get() || CityTravel.isCity(l.dimension())&&(!CityData.get(l).population
                ||com.codex.blacklight.infection.WorldOutbreakSystem.cityPopulationSlots(l,false)<=0)
                || l.players().stream().noneMatch(pl->p.box.closerToCenterThan(pl.position(),80)))return;
        for(var grade:Grade.values()){
            if(!army.covers(grade,f.leaf,f.leaf))continue;
            if(grade.ordinal()<2||army.officers.containsKey(army.appointment(f.leaf,grade)))continue;
            if(army.reserve[f.leaf/64]==0||BattlefieldBudget.remaining(l.getServer())==0)return;
            int soldiers=0;for(var entity:l.getAllEntities())if(entity instanceof MilitarySoldier s&&s.isAlive()&&!s.isTrafficCrew())soldiers++;
            if(soldiers>=CityConfig.MILITARY_GARRISON_LIMIT.get())return;
            var s=(p.watch?ModEntities.BLACKWATCH_COMMANDER:ModEntities.MILITARY_COMMANDER).get().create(l);
            if(s==null)return;
            var site=p.box.offset((grade.ordinal()-3)*3,0,-8);
            for(var at:SwarmFieldBattle.ground(l,site)){
                s.setPos(at.getBottomCenter());
                if(!l.noCollision(s)||!l.getEntities(s,s.getBoundingBox()).isEmpty())continue;
                if(!BattlefieldBudget.take(l.getServer()))return;
                s.setCommandRole(grade.ordinal()<=3?MilitaryRole.OFFICER:MilitaryRole.COMMANDER);s.setRank(grade.rank);
                s.setCustomName(Component.translatable(grade.key(p.watch)));s.setPersistenceRequired();tagPosting(s,army,f,grade);
                s.initializeNativeLoadout("theater:"+grade.name());s.setAutomaticUnitJoin(false);
                if(l.addFreshEntity(s)){
                    if(!army.appoint(f.leaf,grade,s.getUUID()))s.discard();
                    else {
                        int seat=army.appointment(f.leaf,grade);
                        army.announced.put(seat,l.getGameTime());
                        recordPosting(army,s.getUUID(),l.getGameTime(),grade,f.leaf,p.box,seat);
                    }
                    d.setDirty();
                }
                return;
            }
            return;
        }
    }
    static void removed(MilitaryCampaignData d,Entity entity){
        if(!(entity instanceof MilitarySoldier s))return;
        var army=d.theaters.get(s.faction()==MilitaryFaction.BLACKWATCH);
        var tag=s.getPersistentData().getCompound(POSTING);int i=tag.getInt("grade");
        long now=s.level().getGameTime();
        if(army!=null&&tag.hasUUID("army")&&army.id.equals(tag.getUUID("army"))&&i>=0&&i<2){
            army.former.put(army.appointment(tag.getInt("leaf"),Grade.values()[i]),s.getUUID());
            army.localOffices.remove(army.appointment(tag.getInt("leaf"),Grade.values()[i]),s.getUUID());
            army.career.record(s.getUUID(),now,OfficerCareerLedger.Kind.KIA,i,tag.getInt("leaf"),s.blockPosition(),null,"");
            for(var p:d.posts().filter(p->p.guards.contains(s.getUUID())).toList())p.staffConfirmed=false;
            d.setDirty();
        }
        if(army!=null&&(army.officers.containsValue(s.getUUID())||army.field.containsKey(s.getUUID()))){
            int leaf=tag.contains("leaf")?tag.getInt("leaf"):-1;
            int grade=tag.contains("grade")?tag.getInt("grade"):-1;
            army.career.record(s.getUUID(),now,OfficerCareerLedger.Kind.KIA,grade,leaf,s.blockPosition(),null,"");
            army.lostOfficer(s.getUUID());d.setDirty();
        }
    }
    static Policy direction(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,int seen,int wounded){
        var army=d.theaters.get(p.watch);var f=army==null?null:army.fronts.get(p.id);if(f==null||d.occupied(p.box))return Policy.AUTO;
        if(!l.isPositionEntityTicking(p.box))return Policy.AUTO;
        long now=l.getGameTime();f.observed=now;f.pressure=seen;
        var route=d.lineFor(p.id);
        int localCount=0,firearmCount=0,armedCount=0;
        for(var id:p.guards)if(!p.lost.contains(id)&&l.getEntity(id) instanceof MilitarySoldier s&&s.isAlive()&&s.distanceToSqr(p.box.getCenter())<=48*48){
            localCount++;
            if(s.getMainHandItem().getItem() instanceof com.codex.blacklight.firearms.FirearmItem){
                firearmCount++;if(s.hasBattleAmmunition())armedCount++;
            }
        }
        boolean convoyActive=route!=null&&route.cargo>0&&!route.destroyed&&!route.paused;
        int depotStock=route==null?0:route.depotStock;
        var geo=FutianDistricts.at(p.box);
        int evalTroops=firearmCount>0?firearmCount:localCount;
        int evalArmed=firearmCount>0?armedCount:localCount;
        var assessment=TheaterStrategyPlanner.assess(new TheaterStrategyPlanner.Input(
                p.watch,evalTroops,evalArmed,f.committed()>0?f.arms.ammunition():-1,depotStock,p.stock,p.hunger,p.waiting,
                seen,convoyActive,seen>0&&seen>=Math.max(2,localCount),geo==null?null:geo.role()));
        String prevStrategy=f.strategy,prevSupply=f.supplyState;
        f.strategy=assessment.priority().name();
        f.supplyState=assessment.supply().name();
        boolean dirtied=!Objects.equals(prevStrategy,f.strategy)||!Objects.equals(prevSupply,f.supplyState);
        if(seen>0){
            var chief=senior(l,d,p);
            if(chief!=null){
                var ctag=chief.getPersistentData().getCompound(POSTING);
                if(army.career.record(chief.getUUID(),now,OfficerCareerLedger.Kind.BATTLE,
                        ctag.contains("grade")?ctag.getInt("grade"):-1,f.leaf,p.box,null,"contact:"+seen))dirtied=true;
            }
        }
        if(dirtied)d.setDirty();
        var policy=standingOrder(l,army,f,p.watch);
        if(policy==Policy.AUTO){
            if(wounded>0||p.waiting>0)policy=Policy.RELIEF;
            else if(seen>0){
                if(!assessment.allowOffensive()){
                    policy=assessment.priority()==TheaterStrategyPlanner.Priority.ESCORT_CONVOY?Policy.RELIEF:Policy.HOLD;
                }else{
                    policy=p.watch?Policy.CLEAR:Policy.HOLD;
                }
            }
        }
        if(now>=f.nextMuster){
            f.nextMuster=now+200;
            int valueBonus=geo==null?0:TheaterStrategyPlanner.districtValue(geo.role())/6;
            f.needs=f.pressure*4+p.waiting+wounded+(f.pressure>0?valueBonus:0);
            var allocated=army.allocation(f,now);
            int desired=policy==Policy.HOLD?128:policy==Policy.CLEAR?64:policy==Policy.RELIEF?32:8;
            if(!assessment.allowOffensive()&&policy==Policy.CLEAR)desired=Math.min(desired,32);
            if(!StrategicHordeSystem.committed(d,p.id))army.rotateHome(f,Math.min(desired,army.size(allocated,f.leaf)));
            int sent=army.mobilize(f,allocated,desired);
            if(route!=null&&!route.paused&&!route.destroyed&&route.depotStock>0)army.depot.supply(f.arms,f.committed());
            if(sent>0)d.report(Event.MOBILIZED,p.box,p.box,sent,now);
        }
        return policy;
    }
    static Policy standingOrder(ServerLevel level,TheaterArmy army,Front front,boolean watch){
        long now=level.getGameTime();
        army.orders.values().removeIf(o->o.expires()<=now||!(level.getPlayerByUUID(o.author()) instanceof ServerPlayer player)
                ||permission(player,army,new Front(o.leaf()),watch)!=o.grade());
        return army.policy(front,now);
    }
    private static List<com.codex.blacklight.military.aircraft.WingAircraft> localWing(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p){
        var visible=l.getEntitiesOfClass(com.codex.blacklight.military.aircraft.WingAircraft.class,new AABB(p.box).inflate(128),v->v.isAlive()&&v.belongs(p.watch)&&v.berth()!=null&&p.box.distSqr(v.berth())<=112*112
                &&(p.aircraft.containsKey(v.getUUID())||d.lines.stream().flatMap(line->line.posts.stream()).noneMatch(s->s.aircraft.containsKey(v.getUUID()))&&d.lines.stream().flatMap(line->line.posts.stream()).filter(s->s.watch==p.watch).min(Comparator.<DistrictCampaign.Post>comparingDouble(s->s.box.distSqr(v.berth())).thenComparing(s->s.id)).orElse(null)==p));
        for(var id:p.aircraft.keySet())if(l.getEntity(id) instanceof com.codex.blacklight.military.aircraft.WingAircraft v&&v.isAlive()&&v.berth()!=null&&(v.crewId()==null||v.belongs(p.watch))&&!visible.contains(v))visible.add(v);return visible;
    }
    static boolean dispatchWing(ServerLevel l,MilitaryCampaignData d,CommandAccess.Office office,UUID signer,DistrictCampaign.Post p,UUID selected,boolean fighter,boolean auto){
        if(office==null||office.grade()==Grade.SECTION||!office.commands(p)||!CommandAccess.commandEnabled(l)||d.occupied(p.box)||p.retreat>0)return false;
        for(var v:localWing(l,d,p))if((selected==null||selected.equals(v.getUUID()))&&v.fighter()==fighter&&v.issue(l,p.box)){
            p.lastAirSigner=signer;p.lastAirframe=v.getUUID();p.automaticAir=auto;p.airOrderAt=l.getGameTime();d.setDirty();return true;}return false;
    }
    static int requestAir(ServerPlayer signer,boolean fighter){
        var l=signer.serverLevel();var d=MilitaryCampaignData.get(l);var office=CommandAccess.current(signer);
        if(office==null||office.grade().ordinal()<Grade.BATTALION.ordinal()||signer.level().dimension()!=CrisisDistrict.SANDBOX||!office.sector(d,signer.blockPosition()))return 0;
        var ward=CrisisDistrict.get(l).known(signer.blockPosition());
        if(ward==null||ward.lastContact==null||ward.heardAt<0||l.getGameTime()-ward.heardAt>1200){signer.sendSystemMessage(Component.translatable("street.blacklight.air_stale"));return 0;}
        for(var base:d.posts().filter(office::commands).filter(p->(p.service.equals("navy")||p.service.equals("air"))&&!d.occupied(p.box)&&p.retreat==0).toList()){
            for(var craft:localWing(l,d,base))if(craft.fighter()==fighter&&craft.issue(l,ward.lastContact)){
                base.lastAirSigner=signer.getUUID();base.lastAirframe=craft.getUUID();base.airOrderAt=l.getGameTime();base.automaticAir=false;d.setDirty();
                signer.sendSystemMessage(Component.translatable("street.blacklight.air_issued",base.box.toShortString(),craft.getUUID().toString().substring(0,8)));return 1;
            }
        }
        signer.sendSystemMessage(Component.translatable("street.blacklight.air_wait"));return 0;
    }
    static int requestGunship(ServerPlayer signer){
        var l=signer.serverLevel();var d=MilitaryCampaignData.get(l);var office=CommandAccess.current(signer);
        if(office==null||office.grade().ordinal()<Grade.BATTALION.ordinal()||signer.level().dimension()!=CrisisDistrict.SANDBOX||!office.sector(d,signer.blockPosition()))return 0;
        if(!office.watch()){signer.sendSystemMessage(Component.translatable("street.blacklight.gunship_blackwatch_only"));return 0;}
        var ward=CrisisDistrict.get(l).known(signer.blockPosition());
        if(ward==null||ward.lastContact==null||ward.heardAt<0||l.getGameTime()-ward.heardAt>1200){signer.sendSystemMessage(Component.translatable("street.blacklight.air_stale"));return 0;}
        var contact=ward.lastContact;
        var observed=l.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(contact).inflate(24),
                e->e.isAlive()&&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(e))
                .stream().min(Comparator.comparingDouble(e->e.distanceToSqr(contact.getCenter()))).orElse(null);
        if(com.codex.blacklight.military.aircraft.HelicopterSupport.requestAt(l,signer,net.minecraft.world.phys.Vec3.atBottomCenterOf(contact),observed)){
            var craftId=com.codex.blacklight.military.aircraft.HelicopterSupport.lastCraft(signer);
            d.posts().filter(office::commands).filter(p->p.watch&&!d.occupied(p.box)&&p.retreat==0).findFirst().ifPresent(post->{
                post.lastAirSigner=signer.getUUID();post.lastAirframe=craftId;post.airOrderAt=l.getGameTime();post.automaticAir=false;d.setDirty();
            });
            String serial=craftId==null?"BW-HELI":craftId.toString().substring(0,8);
            signer.sendSystemMessage(Component.translatable("street.blacklight.gunship_issued",contact.toShortString(),serial));
            return 1;
        }
        signer.sendSystemMessage(Component.translatable("street.blacklight.gunship_wait"));return 0;
    }
    static void callWing(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p,MilitarySoldier officer,boolean flying){
        if(p.aircraft.isEmpty()||p.airOrderAt>=0&&l.getGameTime()-p.airOrderAt<400||!officer.tacticsAvailable()||officer.commandRole()==MilitaryRole.TROOPER)return;
        var army=d.theaters.get(p.watch);var tag=officer.getPersistentData().getCompound(POSTING);int grade=tag.getInt("grade");
        if(army==null||!tag.hasUUID("army")||!army.id.equals(tag.getUUID("army"))||grade<1||grade>=Grade.values().length||army.policy(army.fronts.get(p.id),l.getGameTime())!=Policy.AUTO)return;
        dispatchWing(l,d,new CommandAccess.Office(army,Grade.values()[grade],tag.getInt("leaf"),p.watch),officer.getUUID(),p,null,flying,true);
    }
    private static List<TheaterView.Person> personnel(ServerLevel l,TheaterArmy a,Front f,DistrictCampaign.Post post,int authorized){
        var people=new LinkedHashMap<UUID,TheaterView.Person>();
        for(int i=authorized;i>=0;i--){var grade=Grade.values()[i];if(!a.covers(grade,f.leaf,f.leaf))continue;var id=a.officers.get(a.appointment(f.leaf,grade));if(id==null)continue;
            var body=l.getEntity(id);people.put(id,person(id,body,i>=4?"commander":"officer",i));}
        if(f.vehicle!=null&&l.getEntity(f.vehicle) instanceof com.codex.blacklight.entity.MilitaryVehicle v){for(var passenger:v.getPassengers())if(passenger instanceof MilitarySoldier s&&s.isAlive())people.putIfAbsent(s.getUUID(),person(s.getUUID(),s,s.commandRole().id(),-1));}
        else if(f.parked!=null){for(var passenger:f.parked.getList("Passengers",10)){var n=(CompoundTag)passenger;if(n.hasUUID("UUID")){var id=n.getUUID("UUID");people.putIfAbsent(id,person(id,null,"unknown",-1));}}}
        for(var id:post.guards)if(!post.lost.contains(id)&&l.getEntity(id) instanceof MilitarySoldier s&&s.isAlive()){var t=s.getPersistentData().getCompound(POSTING);
            people.putIfAbsent(id,person(id,s,id.equals(f.engineer)?"engineer":s.commandRole().id(),t.contains("grade")?t.getInt("grade"):-1));}
        for(var id:post.guards)if(!post.lost.contains(id)&&!people.containsKey(id)&&l.getEntity(id)==null)people.put(id,person(id,null,"unknown",-1));
        post.company.names.forEach((id,role)->{if(!post.company.lost.contains(id))people.putIfAbsent(id,person(id,l.getEntity(id),role.name().toLowerCase(Locale.ROOT),-1));});
        if(post.specialist!=null&&!post.lost.contains(post.specialist))people.putFirst(post.specialist,person(post.specialist,l.getEntity(post.specialist),"specialist",-1));
        var data=MilitaryCampaignData.get(l);
        return people.values().stream().limit(64).map(p->{
            if(p.grade()<0)return p;
            var grade=Grade.values()[p.grade()];int key=a.appointment(f.leaf,grade);
            int leaf=a.seats.getOrDefault(key,p.grade()<2?f.leaf:-1);
            if(leaf<0&&l.getEntity(p.id()) instanceof MilitarySoldier officer)leaf=officer.getPersistentData().getCompound(POSTING).getInt("leaf");
            int home=leaf;var base=data.posts().filter(st->st.watch==post.watch&&a.fronts.get(st.id)!=null&&a.fronts.get(st.id).leaf==home).map(st->st.box).findFirst().orElse(null);
            return new TheaterView.Person(p.id(),p.rank(),p.role(),p.grade(),p.present(),p.health(),p.max(),p.rounds(),p.reserve(),p.decision(),base,leaf,a.former.get(key),a.career.summaryLines(p.id(),4));
        }).toList();
    }
    static int queryOfficerHistory(ServerPlayer viewer,String query){
        var level=viewer.serverLevel();var data=MilitaryCampaignData.get(level);
        int matched=0;
        for(boolean watch:new boolean[]{false,true}){
            var army=data.theaters.get(watch);if(army==null)continue;
            var ids=army.career.search(query);
            for(var id:ids){
                var entries=army.career.history(id);if(entries.isEmpty())continue;
                matched++;
                String branch=watch?"BW":"ARMY";
                boolean active=army.officers.containsValue(id)||army.localOffices.containsValue(id);
                var latest=entries.getLast();
                viewer.sendSystemMessage(Component.translatable("crisis.blacklight.officer_header",
                        branch,"#"+id.toString().substring(0,8),active?"ACTIVE":"FORMER",entries.size(),
                        latest.post()==null?"—":latest.post().toShortString()));
                if(query!=null&&!query.isBlank()){
                    for(var e:entries){
                        String rel=e.relatedOfficer()==null?"":" #"+e.relatedOfficer().toString().substring(0,8);
                        viewer.sendSystemMessage(Component.literal("  [t="+e.time()+"] "+e.kind().name()
                                +(e.grade()>=0?" G"+e.grade():"")
                                +(e.post()!=null?" @"+e.post().toShortString():"")
                                +rel+(e.note().isEmpty()?"":" ("+e.note()+")")));
                    }
                }
            }
        }
        if(matched==0)viewer.sendSystemMessage(Component.translatable("crisis.blacklight.officer_none"));
        return matched;
    }
    private static TheaterView.Person person(UUID id,Entity e,String role,int grade){var s=e instanceof MilitarySoldier soldier?soldier:null;var body=e instanceof net.minecraft.world.entity.LivingEntity l&&l.isAlive()?l:null;
        if(s!=null&&s.underCanopy())role="parachutist";
        return new TheaterView.Person(id,s==null?"":s.rank().id(),role,grade,body!=null,body==null?-1:(int)Math.ceil(body.getHealth()),body==null?-1:(int)Math.ceil(body.getMaxHealth()),s==null?-1:s.magazineAmmo(),s==null?-1:s.reserveAmmo(),s==null?"":s.temper().decision(),null,-1,null);}
    static TheaterView view(ServerLevel l,MilitaryCampaignData d,ServerPlayer p,CommandAccess.Office office){
        if(p==null)return TheaterView.EMPTY;
        var rows=new ArrayList<TheaterView.Post>();
        var wings=new ArrayList<TheaterView.Wing>();
        var stations=new ArrayList<TheaterView.Station>();
        for(var station:d.posts().toList()){
            var a=d.theaters.get(station.watch);var f=a==null?null:a.fronts.get(station.id);if(f==null)continue;
            if(office==null||!office.commands(station))continue;
            var grade=office.grade();
            if(!station.service.isEmpty()&&!station.company.commissioned)for(var id:station.guards)if(l.getEntity(id) instanceof MilitarySoldier guard&&guard.isAlive()&&!station.company.knows(id)){station.company.assign(id,ServiceCompany.Duty.STATION);d.setDirty();}
            var reported=new HashSet<UUID>();for(var craft:localWing(l,d,station)){if(wings.size()>=128)break;reported.add(craft.getUUID());if(station.aircraft.containsKey(craft.getUUID()))ServiceCompany.pilot(d,station,craft.getUUID(),craft.crewId());wings.add(new TheaterView.Wing(craft.getUUID(),station.id,craft.fighter(),craft.fleet(),craft.berth(),craft.report(l),craft.crewId(),(int)Math.ceil(craft.getHealth()),(int)craft.getMaxHealth(),craft.store()));}
            for(var entry:station.aircraft.entrySet())if(!reported.contains(entry.getKey())&&wings.size()<128){boolean navy=station.service.equals("navy");var id=entry.getKey();wings.add(new TheaterView.Wing(id,station.id,entry.getValue().equals(HarborLayout.pad(navy,0)),navy,entry.getValue(),station.lost.contains(id)?"lost":"unknown",station.pilots.get(id),-1,-1,false));}
             var c=d.lineFor(station.id);
             var escort=station.service.equals("escort")?station:station.service.equals("navy")&&station.escortRegistered&&c!=null?c.posts.stream().filter(other->other.service.equals("escort")&&office.commands(other)).findFirst().orElse(null):null;
            int hullReport=station.box.equals(HarborLayout.post(true))?HarborCondition.get(l).report(0):station.box.equals(WingStation.ESCORT)?HarborCondition.get(l).report(1):-1;
            long hullTime=hullReport<0?-1:HarborCondition.get(l).surveyedAt(station.box.equals(WingStation.ESCORT)?1:0);
            stations.add(new TheaterView.Station(station.id,station.watch?"watch":station.service.isEmpty()?"army":station.service,personnel(l,a,f,station,grade.ordinal()),escort!=null,escort==null?null:escort.id,station.company.report(l,station.service),station.lastAirSigner,station.lastAirframe,station.automaticAir,station.airOrderAt,hullReport,hullTime));
            var staffed=new ArrayList<Integer>();
            for(var g:Grade.values())if(g.ordinal()<2?station.guards.stream().anyMatch(id->l.getEntity(id) instanceof MilitarySoldier s&&
                    s.getPersistentData().getCompound(POSTING).contains("grade")&&s.getPersistentData().getCompound(POSTING).getInt("grade")==g.ordinal()):
                     a.covers(g,f.leaf,f.leaf)&&a.officers.containsKey(a.appointment(f.leaf,g)))staffed.add(g.ordinal());
            boolean corps=grade==Grade.CORPS;
            int arrived=(int)station.campBeds.values().stream().filter(Boolean.TRUE::equals).count();
            var next=c==null?null:c.dispatchChoice(d);
            rows.add(new TheaterView.Post(station.id,station.watch,f.leaf,corps?a.living():-1,corps?a.ready():-1,
                    f.committed(),corps?a.fallen:-1,f.readiness,grade.ordinal(),a.policy(f,l.getGameTime()).name(),staffed,
                     f.arms.vehicles(),f.arms.ammunition(),a.establishment,f.built,f.workState==DistrictEngineers.EMPTY&&station.missingMaterial!=0?station.missingMaterial:f.workState,f.worksPlan,f.wardPlan,
                       l.isPositionEntityTicking(station.box)?CivilProtection.capacity(l,d,station):-1,station.campBeds.size()-arrived,arrived,c!=null&&station.id.equals(c.requestedPost),next!=null&&office.commands(next)?next.box:null,f.fortBuilt,
                       d.crisisPosts.containsKey(station.id),f.strategy,f.supplyState,a.totalAuthorized(),a.packages.length));
        }
        List<Integer> hubStates = List.of(0, 0, 0);
        if (l.dimension().equals(CityTravel.CITY) && CitySystem.futian(l)) {
            var hubs = StrategicHubSystem.get(l);
            hubStates = List.of(
                    hubs.state(StrategicHubSystem.Hub.AIRPORT).ordinal(),
                    hubs.state(StrategicHubSystem.Hub.STADIUM).ordinal(),
                    hubs.state(StrategicHubSystem.Hub.FORTRESS).ordinal());
        }
        return new TheaterView(rows,d.survey.view(l,p,office),d.civil.view(d,office),d.trails.view(p,office),d.outside.view(l,d,office),wings,stations,d.households.view(d,office),hubStates);
    }
    static void reportTheaterPosture(ServerPlayer viewer){
        var level=viewer.serverLevel();
        var d=MilitaryCampaignData.get(level);
        DistrictCampaign.Post nearest=null;TheaterArmy.Front nearestFront=null;double bestDist=Double.MAX_VALUE;
        int strained=0,builtTotal=0,activeWorks=0;
        for(var station:d.posts().toList()){
            var army=d.theaters.get(station.watch);
            var front=army==null?null:army.fronts.get(station.id);
            if(front==null)continue;
            if(!"HEALTHY".equals(TheaterStrategyPlanner.normalizeSupply(front.supplyState)))strained++;
            builtTotal+=Math.max(0,front.built);
            if(front.workState==DistrictEngineers.FETCH||front.workState==DistrictEngineers.BUILD)activeWorks++;
            double dist=station.box.distSqr(viewer.blockPosition());
            if(dist<bestDist){bestDist=dist;nearest=station;nearestFront=front;}
        }
        if(nearest!=null&&nearestFront!=null){
            String stratKey="screen.blacklight.swarm.reserve.strategy_"+TheaterStrategyPlanner.normalizePriority(nearestFront.strategy).toLowerCase(Locale.ROOT);
            String supKey="screen.blacklight.swarm.reserve.supply_"+TheaterStrategyPlanner.normalizeSupply(nearestFront.supplyState).toLowerCase(Locale.ROOT);
            viewer.sendSystemMessage(Component.translatable("crisis.blacklight.theater_posture",
                    nearest.watch?"BW":"ARMY",nearest.box.toShortString(),
                    Component.translatable(stratKey),Component.translatable(supKey),strained));
        }
        var harborLevel=level.dimension()==CityTravel.CITY?level:level.getServer().getLevel(CityTravel.CITY);
        String cvn="?",ddg="?";
        if(harborLevel!=null&&CitySystem.futian(harborLevel)){
            var cond=HarborCondition.get(harborLevel);
            cvn=formatShipHull(harborLevel,cond,0);
            ddg=formatShipHull(harborLevel,cond,1);
        }
        viewer.sendSystemMessage(Component.translatable("crisis.blacklight.engineering_harbor",
                builtTotal,activeWorks,cvn,ddg));
        var reg=d.theaters.get(false);var bw=d.theaters.get(true);
        if(reg!=null||bw!=null){
            var gates=TheaterEscalationSystem.assessChokepoints(d);
            int regLiv=reg==null?0:reg.living(),regMax=reg==null?0:reg.totalAuthorized(),regTier=reg==null?0:reg.escalationTier;
            int bwLiv=bw==null?0:bw.living(),bwMax=bw==null?0:bw.totalAuthorized(),bwTier=bw==null?0:bw.escalationTier;
            viewer.sendSystemMessage(Component.translatable("crisis.blacklight.oob_escalation",
                    regTier,regLiv,regMax,bwTier,bwLiv,bwMax,gates.totalOpen(),gates.totalGates(),(int)Math.round(gates.inflowRate()*100)));
        }
    }
    private static String formatShipHull(ServerLevel harborLevel,HarborCondition cond,int ship){
        if(cond.surveyedAt(ship)<0)return "?";
        if(HarborCondition.unavailable(harborLevel,ship==1))return "0/4";
        int ok=0,seen=0;
        for(int s=0;s<4;s++){
            int st=cond.sectionState(ship,s);
            if(st>0)seen++;
            if(st==1)ok++;
        }
        return seen==0?"?":ok+"/"+seen;
    }
    static void release(MilitaryCampaignData data,DistrictCampaign.Post p){
        data.civil.retire(p.id);
        var army=data.theaters.get(p.watch);if(army==null)return;
        var f=army.fronts.get(p.id);if(f!=null){army.standDown(f);if(f.vehicle!=null)f.released=true;else army.fronts.remove(p.id);}
    }
    public static int handleFieldOfficerAction(ServerPlayer signer, String action, int targetId, BlockPos ground) {
        if (signer == null || action == null) return 0;
        var level = signer.serverLevel();
        var office = CommandAccess.current(signer);
        if (office == null) {
            signer.displayClientMessage(Component.translatable("desk.blacklight.officer_required"), true);
            return 0;
        }
        BlockPos targetPos = (ground != null && !ground.equals(BlockPos.ZERO) && level.hasChunkAt(ground)
                && ground.closerToCenterThan(signer.position(), 96)) ? ground.immutable() : signer.blockPosition();
        var targetEntity = targetId >= 0 && level.getEntity(targetId) instanceof net.minecraft.world.entity.LivingEntity living
                && living.isAlive() && living.distanceToSqr(signer) <= 96.0 * 96.0
                && level.hasChunkAt(living.blockPosition()) ? living : null;
        if (targetEntity != null) targetPos = targetEntity.blockPosition();
        return switch (action) {
            case "officer_gunship" -> requestFieldGunship(signer, office, targetPos, targetEntity);
            case "officer_strike" -> requestFieldStrikeOrMark(signer, office, targetPos, targetEntity, true);
            case "officer_mark" -> requestFieldStrikeOrMark(signer, office, targetPos, targetEntity, false);
            case "officer_divert" -> requestFieldDivert(signer, office, targetPos);
            default -> 0;
        };
    }

    private static int requestFieldGunship(ServerPlayer signer, CommandAccess.Office office,
                                           BlockPos targetPos, net.minecraft.world.entity.LivingEntity targetEntity) {
        var l = signer.serverLevel();
        if (office.grade().ordinal() < Grade.BATTALION.ordinal()) {
            signer.displayClientMessage(Component.translatable("message.blacklight.officer.rank_needed"), true);
            return 0;
        }
        if (!office.watch()) {
            signer.displayClientMessage(Component.translatable("street.blacklight.gunship_blackwatch_only"), true);
            return 0;
        }
        var observed = targetEntity != null && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(targetEntity)
                ? targetEntity
                : l.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(targetPos).inflate(24),
                        e -> e.isAlive() && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(e))
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(targetPos.getCenter()))).orElse(null);
        if (com.codex.blacklight.military.aircraft.HelicopterSupport.requestAt(l, signer,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(targetPos), observed)) {
            var d = MilitaryCampaignData.get(l);
            var craftId = com.codex.blacklight.military.aircraft.HelicopterSupport.lastCraft(signer);
            d.posts().filter(office::commands).filter(p -> p.watch && !d.occupied(p.box) && p.retreat == 0).findFirst().ifPresent(post -> {
                post.lastAirSigner = signer.getUUID();
                post.lastAirframe = craftId;
                post.airOrderAt = l.getGameTime();
                post.automaticAir = false;
                d.setDirty();
            });
            String serial = craftId == null ? "BW-HELI" : craftId.toString().substring(0, 8);
            signer.displayClientMessage(Component.translatable("street.blacklight.gunship_issued", targetPos.toShortString(), serial), true);
            return 1;
        }
        signer.displayClientMessage(Component.translatable("street.blacklight.gunship_wait"), true);
        return 0;
    }

    private static int requestFieldStrikeOrMark(ServerPlayer signer, CommandAccess.Office office,
                                                BlockPos targetPos, net.minecraft.world.entity.LivingEntity targetEntity, boolean allowBomber) {
        var l = signer.serverLevel();
        var d = MilitaryCampaignData.get(l);
        if (allowBomber && office.grade().ordinal() >= Grade.BATTALION.ordinal()) {
            for (var base : d.posts().filter(office::commands)
                    .filter(p -> (p.service.equals("navy") || p.service.equals("air")) && !d.occupied(p.box) && p.retreat == 0).toList()) {
                for (var craft : localWing(l, d, base)) {
                    if (!craft.fighter() && craft.issue(l, targetPos)) {
                        base.lastAirSigner = signer.getUUID();
                        base.lastAirframe = craft.getUUID();
                        base.airOrderAt = l.getGameTime();
                        base.automaticAir = false;
                        d.setDirty();
                        signer.displayClientMessage(Component.translatable("street.blacklight.air_issued",
                                base.box.toShortString(), craft.getUUID().toString().substring(0, 8)), true);
                        return 1;
                    }
                }
            }
        }
        // Publish target into the shared 15-second ReconFireNet so nearby armor, gunships, and infantry converge fire.
        var markTarget = targetEntity != null && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(targetEntity)
                ? targetEntity
                : l.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(targetPos).inflate(18),
                        e -> e.isAlive() && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(e))
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(targetPos.getCenter()))).orElse(null);
        if (markTarget != null) {
            com.codex.blacklight.military.ReconFireNet.publish(l, markTarget, office.watch(), signer.getUUID(), 95);
        }
        int alerted = 0;
        for (var soldier : l.getEntitiesOfClass(MilitarySoldier.class, new AABB(signer.blockPosition()).inflate(48),
                s -> s.isAlive() && s.tacticsAvailable() && !s.isTrafficCrew() && (s.faction() == com.codex.blacklight.military.MilitaryFaction.BLACKWATCH) == office.watch())) {
            if (markTarget != null && soldier.validTarget(markTarget)) {
                soldier.setTarget(markTarget);
                alerted++;
            }
        }
        signer.displayClientMessage(Component.translatable(alerted > 0 ? "message.blacklight.officer.fire_marked" : "street.blacklight.air_wait",
                targetPos.toShortString(), alerted), true);
        return alerted > 0 ? 1 : 0;
    }

    /** Stealth officer ruse ("调虎离山"): redeploy nearby controlled checkpoint guards away from the sector. */
    private static int requestFieldDivert(ServerPlayer signer, CommandAccess.Office office, BlockPos aimPos) {
        var l = signer.serverLevel();
        var d = MilitaryCampaignData.get(l);
        var post = d.posts().filter(p -> office.commands(p) && !d.occupied(p.box) && p.box.distSqr(signer.blockPosition()) <= 48 * 48)
                .min(Comparator.comparingDouble(p -> p.box.distSqr(signer.blockPosition()))).orElse(null);
        if (post == null) {
            signer.displayClientMessage(Component.translatable("message.blacklight.officer.divert_none"), true);
            return 0;
        }
        BlockPos dest = aimPos.distSqr(post.box) >= 16 * 16 ? aimPos
                : post.box.offset((int) Math.round(signer.getLookAngle().x * 36), 0, (int) Math.round(signer.getLookAngle().z * 36));
        if (!l.hasChunkAt(dest) || !l.getWorldBorder().isWithinBounds(dest)) {
            signer.displayClientMessage(Component.translatable("message.blacklight.officer.divert_none"), true);
            return 0;
        }
        int moved = 0;
        for (var id : post.guards) {
            if (post.lost.contains(id)) continue;
            if (l.getEntity(id) instanceof MilitarySoldier s && s.tacticsAvailable() && s.getTarget() == null) {
                s.marchForDistrict(dest, 2);
                moved++;
            }
        }
        signer.displayClientMessage(Component.translatable(moved > 0 ? "message.blacklight.officer.diverted" : "message.blacklight.officer.divert_none",
                moved, dest.toShortString()), true);
        return moved;
    }

    static MilitarySoldier senior(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post p){
        var a=d.theaters.get(p.watch);var f=a==null?null:a.fronts.get(p.id);if(f==null)return null;
        for(int i=Grade.CORPS.ordinal();i>=Grade.COMPANY.ordinal();i--){
            if(!a.covers(Grade.values()[i],f.leaf,f.leaf))continue;var id=a.officers.get(a.appointment(f.leaf,Grade.values()[i]));
            if(id!=null&&l.getEntity(id) instanceof MilitarySoldier s&&s.tacticsAvailable()&&!MilitaryHomeSystem.ordered(s)
                    &&s.distanceToSqr(p.box.getCenter())<=128*128)return s;
        }return null;
    }
}
