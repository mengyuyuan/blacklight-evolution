package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.disguise.MorphKeyPool;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

/**
 * Per-form dynamic key router: listens ONLY while actively morphed with no GUI open.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MorphKeyRouter {
    public static final int MAX_CHARGE_TICKS = 24;
    private static int chargingSlot = -1;
    private static int chargingButton = -1;
    private static int chargeTicks = 0;

    private MorphKeyRouter() {}

    public static void clearClientState() {
        chargingSlot = -1;
        chargingButton = -1;
        chargeTicks = 0;
    }

    public static int chargingSlot() {
        return chargingSlot;
    }

    public static float chargeProgress() {
        return chargingSlot < 0 || chargeTicks <= 4
                ? 0.0F
                : Math.min(1.0F, (float) (chargeTicks - 4) / (MAX_CHARGE_TICKS - 4));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || chargingSlot < 0) return;
        if (!isMorphKeyIsolationActive()) {
            clearClientState();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow() != null ? mc.getWindow().getWindow() : 0L;
        if (window == 0L || GLFW.glfwGetMouseButton(window, chargingButton) != GLFW.GLFW_PRESS) {
            int slot = chargingSlot;
            float ratio = chargeProgress();
            clearClientState();
            sendTrigger(slot, ratio);
        } else {
            chargeTicks = Math.min(MAX_CHARGE_TICKS, chargeTicks + 1);
            if (chargeTicks >= MAX_CHARGE_TICKS) {
                int slot = chargingSlot;
                clearClientState();
                sendTrigger(slot, 1.0F);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onKey(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        dispatch(event.getKey());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        int button = event.getButton();
        if (button < 0) return;
        if (event.getAction() == GLFW.GLFW_PRESS) {
            if (!isMorphKeyIsolationActive()) return;
            int slot = slotIndexForKey(MorphKeyPool.encodeMouseButton(button));
            if (slot < 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null && !ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY).profile().skills().isEmpty()) {
                    slot = 0;
                }
            }
            if (slot >= 0) {
                event.setCanceled(true);
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    chargingSlot = slot;
                    chargingButton = button;
                    chargeTicks = 0;
                } else {
                    sendTrigger(slot, 0.0F);
                }
            }
        } else if (event.getAction() == GLFW.GLFW_RELEASE) {
            if (chargingSlot >= 0 && chargingButton == button) {
                event.setCanceled(true);
                int slot = chargingSlot;
                float ratio = chargeProgress();
                clearClientState();
                sendTrigger(slot, ratio);
            }
        }
    }

    public static boolean isMorphKeyIsolationActive() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.player != null && mc.level != null && mc.screen == null
                && mc.isWindowActive() && ModAttachments.available(mc.player)
                && DisguiseSystem.active(mc.player);
    }

    public static void triggerIsolatedKey(int keyCode) {
        dispatch(keyCode);
    }

    public static boolean shouldSuppressMapping(KeyMapping mapping) {
        if (mapping == null || !isMorphKeyIsolationActive()) return false;
        if (mapping == DisguiseControls.SWITCH) return false;
        var opt = Minecraft.getInstance().options;
        if (opt == null) return false;
        if (mapping == opt.keyUp || mapping == opt.keyDown || mapping == opt.keyLeft || mapping == opt.keyRight
                || mapping == opt.keyJump || mapping == opt.keyShift || mapping == opt.keySprint
                || mapping == opt.keyPickItem
                || mapping == opt.keyTogglePerspective || mapping == opt.keySmoothCamera
                || mapping == opt.keyScreenshot || mapping == opt.keyFullscreen) {
            return false;
        }
        boolean vanillaUtility = mapping == opt.keyAttack || mapping == opt.keyUse
                || mapping == opt.keyChat || mapping == opt.keyCommand
                || mapping == opt.keyInventory || mapping == opt.keyPlayerList
                || mapping == opt.keyDrop || mapping == opt.keySwapOffhand;
        if (!vanillaUtility && opt.keyHotbarSlots != null) {
            for (KeyMapping slot : opt.keyHotbarSlots) {
                if (mapping == slot) {
                    vanillaUtility = true;
                    break;
                }
            }
        }
        if (vanillaUtility) {
            return claimsMapping(mapping);
        }
        return true;
    }

    private static int slotIndexForKey(int keyCode) {
        if (keyCode == 0) return -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || !DisguiseSystem.active(mc.player) || !mc.isWindowActive()) {
            return -1;
        }
        if (DisguiseControls.SWITCH.matches(keyCode, 0)) {
            return -1;
        }
        DisguiseIdentity identity = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        for (int i = 0; i < skills.size(); i++) {
            if (skills.get(i).boundKeyCode() == keyCode) {
                return i;
            }
        }
        return -1;
    }

    private static void sendTrigger(int slot, float chargeRatio) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !DisguiseSystem.active(mc.player)) return;
        mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slot, chargeRatio));
    }

    private static boolean dispatch(int keyCode) {
        int slot = slotIndexForKey(keyCode);
        if (slot < 0) return false;
        sendTrigger(slot, 0.0F);
        return true;
    }

    public static boolean claimsKey(int keyCode) {
        if (keyCode == 0) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || !DisguiseSystem.active(mc.player)) {
            return false;
        }
        DisguiseIdentity identity = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        for (CapturedSkill skill : skills) {
            if (skill.boundKeyCode() == keyCode) {
                return true;
            }
        }
        return false;
    }

    public static boolean claimsMouse(int button) {
        return button >= 0 && claimsKey(MorphKeyPool.encodeMouseButton(button));
    }

    public static boolean claimsInteraction(boolean attack, boolean useItem) {
        return isMorphKeyIsolationActive()
                && ((attack && claimsMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT))
                || (useItem && claimsMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT)));
    }

    public static boolean claimsMapping(KeyMapping mapping) {
        if (mapping == null) return false;
        InputConstants.Key key = mapping.getKey();
        if (key.getType() == InputConstants.Type.KEYSYM) {
            return claimsKey(key.getValue());
        }
        if (key.getType() == InputConstants.Type.MOUSE) {
            return claimsMouse(key.getValue());
        }
        return false;
    }

    public static String keyLabel(int code) {
        if (code == 0) return "--";
        if (code <= -100) {
            return MorphKeyPool.fallbackKeyLabel(code);
        }
        try {
            return InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName().getString();
        } catch (Throwable ignored) {
            return MorphKeyPool.fallbackKeyLabel(code);
        }
    }
}
