package com.codex.blacklight.command;

import com.codex.blacklight.combat.AbsorbStyle;
import com.codex.blacklight.power.ClawUpgrade;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.RegisterCommandsEvent;

public final class BlacklightCommands {
    private BlacklightCommands() {
    }

    private static int absorbStyle(CommandSourceStack source,AbsorbStyle selected)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player=source.getPlayerOrException();
        if(selected!=null)selected.select(player);
        var current=AbsorbStyle.read(player);
        source.sendSuccess(()->Component.literal("空手吸收 · "+current.label()+"  /blacklight absorb classic | mixed | dynamic"),false);
        return 1;
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("blacklight")
                .then(Commands.literal("absorb")
                        .executes(ctx->absorbStyle(ctx.getSource(),null))
                        .then(Commands.literal("classic").executes(ctx->absorbStyle(ctx.getSource(),AbsorbStyle.CLASSIC)))
                        .then(Commands.literal("mixed").executes(ctx->absorbStyle(ctx.getSource(),AbsorbStyle.MIXED)))
                        .then(Commands.literal("dynamic").executes(ctx->absorbStyle(ctx.getSource(),AbsorbStyle.DYNAMIC))))
                .then(HiveCommands.commands())
                .then(CompatibilityCommands.commands())
                .then(Commands.literal("movement").executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    var move = com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.MOVEMENT_STATE);
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.blacklight.movement_server",
                            move.mode().name(), move.forwardHeld(), move.sprinting(), player.isSprinting(),
                            player.onGround(), String.format(java.util.Locale.ROOT, "%.3f", player.getDeltaMovement().horizontalDistance())), false);
                    return 1;
                }))
                .then(MilitaryCommands.commands())
                .then(Commands.literal("infect").requires(source -> source.hasPermission(2)).executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
                    state.infect();
                    com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.PLAYER_STATE, state);
                    context.getSource().sendSuccess(() -> Component.translatable("command.blacklight.infected"), false);
                    return 1;
                }))
                .then(Commands.literal("hive_sample").requires(source->source.hasPermission(2)).executes(context->{
                    var p=context.getSource().getPlayerOrException();var hive=com.codex.blacklight.registry.ModEntities.BLACKLIGHT_HIVE.get().create(p.level());
                    if(hive==null)return 0;
                    var pos=net.minecraft.core.BlockPos.containing(p.position().add(p.getLookAngle().multiply(1,0,1).normalize().scale(14)));
                    for(int x=-7;x<=7;x++)for(int z=-7;z<=7;z++)for(int y=0;y<=13;y++)
                        if(!p.level().getBlockState(pos.offset(x,y,z)).isAir()){context.getSource().sendFailure(Component.literal("Hive needs a clear 15 x 15 x 14 site."));return 0;}
                    com.codex.blacklight.world.HiveBuilding.build(p.serverLevel(),pos);
                    hive.moveTo(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5,0,0);p.serverLevel().addFreshEntity(hive);return 1;
                }))
                .then(Commands.literal("evolved_sample").requires(source -> source.hasPermission(2))
                        .executes(context->evolvedSample(context.getSource(),null))
                        .then(Commands.argument("type",StringArgumentType.word())
                                .suggests((context,builder)->net.minecraft.commands.SharedSuggestionProvider.suggest(com.codex.blacklight.infection.EvolvedSamplePreset.keys(),builder))
                                .executes(context->{
                                    var type=com.codex.blacklight.infection.EvolvedSamplePreset.byKey(StringArgumentType.getString(context,"type"));
                                    if(type.isEmpty()){context.getSource().sendFailure(Component.literal("未知进化者类型；可用："+String.join(", ",com.codex.blacklight.infection.EvolvedSamplePreset.keys())));return 0;}
                                    return evolvedSample(context.getSource(),type.get());
                                })))
                .then(Commands.literal("infected_sample").requires(source -> source.hasPermission(2)).executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    var level=player.serverLevel();
                    var zombie=com.codex.blacklight.registry.ModEntities.BLACKLIGHT_HUNTER.get().create(level);
                    if(zombie==null)return 0;
                    var direction=player.getLookAngle().multiply(1,0,1).normalize();
                    var pos=player.position().add(direction.scale(3));
                    zombie.moveTo(pos.x,pos.y,pos.z,player.getYRot()+180,0);
                    zombie.setPersistenceRequired();
                    zombie.setCustomName(Component.literal("黑光感染体 · 重爪"));
                    level.addFreshEntity(zombie);

                    return 1;
                }))
                .then(Commands.literal("grow").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("targets",net.minecraft.commands.arguments.EntityArgument.entities())
                                .then(Commands.argument("minutes",IntegerArgumentType.integer(1,240)).executes(context->{
                                    int minutes=IntegerArgumentType.getInteger(context,"minutes"),grown=0;
                                    for(var target:net.minecraft.commands.arguments.EntityArgument.getEntities(context,"targets"))
                                        if(target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.isAlive()){host.fastForwardTissue(minutes*1200L);grown++;}
                                    int count=grown;
                                    context.getSource().sendSuccess(()->Component.literal("已让 "+count+" 个感染体快进生长 "+minutes+" 分钟。满足吞噬门槛的会在一秒内开始蜕变。"),false);
                                    return count;
                                }))))
                .then(Commands.literal("infect_mob").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("targets",net.minecraft.commands.arguments.EntityArgument.entities()).executes(context->{
                            int infected=0;
                            for(var target:net.minecraft.commands.arguments.EntityArgument.getEntities(context,"targets"))
                                if(target instanceof net.minecraft.world.entity.LivingEntity living
                                        &&com.codex.blacklight.infection.BlacklightInfectionSystem.infect(living,context.getSource().getEntity()))infected++;
                            int count=infected;
                            context.getSource().sendSuccess(()->Component.translatable("command.blacklight.infect_mob",count),false);
                            return count;
                        })))
                .then(Commands.literal("spawn_infected").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("species",StringArgumentType.word())
                                .suggests((context,builder)->net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        new String[]{"zombie","skeleton","creeper","cow","pig","sheep","wolf","spider","warden","iron_golem","wither","ender_dragon"},builder))
                                .executes(context->spawnInfected(context.getSource(),StringArgumentType.getString(context,"species"),null))
                                .then(Commands.argument("position",net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3())
                                        .executes(context->spawnInfected(context.getSource(),StringArgumentType.getString(context,"species"),
                                                net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(context,"position"))))))
                .then(Commands.literal("spawn_supreme_hunter").requires(source -> source.hasPermission(2)).executes(context->{
                    var p=context.getSource().getPlayerOrException();
                    var at=p.position().add(p.getLookAngle().multiply(1,0,1).normalize().scale(12));
                    var boss=com.codex.blacklight.entity.SupremeHunterRewards.summon(p.serverLevel(),at,p);
                    if(boss==null){context.getSource().sendFailure(Component.translatable("command.blacklight.supreme_hunter_no_room"));return 0;}
                    context.getSource().sendSuccess(()->Component.translatable("command.blacklight.supreme_hunter_spawned"),false);return 1;
                }))
                .then(Commands.literal("form").requires(source -> source.hasPermission(2)).then(Commands.argument("id", StringArgumentType.word())
                        .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                new String[]{"none", "claws", "hammerfists", "blade", "whipfist", "muscle_mass", "backspines", "tendrils"}, builder))
                        .executes(context -> {
                            String id = StringArgumentType.getString(context, "id");
                            var form = com.codex.blacklight.power.PowerForm.byId(id);
                            if (!form.id().equals(id)) return 0;
                            return com.codex.blacklight.power.PowerFormSystem.select(context.getSource().getPlayerOrException(), form, true) ? 1 : 0;
                        })))
                .then(Commands.literal("status").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
                    context.getSource().sendSuccess(() -> Component.literal(
                                    "infected=" + state.isInfected() +
                                    " mode=" + (state.isPrototypeMode() ? "prototype" : "vanilla") +
                                    " biomass=" + state.biomassBalance() +
                                    " EP=" + state.getEvolutionPoints() +
                                    " power=" + state.getActivePower().id()), false);
                    return 1;
                }))
                .then(Commands.literal("grant_ep").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 100000))
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
                                    int amount = IntegerArgumentType.getInteger(context, "amount");
                                    state.addEvolutionPoints(amount);
                                    sync(player, state);
                                    context.getSource().sendSuccess(() -> Component.literal(
                                            "已获得 " + amount + " EP"), false);
                                    return amount;
                                })))
                .then(Commands.literal("unlock_all").requires(source -> source.hasPermission(2)).executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    unlockAll(player);
                    context.getSource().sendSuccess(() -> Component.literal("已解锁全部形态、技能、成长和器官，并补足 EP"), false);
                    return 1;
                }))
                .then(Commands.literal("claw_upgrade").requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word()).executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
                            String id = StringArgumentType.getString(context, "id");
                            ClawUpgrade upgrade = ClawUpgrade.byId(id);
                            if (upgrade == null) {
                                context.getSource().sendFailure(Component.literal(
                                        "未知升级；可用：range, damage, dashing_slice, pounce"));
                                return 0;
                            }
                            if (!state.buyClawUpgrade(upgrade)) {
                                context.getSource().sendFailure(Component.literal(
                                        "无法购买 " + id + "（需要 " + upgrade.epCost() + " EP，或已经拥有）"));
                                return 0;
                            }
                            sync(player, state);
                            context.getSource().sendSuccess(() -> Component.literal(
                                    "已解锁利爪升级：" + id), false);
                            return 1;
                        })))
                .then(Commands.literal("ally")
                        .then(Commands.argument("target", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(context -> {
                                    ServerPlayer self = context.getSource().getPlayerOrException();
                                    ServerPlayer target = net.minecraft.commands.arguments.EntityArgument.getPlayer(context, "target");
                                    if (self == target) {
                                        context.getSource().sendFailure(Component.translatable("command.blacklight.ally_self"));
                                        return 0;
                                    }
                                    var data = com.codex.blacklight.world.BlacklightAllyData.get(self.serverLevel());
                                    var outcome = data.requestOrAccept(self.getUUID(), target.getUUID(), self.level().getGameTime());
                                    switch (outcome) {
                                        case ALREADY_ALLIED -> context.getSource().sendSuccess(() -> Component.translatable("command.blacklight.ally_already", target.getDisplayName()), false);
                                        case INVITED -> {
                                            context.getSource().sendSuccess(() -> Component.translatable("command.blacklight.ally_invited", target.getDisplayName()), false);
                                            target.sendSystemMessage(Component.translatable("command.blacklight.ally_received", self.getDisplayName(), self.getGameProfile().getName()));
                                        }
                                        case ALLIED -> {
                                            context.getSource().sendSuccess(() -> Component.translatable("command.blacklight.ally_formed", target.getDisplayName()), false);
                                            target.sendSystemMessage(Component.translatable("command.blacklight.ally_formed", self.getDisplayName()));
                                        }
                                    }
                                    return 1;
                                })))
                .then(Commands.literal("unally")
                        .then(Commands.argument("target", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(context -> {
                                    ServerPlayer self = context.getSource().getPlayerOrException();
                                    ServerPlayer target = net.minecraft.commands.arguments.EntityArgument.getPlayer(context, "target");
                                    var data = com.codex.blacklight.world.BlacklightAllyData.get(self.serverLevel());
                                    if (!data.unally(self.getUUID(), target.getUUID())) {
                                        context.getSource().sendFailure(Component.translatable("command.blacklight.unally_none", target.getDisplayName()));
                                        return 0;
                                    }
                                    context.getSource().sendSuccess(() -> Component.translatable("command.blacklight.unally_done", target.getDisplayName()), false);
                                    target.sendSystemMessage(Component.translatable("command.blacklight.unally_notice", self.getDisplayName()));
                                    return 1;
                                })))
                .then(Commands.literal("allies").executes(context -> {
                    ServerPlayer self = context.getSource().getPlayerOrException();
                    var allies = com.codex.blacklight.world.BlacklightAllyData.get(self.serverLevel()).alliesOf(self.getUUID());
                    String names = allies.isEmpty() ? "-" : allies.stream()
                            .map(id -> {
                                var online = self.server.getPlayerList().getPlayer(id);
                                return online != null ? online.getGameProfile().getName() : id.toString().substring(0, 8);
                            }).collect(java.util.stream.Collectors.joining(", "));
                    context.getSource().sendSuccess(() -> Component.translatable(
                            "command.blacklight.allies_summary",
                            names,
                            com.codex.blacklight.config.MultiplayerConfig.pvpConsumeEnabled() ? "ON" : "OFF",
                            (int) Math.round(com.codex.blacklight.config.MultiplayerConfig.pvpConsumeHealthFraction() * 100.0),
                            (int) Math.round(com.codex.blacklight.config.MultiplayerConfig.pvpConsumeEpStealFraction() * 100.0),
                            com.codex.blacklight.config.MultiplayerConfig.pvpConsumeSurgeDurationTicks() / 20), false);
                    return 1;
                })));
    }

    /** Same operator-only unlock route as the 1.21.1 branch. */
    private static void unlockAll(ServerPlayer player) {
        BlacklightState state = ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if (!state.isInfected()) state.infect();
        state.setPrototypeMode(true);
        state.addEvolutionPoints(Integer.MAX_VALUE);
        for (var form : com.codex.blacklight.power.PowerForm.values())
            if (form != com.codex.blacklight.power.PowerForm.NONE && com.codex.blacklight.power.PowerFormSystem.supported(form)) state.unlock(form);
        ModAttachments.setData(player,ModAttachments.EVOLUTION_MILESTONES,
                ModAttachments.getData(player, ModAttachments.EVOLUTION_MILESTONES).grant(com.codex.blacklight.state.EvolutionMilestones.PERCENT));
        for (int pass = 0; pass < 6; pass++) {
            for (var claw : ClawUpgrade.values()) state.buyClawUpgrade(claw);
            for (var move : com.codex.blacklight.power.MovementUpgrade.values()) state.buyMovementUpgrade(move);
            for (var skill : com.codex.blacklight.power.CombatSkill.values()) state.buyCombatSkill(skill);
            state.addEvolutionPoints(Integer.MAX_VALUE);
        }
        sync(player, state);
        for (int pass = 0; pass < 6; pass++) {
            for (var growth : com.codex.blacklight.power.GrowthUpgrade.values())
                com.codex.blacklight.power.UpgradeSystem.purchase(player, growth.id);
            for (var core : com.codex.blacklight.infection.TissueCore.values())
                com.codex.blacklight.power.UpgradeSystem.purchase(player, core.id);
            state = ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
            state.addEvolutionPoints(Integer.MAX_VALUE);
            sync(player, state);
        }
        var evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION).copy();
        evo.setStage(com.codex.blacklight.apex.ApexWorldData.MAX_STAGE);
        evo.setWorldEpoch(com.codex.blacklight.apex.ApexWorldData.get(player.server).worldEpoch());
        ModAttachments.setData(player, ModAttachments.APEX_EVOLUTION, evo);
        ModAttachments.syncData(player, ModAttachments.APEX_EVOLUTION);
        com.codex.blacklight.apex.ApexService.syncPlayer(player);
    }

    private static void sync(ServerPlayer player, BlacklightState state) {
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.PLAYER_STATE, state);
    }

    private static int evolvedSample(CommandSourceStack source,com.codex.blacklight.infection.EvolvedArchetype archetype) throws com.mojang.brigadier.exceptions.CommandSyntaxException{
        var player=source.getPlayerOrException();var level=player.serverLevel();
        var host=com.codex.blacklight.infection.EvolvedSamplePreset.matureHost(level,archetype);
        if(host==null)return 0;
        var pos=player.position().add(player.getLookAngle().multiply(1,0,1).normalize().scale(8));host.moveTo(pos.x,pos.y,pos.z,player.getYRot()+180,0);
        if(!level.noCollision(host,host.getBoundingBox())||!level.addFreshEntity(host)){source.sendFailure(Component.literal("这里空间不足，进化者样本未生成。"));return 0;}
        // Metamorphosis assigns the selected archetype's real name.
        host.setPersistenceRequired();
        if(!host.beginEvolvedMetamorphosis()){host.discard();source.sendFailure(Component.literal("这里没有完整蜕变所需空间。"));return 0;}
        source.sendSuccess(()->Component.literal("已生成预置成熟器官的试玩样本，开始十秒蜕变。自然进化仍需满足真实吞噬门槛。"),false);return 1;
    }

    private static int spawnInfected(CommandSourceStack source,String species,net.minecraft.world.phys.Vec3 requested){
        var id=net.minecraft.resources.ResourceLocation.tryParse(species);
        var registry=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE;
        if(id==null||!id.getNamespace().equals("minecraft")||!registry.containsKey(id)){
            source.sendFailure(Component.translatable("command.blacklight.infected_unknown",species));return 0;
        }
        var original=registry.get(id).create(source.getLevel());
        if(!(original instanceof net.minecraft.world.entity.Mob mob)){
            source.sendFailure(Component.translatable("command.blacklight.infected_unknown",species));return 0;
        }
        var infected=com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(source.getLevel());
        if(infected==null)return 0;
        infected.inherit(mob);
        var facing=net.minecraft.world.phys.Vec3.directionFromRotation(0,source.getRotation().y);
        var pos=requested!=null?requested:source.getPosition().add(facing.scale(infected.giantBoss()?48:4));
        infected.moveTo(pos.x,pos.y,pos.z,source.getRotation().y+180,0);
        infected.yBodyRot=infected.getYRot();infected.yHeadRot=infected.getYRot();
        var bounds=infected.evolutionVisualBounds(0);
        var areaMin=net.minecraft.core.BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ);
        var areaMax=net.minecraft.core.BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ);
        if(bounds.minY<source.getLevel().getMinBuildHeight()||bounds.maxY>source.getLevel().getMaxBuildHeight()
                ||!source.getLevel().getWorldBorder().isWithinBounds(bounds)
                ||!source.getLevel().hasChunksAt(areaMin,areaMax)
                ||infected.evolutionCollisionBoxes(0).stream().anyMatch(box->!source.getLevel().noCollision(infected,box))){
            source.sendFailure(Component.translatable("command.blacklight.infected_blocked"));return 0;
        }
        if(!source.getLevel().addFreshEntity(infected))return 0;
        source.sendSuccess(()->Component.translatable("command.blacklight.infected_spawned",mob.getType().getDescription()),false);
        return 1;
    }
}
