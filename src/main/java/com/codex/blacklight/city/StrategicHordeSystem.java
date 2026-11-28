package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightMutant;
import com.codex.blacklight.entity.HiveVariant;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.ColonyNutrients;
import com.codex.blacklight.infection.ColonySupply;
import com.codex.blacklight.infection.OutbreakRules;
import com.codex.blacklight.infection.OutbreakConfig;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload.Horde;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.EvolutionMilestones;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import java.util.List;
import com.codex.blacklight.network.CityFrontView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = "blacklight")
public final class StrategicHordeSystem {
    private static final String OWNER = "BlacklightStrategicOwner", MISSION = "BlacklightStrategicMission";
    private StrategicHordeSystem() {}

    static int startScenario(ServerPlayer player) {
        var level = player.serverLevel();
        if (!player.isCreative() || !CommandAccess.commandEnabled(level) || !OutbreakConfig.ENABLED.get()
                || level.getDifficulty() == Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || CityTravel.isCity(level.dimension()) && (!CityConfig.SPAWNS.get() || !CityData.get(level).population)) {
            player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.horde_scenario_requirements"));
            return 0;
        }
        var data = MilitaryCampaignData.get(level);
        var owner = player.getUUID();
        var old = data.hordes.get(owner);
        if (data.strategicScenarioUsed || old != null && (old.living() != 0 || old.losses > 0 || old.operation != null)) {
            player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.horde_scenario_used"));
            return 0;
        }
        data.strategicScenarioUsed = true;
        var horde = data.hordes.computeIfAbsent(owner, id -> new StrategicHorde());
        horde.ready = StrategicHorde.CAPACITY;
        horde.brood.born(horde.ready);
        data.setDirty();
        if(!CrisisDistrict.lab(level.dimension()))OutbreakData.get(level.getServer()).start(level.getServer().overworld().getGameTime());
        var state = player.getData(ModAttachments.PLAYER_STATE);
        if (!state.isInfected()) state.infect();
        state.setPrototypeMode(true);
        player.setData(ModAttachments.PLAYER_STATE, state);
        player.setData(ModAttachments.EVOLUTION_MILESTONES,
                player.getData(ModAttachments.EVOLUTION_MILESTONES).grant(EvolutionMilestones.INFINITE));
        player.syncData(ModAttachments.PLAYER_STATE);
        player.syncData(ModAttachments.EVOLUTION_MILESTONES);
        player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.horde_scenario_started"));
        return horde.ready;
    }

    static boolean committed(MilitaryCampaignData data, UUID mission) {
        return mission!=null&&data.hordes.values().stream().anyMatch(h -> h.ordered(mission)!=null);
    }
    /** Honestly withdraw 1 ready common infected from the player's own strategic reserve for a delegated garrison. */
    public static boolean drawDelegatedGuard(ServerLevel level, UUID owner) {
        if (level == null || owner == null) return false;
        var data = MilitaryCampaignData.get(level);
        var horde = data.hordes.get(owner);
        if (horde == null) return false;
        horde.collect();
        int specialists = 0;
        for (int c : horde.brood.ready) specialists += c;
        if (horde.ready <= specialists || horde.ready <= 0) return false;
        horde.ready--;
        data.setDirty();
        return true;
    }
    public static void refundDelegatedGuard(ServerLevel level, UUID owner) {
        if (level == null || owner == null) return;
        var data = MilitaryCampaignData.get(level);
        var horde = data.hordes.get(owner);
        if (horde == null) return;
        if (horde.living() < StrategicHorde.CAPACITY) {
            horde.ready++;
            data.setDirty();
        }
    }
    static DistrictTerritory territory(MilitaryCampaignData data,UUID post){
        var p=DistrictOperations.post(data,post);
        if(p!=null)return data.territories.get(DistrictTerritory.cell(p.box));
        if(post!=null)for(var t:data.territories.values())if(post.equals(t.post))return t;
        return null;
    }
    static StrategicHorde garrison(MilitaryCampaignData data,DistrictTerritory t){
        if(t==null||t.victor==null)return null;
        var army=data.hordes.get(t.victor);
        var wing=army==null?null:army.ordered(t.post);
        return wing!=null&&wing.stationed?wing:null;
    }
    static int station(ServerPlayer owner,UUID id,int amount){
        var level=owner.serverLevel();var data=MilitaryCampaignData.get(level);
        if(!productionEnabled(level)||id==null)return 0;
        var army=data.hordes.get(owner.getUUID());if(army==null)return 0;
        var wing=army.ordered(id);
        var t=territory(data,id);
        if(t==null||!t.occupied){
            if(wing==null||DistrictOperations.post(data,id)==null)return 0;
            wing.keep=Math.min(amount,wing.marching+wing.field.size());data.setDirty();return wing.keep;
        }
        if(t.victor!=null&&!t.victor.equals(owner.getUUID()) || t.victor==null&&!t.anchor.closerToCenterThan(owner.position(),16))return 0;
        wing=army.ordered(t.post);
        if(wing!=null&&!wing.stationed)return 0;
        amount=Math.min(amount,t.captureStrength);
        if(amount<=0)return 0;
        if(wing==null){
            wing=army.send(t.post,amount,0);if(wing==null)return 0;
            wing.departure=t.anchor;
        }else{
            int add=Math.min(army.ready,Math.max(0,amount-wing.marching-wing.field.size()));
            HordeBrood.move(army.brood.ready,wing.brood.march,army.ready,add);
            army.ready-=add;wing.marching+=add;
        }
        t.victor=owner.getUUID();
        wing.keepAtPost(Math.min(amount,wing.marching+wing.field.size()));army.collect();
        data.report(CityFrontView.Event.GARRISON_SET,t.anchor,t.anchor,wing.held(),level.getGameTime());
        return wing.held();
    }
    private static void won(ServerLevel level,MilitaryCampaignData data,DistrictCampaign.Post p,StrategicHorde root,StrategicHorde wing,UUID owner,int defenders){
        int totalStrength=wing.marching+wing.field.size();
        DistrictTerritory.capture(level,data,p,totalStrength,defenders);
        var t=territory(data,p.id);t.victor=owner;
        if("consolidate".equals(wing.mandate)){
            int autoKeep=Math.max(8,totalStrength*15/100);
            int garrison=Math.min(totalStrength,Math.max(wing.keep,autoKeep));
            wing.settleBattleForNextOrder();
            var next=data.posts().filter(cand->!cand.id.equals(p.id)&&!data.occupied(cand.box)
                            &&cand.living(cand.guards)>0&&cand.retreat==0&&!committed(data,cand.id))
                    .min(Comparator.comparingDouble(cand->cand.box.distSqr(p.box))).orElse(null);
            int travelTicks=next==null?0:Math.clamp((int)Math.sqrt(p.box.distSqr(next.box)),160,800);
            var advance=root.splitConsolidateAdvance(wing,next==null?null:next.id,p.box,next==null?null:next.box,garrison,travelTicks);
            data.report(CityFrontView.Event.GARRISON_SET,p.box,p.box,wing.held(),level.getGameTime());
            if(advance!=null){
                rebindTransferredField(level,data,owner,p.id,advance);
                data.report(CityFrontView.Event.SWARM_MUSTER,p.box,next.box,advance.marching+advance.field.size(),level.getGameTime());
            }
            return;
        }
        if(wing.keep>0){
            wing.settleBattleForNextOrder();
            wing.keepAtPost(Math.min(wing.keep,totalStrength));
            data.report(CityFrontView.Event.GARRISON_SET,p.box,p.box,wing.held(),level.getGameTime());
        }else if("overwhelm".equals(wing.mandate)&&totalStrength>=16){
            // Overwhelm strategic A-move: settle the completed battle first, then chain to the nearest uncaptured enemy post.
            var next=data.posts().filter(cand->!cand.id.equals(p.id)&&!data.occupied(cand.box)
                            &&cand.living(cand.guards)>0&&cand.retreat==0&&!committed(data,cand.id))
                    .min(Comparator.comparingDouble(cand->cand.box.distSqr(p.box))).orElse(null);
            if(next!=null){
                wing.settleBattleForNextOrder();
                wing.operation=next.id;wing.departure=p.box;wing.orderedAt=next.box;
                wing.travel=Math.clamp((int)Math.sqrt(p.box.distSqr(next.box)),160,800);
                wing.travelAtDeparture=wing.travel;
                data.report(CityFrontView.Event.SWARM_MUSTER,p.box,next.box,wing.marching+wing.field.size(),level.getGameTime());
            }else wing.withdraw();
        }else wing.withdraw();
    }

    private static boolean productionEnabled(ServerLevel level) {
        return SwarmCampaignSystem.battleEnabled(level) && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                && (!CityTravel.isCity(level.dimension()) || CityConfig.SPAWNS.get() && CityData.get(level).population);
    }

    static int order(ServerPlayer player, Action action, UUID target) {
        var level = player.serverLevel();
        var data = MilitaryCampaignData.get(level);
        var owner = player.getUUID();
        var h = data.hordes.get(owner);
        if(h!=null)h.collect();
        if(action==Action.HORDE_ELITES)return h==null?0:SiegeBattle.embark(player,h.ordered(target));
        if(action==Action.HORDE_DOCTRINE_OVERWHELM||action==Action.HORDE_DOCTRINE_STARVE||action==Action.HORDE_DOCTRINE_CONSOLIDATE){
            if(h==null)return 0;
            String doc=action==Action.HORDE_DOCTRINE_OVERWHELM?"overwhelm":action==Action.HORDE_DOCTRINE_STARVE?"starve":"consolidate";
            int updated=applyDoctrine(h,target,doc);
            if(updated>0)data.setDirty();
            return updated;
        }
        if(action==Action.STATION_ONE||action==Action.STATION_SQUAD||action==Action.STATION_COMPANY)
            return station(player,target,action==Action.STATION_ONE?1:action==Action.STATION_SQUAD?8:32);
        if (action == Action.HORDE_UNLINK || action == Action.HORDE_RECALL) {
            if (h == null) return 0;
            if (action == Action.HORDE_UNLINK) {
                if (h.hatch == null) return 0;
                h.hatch = null;
            } else {
                var chosen=h.ordered(target);if(chosen==null)return 0;
                chosen.withdraw();h.collect();
            }
            data.setDirty();
            return 1;
        }
        if (!productionEnabled(level)) return 0;
        if (action == Action.HORDE_LINK) {
            var mouth = ColonyNutrients.nearby(level, player.position(), 12).stream()
                    .min(Comparator.comparingDouble(m -> player.distanceToSqr(m.pos().getCenter()))).orElse(null);
            if (mouth == null || WorldOutbreakSystem.sanctuary(level, mouth.pos())) return 0;
            h = data.hordes.computeIfAbsent(owner, id -> new StrategicHorde());
            h.hatch = mouth.pos();
            provision(h, mouth);
            data.setDirty();
            return 1;
        }
        if (h == null || h.ready == 0) return 0;
        // Capture preferred idle doctrine BEFORE h.send(...) because in-place root dispatch resets h.mandate to "march".
        String preferredDoc=("overwhelm".equals(h.mandate)||"starve".equals(h.mandate)||"consolidate".equals(h.mandate))?h.mandate:"march";
        StrategicHorde wing;
        if (action == Action.HORDE_RALLY || action==Action.HORDE_GUARD) {
            var at = action==Action.HORDE_GUARD?h.hatch:player.blockPosition();
            if(at==null || action==Action.HORDE_GUARD && (h.wings().stream().anyMatch(w->at.equals(w.rally))
                    || level.hasChunkAt(at)&&ColonyNutrients.resolve(level,at)==null))return 0;
            if (WorldOutbreakSystem.sanctuary(level, at)) return 0;
            wing=h.send(UUID.randomUUID(),action==Action.HORDE_GUARD?StrategicHorde.VANGUARD:StrategicHorde.CAPACITY,20);
            if(wing!=null)wing.rally=at.immutable();
        } else {
            var op = data.operations.get(target);
            var post = DistrictOperations.post(data,target);
            BlockPos dest;
            if (post != null && DistrictOperations.knowsPost(player,data,post)&&!data.occupied(post.box) && post.living(post.guards)>0 && post.retreat==0 && !committed(data,target)) dest=post.box;
            else if (op!=null && DistrictOperations.knowsOperation(player,data,op)&&SwarmCampaignSystem.available(data,op) && SwarmCampaignSystem.sourceStillExists(level,data,op)) dest=op.target;
            else return 0;
            int ticks = Math.clamp((int)Math.sqrt(player.distanceToSqr(dest.getCenter())), 200, 1200);
            int limit=action==Action.HORDE_VANGUARD?StrategicHorde.VANGUARD:action==Action.HORDE_HALF?Math.ceilDiv(h.ready,2):h.ready;
            wing=h.send(target,limit,ticks);
        }
        if(wing==null)return 0;
        wing.orderedAt=destination(data,wing);wing.mandate=action==Action.HORDE_GUARD?"guard":action==Action.HORDE_RALLY?"rally":preferredDoc;
        wing.departure=player.blockPosition();
        data.setDirty();
        return wing.marching;
    }

    /** Reroute an existing owned marching wing to a new valid destination without touching ready reserve or spawning a new wing. */
    static int reroute(ServerPlayer player, UUID sourceOp, UUID newTarget) {
        if (player == null || sourceOp == null || newTarget == null || sourceOp.equals(newTarget)) return 0;
        var level = player.serverLevel();
        if (!productionEnabled(level)) return 0;
        var data = MilitaryCampaignData.get(level);
        var h = data.hordes.get(player.getUUID());
        if (h == null) return 0;
        h.collect();
        var wing = h.ordered(sourceOp);
        if (wing == null || wing.stationed || wing.rally != null || (wing.marching <= 0 && wing.field.isEmpty())) return 0;
        var op = data.operations.get(newTarget);
        var post = DistrictOperations.post(data, newTarget);
        BlockPos dest;
        if (post != null && DistrictOperations.knowsPost(player, data, post) && !data.occupied(post.box)
                && post.living(post.guards) > 0 && post.retreat == 0 && !committed(data, newTarget)) {
            dest = post.box;
        } else if (op != null && DistrictOperations.knowsOperation(player, data, op)
                && SwarmCampaignSystem.available(data, op) && SwarmCampaignSystem.sourceStillExists(level, data, op)) {
            dest = op.target;
        } else {
            return 0;
        }
        var oldDest = destination(data, wing);
        BlockPos from = wing.departure != null ? wing.departure : player.blockPosition();
        if (oldDest != null) {
            double progress = wing.travelAtDeparture == 0 ? 1.0 : 1.0 - wing.travel / (double) wing.travelAtDeparture;
            from = BlockPos.containing(from.getCenter().lerp(oldDest.getCenter(), Math.clamp(progress, 0.0, 1.0)));
        }
        wing.settleBattleForNextOrder();
        wing.operation = newTarget;
        wing.departure = from;
        wing.orderedAt = dest;
        wing.travel = Math.clamp((int) Math.sqrt(from.distSqr(dest)), 120, 1200);
        wing.travelAtDeparture = wing.travel;
        data.setDirty();
        return wing.marching + wing.field.size();
    }

    /** Strictly distinguish single-wing (target!=null found), stale/invalid target (target!=null missing -> 0), and explicit all-army (target==null). */
    static int applyDoctrine(StrategicHorde root, UUID target, String doc) {
        if (root == null || doc == null || doc.isBlank()) return 0;
        if (target != null) {
            var specific = root.ordered(target);
            if (specific == null) return 0;
            if (specific.stationed || specific.rally != null) return 0;
            specific.mandate = doc;
            return 1;
        }
        int updated = 0;
        if (!root.stationed && root.rally == null) {
            root.mandate = doc;
            updated++;
        }
        for (var w : root.wings()) {
            if (w != root && w.operation != null && !w.stationed && w.rally == null) {
                w.mandate = doc;
                updated++;
            }
        }
        return updated;
    }

    static BlockPos destination(MilitaryCampaignData data,StrategicHorde h){
        if(h.rally!=null)return h.rally;
        var post=DistrictOperations.post(data,h.operation);if(post!=null)return post.box;
        if(h.stationed){var t=territory(data,h.operation);if(t!=null)return t.anchor;}
        var op=data.operations.get(h.operation);return op==null?null:op.target;
    }
    static List<CityFrontView.Force> fronts(MilitaryCampaignData data,UUID owner){
        var army=data.hordes.get(owner);if(army==null)return List.of();
        var result=new ArrayList<CityFrontView.Force>();
        for(var wing:army.wings())if(wing.operation!=null){
            var dest=destination(data,wing);if(dest==null)continue;
            var from=wing.departure==null?dest:wing.departure;
            double progress=wing.travelAtDeparture==0?1:1-wing.travel/(double)wing.travelAtDeparture;
            var at=BlockPos.containing(from.getCenter().lerp(dest.getCenter(),progress));
            result.add(new CityFrontView.Force(wing.operation,from,at,dest,wing.marching+wing.field.size(),wing.rally!=null||wing.stationed,wing.mandate));
        }
        return result;
    }

    static Horde snapshot(MilitaryCampaignData data, UUID owner) {
        var h = data.hordes.get(owner);
        if (h == null) return new Horde(0, 0, 0, 0, 0, null, null, null,
                MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get(), -1, 0, "march");
        var wings=h.wings();var lead=wings.stream().filter(w->w.operation!=null).findFirst().orElse(h);
        var broodReady=new java.util.ArrayList<Integer>(HordeBrood.COUNT);
        for(int i=0;i<HordeBrood.COUNT;i++)broodReady.add(Math.max(0,h.brood.ready[i]));
        return new Horde(h.ready, wings.stream().mapToInt(w->w.marching).sum(), h.wounded, wings.stream().mapToInt(w->w.field.size()).sum(), h.losses, h.hatch, lead.operation,
                destination(data,lead), MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get(),
                h.lastRetreat, h.lastBattleLoss, lead.mandate, broodReady);
    }

    private static boolean provision(StrategicHorde h, ColonyNutrients.Mouth mouth) {
        int count = h.provision(mouth.stock(), ColonySupply.broodCost(OutbreakRules.Tier.FRESH));
        if (count > 0) mouth.changed().run();
        return count > 0;
    }

    static void step(ServerLevel level, MilitaryCampaignData data) {
        long now = level.getGameTime();
        if(now%200==0&&CrisisDistrict.sandboxEcology(level)&&com.codex.blacklight.infection.BuildingInfectionConfig.SPAWNS.get()&&productionEnabled(level))wildOrders(level,data);
        for (var entry : data.hordes.entrySet()) {
          var army=entry.getValue();
          army.collect();
          for(var h:army.wings()){
            if (h.lastStep == now || h.hatch == null && h.operation == null && h.field.isEmpty() && h.elites.isEmpty()) continue;
            h.lastStep = now;
             if (h.hatch != null && !h.wild && now % 100 == 0 && productionEnabled(level)
                    && level.isPositionEntityTicking(h.hatch) && level.hasChunkAt(h.hatch)) {
                var mouth = ColonyNutrients.resolve(level, h.hatch);
                if (mouth == null) { h.hatch = null; data.setDirty(); }
                else if (provision(h, mouth)) data.setDirty();
            }
            var op = data.operations.get(h.operation);
            var post = DistrictOperations.post(data,h.operation);
            var theater=post==null?null:data.theaters.get(post.watch);
            var front=theater==null?null:theater.fronts.get(post.id);
            boolean reserveHere=front!=null&&front.committed()>0;
            if(h.operation!=null&&post!=null&&!reserveHere&&!data.occupied(post.box)&&post.living(post.guards)==0 && h.travel==0
                    &&DistrictOperations.sector(data,post.box).stream().allMatch(p->p.living(p.guards)==0)
                    && (h.marching>0||!h.field.isEmpty()) && SwarmCampaignSystem.battleEnabled(level)){
                won(level,data,post,army,h,entry.getKey(),0);
                data.setDirty();
                continue;
            }
            var territory=h.stationed?territory(data,h.operation):null;
            if (h.operation != null && (!SwarmCampaignSystem.battleEnabled(level) || (h.stationed?
                    territory==null||!territory.occupied||!entry.getKey().equals(territory.victor) : h.rally == null
                    && (post!=null ? data.occupied(post.box)||post.retreat>0 || post.living(post.guards)==0&&!reserveHere
                    : op == null || op.phase != MilitaryCampaignData.Phase.ADVANCE || op.objectiveKilled
                    || op.formation.soldiers(op) + op.formation.reserves.size() == 0
                    || !SwarmCampaignSystem.sourceStillExists(level, data, op))))) {
                h.withdraw();
                data.setDirty();
            }
            var at = destination(data,h);
            boolean observed = at != null && SwarmFieldBattle.observed(level, at);
            if(h.operation==null&&!h.elites.isEmpty())SiegeBattle.land(level,data,h,entry.getKey(),h.eliteHome);
            if (!h.field.isEmpty() && (!observed || h.pendingFieldReturns)) regroup(level, data, h, observed);
            if (h.operation == null) continue;
            if (h.travel > 0) {
                h.travel = Math.max(0, h.travel - 20);
                data.setDirty();
            } else {
                if ("starve".equals(h.mandate) && post != null && !h.stationed) {
                    if (DistrictOperations.applyStarveDrain(level, data, post, 1, 2) > 0) {
                        data.setDirty();
                    }
                }
                if (!h.stationed && h.rally == null && !observed && h.marching > 0 && (post==null ? SwarmCampaignSystem.offscreen(level, op)
                     : (SwarmCampaignSystem.districtUnloaded(level,post.box)||level.dimension()==CrisisDistrict.SANDBOX&&h.field.isEmpty()&&!level.isPositionEntityTicking(post.box)) && DistrictOperations.sector(data,post.box).stream()
                            .flatMap(p->p.guards.stream()).noneMatch(id->level.getEntity(id)!=null))) {
                int defenders = post!=null ? DistrictOperations.sector(data,post.box).stream().mapToInt(p->p.living(p.guards)).sum()
                        : op.formation.soldiers(op) + op.formation.reserves.size();
                if (post==null?h.skirmish(defenders):SiegeBattle.far(level,data,post,h,defenders)) {
                    if(post!=null)won(level,data,post,army,h,entry.getKey(),defenders);
                    else {
                        op.phase = MilitaryCampaignData.Phase.RETURN;
                        op.result = "STRATEGIC_HORDE_REPELLED";
                        op.swarmEngaged = true;
                        op.absent = 0;
                        h.withdraw();
                    }
                }
                data.setDirty();
                }
            }
            if (h.operation != null && h.marching == 0 && h.field.isEmpty()) { h.withdraw(); data.setDirty(); }
          }
          army.collect();
        }
    }
    /** Wild wings pay at an established, fed building and march only on a garrison actually sighted by infected. */
    private static void wildOrders(ServerLevel l,MilitaryCampaignData data){
        var buildings=com.codex.blacklight.infection.BuildingInfectionData.get(l);
        for(var c:buildings.colonies){
            if(c.dead||!c.autonomous||!c.sustained||c.stage<1||!l.isPositionEntityTicking(c.origin)||!l.getBlockState(c.origin).is(com.codex.blacklight.registry.ModBlocks.BUILDING_CORE.get()))continue;
            UUID owner=UUID.nameUUIDFromBytes(("colony/"+l.dimension().location()+"/"+c.origin.asLong()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            int price=ColonySupply.broodCost(OutbreakRules.Tier.FRESH);
            int count=Math.min(c.stage*4,(c.supply.reserve()-com.codex.blacklight.infection.BuildingOccupation.growthReserve(l,c))/price);
            var h=data.hordes.get(owner);if(count>0&&(h==null||h.living()<4096)){
                if(h==null){h=new StrategicHorde();h.wild=true;data.hordes.put(owner,h);}count=Math.min(count,4096-h.living());
                if(c.supply.pay(count*price)){h.ready+=count;h.brood.born(count);buildings.setDirty();data.setDirty();}
            }
            if(h==null||h.ready<16)continue;
            var eyes=l.getEntitiesOfClass(Mob.class,new AABB(c.origin).inflate(64),m->m.isAlive()&&BlacklightInfectionSystem.isInfected(m)&&!member(m)&&!com.codex.blacklight.swarm.SwarmController.bound(m));
            var post=data.crisisPosts.values().stream().filter(p->p.living(p.guards)>0&&!data.occupied(p.box)&&!committed(data,p.id)&&p.box.distSqr(c.origin)<=112*112
                    &&eyes.stream().anyMatch(m->UrbanSurvey.sees(m,p.box))).min(Comparator.comparingDouble(p->p.box.distSqr(c.origin))).orElse(null);
            if(post!=null){var wing=h.send(post.id,Math.min(512,h.ready),200);if(wing!=null){
                wing.departure=c.origin;wing.orderedAt=post.box;wing.keep=8;data.setDirty();
            }}
        }
    }

    private static void regroup(ServerLevel level, MilitaryCampaignData data, StrategicHorde h, boolean observed) {
        boolean pending = false;
        var retain=h.stationed?h.field.stream().limit(h.keep).collect(java.util.stream.Collectors.toSet()):null;
        int returned=0;
        for (UUID id : new ArrayList<>(h.field)) {
            if(returned>=StrategicHorde.BATCH){pending=true;break;}
            if (!(level.getEntity(id) instanceof Mob unit) || !unit.isAlive()||orderOf(unit)==null) {
                pending = true;
                continue;
            }
            boolean surplus=retain!=null&&!retain.contains(id);
            if (observed && onMission(unit, h)&&!surplus) continue;
            if ((unit instanceof BlacklightCommonInfected common?!common.combatAvailable():
                    com.codex.blacklight.combat.ConsumeControl.ownsMotion(unit)||com.codex.blacklight.combat.ImpactControl.stunned(unit))
                    || unit.isPassenger() || unit.isVehicle() || unit.isLeashed()) {
                pending = true;
                continue;
            }
            if(!BattlefieldBudget.takeReturn(level.getServer())){pending=true;break;}
            if ((onMission(unit, h) || (h.operation != null && !h.stationed)) && !surplus && unit.getHealth() >= unit.getMaxHealth()) h.cancelDeployment(id);
            else h.returnField(id, unit.getHealth() < unit.getMaxHealth());
            unit.remove(Entity.RemovalReason.DISCARDED);
            returned++;
            data.setDirty();
        }
        h.pendingFieldReturns = pending;
    }

    static boolean onMission(Mob mob, StrategicHorde h) {
        var order=orderOf(mob);
        return order!=null&&order.army==h&&order.mission.equals(h.operation);
    }

    private static void rebindTransferredField(ServerLevel level, MilitaryCampaignData data, UUID owner, UUID oldMission, StrategicHorde advance) {
        if (advance == null || advance.field.isEmpty()) return;
        // Keep mission == oldMission (!= advance.operation) so regroup absorbs healthy entities directly into advance.marching.
        var order = new FieldOrder(owner, oldMission, advance, data);
        for (var id : advance.field) {
            var entity = level.getEntity(id);
            if (entity instanceof BlacklightCommonInfected common) common.bindStrategicOrder(order);
            else if (entity instanceof HiveVariant variant) variant.bindStrategicOrder(order);
            else if (entity instanceof BlacklightMutant mutant) mutant.bindStrategicOrder(order);
        }
    }

    private static FieldOrder orderOf(Entity unit){
        if(unit instanceof BlacklightCommonInfected common)return common.strategicOrder();
        if(unit instanceof HiveVariant variant)return variant.strategicOrder();
        return unit instanceof BlacklightMutant mutant?mutant.strategicOrder():null;
    }
    public static boolean member(Entity unit) {
        return orderOf(unit)!=null;
    }
    public static boolean belongsTo(Entity unit,UUID owner){var order=orderOf(unit);return order!=null&&order.owner.equals(owner);}
    public static boolean allowedTarget(Mob unit,LivingEntity target){var order=orderOf(unit);return order==null||order.permits(unit,target);}
    private static boolean receives(ServerLevel l,Mob member,ChoirMind chief){
        if(chief.distanceToSqr(member)<=24*24&&member.hasLineOfSight(chief))return true;
        if(chief.distanceToSqr(member)>48*48)return false;
        var order=orderOf(member);
        for(var relay:l.getEntitiesOfClass(com.codex.blacklight.entity.RelayHost.class,member.getBoundingBox().inflate(24),r->r.isAlive()&&r.signal.atPost()&&r.distanceToSqr(member)<=24*24&&r.distanceToSqr(chief)<=24*24)){
            if(order!=null&&order.owner.equals(com.codex.blacklight.swarm.SwarmRoster.get(l).owner(relay.getUUID()))&&relay.hasLineOfSight(chief)&&member.hasLineOfSight(relay))return true;
        }return false;
    }
    public static UUID fieldLeader(Mob unit){
        var order=orderOf(unit);
        if(order==null||!order.mission.equals(order.army.operation)||!(unit.level() instanceof ServerLevel level))return null;
        if(unit instanceof ChoirMind mind&&mind.arbiter())return order.owner;
        var army=order.army;var saved=army.squads.get(unit.getUUID());
        if(saved!=null&&army.brood.field.containsKey(saved)){
            if(level.getEntity(saved) instanceof ChoirMind chief&&chief.isAlive()&&receives(level,unit,chief))return saved;
            return null;
        }
        UUID best=null;int load=24;
        for(var entry:army.brood.field.entrySet()){
            if(entry.getValue()!=HordeBrood.Kind.ARBITER)continue;
            if(level.getEntity(entry.getKey()) instanceof ChoirMind chief&&orderOf(chief)==order&&chief.isAlive()
                    &&receives(level,unit,chief)){int used=java.util.Collections.frequency(army.squads.values(),chief.getUUID());
                if(used<load){best=chief.getUUID();load=used;}}
        }
        if(best!=null){army.assignField(unit.getUUID(),best);order.data.setDirty();return best;}
        // Orphaned ranks retain the assignment; do not draw a live relay through a wall.
        return order.army.captain==null?order.owner:null;
    }
    /** A field captain relays its actual contact to nearby members of this mission. */
    public static void direct(ChoirMind chief){
        var order=orderOf(chief);
        if(order==null||!(chief.level() instanceof ServerLevel level)||!chief.arbiter()||chief.isNoAi()
                ||chief.tickCount%20!=0||!order.permits(chief,chief.getTarget())||!chief.hasLineOfSight(chief.getTarget()))return;
        var enemy=chief.getTarget();int served=0;long steeringUntil=level.getGameTime()+30;
        for(var id:order.army.field){
            if(!(level.getEntity(id) instanceof Mob unit)||unit==chief||orderOf(unit)!=order||!unit.isAlive()
                    ||unit.distanceToSqr(chief)>48*48||!unit.hasLineOfSight(enemy)||!chief.getUUID().equals(fieldLeader(unit)))continue;
            if(order.permits(unit,enemy)){
                unit.setTarget(enemy);
                // Role-split embodied steering persisted onto entity goals (unified UUID wing sign, never overwritten next tick).
                if(unit instanceof BlacklightMutant bm && bm.kind()==BlacklightMutant.Kind.STALKER){
                    if(unit.distanceToSqr(enemy)>EmbodiedTactics.PINCER_SNAP_DIST*EmbodiedTactics.PINCER_SNAP_DIST){
                        int wingSign=EmbodiedTactics.wingSignFor(unit.getUUID());
                        var wp=EmbodiedTactics.computePincerWaypoint(unit.getX(),unit.getZ(),enemy.getX(),enemy.getZ(),wingSign,9.5);
                        if(level.hasChunkAt(BlockPos.containing(wp.x(),enemy.getY(),wp.z()))){
                            unit.getNavigation().moveTo(wp.x(),enemy.getY(),wp.z(),1.18);
                        }
                    }
                }else if(unit instanceof com.codex.blacklight.entity.BlacklightHunter hunter){
                    if(unit.distanceToSqr(enemy)>EmbodiedTactics.PINCER_SNAP_DIST*EmbodiedTactics.PINCER_SNAP_DIST){
                        int wingSign=EmbodiedTactics.wingSignFor(unit.getUUID());
                        var wp=EmbodiedTactics.computePincerWaypoint(unit.getX(),unit.getZ(),enemy.getX(),enemy.getZ(),wingSign,9.5);
                        hunter.setTacticalFlank(enemy.getUUID(),new net.minecraft.world.phys.Vec3(wp.x(),enemy.getY(),wp.z()),steeringUntil);
                    }
                }else if(unit instanceof BlacklightCommonInfected common
                        && unit.distanceToSqr(enemy)>EmbodiedTactics.CRESCENT_SNAP_DIST*EmbodiedTactics.CRESCENT_SNAP_DIST){
                    int lane=(served%5)-2;
                    var wp=EmbodiedTactics.computeCrescentWaypoint(unit.getX(),unit.getZ(),enemy.getX(),enemy.getZ(),lane);
                    common.setTacticalApproach(enemy.getUUID(),new net.minecraft.world.phys.Vec3(wp.x(),enemy.getY(),wp.z()),steeringUntil);
                }
                if(++served>=24)break;
            }
        }
        if(served>0){
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE,
                    chief.getX(),chief.getY()+1.6,chief.getZ(),10,0.65,0.45,0.65,0.02);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL,
                    chief.getX(),chief.getY()+1.7,chief.getZ(),8,0.55,0.4,0.55,0.06);
        }
    }

    @SubscribeEvent public static void dimensionTravel(EntityTravelToDimensionEvent event) {
        if (member(event.getEntity()) && !event.getEntity().level().dimension().equals(event.getDimension())) event.setCanceled(true);
    }

    /** Resolved from the saved ledger once on join. All ranks on the same assignment share its commander lookup. */
    public static final class FieldOrder {
        private final UUID owner, mission;
        private final StrategicHorde army;
        private final MilitaryCampaignData data;
        private long checkedAt = Long.MIN_VALUE;
        private net.minecraft.world.entity.player.Player commander;
        private FieldOrder(UUID owner, UUID mission, StrategicHorde army, MilitaryCampaignData data) {
            this.owner = owner;
            this.mission = mission;
            this.army = army;
            this.data = data;
        }

        public boolean permits(Mob unit, LivingEntity target) {
            if (!(target instanceof MilitarySoldier soldier) || target.level() != unit.level() || !target.isAlive()
                    || !mission.equals(army.operation) || unit.isAlliedTo(soldier)) return false;
            var level = unit.level();
            if (checkedAt != level.getGameTime()) {
                commander = level.getPlayerByUUID(owner);
                checkedAt = level.getGameTime();
            }
            if (commander != null && (commander.isAlliedTo(target) || target.isAlliedTo(commander))) return false;
            if(army.stationed){var t=territory(data,mission);return t!=null&&t.occupied&&target.distanceToSqr(t.anchor.getCenter())<=40*40;}
            if (army.rally != null) return target.distanceToSqr(army.rally.getX() + .5, army.rally.getY() + .5,
                     army.rally.getZ() + .5) <= 96 * 96;
            var post=DistrictOperations.post(data,mission);
            if(post!=null){var route=data.lineFor(mission);return !data.occupied(post.box)&&post.retreat==0 && (post.guards.contains(target.getUUID()) && !post.lost.contains(target.getUUID())
                     || route!=null&&route.driver.equals(target.getUUID()) && mission.equals(route.target));}
            var op = data.operations.get(mission);
            return op != null && op.phase == MilitaryCampaignData.Phase.ADVANCE
                    && op.members.contains(target.getUUID()) && !op.lost.contains(target.getUUID());
        }
    }

    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Mob unit) || !(event.getLevel() instanceof ServerLevel level)) return;
        if(!(unit instanceof BlacklightCommonInfected||unit instanceof HiveVariant||unit instanceof BlacklightMutant))return;
        var tag = unit.getPersistentData();
        if (!tag.hasUUID(OWNER)) return;
        var data = MilitaryCampaignData.get(level);
        var owner = tag.getUUID(OWNER);
        var root = data.hordes.get(owner);
        var army = root==null?null:root.holding(unit.getUUID());
        if (army == null || !tag.hasUUID(MISSION) || !army.field.contains(unit.getUUID())) {
            event.setCanceled(true);
            return;
        }
        var mission = tag.getUUID(MISSION);
        var order = army.activeFieldOrder;
        if (order == null || !mission.equals(order.mission)) {
            order = new FieldOrder(owner, mission, army, data);
            if (mission.equals(army.operation)) army.activeFieldOrder = order;
        }
        if(unit instanceof BlacklightCommonInfected common)common.bindStrategicOrder(order);
        else if(unit instanceof HiveVariant variant)variant.bindStrategicOrder(order);
        else ((BlacklightMutant)unit).bindStrategicOrder(order);
    }

    static void removed(MilitaryCampaignData data, Entity unit) {
        var order=orderOf(unit);
        if(order!=null&&order.army.loseField(unit.getUUID()))data.setDirty();
    }

    @SubscribeEvent public static void fieldTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !MilitaryCampaignSystem.supported(level)&&!CrisisDistrict.lab(level.dimension()))return;
        if(level.getGameTime()%10==3&&CommandAccess.commandEnabled(level)&&level.getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL){
            var data=MilitaryCampaignData.get(level);if(!data.theaters.isEmpty())SiegeVehicles.step(level,data);return;
        }
        if(level.getGameTime()%5!=0||MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get()<=0)return;
        var data = MilitaryCampaignData.get(level);
        if (data.hordes.isEmpty() || !productionEnabled(level)) return;
        var active = data.hordes.entrySet().stream().flatMap(entry->entry.getValue().wings().stream().map(w->java.util.Map.entry(entry.getKey(),w)))
                .filter(e -> e.getValue().operation != null && e.getValue().travel == 0 && e.getValue().marching > 0).toList();
        if (active.isEmpty()) return;
        var entry = active.get(Math.floorMod(level.getGameTime() / 5, active.size()));
        var h = entry.getValue();
        var at = destination(data,h);
        if (at == null || !SwarmFieldBattle.observed(level, at)) return;
        deploy(level, data, entry.getKey(), h, at);
    }

    static int deploy(ServerLevel level, MilitaryCampaignData data, UUID owner, StrategicHorde h, BlockPos at) {
        if (h.operation == null || h.travel != 0 || h.marching == 0 || BattlefieldBudget.remaining(level.getServer())==0) return 0;
        int ceiling = BattlefieldBudget.localCap(level.getServer(),MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get());
        int assigned = data.hordes.values().stream().flatMap(army->army.wings().stream()).mapToInt(army -> army.field.size()).sum();
        int batch = Math.min(StrategicHorde.BATCH, Math.min(ceiling - assigned, h.marching));
        if (batch <= 0) return 0;
        var area = new AABB(at).inflate(96);
        var nearby = level.getEntities((Entity)null, area, e -> e.isAlive() && (e instanceof MilitarySoldier
                || e instanceof MilitaryVehicle || e instanceof Mob m && BlacklightInfectionSystem.isInfected(m)));
        batch = Math.min(batch, ceiling - nearby.size());
        if (batch <= 0) return 0;
        int escorts=SiegeBattle.land(level,data,h,owner,at);
        if(escorts<batch)escorts+=SiegeBattle.reinforce(level,data,DistrictOperations.post(data,h.operation),at,h,batch-escorts);
        batch-=escorts;if(batch<=0)return 0;
        // Vary assembly streets so an occupied landing lane never blocks an entire district.
        int lane = Math.floorMod(level.getGameTime() / 5, 49);
        var front=DistrictOperations.post(data,h.operation);
        boolean siege=front!=null&&data.theaters.containsKey(front.watch);
        var center = siege ? at.offset((int)((level.getGameTime()/5)%3-1)*9,0,15+lane%4*2)
                : h.field.size()<32?at:at.offset((lane%7-3)*6,0,(lane/7-3)*6);
        int placed = 0;
        for (var spot : SwarmFieldBattle.ground(level, center)) {
            if (WorldOutbreakSystem.sanctuary(level, spot)) continue;
            if(!BattlefieldBudget.take(level.getServer()))break;
            var kind=h.brood.next(h.marching);
            Mob mob=kind==null?ModEntities.COMMON_INFECTED.get().create(level):switch(kind){
                case STALKER->ModEntities.BLACKLIGHT_STALKER.get().create(level);
                case SPITTER->ModEntities.BLACKLIGHT_SPITTER.get().create(level);
                case SPINE->ModEntities.SPINE_BEAST.get().create(level);
                case BRUTE->ModEntities.BLACKLIGHT_BRUTE.get().create(level);
                case LURKER->ModEntities.LURKER.get().create(level);
                case ARBITER->ModEntities.CHOIR_ARBITER.get().create(level);
                case RECLAIMER->ModEntities.RECLAIMER.get().create(level);
                case RELAY->ModEntities.RELAY_HOST.get().create(level);
                case SEER->ModEntities.TRAIL_SEER.get().create(level);
            };
            if (mob == null) break;
            if(kind==HordeBrood.Kind.ARBITER&&h.captain!=null&&!h.brood.field.containsKey(h.captain)){
                if(SwarmCampaignSystem.existing(level,h.captain)!=null)continue;
                mob.setUUID(h.captain);
            }
            mob.setPos(spot.getBottomCenter());
            if (!level.noCollision(mob) || !level.getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox()).isEmpty()) continue;
            var id = mob.getUUID();
            if (!h.deploy(id,kind)) break;
            mob.getPersistentData().putUUID(OWNER, owner);
            mob.getPersistentData().putUUID(MISSION, h.operation);
            mob.setPersistenceRequired();
            mob.setCanPickUpLoot(false);
            boolean added = false;
            try { added = level.addFreshEntity(mob); }
            finally { if (!added) h.cancelDeployment(id); }
            if (added) {
                var enemy = nearby.stream().filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                        .filter(s -> s.distanceToSqr(mob) <= 32 * 32 && orderOf(mob).permits(mob,s))
                        .min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
                if (enemy != null && mob.hasLineOfSight(enemy)) mob.setTarget(enemy);
                if (++placed >= batch) break;
            }
        }
        if (placed > 0) data.setDirty();
        return placed;
    }
}
