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
import net.minecraft.network.chat.Component;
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
    private static boolean wasIsolated = false;
    private static final java.util.Set<KeyMapping> SUPPRESSED_MAPPINGS =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private MorphKeyRouter() {}

    private static void clearChargeState() {
        chargingSlot = -1;
        chargingButton = -1;
        chargeTicks = 0;
    }

    public static void clearClientState() {
        clearChargeState();
        wasIsolated = false;
        flushSuppressedClicks();
    }

    private static void flushSuppressedClicks() {
        for (KeyMapping km : SUPPRESSED_MAPPINGS) {
            if (km != null) {
                while (km.consumeClick()) {}
            }
        }
        SUPPRESSED_MAPPINGS.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.options.keyMappings == null) return;
        for (KeyMapping km : mc.options.keyMappings) {
            if (isSuppressibleMapping(km)) {
                while (km.consumeClick()) {}
            }
        }
    }

    public static void clearSuppressedClick(InputConstants.Key key) {
        if (key == null || !isMorphKeyIsolationActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.options.keyMappings == null) return;
        for (KeyMapping km : mc.options.keyMappings) {
            if (km != null && key.equals(km.getKey()) && shouldSuppressMapping(km)) {
                km.consumeClick();
            }
        }
    }

    public static int chargingSlot() {
        return chargingSlot;
    }

    public static float chargeProgress() {
        return chargingSlot < 0 || chargeTicks <= 4
                ? 0.0F
                : Math.min(1.0F, (float) (chargeTicks - 4) / (MAX_CHARGE_TICKS - 4));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTickPre(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        boolean nowIsolated = isMorphKeyIsolationActive();
        if (wasIsolated && !nowIsolated) {
            clearClientState();
        }
        wasIsolated = nowIsolated;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        boolean nowIsolated = isMorphKeyIsolationActive();
        if (chargingSlot < 0) return;
        if (!nowIsolated) {
            clearClientState();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow() != null ? mc.getWindow().getWindow() : 0L;
        if (window == 0L || GLFW.glfwGetMouseButton(window, chargingButton) != GLFW.GLFW_PRESS) {
            int slot = chargingSlot;
            float ratio = chargeProgress();
            clearChargeState();
            sendTrigger(slot, ratio);
        } else {
            chargeTicks = Math.min(MAX_CHARGE_TICKS, chargeTicks + 1);
            if (chargeTicks >= MAX_CHARGE_TICKS) {
                int slot = chargingSlot;
                clearChargeState();
                sendTrigger(slot, 1.0F);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onKey(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        dispatch(event.getKey());
    }

    private static boolean isVanillaUsableItem(net.minecraft.world.item.ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getUseAnimation() != net.minecraft.world.item.UseAnim.NONE) return true;
        var item = stack.getItem();
        return item instanceof net.minecraft.world.item.EnderpearlItem
                || item instanceof net.minecraft.world.item.SnowballItem
                || item instanceof net.minecraft.world.item.EggItem
                || item instanceof net.minecraft.world.item.BucketItem
                || item instanceof net.minecraft.world.item.FireworkRocketItem;
    }

    public static boolean shouldPassthroughVanillaMouse(int button) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) {
            return false;
        }
        if (mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult ehr) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                if (mc.player.isShiftKeyDown()) return true;
                net.minecraft.world.entity.Entity target = ehr.getEntity();
                return target instanceof net.minecraft.world.entity.npc.AbstractVillager
                        || target instanceof net.minecraft.world.entity.animal.horse.AbstractHorse
                        || target instanceof net.minecraft.world.entity.TamableAnimal
                        || target instanceof net.minecraft.world.entity.animal.Sheep
                        || target instanceof net.minecraft.world.entity.animal.Cow
                        || target instanceof net.minecraft.world.entity.vehicle.Boat
                        || target instanceof net.minecraft.world.entity.vehicle.AbstractMinecart
                        || target instanceof net.minecraft.world.entity.decoration.ItemFrame
                        || target instanceof net.minecraft.world.entity.decoration.ArmorStand;
            }
            return false;
        }
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr
                && bhr.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                return mc.player.isShiftKeyDown();
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                if (mc.player.isShiftKeyDown()) return true;
                net.minecraft.world.level.block.state.BlockState state = mc.level.getBlockState(bhr.getBlockPos());
                net.minecraft.world.level.block.Block block = state.getBlock();
                return state.hasBlockEntity()
                        || state.getMenuProvider(mc.level, bhr.getBlockPos()) != null
                        || block instanceof net.minecraft.world.level.block.DoorBlock
                        || block instanceof net.minecraft.world.level.block.TrapDoorBlock
                        || block instanceof net.minecraft.world.level.block.FenceGateBlock
                        || block instanceof net.minecraft.world.level.block.ButtonBlock
                        || block instanceof net.minecraft.world.level.block.LeverBlock
                        || block instanceof net.minecraft.world.level.block.BedBlock;
            }
            return false;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && mc.player.isShiftKeyDown()) {
            return isVanillaUsableItem(mc.player.getMainHandItem())
                    || isVanillaUsableItem(mc.player.getOffhandItem());
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        int button = event.getButton();
        if (button < 0) return;
        if (event.getAction() == GLFW.GLFW_PRESS) {
            if (!isMorphKeyIsolationActive()) return;
            if (shouldPassthroughVanillaMouse(button)) return;
            int slot = slotIndexForKeyAll(MorphKeyPool.encodeMouseButton(button));
            if (slot >= 0) {
                event.setCanceled(true);
                Minecraft mc = Minecraft.getInstance();
                int maxSlots = mc.player != null ? ApexClientState.maxMorphSkillSlots(mc.player) : 0;
                if (slot >= maxSlots) {
                    PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slot, 0.0F));
                    return;
                }
                if (mc.level != null && ClientMorphState.cooldownRemainingTicks(slot, mc.level.getGameTime()) > 0) {
                    return;
                }
                if (chargingSlot >= 0 && chargingButton != button) {
                    int prevSlot = chargingSlot;
                    float prevRatio = chargeProgress();
                    clearChargeState();
                    sendTrigger(prevSlot, prevRatio);
                }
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
                int slot = chargingSlot;
                float ratio = chargeProgress();
                clearChargeState();
                if (isMorphKeyIsolationActive()) {
                    event.setCanceled(true);
                    sendTrigger(slot, ratio);
                }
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
        if (isMorphKeyIsolationActive() && isSuppressibleMapping(mapping)) {
            SUPPRESSED_MAPPINGS.add(mapping);
            return true;
        }
        return false;
    }

    private static boolean isSuppressibleMapping(KeyMapping mapping) {
        if (mapping == null) return false;
        if (mapping == DisguiseControls.SWITCH) return false;
        if ((mapping == DisguiseControls.ABILITY
                || mapping == ClientClawEvents.targetLockKey()
                || mapping == ClientClawEvents.upgradePanelKey()) && !claimsMapping(mapping)) {
            return false;
        }
        var opt = Minecraft.getInstance().options;
        if (opt == null) return false;
        if (mapping == opt.keyUp || mapping == opt.keyDown || mapping == opt.keyLeft || mapping == opt.keyRight
                || mapping == opt.keyJump || mapping == opt.keyShift || mapping == opt.keySprint
                || mapping == opt.keyTogglePerspective
                || mapping == opt.keyScreenshot || mapping == opt.keyFullscreen) {
            return false;
        }
        if ((mapping == opt.keyAttack || mapping == opt.keyUse)
                && mapping.getKey().getType() == InputConstants.Type.MOUSE
                && shouldPassthroughVanillaMouse(mapping.getKey().getValue())) {
            return false;
        }
        boolean vanillaUtility = mapping == opt.keyAttack || mapping == opt.keyUse
                || mapping == opt.keyPickItem
                || mapping == opt.keySmoothCamera
                || mapping == opt.keyAdvancements || mapping == opt.keySocialInteractions
                || mapping == opt.keySpectatorOutlines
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

    public static boolean isSwitchKeyCode(int keyCode) {
        InputConstants.Key sw = DisguiseControls.SWITCH.getKey();
        if (!DisguiseControls.SWITCH.getKeyModifier().isActive(DisguiseControls.SWITCH.getKeyConflictContext())) {
            return false;
        }
        if (keyCode <= -100) {
            return sw.getType() == InputConstants.Type.MOUSE && sw.getValue() == MorphKeyPool.decodeMouseButton(keyCode);
        }
        return sw.getType() == InputConstants.Type.KEYSYM && sw.getValue() == keyCode;
    }

    private static int slotIndexForKeyAll(int keyCode) {
        if (keyCode == 0 || isSwitchKeyCode(keyCode)) return -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || !DisguiseSystem.active(mc.player) || !mc.isWindowActive()) {
            return -1;
        }
        DisguiseIdentity identity = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        int limit = Math.min(skills.size(), com.codex.blacklight.disguise.MorphProfile.MAX_SKILLS);
        for (int i = 0; i < limit; i++) {
            if (skills.get(i).boundKeyCode() == keyCode) {
                return i;
            }
        }
        return -1;
    }

    private static int slotIndexForKey(int keyCode) {
        int slot = slotIndexForKeyAll(keyCode);
        if (slot < 0) return -1;
        Minecraft mc = Minecraft.getInstance();
        int maxSlots = mc.player != null ? ApexClientState.maxMorphSkillSlots(mc.player) : 0;
        return slot < maxSlots ? slot : -1;
    }

    private static void sendTrigger(int slot, float chargeRatio) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || !DisguiseSystem.active(mc.player)) return;
        mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slot, chargeRatio));
    }

    private static boolean dispatch(int keyCode) {
        int slot = slotIndexForKeyAll(keyCode);
        if (slot < 0) return false;
        Minecraft mc = Minecraft.getInstance();
        int maxSlots = mc.player != null ? ApexClientState.maxMorphSkillSlots(mc.player) : 0;
        if (slot >= maxSlots) {
            PacketDistributor.sendToServer(new MorphPayloads.MorphSkillTriggerPayload(slot, 0.0F));
            return true;
        }
        if (mc.level != null && ClientMorphState.cooldownRemainingTicks(slot, mc.level.getGameTime()) > 0) {
            return true;
        }
        sendTrigger(slot, 0.0F);
        return true;
    }

    public static boolean claimsKey(int keyCode) {
        if (keyCode == 0 || isSwitchKeyCode(keyCode)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || !DisguiseSystem.active(mc.player)) {
            return false;
        }
        DisguiseIdentity identity = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        int limit = Math.min(skills.size(), com.codex.blacklight.disguise.MorphProfile.MAX_SKILLS);
        for (int i = 0; i < limit; i++) {
            if (skills.get(i).boundKeyCode() == keyCode) {
                return true;
            }
        }
        return false;
    }

    public static boolean claimsMouse(int button) {
        return button >= 0 && claimsKey(MorphKeyPool.encodeMouseButton(button));
    }

    public static boolean claimsInteraction(boolean attack, boolean useItem) {
        if (!isMorphKeyIsolationActive()) return false;
        Minecraft mc = Minecraft.getInstance();
        var opt = mc != null ? mc.options : null;
        if (opt == null) return false;
        boolean claimAttack = attack && claimsMapping(opt.keyAttack)
                && !(opt.keyAttack.getKey().getType() == InputConstants.Type.MOUSE
                    && shouldPassthroughVanillaMouse(opt.keyAttack.getKey().getValue()));
        boolean claimUse = useItem && claimsMapping(opt.keyUse)
                && !(opt.keyUse.getKey().getType() == InputConstants.Type.MOUSE
                    && shouldPassthroughVanillaMouse(opt.keyUse.getKey().getValue()));
        return claimAttack || claimUse;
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
            int btn = MorphKeyPool.decodeMouseButton(code);
            return switch (btn) {
                case 0 -> Component.translatable("hud.blacklight.morph.key.lmb").getString();
                case 1 -> Component.translatable("hud.blacklight.morph.key.rmb").getString();
                case 2 -> Component.translatable("hud.blacklight.morph.key.mmb").getString();
                default -> "M" + (btn + 1);
            };
        }
        try {
            return InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName().getString();
        } catch (Throwable ignored) {
            return MorphKeyPool.fallbackKeyLabel(code);
        }
    }
}
