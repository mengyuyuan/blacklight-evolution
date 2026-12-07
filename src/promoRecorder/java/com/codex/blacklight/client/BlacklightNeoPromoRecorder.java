package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.apex.ApexService;
import com.codex.blacklight.client.camera.OpeningAwakeningCamera;
import com.codex.blacklight.client.screen.OpeningChoiceScreen;
import com.codex.blacklight.network.ApexPayloads;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Opt-in 1.2.0 trailer live-camera recorder for NeoForge 1.21.1 (-PrecordPromoNeo=true).
 * Records the real in-game Apex Gene Mode cosmic awakening cutscene + choice screen + sky crescendo
 * into D:\Blacklight-Promo-Work\raw_frames\clip00_apex_opening.
 * Excluded from all production JARs.
 */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class BlacklightNeoPromoRecorder {

    private static final boolean ENABLED = Boolean.getBoolean("blacklight.recordPromoNeo");
    private static final String SCENE_NAME = "clip00_apex_opening";
    private static final Path OUT_ROOT = Path.of("D:\\Blacklight-Promo-Work\\raw_frames");
    private static final String WORLD = "BlacklightPromoApex_" + System.currentTimeMillis();
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;

    private static boolean creating;
    private static boolean setupDone;
    private static boolean guiScaleApplied;
    private static volatile boolean finished;
    private static volatile boolean stoppingClient;
    private static volatile int tick = -1;
    private static volatile boolean recording;
    private static volatile boolean introTriggered;
    private static volatile boolean choiceSubmitted;
    private static volatile int choiceTicks;
    private static volatile boolean sawCrescendo;
    private static volatile int settleTicks;

    private static final Map<String, AtomicInteger> SCENE_COUNTERS = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "promo-neo-png");
        t.setDaemon(true);
        return t;
    });
    private static long lastCaptureNs = 0L;

    private BlacklightNeoPromoRecorder() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTickPost(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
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
            mc.options.renderDistance().set(10);
            mc.options.simulationDistance().set(8);
            mc.options.guiScale().set(2);
            mc.options.framerateLimit().set(60);
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_DOMOBLOOT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel(
                    WORLD,
                    new LevelSettings(WORLD, GameType.SURVIVAL, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(90210L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
            return;
        }

        MinecraftServer server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null
                || !server.getWorldData().getLevelName().equals(WORLD)) {
            return;
        }

        if (!guiScaleApplied) {
            guiScaleApplied = true;
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
        }
        mc.getToasts().clear();

        if (!setupDone) {
            setupDone = true;
            OpeningAwakeningCamera.clearClientState();
            if (mc.screen != null) mc.setScreen(null);
            server.execute(() -> initArena(server));
            return;
        }

        tick++;

        if (tick == 18 && !introTriggered) {
            introTriggered = true;
            recording = true;
            BlacklightNeoMod.LOGGER.info("PROMO_CUTSCENE: Triggering Apex intro at tick={}, capturedFrames={}",
                    tick, currentFrameCount());
            server.execute(() -> {
                var players = server.getPlayerList().getPlayers();
                if (!players.isEmpty()) {
                    ApexService.triggerIntro(players.get(0), true);
                }
            });
            return;
        }

        if (!introTriggered) {
            return;
        }

        OpeningAwakeningCamera.Phase phase = OpeningAwakeningCamera.phase();
        if (phase == OpeningAwakeningCamera.Phase.ACT5_CHOICE && !choiceSubmitted) {
            if (choiceTicks == 0) {
                BlacklightNeoMod.LOGGER.info("PROMO_CUTSCENE: ACT5_CHOICE opened at tick={}, frame={}",
                        tick, currentFrameCount());
            }
            if (!(mc.screen instanceof OpeningChoiceScreen)) {
                // Wait briefly for OpeningChoiceScreen to appear on screen
                choiceTicks++;
                return;
            }
            choiceTicks++;
            if (choiceTicks >= 28) {
                choiceSubmitted = true;
                BlacklightNeoMod.LOGGER.info("PROMO_CUTSCENE: Submitting ApexChoicePayload(true, true) + SkyCrescendo at tick={}, frame={}",
                        tick, currentFrameCount());
                PacketDistributor.sendToServer(new ApexPayloads.ApexChoicePayload(true, true));
                OpeningAwakeningCamera.beginSkyCrescendo();
                mc.setScreen(null);
                sawCrescendo = true;
            }
        } else if (phase == OpeningAwakeningCamera.Phase.ACT6_SKY_CRESCENDO) {
            sawCrescendo = true;
        } else if (sawCrescendo && phase == OpeningAwakeningCamera.Phase.IDLE) {
            settleTicks++;
            if (settleTicks >= 16) {
                BlacklightNeoMod.LOGGER.info("PROMO_CUTSCENE: Finished ACT6_SKY_CRESCENDO settle at tick={}, totalFrames={}",
                        tick, currentFrameCount());
                recording = false;
                finished = true;
            }
        } else if (tick > 520) {
            BlacklightNeoMod.LOGGER.warn("PROMO_CUTSCENE: Timeout safety stop at tick={}, phase={}, totalFrames={}",
                    tick, phase, currentFrameCount());
            recording = false;
            finished = true;
        }
    }

    private static int currentFrameCount() {
        AtomicInteger c = SCENE_COUNTERS.get(SCENE_NAME);
        return c == null ? 0 : c.get();
    }

    private static void initArena(MinecraftServer server) {
        ServerLevel level = server.overworld();
        level.setDayTime(12300L);
        level.setWeatherParameters(6000, 0, false, false);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(false, server);

        // Gothic obsidian & deepslate plaza for ACT4 descent & ACT6 sky crescendo
        for (int x = -28; x <= 28; x++) {
            for (int z = -20; z <= 32; z++) {
                int h = Math.abs(x * 31 + z * 17) % 11;
                Block floor = h < 6 ? Blocks.DEEPSLATE_TILES : h < 9 ? Blocks.POLISHED_BLACKSTONE : Blocks.COBBLED_DEEPSLATE;
                if ((Math.floorMod(x, 6) == 0 && Math.floorMod(z, 6) == 0)) {
                    floor = Blocks.SEA_LANTERN;
                } else if (Math.abs(x) <= 2 && Math.abs(z) <= 2 && (Math.abs(x) == 2 || Math.abs(z) == 2)) {
                    floor = Blocks.CRYING_OBSIDIAN;
                }
                level.setBlock(new BlockPos(x, -61, z), floor.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = -60; y <= -38; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }

        int[][] pillars = {
            {-13, 15, 11}, {12, 15, 12}, {-16, 4, 8}, {15, 4, 9},
            {-9, 22, 14}, {8, 22, 13}, {-15, -10, 7}, {14, -10, 7}
        };
        for (int[] pl : pillars) {
            int px = pl[0], pz = pl[1], height = pl[2];
            for (int dy = 0; dy < height; dy++) {
                for (int dx = 0; dx <= 1; dx++) {
                    for (int dz = 0; dz <= 1; dz++) {
                        Block b = (dy == height - 1 || dy % 4 == 2) ? Blocks.CRYING_OBSIDIAN : Blocks.DEEPSLATE_BRICKS;
                        level.setBlock(new BlockPos(px + dx, -60 + dy, pz + dz), b.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
            level.setBlock(new BlockPos(px, -60 + height, pz), Blocks.SOUL_LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        for (int x = -10; x <= 10; x += 5) {
            for (int z = -4; z <= 14; z += 4) {
                level.setBlock(new BlockPos(x, -58, z), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 14), Block.UPDATE_CLIENTS);
                level.setBlock(new BlockPos(x, -54, z), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 13), Block.UPDATE_CLIENTS);
            }
        }

        if (server.getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
        sp.setGameMode(GameType.SURVIVAL);
        sp.setInvulnerable(true);
        sp.setHealth(sp.getMaxHealth());
        sp.getFoodData().setFoodLevel(20);
        sp.getInventory().clearContent();
        sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        sp.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        sp.inventoryMenu.broadcastFullState();
        sp.connection.teleport(0.5D, -60.0D, 0.5D, 90.0F, -12.0F);
        sp.setYBodyRot(90.0F);
        sp.setYHeadRot(90.0F);
    }

    @EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
    public static final class ClientCapture {

        private ClientCapture() {}

        @SubscribeEvent
        public static void onRenderFramePost(RenderFrameEvent.Post event) {
            if (!ENABLED) return;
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
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.stop();
                }
                return;
            }

            if (!recording) return;

            long nowNs = System.nanoTime();
            if (lastCaptureNs != 0L && (nowNs - lastCaptureNs) < 32_000_000L) {
                return;
            }
            lastCaptureNs = nowNs;

            Path sceneDir = OUT_ROOT.resolve(SCENE_NAME);
            try {
                Files.createDirectories(sceneDir);
            } catch (IOException ignored) {}
            int idx = SCENE_COUNTERS.computeIfAbsent(SCENE_NAME, k -> new AtomicInteger(0)).incrementAndGet();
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
    }
}
