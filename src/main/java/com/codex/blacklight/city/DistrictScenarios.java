package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.military.vehicle.VehicleFleetSystem;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

final class DistrictScenarios {
    private DistrictScenarios() {}
    static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var register=Commands.argument("depot",BlockPosArgument.blockPos()).then(
                Commands.argument("army",BlockPosArgument.blockPos()).executes(c->register(c.getSource(),
                        BlockPosArgument.getLoadedBlockPos(c,"depot"),BlockPosArgument.getLoadedBlockPos(c,"army"),null))
                .then(Commands.argument("watch",BlockPosArgument.blockPos()).executes(c->register(c.getSource(),
                        BlockPosArgument.getLoadedBlockPos(c,"depot"),BlockPosArgument.getLoadedBlockPos(c,"army"),
                        BlockPosArgument.getLoadedBlockPos(c,"watch")))));
        return Commands.literal("supplyline").requires(s->s.hasPermission(2))
                .then(Commands.literal("airfield").executes(c->CityTravel.visitWing(c.getSource().getPlayerOrException(),false)))
                .then(Commands.literal("carrier").executes(c->CityTravel.visitWing(c.getSource().getPlayerOrException(),true)))
                .then(Commands.literal("register").then(register))
                .then(Commands.literal("replace_truck").executes(c->replace(c.getSource())))
                .then(Commands.literal("escort").executes(c->scenario(c.getSource().getPlayerOrException(),false)))
                .then(Commands.literal("districts").executes(c->scenario(c.getSource().getPlayerOrException(),true)));
    }
    private static int replace(CommandSourceStack source) {
        var level=source.getLevel();
        var data=MilitaryCampaignData.get(level);
        var line=data.lines.stream().filter(c->c.destroyed).min(Comparator.comparingDouble(c->c.depot.distToCenterSqr(source.getPosition()))).orElse(null);
        if(line==null||!line.destroyed)return 0;
        for(var truck:level.getEntitiesOfClass(MilitaryVehicle.class,new AABB(line.depot).inflate(8),
                v->v.chassisId().equals("truck")&&v.playerOwner()==null&&!v.controlLocked()&&v.health()>0)){
            if(!(truck.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver))continue;
            var fleet=VehicleFleetSystem.create(level,List.of(truck),driver.getUUID()).orElse(null);
            if(fleet==null)continue;
            VehicleFleetSystem.remove(level,line.fleet);
            line.truck=truck.getUUID();line.driver=driver.getUUID();line.fleet=fleet;line.position=truck.blockPosition();
            line.destroyed=false;line.transit=com.codex.blacklight.network.CityFrontView.Transit.WAITING;data.setDirty();
            data.report(com.codex.blacklight.network.CityFrontView.Event.REPLACED,line.depot,line.position,0,level.getGameTime());
            source.sendSuccess(()->Component.translatable("screen.blacklight.swarm.reserve.city_bound"),false);
            return 1;
        }
        return 0;
    }
    private static int register(CommandSourceStack source,BlockPos depot,BlockPos army,BlockPos watch) {
        var level=source.getLevel();
        var truck=level.getEntitiesOfClass(MilitaryVehicle.class,new AABB(depot).inflate(8),v->v.chassisId().equals("truck"))
                .stream().min(Comparator.comparingDouble(v->v.distanceToSqr(depot.getCenter()))).orElse(null);
        boolean ok=bind(level,depot,army,watch,truck);
        source.sendSuccess(()->Component.translatable("screen.blacklight.swarm.reserve.city_"+(ok?"bound":"bind_failed")),false);
        return ok?1:0;
    }
    static boolean differentDistrict(BlockPos a,BlockPos b) {
        return Math.floorDiv(a.getX(),CityEcologyData.CELL)!=Math.floorDiv(b.getX(),CityEcologyData.CELL)
                || Math.floorDiv(a.getZ(),CityEcologyData.CELL)!=Math.floorDiv(b.getZ(),CityEcologyData.CELL);
    }
    static boolean bind(ServerLevel level,BlockPos depot,BlockPos army,BlockPos watch,MilitaryVehicle truck) {
        if(watch!=null&&!differentDistrict(army,watch))return false;
        return bind(level,depot,watch==null?List.of(new Stop(army,false)):List.of(new Stop(army,false),new Stop(watch,true)),truck);
    }
    record Stop(BlockPos at,boolean watch){}
    static boolean taken(MilitaryCampaignData data,BlockPos pos){
        return data.lines.stream().anyMatch(c->c.depot.equals(pos)||pos.equals(c.movingTo)||c.posts.stream().anyMatch(p->p.box.equals(pos)));
    }
    private static Set<UUID> assigned(MilitaryCampaignData data){
        var ids=new HashSet<UUID>();for(var line:data.lines){ids.add(line.driver);for(var p:line.posts){ids.addAll(p.guards);ids.addAll(p.raiders);}}return ids;
    }
    static Stop localPost(ServerLevel level,BlockPos pos){
        var busy=assigned(MilitaryCampaignData.get(level));
        return level.getEntitiesOfClass(MilitarySoldier.class,new AABB(pos).inflate(19),s->available(s,busy))
                .stream().min(Comparator.comparingDouble(s->s.distanceToSqr(pos.getCenter())))
                .map(s->new Stop(pos,s.faction()==MilitaryFaction.BLACKWATCH)).orElse(null);
    }
    private static boolean available(MilitarySoldier s,Set<UUID> busy){
        return s.isAlive()&&!s.isTrafficCrew()&&!s.isPassenger()&&!s.isVehicle()&&!busy.contains(s.getUUID())&&!MilitaryHomeSystem.ordered(s)&&!MilitaryCampaignSystem.active(s);
    }
    private static DistrictCampaign.Post surveyPost(ServerLevel level,Stop stop,Set<UUID> busy,boolean single){
        var at=stop.at;var post=new DistrictCampaign.Post(UUID.randomUUID(),at,stop.watch);var area=new AABB(at).inflate(19);
        level.getEntitiesOfClass(MilitarySoldier.class,area,s->available(s,busy)&&(s.faction()==MilitaryFaction.BLACKWATCH)==stop.watch)
                .stream().sorted(Comparator.comparingDouble(s->s.distanceToSqr(at.getCenter()))).limit(12).map(Entity::getUUID).forEach(post.guards::add);
        if(post.guards.isEmpty())return null;
        level.getEntitiesOfClass(BlacklightCommonInfected.class,area,m->m.isAlive()&&!busy.contains(m.getUUID())&&!SwarmController.bound(m)&&m.strategicOrder()==null)
                .stream().sorted(Comparator.comparingDouble(m->m.distanceToSqr(at.getCenter()))).limit(12).map(Entity::getUUID).forEach(post.raiders::add);
        if(single)post.raiders.stream().skip((post.raiders.size()+1)/2).forEach(post.mobileSquad::add);
        else if(stop.watch)post.mobileSquad.addAll(post.raiders);
        post.stock=DistrictOperations.stock(DistrictOperations.box(level,at));busy.addAll(post.guards);busy.addAll(post.raiders);return post;
    }
    static boolean extend(ServerLevel level,DistrictCampaign line,Stop stop){
        var data=MilitaryCampaignData.get(level);
        if(stop==null||!data.lines.contains(line)||line.posts.size()>=DistrictCampaign.MAX_POSTS||line.depot.distSqr(stop.at)>512*512
                ||taken(data,stop.at)||DistrictOperations.box(level,stop.at)==null)return false;
        var p=surveyPost(level,stop,assigned(data),false);if(p==null)return false;
        line.posts.add(p);keep(level,p);data.setDirty();return true;
    }
    private static void keep(ServerLevel level,DistrictCampaign.Post p){
        java.util.stream.Stream.concat(p.guards.stream(),p.raiders.stream()).forEach(id->{if(level.getEntity(id) instanceof Mob mob)mob.setPersistenceRequired();});
    }
    static boolean bind(ServerLevel level,BlockPos depot,List<Stop> stops,MilitaryVehicle truck) {
        var data=MilitaryCampaignData.get(level);
        if(!CommandAccess.commandEnabled(level)||data.lines.size()>=MilitaryCampaignData.MAX_LINES
                ||truck==null||truck.playerOwner()!=null||truck.controlLocked()||!truck.chassisId().equals("truck")
                ||truck.distanceToSqr(depot.getCenter())>64||!(truck.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver)
                ||!MilitaryVehicle.crewOperational(driver)||driver.faction()!=truck.faction()||DistrictOperations.box(level,depot)==null
                ||taken(data,depot)||stops.isEmpty()||stops.size()>DistrictCampaign.MAX_POSTS)return false;
        var spots=new HashSet<BlockPos>();spots.add(depot);
        for(var stop:stops)if(!spots.add(stop.at)||taken(data,stop.at)||depot.distSqr(stop.at)>512*512||DistrictOperations.box(level,stop.at)==null)return false;
        var posts=new ArrayList<DistrictCampaign.Post>();
        var allocated=assigned(data);
        if(allocated.contains(driver.getUUID())||data.lines.stream().anyMatch(c->c.truck.equals(truck.getUUID())))return false;
        for(var stop:stops){var post=surveyPost(level,stop,allocated,stops.size()==1);if(post==null)return false;posts.add(post);
        }
        var fleet=VehicleFleetSystem.create(level,List.of(truck),driver.getUUID()).orElse(null);
        if(fleet==null)return false;
        var campaign=new DistrictCampaign(depot,truck.getUUID(),driver.getUUID(),fleet,truck.blockPosition());
        campaign.depotStock=DistrictOperations.stock(DistrictOperations.box(level,depot));
        campaign.posts.addAll(posts); data.lines.add(campaign); data.setDirty();
        posts.forEach(p->keep(level,p));
        return true;
    }

    private static BlockPos surface(ServerLevel level,BlockPos column) {
        if(!level.hasChunkAt(column))return null;
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ());
        var at=new BlockPos(column.getX(),y,column.getZ());
        return level.getWorldBorder().isWithinBounds(at) && level.getBlockState(at).isAir()
                && level.getFluidState(at).isEmpty() && level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP) ? at : null;
    }
    /** Scenario props occupy only empty surface blocks. Normal registration uses the existing world without issuing stock. */
    static int scenario(ServerPlayer player,boolean dual) {
        var level=player.serverLevel();
        if(!player.isCreative()||!MilitaryCampaignSystem.enabled(level)||MilitaryCampaignData.get(level).lines.size()>=MilitaryCampaignData.MAX_LINES)
            return fail(player,"city_bind_failed");
        var origin=player.blockPosition();
        int borderX=Math.floorDiv(origin.getX()+128,256)*256, borderZ=Math.floorDiv(origin.getZ()+128,256)*256;
        boolean acrossX=Math.abs(origin.getX()-borderX)<=Math.abs(origin.getZ()-borderZ);
        BlockPos line = !dual ? origin : acrossX ? new BlockPos(borderX,origin.getY(),origin.getZ())
                : new BlockPos(origin.getX(),origin.getY(),borderZ);
        var axis=!dual||acrossX ? Direction.EAST : Direction.SOUTH;
        return seedLine(player,dual,line,axis,false);
    }

    // Authored street crossings from the shipped Futian block columns, also present in the Shenzhen atlas.
    static final List<BlockPos> CROSSINGS=List.of(new BlockPos(1024,64,860),new BlockPos(256,64,858),new BlockPos(1280,64,960));
    static void explore(ServerLevel level,MilitaryCampaignData data){
        if(level.getGameTime()%100!=0 || !CityTravel.isCity(level.dimension()) || !MilitaryCampaignSystem.enabled(level)
                || !CityConfig.SPAWNS.get()||!CityData.get(level).population||!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)
                ||level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL || CityConfig.MILITARY_GARRISON_LIMIT.get()==0 || CityConfig.MOB_LIMIT.get()==0)return;
        if(level.dimension()==CityTravel.CITY&&CitySystem.futian(level))for(boolean fleet:new boolean[]{true,false}){
            if(level.players().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()&&HarborLayout.post(fleet).closerToCenterThan(p.position(),90)))WingStation.commission(level,fleet);
        }
        for(var player:level.players()){
            if(!player.isAlive()||player.gameMode.getGameModeForPlayer()!=net.minecraft.world.level.GameType.SURVIVAL)continue;
            var journal=player.getPersistentData();
            if(!journal.getBoolean("BlacklightConvoyLead") && FutianMap.inside(player.getBlockX(),player.getBlockZ())){
                var next=CROSSINGS.stream().min(Comparator.comparingDouble(p->p.distToCenterSqr(player.position()))).orElseThrow();
                player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.city_lead",next.getX(),next.getZ()));
                journal.putBoolean("BlacklightConvoyLead",true);
            }
            for(var line:CROSSINGS){
                if(!line.closerToCenterThan(player.position(),88))continue;
                boolean issued=data.issuedConvoys.stream().map(BlockPos::of).anyMatch(at->at.distSqr(line)<95*95);
                if(!issued && data.lines.size()<MilitaryCampaignData.MAX_LINES && data.lines.stream().noneMatch(c->c.depot.distSqr(line)<95*95))
                    seedLine(player,true,line,Direction.EAST,true);
            }
            for(var c:data.lines)if(c.natural && c.depot.closerToCenterThan(player.position(),104)){
                for(var p:c.posts)if(!p.residentsIssued && !data.occupied(p.box)){
                    for(int i=0;i<3;i++){
                        var at=surface(level,p.box.offset(2*i-3,0,-9));
                        if(at!=null && Math.abs(at.getY()-p.box.getY())<=2 && CitySystem.spawn(level,ModEntities.CITY_RESIDENT.get(),at,false)){
                            p.residentsIssued=true;data.setDirty();
                        }
                    }
                }
                String key="BlacklightConvoySeen:"+level.dimension().location()+":"+c.id;
                if(!journal.getBoolean(key)){
                    journal.putBoolean(key,true);
                    player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.city_discovered",c.depot.getX(),c.depot.getZ()));
                }
                ConvoyChapter.discover(player,data,c);
            }
        }
    }
    static int seedLine(ServerPlayer player,boolean dual,BlockPos line,Direction axis,boolean natural) {
        var level=player.serverLevel();var origin=natural?line:player.blockPosition();
        var depot=surface(level,line.relative(axis,-24));
        var army=surface(level,line.relative(axis,dual?-8:8));
        var watch=dual?surface(level,line.relative(axis,24)):null;
        if(depot==null||army==null||dual&&watch==null || Math.abs(depot.getY()-origin.getY())>8
                || Math.abs(army.getY()-depot.getY())>3 || dual&&Math.abs(watch.getY()-depot.getY())>3)
            return natural?0:fail(player,"city_need_ground");
        var data=MilitaryCampaignData.get(level);
        if(data.lineAt(depot)!=null||data.lines.size()>=MilitaryCampaignData.MAX_LINES)return 0;
        var dock=DistrictOperations.dock(depot);
        var truck=VehicleRegistry.type(MilitaryFaction.MILITARY,"truck").create(level);
        if(truck==null)return 0;
        truck.fitEquipment(com.codex.blacklight.military.vehicle.FieldEquipment.KITCHEN);
        truck.setPos(dock.getBottomCenter());
        if(!level.noCollision(truck)||!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,truck.getBoundingBox()).isEmpty())
            return natural?0:fail(player,"city_need_ground");
        var driver=ModEntities.MILITARY_SOLDIER.get().create(level);
        if(driver==null)return 0;
        driver.setCommandRole(MilitaryRole.OFFICER); driver.setPos(dock.getBottomCenter()); driver.setPersistenceRequired();
        driver.issueCrewKit("district-convoy");
        var people=new ArrayList<Mob>();
        var bins=dual?List.of(depot,army,watch):List.of(depot,army);
            for(var post:bins.subList(1,bins.size())) {
            for(int i=0;i<(natural?4:3);i++){
                var soldier=(post.equals(watch)?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(level);
                var at=surface(level,post.offset(i*2-2,0,-3));
                if(soldier==null||at==null)return natural?0:fail(player,"city_need_ground");
                if(i==0)soldier.setCommandRole(MilitaryRole.OFFICER);
                else if(i==1)soldier.setCommandRole(MilitaryRole.TEAM_LEADER);
                soldier.setPos(at.getBottomCenter()); soldier.setPersistenceRequired(); soldier.initializeNativeLoadout("district-garrison");
                people.add(soldier);
            }
            for(int i=0;i<(dual?2:4);i++){
                if(natural && FutianLayout.sanctuary(post.getX()+i%2*3,post.getZ()+(i<2?14:-14)))continue;
                var mob=ModEntities.COMMON_INFECTED.get().create(level);
                var at=surface(level,post.offset(i%2*3,0,i<2?14:-14));
                if(mob==null||at==null)return natural?0:fail(player,"city_need_ground");
                mob.setPos(at.getBottomCenter()); mob.setPersistenceRequired(); people.add(mob);
            }
        }
        var choirPost=watch!=null?watch:army;
        if(!FutianLayout.sanctuary(choirPost.getX(),choirPost.getZ())||!CityTravel.isCity(level.dimension())){
            for(int i=0;i<2;i++){
                var at=surface(level,choirPost.offset(3+i*3,0,12));
                if(at==null||com.codex.blacklight.infection.WorldOutbreakSystem.sanctuary(level,at))continue;
                var mind=(i==0?ModEntities.CHOIR_ARBITER:ModEntities.TRAIL_SEER).get().create(level);
                if(mind==null)continue;mind.setPos(at.getBottomCenter());
                if(level.noCollision(mind)){mind.setPersistenceRequired();people.add(mind);}
            }
        }
        if(people.stream().anyMatch(m->!level.noCollision(m)))return natural?0:fail(player,"city_need_ground");
        if(natural){
            int soldiers=1+(int)people.stream().filter(MilitarySoldier.class::isInstance).count();
            if(com.codex.blacklight.infection.WorldOutbreakSystem.cityPopulationSlots(level,false)<soldiers)return 0;
            int infected=(int)people.stream().filter(m->!(m instanceof MilitarySoldier)).count();
            for(var entity:level.getAllEntities())if(entity.isAlive()){
                if(entity instanceof MilitarySoldier ms && !ms.isTrafficCrew())soldiers++;
                if(entity instanceof Mob mob && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob))infected++;
            }
            if(soldiers>Math.min(CityConfig.MOB_LIMIT.get(),CityConfig.MILITARY_GARRISON_LIMIT.get())
                    ||infected>com.codex.blacklight.infection.OutbreakConfig.DIMENSION_CAP.get())return 0;
        }
        if(!natural && !data.strategicScenarioUsed && !data.hordes.containsKey(player.getUUID())) {
            if(StrategicHordeSystem.startScenario(player)==0)return 0;
        } else if(!natural&&(!SwarmHostReserve.unlocked(player)||!SwarmCampaignSystem.battleEnabled(level)))return fail(player,"horde_scenario_requirements");
        var placed=new ArrayList<BlockPos>();
        var added=new ArrayList<Entity>();
        boolean registered=false;
        try {
            for(var pos:bins) {
                if(!level.getBlockState(pos).isAir()||!level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState()))return 0;
                placed.add(pos);
            }
            var stock=DistrictOperations.box(level,depot);
            stock.setItem(0,new ItemStack(Items.BREAD,natural?24:8)); stock.setChanged();
            if(dual){var bin=DistrictOperations.box(level,army); bin.setItem(0,new ItemStack(Items.BREAD,4)); bin.setChanged();}
            for(var pos:bins.subList(1,bins.size())){var bin=DistrictOperations.box(level,pos);
                 bin.setItem(1,new ItemStack(Items.COBBLESTONE_WALL,8));bin.setItem(2,new ItemStack(Items.OAK_SIGN,3));bin.setChanged();}
            for(var entity:List.of((Entity)truck,driver)) {
                if(!level.addFreshEntity(entity))return 0;
                added.add(entity);
            }
            if(!driver.startRiding(truck,true))return 0;
            for(var person:people){if(!level.addFreshEntity(person))return 0; added.add(person);}
            registered=bind(level,depot,army,watch,truck);
            if(!registered)return natural?0:fail(player,"city_bind_failed");
            data.lineAt(depot).natural=natural;data.lineAt(depot).headquarters=true;if(natural)data.issuedConvoys.add(depot.asLong());data.setDirty();
            if(!natural)player.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.city_bound"));
            return 1;
        } finally {
            if(!registered) {
                added.forEach(Entity::discard);
                for(var pos:placed) {
                    var bin=DistrictOperations.box(level,pos);
                    if(bin!=null)bin.clearContent();
                    level.removeBlock(pos,false);
                }
            }
        }
    }
    /** A survival line can recruit a spare officer-driven truck already present at its depot. No free replacement. */
    static void naturalReplacement(ServerLevel level,MilitaryCampaignData data,DistrictCampaign c){
        if(level.getGameTime()<c.replaceAfter||level.getGameTime()%100!=0||!level.hasChunkAt(c.depot))return;
        for(var v:level.getEntitiesOfClass(MilitaryVehicle.class,new AABB(c.depot).inflate(8),v->v.chassisId().equals("truck")
                &&v.playerOwner()==null&&!v.controlLocked()&&v.health()>0)){
            if(!(v.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier d)||data.lines.stream().anyMatch(l->l.truck.equals(v.getUUID())))continue;
            var id=VehicleFleetSystem.create(level,List.of(v),d.getUUID()).orElse(null);if(id==null)continue;
            VehicleFleetSystem.remove(level,c.fleet);c.truck=v.getUUID();c.driver=d.getUUID();c.fleet=id;c.position=v.blockPosition();
            c.destroyed=false;c.transit=com.codex.blacklight.network.CityFrontView.Transit.WAITING;
            data.report(com.codex.blacklight.network.CityFrontView.Event.REPLACED,c.depot,c.position,0,level.getGameTime());return;
        }
    }
    private static int fail(ServerPlayer p,String key) {
        p.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve."+key)); return 0;
    }
}
