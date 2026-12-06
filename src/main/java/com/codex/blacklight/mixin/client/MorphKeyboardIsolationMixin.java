package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.DisguiseControls;
import com.codex.blacklight.client.MorphKeyRouter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.KeyboardHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Isolates raw keyboard events while morphed so other mods cannot intercept or trigger extra keybinds. */
@Mixin(KeyboardHandler.class)
public abstract class MorphKeyboardIsolationMixin {
    @WrapOperation(
            method = "keyPress",
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/client/ForgeHooksClient;onKeyInput(IIII)V", remap = false)
    )
    private void blacklight$isolateModKeyInput(int key, int scanCode, int action, int modifiers,
                                               Operation<Void> original) {
        if (MorphKeyRouter.isMorphKeyIsolationActive()) {
            if (DisguiseControls.SWITCH.matches(key, scanCode)
                    && (action == GLFW.GLFW_RELEASE
                        || DisguiseControls.SWITCH.getKeyModifier().isActive(DisguiseControls.SWITCH.getKeyConflictContext()))) {
                DisguiseControls.onIsolatedSwitchKey(action);
                return;
            }
            if (action == GLFW.GLFW_PRESS && MorphKeyRouter.claimsKey(key)) {
                MorphKeyRouter.triggerIsolatedKey(key);
                return;
            }
            if (action == GLFW.GLFW_RELEASE && !MorphKeyRouter.claimsKey(key)) {
                original.call(key, scanCode, action, modifiers);
                return;
            }
            if ((DisguiseControls.ABILITY.matches(key, scanCode)
                        && !MorphKeyRouter.claimsMapping(DisguiseControls.ABILITY))
                    || (com.codex.blacklight.client.ClientClawEvents.targetLockKey().matches(key, scanCode)
                        && !MorphKeyRouter.claimsMapping(com.codex.blacklight.client.ClientClawEvents.targetLockKey()))
                    || (com.codex.blacklight.client.ClientClawEvents.upgradePanelKey().matches(key, scanCode)
                        && !MorphKeyRouter.claimsMapping(com.codex.blacklight.client.ClientClawEvents.upgradePanelKey()))) {
                original.call(key, scanCode, action, modifiers);
            }
            return;
        }
        original.call(key, scanCode, action, modifiers);
    }
}
