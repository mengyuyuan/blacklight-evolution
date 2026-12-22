package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Some packs bake volumetric clouds into the sky without writing their depth. In stage I
 * the bite belongs only on the visible disc. Copy a small crop on the GPU and attenuate
 * the pigment on obscured pixels. No framebuffer readback or analysis on the CPU.
 */
final class EclipseExposure {
    private static final int SIZE=192;
    private static ResourceLocation crop;
    private static DynamicTexture texture;

    private EclipseExposure() {}

    static void sample(Matrix4f view, Matrix4f projection, Vec3 pole, boolean moon, float weight) {
        if (SkyMesh.material==null || weight<=0) return;
        var gate=SkyMesh.material.getUniform("DiscExposure");
        if (gate==null) return;
        var main=Minecraft.getInstance().getMainRenderTarget();
        if (main.width<SIZE || main.height<SIZE) return;
        Vector4f q=new Vector4f((float)pole.x,(float)pole.y,(float)pole.z,0).mul(view).mul(projection);
        if (q.w<=.05F) return;
        int cx=Math.round(main.width*(.5F+.5F*q.x/q.w));
        int cy=Math.round(main.height*(.5F+.5F*q.y/q.w));
        if (cx<-SIZE || cy<-SIZE || cx>=main.width+SIZE || cy>=main.height+SIZE) return;
        int x=Math.max(0,Math.min(main.width-SIZE,cx-SIZE/2));
        int y=Math.max(0,Math.min(main.height-SIZE,cy-SIZE/2));
        int read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previous=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            if (texture==null) {
                texture=new DynamicTexture(SIZE,SIZE,false);
                crop=Minecraft.getInstance().getTextureManager().register("blacklight_disc",texture);
            }
            if (read!=main.frameBufferId) GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,main.frameBufferId);
            RenderSystem.bindTexture(texture.getId());
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,x,y,SIZE,SIZE);
        } finally {
            RenderSystem.bindTexture(previous);
            if (read!=main.frameBufferId) GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
        }
        RenderSystem.setShaderTexture(1,texture.getId());
        gate.set((float)x,(float)y,1F/SIZE,moon?-weight:weight);
    }

    static void reset() {
        if (SkyMesh.material!=null) {
            var gate=SkyMesh.material.getUniform("DiscExposure");
            if (gate!=null) gate.set(0F,0F,0F,0F);
        }
    }

    static void release() {
        if (crop!=null) {
            Minecraft.getInstance().getTextureManager().release(crop);
            crop=null;
            texture=null;
        }
    }
}
