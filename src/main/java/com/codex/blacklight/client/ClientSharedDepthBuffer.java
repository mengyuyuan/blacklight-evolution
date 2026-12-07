package com.codex.blacklight.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;

/** Single shared off-screen depth buffer reused across post-processing passes instead of allocating per-effect TextureTargets. */
public final class ClientSharedDepthBuffer {
    private static TextureTarget depth;

    private ClientSharedDepthBuffer() {}

    public static boolean save(RenderTarget main) {
        if (main == null) return false;
        if (depth == null || depth.width != main.width || depth.height != main.height
                || depth.isStencilEnabled() != main.isStencilEnabled()) {
            if (depth != null) depth.destroyBuffers();
            depth = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) depth.enableStencil();
        }
        depth.copyDepthFrom(main);
        return true;
    }

    public static void restore(RenderTarget main) {
        if (depth != null && main != null) {
            main.copyDepthFrom(depth);
        }
    }

    public static void release() {
        if (depth != null) {
            depth.destroyBuffers();
            depth = null;
        }
    }
}
