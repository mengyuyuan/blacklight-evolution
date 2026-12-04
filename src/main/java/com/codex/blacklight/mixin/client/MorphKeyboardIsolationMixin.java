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
            if (DisguiseControls.SWITCH.matches(key, scanCode)) {
                DisguiseControls.onIsolatedSwitchKey(action);
            } else if (action == GLFW.GLFW_PRESS && MorphKeyRouter.claimsKey(key)) {
                MorphKeyRouter.triggerIsolatedKey(key);
            }
            return;
        }
        original.call(key, scanCode, action, modifiers);
    }
}
