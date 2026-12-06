package com.codex.blacklight.client;

import com.codex.blacklight.disguise.*;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Automated Real-Client + Integrated Server QA for Morph locomotion, keybinds, and skills.
 * Loaded ONLY when -PmorphClientTest=true; excluded from all release JARs.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MorphClientSmoke {
    private static final String WORLD = "Morph QA " + System.currentTimeMillis();
    private static final JsonArray CASES = new JsonArray();
    private static final JsonArray MODDED_RESULTS = new JsonArray();
    private static final java.util.List<EntityType<? extends Mob>> MODDED_QUEUE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.List<EntityType<? extends Mob>> MODDED_STEP_QUEUE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile boolean moddedPhaseStarted, modListReady, stepPhaseStarted, finalTeardownStarted;
    private static volatile int modIdx, modSub, stepIdx, stepSub, moddedPassedCount, stepTotalWait;
    private static volatile JsonObject pendingModEntry;
    private static volatile String pendingModIssue = "";
    private static volatile boolean pendingModOk = true;
    private static boolean creating, setup, done;
    private static int tick;

    // Live movement & observation accumulators across ticks
    private static boolean holdUp, holdSprint, holdJump;
    private static double maxStepY = -999, afterStepY = 999, afterStepZ = -999;
    private static double sprintStartZ, sprintEndZ;
    private static boolean sawClientSprinting;
    private static double jumpMaxY = -999;
    private static double spiderClimbMaxY = -999;
    private static double blazeMaxY = -999, blazeHoverY = -999, blazeYAt286 = -999;
    private static boolean blazeJumpKeyAt286, blazeInputJumpAt286;
    private static int dolphinClientAir = -1, dolphinClientMaxAir = -1;
    private static volatile int dolphinServerAir = -1, dolphinServerMaxAir = -1;
    private static long observedCd0 = -1, observedCd1 = -1;
    private static volatile Husk activeDummy;
    private static volatile float dummyInitialHp = 100F;
    private static final java.util.List<String> ERRORS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private MorphClientSmoke() {}

    private static boolean enabled() {
        return Boolean.getBoolean("blacklight.morphClientTest");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPreTick(ClientTickEvent.Pre e) {
        if (!enabled() || done) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) {
            com.codex.blacklight.client.camera.OpeningAwakeningCamera.clearClientState();
        }
        mc.options.keyUp.setDown(holdUp);
        mc.options.keySprint.setDown(holdSprint);
        mc.options.keyJump.setDown(holdJump);
    }

    @SubscribeEvent
    public static void onPostTick(ClientTickEvent.Post e) {
        if (!enabled() || done) return;
        var mc = Minecraft.getInstance();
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
                    new WorldOptions(44221L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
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
                // Flat arena y=100 (standing surface at y=101.0)
                for (int x = -12; x <= 12; x++) {
                    for (int z = -8; z <= 35; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 100, z), Blocks.STONE.defaultBlockState());
                        for (int cy = 101; cy <= 108; cy++) {
                            sl.setBlockAndUpdate(new BlockPos(x, cy, z), Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                // 1-block step bridge: y=101 at z=10..14 (feet go from 101.0 -> 102.0 -> 101.0)
                for (int x = -3; x <= 3; x++) {
                    for (int z = 10; z <= 14; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 101, z), Blocks.STONE_BRICKS.defaultBlockState());
                    }
                }
                // 4-block vertical climb wall for Spider at z=26
                for (int x = -3; x <= 3; x++) {
                    for (int y = 101; y <= 105; y++) {
                        sl.setBlockAndUpdate(new BlockPos(x, y, 26), Blocks.COBBLESTONE.defaultBlockState());
                    }
                }
                // 3x3x3 water pool at x=5..7, y=98..100, z=1..3
                for (int x = 5; x <= 7; x++) {
                    for (int z = 1; z <= 3; z++) {
                        sl.setBlockAndUpdate(new BlockPos(x, 97, z), Blocks.STONE.defaultBlockState());
                        for (int y = 98; y <= 100; y++) {
                            sl.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                        }
                    }
                }
                var st = sp.getData(ModAttachments.PLAYER_STATE);
                st.infect();
                st.setPrototypeMode(true);
                sp.setData(ModAttachments.PLAYER_STATE, st);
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
            // === PHASE 1 (t=10..48): Capture Horse & REAL DisguiseTogglePayload Morph-In ===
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
                    double step = sp.getAttributeValue(Attributes.STEP_HEIGHT);
                    double jump = sp.getAttributeValue(Attributes.JUMP_STRENGTH);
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
                    obj.addProperty("bodyPushable", body != null && body.isPushable());
                    boolean ok = cActive && sActive
                            && Math.abs(cWidth - sp.getBbWidth()) < 0.03F && cWidth > 1.2F
                            && Math.abs(cHeight - sp.getBbHeight()) < 0.03F
                            && step >= 0.99D && jump >= 0.60D
                            && body != null && body.noPhysics && !body.isPushable() && !body.canBeCollidedWith();
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("horse-morph-hitbox-sync failed: ca=" + cActive + " sa=" + sActive + " cw=" + cWidth + " sw=" + sp.getBbWidth() + " body=" + (body != null));

                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 7.5, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                maxStepY = -999; afterStepY = 999; afterStepZ = -999;
                holdUp = true; holdSprint = false; holdJump = false;
            }
            // === PHASE 2 (t=50..101): Horse Step-Up (+1) & Step-Down (-1) ===
            if (t >= 50 && t <= 101) {
                if (mc.player.getZ() >= 9.5 && mc.player.getZ() <= 14.8) {
                    maxStepY = Math.max(maxStepY, mc.player.getY());
                }
                if (mc.player.getZ() >= 15.2) {
                    afterStepY = Math.min(afterStepY, mc.player.getY());
                }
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
                if (!ok) ERRORS.add("horse-step-up-and-down failed: maxStepY=" + maxStepY + " afterY=" + afterStepY + " afterZ=" + afterStepZ);

                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, -4.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    sp.setSprinting(false);
                });
                sprintStartZ = -4.0;
                sprintEndZ = -4.0;
                sawClientSprinting = false;
                holdUp = true;
                holdSprint = true;
            }
            // === PHASE 3 (t=104..134): Horse Sprint ===
            if (t >= 104 && t <= 134) {
                if (mc.player.isSprinting()) sawClientSprinting = true;
                sprintEndZ = Math.max(sprintEndZ, mc.player.getZ());
            }
            if (t == 135) {
                holdUp = false;
                holdSprint = false;
                double dist = sprintEndZ - sprintStartZ;
                boolean ok = sawClientSprinting && dist >= 5.5;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "horse-sprint");
                obj.addProperty("sawClientSprinting", sawClientSprinting);
                obj.addProperty("distanceZ", dist);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("horse-sprint failed: sprint=" + sawClientSprinting + " dist=" + dist);

                runOnServer(mc, sp -> {
                    sp.setSprinting(false);
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                jumpMaxY = -999;
            }
            // === PHASE 4 (t=138..166): Horse High Jump ===
            if (t == 138) holdJump = true;
            if (t == 143) holdJump = false;
            if (t >= 138 && t <= 166) {
                jumpMaxY = Math.max(jumpMaxY, mc.player.getY());
            }
            if (t == 167) {
                double jumpHeight = jumpMaxY - 101.0;
                boolean ok = jumpHeight >= 1.45;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "horse-jump");
                obj.addProperty("jumpHeight", jumpHeight);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("horse-jump failed: height=" + jumpHeight);

                // Spawn sun-proof Husk dummy & verify Horse Kick + Charge skills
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
            // === PHASE 5 (t=170..202): Horse Skills (Kick + Charge) ===
            if (t == 171) {
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(0, 0.5F));
            }
            if (t == 175) {
                observedCd0 = ClientMorphState.cooldownRemainingTicks(0, mc.level.getGameTime());
            }
            if (t == 184) {
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.5F));
            }
            if (t == 188) {
                observedCd1 = ClientMorphState.cooldownRemainingTicks(1, mc.level.getGameTime());
            }
            if (t == 202) {
                runOnServer(mc, sp -> {
                    float endHp = activeDummy != null ? activeDummy.getHealth() : dummyInitialHp;
                    int aimPigs = sp.serverLevel().getEntitiesOfClass(Mob.class, new AABB(-20, 90, -20, 20, 120, 40),
                            MorphBodyManager::isAimAnchor).size();
                    boolean ok = endHp <= dummyInitialHp - 8.0F && aimPigs == 0 && observedCd0 > 0 && observedCd1 > 0;
                    JsonObject obj = new JsonObject();
                    obj.addProperty("case", "horse-skills-kick-and-charge");
                    obj.addProperty("dummyDamaged", endHp < dummyInitialHp);
                    obj.addProperty("endHp", endHp);
                    obj.addProperty("cd0", observedCd0);
                    obj.addProperty("cd1", observedCd1);
                    obj.addProperty("strayAimPigs", aimPigs);
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("horse-skills failed: endHp=" + endHp + " aimPigs=" + aimPigs + " cd0=" + observedCd0 + " cd1=" + observedCd1);
                    if (activeDummy != null) { activeDummy.discard(); activeDummy = null; }
                });
            }
            // === PHASE 6 (t=208..272): Spider Wall Climb & Hitbox ===
            if (t == 208) {
                runOnServer(mc, sp -> {
                    morphInstant(sp, EntityType.SPIDER);
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 23.8, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
            }
            if (t == 220) {
                spiderClimbMaxY = -999;
                holdUp = true;
            }
            if (t >= 221 && t <= 262) {
                spiderClimbMaxY = Math.max(spiderClimbMaxY, mc.player.getY());
            }
            if (t == 263) {
                holdUp = false;
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.4F));
                boolean cActive = DisguiseSystem.active(mc.player);
                boolean ok = cActive && spiderClimbMaxY >= 102.5 && mc.player.getBbWidth() > 1.2F && mc.player.getBbHeight() < 1.1F;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "spider-climb-and-hitbox");
                obj.addProperty("clientActive", cActive);
                obj.addProperty("climbMaxY", spiderClimbMaxY);
                obj.addProperty("clientWidth", mc.player.getBbWidth());
                obj.addProperty("clientHeight", mc.player.getBbHeight());
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("spider-climb failed: active=" + cActive + " maxY=" + spiderClimbMaxY + " cw=" + mc.player.getBbWidth() + " ch=" + mc.player.getBbHeight());
            }
            // === PHASE 7 (t=272..328): Blaze Flight & Volley ===
            if (t == 272) {
                runOnServer(mc, sp -> {
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                    morphInstant(sp, EntityType.BLAZE);
                });
                blazeMaxY = -999;
            }
            if (t == 284) holdJump = true;
            if (t == 286) {
                blazeJumpKeyAt286 = mc.options.keyJump.isDown();
                blazeInputJumpAt286 = mc.player.input != null && mc.player.input.jumping;
                blazeYAt286 = mc.player.getY();
            }
            if (t == 306) holdJump = false;
            if (t >= 284 && t <= 314) {
                blazeMaxY = Math.max(blazeMaxY, mc.player.getY());
            }
            if (t == 322) {
                blazeHoverY = mc.player.getY();
                boolean cActive = DisguiseSystem.active(mc.player);
                PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.5F));
                boolean ok = cActive && blazeMaxY >= 103.0 && blazeHoverY >= 102.0;
                JsonObject obj = new JsonObject();
                obj.addProperty("case", "blaze-flight-and-volley");
                obj.addProperty("clientActive", cActive);
                obj.addProperty("blazeJumpKeyAt286", blazeJumpKeyAt286);
                obj.addProperty("blazeInputJumpAt286", blazeInputJumpAt286);
                obj.addProperty("blazeYAt286", blazeYAt286);
                obj.addProperty("blazeMaxY", blazeMaxY);
                obj.addProperty("blazeHoverY", blazeHoverY);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("blaze-flight failed: active=" + cActive + " maxY=" + blazeMaxY + " hoverY=" + blazeHoverY);
            }
            // === PHASE 8 (t=330..368): Dolphin Aquatic Breath & Dash ===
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
                obj.addProperty("clientActive", cActive);
                obj.addProperty("air", dolphinClientAir);
                obj.addProperty("maxAir", dolphinClientMaxAir);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("dolphin-aquatic failed: active=" + cActive + " air=" + dolphinClientAir + "/" + dolphinClientMaxAir);
            }
            // === PHASE 9 (t=370): Keybind Isolation Checks ===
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
                        && MorphKeyPool.isForbiddenBind(341) && MorphKeyPool.isForbiddenBind(88)
                        && MorphKeyPool.isForbiddenBind(256) && MorphKeyPool.isForbiddenBind(290);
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
                obj.addProperty("dolphinServerAir", dolphinServerAir);
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) ERRORS.add("keybind-isolation failed: iso=" + isolationActive + " move=" + moveFree + " forb=" + forbiddenRejected + " mouse=" + mouseClaimed + " sAir=" + dolphinServerAir);
            }
            // === PHASE 10 (t=375..410): Clean Unmorph via REAL DisguiseTogglePayload ===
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
                    obj.addProperty("clientWidth", cw);
                    obj.addProperty("serverWidth", sp.getBbWidth());
                    obj.addProperty("stillMorphed", activeS);
                    obj.addProperty("bodyNull", body == null);
                    obj.addProperty("passed", ok);
                    CASES.add(obj);
                    if (!ok) ERRORS.add("unmorph failed: ca=" + stillMorphedClient + " sa=" + activeS + " cw=" + cw + " sw=" + sp.getBbWidth() + " bodyNull=" + (body == null));
                });
            }
            if (t == 415) {
                prepareModdedStressSuites(mc);
            }
            if (moddedPhaseStarted && t >= 420) {
                tickModdedStressSuites(mc, t);
            }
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
        var ps = sp.getData(ModAttachments.PLAYER_STATE);
        ps.activate(PowerForm.NONE);
        com.codex.blacklight.movement.WingFlightSystem.stop(sp);
        sp.setData(ModAttachments.WING_FLIGHT, com.codex.blacklight.movement.WingFlightState.EMPTY);
        int mask = sp.getData(ModAttachments.UTILITY_POWERS) & ~(UtilityPowerSystem.DEFENSE | PowerForm.SOVEREIGN_WINGS.bit());
        sp.setData(ModAttachments.UTILITY_POWERS, mask);
        sp.setData(ModAttachments.POWER_MORPH, PowerMorph.NONE);
        ps.setDisguised(true);
        sp.setData(ModAttachments.PLAYER_STATE, ps);
        sp.setData(ModAttachments.DISGUISE_MORPH, DisguiseMorph.EMPTY);
        MorphBodyManager.ensureAndTickBody(sp);
        sp.refreshDimensions();
    }

    private static void runOnServer(Minecraft mc, java.util.function.Consumer<ServerPlayer> fn) {
        mc.getSingleplayerServer().execute(() -> {
            var players = mc.getSingleplayerServer().getPlayerList().getPlayers();
            if (!players.isEmpty()) fn.accept(players.get(0));
        });
    }

    private static void finish(Minecraft mc, Throwable fatal) {
        done = true;
        holdUp = holdSprint = holdJump = false;
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
        mc.options.keyJump.setDown(false);
        JsonObject report = new JsonObject();
        report.addProperty("passed", fatal == null && ERRORS.isEmpty() && CASES.size() >= 10);
        report.addProperty("caseCount", CASES.size());
        report.addProperty("moddedTested", MODDED_RESULTS.size());
        report.addProperty("moddedPassed", moddedPassedCount);
        report.add("cases", CASES);
        report.add("moddedMobs", MODDED_RESULTS);
        JsonArray errs = new JsonArray();
        for (String s : ERRORS) errs.add(s);
        if (fatal != null) errs.add(fatal.toString());
        report.add("errors", errs);
        try {
            Path out = mc.gameDirectory.toPath().resolve("morph-client-qa.json");
            Files.writeString(out, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception ignored) {}
        mc.stop();
    }

    @SuppressWarnings("unchecked")
    private static void prepareModdedStressSuites(Minecraft mc) {
        moddedPhaseStarted = true;
        runOnServer(mc, sp -> {
            ServerLevel sl = sp.serverLevel();
            // Respawn fresh sun-proof Husk dummy for modded skill suite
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

            collectNamespaceMobs(sl, "lingcage", 10, MODDED_QUEUE);
            collectNamespaceMobs(sl, "born_in_chaos_v1", 12, MODDED_QUEUE);
            collectNamespaceMobs(sl, "naturalist", 12, MODDED_QUEUE);
            for (String idStr : new String[]{
                    "blacklight:blacklight_hunter",
                    "blacklight:goliath",
                    "blacklight:juggernaut",
                    "blacklight:blacklight_supreme_hunter",
                    "blacklight:elizabeth_greene"}) {
                var opt = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(idStr));
                if (opt.isPresent()) {
                    try {
                        var created = opt.get().create(sl);
                        if (created instanceof Mob) {
                            MODDED_QUEUE.add((EntityType<? extends Mob>) opt.get());
                        }
                        if (created != null) created.discard();
                    } catch (Throwable ignored) {}
                }
            }

            pickLargeMobForStep(sl, "naturalist", MODDED_STEP_QUEUE);
            pickLargeMobForStep(sl, "lingcage", MODDED_STEP_QUEUE);
            pickLargeMobForStep(sl, "born_in_chaos_v1", MODDED_STEP_QUEUE);
            if (MODDED_STEP_QUEUE.size() < 3) {
                pickLargeMobForStep(sl, "blacklight", MODDED_STEP_QUEUE);
            }
            modListReady = true;
        });
    }

    @SuppressWarnings("unchecked")
    private static void collectNamespaceMobs(ServerLevel sl, String namespace, int limit,
                                             java.util.List<EntityType<? extends Mob>> dest) {
        java.util.List<EntityType<? extends Mob>> candidates = new java.util.ArrayList<>();
        var keys = BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .filter(rl -> namespace.equals(rl.getNamespace()))
                .sorted()
                .toList();
        for (ResourceLocation rl : keys) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
            try {
                var ent = type.create(sl);
                if (ent instanceof Mob) {
                    candidates.add((EntityType<? extends Mob>) type);
                }
                if (ent != null) ent.discard();
            } catch (Throwable ignored) {}
        }
        if (candidates.size() <= limit) {
            dest.addAll(candidates);
            return;
        }
        // Sample evenly across registry so diverse body plans & niches are covered
        for (int i = 0; i < limit; i++) {
            int idx = (int) Math.floor((i * (double) candidates.size()) / limit);
            EntityType<? extends Mob> chosen = candidates.get(Math.min(candidates.size() - 1, idx));
            if (!dest.contains(chosen)) dest.add(chosen);
        }
    }

    private static void pickLargeMobForStep(ServerLevel sl, String namespace,
                                            java.util.List<EntityType<? extends Mob>> dest) {
        for (EntityType<? extends Mob> et : MODDED_QUEUE) {
            ResourceLocation rl = BuiltInRegistries.ENTITY_TYPE.getKey(et);
            if (!namespace.equals(rl.getNamespace())) continue;
            try {
                var created = et.create(sl);
                if (created instanceof Mob m && (m.getBbWidth() >= 0.85F || m.getBbHeight() >= 1.35F)) {
                    dest.add(et);
                    created.discard();
                    return;
                }
                if (created != null) created.discard();
            } catch (Throwable ignored) {}
        }
    }

    private static void tickModdedStressSuites(Minecraft mc, int t) {
        if (!stepPhaseStarted && !finalTeardownStarted) {
            if (!modListReady || MODDED_QUEUE.isEmpty()) {
                return; // Waiting for server-side dynamic discovery
            }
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
                    DisguiseIdentity did = sp.getData(ModAttachments.DISGUISE_IDENTITY);
                    float sW = sp.getBbWidth();
                    float sH = sp.getBbHeight();
                    boolean bodyOk = body != null && body.isAlive() && body.noPhysics && !body.canBeCollidedWith()
                            && !sp.canCollideWith(body) && !body.canCollideWith(sp);
                    boolean dimOk = Math.abs(cW - sW) < 0.05F && Math.abs(cH - sH) < 0.05F;
                    pendingModEntry.addProperty("width", sW);
                    pendingModEntry.addProperty("height", sH);
                    pendingModEntry.addProperty("stepHeight", sp.getAttributeValue(Attributes.STEP_HEIGHT));
                    pendingModEntry.addProperty("flier", MorphMovementProfile.isFullFlier(body, did));
                    pendingModEntry.addProperty("aquatic", MorphMovementProfile.isAquatic(body, did));
                    pendingModEntry.addProperty("climber", MorphMovementProfile.isWallClimber(body, did));
                    JsonArray skNames = new JsonArray();
                    for (CapturedSkill sk : did.profile().skills()) {
                        skNames.add(sk.displayName() + "[" + MorphKeyPool.fallbackKeyLabel(sk.boundKeyCode()) + "]");
                    }
                    pendingModEntry.add("skills", skNames);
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
            } else if (modSub == 9) {
                DisguiseIdentity cid = mc.player.getData(ModAttachments.DISGUISE_IDENTITY);
                if (cid.profile().skills().size() > 1) {
                    PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(1, 0.45F));
                }
            } else if (modSub == 11) {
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

        if (stepPhaseStarted && !finalTeardownStarted) {
            if (stepIdx >= MODDED_STEP_QUEUE.size()) {
                finalTeardownStarted = true;
                stepTotalWait = 0;
                holdUp = false;
                runOnServer(mc, sp -> {
                    if (activeDummy != null) { activeDummy.discard(); activeDummy = null; }
                    sp.teleportTo(sp.serverLevel(), 0.5, 101.0, 2.0, 0.0F, 0.0F);
                    sp.setDeltaMovement(0, 0, 0);
                });
                PacketDistributor.sendToServer(new DisguiseTogglePayload());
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
                if (mc.player.getZ() >= 9.5 && mc.player.getZ() <= 14.8) {
                    maxStepY = Math.max(maxStepY, mc.player.getY());
                }
                if (mc.player.getZ() >= 15.2) {
                    afterStepY = Math.min(afterStepY, mc.player.getY());
                }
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
                if (!ok) ERRORS.add("modded-step failed [" + stepId + "]: maxY=" + maxStepY + " afterY=" + afterStepY + " afterZ=" + afterStepZ);
                stepIdx++;
                stepSub = 0;
                return;
            }
            stepSub++;
            return;
        }

        // Final clean teardown & multi-mod coverage gate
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
                obj.addProperty("finalClientWidth", cw);
                obj.addProperty("finalServerWidth", sp.getBbWidth());
                obj.addProperty("passed", ok);
                CASES.add(obj);
                if (!ok) {
                    ERRORS.add("multi-mod-coverage failed: tested=" + MODDED_RESULTS.size()
                            + " passed=" + moddedPassedCount + " leaked=" + leakedBodies + " cw=" + cw);
                }
            });
        }
        if (stepTotalWait == 40) {
            finish(mc, null);
        }
    }
}
