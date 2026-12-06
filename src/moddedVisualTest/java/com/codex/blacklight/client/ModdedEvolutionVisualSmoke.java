package com.codex.blacklight.client;

import com.codex.blacklight.client.renderer.GeoNativeVisualAdapter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Hidden disposable client runner capturing late-stage Blacklight evolution on real external mods. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ModdedEvolutionVisualSmoke {
    private static final String WORLD = "Modded Evo QA " + System.currentTimeMillis();
    private static final int WIDTH = 1280, HEIGHT = 720;

    private record ShotPlan(String filename, Vec3 camPos, Vec3 lookAt, long dayTime, int mobId, String label) {}
    private record PairEntry(String id, int origId, int evoId, double centerX, double separation,
                             double origX, double origZ, double evoX, double evoZ, float width, float height) {}

    private static final String[] CANDIDATES = {
            "spore:knight",
            "spore:griefer",
            "sculkhorde:sculk_ravager",
            "sculkhorde:sculk_vindicator",
            "alexsmobs:grizzly_bear",
            "alexsmobs:gorilla",
            "iceandfire:hippogryph"
    };
    private static final String[] MULTI_CANDIDATES = {
            "spore:knight",
            "sculkhorde:sculk_ravager",
            "alexsmobs:grizzly_bear",
            "minecraft:spider",
            "apex_zombie_titan_vs_evolved"
    };
    private static final TissueCore[] CORES = {
            TissueCore.BLADE, TissueCore.CARAPACE, TissueCore.HORN, TissueCore.CHELA
    };

    private static final List<PairEntry> PAIRS = new ArrayList<>();
    private static final List<ShotPlan> SHOTS = new ArrayList<>();
    private static final Map<String, String> REPORT_LINES = new LinkedHashMap<>();

    private static boolean creating, setup, done, complete, shotPending;
    private static volatile boolean ready, exitReady;
    private static int ticks, shotIndex = -1, settled = 0;
    private static long waitUntilTick = -1;
    private static Vec3 activeCamPos, activeLookAt;

    private ModdedEvolutionVisualSmoke() {}

    private static boolean enabled() {
        return Boolean.getBoolean("blacklight.moddedVisualQa");
    }

    private static boolean multiChimera() {
        return Boolean.getBoolean("blacklight.multiChimeraQa");
    }

    private static boolean colossus() {
        return Boolean.getBoolean("blacklight.colossusQa");
    }

    private static Path outputDir(Minecraft mc) {
        if (colossus()) return mc.gameDirectory.toPath().resolve("colossus-captures");
        return mc.gameDirectory.toPath().resolve(multiChimera() ? "multi-chimera-captures" : "modded-evo-captures");
    }

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !enabled() || done) return;
        var mc = Minecraft.getInstance();
        GLFW.glfwHideWindow(mc.getWindow().getWindow());
        mc.mouseHandler.releaseMouse();
        mc.options.pauseOnLostFocus = false;
        if (mc.getWindow().getWidth() != WIDTH || mc.getWindow().getHeight() != HEIGHT
                || mc.getMainRenderTarget().width != WIDTH || mc.getMainRenderTarget().height != HEIGHT) {
            mc.getWindow().setWidth(WIDTH);
            mc.getWindow().setHeight(HEIGHT);
            mc.getMainRenderTarget().resize(WIDTH, HEIGHT, Minecraft.ON_OSX);
        }
        if (mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) {
            mc.setScreen(new TitleScreen());
        }
        if (!creating && mc.screen instanceof TitleScreen) {
            creating = true;
            mc.options.renderDistance().set(colossus() ? 32 : 8);
            mc.options.simulationDistance().set(colossus() ? 32 : 8);
            mc.options.framerateLimit().set(30);
            var rules = new GameRules();
            mc.createWorldOpenFlows().createFreshLevel(WORLD,
                    new LevelSettings(WORLD, GameType.SPECTATOR, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(87239L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            return;
        }
        var server = mc.getSingleplayerServer();
        if (mc.player == null || server == null || !server.getWorldData().getLevelName().equals(WORLD)) return;

        mc.options.hideGui = true;
        boolean isLineup = shotIndex >= 0 && shotIndex < SHOTS.size() && SHOTS.get(shotIndex).label.equals("lineup");
        mc.options.fov().set(colossus() ? (shotIndex == 3 ? 92 : shotIndex == 1 ? 82 : 78) : isLineup ? 84 : 50);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setScreen(null);

        if (!setup) {
            setup = true;
            server.execute(() -> spawnShowcase(server, mc.player.getUUID()));
            return;
        }
        if (!ready) return;

        ticks++;
        if (ticks > 4000) throw new IllegalStateException("Modded Evolution Visual QA timed out at shot " + shotIndex);

        if (!complete) {
            if (shotIndex < 0 && ticks >= 45) {
                advanceShot(mc, server);
            } else if (shotIndex >= 0 && shotIndex < SHOTS.size() && !shotPending && ticks >= waitUntilTick) {
                shotPending = true;
            }
        } else if (ticks % 20 == 0) {
            server.execute(() -> {
                if (settled == 0) server.saveEverything(false, true, false);
                settled++;
                if (settled >= 2) exitReady = true;
            });
        }

        if (exitReady) {
            done = true;
            mc.stop();
        }
    }

    private static void spawnColossusShowcase(net.minecraft.server.MinecraftServer server, ServerLevel level, net.minecraft.server.level.ServerPlayer player) {
        // Superflat ground surface is Y=-61, mob feet rest at Y=-60, clouds drift at Y=192
        for (int x = -95; x <= 65; x++) {
            for (int z = -40; z <= 40; z++) {
                boolean lamp = Math.floorMod(x, 8) == 0 && Math.floorMod(z, 8) == 0;
                level.setBlock(new BlockPos(x, -61, z), (lamp ? Blocks.SEA_LANTERN : Blocks.SMOOTH_STONE).defaultBlockState(), 3);
                for (int y = -60; y <= -20; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        // Build a 30-block-tall (10-story) illuminated architectural tower right beside the Leviathan's foot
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
        configureInfiniteChimera(midTitan, zombieMid, level, 1, false);
        configureColossusLeviathan(leviathan, zombieColossus, level);

        freezeMob(evolved, new UUID(0x424c0000L, 2001L), -36.0, -60.0, 12.0);
        freezeMob(midTitan, new UUID(0x424c0000L, 2002L), -76.0, -60.0, 4.0);
        freezeMob(leviathan, new UUID(0x424c0001L, 2003L), 0.0, -60.0, 0.0);
        leviathan.noCulling = true;
        midTitan.noCulling = true;
        level.addFreshEntity(evolved);
        level.addFreshEntity(midTitan);
        level.addFreshEntity(leviathan);
        evolved.setEvolvedEngaged(true);
        PAIRS.add(new PairEntry("colossus_leviathan", evolved.getId(), leviathan.getId(), 0.0, 36.0,
                -36.0, 12.0, 0.0, 0.0, leviathan.getBbWidth(), leviathan.getBbHeight()));

        SHOTS.add(new ShotPlan("01_colossus_wide_day.png",
                new Vec3(0.0, 115.0, 360.0), new Vec3(-10.0, 135.0, 0.0), 6000L, leviathan.getId(), "colossus_wide_day"));
        SHOTS.add(new ShotPlan("02_colossus_ground_pov_day.png",
                new Vec3(-40.0, -56.0, 125.0), new Vec3(-5.0, 110.0, 0.0), 6000L, leviathan.getId(), "colossus_ground_pov"));
        SHOTS.add(new ShotPlan("03_colossus_wide_night.png",
                new Vec3(120.0, 120.0, 345.0), new Vec3(0.0, 135.0, 0.0), 15500L, leviathan.getId(), "colossus_wide_night"));
        SHOTS.add(new ShotPlan("04_colossus_rear_day.png",
                new Vec3(-45.0, 155.0, -405.0), new Vec3(0.0, 140.0, 0.0), 6000L, leviathan.getId(), "colossus_rear_day"));

        player.teleportTo(level, 0.0, 50.0, 120.0, 180.0F, 0.0F);
        ready = true;
    }

    private static void configureColossusLeviathan(BlacklightInfectedHost host, Mob baseMob, ServerLevel level) {
        host.inherit(baseMob);
        long age = 48_000_000L; // 2,000 Minecraft days
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L, 0));
        organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 404L, 0));
        organs.put(TissueCore.HEART, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 450L, 0));
        organs.put(TissueCore.CREST, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 460L, 0));
        organs.put(TissueCore.CHELA, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 505L, 1));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 606L, 1));
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, false)));
        sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L, 0, 4, age, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, false)));
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, false)));
        var genes = new TissueInheritance(organs, 200L, 18000.0, true, new UUID(0xccL, 999L), 20L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.applyScaleMultiplier(
                TissueEvolution.desiredScale(age) * genes.scaleFactor(),
                EvolvedBalance.infiniteGrowthScaleMultiplier());
        var tag = new CompoundTag();
        host.saveWithoutId(tag);
        var data = tag.getCompound("BlacklightHost").copy();
        data.putString("NativeCore", TissueCore.BLADE.key());
        data.putByte("EvolvedBranch", EvolvedForm.BRANCH_INFINITE_CHIMERA);
        tag.put("BlacklightHost", data);
        tag.putLong("BlacklightTissueAge", age);
        tag.put("BlacklightTissueInheritance", TissueInheritanceCodec.write(genes));
        tag.putInt("BlacklightTissueNutrition", 100);
        tag.putFloat("BlacklightTissueScale", targetScale);
        host.load(tag);
    }

    private static void spawnShowcase(net.minecraft.server.MinecraftServer server, UUID playerId) {
        var player = server.getPlayerList().getPlayer(playerId);
        if (player == null) return;
        ServerLevel level = player.serverLevel();
        level.setDayTime(6000);
        level.setWeatherParameters(12000, 0, false, false);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);

        if (colossus()) {
            spawnColossusShowcase(server, level, player);
            return;
        }
        for (int x = -88; x <= 106; x++) {
            for (int z = -28; z <= 28; z++) {
                boolean lamp = Math.floorMod(x, 4) == 0 && Math.floorMod(z, 4) == 0;
                level.setBlock(new BlockPos(x, 100, z), (lamp ? Blocks.SEA_LANTERN : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState(), 3);
                for (int y = 101; y <= 148; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }

        int idx = 0;
        boolean multi = multiChimera();
        String[] specs = multi ? MULTI_CANDIDATES : CANDIDATES;
        double cursorX = multi ? -52.0 : -30.6;
        for (String spec : specs) {
            if (multi && spec.equals("apex_zombie_titan_vs_evolved")) {
                double titanCenterX = 62.0;
                var evolved = EvolvedSamplePreset.matureHost(level, EvolvedArchetype.BLADE);
                var chimera = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
                var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
                if (evolved == null || chimera == null || zombie == null) continue;
                configureEvolvedFork(evolved, level, EvolvedArchetype.BLADE);
                configureInfiniteChimera(chimera, zombie, level, idx, false);
                Mob orig = evolved;
                BlacklightInfectedHost evo = chimera;
                double sep = 22.0;
                double xOrig = 51.0;
                double xEvo = 73.0;
                freezeMob(orig, new UUID(0x424c0000L, 100L + idx * 97L), xOrig, 101.0, 4.5);
                freezeMob(evo, new UUID(0x424c0001L, 1001L + idx * 97L), xEvo, 101.0, 0.0);
                level.addFreshEntity(orig);
                level.addFreshEntity(evo);
                if (orig instanceof BlacklightInfectedHost h) h.setEvolvedEngaged(true);
                PAIRS.add(new PairEntry(spec, orig.getId(), evo.getId(), titanCenterX, sep,
                        xOrig, 4.5, xEvo, 0.0, evo.getBbWidth(), evo.getBbHeight()));

                double pairDist = 78.0;
                double closeDist = 86.0;
                double focusY = 117.0;
                String prefix = String.format(Locale.ROOT, "%02d_%s", idx + 1, spec);
                SHOTS.add(new ShotPlan(prefix + "_day.png",
                        new Vec3(titanCenterX + pairDist * 0.14, focusY + pairDist * 0.10, pairDist * 0.98),
                        new Vec3(64.0, 117.0, 0.0), 6000L, evo.getId(), spec));
                SHOTS.add(new ShotPlan(prefix + "_rear_day.png",
                        new Vec3(xEvo - closeDist * 0.58, focusY + closeDist * 0.18, -closeDist * 0.82),
                        new Vec3(xEvo, focusY, 0.0), 6000L, evo.getId(), spec));
                SHOTS.add(new ShotPlan(prefix + "_night.png",
                        new Vec3(xEvo + closeDist * 0.55, focusY + closeDist * 0.16, closeDist * 0.84),
                        new Vec3(xEvo, focusY, 0.0), 15500L, evo.getId(), spec));
                cursorX = titanCenterX + 30.0;
                idx++;
                continue;
            }
            if (multi && spec.equals("minecraft:spider")) {
                var orig = net.minecraft.world.entity.EntityType.SPIDER.create(level);
                var chimera = com.codex.blacklight.registry.ModEntities.INFECTED_HOST.get().create(level);
                var baseSpider = net.minecraft.world.entity.EntityType.SPIDER.create(level);
                if (orig == null || chimera == null || baseSpider == null) continue;
                configureAbyssalSpider(chimera, baseSpider, level, idx);
                double sep = 14.0;
                double xOrig = cursorX - sep * 0.5;
                double xEvo = cursorX + sep * 0.5;
                freezeMob(orig, new UUID(0x424c0000L, 100L + idx * 97L), xOrig, 101.0, 0.0);
                freezeMob(chimera, new UUID(0x424c0001L, 1001L + idx * 97L), xEvo, 101.0, 0.0);
                level.addFreshEntity(orig);
                level.addFreshEntity(chimera);
                PAIRS.add(new PairEntry(spec, orig.getId(), chimera.getId(), cursorX, sep,
                        xOrig, 0.0, xEvo, 0.0, chimera.getBbWidth(), chimera.getBbHeight()));
                double pairDist = 42.0, closeDist = 50.0, focusY = 107.0;
                String prefix = String.format(Locale.ROOT, "%02d_apex_spider_abyssal", idx + 1);
                SHOTS.add(new ShotPlan(prefix + "_day.png",
                        new Vec3(cursorX + pairDist * 0.22, focusY + pairDist * 0.18, pairDist * 0.96),
                        new Vec3(cursorX + 1.0, focusY, 0.0), 6000L, chimera.getId(), spec));
                SHOTS.add(new ShotPlan(prefix + "_rear_day.png",
                        new Vec3(xEvo + closeDist * 0.44, focusY + closeDist * 0.20, -closeDist * 0.90),
                        new Vec3(xEvo, focusY, 0.0), 6000L, chimera.getId(), spec));
                SHOTS.add(new ShotPlan(prefix + "_night.png",
                        new Vec3(xEvo + closeDist * 0.48, focusY + closeDist * 0.18, closeDist * 0.88),
                        new Vec3(xEvo, focusY, 0.0), 15500L, chimera.getId(), spec));
                cursorX += 26.0;
                idx++;
                continue;
            }
            var rl = ResourceLocation.tryParse(spec);
            if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) continue;
            var type = BuiltInRegistries.ENTITY_TYPE.get(rl);
            if (!(type.create(level) instanceof Mob orig) || !(type.create(level) instanceof Mob evo)) continue;

            float w = Math.max(0.5F, orig.getBbWidth());
            float h = Math.max(0.7F, orig.getBbHeight());
            double sep = multi ? switch (idx) {
                case 0 -> 12.0;
                case 1 -> 15.0;
                case 2 -> 14.0;
                default -> 14.0;
            } : (spec.contains("hippogryph") ? 5.6 : Math.max(3.6, w * 2.5));
            double xOrig = cursorX - sep * 0.5;
            double xEvo = cursorX + sep * 0.5;

            freezeMob(orig, new UUID(0x424c0000L, 100L + idx * 97L), xOrig, 101.0, 0.0);
            freezeMob(evo, new UUID(0x424c0001L, 1001L + idx * 97L), xEvo, 101.0, 0.0);
            level.addFreshEntity(orig);
            level.addFreshEntity(evo);

            evolveLateStage(evo, level, idx);
            PAIRS.add(new PairEntry(spec, orig.getId(), evo.getId(), cursorX, sep, xOrig, 0.0, xEvo, 0.0, evo.getBbWidth(), evo.getBbHeight()));

            double pairDist = multi ? switch (idx) {
                case 0 -> 34.0;
                case 1 -> 40.0;
                case 2 -> 36.0;
                default -> 38.0;
            } : Math.max(4.4, Math.max(w * 2.3, h * 2.1) + 2.2);
            double focusY = multi ? switch (idx) {
                case 0 -> 109.0;
                case 1 -> 108.8;
                case 2 -> 107.8;
                default -> 107.5;
            } : (101.0 + h * 0.55);
            String slug = multi ? switch (idx) {
                case 0 -> "apex_knight_seraph";
                case 1 -> "apex_ravager_behemoth";
                case 2 -> "apex_bear_sovereign";
                default -> "apex_spider_abyssal";
            } : spec.replace(':', '_');
            String prefix = String.format(Locale.ROOT, "%02d_%s", idx + 1, slug);
            SHOTS.add(new ShotPlan(prefix + "_day.png",
                    new Vec3(cursorX + pairDist * 0.22, focusY + pairDist * 0.14, pairDist * 0.96),
                    new Vec3(cursorX + 1.0, focusY, 0.0), 6000L, evo.getId(), spec));

            double closeDist = multi ? switch (idx) {
                case 0 -> 44.0;
                case 1 -> 50.0;
                case 2 -> 46.0;
                default -> 46.0;
            } : Math.max(3.6, Math.max(w, h) * 2.1 + 1.8);
            if (multi) {
                SHOTS.add(new ShotPlan(prefix + "_rear_day.png",
                        new Vec3(xEvo + closeDist * 0.44, focusY + closeDist * 0.18, -closeDist * 0.90),
                        new Vec3(xEvo, focusY, 0.0), 6000L, evo.getId(), spec));
            }
            SHOTS.add(new ShotPlan(prefix + "_night.png",
                    new Vec3(xEvo + closeDist * 0.48, focusY + closeDist * 0.16, closeDist * 0.88),
                    new Vec3(xEvo, focusY, 0.0), 15500L, evo.getId(), spec));

            cursorX += multi ? 26.0 : 10.2;
            idx++;
        }

        if (!PAIRS.isEmpty()) {
            double midX = multi ? 4.0 : (PAIRS.get(0).centerX + PAIRS.get(PAIRS.size() - 1).centerX) * 0.5;
            String lineupPrefix = multi ? "00_multi_lineup" : "00_lineup";
            double lineupZ = multi ? 62.0 : 34.5;
            SHOTS.add(0, new ShotPlan(lineupPrefix + "_day.png",
                    new Vec3(midX, multi ? 119.0 : 104.5, lineupZ),
                    new Vec3(midX, multi ? 110.0 : 102.0, 0.0), 6000L, PAIRS.get(0).evoId, "lineup"));
            SHOTS.add(1, new ShotPlan(lineupPrefix + "_night.png",
                    new Vec3(midX, multi ? 119.0 : 104.5, lineupZ),
                    new Vec3(midX, multi ? 110.0 : 102.0, 0.0), 15500L, PAIRS.get(0).evoId, "lineup"));
        }

        player.teleportTo(level, 0.0, 105.0, 12.0, 180.0F, 12.0F);
        ready = true;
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

        TissueCore core = CORES[idx % CORES.length];
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L + idx, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L + idx, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(2.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L + idx, 0));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(600.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 404L + idx, 1));
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        if (multiChimera()) {
            organs.put(TissueCore.HEART, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, 0, 505L + idx, 0));
            organs.put(TissueCore.CREST, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, 0, 606L + idx, 0));
            organs.put(TissueCore.CHELA, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 707L + idx, 1));
            organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(800.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 808L + idx, 0));
            switch (idx) {
                case 0 -> {
                    sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L, 0, 4, 240000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L, 240000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L, 240000L, false)));
                    sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L, 0, 4, 240000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, 240000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, 240000L, false)));
                    sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L, 0, 4, 240000L, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L, 240000L, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L, 240000L, false)));
                    sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L, 0, 4, 240000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, 240000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, 240000L, false)));
                }
                case 1 -> {
                    sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 511L, 0, 4, 240000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 511L, 240000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 511L, 240000L, false)));
                    sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 512L, 0, 4, 240000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 512L, 240000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 512L, 240000L, false)));
                    sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 513L, 0, 4, 240000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 513L, 240000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 513L, 240000L, false)));
                }
                case 2 -> {
                    sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 521L, 0, 4, 240000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 521L, 240000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 521L, 240000L, false)));
                    sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 522L, 0, 4, 240000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 522L, 240000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 522L, 240000L, false)));
                    sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 523L, 0, 4, 240000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 523L, 240000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 523L, 240000L, false)));
                }
                default -> {
                    sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 531L, 0, 4, 240000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, 240000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, 240000L, false)));
                    sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 532L, 0, 4, 240000L, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 532L, 240000L, true), TissueEvolution.nativeState(TissueCore.CHELA, 532L, 240000L, false)));
                    sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 533L, 0, 4, 240000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 533L, 240000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 533L, 240000L, false)));
                }
            }
        } else {
            switch (idx) {
                case 0 -> sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 42L, 0, 2, 72000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 42L, 72000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 42L, 72000L, false)));
                case 1 -> sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 43L, 0, 2, 72000L, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 43L, 72000L, true), TissueEvolution.nativeState(TissueCore.CHELA, 43L, 72000L, false)));
                case 2 -> sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 44L, 0, 2, 72000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 44L, 72000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 44L, 72000L, false)));
                case 3 -> {
                    sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 45L, 0, 2, 72000L, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 45L, 72000L, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 45L, 72000L, false)));
                    sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 46L, 0, 2, 72000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 46L, 72000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 46L, 72000L, false)));
                }
                case 4 -> sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 47L, 0, 2, 72000L, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 47L, 72000L, true), TissueEvolution.nativeState(TissueCore.BLADE, 47L, 72000L, false)));
                case 5 -> sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 48L, 0, 2, 72000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 48L, 72000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 48L, 72000L, false)));
                case 6 -> sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 49L, 0, 2, 72000L, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 49L, 72000L, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 49L, 72000L, false)));
            }
        }
        long ageTicks = multiChimera() ? 240000L : 72000L;
        long meals = multiChimera() ? (28L - idx * 2L) : 8L;
        long acquired = multiChimera() ? 12L : 6L;
        var genes = new TissueInheritance(organs, meals, multiChimera() ? 4500.0 : 1200.0, true, new UUID(0x99L, 10L + idx), 3L, acquired, Map.of(), sources);

        var data = mob.getPersistentData().getCompound("BlacklightNativeInfection").copy();
        data.putInt("DevelopmentSchema", 1);
        data.putLong("Age", ageTicks);
        data.putInt("Nutrition", 100);
        data.putString("Core", core.key());
        data.putInt("PendingTicks", 20);
        data.put("Genes", TissueInheritanceCodec.write(genes));
        mob.getPersistentData().put("BlacklightNativeInfection", data);

        ModAttachments.setData(mob, ModAttachments.NATIVE_INFECTION_AGE, ageTicks);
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

    private static void configureInfiniteChimera(BlacklightInfectedHost host, Mob baseMob, ServerLevel level, int idx, boolean spiderCentaur) {
        host.inherit(baseMob);
        long age = 600000L;
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L + idx, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L + idx, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L + idx, 0));
        organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 404L + idx, 0));
        organs.put(TissueCore.HEART, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 450L + idx, 0));
        organs.put(TissueCore.CREST, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, 0, 460L + idx, 0));
        organs.put(TissueCore.CHELA, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 505L + idx, 1));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(1200.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 606L + idx, 1));
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        if (spiderCentaur) {
            sources.put("spore:knight", new TissueInheritance.BodySource(0, 521L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 521L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 521L, age, false)));
            sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 522L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 522L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 522L, age, false)));
        } else {
            sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 501L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 501L, age, false)));
            sources.put("minecraft:spider", new TissueInheritance.BodySource(2, 502L, 0, 4, age, TissueCore.MUSCLE.key(), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, true), TissueEvolution.nativeState(TissueCore.MUSCLE, 502L, age, false)));
            sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 503L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 503L, age, false)));
            sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 504L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 504L, age, false)));
        }
        var genes = new TissueInheritance(organs, 30L, 6200.0, true, new UUID(0xaaL, 20L + idx), 8L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.desiredScale(age) * genes.scaleFactor();
        var tag = new CompoundTag();
        host.saveWithoutId(tag);
        var data = tag.getCompound("BlacklightHost").copy();
        data.putString("NativeCore", TissueCore.BLADE.key());
        data.putByte("EvolvedBranch", EvolvedForm.BRANCH_INFINITE_CHIMERA);
        tag.put("BlacklightHost", data);
        tag.putLong("BlacklightTissueAge", age);
        tag.put("BlacklightTissueInheritance", TissueInheritanceCodec.write(genes));
        tag.putInt("BlacklightTissueNutrition", 100);
        tag.putFloat("BlacklightTissueScale", targetScale);
        host.load(tag);
    }

    private static void configureAbyssalSpider(BlacklightInfectedHost host, Mob baseMob, ServerLevel level, int idx) {
        host.inherit(baseMob);
        long age = 240000L;
        var organs = new EnumMap<TissueCore, TissueInheritance.Organ>(TissueCore.class);
        organs.put(TissueCore.BLADE, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE | TissueInheritance.CLAWS, 101L + idx, 0));
        organs.put(TissueCore.CARAPACE, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 202L + idx, 0));
        organs.put(TissueCore.HORN, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 303L + idx, 0));
        organs.put(TissueCore.MUSCLE, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.BLADE, 404L + idx, 0));
        organs.put(TissueCore.HEART, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, 0, 450L + idx, 0));
        organs.put(TissueCore.CREST, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, 0, 460L + idx, 0));
        organs.put(TissueCore.CHELA, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.CLAWS, 505L + idx, 1));
        organs.put(TissueCore.HYDROSTAT, new TissueInheritance.Organ(1000.0, 0.0, 0.0, 0.0, TissueInheritance.TENDRIL, 606L + idx, 1));
        var sources = new LinkedHashMap<String, TissueInheritance.BodySource>();
        sources.put("minecraft:squid", new TissueInheritance.BodySource(1, 531L, 0, 4, age, TissueCore.HYDROSTAT.key(), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, age, true), TissueEvolution.nativeState(TissueCore.HYDROSTAT, 531L, age, false)));
        sources.put("alexsmobs:gorilla", new TissueInheritance.BodySource(1, 532L, 0, 4, age, TissueCore.CHELA.key(), TissueEvolution.nativeState(TissueCore.CHELA, 532L, age, true), TissueEvolution.nativeState(TissueCore.CHELA, 532L, age, false)));
        sources.put("iceandfire:hippogryph", new TissueInheritance.BodySource(1, 533L, 0, 4, age, TissueCore.BLADE.key(), TissueEvolution.nativeState(TissueCore.BLADE, 533L, age, true), TissueEvolution.nativeState(TissueCore.BLADE, 533L, age, false)));
        var genes = new TissueInheritance(organs, 26L, 4500.0, true, new UUID(0xaaL, 30L + idx), 8L, 12L, Map.of(), sources);
        float targetScale = TissueEvolution.desiredScale(age) * genes.scaleFactor();
        var tag = new CompoundTag();
        host.saveWithoutId(tag);
        var data = tag.getCompound("BlacklightHost").copy();
        data.putString("NativeCore", TissueCore.HYDROSTAT.key());
        data.putByte("EvolvedBranch", EvolvedForm.BRANCH_INFINITE_CHIMERA);
        tag.put("BlacklightHost", data);
        tag.putLong("BlacklightTissueAge", age);
        tag.put("BlacklightTissueInheritance", TissueInheritanceCodec.write(genes));
        tag.putInt("BlacklightTissueNutrition", 100);
        tag.putFloat("BlacklightTissueScale", targetScale);
        host.load(tag);
    }

    private static void advanceShot(Minecraft mc, net.minecraft.server.MinecraftServer server) {
        shotIndex++;
        if (shotIndex >= SHOTS.size()) {
            writeReport(mc);
            complete = true;
            return;
        }
        ShotPlan shot = SHOTS.get(shotIndex);
        activeCamPos = shot.camPos;
        activeLookAt = shot.lookAt;
        Vec3 delta = shot.lookAt.subtract(shot.camPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        server.execute(() -> {
            var p = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (p != null) {
                p.serverLevel().setDayTime(shot.dayTime);
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                        p.serverLevel().getGameTime(), shot.dayTime, false));
                if (shot.dayTime < 12000L) {
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.NIGHT_VISION, 400, 0, true, false));
                } else {
                    p.removeEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION);
                }
                if (multiChimera()) {
                    var sLevel = p.serverLevel();
                    boolean lineup = shot.label.equals("lineup");
                    for (PairEntry pair : PAIRS) {
                        boolean active = lineup || pair.evoId == shot.mobId;
                        var origEnt = sLevel.getEntity(pair.origId);
                        var evoEnt = sLevel.getEntity(pair.evoId);
                        if (origEnt != null) {
                            origEnt.setNoGravity(!active);
                            origEnt.teleportTo(active ? pair.origX : pair.centerX, active ? 101.0 : 10.0, active ? pair.origZ : 0.0);
                        }
                        if (evoEnt != null) {
                            evoEnt.setNoGravity(!active);
                            evoEnt.teleportTo(active ? pair.evoX : pair.centerX, active ? 101.0 : 10.0, active ? pair.evoZ : 0.0);
                        }
                    }
                }
                p.teleportTo(p.serverLevel(), shot.camPos.x, shot.camPos.y, shot.camPos.z, yaw, pitch);
            }
        });
        if (mc.level != null) mc.level.setDayTime(shot.dayTime);
        waitUntilTick = ticks + (colossus() ? 60 : (shot.dayTime >= 12000L || shot.label.equals("lineup") ? 45 : 30));
    }

    private static void recordPairStats(Minecraft mc, ShotPlan shot) {
        if (shot.label.equals("lineup") || (!shot.filename.endsWith("_day.png") && !colossus())) return;
        PairEntry pair = null;
        for (PairEntry p : PAIRS) {
            if (p.evoId == shot.mobId) {
                pair = p;
                break;
            }
        }
        if (pair == null) return;
        String line = formatPairReport(mc, pair);
        if (line != null) REPORT_LINES.put(pair.id, line);
    }

    private static String formatPairReport(Minecraft mc, PairEntry pair) {
        var entity = mc.level != null ? mc.level.getEntity(pair.evoId) : null;
        if (entity instanceof BlacklightInfectedHost host) {
            var renderer = mc.getEntityRenderDispatcher().getRenderer(host);
            var genes = host.tissueInheritance();
            int chimeraPieces = com.codex.blacklight.client.renderer.ChimeraTissue.cachedPieceCount(host.getUUID());
            return String.format(Locale.ROOT,
                    "- %s | size=%.2fx%.2f | scale=%.3f | evolved=%s | infiniteChimera=%s | age=%d | meals=%d | organs=%d | sources=%s | chimeraPieces=%d | renderer=%s%n",
                    pair.id, host.getBbWidth(), host.getBbHeight(),
                    host.tissueBodyScale(), host.isEvolved(), host.isInfiniteChimera(),
                    host.tissueAge(), genes.meals(), genes.acquiredOrgans(),
                    genes.sources().keySet(), chimeraPieces,
                    renderer != null ? renderer.getClass().getName() : "null");
        }
        if (entity instanceof Mob mob) {
            var renderer = mc.getEntityRenderDispatcher().getRenderer(mob);
            boolean citadel = renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> living
                    && com.codex.blacklight.client.renderer.CitadelNativeGeometry.isAdapted(living.getModel());
            var geoStats = GeoNativeVisualAdapter.lastFrame(mob).map(Object::toString).orElse("none");
            var genes = NativeTissue.inheritance(mob);
            int chimeraPieces = com.codex.blacklight.client.renderer.ChimeraTissue.cachedPieceCount(mob.getUUID());
            return String.format(Locale.ROOT,
                    "- %s | size=%.2fx%.2f | scale=%.3f | renderer=%s | active=%s | age=%d | qualified=%s | organs=%d | sources=%s | chimeraPieces=%d | geo=%s | citadel=%s%n",
                    pair.id, mob.getBbWidth(), mob.getBbHeight(),
                    NativeInfection.bodyScale(mob),
                    renderer != null ? renderer.getClass().getName() : "null",
                    NativeInfection.active(mob),
                    NativeInfection.age(mob),
                    genes.qualified(),
                    genes.acquiredOrgans(),
                    genes.sources().keySet(),
                    chimeraPieces,
                    geoStats,
                    citadel);
        }
        return null;
    }

    private static void writeReport(Minecraft mc) {
        try {
            Path output = outputDir(mc);
            Files.createDirectories(output);
            var sb = new StringBuilder();
            sb.append("Blacklight Modded Evolution Visual QA Report\n");
            sb.append("Pairs captured: ").append(PAIRS.size()).append('\n');
            for (PairEntry pair : PAIRS) {
                String line = REPORT_LINES.get(pair.id);
                if (line == null) line = formatPairReport(mc, pair);
                if (line != null) sb.append(line);
            }
            Files.writeString(output.resolve("report.txt"), sb.toString());
        } catch (Exception ex) {
            throw new RuntimeException("Failed to write QA report", ex);
        }
    }

    @SubscribeEvent
    public static void renderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !enabled() || !shotPending || done) return;
        var mc = Minecraft.getInstance();
        if (mc.getMainRenderTarget().width != WIDTH || mc.getMainRenderTarget().height != HEIGHT) return;
        try {
            ShotPlan shot = SHOTS.get(shotIndex);
            Path output = outputDir(mc);
            Files.createDirectories(output);
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                if (image.getWidth() != WIDTH || image.getHeight() != HEIGHT) return;
                image.writeToFile(output.resolve(shot.filename));
            }
            recordPairStats(mc, shot);
            shotPending = false;
            var server = mc.getSingleplayerServer();
            if (server != null) advanceShot(mc, server);
        } catch (Exception ex) {
            throw new RuntimeException("Failed to capture screenshot", ex);
        }
    }

    @SubscribeEvent
    public static void cancelHand(RenderHandEvent event) {
        if (enabled()) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void positionCamera(ViewportEvent.ComputeCameraAngles event) {
        if (!enabled() || activeCamPos == null || activeLookAt == null) return;
        Vec3 delta = activeLookAt.subtract(activeCamPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        event.setYaw(yaw);
        event.setPitch(pitch);
        event.setRoll(0.0F);
        var access = (PrototypeCameraAccess) event.getCamera();
        access.blacklight$setPosition(activeCamPos);
        access.blacklight$setRotation(yaw, pitch);
    }
}
