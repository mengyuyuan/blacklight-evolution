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
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/** Plain K is read-only. The server action requires a separate binding (default Shift+K). */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ApexDomainInput {
    public static final KeyMapping INFO = new KeyMapping(
            "key.blacklight.status", KeyConflictContext.IN_GAME, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.blacklight");
    public static final KeyMapping KEY = new KeyMapping(
            "key.blacklight.apex_domain", KeyConflictContext.IN_GAME, KeyModifier.SHIFT,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.blacklight");

    private ApexDomainInput() {}

    @EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(INFO);
            event.register(KEY);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !checkedLegacyBinding) {
            checkedLegacyBinding = true;
            // Existing options.txt files can override the new default modifier.
            // Only migrate two unmodified, coincident K bindings. Never rewrite a custom key.
            if (KEY.getKeyModifier() == KeyModifier.NONE && INFO.getKeyModifier() == KeyModifier.NONE
                    && KEY.matches(GLFW.GLFW_KEY_K, 0) && INFO.matches(GLFW.GLFW_KEY_K, 0)) {
                KEY.setKeyModifierAndCode(KeyModifier.SHIFT, KEY.getKey());
                KeyMapping.resetMapping();
                drain(KEY);
            }
        }
        boolean info = drain(INFO);
        boolean domain = drain(KEY);
        if ((!info && !domain) || mc.player == null || mc.level == null || mc.screen != null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isDeadOrDying()
                || com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) return;

        // Some loaders notify both mappings for a chord. A deliberate duplicate
        // binding must never turn an information request into a combat action.
        if (info && (!domain || KEY.getKeyModifier() == KeyModifier.NONE)) {
            mc.setScreen(new BlacklightStatusScreen());
        } else if (domain && ApexClientState.active()
                && !com.codex.blacklight.disguise.DisguiseSystem.active(mc.player)) {
            PacketDistributor.sendToServer(new ApexPayloads.ApexDomainPayload());
        }
    }

    /**
     * Iris handles its default K at the end of a tick, Oculus can consume it in
     * the raw key event. Resolve just that shared click before either listener.
     * Do not rebind third-party keys or touch shader configuration.
     */
    public static void routeSharedK(InputConstants.Key key) {
        if (key == null || key.getType() != InputConstants.Type.KEYSYM || key.getValue() != GLFW.GLFW_KEY_K) return;
        boolean panel = INFO.getKeyModifier() == KeyModifier.NONE && key.equals(INFO.getKey());
        boolean pulse = KEY.getKeyModifier() == KeyModifier.SHIFT && key.equals(KEY.getKey())
                && net.minecraft.client.gui.screens.Screen.hasShiftDown();
        if (!panel && !pulse) return;
        var mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isDeadOrDying()
                || com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) return;
        var shaders = SkillBindings.find("iris.keybind.toggleShaders");
        if (shaders == null || shaders.getKeyModifier() != KeyModifier.NONE || !key.equals(shaders.getKey())) return;
        if (panel && !pulse && net.minecraft.client.gui.screens.Screen.hasControlDown()) {
            // Ctrl+K leaves the shared shader click intact. A rebind ends this special case.
            INFO.consumeClick();
        } else {
            shaders.consumeClick();
        }
    }

    private static boolean checkedLegacyBinding;

    private static boolean drain(KeyMapping mapping) {
        if (!mapping.consumeClick()) return false;
        while (mapping.consumeClick()) {}
        return true;
    }
}
