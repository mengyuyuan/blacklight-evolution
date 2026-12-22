package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** Preserve the shader pack's framebuffer blend factors around the world-space sky pass. */
record SkyBlendState(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
    static SkyBlendState enter() {
        var previous = new SkyBlendState(
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA));
        // Some Oculus post passes leave premultiplied RGB active outside Minecraft's
        // state cache. Reconcile that cache before asking for straight-alpha blending.
        previous.apply();
        RenderSystem.defaultBlendFunc();
        return previous;
    }

    void apply() {
        RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }
}
