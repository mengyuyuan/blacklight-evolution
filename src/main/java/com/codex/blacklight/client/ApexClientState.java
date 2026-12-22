package com.codex.blacklight.client;

import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.network.ApexPayloads;
import com.codex.blacklight.client.audio.SkySoundscape;
import net.minecraft.client.multiplayer.ClientLevel;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Client mirror of world Apex Gene Mode state and smoothed sky-infection progression. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ApexClientState {
    private static final SkyTransition SKY = new SkyTransition();
    private static ClientLevel scene;

    private static boolean active;
    private static int worldStage;
    private static long lastStageUpAt;
    private static List<String> detectedParasiteMods = List.of();

    private ApexClientState() {}

    public static boolean active() { return active; }
    public static int worldStage() { return worldStage; }
    public static int effectiveSkyStage() { return SKY.target(); }

    public static int effectiveMorphStage(net.minecraft.world.entity.player.Player player) {
        int playerStage = 0;
        if (player != null && com.codex.blacklight.registry.ModAttachments.available(player)) {
            var evo = com.codex.blacklight.registry.ModAttachments.peekData(
                    player, com.codex.blacklight.registry.ModAttachments.APEX_EVOLUTION, null);
            if (evo != null) {
                playerStage = evo.stage();
            }
        }
        return Math.max(worldStage, playerStage);
    }

    public static int maxMorphSkillSlots(net.minecraft.world.entity.player.Player player) {
        return com.codex.blacklight.apex.ApexMorphLimits.forStage(effectiveMorphStage(player), active).maxSkillSlots();
    }
    public static long lastStageUpAt() { return lastStageUpAt; }
    public static List<String> detectedParasiteMods() { return detectedParasiteMods; }
    public static int burstTicks() { return SKY.remaining(); }
    public static boolean isActivationCrescendo() { return SKY.activating(); }
    public static float displayStage(float partialTick) { return SKY.level(partialTick); }
    public static float burstProgress(float partialTick) { return SKY.progress(partialTick); }

    private static void bindScene() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == scene) return;
        scene = level;
        SKY.snap(SKY.target());
        SkySoundscape.stopStage();
    }

    public static void acceptWorldSync(ApexPayloads.ApexWorldSyncPayload payload) {
        bindScene();
        active = payload.active();
        worldStage = Mth.clamp(payload.worldStage(), 0, ApexWorldData.MAX_STAGE);
        int stage = Mth.clamp(payload.effectiveSkyStage(), 0, ApexWorldData.MAX_STAGE);
        if (stage != SKY.target()) SkySoundscape.stopStage();
        SKY.sync(stage);
        lastStageUpAt = payload.lastStageUpAt();
        detectedParasiteMods = payload.detectedParasiteMods();
    }

    public static void acceptStageBurst(ApexPayloads.ApexStageBurstPayload payload) {
        bindScene();
        int stage = Mth.clamp(payload.newStage(), 0, ApexWorldData.MAX_STAGE);
        if (scene == null || Minecraft.getInstance().player == null) {
            SKY.snap(stage);
            return;
        }
        if (stage < SKY.target()) SkySoundscape.stopStage();
        if (SKY.burst(stage, payload.activationCrescendo())) SkySoundscape.stage(stage);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        bindScene();
        if (scene == null) return;
        if (SKY.remaining() > 0 && (!com.codex.blacklight.config.PassiveHudConfig.skyEffectsEnabled()
                || PresentationSettings.audio() <= 0)) {
            SkySoundscape.stopStage();
        }
        if (!Minecraft.getInstance().isPaused()) SKY.tick();
    }

    public static void clearClientState() {
        active = false;
        worldStage = 0;
        lastStageUpAt = 0L;
        detectedParasiteMods = List.of();
        scene = null;
        com.codex.blacklight.client.renderer.ApexSkyRenderer.resetScene();
        SKY.snap(0);
        SkySoundscape.stopStage();
    }
}
