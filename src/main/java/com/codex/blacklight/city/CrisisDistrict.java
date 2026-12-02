package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Local evidence, a finite dispatch roll and a separate save in each scenario dimension. */
@EventBusSubscriber(modid="blacklight")
public final class CrisisDistrict extends SavedData {
    static final ResourceKey<Level> STORY=dimension("crisis_story"),SANDBOX=dimension("crisis_sandbox");
    private static final List<String> PRESETS=List.of("calm","police","constabulary","militia","army","outbreak");
    private static final int[] THRESHOLD={0,5,23,42,62,82};
    private static final BlockPos[] STARTS={new BlockPos(670,64,820),new BlockPos(1024,64,860),new BlockPos(303,64,149),
            new BlockPos(447,64,239),new BlockPos(256,64,858),new BlockPos(1280,64,960)};
    static final String HOME="CrisisHome";
    static final class Ward {
        final BlockPos center;final int community;int stage,score,losses,elapsed,issued,civilians,seeds,preset=-1,seededStage=-1;
        long assessedAt=-1;int observedThreats;
        boolean episode;BlockPos market,shelter,cordon,base,quarters;
        boolean spokeAtMarket,reported,aidRequested;BlockPos sighting,lastContact;
        final CivicStreet street=new CivicStreet();
        final CivicInfrastructure infra=new CivicInfrastructure();
        final Map<UUID,Long> houses=new HashMap<>();
        CrisisRelief relief=new CrisisRelief();
        long incidentNumber=1,heardAt=-1;
        UUID witness;
        String cause="local";
        final ListTag history=new ListTag();
        void reopen(String reason){
            if(relief.ending==0)return;
            var record=new CompoundTag();relief.save(record);record.putLong("number",incidentNumber++);
            record.putString("cause",cause);if(sighting!=null)record.putLong("sighting",sighting.asLong());
            if(witness!=null)record.putUUID("witness",witness);record.putLong("heard",heardAt);
            history.add(record);cause=reason;relief=new CrisisRelief();reported=spokeAtMarket=aidRequested=false;
            sighting=lastContact=null;witness=null;heardAt=-1;
        }
        Ward(BlockPos center){this.center=center;community=ReliefRoads.community(center);}
    }
    private final Map<Long,Ward> wards=new LinkedHashMap<>();
    final CivicFreight freight=new CivicFreight();
    final SpatialLedgerMigrator.Ledger spatial=new SpatialLedgerMigrator.Ledger();
    Collection<Ward> allWards(){return wards.values();}
    int highestActiveStage(){
        int best=0;
        for(var w:wards.values())if(w.stage>best)best=w.stage;
        return best;
    }
    public SpatialLedgerMigrator.Ledger spatialLedger(){return spatial;}
    private static ResourceKey<Level> dimension(String name){return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,ResourceLocation.fromNamespaceAndPath("blacklight",name));}
    public static boolean lab(ResourceKey<Level> key){return key==STORY||key==SANDBOX;}
    public static boolean sandboxEcology(ServerLevel level){return level.dimension()==SANDBOX&&CityConfig.SPREAD.get()&&com.codex.blacklight.infection.OutbreakConfig.ENABLED.get();}
    static CrisisDistrict get(ServerLevel l){return l.getDataStorage().computeIfAbsent(new Factory<>(CrisisDistrict::new,CrisisDistrict::load),"blacklight_crisis");}
    static long sector(BlockPos p){return net.minecraft.world.level.ChunkPos.asLong(Math.floorDiv(p.getX(),128),Math.floorDiv(p.getZ(),128));}
    Ward known(long cell){return wards.get(cell);}
    Ward ward(BlockPos p){return wards.computeIfAbsent(sector(p),k->new Ward(p.immutable()));}
    Ward known(BlockPos p){return wards.get(sector(p));}
    com.codex.blacklight.network.CityFrontView.Briefing assignment(ServerLevel level){
        return assignment(level,STARTS[0]);
    }
    com.codex.blacklight.network.CityFrontView.Briefing assignment(ServerLevel level,BlockPos viewer){
        var w=level.dimension()==STORY?known(STARTS[0]):wards.values().stream().filter(candidate->(candidate.reported||candidate.aidRequested)&&candidate.relief.ending==0)
                .min(Comparator.comparingDouble(candidate->candidate.center.distSqr(viewer))).orElse(null);
        if(w==null)return com.codex.blacklight.network.CityFrontView.Briefing.NONE;
        var aid=w.relief;
        BlockPos point=w.market==null?w.center:w.market;
        String step;
        if(!w.reported&&!w.aidRequested&&!w.spokeAtMarket)step="market";
        else if(!w.reported&&!w.aidRequested&&w.sighting==null)step="witness";
        else if(!w.reported&&!w.aidRequested){step="police";point=w.sighting;}
        else if(aid.ending!=0)step=aid.ending==1?"reopened":aid.ending==2?"sheltered":aid.ending==3?"empty":"city_complete";
        else if(aid.finished){step="last";if(aid.finalWard!=null)point=aid.finalWard;}
        else if(aid.waybill==0&&aid.supplier!=null){step="aid";point=aid.supplier;}
        else if(aid.waybill!=0){
            step=aid.received?"meet":aid.arrived?"unload":"road";
            var destination=CrisisRelief.reception(w);if(destination!=null)point=destination;
        }else step="liaison";
        return new com.codex.blacklight.network.CityFrontView.Briefing("crisis_"+step,point,aid.visits,aid.incidentSites.size());
    }
    BlockPos aidSource(Ward home){
        var market=home.market;
        if(market==null)return null;
        // Prefer an established, road-connected community. An undiscovered road marker
        // opens its market through normal near-player simulation when a player visits.
        var known=wards.values().stream().filter(w->w!=home&&w.stage<2&&w.market!=null&&!w.street.vendorLost())
                .sorted(Comparator.comparingInt((Ward w)->{var fd=FutianDistricts.at(w.market);return fd!=null&&fd.supplyHub()?0:1;})
                        .thenComparingDouble(w->w.market.distSqr(market)))
                .filter(w->!ReliefRoads.between(market,w.market).isEmpty()).findFirst();
        if(known.isPresent())return known.get().market;
        for(var side:Direction.Plane.HORIZONTAL){
            var path=ReliefRoads.between(market,market.relative(side,160));
            if(path.isEmpty())continue;
            var end=path.getLast();
            if(sector(end)!=sector(market)){var next=ward(end);if(next.stage<2&&!next.street.vendorLost())return next.center;}
        }
        return null;
    }
    Ward crossing(net.minecraft.world.phys.Vec3 from,net.minecraft.world.phys.Vec3 to){
        int minX=Math.floorDiv(net.minecraft.util.Mth.floor(Math.min(from.x,to.x))-32,128);
        int maxX=Math.floorDiv(net.minecraft.util.Mth.floor(Math.max(from.x,to.x))+32,128);
        int minZ=Math.floorDiv(net.minecraft.util.Mth.floor(Math.min(from.z,to.z))-32,128);
        int maxZ=Math.floorDiv(net.minecraft.util.Mth.floor(Math.max(from.z,to.z))+32,128);
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            var ward=wards.get(net.minecraft.world.level.ChunkPos.asLong(x,z));
            if(ward!=null&&ward.stage>=2&&CivicStreet.crosses(ward.cordon,ward.street.cordonAxis(),from,to))return ward;
        }
        return null;
    }
    static Ward neighborhood(ServerLevel l,CityResident resident){
        if(!lab(l.dimension())||!resident.getPersistentData().contains(HOME))return null;
        return get(l).known(BlockPos.of(resident.getPersistentData().getLong(HOME)));
    }
    public static boolean roadOpen(MilitaryVehicle vehicle,net.minecraft.world.phys.Vec3 from,net.minecraft.world.phys.Vec3 to){return CivicStreet.mayDrive(vehicle,from,to);}
    static Component label(int stage){return Component.translatable("crisis.blacklight."+PRESETS.get(stage));}
    private static Component link(String key,String cmd){return Component.translatable(key).withStyle(style->style.withColor(net.minecraft.ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/blacklightcity crisis "+cmd)));}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=Commands.literal("crisis").executes(c->{var p=c.getSource().getPlayerOrException();
            p.sendSystemMessage(link("crisisui.blacklight.story","resume"));
            p.sendSystemMessage(link("crisis.blacklight.story","story"));
            for(String name:PRESETS)p.sendSystemMessage(link("crisis.blacklight."+name,"sandbox "+name));
            return 1;});
        // Player-facing Story / 6-Stage Sandbox mode launcher commands (Option 2: separate Story & Sandbox modes)
        root.then(Commands.literal("resume").executes(c->resume(c.getSource().getPlayerOrException())));
        var adjust=Commands.literal("stage").requires(s->s.hasPermission(2));
        for(int i=0;i<PRESETS.size();i++){int stage=i;adjust.then(Commands.literal(PRESETS.get(i)).executes(c->selectStage(c.getSource().getPlayerOrException(),stage)));}
        root.then(adjust);
        root.then(Commands.literal("board").executes(c->{var p=c.getSource().getPlayerOrException();if(!lab(p.level().dimension()))return 0;
            var w=get(p.serverLevel()).ward(p.blockPosition());sendBoard(p,w.stage,w.center,"stage");return 1;}));
        root.then(SandboxWatch.commands());
        root.then(SandboxMuster.commands());
        // support patrol/strike/gunship authenticates disguised Survival officers internally via TheaterCommand/CommandAccess
        root.then(Commands.literal("support").then(Commands.literal("patrol").executes(c->TheaterCommand.requestAir(c.getSource().getPlayerOrException(),true)))
                .then(Commands.literal("strike").executes(c->TheaterCommand.requestAir(c.getSource().getPlayerOrException(),false)))
                .then(Commands.literal("gunship").executes(c->TheaterCommand.requestGunship(c.getSource().getPlayerOrException()))));
        root.then(Commands.literal("return_bill").requires(s->s.hasPermission(2)).then(Commands.argument("id",com.mojang.brigadier.arguments.LongArgumentType.longArg(1)).executes(c->{
            var p=c.getSource().getPlayerOrException();if(p.level().dimension()!=SANDBOX)return 0;var d=get(p.serverLevel());
            boolean changed=d.freight.returnBill(com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"id"),sector(p.blockPosition()));
            if(changed)d.setDirty();return changed?1:0;})));
        root.then(Commands.literal("story").executes(c->enter(c.getSource().getPlayerOrException(),true,0)));
        var sandbox=Commands.literal("sandbox");
        for(int i=0;i<PRESETS.size();i++){int stage=i;sandbox.then(Commands.literal(PRESETS.get(i)).executes(c->enter(c.getSource().getPlayerOrException(),false,stage)));}
        root.then(sandbox);
        root.then(Commands.literal("status").executes(c->{var p=c.getSource().getPlayerOrException();if(!lab(p.level().dimension()))return 0;
            var d=get(p.serverLevel());var w=d.ward(p.blockPosition());p.sendSystemMessage(Component.translatable("crisis.blacklight.report",label(w.stage),w.score,w.losses,w.issued));w.street.report(p,w);d.freight.report(p,w);
            long responsibility=DistrictTerritory.cell(p.blockPosition());
            p.sendSystemMessage(Component.translatable("crisis.blacklight.district_layers",Component.translatable("crisis.blacklight.community."+w.community),
                    net.minecraft.world.level.ChunkPos.getX(responsibility),net.minecraft.world.level.ChunkPos.getZ(responsibility),d.hotCommunities(p.serverLevel().getGameTime())));
            var geo=FutianDistricts.at(p.blockPosition());
            if(geo!=null)p.sendSystemMessage(Component.translatable("crisis.blacklight.geo_district",FutianDistricts.name(geo),FutianDistricts.roleName(geo.role())));
            p.sendSystemMessage(Component.translatable("crisis.blacklight.infra_report",w.infra.medicalLoad(),w.infra.utilityStrain(),w.infra.trafficCongestion(),w.infra.socialPanic()));
            TheaterCommand.reportTheaterPosture(p);
            var home=p.level().dimension()==STORY?d.known(STARTS[0]):w;if(home!=null&&(home.reported||home.sighting!=null||home.aidRequested))p.sendSystemMessage(objective(home));
            p.sendSystemMessage(Component.translatable("crisis.blacklight.case_number",w.incidentNumber,w.history.size(),w.heardAt<0?"—":w.heardAt));return 1;}));
        root.then(Commands.literal("history").executes(c->{var p=c.getSource().getPlayerOrException();if(!lab(p.level().dimension()))return 0;
            var w=get(p.serverLevel()).ward(p.blockPosition());for(int i=Math.max(0,w.history.size()-12);i<w.history.size();i++){
                var r=w.history.getCompound(i);p.sendSystemMessage(Component.translatable("crisis.blacklight.case_archive",r.getLong("number"),r.getLong("waybill"),r.getInt("ending")));}
            return w.history.size();}));
        root.then(Commands.literal("officer")
                .executes(c->TheaterCommand.queryOfficerHistory(c.getSource().getPlayerOrException(),""))
                .then(Commands.argument("id",com.mojang.brigadier.arguments.StringArgumentType.word())
                        .executes(c->TheaterCommand.queryOfficerHistory(c.getSource().getPlayerOrException(),com.mojang.brigadier.arguments.StringArgumentType.getString(c,"id")))));
        root.then(Commands.literal("spatial").executes(c->{var p=c.getSource().getPlayerOrException();
            var key128=FutianSpatialKey.fromBlock(p.blockPosition(),128);
            var key256=FutianSpatialKey.fromBlock(p.blockPosition(),256);
            var geo=key128.district();
            p.sendSystemMessage(Component.translatable("crisis.blacklight.spatial_key",
                    key128.districtId(),geo==null?Component.literal("OUTSIDE"):FutianDistricts.name(geo),
                    key128.cellX(),key128.cellZ(),key256.cellX(),key256.cellZ()));
            if(lab(p.level().dimension())){
                var d=get(p.serverLevel());SpatialLedgerMigrator.refreshCrisis(d);
                var audit=d.spatial.audit();
                p.sendSystemMessage(Component.translatable("crisis.blacklight.spatial_audit",
                        d.spatial.schemaVersion(),d.spatial.entries().size(),
                        audit!=null&&audit.migrated()?"migrated":"native",
                        audit==null||audit.conservationOk()?"OK":"MISMATCH"));
            }
            return 1;}));
        root.then(Commands.literal("sim").executes(c->UrbanCommandAndMartialLawSystem.reportSimulationStatus(c.getSource().getPlayerOrException())));
        root.then(Commands.literal("mission").executes(c->SandboxMissionSystem.requestOrReportMission(c.getSource().getPlayerOrException())));
        root.then(Commands.literal("leave").executes(c->{var p=c.getSource().getPlayerOrException();return lab(p.level().dimension())?CityTravel.travel(p):0;}));
        return root;
    }
    static int enter(ServerPlayer p,boolean story,int stage){
        var key=story?STORY:SANDBOX;var l=p.server.getLevel(key);if(l==null)return 0;
        boolean privileged=p.hasPermissions(2)||p.isCreative();
        // Prevent Survival players in blacklight:world from using sandbox -> leave to bypass Hydra return rules
        if(!privileged&&p.level().dimension().equals(CityTravel.WORLD)){
            p.displayClientMessage(Component.translatable("message.blacklight.crisis_world_return_first"),true);
            return 0;
        }
        if(!story){
            var tag=p.getPersistentData();
            if(!privileged&&tag.contains("CivicSandboxStage")&&tag.getInt("CivicSandboxStage")!=stage){
                p.displayClientMessage(Component.translatable("message.blacklight.crisis_stage_op_only"),true);
                return 0;
            }
            if(p.level().dimension()==SANDBOX){
                if(!privileged){
                    p.displayClientMessage(Component.translatable("message.blacklight.crisis_stage_op_only"),true);
                    return 0;
                }
                return selectStage(p,stage);
            }
        }
        var origin=STARTS[stage];
        boolean reenteringSaved=!story&&!privileged&&p.getPersistentData().contains("CivicSandboxStage")&&p.getPersistentData().contains("CivicSandboxLastBlock");
        BlockPos targetPos=reenteringSaved?BlockPos.of(p.getPersistentData().getLong("CivicSandboxLastBlock")):origin;
        int accepted=CityTravel.travel(p,key,targetPos,"crisis.blacklight.welcome");
        if(accepted!=0){
            if(!story){
                p.getPersistentData().putInt("CivicSandboxStage",stage);
                if(!reenteringSaved)p.getPersistentData().putLong("CivicSandboxLastBlock",origin.asLong());
            }
            var d=get(l);
            if(!story&&d.ward(origin).preset>=0){
                if(privileged){applyStage(d.ward(origin),stage);d.setDirty();}
            }else d.start(origin,stage);
            if(!story&&stage>=2&&(privileged||(!reenteringSaved&&d.ward(origin).elapsed<=40))){
                int deployed=MilitaryConstructionSystem.get(l).deployStagePreset(l,stage,origin);
                if(deployed>0)p.sendSystemMessage(Component.translatable("crisis.blacklight.stage_bases_ready",label(stage),CivicStadiumLayout.CX,CivicStadiumLayout.CZ));
            }
            if(story)p.sendSystemMessage(objective(d.ward(origin)));
        }
        return accepted;
    }
    static int resume(ServerPlayer p){
        if(lab(p.level().dimension()))return 1;
        if(!p.hasPermissions(2)&&!p.isCreative()&&p.level().dimension().equals(CityTravel.WORLD)){
            p.displayClientMessage(Component.translatable("message.blacklight.crisis_world_return_first"),true);
            return 0;
        }
        var tag=p.getPersistentData();
        if(!tag.contains("CivicLastBlock"))return enter(p,false,0);
        return CityTravel.travel(p,tag.getBoolean("CivicLegacy")?STORY:SANDBOX,BlockPos.of(tag.getLong("CivicLastBlock")),"crisis.blacklight.welcome");
    }
    static int selectStage(ServerPlayer player,int stage){
        if(stage<0||stage>=PRESETS.size()||!lab(player.serverLevel().dimension()))return 0;
        var data=get(player.serverLevel());applyStage(data.ward(player.blockPosition()),stage);data.setDirty();
        if(stage>=2){
            int deployed=MilitaryConstructionSystem.get(player.serverLevel()).deployStagePreset(player.serverLevel(),stage,player.blockPosition());
            if(deployed>0)player.sendSystemMessage(Component.translatable("crisis.blacklight.stage_bases_ready",label(stage),CivicStadiumLayout.CX,CivicStadiumLayout.CZ));
        }
        player.sendSystemMessage(Component.translatable("crisis.blacklight.stage_selected",label(stage)));return 1;
    }
    private static void applyStage(Ward ward,int stage){
        boolean fresh=ward.preset<0&&ward.elapsed==0&&ward.market==null&&ward.civilians==0&&ward.issued==0&&!ward.episode;
        if(stage>ward.stage&&stage>=2)ward.reopen("stage");
        int stageBudget=stage==0?0:1+2*stage;
        if(fresh){ward.preset=stage;ward.seededStage=stage;ward.seeds=stageBudget;ward.episode=stage>0;}
        else{
            if(ward.preset<0)ward.preset=stage;
            if(stage>ward.seededStage){ward.seeds+=stageBudget-(ward.seededStage<=0?0:1+2*ward.seededStage);ward.seededStage=stage;}
            ward.episode|=stage>0;
        }
        ward.stage=stage;ward.score=THRESHOLD[stage];
    }
    void start(BlockPos origin,int stage){var w=ward(origin);if(w.preset>=0)return;applyStage(w,stage);setDirty();}
    public static void incident(ServerLevel l,BlockPos at){var d=get(l);var w=d.ward(at);if(l.dimension()==SANDBOX)w.reopen("incident");w.episode=true;w.seeds=Math.min(12,w.seeds+1);d.setDirty();}
    static int pressure(int infected,int injured,int losses,int strained,int responding,int alarm){
        return Math.clamp(7*infected+3*injured+5*Math.min(losses,6)+3*strained-2*responding+alarm,0,100);
    }
    @SubscribeEvent public static void death(LivingDeathEvent e){
        if(e.getEntity().level() instanceof ServerLevel l&&lab(l.dimension())&&(e.getEntity() instanceof CityResident||e.getEntity() instanceof MilitarySoldier)){
            if((e.getEntity() instanceof CityResident cr&&cr.isTrafficCrew())||UrbanTrafficDisasterSystem.isTrafficSoldier(e.getEntity()))return;
            var d=get(l);var w=d.ward(e.getEntity().blockPosition());w.losses=Math.min(20,w.losses+1);
            var tag=e.getEntity().getPersistentData();if(tag.contains(HOME)){var origin=d.known(BlockPos.of(tag.getLong(HOME)));if(origin!=null){origin.street.loss(e.getEntity().getUUID());origin.houses.remove(e.getEntity().getUUID());}}
            d.setDirty();}
    }
    @SubscribeEvent public static void tick(LevelTickEvent.Post e){
        if(!(e.getLevel() instanceof ServerLevel l)||!lab(l.dimension())||l.getGameTime()%40!=0)return;
        var d=get(l);var active=new LinkedHashSet<Long>();
        for(var p:l.players())if(p.isAlive()){
            if(!p.isSpectator()){d.ward(p.blockPosition());p.getPersistentData().putLong("CivicLastBlock",p.blockPosition().asLong());p.getPersistentData().putBoolean("CivicLegacy",l.dimension()==STORY);if(l.dimension()==SANDBOX)p.getPersistentData().putLong("CivicSandboxLastBlock",p.blockPosition().asLong());}
            var at=p.blockPosition();
            for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
                long cell=sector(at.offset(128*dx,0,128*dz));var w=d.known(cell);
                if(w!=null&&w.center.distToCenterSqr(p.position())<=192*192)active.add(cell);
            }
        }
        for(long k:active){var w=d.wards.get(k);d.step(l,w);}
        d.freight.drive(l,d);
        if(l.dimension()==SANDBOX)for(var player:l.players())SandboxWatch.tick(player,d);
        if(l.getGameTime()%200==0&&d.freight.advance(l,d,l.getGameTime()))d.setDirty();
        for(var w:List.copyOf(d.wards.values()))if(!l.players().isEmpty()&&(w.reported||w.aidRequested)&&w.relief.ending==0){
            w.relief.step(l,d,w);d.setDirty();
        }
    }
    static void sendBoard(ServerPlayer p,int stage,BlockPos at,String state){
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.SandboxBoard(stage,at,state,p.level().getGameTime()));
    }
    void step(ServerLevel l,Ward w){
        if(!l.isPositionEntityTicking(w.center))return;
        w.elapsed+=40;
        if(w.market==null)w.market=facility(l,w.center,0);
        w.street.prepare(l,w);
        if(w.civilians<8){var resident=spawn(l,w,ModEntities.CITY_RESIDENT.get(),w.civilians);
             if(resident!=null){w.civilians++;resident.getPersistentData().putLong(HOME,w.center.asLong());w.street.enroll(resident);}}
        if(w.preset==0&&!w.episode&&w.elapsed>=1600&&w.market!=null&&w.civilians>=4){w.episode=true;w.seeds=2;}
        if(w.seeds>0&&l.getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL){
            var body=spawn(l,w,ModEntities.COMMON_INFECTED.get(),16+w.seeds);if(body!=null)w.seeds--;
        }
        var near=l.getEntitiesOfClass(Mob.class,new AABB(w.center).inflate(155,60,155),m->m.isAlive()&&sector(m.blockPosition())==sector(w.center));
        int infected=0,injured=0,responding=0,residentsNear=0,alarmedNear=0;BlockPos incident=null;
        long nowTick=l.getGameTime();
        for(var m:near){if(com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(m)){infected++;}
             else if(m instanceof CityResident r){if(r.isTrafficCrew())continue;residentsNear++;if(r.getHealth()<r.getMaxHealth())injured++;if(r.alarmed(nowTick))alarmedNear++;if(w.street.onCall(m))responding++;}
             else if(m instanceof MilitarySoldier){if(UrbanTrafficDisasterSystem.isTrafficSoldier(m))continue;if(m.getHealth()<m.getMaxHealth())injured++;if(w.street.onCall(m))responding++;}}
        if(l.dimension()==SANDBOX&&w.observedThreats==0&&infected>0)w.reopen("sighting");
        var contacts=new HashSet<UUID>();
        if(infected>0)for(var eye:near)if(eye instanceof MilitarySoldier&&w.street.localOfficer(eye)){
            for(var body:near)if(!contacts.contains(body.getUUID())&&body.isAlive()&&eye.distanceToSqr(body)<=48*48
                    &&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(body)&&eye.hasLineOfSight(body)){
                contacts.add(body.getUUID());if(incident==null)incident=body.blockPosition();w.witness=eye.getUUID();w.heardAt=l.getGameTime();
            }
        }
        if(incident==null&&w.heardAt>=0&&l.getGameTime()-w.heardAt<=600)incident=w.lastContact;
        if(incident!=null)w.lastContact=incident;
        int alarm=0;
        var myGeo=FutianDistricts.at(w.center);
        if(myGeo!=null){
            var hotAdj=new HashSet<Integer>();
            for(var other:wards.values()){
                if(other==w||other.stage<3)continue;
                var og=FutianDistricts.at(other.center);
                if(og!=null&&(og.id()==myGeo.id()||FutianDistricts.adjacent(myGeo,og))&&hotAdj.add(og.id()))alarm=Math.min(9,alarm+3);
            }
        }else{
            for(var dir:Direction.Plane.HORIZONTAL){var neighbor=known(w.center.relative(dir,128));if(neighbor!=null&&neighbor.stage>=3)alarm=Math.min(9,alarm+3);}
        }
        int rawShelterStock=w.shelter!=null?DistrictOperations.stock(DistrictOperations.box(l,w.shelter)):-1;
        if(w.shelter!=null&&w.houses.size()>=4&&rawShelterStock==0)alarm+=4;
        w.infra.assess(w.stage,injured,w.losses,residentsNear,alarmedNear,w.houses.size(),rawShelterStock>=0?rawShelterStock:12,w.shelter!=null&&rawShelterStock>=0,
                w.stage>=2&&w.cordon!=null,w.street.turnedBack(),freight.blockedLoadCount(sector(w.center)));
        int known=l.dimension()==SANDBOX?Math.max(contacts.size(),incident!=null?1:0):infected;
        int measured=pressure(known,injured,w.losses,Math.max(0,known-responding),responding,alarm+w.infra.crisisBonus(w.stage,known,w.losses));
        w.assessedAt=l.getGameTime();w.observedThreats=infected;
        int previous=w.stage;w.score+=Math.clamp(measured-w.score,-2,6);
        if(w.stage<5&&w.score>=THRESHOLD[w.stage+1])w.stage++;
        int dropMargin=w.stage==1?3:7;
        if(w.stage>0&&w.score<Math.max(1,THRESHOLD[w.stage]-dropMargin)&&w.elapsed>800&&w.seeds==0)w.stage--;
        if(previous!=w.stage)for(var p:l.players())if(sector(p.blockPosition())==sector(w.center))p.displayClientMessage(Component.translatable("crisis.blacklight.change",label(w.stage),w.score),false);
        if(w.stage>=2&&w.cordon==null){
            w.cordon=facility(l,w.center.east(10),1);
            if(w.cordon!=null&&w.cordon.getY()>=58&&w.cordon.getY()<=76&&FutianMap.inside(w.cordon.getX(),w.cordon.getZ()))w.street.setCordonAxis(ReliefRoads.roadAxis(w.cordon));
        }
        if(w.stage>=3&&w.shelter==null)w.shelter=facility(l,w.center.west(10),2);
        if(w.stage>=4&&w.base==null)w.base=facility(l,w.center.south(13),3);
        if(w.base!=null&&w.quarters==null)w.quarters=quarters(l,w.base);
        w.street.staff(l,w,near,incident);
        if(!w.reported&&(w.preset>=0||w.stage>0))
            for(var p:l.players())if(firstReport(w,p,near)){
                for(var witness:l.players())if(sector(witness.blockPosition())==sector(w.center))witness.displayClientMessage(objective(w),true);
                break;
            }
        if(l.dimension()==SANDBOX&&!w.reported&&infected>0){
            for(var witness:near)if(w.street.localResident(witness)){
                var sight=incidentAt(near,witness);
                if(sight!=null&&near.stream().anyMatch(officer->witness.distanceToSqr(officer)<=64&&witness.hasLineOfSight(officer)&&w.street.hearReport(officer,sight))){
                     w.lastContact=w.sighting=sight;w.witness=witness.getUUID();w.heardAt=l.getGameTime();w.reported=true;break;
                }
            }
        }
        w.street.signage(l,w);
        if(sandboxEcology(l)&&infected>=2&&w.stage>=2&&w.elapsed%200==0){
            var source=near.stream().filter(m->com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(m)&&!StrategicHordeSystem.member(m)&&!com.codex.blacklight.swarm.SwarmController.bound(m)).findFirst().orElse(null);
            if(source!=null)com.codex.blacklight.infection.WorldOutbreakSystem.seed(l,source.blockPosition());
        }
        if(w.elapsed%200==0)freight.observe(l,w);
        if(infected>0&&w.episode&&w.elapsed%240==0&&infected<15&&w.stage>0)w.seeds=Math.min(4,w.seeds+Math.max(1,w.stage-1));
        if(infected==0&&w.elapsed%600==0&&w.losses>0)w.losses--;
        setDirty();
    }
    private static Component objective(Ward w){
        if(w.reported||w.aidRequested)return w.relief.objective(w);
        return Component.translatable("crisis.blacklight.first_report."+(!w.spokeAtMarket?"market":w.sighting==null?"witness":"police"));
    }
    private static BlockPos incidentAt(List<Mob> near,Mob witness){
        for(var m:near)if(m.isAlive()&&witness.distanceToSqr(m)<=256&&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(m)
                &&!com.codex.blacklight.swarm.SwarmController.bound(m)&&!StrategicHordeSystem.member(m)&&witness.hasLineOfSight(m))return m.blockPosition();
        return null;
    }
    int hotCommunities(long now){
        int mask=0;
        for(var w:wards.values())if(currentReport(w,now))
            mask|=1<<w.community;
        return Integer.bitCount(mask);
    }
    private static boolean currentReport(Ward w,long now){
        return w.community>0&&w.stage>=3&&w.observedThreats>0&&w.assessedAt>=0&&now>=w.assessedAt&&now-w.assessedAt<=1200;
    }
    List<BlockPos> reportedSites(long now){
        var contacts=new LinkedHashMap<Integer,BlockPos>();
        wards.values().stream().filter(w->currentReport(w,now)).sorted(Comparator.<Ward>comparingInt(w->w.score)
                .reversed().thenComparingLong(w->w.center.asLong())).forEach(w->contacts.putIfAbsent(w.community,w.center));
        return List.copyOf(contacts.values());
    }
    /** A sighting belongs to this street and requires a witness and a local officer. */
    static boolean firstReport(Ward w,ServerPlayer player,List<Mob> nearby){
        if(!lab(player.level().dimension())||w.preset<0&&w.stage<=0||w.reported||!player.isAlive()||player.isSpectator()
                ||sector(player.blockPosition())!=sector(w.center))return false;
        if(!w.spokeAtMarket&&w.stage<3){
                if(w.market==null||!w.market.closerToCenterThan(player.position(),9))return false;
                w.spokeAtMarket=nearby.stream().anyMatch(m->player.distanceToSqr(m)<=16&&w.street.localResident(m)&&player.hasLineOfSight(m));
                return w.spokeAtMarket;
        }
        if(w.sighting==null){
            if(!w.episode&&w.stage==0)return false;
            for(var m:nearby)if(m.isAlive()&&player.distanceToSqr(m)<=256
                    &&com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(m)
                    &&!com.codex.blacklight.swarm.SwarmController.bound(m)&&!StrategicHordeSystem.member(m)
                    &&player.getLookAngle().dot(m.getEyePosition().subtract(player.getEyePosition()).normalize())>.65
                    &&player.hasLineOfSight(m)){
                w.sighting=m.blockPosition();return true;
            }
        }else for(var officer:nearby)if(player.distanceToSqr(officer)<=16&&player.hasLineOfSight(officer)&&w.street.hearReport(officer,w.sighting)){
            w.lastContact=w.sighting;w.witness=player.getUUID();w.heardAt=player.level().getGameTime();w.reported=true;return true;
        }
        return false;
    }
    static BlockPos space(ServerLevel l,BlockPos origin,int offset){
        for(int i=0;i<128;i++){
            int n=(i+offset*13)%169;var point=origin.offset(n%13-6,0,n/13-6);
            if(sector(point)!=sector(origin)||!l.isPositionEntityTicking(point))continue;
            for(int dy=0;dy<=3;dy++){var at=point.above(dy);if(l.isEmptyBlock(at)&&l.isEmptyBlock(at.above())&&l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP))return at;}
        }return null;
    }
    static <T extends Mob>T spawn(ServerLevel l,Ward w,EntityType<T> type,int index){
        var mob=type.create(l);if(mob==null)return null;
        for(int n=0;n<12;n++){var at=space(l,w.center,index+n);if(at==null)continue;mob.setPos(at.getBottomCenter());
            if(!l.noCollision(mob)||!l.getEntities(mob,mob.getBoundingBox()).isEmpty())continue;mob.setPersistenceRequired();return l.addFreshEntity(mob)?mob:null;}
        return null;
    }
    private static BlockPos facility(ServerLevel l,BlockPos origin,int type){
        BlockPos at=null;
        search:for(int radius=0;radius<=14;radius++)for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            for(int dy=0;dy<=3;dy++){var c=origin.offset(dx,dy,dz);
                if(!l.isPositionEntityTicking(c)||!l.getBlockState(c.below()).isFaceSturdy(l,c.below(),Direction.UP)
                    ||!l.isEmptyBlock(c)||!l.isEmptyBlock(c.above())||!l.isEmptyBlock(c.east())||!l.isEmptyBlock(c.west())||!l.isEmptyBlock(c.north()))continue;
                at=c;break search;
            }
        }
        if(at==null)return null;
        if(!l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState()))return null;
        var bin=DistrictOperations.box(l,at);if(bin==null)return null;
        bin.setItem(0,new ItemStack(Items.BREAD,type==0?24:12));bin.setChanged();
        l.setBlockAndUpdate(at.east(),(type==0?Blocks.COMPOSTER:type==1?Blocks.YELLOW_CONCRETE:type==2?Blocks.WHITE_WOOL:Blocks.GREEN_CONCRETE).defaultBlockState());
        l.setBlockAndUpdate(at.west(),(type==0?Blocks.CRAFTING_TABLE:type==1?Blocks.IRON_BARS:type==2?Blocks.BELL:Blocks.CARTOGRAPHY_TABLE).defaultBlockState());
        if(type==0){for(int x:new int[]{-2,2})for(int y=0;y<3;y++){var support=at.offset(x,y,1);if(l.isEmptyBlock(support))l.setBlockAndUpdate(support,Blocks.OAK_FENCE.defaultBlockState());}
            for(int x=-2;x<=2;x++)for(int z=0;z<=1;z++){var awning=at.offset(x,3,z);if(l.isEmptyBlock(awning))l.setBlockAndUpdate(awning,(x%2==0?Blocks.GREEN_WOOL:Blocks.WHITE_WOOL).defaultBlockState());}}
        if(type==2){for(int i=0;i<3;i++){var foot=at.offset(i*2-2,0,2);if(l.isEmptyBlock(foot)&&l.isEmptyBlock(foot.south())&&l.getBlockState(foot.below()).isSolid()&&l.getBlockState(foot.south().below()).isSolid()){
            var bed=Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.SOUTH);
            l.setBlock(foot,bed,2);l.setBlock(foot.south(),bed.setValue(BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD),3);}}}
        if(type==3){for(int x=-3;x<=3;x++)for(int z=-2;z<=2;z++)if((Math.abs(x)==3||z==-2)&&l.isEmptyBlock(at.offset(x,0,z)))l.setBlockAndUpdate(at.offset(x,0,z),Blocks.COBBLESTONE_WALL.defaultBlockState());}
        if(l.getBlockState(at.north().below()).isFaceSturdy(l,at.north().below(),Direction.UP)){
            l.setBlockAndUpdate(at.north(),Blocks.OAK_SIGN.defaultBlockState());
            if(l.getBlockEntity(at.north()) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign){var text=sign.getFrontText().setMessage(1,Component.translatable("crisis.blacklight.site"+type));sign.setText(text,true);sign.setText(text,false);}
        }return at;
    }
    static BlockPos meeting(ServerLevel l,BlockPos home,boolean danger){
        var w=get(l).wards.get(sector(home));return w==null?null:danger?w.shelter:w.market;
    }
    private static BlockPos quarters(ServerLevel level,BlockPos post){
        for(var side:Direction.Plane.HORIZONTAL){
            var center=post.relative(side,9);
            boolean free=true;
            for(var p:BlockPos.betweenClosed(center.offset(-3,0,-3),center.offset(3,3,3))){
                if(!level.isPositionEntityTicking(p)||!level.isEmptyBlock(p)
                        ||p.getY()==center.getY()&&!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP)){free=false;break;}
            }
            if(!free)continue;
            for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++){
                var p=center.offset(x,0,z);
                level.setBlockAndUpdate(p.above(3),(x==0&&z==0?Blocks.SEA_LANTERN:Blocks.SPRUCE_PLANKS).defaultBlockState());
                if(Math.abs(x)==3||Math.abs(z)==3){
                    if(Math.abs(x)<=1&&z==-3)continue;
                    for(int h=0;h<3;h++)level.setBlockAndUpdate(p.above(h),(h==1&&x==3&&Math.abs(z)<2?Blocks.GLASS:Blocks.GREEN_TERRACOTTA).defaultBlockState());
                }
            }
            level.setBlockAndUpdate(center.west(2),Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
            level.setBlockAndUpdate(center.west(2).south(),Blocks.BARREL.defaultBlockState());
            var foot=center.east(2);var bed=Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.SOUTH);
            level.setBlock(foot,bed,2);level.setBlock(foot.south(),bed.setValue(BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD),3);
            return center;
        }
        return null;
    }
    @Override public CompoundTag save(CompoundTag n,HolderLookup.Provider regs){
        var rows=new ListTag();for(var w:wards.values()){var r=new CompoundTag();r.putLong("center",w.center.asLong());r.putIntArray("counts",new int[]{w.stage,w.score,w.losses,w.elapsed,w.issued,w.civilians,w.seeds,w.preset});r.putInt("seededStage",w.seededStage);r.putBoolean("episode",w.episode);
             r.put("street",w.street.save());
             if(w.infra.anyActive())r.put("infra",w.infra.save());
             var housing=new CompoundTag();w.houses.forEach((id,at)->housing.putLong(id.toString(),at));r.put("housing",housing);
             r.putLong("incidentNumber",w.incidentNumber);r.putString("caseCause",w.cause);r.putLong("heard",w.heardAt);
             if(w.lastContact!=null)r.putLong("contact",w.lastContact.asLong());
             if(w.witness!=null)r.putUUID("witness",w.witness);if(!w.history.isEmpty())r.put("caseHistory",w.history.copy());
              if(w.quarters!=null)r.putLong("quarters",w.quarters.asLong());
              if(w.spokeAtMarket)r.putBoolean("spokeAtMarket",true);
              if(w.sighting!=null)r.putLong("sighting",w.sighting.asLong());
              if(w.reported)r.putBoolean("reported",true);
               if(w.aidRequested)r.putBoolean("aidRequested",true);
               if(w.reported||w.aidRequested){var relief=new CompoundTag();w.relief.save(relief);r.put("relief",relief);}
              if(w.assessedAt>=0){r.putLong("assessedAt",w.assessedAt);r.putInt("observedThreats",w.observedThreats);}
             for(var e:Map.of("market",Optional.ofNullable(w.market),"shelter",Optional.ofNullable(w.shelter),"cordon",Optional.ofNullable(w.cordon),"base",Optional.ofNullable(w.base)).entrySet())e.getValue().ifPresent(p->r.putLong(e.getKey(),p.asLong()));rows.add(r);}
         n.put("wards",rows);n.put("freight",freight.save());
         SpatialLedgerMigrator.refreshCrisis(this);
         n.putInt(SpatialLedgerMigrator.VERSION_TAG,SpatialLedgerMigrator.SCHEMA_VERSION);
         if(spatial.hasContent())n.put(SpatialLedgerMigrator.LEDGER_TAG,spatial.save());
         return n;
    }
    static CrisisDistrict load(CompoundTag n,HolderLookup.Provider regs){var d=new CrisisDistrict();for(var raw:n.getList("wards",Tag.TAG_COMPOUND)){var r=(CompoundTag)raw;var w=d.ward(BlockPos.of(r.getLong("center")));var c=r.getIntArray("counts");if(c.length!=8)continue;
         w.spokeAtMarket=r.getBoolean("spokeAtMarket");w.sighting=pos(r,"sighting");w.reported=r.getBoolean("reported");
         var housing=r.getCompound("housing");for(String id:housing.getAllKeys())w.houses.put(UUID.fromString(id),housing.getLong(id));
         w.aidRequested=r.getBoolean("aidRequested");w.relief.load(r.getCompound("relief"));
         w.incidentNumber=Math.max(1,r.getLong("incidentNumber"));w.cause=r.contains("caseCause")?r.getString("caseCause"):"unknown";
         w.heardAt=r.contains("heard")?r.getLong("heard"):-1;w.witness=r.hasUUID("witness")?r.getUUID("witness"):null;w.history.addAll(r.getList("caseHistory",Tag.TAG_COMPOUND));
         w.lastContact=pos(r,"contact");
        w.assessedAt=r.contains("assessedAt")?r.getLong("assessedAt"):-1;w.observedThreats=r.getInt("observedThreats");
         w.stage=c[0];w.score=c[1];w.losses=c[2];w.elapsed=c[3];w.issued=c[4];w.civilians=c[5];w.seeds=c[6];w.preset=c[7];w.seededStage=r.contains("seededStage")?r.getInt("seededStage"):Math.max(0,w.preset);w.episode=r.getBoolean("episode");w.market=pos(r,"market");w.shelter=pos(r,"shelter");w.cordon=pos(r,"cordon");w.base=pos(r,"base");w.quarters=pos(r,"quarters");w.street.load(r.getCompound("street"),r.contains("street")?0:w.issued);if(r.contains("infra",Tag.TAG_COMPOUND))w.infra.load(r.getCompound("infra")); }d.freight.load(n.getCompound("freight"));if(SpatialLedgerMigrator.reconcileCrisis(n,d))d.setDirty();return d;}
    private static BlockPos pos(CompoundTag r,String key){return r.contains(key,4)?BlockPos.of(r.getLong(key)):null;}
}
