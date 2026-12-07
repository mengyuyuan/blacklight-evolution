package com.codex.blacklight.client;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Opt-in 1.2.0 trailer live-camera recorder for Forge 1.20.1 (-PrecordPromoForge=true).
 * Records 2 dynamic camera-orbit scenes (5 Apex Chimeras + 342m Colossus Leviathan) at 1280x720@30fps.
 * Excluded from all production JARs.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class BlacklightForgePromoRecorder {

    private static final boolean ENABLED = Boolean.getBoolean("blacklight.recordPromoForge");
    private static final Path OUT_ROOT = Path.of("D:\\Blacklight-Promo-Work\\raw_frames");
    private static final String WORLD = "BlacklightPromoForge_" + System.currentTimeMillis();
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;

    private static boolean creating;
    private static volatile boolean setupStarted;
    private static volatile boolean chimerasReady;
    private static volatile boolean colossusReady;
    private static volatile boolean finished;
    private static volatile boolean stoppingClient;
    private static volatile int tick = -1;
    private static volatile String activeScene = "";

    private static volatile Vec3 activeCamPos;
    private static volatile Vec3 activeLookAt;
    private static volatile double activeFov = 76.0D;

    private static final List<Mob> ACTIVE_ENTITIES = new ArrayList<>();
    private static final Map<String, AtomicInteger> SCENE_COUNTERS = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "promo-forge-png");
        t.setDaemon(true);
        return t;
    });
    private static long lastCaptureNs = 0L;

    private BlacklightForgePromoRecorder() {}

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !ENABLED || finished) return;
        Minecraft mc = Minecraft.getInstance();
        GLFW.glfwHideWindow(mc.getWindow().getWindow());
        mc.mouseHandler.releaseMouse();
        mc.options.pauseOnLostFocus = false;

        if (mc.getWindow().getWidth() != WIDTH || mc.getWindow().getHeight() != HEIGHT
                || mc.getMainRenderTarget().width != WIDTH || mc.getMainRenderTarget().height != HEIGHT) {
            mc.getWindow().setWidth(WIDTH);
            mc.getWindow().setHeight(HEIGHT);
            mc.getMainRenderTarget().resize(WIDTH, HEIGHT, Minecraft.ON_OSX);
        }

        if (mc.screen instanceof AccessibilityOnboardingScreen) {
            mc.setScreen(new TitleScreen());
            return;
        }
        if (!creating && mc.screen instanceof TitleScreen) {
            creating = true;
            mc.options.renderDistance().set(24);
            mc.options.simulationDistance().set(16);
            mc.options.cloudStatus().set(CloudStatus.OFF);
            mc.options.framerateLimit().set(60);
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel(
                    WORLD,
                    new LevelSettings(WORLD, GameType.SPECTATOR, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(87239L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            return;
        }

        MinecraftServer server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null
                || !server.getWorldData().getLevelName().equals(WORLD)) {
            return;
        }

        mc.options.hideGui = true;
        mc.options.cloudStatus().set(CloudStatus.OFF);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setScreen(null);

        if (!setupStarted) {
            setupStarted = true;
            server.execute(() -> spawnFiveApexChimeras(server, mc.player.getUUID()));
            return;
        }

        tick++;
        int t = tick;

        // =========================================================================
        // SCENE 5 (t=45..215): Tight V-Formation Crane Pan Across All 5 Apex Chimeras
        // Tighter spacing (-26..+27) & 72 FOV keeps all 5 separated & zero empty floor!
        // =========================================================================
        if (chimerasReady && t >= 45 && t <= 215) {
            if (t == 45) {
                activeScene = "clip05_apex_chimeras_orbit";
            }
            float u = (t - 45) / 170.0F;
            double camX = Mth.lerp(u, -14.0D, 16.0D);
            double camY = Mth.lerp(u, -46.0D, -40.0D);
            double camZ = Mth.lerp(u, 46.0D, 54.0D);
            double lookX = Mth.lerp(u, -1.0D, 3.0D);
            double lookY = Mth.lerp(u, -43.0D, -39.0D);
            double lookZ = Mth.lerp(u, 0.0D, -1.0D);
            activeCamPos = new Vec3(camX, camY, camZ);
            activeLookAt = new Vec3(lookX, lookY, lookZ);
            activeFov = 72.0D;
            mc.options.fov().set(72);

            if (t % 5 == 0) {
                final double tx = camX, ty = camY, tz = camZ;
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
                    if (sp != null) sp.teleportTo(sp.serverLevel(), tx, ty, tz, 0.0F, 0.0F);
                });
            }
            if (t == 215) {
                activeScene = "";
                mc.options.renderDistance().set(32);
                mc.options.simulationDistance().set(24);
                server.execute(() -> transitionToColossus(server, mc.player.getUUID()));
            }
        }

        // =========================================================================
        // SCENE 6 (t=275..455): Hero Crane Orbit Revealing 342m Colossus Leviathan
        // FOV=76 & angle=-0.14..+0.16 keep all horizontal ground well inside chunk render radius!
        // =========================================================================
        if (colossusReady && t >= 275 && t <= 455) {
            if (t == 275) {
                activeScene = "clip06_colossus_leviathan_reveal";
            }
            float u = (t - 275) / 180.0F;
            double eased = u * u * (3.0D - 2.0D * u);
            double angle = Mth.lerp(eased, -0.14D, 0.16D);
            double radius = Mth.lerp(eased, 435.0D, 475.0D);
            double camX = Math.sin(angle) * radius;
            double camZ = Math.cos(angle) * radius;
            double camY = Mth.lerp(eased, 44.0D, 80.0D);
            double lookX = Mth.lerp(eased, -6.0D, 0.0D);
            double lookY = Mth.lerp(eased, 132.0D, 140.0D);
            double lookZ = 0.0D;

            activeCamPos = new Vec3(camX, camY, camZ);
            activeLookAt = new Vec3(lookX, lookY, lookZ);
            activeFov = 76.0D;
            mc.options.fov().set(76);

            if (t % 5 == 0) {
                final double tx = camX, ty = camY, tz = camZ;
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
                    if (sp != null) sp.teleportTo(sp.serverLevel(), tx, ty, tz, 0.0F, 0.0F);
                });
            }
            if (t == 455) {
                activeScene = "";
                finished = true;
            }
        }
    }

    private static void spawnFiveApexChimeras(MinecraftServer server, UUID playerId) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null) return;
        ServerLevel level = player.serverLevel();
        level.setDayTime(6000L);
        level.setWeatherParameters(12000, 0, false, false);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        player.connection.send(new ClientboundSetTimePacket(level.getGameTime(), 6000L, false));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 12000, 0, true, false));

        // Ground-flush stone & sea-lantern arena at Y=-61 (entities stand cleanly at Y=-60)
        for (int x = -85; x <= 85; x++) {
            for (int z = -35; z <= 55; z++) {
                boolean lamp = Math.floorMod(x, 6) == 0 && Math.floorMod(z, 6) == 0;
                Block b = lamp ? Blocks.SEA_LANTERN : ((Math.abs(x + z) % 3 == 0) ? Blocks.SMOOTH_STONE : Blocks.POLISHED_ANDESITE);
                level.setBlock(new BlockPos(x, -61, z), b.defaultBlockState(), 3);
                for (int y = -60; y <= -20; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        for (int x = -52; x <= 56; x += 9) {
            for (int z = 6; z <= 24; z += 9) {
                level.setBlock(new BlockPos(x, -57, z), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15), 3);
                level.setBlock(new BlockPos(x, -46, z), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15), 3);
            }
        }

        // 1) Spore Knight Seraph at x=-26
        spawnChimeraMob(level, "spore:knight", 0, -26.0D, -60.0D, 3.0D, new UUID(0x424c1001L, 1L));
        // 2) Sculk Ravager Behemoth at x=-13
        spawnChimeraMob(level, "sculkhorde:sculk_ravager", 1, -13.0D, -60.0D, -1.0D, new UUID(0x424c1002L, 2L));
        // 3) Grizzly Bear Sovereign in foreground center x=0, z=+6
        spawnChimeraMob(level, "alexsmobs:grizzly_bear", 2, 0.0D, -60.0D, 6.0D, new UUID(0x424c1003L, 3L));
        // 4) Abyssal Spider Infinite Chimera at x=13
        var spiderHost = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
        var baseSpider = net.minecraft.world.entity.EntityType.SPIDER.create(level);
        if (spiderHost != null && baseSpider != null) {
            configureAbyssalSpider(spiderHost, baseSpider, level, 3);
            freezeMob(spiderHost, new UUID(0x424c1004L, 4L), 13.0D, -60.0D, 1.0D);
            level.addFreshEntity(spiderHost);
            ACTIVE_ENTITIES.add(spiderHost);
        }
        // 5) Apex Zombie Titan at x=27
        var titan = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
        var baseZombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        if (titan != null && baseZombie != null) {
            configureInfiniteChimera(titan, baseZombie, level, 4);
            freezeMob(titan, new UUID(0x424c1005L, 5L), 27.0D, -60.0D, -4.0D);
            level.addFreshEntity(titan);
            ACTIVE_ENTITIES.add(titan);
        }

        activeCamPos = new Vec3(-14.0D, -46.0D, 46.0D);
        activeLookAt = new Vec3(-1.0D, -43.0D, 0.0D);
        player.teleportTo(level, -14.0D, -46.0D, 46.0D, 0.0F, 0.0F);
        chimerasReady = true;
    }

    private static void spawnChimeraMob(ServerLevel level, String spec, int idx, double x, double y, double z, UUID uuid) {
        ResourceLocation rl = ResourceLocation.tryParse(spec);
        if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) return;
        Entity created = BuiltInRegistries.ENTITY_TYPE.get(rl).create(level);
        if (!(created instanceof Mob mob)) return;
        freezeMob(mob, uuid, x, y, z);
        level.addFreshEntity(mob);
        ACTIVE_ENTITIES.add(mob);
        evolveLateStage(mob, level, idx);
    }

    private static void transitionToColossus(MinecraftServer server, UUID playerId) {
        chimerasReady = false;
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null) return;
        ServerLevel level = player.serverLevel();

        for (Mob m : ACTIVE_ENTITIES) {
            if (m != null && m.isAlive()) m.discard();
        }
        ACTIVE_ENTITIES.clear();
        for (Entity e : level.getEntities(player, new AABB(-120, -70, -70, 120, 60, 70))) {
            if (!(e instanceof ServerPlayer)) e.discard();
        }

        level.setDayTime(4200L);
        player.connection.send(new ClientboundSetTimePacket(level.getGameTime(), 4200L, false));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 12000, 0, true, false));

        // Wide ground plaza + 10-story illuminated skyscraper beside Leviathan
        for (int x = -95; x <= 75; x++) {
            for (int z = -50; z <= 50; z++) {
                boolean lamp = Math.floorMod(x, 8) == 0 && Math.floorMod(z, 8) == 0;
                level.setBlock(new BlockPos(x, -61, z), (lamp ? Blocks.SEA_LANTERN : Blocks.SMOOTH_STONE).defaultBlockState(), 3);
                for (int y = -60; y <= -20; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        for (int y = -60; y <= -31; y++) {
            for (int x = -54; x <= -46; x++) {
                for (int z = 6; z <= 14; z++) {
                    boolean shell = x == -54 || x == -46 || z == 6 || z == 14 || y == -31;
                    if (!shell) continue;
                    boolean window = ((y - (-60)) % 3 == 1) && ((x >= -52 && x <= -48 && (z == 6 || z == 14)) || (z >= 8 && z <= 12 && (x == -54 || x == -46)));
                    level.setBlock(new BlockPos(x, y, z), (window ? Blocks.SEA_LANTERN : Blocks.DEEPSLATE_BRICKS).defaultBlockState(), 3);
                }
            }
        }

        var evolved = EvolvedSamplePreset.matureHost(level, EvolvedArchetype.BLADE);
        var midTitan = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
        var leviathan = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
        var zombieMid = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        var zombieColossus = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        if (evolved == null || midTitan == null || leviathan == null || zombieMid == null || zombieColossus == null) return;

        configureEvolvedFork(evolved, level, EvolvedArchetype.BLADE);
        configureInfiniteChimera(midTitan, zombieMid, level, 1);
        configureColossusLeviathan(leviathan, zombieColossus, level);

        freezeMob(evolved, new UUID(0x424c0000L, 2001L), -36.0D, -60.0D, 12.0D);
        freezeMob(midTitan, new UUID(0x424c0000L, 2002L), -76.0D, -60.0D, 4.0D);
        freezeMob(leviathan, new UUID(0x424c0001L, 2003L), 0.0D, -60.0D, 0.0D);
        leviathan.noCulling = true;
        midTitan.noCulling = true;
        level.addFreshEntity(evolved);
        level.addFreshEntity(midTitan);
        level.addFreshEntity(leviathan);
        evolved.setEvolvedEngaged(true);
        ACTIVE_ENTITIES.add(evolved);
        ACTIVE_ENTITIES.add(midTitan);
        ACTIVE_ENTITIES.add(leviathan);

        double angle = -0.14D;
        double radius = 435.0D;
        activeCamPos = new Vec3(Math.sin(angle) * radius, 44.0D, Math.cos(angle) * radius);
        activeLookAt = new Vec3(-6.0D, 132.0D, 0.0D);
        activeFov = 76.0D;
        player.teleportTo(level, activeCamPos.x, activeCamPos.y, activeCamPos.z, 180.0F, 0.0F);
        colossusReady = true;
    }

    private static void freezeMob(Mob mob, UUID uuid, double x, double y, double z) {
        mob.setUUID(uuid);
        mob.setNoAi(true);
        mob.setInvulnerable(true);
        mob.setPersistenceRequired();
        mob.setAggressive(false);
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.setBaseValue(0.0);
        mob.moveTo(x, y, z, 0.0F, 0.0F);
        mob.yBodyRot = 0.0F;
        mob.yBodyRotO = 0.0F;
        mob.yHeadRot = 0.0F;
        mob.yHeadRotO = 0.0F;
        mob.xRotO = 0.0F;
        mob.yRotO = 0.0F;
    }

    private static void evolveLateStage(Mob mob, ServerLevel level, int idx) {
        BlacklightInfectionSystem.infect(mob, null);
        mob.getPersistentData().putBoolean(BlacklightInfectionSystem.FORCED_INFECTION_TAG, true);
        ModAttachments.setData(mob, ModAttachments.INFECTION_START, level.getGameTime());

        TissueCore[] cores = {TissueCore.BLADE, TissueCore.CARAPACE, TissueCore.HORN, TissueCore.CHELA};
        TissueCore core = cores[idx % cores.length];
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L + idx, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L + idx, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L + idx, 0));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(600.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 404L + idx, 1));
        organs.put(TissueCore.HEART, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, 0, 505L + idx, 0));
        organs.put(TissueCore.CREST, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, 0, 606L + idx, 0));
        organs.put(TissueCore.CHELA, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 707L + idx, 1));
        organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 808L + idx, 0));

        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L + idx, 0, 4, 240000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L + idx, 240000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L + idx, 240000L, false)));
        sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L + idx, 0, 4, 240000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L + idx, 240000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L + idx, 240000L, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L + idx, 0, 4, 240000L, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L + idx, 240000L, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L + idx, 240000L, false)));
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L + idx, 0, 4, 240000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L + idx, 240000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L + idx, 240000L, false)));

        var genes = new TissueInheritance(organs, 28L - idx * 2L, 4500.0, true, new UUID(0x99L, 10L + idx), 3L, 12L, Map.of(), sources);
        var data = mob.getPersistentData().getCompound("BlacklightNativeInfection").copy();
        data.putInt("DevelopmentSchema", 1);
        data.putLong("Age", 240000L);
        data.putInt("Nutrition", 100);
        data.putString("Core", core.key());
        data.putInt("PendingTicks", 20);
        data.put("Genes", TissueInheritanceCodec.write(genes));
        mob.getPersistentData().put("BlacklightNativeInfection", data);

        ModAttachments.setData(mob, ModAttachments.NATIVE_INFECTION_AGE, 240000L);
        NativeInfection.tick(mob, level);
        NativeInfection.tick(mob, level);
    }

    private static void configureEvolvedFork(BlacklightInfectedHost host, ServerLevel level, EvolvedArchetype archetype) {
        var tag = new CompoundTag();
        host.saveWithoutId(tag);
        var data = tag.getCompound("BlacklightHost").copy();
        var base = EvolvedMappingReload.choose(host.tissueInheritance(), host.getUUID());
        var choice = new EvolvedMapping.Choice(base.form(), archetype.id(), archetype.bias(), base.table(), base.seed(), base.fallback(), base.scores());
        data.put("EvolvedChoice", EvolvedChoiceCodec.write(choice));
        data.put("EvolvedOrigin", data.copy());
        data.putString("EvolvedOriginSpecies", "minecraft:zombie");
        data.putBoolean("Evolved", true);
        data.putByte("EvolvedBranch", EvolvedForm.BRANCH_EVOLVED);
        data.putString("Type", "minecraft:zombie");
        data.putString("Family", "ground");
        data.putBoolean("Humanoid", true);
        data.putBoolean("Quadruped", false);
        data.putFloat("Width", .95F * 1.12F);
        data.putFloat("Height", 2.16F * 1.12F);
        data.putFloat("ModelScale", 1F);
        data.put("Visual", new CompoundTag());
        tag.put("BlacklightHost", data);
        var evoState = new CompoundTag();
        evoState.putInt("Stage", 2);
        evoState.putInt("Elapsed", EvolvedForm.DURATION);
        evoState.putBoolean("Combat", true);
        evoState.putLong("CombatAt", level.getGameTime() - 20L);
        tag.put("BlacklightEvolvedState", evoState);
        tag.putFloat("BlacklightTissueScale", EvolvedForm.scale(host.tissueInheritance()));
        host.load(tag);
    }

    private static void configureInfiniteChimera(BlacklightInfectedHost host, Mob baseMob, ServerLevel level, int idx) {
        host.inherit(baseMob);
        long age = 600000L;
        var organs = fullMaxOrgans(idx);
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, false)));
        sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L, 0, 4, age, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, false)));
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, false)));
        var genes = new TissueInheritance(organs, 30L, 6200.0, true, new UUID(0xaaL, 20L + idx), 8L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.desiredScale(age) * genes.scaleFactor();
        applyChimeraTag(host, TissueCore.BLADE.key(), age, genes, targetScale);
    }

    private static void configureAbyssalSpider(BlacklightInfectedHost host, Mob baseMob, ServerLevel level, int idx) {
        host.inherit(baseMob);
        long age = 240000L;
        var organs = fullMaxOrgans(idx);
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 531L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, age, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 532L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 532L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 532L, age, false)));
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 533L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 533L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 533L, age, false)));
        var genes = new TissueInheritance(organs, 26L, 4500.0, true, new UUID(0xaaL, 30L + idx), 8L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.desiredScale(age) * genes.scaleFactor();
        applyChimeraTag(host, TissueCore.HYDROSTAT.key(), age, genes, targetScale);
    }

    private static void configureColossusLeviathan(BlacklightInfectedHost host, Mob baseMob, ServerLevel level) {
        host.inherit(baseMob);
        long age = 48_000_000L;
        var organs = fullMaxOrgans(0);
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, false)));
        sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L, 0, 4, age, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, false)));
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, false)));
        var genes = new TissueInheritance(organs, 200L, 18000.0, true, new UUID(0xccL, 999L), 20L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.applyScaleMultiplier(
                TissueEvolution.desiredScale(age) * genes.scaleFactor(),
                EvolvedBalance.infiniteGrowthScaleMultiplier());
        applyChimeraTag(host, TissueCore.BLADE.key(), age, genes, targetScale);
    }

    private static EnumMap<TissueCore, TissueInheritance.Organ> fullMaxOrgans(int idx) {
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L + idx, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L + idx, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L + idx, 0));
        organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 404L + idx, 0));
        organs.put(TissueCore.HEART, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 450L + idx, 0));
        organs.put(TissueCore.CREST, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 460L + idx, 0));
        organs.put(TissueCore.CHELA, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 505L + idx, 1));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 606L + idx, 1));
        return organs;
    }

    private static void applyChimeraTag(BlacklightInfectedHost host, String nativeCore, long age, TissueInheritance genes, float targetScale) {
        var tag = new CompoundTag();
        host.saveWithoutId(tag);
        var data = tag.getCompound("BlacklightHost").copy();
        data.putString("NativeCore", nativeCore);
        data.putByte("EvolvedBranch", EvolvedForm.BRANCH_INFINITE_CHIMERA);
        tag.put("BlacklightHost", data);
        tag.putLong("BlacklightTissueAge", age);
        tag.put("BlacklightTissueInheritance", TissueInheritanceCodec.write(genes));
        tag.putInt("BlacklightTissueNutrition", 100);
        tag.putFloat("BlacklightTissueScale", targetScale);
        host.load(tag);
    }

    @SubscribeEvent
    public static void renderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !ENABLED) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        if (finished) {
            if (!stoppingClient) {
                stoppingClient = true;
                WRITER.shutdown();
                try {
                    WRITER.awaitTermination(60, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                mc.options.hideGui = false;
                mc.stop();
            }
            return;
        }

        String scene = activeScene;
        if (scene.isEmpty() || mc.getMainRenderTarget().width != WIDTH || mc.getMainRenderTarget().height != HEIGHT) {
            return;
        }

        long nowNs = System.nanoTime();
        if (lastCaptureNs != 0L && (nowNs - lastCaptureNs) < 32_000_000L) {
            return;
        }
        lastCaptureNs = nowNs;

        Path sceneDir = OUT_ROOT.resolve(scene);
        try {
            Files.createDirectories(sceneDir);
        } catch (IOException ignored) {}
        int idx = SCENE_COUNTERS.computeIfAbsent(scene, k -> new AtomicInteger(0)).incrementAndGet();
        Path outFile = sceneDir.resolve(String.format("frame_%05d.png", idx));
        NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        WRITER.submit(() -> {
            try (image) {
                image.writeToFile(outFile);
            } catch (IOException e) {
                e.printStackTrace();
            }
        });
    }

    @SubscribeEvent
    public static void cancelHand(RenderHandEvent event) {
        if (ENABLED) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!ENABLED || activeScene.isEmpty()) return;
        event.setNearPlaneDistance(480.0F);
        event.setFarPlaneDistance(640.0F);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void positionCamera(ViewportEvent.ComputeCameraAngles event) {
        if (!ENABLED || activeCamPos == null || activeLookAt == null) return;
        Vec3 delta = activeLookAt.subtract(activeCamPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        float roll = activeScene.isEmpty() ? 0.0F : (float) Math.sin((tick + event.getPartialTick()) * 0.04D) * 0.16F;
        event.setYaw(yaw);
        event.setPitch(pitch);
        event.setRoll(roll);
        var access = (PrototypeCameraAccess) event.getCamera();
        access.blacklight$setPosition(activeCamPos);
        access.blacklight$setRotation(yaw, pitch);
    }
}
