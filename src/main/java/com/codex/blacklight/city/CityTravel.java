package com.codex.blacklight.city;

import com.codex.blacklight.world.FieldNotes;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Server owns travel and return coordinates; the client frames the synchronized hydra scene. */
public final class CityTravel {
    public static final ResourceKey<Level> CITY = ResourceKey.create(Registries.DIMENSION,
        ResourceLocation.fromNamespaceAndPath("blacklight", "city"));
    public static final ResourceKey<Level> WORLD = ResourceKey.create(Registries.DIMENSION,
        ResourceLocation.fromNamespaceAndPath("blacklight", "world"));
    public static boolean isCity(ResourceKey<Level> key) { return CITY.equals(key)||WORLD.equals(key); }
    static ServerLevel commandLevel(net.minecraft.commands.CommandSourceStack source) {
        return isCity(source.getLevel().dimension())?source.getLevel():source.getServer().getLevel(WORLD);
    }
    private static ServerLevel engineerLevel(net.minecraft.commands.CommandSourceStack source) {
        var cur = source.getLevel();
        if (MilitaryConstructionSystem.supportedDimension(cur)) return cur;
        return source.getServer().getLevel(CITY);
    }
    private static final String RETURN = "BlacklightCityReturn";
    private static final java.util.Map<ServerPlayer, Long> LOGISTICS_QUERY_COOLDOWN = new java.util.WeakHashMap<>();

    private static boolean allowLogisticsQuery(ServerPlayer player) {
        if (player == null) return false;
        if (player.hasPermissions(2)) return true;
        long now = player.serverLevel().getGameTime();
        Long last = LOGISTICS_QUERY_COOLDOWN.get(player);
        if (last != null && now - last < 40L && now >= last) {
            player.displayClientMessage(Component.translatable("message.blacklight.logistics.rate_limited"), true);
            return false;
        }
        LOGISTICS_QUERY_COOLDOWN.put(player, now);
        return true;
    }
    static int visitWing(ServerPlayer player,boolean fleet){return travel(player,CITY,HarborLayout.post(fleet).south(4),fleet?"desk.blacklight.arrive_harbor":"desk.blacklight.arrive_airport");}

    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("blacklightcity")
            .then(Commands.literal("travel").requires(s -> s.hasPermission(2)).executes(c -> travel(c.getSource().getPlayerOrException())))
            .then(losAngelesCommand())
            .then(Commands.literal("census").requires(s->s.hasPermission(2)).then(Commands.literal("start").then(Commands.argument("population",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,100_000_000)).executes(c->{var l=c.getSource().getLevel();if(l.dimension()!=CITY||!CitySystem.futian(l))return 0;var d=MilitaryCampaignData.get(l);int total=com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"population");boolean issued=d.households.start(total);if(issued)d.setDirty();c.getSource().sendSuccess(()->Component.translatable(issued?"desk.blacklight.census_started":"desk.blacklight.census_existing",total),false);return issued?1:0;}))))
            .then(Commands.literal("harbor").requires(s->s.hasPermission(2)).executes(c->visitWing(c.getSource().getPlayerOrException(),true)))
            .then(Commands.literal("airfield").requires(s->s.hasPermission(2)).executes(c->visitWing(c.getSource().getPlayerOrException(),false)))
            .then(Commands.literal("hub").requires(s->s.hasPermission(2))
                .then(Commands.literal("airport").executes(c->travel(c.getSource().getPlayerOrException(),CITY,DualUseAirportLayout.EVAC_APRON,"desk.blacklight.hub_airport")))
                .then(Commands.literal("stadium")
                    .executes(c->travel(c.getSource().getPlayerOrException(),CITY,CivicStadiumLayout.HUB_CENTER,"desk.blacklight.hub_stadium"))
                    .then(Commands.literal("breach").executes(c->{
                        var city=c.getSource().getServer().getLevel(CITY);
                        if(city==null||!CitySystem.futian(city)){c.getSource().sendFailure(Component.literal("Futian city dimension is unavailable."));return 0;}
                        int added=StrategicHubSystem.get(city).triggerStadiumBreach(city,18);
                        TheaterSkylineSync.invalidate(city);
                        TheaterSkylineSync.syncLevel(city);
                        c.getSource().sendSuccess(()->Component.literal("Stadium quarantine breach triggered: +"+added+" strategic horde reserve"),true);
                        return added;
                    })))
                .then(Commands.literal("fortress")
                    .executes(c->travel(c.getSource().getPlayerOrException(),CITY,FortressBastionLayout.HUB_CENTER,"desk.blacklight.hub_fortress"))
                    .then(Commands.literal("siege").executes(c->{
                        var city=c.getSource().getServer().getLevel(CITY);
                        if(city==null||!CitySystem.futian(city)){c.getSource().sendFailure(Component.literal("Futian city dimension is unavailable."));return 0;}
                        StrategicHubSystem.get(city).setForcedFortressSiege(true,96);
                        TheaterSkylineSync.invalidate(city);
                        TheaterSkylineSync.syncLevel(city);
                        c.getSource().sendSuccess(()->Component.literal("Fortress Mega-Siege ENGAGED (intensity=96)"),true);
                        return 1;
                    }))
                    .then(Commands.literal("reset").executes(c->{
                        var city=c.getSource().getServer().getLevel(CITY);
                        if(city==null||!CitySystem.futian(city)){c.getSource().sendFailure(Component.literal("Futian city dimension is unavailable."));return 0;}
                        StrategicHubSystem.get(city).setForcedFortressSiege(false,0);
                        TheaterSkylineSync.invalidate(city);
                        TheaterSkylineSync.syncLevel(city);
                        c.getSource().sendSuccess(()->Component.literal("Fortress Mega-Siege STAND DOWN"),true);
                        return 1;
                    }))))
            .then(Commands.literal("engineer").requires(s->s.hasPermission(2))
                .then(Commands.literal("build")
                    .then(Commands.argument("kind",com.mojang.brigadier.arguments.StringArgumentType.word()).executes(c->{
                        var player=c.getSource().getPlayerOrException();
                        var level=player.serverLevel();
                        if(!MilitaryConstructionSystem.supportedDimension(level)){c.getSource().sendFailure(Component.literal("Military Engineer Corps is not supported in this dimension."));return 0;}
                        var kind=EngineerBlueprintCatalog.BlueprintKind.fromCommand(com.mojang.brigadier.arguments.StringArgumentType.getString(c,"kind"));
                        if(kind==null){c.getSource().sendFailure(Component.literal("Unknown blueprint. Use: checkpoint, hospital, camp, bunker, blackwatch, barracks, helipad"));return 0;}
                        var pos=player.blockPosition();
                        var origin=new BlockPos(pos.getX()-kind.widthX/2,pos.getY(),pos.getZ()-kind.depthZ/2);
                        var farCorner=origin.offset(kind.widthX-1,kind.heightY-1,kind.depthZ-1);
                        if(level.isOutsideBuildHeight(origin)||level.isOutsideBuildHeight(farCorner)
                                ||!level.getWorldBorder().isWithinBounds(origin)||!level.getWorldBorder().isWithinBounds(farCorner)){
                            c.getSource().sendFailure(Component.literal("Engineer site footprint exceeds world build height or border."));
                            return 0;
                        }
                        var sys=MilitaryConstructionSystem.get(level);
                        int beforeCount=sys.allSites().size();
                        var site=sys.scheduleSite(level,kind,origin,false,true);
                        if(site==null){c.getSource().sendFailure(Component.literal("Engineer queue full."));return 0;}
                        long now=level.getGameTime();
                        if(sys.allSites().size()>beforeCount||site.lastStepTick==0L||now-site.lastStepTick>=20L){
                            sys.stepSite(level,site,now);
                        }
                        c.getSource().sendSuccess(()->Component.literal("Combat Engineers dispatched: "+kind.commandId+" ("+site.totalBlocks+" blocks) at "+origin.toShortString()),true);
                        return 1;
                    })))
                .then(Commands.literal("clear").executes(c->{
                    var target=engineerLevel(c.getSource());
                    if(target==null){c.getSource().sendFailure(Component.literal("No supported engineering dimension available."));return 0;}
                    var sys=MilitaryConstructionSystem.getIfPresent(target);
                    int cleared=sys==null?0:sys.clearAllSites(target);
                    c.getSource().sendSuccess(()->Component.literal("Cleared "+cleared+" military engineer site(s) in "+target.dimension().location()),true);
                    return cleared;
                }))
                .then(Commands.literal("crisis")
                    .then(Commands.argument("stage",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,5)).executes(c->{
                        var target=MilitaryConstructionSystem.isFutianTheater(c.getSource().getLevel())?c.getSource().getLevel():c.getSource().getServer().getLevel(CITY);
                        if(target==null||!MilitaryConstructionSystem.isFutianTheater(target)){c.getSource().sendFailure(Component.literal("Futian city dimension is unavailable."));return 0;}
                        int stage=com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"stage");
                        var sys=MilitaryConstructionSystem.get(target);
                        int added=sys.autoPlanForCrisis(target,stage);
                        c.getSource().sendSuccess(()->Component.literal("Military Engineer Corps mobilized for Crisis Stage "+stage+": +"+added+" new sites ("+sys.allSites().size()+" total)"),true);
                        return added;
                    })
                    .then(Commands.literal("prebuilt").executes(c->{
                        var target=MilitaryConstructionSystem.isFutianTheater(c.getSource().getLevel())?c.getSource().getLevel():c.getSource().getServer().getLevel(CITY);
                        if(target==null||!MilitaryConstructionSystem.isFutianTheater(target)){c.getSource().sendFailure(Component.literal("Futian city dimension is unavailable."));return 0;}
                        int stage=com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"stage");
                        var sys=MilitaryConstructionSystem.get(target);
                        BlockPos anchor=(c.getSource().getEntity()!=null&&c.getSource().getLevel()==target)
                                ?c.getSource().getEntity().blockPosition():CivicStadiumLayout.HUB_CENTER;
                        int deployed=sys.deployStagePreset(target,stage,anchor);
                        c.getSource().sendSuccess(()->Component.literal("Stage "+stage+" differentiated military bases deployed ("+deployed+" sites scheduled/prebuilt, "+sys.allSites().size()+" total)"),true);
                        return deployed;
                    }))))
                .then(Commands.literal("pace")
                    .then(Commands.literal("normal").executes(c->{
                        var target=engineerLevel(c.getSource());
                        if(target==null){c.getSource().sendFailure(Component.literal("No supported engineering dimension available."));return 0;}
                        MilitaryConstructionSystem.get(target).setBlocksPerStep(2);
                        c.getSource().sendSuccess(()->Component.literal("Engineer build pace set to normal (2 blocks/step) in "+target.dimension().location()),false);
                        return 1;
                    }))
                    .then(Commands.literal("fast").executes(c->{
                        var target=engineerLevel(c.getSource());
                        if(target==null){c.getSource().sendFailure(Component.literal("No supported engineering dimension available."));return 0;}
                        MilitaryConstructionSystem.get(target).setBlocksPerStep(12);
                        c.getSource().sendSuccess(()->Component.literal("Engineer build pace set to fast (12 blocks/step) in "+target.dimension().location()),false);
                        return 1;
                    })))
                .then(Commands.literal("status").executes(c->{
                    var target=engineerLevel(c.getSource());
                    if(target==null){c.getSource().sendFailure(Component.literal("No supported engineering dimension available."));return 0;}
                    var sys=MilitaryConstructionSystem.getIfPresent(target);
                    var sites=sys==null?java.util.List.<MilitaryConstructionSystem.ConstructionSite>of():sys.allSites();
                    if(sites.isEmpty()){c.getSource().sendSuccess(()->Component.literal("Military Engineer Corps ("+target.dimension().location()+"): 0 active construction sites."),false);return 0;}
                    for(var s:sites){
                        c.getSource().sendSuccess(()->Component.literal(
                                String.format(java.util.Locale.ROOT,"[ENG] %s @ %s — %d/%d (%d%%) engineers=%d",
                                        s.kind.commandId,s.origin.toShortString(),s.placedCount,s.totalBlocks,s.percentComplete(),s.engineers.size())),false);
                    }
                    return sites.size();
                })))
            .then(Commands.literal("shenzhen").requires(s -> s.hasPermission(2)).executes(c -> travelToCity(c.getSource().getPlayerOrException(),false)))
            .then(Commands.literal("cities").executes(c -> {
                c.getSource().sendSuccess(()->Component.translatable("city.blacklight.destinations"),false);return 1;
            }))
            .then(Commands.literal("futian").requires(s -> s.hasPermission(2)).executes(c -> travel(c.getSource().getPlayerOrException(),CITY)))
            .then(Commands.literal("credits").executes(c -> {
                c.getSource().sendSuccess(()->Component.literal("黑光维度 · 深圳 / Los Angeles: Map data © OpenStreetMap contributors (ODbL 1.0), Geofabrik Guangdong 2026-10-14 / Southern California 2026-10-24; elevation Mapzen Terrain Tiles / USGS / NOAA; Futian core / entire municipal Los Angeles: Arnis 3.3.0; Los Angeles land cover ESA WorldCover. https://www.openstreetmap.org/copyright"),false);return 1;
            }))
            .then(Commands.literal("hives").executes(c -> {
                var level=commandLevel(c.getSource());
                if(level==null)return 0;
                var data=CityData.get(level);
                for(int index=0;index<2;index++){
                    var pos=CitySystem.port(level,index,0);
                    String name=CitySystem.futian(level)?FutianLayout.hive(level.getSeed(),index).name():"Hive "+(index+1);
                    var message=Component.translatable("city.blacklight.hive_location",name,pos.getX(),pos.getY(),pos.getZ(),
                            Component.translatable(data.destroyed(index)?"city.blacklight.hive_inactive":"city.blacklight.hive_active"));
                    c.getSource().sendSuccess(()->message,false);
                }
                return 2;
            }))
            .then(Commands.literal("status").executes(c -> {
                var level = commandLevel(c.getSource());
                if (level == null) return 0;
                var data = CityData.get(level);
                c.getSource().sendSuccess(() -> Component.translatable("city.blacklight.status",
                    Integer.bitCount(data.destroyedMask), Long.bitCount(data.infectedMask)), false);
                return 1;
            }));
        for (String setting : new String[]{"population", "spread", "facade"}) {
            root.then(Commands.literal(setting).requires(s -> s.hasPermission(2))
                .then(Commands.argument("enabled", com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(c -> {
                    var level = commandLevel(c.getSource());
                    if (level == null) return 0;
                    var data = CityData.get(level);
                    boolean enabled = com.mojang.brigadier.arguments.BoolArgumentType.getBool(c, "enabled");
                    if (setting.equals("population")) data.population = enabled;
                    if (setting.equals("spread")) data.spread = enabled;
                    if (setting.equals("facade")) data.facade = enabled;
                    data.setDirty();
                    c.getSource().sendSuccess(() -> Component.literal(setting + " = " + enabled), true);
                    return 1;
                })));
        }
        root.then(Commands.literal("pantry").executes(c->{var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var d=MilitaryCampaignData.get(l);var bread=p.getMainHandItem();int n=bread.getCount();if(p.isCreative()||p.isSpectator()||!bread.is(net.minecraft.world.item.Items.BREAD)||!d.households.provision(DistrictTerritory.cell(p.blockPosition()),n))return 0;bread.shrink(n);p.getInventory().setChanged();d.setDirty();c.getSource().sendSuccess(()->Component.literal("+"+n),false);return n;}));
        root.then(CityPregenerator.command());
        root.then(CrisisDistrict.commands());
        root.then(skirmishCommand());
        root.then(convoyCommand());
        root.then(disasterCommand());
        root.then(logisticsCommand());
        root.then(Commands.literal("interiors").requires(source->source.hasPermission(2)).executes(c->{
            var p=c.getSource().getPlayerOrException();
            int changed=HarborInteriors.refit(p.serverLevel(),p.blockPosition());
            p.sendSystemMessage(Component.translatable("street.blacklight.refit",changed));return changed;
        }));
        root.then(Commands.literal("evacuatecity").executes(c->{
            var player=c.getSource().getPlayerOrException();var l=player.serverLevel();var d=MilitaryCampaignData.get(l);var office=CommandAccess.current(player);
            var signer=d.lines.stream().flatMap(r->r.posts.stream()).filter(p->office!=null&&office.commands(p)&&p.box.closerToCenterThan(player.position(),12)).min(java.util.Comparator.comparingDouble(p->p.box.distToCenterSqr(player.position()))).orElse(null);
            int issued=signer==null?0:d.civil.citywide(d,office,signer,l.getGameTime());player.displayClientMessage(Component.translatable("desk.blacklight.evac_issued",issued),true);return issued;
        }));
        root.then(Commands.literal("grain").executes(c->{
            var player=c.getSource().getPlayerOrException();var stack=player.getMainHandItem();var d=MilitaryCampaignData.get(player.serverLevel());int n=stack.getCount();
            if(player.isCreative()||player.isSpectator()||!stack.is(net.minecraft.world.item.Items.WHEAT)||!d.households.receiveGrain(DistrictTerritory.cell(player.blockPosition()),n))return 0;
            stack.shrink(n);player.getInventory().setChanged();d.setDirty();player.displayClientMessage(Component.translatable("desk.blacklight.grain_received",n),true);return n;
        }));
        root.then(Commands.literal("reliefpad").then(Commands.argument("stand",net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos()).executes(c->{
            var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var at=net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(c,"stand");
            boolean ok=at.closerToCenterThan(p.position(),8)&&ReliefAirfield.register(l,MilitaryCampaignData.get(l),CommandAccess.current(p),at);
            p.displayClientMessage(Component.translatable(ok?"desk.blacklight.stand_ready":"desk.blacklight.stand_refused"),true);return ok?1:0;
        })));
        root.then(Commands.literal("battery").then(Commands.argument("gun",net.minecraft.commands.arguments.EntityArgument.entity()).executes(c->{var p=c.getSource().getPlayerOrException();if(!(net.minecraft.commands.arguments.EntityArgument.getEntity(c,"gun") instanceof com.codex.blacklight.entity.MilitaryVehicle gun)||!gun.fieldEquipment().armed()||gun.distanceToSqr(p)>100||gun.controlLocked()||gun.isVehicle()||gun.playerOwner()!=null&&!p.getUUID().equals(gun.playerOwner()))return 0;
            var l=p.serverLevel();var d=MilitaryCampaignData.get(l);var office=CommandAccess.current(p);if(office==null)return 0;for(var line:d.lines)for(var post:line.posts){if(!office.commands(post)||d.occupied(post.box)||post.retreat>0||post.box.distToCenterSqr(gun.position())>96*96)continue;
                for(var who:post.guards)if(!post.lost.contains(who)&&l.getEntity(who) instanceof com.codex.blacklight.entity.MilitarySoldier soldier&&soldier.faction()==gun.faction()&&soldier.tacticsAvailable()&&soldier.commandRole()==com.codex.blacklight.military.MilitaryRole.TROOPER&&!DistrictTerritory.assigned(d,who)&&!MilitaryHomeSystem.ordered(soldier)&&!MilitaryCampaignSystem.active(soldier)&&!post.company.knows(who)&&!who.equals(office.army().fronts.get(post.id).engineer)&&gun.getBoundingBox().inflate(2).contains(soldier.position())&&soldier.startRiding(gun)){gun.setPlayerOwner(null);gun.getPersistentData().putUUID("BlacklightBatteryPost",post.id);return 1;}}return 0;})));
        var duty=Commands.literal("duty");for(var role:java.util.List.of(ServiceCompany.Duty.LINE,ServiceCompany.Duty.STATION))duty.then(Commands.literal(role==ServiceCompany.Duty.LINE?"ground":"ship").then(Commands.argument("workbench",net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos()).executes(c->{var p=c.getSource().getPlayerOrException();var l=p.serverLevel();var at=net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(c,"workbench");var office=CommandAccess.current(p);var data=MilitaryCampaignData.get(l);boolean ok=false;if(office!=null&&at.closerToCenterThan(p.position(),8))for(var site:data.lines.stream().flatMap(r->r.posts.stream()).sorted(java.util.Comparator.comparingDouble(q->q.box.distSqr(at))).toList())if(ServiceCompany.expand(l,data,office,site,at,role)){ok=true;break;}var msg=Component.translatable(ok?"fleet.blacklight.staffed":"fleet.blacklight.no_crew");p.displayClientMessage(msg,true);return ok?1:0;})));root.then(duty);
        root.then(Commands.literal("duty").then(Commands.literal("release").then(Commands.argument("workbench",net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos()).executes(c->{
            var p=c.getSource().getPlayerOrException();var l=p.serverLevel();
            var bench=net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(c,"workbench");
            var office=CommandAccess.current(p);var data=MilitaryCampaignData.get(l);
            boolean ok=bench.closerToCenterThan(p.position(),8)&&data.lines.stream().flatMap(r->r.posts.stream()).anyMatch(site->ServiceCompany.release(l,data,office,site,bench));
            p.displayClientMessage(Component.translatable(ok?"desk.blacklight.duty_ended":"desk.blacklight.no_bench"),true);return ok?1:0;
        }))));
        event.getDispatcher().register(root);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> logisticsCommand() {
        var node = Commands.literal("logistics");
        node.executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!allowLogisticsQuery(p)) return 0;
            return com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.reportToPlayer(p, "status");
        });
        for (String sub : java.util.List.of("status", "ammo", "bases", "air")) {
            node.then(Commands.literal(sub).executes(c -> {
                var p = c.getSource().getPlayerOrException();
                if (!allowLogisticsQuery(p)) return 0;
                return com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.reportToPlayer(p, sub);
            }));
        }
        node.then(Commands.literal("convoys").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!allowLogisticsQuery(p)) return 0;
            return com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.reportConvoysToPlayer(p);
        }));
        node.then(Commands.literal("wrecks").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!allowLogisticsQuery(p)) return 0;
            return PersistentDisasterSiteLedger.reportWrecksToPlayer(p);
        }));
        com.mojang.brigadier.suggestion.SuggestionProvider<net.minecraft.commands.CommandSourceStack> suggestNodes = (ctx, builder) ->
                net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of(
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_STADIUM_HQ,
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_AIRPORT_MAIN,
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_FORTRESS_BASTION,
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_CVN78_CARRIER,
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_DDG79_DESTROYER,
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD), builder);
        com.mojang.brigadier.suggestion.SuggestionProvider<net.minecraft.commands.CommandSourceStack> suggestModes = (ctx, builder) ->
                net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of("land", "sea", "air"), builder);
        com.mojang.brigadier.suggestion.SuggestionProvider<net.minecraft.commands.CommandSourceStack> suggestPower = (ctx, builder) ->
                net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of("all", "auto", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10"), builder);
        node.then(Commands.literal("dispatch").requires(s -> s.hasPermission(2))
                .then(Commands.argument("nodeId", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestNodes)
                        .executes(c -> dispatchLogisticsCmd(c.getSource(),
                                com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId"), null))
                        .then(Commands.argument("mode", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestModes)
                                .executes(c -> dispatchLogisticsCmd(c.getSource(),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId"),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(c, "mode"))))));
        node.then(Commands.literal("barge").requires(s -> s.hasPermission(2))
                .executes(c -> spawnBargeCmd(c.getSource(), com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_STADIUM_HQ))
                .then(Commands.argument("nodeId", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestNodes)
                        .executes(c -> spawnBargeCmd(c.getSource(),
                                com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId")))));
        node.then(Commands.literal("cookoff").requires(s -> s.hasPermission(2))
                .then(Commands.argument("nodeId", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestNodes).executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    var level = player.serverLevel();
                    String nodeId = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId");
                    if (level.dimension().equals(CITY) && CitySystem.futian(level)) {
                        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level);
                    }
                    boolean ok = com.codex.blacklight.military.logistics.AmmoDepotCookoffSystem
                            .triggerNodeCookoff(level, nodeId);
                    if (ok) com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
                    c.getSource().sendSuccess(() -> Component.literal(ok ? "Ammo cook-off ignited: " + nodeId : "Cook-off refused (unknown/empty/active): " + nodeId), true);
                    return ok ? 1 : 0;
                })));
        node.then(Commands.literal("clear_wrecks").requires(s -> s.hasPermission(2))
                .executes(c -> clearWrecksCmd(c.getSource(), 64))
                .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(4, 512))
                        .executes(c -> clearWrecksCmd(c.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "radius")))));
        node.then(Commands.literal("destroy_node").requires(s -> s.hasPermission(2))
                .then(Commands.argument("nodeId", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestNodes).executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    var level = player.serverLevel();
                    String nodeId = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId");
                    boolean futian = level.dimension().equals(CITY) && CitySystem.futian(level);
                    var ledger = futian
                            ? com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level)
                            : com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
                    if (ledger == null) {
                        c.getSource().sendFailure(Component.translatable("message.blacklight.logistics.no_ledger"));
                        return 0;
                    }
                    boolean ok = ledger.markNodeDestroyed(nodeId, level.getGameTime());
                    if (ok) com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
                    c.getSource().sendSuccess(() -> Component.literal(ok ? "Node destroyed: " + nodeId : "Unknown or already destroyed node: " + nodeId), true);
                    return ok ? 1 : 0;
                })));
        node.then(Commands.literal("restore_node").requires(s -> s.hasPermission(2))
                .then(Commands.argument("nodeId", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestNodes).executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    var level = player.serverLevel();
                    String nodeId = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "nodeId");
                    boolean futian = level.dimension().equals(CITY) && CitySystem.futian(level);
                    var ledger = futian
                            ? com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level)
                            : com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
                    if (ledger == null) {
                        c.getSource().sendFailure(Component.translatable("message.blacklight.logistics.no_ledger"));
                        return 0;
                    }
                    boolean ok = ledger.setNodeOperational(nodeId, true, level.getGameTime());
                    if (ok) com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
                    c.getSource().sendSuccess(() -> Component.literal(ok ? "Node restored: " + nodeId : "Unknown logistics node: " + nodeId), true);
                    return ok ? 1 : 0;
                })));
        node.then(Commands.literal("power")
                .executes(c -> {
                    var p = c.getSource().getPlayerOrException();
                    if (!allowLogisticsQuery(p)) return 0;
                    return CityPowerGridSystem.reportPowerToPlayer(p);
                })
                .then(Commands.literal("auto").requires(s -> s.hasPermission(2))
                        .executes(c -> powerOverrideCmd(c.getSource(), "auto", null)))
                .then(Commands.literal("blackout").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("target", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestPower)
                                .executes(c -> powerOverrideCmd(c.getSource(),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(c, "target"),
                                        UrbanApocalypseRules.PowerState.BLACKOUT))))
                .then(Commands.literal("restore").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("target", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(suggestPower)
                                .executes(c -> powerOverrideCmd(c.getSource(),
                                        com.mojang.brigadier.arguments.StringArgumentType.getString(c, "target"),
                                        UrbanApocalypseRules.PowerState.POWERED)))));
        node.then(Commands.literal("outbreak").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!allowLogisticsQuery(p)) return 0;
            return UrbanOutbreakDeepeningSystem.reportOutbreakToPlayer(p);
        }));
        node.then(Commands.literal("horde_seed").requires(s -> s.hasPermission(2))
                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(4, 48))
                        .executes(c -> {
                            var player = c.getSource().getPlayerOrException();
                            var level = player.serverLevel();
                            int count = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "count");
                            int gy = com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, player.blockPosition());
                            BlockPos anchor = new BlockPos(player.blockPosition().getX(), gy, player.blockPosition().getZ());
                            var bridge = HordeHydrationBridge.get(level);
                            var existing = bridge.pool(CrisisDistrict.sector(anchor));
                            int before = existing == null ? 0 : existing.totalSeeded;
                            var pool = bridge.seedMacroFront(anchor, count, 780);
                            if (pool == null || pool.totalSeeded <= before) {
                                c.getSource().sendFailure(Component.literal("Unable to seed additional macro-horde reserve (sector/pool cap reached)"));
                                return 0;
                            }
                            int added = pool.totalSeeded - before;
                            com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
                            c.getSource().sendSuccess(() -> Component.literal("Seeded +" + added + " macro-horde at "
                                    + pool.anchor.toShortString() + " (Reserve=" + pool.reserve + ", Hydrated=" + pool.hydrated + ")"), true);
                            return 1;
                        })));
        return node;
    }

    private static int spawnBargeCmd(net.minecraft.commands.CommandSourceStack src, String nodeId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = src.getPlayerOrException();
        var level = player.serverLevel();
        boolean futian = level.dimension().equals(CITY) && CitySystem.futian(level);
        var net = futian
                ? com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.get(level)
                : com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.getIfPresent(level);
        var barge = net == null ? null : net.spawnHarborBarge(level, nodeId);
        if (barge == null) {
            src.sendFailure(Component.literal("Unable to launch naval supply barge toward " + nodeId + " (harbor chunk unloaded or shipment cap reached)"));
            return 0;
        }
        com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
        src.sendSuccess(() -> Component.literal("Launched Naval Supply Barge at " + barge.blockPosition().toShortString()
                + " -> " + barge.targetNodeId() + " (HP=" + (int) barge.health() + ")"), true);
        return 1;
    }

    private static int powerOverrideCmd(net.minecraft.commands.CommandSourceStack src, String target,
                                        UrbanApocalypseRules.PowerState state) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = src.getPlayerOrException();
        var level = player.serverLevel();
        if (!level.dimension().equals(CITY) || !CitySystem.futian(level)) {
            src.sendFailure(Component.translatable("message.blacklight.logistics.power_only_futian"));
            return 0;
        }
        var grid = CityPowerGridSystem.get(level);
        if ("all".equalsIgnoreCase(target)) {
            grid.setManualOverride(0, state);
            TheaterSkylineSync.invalidate(level);
            TheaterSkylineSync.syncLevel(level);
            com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
            Component stateLbl = Component.translatable(state == UrbanApocalypseRules.PowerState.BLACKOUT
                    ? "desk.blacklight.power_blackout_tag"
                    : state == UrbanApocalypseRules.PowerState.BROWNOUT
                            ? "desk.blacklight.power_brownout_tag"
                            : "desk.blacklight.power_ok_tag");
            src.sendSuccess(() -> Component.translatable("message.blacklight.logistics.power_override_all", stateLbl), true);
            return 1;
        }
        if ("auto".equalsIgnoreCase(target)) {
            if (state == UrbanApocalypseRules.PowerState.BLACKOUT) {
                src.sendFailure(Component.translatable("message.blacklight.logistics.power_use_auto"));
                return 0;
            }
            grid.setManualOverride(0, null);
            grid.syncOrganicGridStates(level);
            TheaterSkylineSync.invalidate(level);
            TheaterSkylineSync.syncLevel(level);
            com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
            src.sendSuccess(() -> Component.translatable("message.blacklight.logistics.power_auto"), true);
            return 1;
        }
        if (state == null) {
            src.sendFailure(Component.translatable("message.blacklight.logistics.power_expected_auto"));
            return 0;
        }
        int id;
        try {
            id = Integer.parseInt(target);
        } catch (NumberFormatException ex) {
            src.sendFailure(Component.translatable("message.blacklight.logistics.power_expected_target", target));
            return 0;
        }
        if (id < 1 || id > CityPowerGridSystem.DISTRICT_COUNT) {
            src.sendFailure(Component.translatable("message.blacklight.logistics.power_id_range", CityPowerGridSystem.DISTRICT_COUNT));
            return 0;
        }
        grid.setManualOverride(id, state);
        TheaterSkylineSync.invalidate(level);
        TheaterSkylineSync.syncLevel(level);
        com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
        Component stateLbl = Component.translatable(state == UrbanApocalypseRules.PowerState.BLACKOUT
                ? "desk.blacklight.power_blackout_tag"
                : state == UrbanApocalypseRules.PowerState.BROWNOUT
                        ? "desk.blacklight.power_brownout_tag"
                        : "desk.blacklight.power_ok_tag");
        src.sendSuccess(() -> Component.translatable("message.blacklight.logistics.power_override_district", id, stateLbl), true);
        return 1;
    }

    private static int dispatchLogisticsCmd(net.minecraft.commands.CommandSourceStack src, String nodeId, String mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (mode != null && !"land".equalsIgnoreCase(mode) && !"sea".equalsIgnoreCase(mode) && !"air".equalsIgnoreCase(mode)) {
            src.sendFailure(Component.literal("Invalid logistics mode: " + mode + " (expected land|sea|air)"));
            return 0;
        }
        var player = src.getPlayerOrException();
        var level = player.serverLevel();
        boolean futian = level.dimension().equals(CITY) && CitySystem.futian(level);
        var ledger = futian
                ? com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level)
                : com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || ledger.node(nodeId) == null) {
            src.sendFailure(Component.literal("Unknown logistics node in current dimension: " + nodeId));
            return 0;
        }
        var net = com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.get(level);
        var ship = net.dispatchShipment(level, nodeId, mode);
        if (ship == null) {
            src.sendFailure(Component.literal("Unable to dispatch shipment to " + nodeId + " (mode=" + mode + ")"));
            return 0;
        }
        com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
        src.sendSuccess(() -> Component.literal("Dispatched " + ship.corridor.id + " -> " + ship.targetNodeId
                + " (Escort=" + ship.escortTier.name() + ", Cargo=" + ship.totalCargoCount() + ")"), true);
        return 1;
    }

    private static int clearWrecksCmd(net.minecraft.commands.CommandSourceStack src, int radius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = src.getPlayerOrException();
        var ledger = PersistentDisasterSiteLedger.getIfPresent(player.serverLevel());
        int cleared = ledger == null ? 0 : ledger.clearWrecksInRadius(player.serverLevel(), player.blockPosition(), radius);
        com.codex.blacklight.military.logistics.TheaterLogisticsSync.syncPlayerNow(player);
        src.sendSuccess(() -> Component.literal("Cleared " + cleared + " persistent disaster wreck(s) within " + radius + "m"), true);
        return cleared;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> convoyCommand() {
        var node = Commands.literal("convoy").requires(s -> s.hasPermission(2));
        node.then(Commands.literal("start").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            if (!player.isCreative()) {
                c.getSource().sendFailure(Component.translatable("message.blacklight.skirmish_creative_only"));
                return 0;
            }
            var look = player.getLookAngle();
            var horiz = new net.minecraft.world.phys.Vec3(look.x, 0, look.z);
            if (horiz.lengthSqr() < 1e-4) horiz = new net.minecraft.world.phys.Vec3(0, 0, 1);
            horiz = horiz.normalize();
            BlockPos dest = BlockPos.containing(player.position().add(horiz.scale(96.0)));
            boolean watch = com.codex.blacklight.military.MilitaryRtsServer.isBlackwatchCommander(player);
            return com.codex.blacklight.military.ArmoredConvoySystem.launchConvoy(player, player.serverLevel(), dest, watch) ? 1 : 0;
        }));
        node.then(Commands.literal("stop").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            if (!player.isCreative()) {
                c.getSource().sendFailure(Component.translatable("message.blacklight.skirmish_creative_only"));
                return 0;
            }
            boolean stopped = com.codex.blacklight.military.ArmoredConvoySystem.stopConvoy(player.serverLevel());
            if (stopped) {
                player.displayClientMessage(Component.translatable("message.blacklight.convoy.stopped"), true);
            }
            return stopped ? 1 : 0;
        }));
        return node;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> skirmishCommand() {
        var node = Commands.literal("skirmish").requires(s -> s.hasPermission(2));
        for (String preset : java.util.List.of("squad", "company", "armored", "blackwatch")) {
            node.then(Commands.literal(preset).executes(c -> {
                var player = c.getSource().getPlayerOrException();
                if (!player.isCreative()) {
                    c.getSource().sendFailure(Component.translatable("message.blacklight.skirmish_creative_only"));
                    return 0;
                }
                int spawned = spawnSkirmishPreset(player, preset);
                c.getSource().sendSuccess(() -> Component.translatable("message.blacklight.skirmish_spawned", preset, spawned), true);
                return spawned;
            }));
        }
        return node;
    }

    /** Creative+OP instant AI-vs-AI skirmish preset spawner for Director Cam / 斗蛐蛐 / CASEVAC testing (ZERO Survival access). */
    private static int spawnSkirmishPreset(ServerPlayer player, String preset) {
        ServerLevel level = player.serverLevel();
        var look = player.getLookAngle();
        var horiz = new net.minecraft.world.phys.Vec3(look.x, 0, look.z);
        if (horiz.lengthSqr() < 1e-4) horiz = new net.minecraft.world.phys.Vec3(0, 0, 1);
        horiz = horiz.normalize();
        var right = new net.minecraft.world.phys.Vec3(-horiz.z, 0, horiz.x);
        var milBase = player.position().add(horiz.scale(14.0));
        var infBase = player.position().add(horiz.scale(42.0));
        boolean watch = "blackwatch".equals(preset);
        int total = 0;

        int troopers = switch (preset) { case "squad" -> 6; case "company" -> 10; case "armored" -> 6; default -> 8; };
        int heavies = switch (preset) { case "squad" -> 0; case "company" -> 2; case "armored" -> 1; default -> 2; };
        for (int i = 0; i < troopers; i++) {
            var pt = milBase.add(right.scale((i - troopers / 2.0) * 2.1)).add(horiz.scale((i & 1) * -2.0));
            var type = watch ? com.codex.blacklight.registry.ModEntities.BLACKWATCH_SOLDIER.get()
                    : com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get();
            if (spawnSkirmishSoldier(level, type, pt, i == 0)) total++;
        }
        for (int i = 0; i < heavies; i++) {
            var pt = milBase.add(right.scale((i == 0 ? -3.5 : 3.5))).add(horiz.scale(1.5));
            var type = watch ? com.codex.blacklight.registry.ModEntities.BLACKWATCH_HEAVY.get()
                    : com.codex.blacklight.registry.ModEntities.MILITARY_HEAVY.get();
            if (spawnSkirmishSoldier(level, type, pt, false)) total++;
        }
        if ("squad".equals(preset)) {
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_HUMVEE.get(), milBase.add(horiz.scale(-4.0)), null, false)) total++;
        } else if ("company".equals(preset)) {
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_TANK.get(), milBase.add(right.scale(-5.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_APC.get(), milBase.add(right.scale(5.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_TRUCK.get(), milBase.add(horiz.scale(-7.0)),
                    com.codex.blacklight.military.vehicle.FieldEquipment.MEDICAL, false)) total++;
        } else if ("armored".equals(preset)) {
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_TANK.get(), milBase.add(right.scale(-6.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_TANK.get(), milBase.add(right.scale(6.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_APC.get(), milBase.add(right.scale(-12.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_SPG.get(), milBase.add(horiz.scale(-9.0)).add(right.scale(-4.0)), null, false)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.MILITARY_AA.get(), milBase.add(horiz.scale(-9.0)).add(right.scale(4.0)), null, false)) total++;
        } else if ("blackwatch".equals(preset)) {
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.BLACKWATCH_TANK.get(), milBase.add(right.scale(-5.0)), null, true)) total++;
            if (spawnSkirmishVehicle(level, com.codex.blacklight.registry.ModEntities.BLACKWATCH_APC.get(), milBase.add(right.scale(5.0)), null, true)) total++;
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.EncounterEntities.CREATURES.get(com.codex.blacklight.entity.EncounterKind.SUPER_SOLDIER).get(), milBase.add(horiz.scale(3.0)), false)) total++;
        }

        int commons = switch (preset) { case "squad" -> 10; case "company" -> 16; case "armored" -> 14; default -> 14; };
        for (int i = 0; i < commons; i++) {
            var pt = infBase.add(right.scale((i - commons / 2.0) * 1.9)).add(horiz.scale((i % 3) * 2.0));
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.ModEntities.COMMON_INFECTED.get(), pt, false)) total++;
        }
        int hunters = "squad".equals(preset) ? 1 : 2;
        for (int i = 0; i < hunters; i++) {
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.ModEntities.BLACKLIGHT_HUNTER.get(),
                    infBase.add(right.scale((i == 0 ? -4.0 : 4.0))).add(horiz.scale(2.0)), false)) total++;
        }
        if (!"squad".equals(preset)) {
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.EncounterEntities.CREATURES.get(com.codex.blacklight.entity.EncounterKind.JUGGERNAUT).get(),
                    infBase.add(horiz.scale(4.0)), false)) total++;
        }
        if ("armored".equals(preset)) {
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.EncounterEntities.CREATURES.get(com.codex.blacklight.entity.EncounterKind.FLYER).get(),
                    infBase, true)) total++;
            if (spawnSkirmishMob(level, com.codex.blacklight.registry.EncounterEntities.CREATURES.get(com.codex.blacklight.entity.EncounterKind.GOLIATH).get(),
                    infBase.add(horiz.scale(8.0)), false)) total++;
        }
        return total;
    }

    private static boolean spawnSkirmishSoldier(ServerLevel level, net.minecraft.world.entity.EntityType<? extends com.codex.blacklight.entity.MilitarySoldier> type,
                                                net.minecraft.world.phys.Vec3 pos, boolean medic) {
        BlockPos bp = BlockPos.containing(pos);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        int gy = com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, bp);
        var s = type.create(level);
        if (s == null) return false;
        s.moveTo(pos.x, gy, pos.z, 0.0F, 0.0F);
        if (!level.noCollision(s)) return false;
        s.initializeWeapon();
        if (medic) { s.setFieldMedic(true); s.setCivicUniform(2); }
        return level.addFreshEntity(s);
    }

    private static boolean spawnSkirmishVehicle(ServerLevel level, net.minecraft.world.entity.EntityType<? extends com.codex.blacklight.entity.MilitaryVehicle> type,
                                                net.minecraft.world.phys.Vec3 pos, com.codex.blacklight.military.vehicle.FieldEquipment equip, boolean watch) {
        BlockPos bp = BlockPos.containing(pos);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        int gy = com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, bp);
        var v = type.create(level);
        if (v == null) return false;
        v.moveTo(pos.x, gy, pos.z, 0.0F, 0.0F);
        if (!level.noCollision(v)) return false;
        if (equip != null) {
            v.fitEquipment(equip);
            v.loadServiceStock(com.codex.blacklight.military.vehicle.FieldEquipment.CAPACITY);
        }
        v.inventory().issueInitialLoadout();
        if (!level.addFreshEntity(v)) return false;
        v.syncVehicleState();
        var crewType = watch ? com.codex.blacklight.registry.ModEntities.BLACKWATCH_SOLDIER.get()
                : com.codex.blacklight.registry.ModEntities.MILITARY_SOLDIER.get();
        int crewNeed = "truck".equals(v.chassisId()) ? 1 : 2;
        for (int i = 0; i < crewNeed; i++) {
            var c = crewType.create(level);
            if (c != null) {
                c.moveTo(pos.x, gy, pos.z, 0.0F, 0.0F);
                c.initializeWeapon();
                if (level.addFreshEntity(c)) c.startRiding(v, true);
            }
        }
        return true;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> disasterCommand() {
        return Commands.literal("disaster")
                .requires(source -> source.hasPermission(2))
                .executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    if (!player.isCreative()) {
                        player.displayClientMessage(Component.translatable("message.blacklight.skirmish_creative_only"), true);
                        return 0;
                    }
                    int count = UrbanTrafficDisasterSystem.stageInstantDisaster(player.serverLevel(), player);
                    if (count <= 0) {
                        player.displayClientMessage(Component.translatable("message.blacklight.disaster_no_road"), true);
                        return 0;
                    }
                    player.displayClientMessage(Component.translatable("message.blacklight.disaster_staged", count), true);
                    return count;
                });
    }

    private static boolean spawnSkirmishMob(ServerLevel level, net.minecraft.world.entity.EntityType<?> type, net.minecraft.world.phys.Vec3 pos, boolean airborne) {
        BlockPos bp = BlockPos.containing(pos);
        if (!level.hasChunkAt(bp) || !level.getWorldBorder().isWithinBounds(bp)) return false;
        int groundY = com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, bp);
        int gy = airborne ? Math.min(level.getMaxBuildHeight() - 6, groundY + 14) : groundY;
        if (level.isOutsideBuildHeight(new BlockPos(bp.getX(), gy, bp.getZ()))) return false;
        var e = type.create(level);
        if (e == null) return false;
        e.moveTo(pos.x, gy, pos.z, 0.0F, 0.0F);
        if (!level.noCollision(e)) return false;
        return level.addFreshEntity(e);
    }

    private static final java.util.Map<ServerPlayer,PendingTravel> PENDING=new java.util.HashMap<>();
    private static final class PendingTravel {
        final ServerLevel source,target;final BlockPos origin;final net.minecraft.world.phys.Vec3 start;
        final float yaw,pitch;final boolean returning;final long deadline;final String welcome;
        final HydraDestination ticket=new HydraDestination();
        PendingTravel(ServerPlayer p,ServerLevel target,BlockPos origin,float yaw,float pitch,boolean returning,String welcome){
            source=p.serverLevel();this.target=target;this.origin=origin;this.yaw=yaw;this.pitch=pitch;this.returning=returning;
            this.welcome=welcome;
            start=p.position();deadline=p.server.getTickCount()+CityConfig.TRAVEL_TIMEOUT.get()*20L;
        }
    }
    public static int travel(ServerPlayer player) {
        return travel(player,WORLD);
    }
    static int travel(ServerPlayer player,ResourceKey<Level> destination) {
        return travel(player,destination,null,null);
    }
    private static final java.util.Map<String,double[]> LOS_ANGELES_PLACES=java.util.Map.of(
        "downtown",new double[]{-118.2455,34.0561},
        "hollywood",new double[]{-118.3287,34.1016},
        "van_nuys",new double[]{-118.4487,34.1867},
        "lax",new double[]{-118.408930464,33.941541858},
        "venice",new double[]{-118.469517253,33.984993368},
        "san_pedro",new double[]{-118.2923,33.7361});
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> losAngelesCommand(){
        var root=Commands.literal("losangeles").requires(s -> s.hasPermission(2)).executes(c->travelLosAngeles(c.getSource().getPlayerOrException(),"downtown"));
        for(String place:LOS_ANGELES_PLACES.keySet())root.then(Commands.literal(place).executes(c->travelLosAngeles(c.getSource().getPlayerOrException(),place)));
        root.then(Commands.literal("places").executes(c->{c.getSource().sendSuccess(()->Component.translatable("city.blacklight.los_angeles_places"),false);return 1;}));
        return root;
    }
    /** Explicit city selection also works within the atlas and preserves the original-world return. */
    public static int travelToCity(ServerPlayer player,boolean losAngeles) {
        return losAngeles?travelLosAngeles(player,"downtown"):travel(player,WORLD,new BlockPos(670,64,820),"city.blacklight.welcome");
    }
    public static int travelLosAngeles(ServerPlayer player,String place){
        var location=LOS_ANGELES_PLACES.get(place);if(location==null)return 0;
        int x=WorldAtlas.worldX(location[0]),z=WorldAtlas.worldZ(location[1]);
        return travel(player,WORLD,new BlockPos(x,WorldAtlas.ground(x,z)+1,z),"city.blacklight.los_angeles_welcome");
    }
    static int travel(ServerPlayer player,ResourceKey<Level> destination,BlockPos requestedOrigin,String welcome) {
        if (!live(player)||destination==null||HydraTransport.active(player)||player.isPassenger()||player.isSleeping()||!player.isAlive()
                ||com.codex.blacklight.power.BiomassSystem.active(player)
                ||player.getCooldowns().isOnCooldown(CityBlocks.TRANSIT.get())) return 0;
        if(PENDING.containsKey(player))return 0;
        var server=player.getServer();if(server==null)return 0;
        boolean returning=requestedOrigin==null&&(isCity(player.level().dimension())||CrisisDistrict.lab(player.level().dimension()));
        ServerLevel target;BlockPos origin;float yaw,pitch;
        if(returning){
            var tag=player.getPersistentData().getCompound(RETURN);
            var id=ResourceLocation.tryParse(tag.getString("dimension"));
            target=id==null?server.overworld():server.getLevel(ResourceKey.create(Registries.DIMENSION,id));
            if(target==null||isCity(target.dimension()))target=server.overworld();
            origin=tag.contains("x")?BlockPos.containing(tag.getDouble("x"),tag.getDouble("y"),tag.getDouble("z")):target.getSharedSpawnPos();
            yaw=tag.getFloat("yaw");pitch=tag.getFloat("pitch");
        }else{
            target=server.getLevel(destination);
            if(target==null){FieldNotes.record(player, Component.translatable("city.blacklight.unavailable"));return 0;}
            origin=requestedOrigin==null?arrivalOrigin(target):requestedOrigin;yaw=CitySystem.futian(target)?180:0;pitch=0;
        }
        // A bounded asynchronous ticket also supports returns to unloaded original worlds.
        if(PENDING.size()>=16)return 0;
        String arrivalMessage=welcome!=null?welcome:destination.equals(WORLD)?"city.blacklight.welcome":"city.blacklight.legacy_welcome";
        PENDING.put(player,new PendingTravel(player,target,origin,yaw,pitch,returning,arrivalMessage));
        FieldNotes.record(player, Component.translatable("hydra.blacklight.wait"));
        tickTravel(player);return 1;
    }
    private static void cancelTravel(ServerPlayer p){var pending=PENDING.remove(p);if(pending!=null)pending.ticket.release();}
    /** Observes the existing ticket without requesting or generating terrain. */
    static String loadingDiagnostics(ServerPlayer player){
        var pending=PENDING.get(player);
        return pending==null?"idle":pending.target.dimension().location()+" "+pending.origin+" "+pending.ticket.diagnostics();
    }
    private static boolean live(ServerPlayer p){
        return com.codex.blacklight.registry.ModAttachments.available(p)&&p.isAlive()&&p.getServer()!=null
                &&!p.getServer().isStopped()&&p.getServer().isSameThread();
    }
    private static void tickTravel(ServerPlayer p){
        var pending=PENDING.get(p);if(pending==null)return;
        if(!live(p)||p.server.getLevel(pending.target.dimension())!=pending.target||p.serverLevel()!=pending.source||p.position().distanceToSqr(pending.start)>64
                ||p.isPassenger()||p.isSleeping()||HydraTransport.active(p)||com.codex.blacklight.power.BiomassSystem.active(p)){
            cancelTravel(p);return;
        }
        if(p.server.getTickCount()>pending.deadline){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("City arrival timed out: dimension={} origin={} readiness={}",pending.target.dimension().location(),pending.origin,pending.ticket.diagnostics());
            cancelTravel(p);FieldNotes.record(p, Component.translatable("city.blacklight.loading_timeout"));return;
        }
        if(!pending.ticket.prepare(pending.target,pending.origin))return;
        var safe=safePosition(pending.target,pending.origin);
        if(safe==null){
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("City arrival has no safe floor: dimension={} origin={} readiness={}",pending.target.dimension().location(),pending.origin,pending.ticket.diagnostics());
            cancelTravel(p);FieldNotes.record(p, Component.translatable("city.blacklight.no_safe_exit"));return;
        }
        var back=new CompoundTag();back.putString("dimension",p.level().dimension().location().toString());
        back.putDouble("x",p.getX());back.putDouble("y",p.getY());back.putDouble("z",p.getZ());
        back.putFloat("yaw",p.getYRot());back.putFloat("pitch",p.getXRot());
        try{
            p.teleportTo(pending.target,safe.getX()+.5,safe.getY(),safe.getZ()+.5,pending.yaw,pending.pitch);
            if(!live(p)||p.serverLevel()!=pending.target)return; // Hooks may cancel, redirect or invalidate the player.
            if(pending.returning)p.getPersistentData().remove(RETURN);
            else if(!isCity(pending.source.dimension())&&!CrisisDistrict.lab(pending.source.dimension()))p.getPersistentData().put(RETURN,back);
            p.fallDistance=0;p.setDeltaMovement(0,0,0);p.getCooldowns().addCooldown(CityBlocks.TRANSIT.get(),40);
            if(!pending.returning)FieldNotes.record(p, Component.translatable(pending.welcome));
        }finally{cancelTravel(p);}
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){if(event.getEntity() instanceof ServerPlayer p)cancelTravel(p);}
    @SubscribeEvent public static void cloned(PlayerEvent.Clone event){if(event.getOriginal() instanceof ServerPlayer p)cancelTravel(p);}
    @SubscribeEvent public static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event){
        for(var pending:PENDING.values())pending.ticket.release();PENDING.clear();
    }

    public static BlockPos arrivalOrigin(ServerLevel level) {
        return CitySystem.futian(level)?new BlockPos(670,64,820):new BlockPos(26,64,26);
    }

    /** Used only after the hydra's bounded arrival ticket is ready. */
    public static boolean enterFromHydra(ServerPlayer player,BlockPos returnPos) {
        return enterFromHydra(player,returnPos,1.6F);
    }
    public static boolean enterFromHydra(ServerPlayer player,BlockPos returnPos,float bodySize) {
        return transferFromHydra(player,null,returnPos,bodySize);
    }
    /** Only the server's clamping hydra can choose the endpoint; no client coordinates. */
    public static boolean transferFromHydra(ServerPlayer player,com.codex.blacklight.entity.BlacklightHydra sourceHydra,BlockPos returnPos,float bodySize) {
        if(!live(player)||returnPos==null||!Float.isFinite(bodySize)||bodySize<=0||player.isPassenger()||HydraTransport.active(player))return false;
        if(sourceHydra!=null&&(sourceHydra.isRemoved()||!sourceHydra.isAlive()||sourceHydra.level()!=player.level()))return false;
        var source=player.serverLevel();var sourcePosition=player.position();float sourceYaw=player.getYRot(),sourcePitch=player.getXRot();
        var link=sourceHydra==null?null:sourceHydra.link();
        if(link==null&&isCity(player.serverLevel().dimension()))return false;
        var target=player.server.getLevel(link==null?WORLD:link.dimension());if(target==null)return false;
        var origin=link==null?arrivalOrigin(target):link.position();
        var centre=new net.minecraft.world.level.ChunkPos(origin);
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
            if(target.getChunkSource().getChunkNow(centre.x+x,centre.z+z)==null)return false;
        var safe=link==null?arrivalPosition(target,origin,bodySize):safePosition(target,origin);if(safe==null)return false;
        if(!target.areEntitiesLoaded(new net.minecraft.world.level.ChunkPos(safe).toLong())||!target.isPositionEntityTicking(safe))return false;
        com.codex.blacklight.entity.BlacklightHydra carrier=null;
        if(link!=null){
            var entity=target.getEntity(link.endpoint());
            // A destroyed or busy endpoint must not duplicate a connector or steal a passenger.
            if(!(entity instanceof com.codex.blacklight.entity.BlacklightHydra h)||!h.availableForArrival(player))return false;
            carrier=h;
        }
        boolean created=carrier==null,committed=false,moved=false;
        try{
            if(created){
                carrier=com.codex.blacklight.registry.ModEntities.BLACKLIGHT_HYDRA.get().create(target);
                if(carrier==null)return false;
                carrier.setBodySize(bodySize);
                carrier.moveTo(safe.getX()+.5,safe.getY(),safe.getZ()+.5,180,0);carrier.yBodyRot=180;carrier.yHeadRot=180;
                if(!target.addFreshEntity(carrier))return false;
            }
            // Entity-join and dimension hooks are foreign code. Revalidate after
            // each publication boundary before touching player attachments again.
            if(!live(player)||player.serverLevel()!=source||carrier.isRemoved()||!carrier.isAlive())return false;
            if(sourceHydra!=null&&(sourceHydra.isRemoved()||!sourceHydra.isAlive()))return false;
            if(sourceHydra!=null&&created)carrier.connect(player.getUUID(),new HydraLink(source.dimension(),sourceHydra.blockPosition(),sourceHydra.getUUID()));
            player.teleportTo(target,safe.getX()+.5,safe.getY(),safe.getZ()+.5,carrier.getYRot(),0);
            moved=player.serverLevel()==target;
            if(!moved||!live(player)||carrier.isRemoved()||!carrier.isAlive()||!carrier.beginArrival(player))return false;
            if(!live(player)||player.serverLevel()!=target||HydraTransport.carrier(player)!=carrier)return false;
            // Return coordinates are committed only after a real arrival owns the grip.
            if(!isCity(source.dimension())){
                CompoundTag tag=new CompoundTag();tag.putString("dimension",source.dimension().location().toString());
                tag.putDouble("x",returnPos.getX()+.5);tag.putDouble("y",returnPos.getY());tag.putDouble("z",returnPos.getZ()+.5);
                tag.putFloat("yaw",sourceYaw);tag.putFloat("pitch",0);player.getPersistentData().put(RETURN,tag);
            }
            if(sourceHydra!=null&&!sourceHydra.isRemoved())sourceHydra.connect(player.getUUID(),new HydraLink(target.dimension(),carrier.blockPosition(),carrier.getUUID()));
            player.fallDistance=0;player.setDeltaMovement(0,0,0);player.getCooldowns().addCooldown(CityBlocks.TRANSIT.get(),100);
            FieldNotes.record(player, Component.translatable("hydra.blacklight.arrived"));
            committed=true;return true;
        }finally{
            if(!committed){
                if(carrier!=null&&!carrier.isRemoved()){
                    carrier.abortTransport(player);
                    if(created)carrier.discard();
                }
                // Respect a foreign redirect/removal. Only undo our own expected handoff.
                if(moved&&live(player)&&player.serverLevel()==target&&player.server.getLevel(source.dimension())==source)
                    player.teleportTo(source,sourcePosition.x,sourcePosition.y,sourcePosition.z,sourceYaw,sourcePitch);
            }
        }
    }

    /** Keep new permanent gateways separate inside the already prepared 3x3 chunks. */
    public static BlockPos arrivalPosition(ServerLevel level,BlockPos origin,float size){
        if(level==null||origin==null||!Float.isFinite(size))return null;
        double width=1.8*Math.max(1.6,Math.min(2.4,size));
        for(int radius=0;radius<=20;radius+=4)for(int dx=-radius;dx<=radius;dx+=4)for(int dz=-radius;dz<=radius;dz+=4){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            var at=origin.offset(dx,0,dz);
            if(level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4)==null)continue;
            if(!safe(level,at))at=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,at);
            if(!safe(level,at))continue;
            var box=new net.minecraft.world.phys.AABB(at.getX()+.5-width/2,at.getY(),at.getZ()+.5-width/2,
                    at.getX()+.5+width/2,at.getY()+2,at.getZ()+.5+width/2);
            boolean loaded=true;
            for(int x=net.minecraft.util.Mth.floor(box.minX)>>4;x<=net.minecraft.util.Mth.floor(box.maxX)>>4;x++)
                for(int z=net.minecraft.util.Mth.floor(box.minZ)>>4;z<=net.minecraft.util.Mth.floor(box.maxZ)>>4;z++)
                    if(level.getChunkSource().getChunkNow(x,z)==null)loaded=false;
            if(!loaded||!level.noCollision(box))continue;
            if(level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightHydra.class,box.inflate(3,16,3),h->h.isAlive()).isEmpty())return at;
        }
        return null;
    }

    public static BlockPos safePosition(ServerLevel level,BlockPos origin) {
        if(level==null||origin==null||level.getServer().isStopped())return null;
        // Check the saved floor first; if it changed, find nearby ground without destroying blocks.
        for(int radius=0;radius<=8;radius++) for(int dx=-radius;dx<=radius;dx++) for(int dz=-radius;dz<=radius;dz++) {
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            BlockPos p=origin.offset(dx,0,dz);
            if(!level.hasChunkAt(p))continue;
            if(safe(level,p))return p;
            p=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p);
            if(safe(level,p))return p;
        }
        return null;
    }
    private static boolean safe(ServerLevel level,BlockPos p) {
        return level.getWorldBorder().isWithinBounds(p) && p.getY()>level.getMinBuildHeight() && p.getY()+1<level.getMaxBuildHeight()
            && level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
            && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP)
            && !level.getBlockState(p.below()).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
    }
    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone event) {
        var oldData = event.getOriginal().getPersistentData();
        var newData = event.getEntity().getPersistentData();
        if(oldData.contains(RETURN)) newData.put(RETURN,oldData.getCompound(RETURN).copy());
        if(oldData.contains("CivicSandboxStage")) newData.putInt("CivicSandboxStage",oldData.getInt("CivicSandboxStage"));
        if(oldData.contains("CivicSandboxLastBlock")) newData.putLong("CivicSandboxLastBlock",oldData.getLong("CivicSandboxLastBlock"));
        if(oldData.contains("CivicLastBlock")) newData.putLong("CivicLastBlock",oldData.getLong("CivicLastBlock"));
        if(oldData.contains("CivicLegacy")) newData.putBoolean("CivicLegacy",oldData.getBoolean("CivicLegacy"));
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void transitDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        // Ground transit must not trigger suffocation or manufacture adaptation stacks.
        if((HydraTransport.active(p)||p.getPersistentData().contains("BlacklightHydraRescue"))
            &&(event.getSource().is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)||event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FALL)))event.setCanceled(true);
        else if(event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FALL)
            &&p.getPersistentData().getLong("BlacklightHydraLanding")>p.level().getGameTime()){
            event.setCanceled(true);
        }
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST) public static void transitLanding(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event){
        var player=event.getEntity();
        if(!com.codex.blacklight.registry.ModAttachments.available(player)||!player.isAlive()){
            if(player instanceof ServerPlayer p)cancelTravel(p);
            return;
        }
        HydraTransport.place(player);
        if(!(player instanceof ServerPlayer p))return;
        tickTravel(p);
        if(!HydraTransport.active(p)&&p.getData(com.codex.blacklight.registry.ModAttachments.HYDRA_CARRIER)>=0){
            p.setData(com.codex.blacklight.registry.ModAttachments.HYDRA_CARRIER,-1);p.syncData(com.codex.blacklight.registry.ModAttachments.HYDRA_CARRIER);
        }
        if(!HydraTransport.active(p)&&p.getPersistentData().contains("BlacklightHydraRescue")){
            var rescue=p.getPersistentData().getCompound("BlacklightHydraRescue");
            if(rescue.contains("ExpiresAt")&&p.level().getGameTime()>=rescue.getLong("ExpiresAt")){
                p.getPersistentData().remove("BlacklightHydraRescue");
            }else{
                var id=ResourceLocation.tryParse(rescue.getString("Dimension"));
                if(id!=null&&p.level().dimension().location().equals(id)){
                    var safe=safePosition(p.serverLevel(),BlockPos.of(rescue.getLong("Position")));
                    if(safe!=null){
                        p.teleportTo(safe.getX()+.5,safe.getY(),safe.getZ()+.5);p.setDeltaMovement(0,0,0);p.fallDistance=0;
                        p.getPersistentData().remove("BlacklightHydraRescue");
                    }
                }else{
                    p.getPersistentData().remove("BlacklightHydraRescue");
                }
            }
        }
        long until=p.getPersistentData().getLong("BlacklightHydraLanding");
        if(until>0){
            // A stale onGround packet can arrive just after the throw. Require a
            // settled landing rather than consuming protection on that one tick.
            int grounded=p.onGround()?p.getPersistentData().getInt("BlacklightHydraGrounded")+1:0;
            p.getPersistentData().putInt("BlacklightHydraGrounded",grounded);
            if(grounded>=5||p.isInWater()||p.level().getGameTime()>=until){
                p.getPersistentData().remove("BlacklightHydraLanding");p.getPersistentData().remove("BlacklightHydraGrounded");
            }
        }
    }
}
