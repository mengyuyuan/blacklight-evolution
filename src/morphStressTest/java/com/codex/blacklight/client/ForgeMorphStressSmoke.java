package com.codex.blacklight.client;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.DisguiseTogglePayload;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.PowerMorph;
import com.codex.blacklight.power.UtilityPowerSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

/**
 * Automated Real-Client + Integrated Server Multi-Mod Stress QA for Forge 1.20.1.
 * Loaded ONLY when -PmorphStressTest=true; excluded from all release JARs.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ForgeMorphStressSmoke {
    private static final String WORLD = "Forge Morph Stress QA " + System.currentTimeMillis();
    private static final JsonArray CASES = new JsonArray();
    private static final JsonArray MODDED_RESULTS = new JsonArray();
    private static final List<EntityType<? extends Mob>> MODDED_QUEUE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<EntityType<? extends Mob>> MODDED_STEP_QUEUE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<EntityType<? extends Mob>> STRESS_FORMS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<Mob> STRESS_TARGETS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<Double> STRESS_MSPT_SAMPLES = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<Integer> STRESS_FPS_SAMPLES = new java.util.concurrent.CopyOnWriteArrayList<>();

    private static volatile boolean moddedPhaseStarted, modListReady, stepPhaseStarted, combatStressStarted, finalTeardownStarted;
    private static volatile int modIdx, modSub, stepIdx, stepSub, stressTick, stressFormIdx, stressSkillCursor, moddedPassedCount, stepTotalWait;
    private static volatile int apexServerMorphStage = -1, apexServerCombatStage = -1;
    private static volatile boolean apexServerWorldActive = true;
    private static volatile double stressInitialHp, stressPeakHeapMb;
    private static volatile int stressSkillsFired;
    private static JsonObject stressMetricsJson = new JsonObject();
    private static volatile JsonObject pendingModEntry;
    private static volatile String pendingModIssue = "";
    private static volatile boolean pendingModOk = true;
    private static boolean creating, setup, done;
    private static int tick;

    private static boolean holdUp, holdSprint, holdJump;
    private static double maxStepY = -999, afterStepY = 999, afterStepZ = -999;
    private static double sprintStartZ, sprintEndZ;
    private static boolean sawClientSprinting;
    private static double jumpMaxY = -999;
    private static double spiderClimbMaxY = -999;
    private static double blazeMaxY = -999, blazeHoverY = -999;
    private static int dolphinClientAir = -1, dolphinClientMaxAir = -1;
    private static volatile int dolphinServerAir = -1, dolphinServerMaxAir = -1;
    private static long observedCd0 = -1, observedCd1 = -1;
    private static volatile Husk activeDummy;
    private static volatile float dummyInitialHp = 100F;
    private static final List<String> ERRORS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private ForgeMorphStressSmoke() {}

    private static boolean enabled() {
        return Boolean.getBoolean("blacklight.morphStressTest");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (!enabled() || done) return;
        var mc = Minecraft.getInstance();
        if (e.phase == TickEvent.Phase.START) {
            if (mc.player == null || mc.level == null) return;
            if (com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) {
                com.codex.blacklight.client.camera.OpeningAwakeningCamera.clearClientState();
            }
            mc.options.keyUp.setDown(holdUp);
            mc.options.keySprint.setDown(holdSprint);
            mc.options.keyJump.setDown(holdJump);
            return;
        }
        if (e.phase != TickEvent.Phase.END) return;

        GLFW.glfwHideWindow(mc.getWindow().getWindow());
        mc.mouseHandler.releaseMouse();
        mc.options.pauseOnLostFocus = false;

        if (mc.screen instanceof AccessibilityOnboardingScreen) {
            mc.setScreen(new TitleScreen());
            return;
        }
        if (!creating && mc.screen instanceof TitleScreen) {
            creating = true;
            mc.options.renderDistance().set(4);
            mc.options.simulationDistance().set(5);
            mc.createWorldOpenFlows().createFreshLevel(
                    WORLD,
                    new LevelSettings(WORLD, GameType.SURVIVAL, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(55331L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            return;
        }
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null
                || !mc.getSingleplayerServer().getWorldData().getLevelName().equals(WORLD)) {
            return;
        }
        mc.mouseHandler.releaseMouse();
        if (com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) {
            com.codex.blacklight.client.camera.OpeningAwakeningCamera.clearClientState();
        }
        if (mc.screen != null) mc.setScreen(null);

        if (!setup) {
            setup = true;
            runOnServer(mc, sp -> {
                ServerLevel sl = sp.serverLevel();
                sl.setDayTime(6000);
                sl.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, sl.getServer());
                for (int x = -12; x <= 12; x++) {
                    for (int z = -8; z <= 35; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 100, z), Blocks.STONE.defaultBlockState());
                        for (int cy = 101; cy <= 108; cy++) {
                            sl.setBlockAndUpdate(new BlockPos(x, cy, z), Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                for (int x = -3; x <= 3; x++) {
                    for (int z = 10; z <= 14; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 101, z), Blocks.STONE_BRICKS.defaultBlockState());
                    }
                }
                for (int x = -3; x <= 3; x++) {
                    for (int y = 101; y <= 105; y++) {
                        sl.setBlockAndUpdate(new BlockPos(x, y, 26), Blocks.COBBLESTONE.defaultBlockState());
                    }
                }
                for (int x = 5; x <= 7; x++) {
                    for (int z = 1; z <= 3; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 97, z), Blocks.STONE.defaultBlockState());
                        for (int y = 98; y <= 100; y++) {
                            sl.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                        }
                    }
                }
                var st = ModAttachments.getData(sp, ModAttachments.PLAYER_STATE);
                st.infect();
                st.setPrototypeMode(true);
                ModAttachments.setData(sp, ModAttachments.PLAYER_STATE, st);
                sp.setGameMode(GameType.SURVIVAL);
                sp.setInvulnerable(true);
                sp.getFoodData().setFoodLevel(20);
                sp.teleportTo(sl, 0.5, 101.0, 2.0, 0.0F, 0.0F);
            });
            return;
        }

        tick++;
        int t = tick;
        try {
            if (t == 10) {
                runOnServer(mc, sp -> {
                    Mob mob = EntityType.HORSE.create(sp.serverLevel());
                    if (mob != null) {
                        DisguiseIdentity id = DisguiseIdentity.capture(mob, true);
                        DisguiseSystem.captured(sp, id);
                    }
                });
            }
            if (t == 14) {
                PacketDistributor.sendToServer(new DisguiseTogglePayload());
            }
            if (t == 48) {
                float cWidth = mc.player.getBbWidth();
                float cHeight = mc.player.getBbHeight();
                boolean cActive = DisguiseSystem.active(mc.player);
                runOnServer(mc, sp -> {
                    boolean sActive = DisguiseSystem.active(sp);
                    Mob body = MorphBodyManager.activeBody(sp);
                    double step = sp.getStepHeight();
                    double jump = MorphMovementProfile.jumpStrength(body,
                            ModAttachments.getData(sp, ModAttachments.DISGUISE_IDENTITY).profile().stats(), "minecraft:horse");
                    JsonObject obj = new JsonObject();
                    obj.addProperty("case", "horse-morph-hitbox-sync");
                    obj.addProperty("clientActive", cActive);
                    obj.addProperty("serverActive", sActive);
                    obj.addProperty("clientWidth", cWidth);
                    obj.addProperty("serverWidth", sp.getBbWidth());
                    obj.addProperty("clientHeight", cHeight);
                    obj.addProperty("serverHeight", sp.getBbHeight());
                    obj.addProperty("stepHeight", step);
                    obj.addProperty("jumpStrength", jump);
                    obj.addProperty("bodyNoPhysics", body != null && body.noPhysics);
                    boolean ok = cActive && sActive
                            && Math.abs(cWidth - sp.getBbWidth()) < 0.03F && cWidth > 1.2F
                            && Math.abs(cHeight - sp.getBbHeight()) < 0.03F
                            && step >= 0.99D && jump >= 0.60D
                            && body != null && body.noPhysics && !body.isPushable();
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("horse-morph-hitbox-sync failed");
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 7.5, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                maxStepY = -999; afterStepY = 999; afterStepZ = -999;
                holdUp = true; holdSprint = false; holdJump = false;
            }
            if (t >= 50 && t <= 101) {
                if (mc.player.getZ() >= 9.5 && mc.player.getZ() <= 14.8) maxStepY = Math.max(maxStepY, mc.player.getY());
                if (mc.player.getZ() >= 15.2) afterStepY = Math.min(afterStepY, mc.player.getY());
                afterStepZ = Math.max(afterStepZ, mc.player.getZ());
            }
            if (t == 102) {
                holdUp = false;
                boolean ok = maxStepY >= 101.95 && afterStepZ >= 15.5 && afterStepY <= 101.08;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "horse-step-up-and-down");
                obj.addProperty("maxStepY", maxStepY);
                obj.addProperty("afterStepY", afterStepY);
                obj.addProperty("afterStepZ", afterStepZ);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("horse-step failed");
                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, -4.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    sp.setSprinting(false);
                });
                sprintStartZ = -4.0; sprintEndZ = -4.0; sawClientSprinting = false;
                holdUp = true; holdSprint = true;
            }
            if (t >= 104 && t <= 134) {
                if (mc.player.isSprinting()) sawClientSprinting = true;
                sprintEndZ = Math.max(sprintEndZ, mc.player.getZ());
            }
            if (t == 135) {
                holdUp = false; holdSprint = false;
                double dist = sprintEndZ - sprintStartZ;
                boolean ok = sawClientSprinting && dist >= 5.5;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "horse-sprint");
                obj.addProperty("sawClientSprinting", sawClientSprinting);
                obj.addProperty("distanceZ", dist);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("horse-sprint failed");
                runOnServer(mc, sp -> {
                    sp.setSprinting(false);
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                jumpMaxY = -999;
            }
            if (t == 138) holdJump = true;
            if (t == 143) holdJump = false;
            if (t >= 138 && t <= 166) jumpMaxY = Math.max(jumpMaxY, mc.player.getY());
            if (t == 167) {
                double jumpHeight = jumpMaxY - 101.0;
                boolean ok = jumpHeight >= 1.45;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "horse-jump");
                obj.addProperty("jumpHeight", jumpHeight);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("horse-jump failed");
                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    Husk dummy = EntityType.HUSK.create(sp.serverLevel());
                    dummy.setNoAi(true);
                    dummy.moveTo(0.5, 101.0, 4.2, 180.0F, 0.0F);
                    dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
                    dummy.setHealth(100.0F);
                    sp.serverLevel().addFreshEntity(dummy);
                    activeDummy = dummy;
                    dummyInitialHp = dummy.getHealth();
                });
            }
            if (t == 171) PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(0, 0.5F));
            if (t == 175) observedCd0 = ClientMorphState.cooldownRemainingTicks(0, mc.level.getGameTime());
            if (t == 184) PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.5F));
            if (t == 188) observedCd1 = ClientMorphState.cooldownRemainingTicks(1, mc.level.getGameTime());
            if (t == 202) {
                runOnServer(mc, sp -> {
                    float endHp = activeDummy != null ? activeDummy.getHealth() : dummyInitialHp;
                    int aimPigs = sp.serverLevel().getEntitiesOfClass(Mob.class, new AABB(-20, 90, -20, 20, 120, 40),
                            MorphBodyManager::isAimAnchor).size();
                    boolean ok = endHp <= dummyInitialHp - 8.0F && aimPigs == 0 && observedCd0 > 0 && observedCd1 > 0;
                    JsonObject obj = new JsonObject();
                    obj.addProperty("case", "horse-skills-kick-and-charge");
                    obj.addProperty("endHp", endHp);
                    obj.addProperty("cd0", observedCd0);
                    obj.addProperty("cd1", observedCd1);
                    obj.addProperty("strayAimPigs", aimPigs);
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("horse-skills failed");
                    if (activeDummy != null) { activeDummy.discard(); activeDummy = null; }
                });
            }
            if (t == 208) {
                runOnServer(mc, sp -> {
                    morphInstant(sp, EntityType.SPIDER);
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 23.8, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
            }
            if (t == 220) { spiderClimbMaxY = -999; holdUp = true; }
            if (t >= 221 && t <= 262) spiderClimbMaxY = Math.max(spiderClimbMaxY, mc.player.getY());
            if (t == 263) {
                holdUp = false;
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.4F));
                boolean cActive = DisguiseSystem.active(mc.player);
                boolean ok = cActive && spiderClimbMaxY >= 102.5 && mc.player.getBbWidth() > 1.2F && mc.player.getBbHeight() < 1.1F;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "spider-climb-and-hitbox");
                obj.addProperty("climbMaxY", spiderClimbMaxY);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("spider-climb failed");
            }
            if (t == 272) {
                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    morphInstant(sp, EntityType.BLAZE);
                });
                blazeMaxY = -999;
            }
            if (t == 284) holdJump = true;
            if (t == 306) holdJump = false;
            if (t >= 284 && t <= 314) blazeMaxY = Math.max(blazeMaxY, mc.player.getY());
            if (t == 322) {
                blazeHoverY = mc.player.getY();
                boolean cActive = DisguiseSystem.active(mc.player);
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.5F));
                boolean ok = cActive && blazeMaxY >= 103.0 && blazeHoverY >= 102.0;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "blaze-flight-and-volley");
                obj.addProperty("blazeMaxY", blazeMaxY);
                obj.addProperty("blazeHoverY", blazeHoverY);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("blaze-flight failed");
            }
            if (t == 330) {
                runOnServer(mc, sp -> {
                    morphInstant(sp, EntityType.DOLPHIN);
                    sp.teleportTo(sp.serverLevel(), 6.5, 98.5, 2.5, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
            }
            if (t == 364) {
                dolphinClientAir = mc.player.getAirSupply();
                dolphinClientMaxAir = mc.player.getMaxAirSupply();
                boolean cActive = DisguiseSystem.active(mc.player);
                runOnServer(mc, sp -> {
                    dolphinServerAir = sp.getAirSupply();
                    dolphinServerMaxAir = sp.getMaxAirSupply();
                });
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.4F));
                boolean ok = cActive && dolphinClientAir >= dolphinClientMaxAir - 2;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "dolphin-aquatic-breath-and-dash");
                obj.addProperty("air", dolphinClientAir);
                obj.addProperty("maxAir", dolphinClientMaxAir);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("dolphin-aquatic failed");
            }
            if (t == 370) {
                boolean prevWindowActive = mc.isWindowActive();
                mc.setWindowActive(true);
                boolean isolationActive = MorphKeyRouter.isMorphKeyIsolationActive();
                boolean moveFree = !MorphKeyRouter.shouldSuppressMapping(mc.options.keyUp)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keyDown)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keyLeft)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keyRight)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keyJump)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keyShift)
                        && !MorphKeyRouter.shouldSuppressMapping(mc.options.keySprint)
                        && !MorphKeyRouter.shouldSuppressMapping(DisguiseControls.SWITCH);
                mc.setWindowActive(prevWindowActive);
                boolean forbiddenRejected = MorphKeyPool.isForbiddenBind(87) && MorphKeyPool.isForbiddenBind(32)
                        && MorphKeyPool.isForbiddenBind(341) && MorphKeyPool.isForbiddenBind(88);
                boolean mouseClaimed = MorphKeyRouter.claimsMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)
                        && MorphKeyRouter.claimsMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
                boolean ok = DisguiseSystem.active(mc.player) && mc.screen == null
                        && isolationActive && moveFree && forbiddenRejected && mouseClaimed
                        && dolphinServerAir >= dolphinServerMaxAir - 2;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "keybind-isolation-and-safety");
                obj.addProperty("isolationActive", isolationActive);
                obj.addProperty("movementKeysFree", moveFree);
                obj.addProperty("forbiddenRejected", forbiddenRejected);
                obj.addProperty("mouseSkillsClaimed", mouseClaimed);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("keybind-isolation failed");
            }
            if (t == 375) {
                runOnServer(mc, sp -> sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F));
                PacketDistributor.sendToServer(new DisguiseTogglePayload());
            }
            if (t == 410) {
                float cw = mc.player.getBbWidth();
                boolean stillMorphedClient = DisguiseSystem.active(mc.player);
                runOnServer(mc, sp -> {
                    boolean activeS = DisguiseSystem.active(sp);
                    Mob body = MorphBodyManager.activeBody(sp);
                    boolean ok = !stillMorphedClient && !activeS && body == null
                            && Math.abs(cw - 0.6F) < 0.05F && Math.abs(sp.getBbWidth() - 0.6F) < 0.05F;
                    JsonObject obj = new JsonObject();
                    obj.addProperty("case", "clean-unmorph-teardown");
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("unmorph failed");
                });
            }
            if (t == 412) {
                runOnServer(mc, sp -> {
                    var evo = ModAttachments.getData(sp, ModAttachments.APEX_EVOLUTION).copy();
                    evo.setStage(com.codex.blacklight.apex.ApexWorldData.MAX_STAGE);
                    evo.setWorldEpoch(com.codex.blacklight.apex.ApexWorldData.get(sp.server).worldEpoch());
                    ModAttachments.setData(sp, ModAttachments.APEX_EVOLUTION, evo);
                    ModAttachments.syncData(sp, ModAttachments.APEX_EVOLUTION);
                    com.codex.blacklight.apex.ApexService.syncPlayer(sp);
                    apexServerMorphStage = com.codex.blacklight.apex.ApexVirusEngine.effectiveMorphStage(sp);
                    apexServerCombatStage = com.codex.blacklight.apex.ApexVirusEngine.effectiveStage(sp);
                    apexServerWorldActive = com.codex.blacklight.apex.ApexWorldData.get(sp.server).active();
                });
            }
            if (t == 417) {
                int clientSlots = ApexClientState.maxMorphSkillSlots(mc.player);
                int clientMorphStage = ApexClientState.effectiveMorphStage(mc.player);
                boolean ok = !apexServerWorldActive && apexServerMorphStage == 5 && apexServerCombatStage == 0
                        && clientMorphStage == 5 && clientSlots == 6;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "apex-stage5-inactive-isolation");
                obj.addProperty("serverWorldActive", apexServerWorldActive);
                obj.addProperty("serverMorphStage", apexServerMorphStage);
                obj.addProperty("serverCombatStage", apexServerCombatStage);
                obj.addProperty("clientMorphStage", clientMorphStage);
                obj.addProperty("clientMaxSkillSlots", clientSlots);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("apex-stage5-inactive-isolation failed");
            }
            if (t == 419) prepareModdedStressSuites(mc);
            if (moddedPhaseStarted && t >= 423) tickModdedStressSuites(mc);
        } catch (Throwable err) {
            ERRORS.add(err.toString());
            finish(mc, err);
        }
    }

    private static void morphInstant(ServerPlayer sp, EntityType<? extends Mob> type) {
        Mob mob = type.create(sp.serverLevel());
        if (mob == null) return;
        DisguiseIdentity id = DisguiseIdentity.capture(mob, true);
        DisguiseSystem.captured(sp, id);
        com.codex.blacklight.movement.PrototypeMovementSystem.suspendForTransport(sp);
        var ps = ModAttachments.getData(sp, ModAttachments.PLAYER_STATE);
        ps.activate(PowerForm.NONE);
        com.codex.blacklight.movement.WingFlightSystem.stop(sp);
        ModAttachments.setData(sp, ModAttachments.WING_FLIGHT, com.codex.blacklight.movement.WingFlightState.EMPTY);
        int mask = ModAttachments.getData(sp, ModAttachments.UTILITY_POWERS) & ~(UtilityPowerSystem.DEFENSE | PowerForm.SOVEREIGN_WINGS.bit());
        ModAttachments.setData(sp, ModAttachments.UTILITY_POWERS, mask);
        ModAttachments.setData(sp, ModAttachments.POWER_MORPH, PowerMorph.NONE);
        ps.setDisguised(true);
        ModAttachments.setData(sp, ModAttachments.PLAYER_STATE, ps);
        ModAttachments.setData(sp, ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
        MorphBodyManager.ensureAndTickBody(sp);
        sp.refreshDimensions();
    }

    private static void runOnServer(Minecraft mc, java.util.function.Consumer<ServerPlayer> fn) {
        mc.getSingleplayerServer().execute(() -> {
            var players = mc.getSingleplayerServer().getPlayerList().getPlayers();
            if (!players.isEmpty()) fn.accept(players.get(0));
        });
    }

    private static int readClientFps(Minecraft mc) {
        try {
            var m = mc.getClass().getMethod("getFps");
            return ((Number) m.invoke(mc)).intValue();
        } catch (Throwable ignored) {}
        try {
            String s = mc.fpsString;
            if (s != null && !s.isBlank()) {
                int sp = s.indexOf(' ');
                return Integer.parseInt(sp > 0 ? s.substring(0, sp) : s.trim());
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static void finish(Minecraft mc, Throwable fatal) {
        done = true;
        holdUp = holdSprint = holdJump = false;
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
        mc.options.keyJump.setDown(false);
        JsonObject report = new JsonObject();
        report.addProperty("passed", fatal == null && ERRORS.isEmpty() && CASES.size() >= 12);
        report.addProperty("caseCount", CASES.size());
        report.addProperty("moddedTested", MODDED_RESULTS.size());
        report.addProperty("moddedPassed", moddedPassedCount);
        report.add("stressMetrics", stressMetricsJson);
        report.add("cases", CASES);
        report.add("moddedMobs", MODDED_RESULTS);
        JsonArray errs = new JsonArray();
        for (String s : ERRORS) errs.add(s);
        if (fatal != null) errs.add(fatal.toString());
        report.add("errors", errs);
        if (mc.getSingleplayerServer() != null) {
            runOnServer(mc, sp -> {
                if (activeDummy != null) { activeDummy.discard(); activeDummy = null; }
                for (Mob m : STRESS_TARGETS) {
                    if (m != null && m.isAlive()) m.discard();
                }
                STRESS_TARGETS.clear();
            });
        }
        try {
            Path out = mc.gameDirectory.toPath().resolve("morph-stress-qa.json");
            Files.writeString(out, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception ignored) {}
        mc.stop();
    }

    @SuppressWarnings("unchecked")
    private static void prepareModdedStressSuites(Minecraft mc) {
        moddedPhaseStarted = true;
        runOnServer(mc, sp -> {
            ServerLevel sl = sp.serverLevel();
            Husk dummy = EntityType.HUSK.create(sl);
            if (dummy != null) {
                dummy.setNoAi(true);
                dummy.moveTo(0.5, 101.0, 4.2, 180.0F, 0.0F);
                dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
                dummy.setHealth(200.0F);
                sl.addFreshEntity(dummy);
                activeDummy = dummy;
                dummyInitialHp = 200.0F;
            }
            MODDED_QUEUE.clear();
            MODDED_STEP_QUEUE.clear();

            collectNamespaceMobs(sl, "spore", 12, MODDED_QUEUE);
            collectNamespaceMobs(sl, "sculkhorde", 10, MODDED_QUEUE);
            collectNamespaceMobs(sl, "iceandfire", 10, MODDED_QUEUE);
            collectNamespaceMobs(sl, "alexsmobs", 10, MODDED_QUEUE);
            for (String idStr : new String[]{
                    "blacklight:blacklight_hunter",
                    "blacklight:goliath",
                    "blacklight:juggernaut",
                    "blacklight:elizabeth_greene"}) {
                var rl = new ResourceLocation(idStr);
                if (BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                    EntityType<?> et = BuiltInRegistries.ENTITY_TYPE.get(rl);
                    try {
                        var created = et.create(sl);
                        if (created instanceof Mob) MODDED_QUEUE.add((EntityType<? extends Mob>) et);
                        if (created != null) created.discard();
                    } catch (Throwable ignored) {}
                }
            }

            pickLargeMobForStep(sl, "spore", MODDED_STEP_QUEUE);
            pickLargeMobForStep(sl, "sculkhorde", MODDED_STEP_QUEUE);
            pickLargeMobForStep(sl, "iceandfire", MODDED_STEP_QUEUE);
            pickLargeMobForStep(sl, "alexsmobs", MODDED_STEP_QUEUE);
            if (MODDED_STEP_QUEUE.size() < 3) pickLargeMobForStep(sl, "blacklight", MODDED_STEP_QUEUE);

            STRESS_FORMS.clear();
            for (String ns : new String[]{"spore", "sculkhorde", "iceandfire", "alexsmobs", "blacklight"}) {
                int added = 0;
                for (EntityType<? extends Mob> et : MODDED_QUEUE) {
                    if (STRESS_FORMS.size() >= 10) break;
                    if (ns.equals(BuiltInRegistries.ENTITY_TYPE.getKey(et).getNamespace()) && !STRESS_FORMS.contains(et)) {
                        STRESS_FORMS.add(et);
                        if (++added >= 2 && !"blacklight".equals(ns)) break;
                    }
                }
            }
            for (EntityType<? extends Mob> et : MODDED_QUEUE) {
                if (STRESS_FORMS.size() >= 10) break;
                if (!STRESS_FORMS.contains(et)) STRESS_FORMS.add(et);
            }
            modListReady = true;
        });
    }

    @SuppressWarnings("unchecked")
    private static void collectNamespaceMobs(ServerLevel sl, String namespace, int limit, List<EntityType<? extends Mob>> dest) {
        List<EntityType<? extends Mob>> candidates = new ArrayList<>();
        var keys = BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .filter(rl -> namespace.equals(rl.getNamespace()))
                .sorted()
                .toList();
        for (ResourceLocation rl : keys) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
            try {
                var ent = type.create(sl);
                if (ent instanceof Mob) candidates.add((EntityType<? extends Mob>) type);
                if (ent != null) ent.discard();
            } catch (Throwable ignored) {}
        }
        if (candidates.size() <= limit) {
            dest.addAll(candidates);
            return;
        }
        for (int i = 0; i < limit; i++) {
            int idx = (int) Math.floor((i * (double) candidates.size()) / limit);
            EntityType<? extends Mob> chosen = candidates.get(Math.min(candidates.size() - 1, idx));
            if (!dest.contains(chosen)) dest.add(chosen);
        }
    }

    private static void pickLargeMobForStep(ServerLevel sl, String namespace, List<EntityType<? extends Mob>> dest) {
        for (EntityType<? extends Mob> et : MODDED_QUEUE) {
            ResourceLocation rl = BuiltInRegistries.ENTITY_TYPE.getKey(et);
            if (!namespace.equals(rl.getNamespace())) continue;
            try {
                Mob created = et.create(sl);
                if (created != null && (created.getBbWidth() >= 0.85F || created.getBbHeight() >= 1.35F)) {
                    dest.add(et);
                    created.discard();
                    return;
                }
                if (created != null) created.discard();
            } catch (Throwable ignored) {}
        }
    }

    private static void tickModdedStressSuites(Minecraft mc) {
        if (!stepPhaseStarted && !combatStressStarted && !finalTeardownStarted) {
            if (!modListReady || MODDED_QUEUE.isEmpty()) return;
            if (modIdx >= MODDED_QUEUE.size()) {
                stepPhaseStarted = true;
                stepIdx = 0;
                stepSub = 0;
                return;
            }
            EntityType<? extends Mob> type = MODDED_QUEUE.get(modIdx);
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (modSub == 0) {
                pendingModOk = true;
                pendingModIssue = "";
                pendingModEntry = new JsonObject();
                pendingModEntry.addProperty("id", id.toString());
                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    if (activeDummy == null || !activeDummy.isAlive()) {
                        Husk dummy = EntityType.HUSK.create(sp.serverLevel());
                        if (dummy != null) {
                            dummy.setNoAi(true);
                            dummy.moveTo(0.5, 101.0, 4.2, 180.0F, 0.0F);
                            dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
                            dummy.setHealth(200.0F);
                            sp.serverLevel().addFreshEntity(dummy);
                            activeDummy = dummy;
                        }
                    } else {
                        activeDummy.setHealth(200.0F);
                        activeDummy.setPos(0.5, 101.0, 4.2);
                    }
                    Mob probe = type.create(sp.serverLevel());
                    if (probe == null) {
                        pendingModOk = false;
                        pendingModIssue = "create returned null";
                        return;
                    }
                    DisguiseIdentity cap = DisguiseIdentity.capture(probe, true);
                    probe.discard();
                    if (!cap.valid()) {
                        pendingModOk = false;
                        pendingModIssue = "capture invalid";
                        return;
                    }
                    if (cap.profile().skills().isEmpty()) {
                        pendingModOk = false;
                        pendingModIssue = "no skills extracted";
                        return;
                    }
                    if (MorphSkillExtractor.needsSkillRefresh(cap.profile().skills())) {
                        pendingModOk = false;
                        pendingModIssue = "stale vanilla aiStep skills detected";
                    }
                    for (CapturedSkill sk : cap.profile().skills()) {
                        if (sk.displayName() == null || sk.displayName().isBlank() || sk.displayName().matches("\\d+")) {
                            pendingModOk = false;
                            pendingModIssue = "bad skill label: " + sk.displayName();
                            break;
                        }
                    }
                    morphInstant(sp, type);
                });
            } else if (modSub == 7) {
                boolean cActive = DisguiseSystem.active(mc.player);
                float cW = mc.player.getBbWidth();
                float cH = mc.player.getBbHeight();
                Mob cBody = ClientMorphState.bodyEntity(mc.player);
                boolean clientNoSelfPush = cBody != null && !mc.player.canCollideWith(cBody) && !cBody.canCollideWith(mc.player);
                runOnServer(mc, sp -> {
                    boolean sActive = DisguiseSystem.active(sp);
                    Mob body = MorphBodyManager.activeBody(sp);
                    DisguiseIdentity did = ModAttachments.getData(sp, ModAttachments.DISGUISE_IDENTITY);
                    float sW = sp.getBbWidth();
                    float sH = sp.getBbHeight();
                    boolean bodyOk = body != null && body.isAlive() && body.noPhysics && !body.canBeCollidedWith()
                            && !sp.canCollideWith(body) && !body.canCollideWith(sp);
                    boolean dimOk = Math.abs(cW - sW) < 0.05F && Math.abs(cH - sH) < 0.05F;
                    pendingModEntry.addProperty("width", sW);
                    pendingModEntry.addProperty("height", sH);
                    pendingModEntry.addProperty("stepHeight", sp.getStepHeight());
                    pendingModEntry.addProperty("flier", MorphMovementProfile.isFullFlier(body, did));
                    pendingModEntry.addProperty("aquatic", MorphMovementProfile.isAquatic(body, did));
                    pendingModEntry.addProperty("climber", MorphMovementProfile.isWallClimber(body, did));
                    JsonArray skNames = new JsonArray();
                    JsonArray skIds = new JsonArray();
                    for (CapturedSkill sk : did.profile().skills()) {
                        skNames.add(sk.displayName() + "[" + MorphKeyPool.fallbackKeyLabel(sk.boundKeyCode()) + "]");
                        skIds.add(sk.skillId());
                    }
                    pendingModEntry.add("skills", skNames);
                    pendingModEntry.add("skillIds", skIds);
                    if (!cActive || !sActive) {
                        pendingModOk = false;
                        pendingModIssue += " active(" + cActive + "," + sActive + ")";
                    }
                    if (!bodyOk) {
                        pendingModOk = false;
                        pendingModIssue += " bodyUnsafe(null=" + (body == null) + ")";
                    }
                    if (!dimOk) {
                        pendingModOk = false;
                        pendingModIssue += " dimMismatch(c=" + cW + "x" + cH + ",s=" + sW + "x" + sH + ")";
                    }
                    if (!clientNoSelfPush) {
                        pendingModOk = false;
                        pendingModIssue += " clientBodyCollision";
                    }
                });
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(0, 0.35F));
            } else if (modSub == 9 || modSub == 11 || modSub == 13 || modSub == 15 || modSub == 17) {
                int slotToFire = (modSub - 7) / 2;
                DisguiseIdentity cid = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
                if (slotToFire < Math.min(6, cid.profile().skills().size())) {
                    PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slotToFire, 0.45F));
                }
            } else if (modSub == 20) {
                runOnServer(mc, sp -> {
                    int aimPigs = sp.serverLevel().getEntitiesOfClass(Mob.class, new AABB(-25, 90, -25, 25, 130, 45),
                            MorphBodyManager::isAimAnchor).size();
                    if (aimPigs > 0) {
                        pendingModOk = false;
                        pendingModIssue += " strayAimPigs=" + aimPigs;
                    }
                    if (!sp.isAlive()) {
                        pendingModOk = false;
                        pendingModIssue += " playerDead";
                    }
                    pendingModEntry.addProperty("passed", pendingModOk);
                    if (!pendingModIssue.isEmpty()) pendingModEntry.addProperty("issue", pendingModIssue.trim());
                    MODDED_RESULTS.add(pendingModEntry);
                    if (pendingModOk) moddedPassedCount++;
                    else ERRORS.add("modded-mob failed [" + id + "]: " + pendingModIssue);
                });
                modIdx++;
                modSub = 0;
                return;
            }
            modSub++;
            return;
        }

        if (stepPhaseStarted && !combatStressStarted && !finalTeardownStarted) {
            if (stepIdx >= MODDED_STEP_QUEUE.size()) {
                combatStressStarted = true;
                stressTick = 0;
                stressFormIdx = 0;
                stressSkillCursor = 0;
                stressSkillsFired = 0;
                stressPeakHeapMb = 0.0;
                STRESS_MSPT_SAMPLES.clear();
                STRESS_FPS_SAMPLES.clear();
                holdUp = false;
                runOnServer(mc, sp -> {
                    ServerLevel sl = sp.serverLevel();
                    if (activeDummy != null) { activeDummy.discard(); activeDummy = null; }
                    sl.setDayTime(18000);
                    for (int x = -6; x <= 6; x++) {
                        for (int y = 101; y <= 102; y++) {
                            sl.setBlockAndUpdate(new BlockPos(x, y, -1), Blocks.COBBLESTONE.defaultBlockState());
                            sl.setBlockAndUpdate(new BlockPos(x, y, 9), Blocks.COBBLESTONE.defaultBlockState());
                        }
                    }
                    for (int z = -1; z <= 9; z++) {
                        for (int y = 101; y <= 102; y++) {
                            sl.setBlockAndUpdate(new BlockPos(-6, y, z), Blocks.COBBLESTONE.defaultBlockState());
                            sl.setBlockAndUpdate(new BlockPos(6, y, z), Blocks.COBBLESTONE.defaultBlockState());
                        }
                    }
                    STRESS_TARGETS.clear();
                    double totalHp = 0.0;
                    for (int i = 0; i < 16; i++) {
                        EntityType<? extends Mob> et = i < 8 ? EntityType.HUSK : (i < 12 ? EntityType.ZOMBIE : EntityType.PILLAGER);
                        Mob m = et.create(sl);
                        if (m != null) {
                            double rx = -3.0 + (i % 4) * 2.0;
                            double rz = 2.0 + (i / 4) * 1.5;
                            m.moveTo(rx, 101.0, rz, 180.0F, 0.0F);
                            if (m.getAttribute(Attributes.MAX_HEALTH) != null) {
                                m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0);
                            }
                            m.setHealth(200.0F);
                            m.setPersistenceRequired();
                            sl.addFreshEntity(m);
                            STRESS_TARGETS.add(m);
                            totalHp += m.getHealth();
                        }
                    }
                    stressInitialHp = totalHp;
                    sp.teleportTo(sl, 0.5, 101.0, 0.8, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    if (!STRESS_FORMS.isEmpty()) morphInstant(sp, STRESS_FORMS.get(0));
                });
                return;
            }
            EntityType<? extends Mob> stepType = MODDED_STEP_QUEUE.get(stepIdx);
            ResourceLocation stepId = BuiltInRegistries.ENTITY_TYPE.getKey(stepType);
            if (stepSub == 0) {
                maxStepY = -999; afterStepY = 999; afterStepZ = -999;
                runOnServer(mc, sp -> {
                    morphInstant(sp, stepType);
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 7.5, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                holdUp = true;
            } else if (stepSub >= 2 && stepSub <= 58) {
                if (mc.player.getZ() >= 9.5 && mc.player.getZ() <= 14.8) maxStepY = Math.max(maxStepY, mc.player.getY());
                if (mc.player.getZ() >= 15.2) afterStepY = Math.min(afterStepY, mc.player.getY());
                afterStepZ = Math.max(afterStepZ, mc.player.getZ());
            } else if (stepSub == 59) {
                holdUp = false;
                boolean ok = maxStepY >= 101.95 && afterStepZ >= 15.5 && afterStepY <= 101.08;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "modded-step-" + stepId);
                obj.addProperty("maxStepY", maxStepY);
                obj.addProperty("afterStepY", afterStepY);
                obj.addProperty("afterStepZ", afterStepZ);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("modded-step failed [" + stepId + "]");
                stepIdx++;
                stepSub = 0;
                return;
            }
            stepSub++;
            return;
        }

        if (combatStressStarted && !finalTeardownStarted) {
            int st = stressTick++;
            if (st < 200) {
                if (st > 0 && st % 20 == 0 && !STRESS_FORMS.isEmpty()) {
                    final int nextIdx = (++stressFormIdx) % STRESS_FORMS.size();
                    runOnServer(mc, sp -> {
                        sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 0.8, 0.0F, 0.0F);
                        sp.setDeltaMovement(0, 0, 0);
                        morphInstant(sp, STRESS_FORMS.get(nextIdx));
                    });
                }
                if (st % 4 == 2) {
                    DisguiseIdentity cid = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
                    int avail = Math.min(6, cid.profile().skills().size());
                    if (avail > 0) {
                        int slot = (stressSkillCursor++) % avail;
                        PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slot, 0.4F));
                        stressSkillsFired++;
                    }
                }
                STRESS_FPS_SAMPLES.add(readClientFps(mc));
                double heapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024.0 * 1024.0);
                if (heapMb > stressPeakHeapMb) stressPeakHeapMb = heapMb;
                runOnServer(mc, sp -> STRESS_MSPT_SAMPLES.add((double) sp.server.getAverageTickTime()));
                return;
            }
            if (st == 202) {
                runOnServer(mc, sp -> {
                    double remHp = 0.0;
                    int aliveTargets = 0;
                    for (Mob m : STRESS_TARGETS) {
                        if (m != null && m.isAlive()) {
                            remHp += Math.max(0.0F, m.getHealth());
                            aliveTargets++;
                            m.discard();
                        }
                    }
                    STRESS_TARGETS.clear();
                    int aimPigs = sp.serverLevel().getEntitiesOfClass(Mob.class, new AABB(-25, 90, -25, 25, 130, 45),
                            MorphBodyManager::isAimAnchor).size();
                    var mspts = new ArrayList<Double>(STRESS_MSPT_SAMPLES);
                    Collections.sort(mspts);
                    double avgMspt = mspts.isEmpty() ? 0.0 : mspts.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
                    double p95Mspt = mspts.isEmpty() ? 0.0 : mspts.get(Math.min(mspts.size() - 1, (int) (mspts.size() * 0.95)));
                    double maxMspt = mspts.isEmpty() ? 0.0 : mspts.get(mspts.size() - 1);
                    int minFps = STRESS_FPS_SAMPLES.stream().mapToInt(Integer::intValue).min().orElse(0);
                    double avgFps = STRESS_FPS_SAMPLES.stream().mapToInt(Integer::intValue).average().orElse(0.0);
                    double dmgDealt = Math.max(0.0, stressInitialHp - remHp);
                    boolean ok = sp.isAlive() && stressSkillsFired >= 40 && avgMspt < 50.0 && aimPigs == 0;

                    stressMetricsJson = new JsonObject();
                    stressMetricsJson.addProperty("durationTicks", 200);
                    stressMetricsJson.addProperty("formSwitches", Math.max(1, stressFormIdx + 1));
                    stressMetricsJson.addProperty("skillsFired", stressSkillsFired);
                    stressMetricsJson.addProperty("targetsSpawned", 16);
                    stressMetricsJson.addProperty("targetsAliveAtEnd", aliveTargets);
                    stressMetricsJson.addProperty("totalDamageDealt", Math.round(dmgDealt * 10.0) / 10.0);
                    stressMetricsJson.addProperty("avgMspt", Math.round(avgMspt * 100.0) / 100.0);
                    stressMetricsJson.addProperty("p95Mspt", Math.round(p95Mspt * 100.0) / 100.0);
                    stressMetricsJson.addProperty("maxMspt", Math.round(maxMspt * 100.0) / 100.0);
                    stressMetricsJson.addProperty("minFps", minFps);
                    stressMetricsJson.addProperty("avgFps", Math.round(avgFps * 10.0) / 10.0);
                    stressMetricsJson.addProperty("peakHeapMb", Math.round(stressPeakHeapMb * 10.0) / 10.0);
                    stressMetricsJson.addProperty("strayAimPigs", aimPigs);
                    stressMetricsJson.addProperty("passed", ok);

                    JsonObject obj = new JsonObject();
                    obj.addProperty("case", "high-load-combat-rapid-morph-stress");
                    obj.add("metrics", stressMetricsJson);
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("high-load-stress failed");

                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                PacketDistributor.sendToServer(new DisguiseTogglePayload());
                finalTeardownStarted = true;
                stepTotalWait = 0;
            }
            return;
        }

        stepTotalWait++;
        if (stepTotalWait == 36) {
            float cw = mc.player.getBbWidth();
            boolean cActive = DisguiseSystem.active(mc.player);
            runOnServer(mc, sp -> {
                boolean sActive = DisguiseSystem.active(sp);
                int leakedBodies = sp.serverLevel().getEntitiesOfClass(Mob.class, new AABB(-40, 80, -40, 40, 140, 60),
                        m -> MorphBodyManager.isMorphBody(m) || MorphBodyManager.isAimAnchor(m)).size();
                boolean ok = !cActive && !sActive && leakedBodies == 0
                        && Math.abs(cw - 0.6F) < 0.05F && Math.abs(sp.getBbWidth() - 0.6F) < 0.05F
                        && MODDED_RESULTS.size() >= 15 && moddedPassedCount == MODDED_RESULTS.size();
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "multi-mod-coverage-and-teardown");
                obj.addProperty("moddedTested", MODDED_RESULTS.size());
                obj.addProperty("moddedPassed", moddedPassedCount);
                obj.addProperty("leakedProxies", leakedBodies);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("multi-mod-coverage failed");
            });
        }
        if (stepTotalWait == 40) finish(mc, null);
    }
}
