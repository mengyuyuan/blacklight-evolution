package com.codex.blacklight.client;

import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.ApexPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

/** Keybind (default K) to trigger Stage V Apex Domain Pulse on demand. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ApexDomainInput {
    public static final KeyMapping KEY = new KeyMapping(
            "key.blacklight.apex_domain",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.blacklight");

    private ApexDomainInput() {}

    @EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(KEY);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !ApexClientState.active()
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isDeadOrDying()
                || com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()
                || com.codex.blacklight.disguise.DisguiseSystem.active(mc.player)) {
            while (KEY.consumeClick()) {}
            return;
        }
        if (KEY.consumeClick()) {
            PacketDistributor.sendToServer(new ApexPayloads.ApexDomainPayload());
            while (KEY.consumeClick()) {}
        }
    }
}
