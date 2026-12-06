package com.codex.blacklight.client;

import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.network.ApexPayloads;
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
    private static final int BURST_DURATION = 80;

    private static boolean active;
    private static int worldStage;
    private static int effectiveSkyStage;
    private static long lastStageUpAt;
    private static List<String> detectedParasiteMods = List.of();
    private static float prevDisplayStage;
    private static float displayStage;
    private static int burstTicks;
    private static boolean activationCrescendo;

    private ApexClientState() {}

    public static boolean active() { return active; }
    public static int worldStage() { return worldStage; }
    public static int effectiveSkyStage() { return effectiveSkyStage; }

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
    public static int burstTicks() { return burstTicks; }
    public static boolean isActivationCrescendo() { return activationCrescendo && burstTicks > 0; }

    public static float displayStage(float partialTick) {
        float pt = Float.isFinite(partialTick) ? Mth.clamp(partialTick, 0.0F, 1.0F) : 0.0F;
        return Mth.lerp(pt, prevDisplayStage, displayStage);
    }

    public static float burstProgress(float partialTick) {
        if (burstTicks <= 0) return 0.0F;
        float pt = Float.isFinite(partialTick) ? Mth.clamp(partialTick, 0.0F, 1.0F) : 0.0F;
        float remaining = Math.max(0.0F, burstTicks - pt);
        return 1.0F - (remaining / BURST_DURATION);
    }

    public static void acceptWorldSync(ApexPayloads.ApexWorldSyncPayload payload) {
        boolean hadZero = displayStage <= 0.001F && burstTicks <= 0;
        active = payload.active();
        worldStage = Mth.clamp(payload.worldStage(), 0, ApexWorldData.MAX_STAGE);
        effectiveSkyStage = Mth.clamp(payload.effectiveSkyStage(), 0, ApexWorldData.MAX_STAGE);
        lastStageUpAt = payload.lastStageUpAt();
        detectedParasiteMods = payload.detectedParasiteMods();
        if (hadZero && effectiveSkyStage > 0) {
            prevDisplayStage = displayStage = effectiveSkyStage;
        }
        if (effectiveSkyStage == 0 && !active) {
            burstTicks = 0;
            activationCrescendo = false;
        }
    }

    public static void acceptStageBurst(ApexPayloads.ApexStageBurstPayload payload) {
        effectiveSkyStage = Mth.clamp(payload.newStage(), 0, ApexWorldData.MAX_STAGE);
        burstTicks = BURST_DURATION;
        activationCrescendo = payload.activationCrescendo();
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        prevDisplayStage = displayStage;
        if (mc.isPaused()) return;
        float target = effectiveSkyStage;
        float step = activationCrescendo && burstTicks > 0 ? 0.075F : 0.032F;
        if (displayStage < target) {
            displayStage = Math.min(target, displayStage + step);
        } else if (displayStage > target) {
            displayStage = Math.max(target, displayStage - step);
        }
        if (burstTicks > 0) {
            burstTicks--;
            if (burstTicks == 0) activationCrescendo = false;
        }
    }

    public static void clearClientState() {
        active = false;
        worldStage = 0;
        effectiveSkyStage = 0;
        lastStageUpAt = 0L;
        detectedParasiteMods = List.of();
        prevDisplayStage = 0.0F;
        displayStage = 0.0F;
        burstTicks = 0;
        activationCrescendo = false;
    }
}
