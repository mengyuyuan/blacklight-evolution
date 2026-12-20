package com.codex.blacklight.world;

import com.codex.blacklight.power.GrowthSystem;
import com.codex.blacklight.registry.ModItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

public final class SurvivalGuide {
    private SurvivalGuide() {}
    private static final String WIKI_URL = "https://prototype.qibusu.com/wiki";
    static final String REPLAY_GREENE = "BlacklightGoddessReplay";
    private static final String[] SITES = {"on_research_station_maps", "lost_convoy", "mother_plaza", "dispatch_intersection"};

    @SubscribeEvent public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BossSiteData.get(player.server.overworld()).deliver(player);
        if(done(player,"greene_outbreak"))com.codex.blacklight.combat.PlayerGazeField.inherit(player);
        if (!done(player, "root")) {
            GrowthSystem.award(player, "root");
        }
        com.codex.blacklight.apex.ApexService.onPlayerLogin(player);
    }
    @SubscribeEvent public static void outbreak(net.minecraftforge.event.TickEvent.PlayerTickEvent event){
        if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        if (!(event.player instanceof ServerPlayer player) || player.tickCount % 20 != 0 || player.isSpectator()) return;
        deliverManual(player);
        if (player.level().dimension() == com.codex.blacklight.city.CityTravel.WORLD
                && done(player, "plaza_cleared")) GreeneOutbreak.update(player);
    }

    private static final String ISSUED = "BlacklightManualIssued";
    private static final String CONFIRMED = "BlacklightManualConfirmed";

    static boolean manualDue(CompoundTag saved) {
        // 1.30 issued the book inside the login event. Custom Starting Gear could then
        // clear the inventory without clearing the receipt. Recheck only affected saves.
        return !saved.getBoolean(ISSUED)
                || (!saved.getBoolean(CONFIRMED) && saved.getBoolean("csg:receivedInventory"));
    }

    private static boolean hasManual(Container inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(ModItems.SURVIVAL_MANUAL.get())) return true;
        }
        return false;
    }

    // Run after login kits on the existing one-second player tick. Leave a full bag
    // alone and retry on the next check, including across death or a reconnect.
    private static void deliverManual(ServerPlayer player) {
        if (player instanceof FakePlayer || player.connection == null || !player.isAlive()) return;
        var data = player.getPersistentData();
        var saved = data.getCompound(Player.PERSISTED_NBT_TAG);
        if (!manualDue(saved)) return;
        var inventory = player.getInventory();
        if (!hasManual(inventory) && !hasManual(player.getEnderChestInventory())) {
            if (inventory.getFreeSlot() < 0) {
                if (player.tickCount == 20) player.sendSystemMessage(Component.translatable("message.blacklight.manual_full"));
                return;
            }
            inventory.add(new ItemStack(ModItems.SURVIVAL_MANUAL.get()));
            if (!hasManual(inventory)) return;
        }
        saved.putBoolean(ISSUED, true);
        saved.putBoolean(CONFIRMED, true);
        data.put(Player.PERSISTED_NBT_TAG, saved);
    }

    public static boolean followingGreene(ServerPlayer player) {
        return !done(player,"greene_outbreak")
                || player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getBoolean(REPLAY_GREENE);
    }
    /** Old victories did not record the extraction. The player can explicitly revisit the den. */
    public static void revisitGreene(ServerPlayer player) {
        if (!player.isShiftKeyDown() || player.isSpectator() || player.serverLevel().dimension()!=com.codex.blacklight.city.CityTravel.WORLD
                || !done(player,"plaza_cleared") || !done(player,"greene_outbreak") || BossSiteData.headConfirmed(player)) return;
        var saved=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        saved.putBoolean(REPLAY_GREENE,true);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
    }
    @SubscribeEvent public static void captive(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent event){
        if(event.getEntity() instanceof net.minecraft.world.entity.Mob mob && !mob.level().isClientSide){
            // Only a boss's marked captives need these routines. Ordinary spawns
            // should never have to load either encounter's AI on their first tick.
            var data=mob.getPersistentData();
            if(data.hasUUID("GreeneMoltOwner"))com.codex.blacklight.combat.GreeneMolt.orphanCheck(mob);
            if(data.contains("GoddessReleaseAt"))com.codex.blacklight.combat.GoddessAttacks.releaseBrood(mob);
            if(data.getBoolean("GreeneBroodFall")){
                mob.fallDistance=0;
                if(mob.onGround())data.remove("GreeneBroodFall");
            }
        }
    }
    public static boolean done(ServerPlayer player, String name) {
        var advancement = player.server.getAdvancements().getAdvancement(new ResourceLocation("blacklight", name));
        return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone();
    }
    private static Component introduction() {
        return Component.translatable("message.blacklight.survival_start", Component.keybind("key.advancements"));
    }
    public static Component consumeHint() {
        return Component.translatable("message.blacklight.awakening_guide", Component.keybind("key.blacklight.prototype_mode"),
                Component.keybind("key.blacklight.grab"), Component.keybind("key.use"));
    }
    public static void remember(ServerPlayer player, String site, BlockPos pos) {
        var data = player.getPersistentData();
        var saved = data.getCompound(Player.PERSISTED_NBT_TAG);
        saved.putLong("blacklight_" + site, pos.asLong());
        saved.putString("blacklight_" + site + "_dimension", player.level().dimension().location().toString());
        data.put(Player.PERSISTED_NBT_TAG, saved);
    }
    private static Component destination(ServerPlayer player, String site, BlockPos pos) {
        var saved=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        String dimension=saved.getString("blacklight_"+site+"_dimension");
        boolean city=dimension.equals("blacklight:world") || dimension.equals("blacklight:city");
        if(city && site.equals("mother_plaza")){
            int column=net.minecraft.util.Mth.clamp(pos.getX()/480,0,2);
            int row=net.minecraft.util.Mth.clamp(pos.getZ()/411,0,2);
            return Component.translatable("survival.blacklight.plaza_search",
                    Component.translatable("survival.blacklight.sector."+(row*3+column)));
        } else {
            return Component.translatable(city ? "book.blacklight.notes.city_site" : "survival.blacklight.destination",
                    Component.translatable("survival.blacklight.map."+site),pos.getX(),pos.getZ());
        }
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("wiki").executes(ctx -> {
            var link = Component.literal(WIKI_URL).withStyle(style -> style
                    .withColor(ChatFormatting.AQUA).withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, WIKI_URL)));
            ctx.getSource().sendSystemMessage(Component.translatable("survival.blacklight.wiki", link));
            return 1;
        }));
        event.getDispatcher().register(Commands.literal("blacklightguide").executes(ctx -> {
            var player = ctx.getSource().getPlayerOrException();
            FieldNotes.open(player, false);
            return 1;
        }));
        event.getDispatcher().register(Commands.literal("blacklight")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("apex")
                        .then(Commands.literal("status").executes(ctx -> {
                            var d = com.codex.blacklight.apex.ApexWorldData.get(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "[Blacklight Apex] active=" + d.active() + " stage=" + d.stage()
                                            + " skyOverride=" + d.skyOverride() + " effectiveSky=" + d.effectiveSkyStage()
                                            + " growthSpeed=" + d.effectiveGrowthSpeed() + "x"
                                            + " tissueSpeed=" + d.tissueGrowthMultiplier() + "x"
                                            + " ecoMass=" + d.ecosystemGeneMass()), false);
                            return 1;
                        }))
                        .then(Commands.literal("intro").executes(ctx -> {
                            var player = ctx.getSource().getPlayerOrException();
                            com.codex.blacklight.apex.ApexService.triggerIntro(player, true);
                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Opening sequence retriggered"), false);
                            return 1;
                        }))
                        .then(Commands.literal("activate").executes(ctx -> {
                            var srv = ctx.getSource().getServer();
                            var d = com.codex.blacklight.apex.ApexWorldData.get(srv);
                            d.activate(srv.overworld().getGameTime(), 1);
                            com.codex.blacklight.infection.WorldOutbreakSystem.startRemoteOutbreak(ctx.getSource().getLevel());
                            com.codex.blacklight.apex.ApexService.broadcastWorld(srv, true, true);
                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Activated at Stage " + d.stage()), true);
                            return 1;
                        }))
                        .then(Commands.literal("stage")
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, com.codex.blacklight.apex.ApexWorldData.MAX_STAGE))
                                        .executes(ctx -> {
                                            int lv = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level");
                                            var srv = ctx.getSource().getServer();
                                            var d = com.codex.blacklight.apex.ApexWorldData.get(srv);
                                            d.setStage(lv, srv.overworld().getGameTime());
                                            for (ServerPlayer sp : srv.getPlayerList().getPlayers()) {
                                                var evo = com.codex.blacklight.registry.ModAttachments.getData(sp, com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION).copy();
                                                evo.setStage(lv);
                                                com.codex.blacklight.registry.ModAttachments.setData(sp, com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION, evo);
                                                com.codex.blacklight.apex.ApexService.syncPlayer(sp);
                                            }
                                            if (d.active()) com.codex.blacklight.infection.WorldOutbreakSystem.startRemoteOutbreak(ctx.getSource().getLevel());
                                            com.codex.blacklight.apex.ApexService.broadcastWorld(srv, true, false);
                                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] stage=" + d.stage() + " effectiveSky=" + d.effectiveSkyStage()), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("sky")
                                .then(Commands.literal("auto").executes(ctx -> {
                                    var srv = ctx.getSource().getServer();
                                    var d = com.codex.blacklight.apex.ApexWorldData.get(srv);
                                    d.setSkyOverride(-1);
                                    com.codex.blacklight.apex.ApexService.broadcastWorld(srv, true, false);
                                    ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] sky=auto (effective=" + d.effectiveSkyStage() + ")"), true);
                                    return 1;
                                }))
                                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, com.codex.blacklight.apex.ApexWorldData.MAX_STAGE))
                                        .executes(ctx -> {
                                            int lv = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "level");
                                            var srv = ctx.getSource().getServer();
                                            var d = com.codex.blacklight.apex.ApexWorldData.get(srv);
                                            d.setSkyOverride(lv);
                                            com.codex.blacklight.apex.ApexService.broadcastWorld(srv, true, false);
                                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] skyOverride=" + d.skyOverride()), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("domain").executes(ctx -> {
                            var player = ctx.getSource().getPlayerOrException();
                            int count = com.codex.blacklight.apex.ApexDomainPulse.trigger(player, true);
                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Domain Pulse affected " + count + " targets"), true);
                            return 1;
                        }))
                        .then(Commands.literal("speed")
                                .then(Commands.literal("auto").executes(ctx -> {
                                    var d = com.codex.blacklight.apex.ApexWorldData.get(ctx.getSource().getServer());
                                    d.setGrowthSpeedOverride(0);
                                    ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] growthSpeed=auto (" + d.effectiveGrowthSpeed() + "x)"), true);
                                    return 1;
                                }))
                                .then(Commands.argument("multiplier", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, com.codex.blacklight.apex.ApexWorldData.MAX_GROWTH_SPEED))
                                        .executes(ctx -> {
                                            int m = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "multiplier");
                                            var d = com.codex.blacklight.apex.ApexWorldData.get(ctx.getSource().getServer());
                                            d.setGrowthSpeedOverride(m);
                                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] growthSpeed=" + d.effectiveGrowthSpeed() + "x"), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("advance")
                                .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 600))
                                        .executes(ctx -> {
                                            int sec = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds");
                                            int placed = com.codex.blacklight.infection.BuildingInfectionSystem.fastForward(ctx.getSource().getLevel(), sec);
                                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Fast-forwarded buildings & wave by " + sec + "s (" + placed + " blocks)"), true);
                                            return placed;
                                        })))
                        .then(Commands.literal("surge").executes(ctx -> {
                            var player = ctx.getSource().getPlayerOrException();
                            var level = ctx.getSource().getLevel();
                            var srv = ctx.getSource().getServer();
                            var d = com.codex.blacklight.apex.ApexWorldData.get(srv);
                            if (!d.active()) {
                                d.activate(srv.overworld().getGameTime(), 1);
                                com.codex.blacklight.apex.ApexService.broadcastWorld(srv, true, false);
                            }
                            com.codex.blacklight.infection.WorldOutbreakSystem.release(level, player.blockPosition());
                            com.codex.blacklight.apex.ApexTerrainSpread.seedWave(level, player.blockPosition());
                            int n = com.codex.blacklight.apex.ApexTerrainSpread.stepWave(level, 80);
                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Biomass tide surged! Converted " + n + " blocks (wave active at " + d.effectiveGrowthSpeed() + "x)"), true);
                            return n;
                        }))
                        .then(Commands.literal("reset").executes(ctx -> {
                            var srv = ctx.getSource().getServer();
                            var worldData = com.codex.blacklight.apex.ApexWorldData.get(srv);
                            worldData.reset();
                            long epoch = worldData.worldEpoch();
                            for (ServerPlayer sp : srv.getPlayerList().getPlayers()) {
                                if (sp instanceof net.minecraftforge.common.util.FakePlayer || sp.connection == null) continue;
                                var old = com.codex.blacklight.registry.ModAttachments.getData(sp, com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION);
                                var reset = new com.codex.blacklight.apex.ApexEvolutionState(
                                        old.introResolved(), 0, 0, 0, 0, 0, java.util.Map.of(), 0L, 0L, epoch);
                                com.codex.blacklight.registry.ModAttachments.setData(sp, com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION, reset);
                                com.codex.blacklight.apex.ApexService.syncPlayer(sp);
                            }
                            com.codex.blacklight.apex.ApexService.broadcastWorld(srv, false, false);
                            ctx.getSource().sendSuccess(() -> Component.literal("[Blacklight Apex] Reset to inactive"), true);
                            return 1;
                        })))
                .then(Commands.literal("tuning")
                        .then(Commands.argument("spawn", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0D, 5.0D))
                                .then(Commands.argument("chance", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0D, 5.0D))
                                        .then(Commands.argument("speed", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0D, 5.0D))
                                                .executes(ctx -> {
                                                    var srv = ctx.getSource().getServer();
                                                    int spawnPct = (int) Math.round(com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "spawn") * 100.0D);
                                                    int chancePct = (int) Math.round(com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "chance") * 100.0D);
                                                    int speedPct = (int) Math.round(com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "speed") * 100.0D);
                                                    var d = com.codex.blacklight.infection.OutbreakData.get(srv);
                                                    d.setTuning(spawnPct, chancePct, speedPct);
                                                    var sync = new com.codex.blacklight.network.OutbreakTuningPayloads.SyncOutbreakTuningPayload(
                                                            d.spawnRatePercent(), d.infectionChancePercent(), d.infectionSpeedPercent());
                                                    for (ServerPlayer sp : srv.getPlayerList().getPlayers()) {
                                                        com.codex.blacklight.forge.PacketDistributor.sendToPlayer(sp, sync);
                                                    }
                                                    ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                                                            "[Blacklight Tuning] spawn=%.1fx chance=%.1fx speed=%.1fx",
                                                            d.spawnRateMultiplier(), d.infectionChanceMultiplier(), d.infectionSpeedMultiplier())), true);
                                                    return 1;
                                                }))))));
    }
    static java.util.List<Component> currentLeads(ServerPlayer player) {
        var pages = new java.util.ArrayList<Component>();
        Component next;
        if (!com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE).isInfected()) {
            next = done(player, "sealed_sample") ? Component.translatable("advancement.blacklight.sealed_sample.desc")
                    : done(player, "research_station") ? Component.translatable("survival.blacklight.cold_storage") : introduction();
        } else if (!followingGreene(player)) next=Component.translatable("survival.blacklight.journal.greene_defeated");
        else if (done(player,"plaza_cleared")) next=Component.translatable("survival.blacklight.journal.mother_core");
        else if (done(player,"bloodtox_starter")) next=Component.translatable("survival.blacklight.journal.bloodtox_starter");
        else if (done(player,"convoy_cleared")) next=Component.translatable("survival.blacklight.after_convoy");
        else if (done(player,"containment_decoder")) next=Component.translatable("survival.blacklight.journal.containment_decoder");
        else if (done(player,"evolved_ganglion")) next=Component.translatable("survival.blacklight.journal.evolved_ganglion");
        else if (!done(player, "first_consume")) next = consumeHint();
        else if (!done(player, "first_evolution")) next = Component.translatable("survival.blacklight.upgrade", Component.keybind("key.blacklight.upgrades"));
        else next = Component.translatable("survival.blacklight.branch");
        pages.add(next);
        var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        for (String site : SITES) if (saved.contains("blacklight_" + site))
            pages.add(destination(player, site, BlockPos.of(saved.getLong("blacklight_" + site))));
        return pages;
    }
}
