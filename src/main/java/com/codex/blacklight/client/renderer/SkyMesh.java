package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;

/** Sky silhouettes use an unlit pass. The moving ground shadow uses an entity pass. */
final class SkyMesh implements AutoCloseable {
    static final ResourceLocation FILAMENTS = texture("filaments");
    static final ResourceLocation MEMBRANE = texture("membrane");
    static final ResourceLocation VAULT = texture("vault");
    static final ResourceLocation SUSPENSOR = texture("suspensor");
    static final ResourceLocation UMBRA = texture("umbra");

    private static ResourceLocation texture(String id) {
        return new ResourceLocation("blacklight","textures/sky/"+id+".png");
    }

    static ShaderInstance material;
    private final MultiBufferSource.BufferSource buffers;
    private final PoseStack.Pose pose;
    private final Matrix4f rotation;
    private RenderType layer;
    private VertexConsumer out;
    private BufferBuilder mesh;
    private static final SkyVertexPage PAGE = new SkyVertexPage();
    private int texture;
    private ShaderInstance before;
    private boolean depth, cull, blend, write;

    SkyMesh(PoseStack poses, Matrix4f view, boolean entityPass) {
        pose = poses.last();
        buffers = entityPass ? ShaderPackCompat.buffers() : null;
        rotation = view;
        if (!entityPass) {
            texture = RenderSystem.getShaderTexture(0);
            before = RenderSystem.getShader();
            blend = GL11.glIsEnabled(GL11.GL_BLEND);
            cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            var stack = RenderSystem.getModelViewStack();
            stack.pushPose();
            stack.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.setShader(() -> material != null ? material : GameRenderer.getPositionTexColorShader());
        }
    }

    void start(ResourceLocation map) {
        finish();
        if (buffers != null) {
            layer = RenderType.entityTranslucentEmissive(map);
            out = buffers.getBuffer(layer);
        } else {
            RenderSystem.setShaderTexture(0,map);
            PAGE.begin();
            mesh = Tesselator.getInstance().getBuilder();
            mesh.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
        }
    }

    private void finish() {
        if (layer != null) {
            buffers.endBatch(layer);
            layer = null;
        } else if (mesh != null) {
            PAGE.submit(mesh);
            var built=mesh.endOrDiscardIfEmpty();
            if (built != null) BufferUploader.drawWithShader(built);
            mesh=null;
        }
    }

    public void close() {
        try {
            finish();
        } finally {
            if (buffers == null) {
                RenderSystem.getModelViewStack().popPose();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setShaderTexture(0,texture);
                if (before != null) RenderSystem.setShader(() -> before);
                RenderSystem.depthMask(write);
                if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
                if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            }
        }
    }

    void v(Vec3 p, double u, double v, int color) {
        vertex((float)p.x, (float)p.y, (float)p.z, (float)u, (float)v, color);
    }

    void vertex(float x, float y, float z, float u, float v, int c) {
        if (buffers != null) {
            out.vertex(pose.pose(),x,y,z).color(c).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(LightTexture.FULL_BRIGHT).normal(pose.normal(),0,1,0).endVertex();
        } else {
            PAGE.vertex(mesh,rotation,x,y,z,u,v,c);
        }
    }

    void strip(Vector3d a, Vector3d b, Vector3d wa, Vector3d wb, int ca, int cb) {
        vertex((float)(a.x-wa.x),(float)(a.y-wa.y),(float)(a.z-wa.z),.04F,.04F,ca);
        vertex((float)(a.x+wa.x),(float)(a.y+wa.y),(float)(a.z+wa.z),.20F,.04F,ca);
        vertex((float)(b.x+wb.x),(float)(b.y+wb.y),(float)(b.z+wb.z),.20F,.19F,cb);
        vertex((float)(b.x-wb.x),(float)(b.y-wb.y),(float)(b.z-wb.z),.04F,.19F,cb);
    }

    void glint(Vector3d p, Vector3d r, Vector3d up, int color) {
        vertex((float)(p.x+up.x-r.x),(float)(p.y+up.y-r.y),(float)(p.z+up.z-r.z),.502F,.002F,color);
        vertex((float)(p.x-up.x-r.x),(float)(p.y-up.y-r.y),(float)(p.z-up.z-r.z),.502F,.498F,color);
        vertex((float)(p.x-up.x+r.x),(float)(p.y-up.y+r.y),(float)(p.z-up.z+r.z),.998F,.498F,color);
        vertex((float)(p.x+up.x+r.x),(float)(p.y+up.y+r.y),(float)(p.z+up.z+r.z),.998F,.002F,color);
    }

    void patch(Vec3 p, Vec3 r, Vec3 up, double u, double v, int color) {
        v(p.add(up).subtract(r),u+.002,v+.002,color);
        v(p.subtract(up).subtract(r),u+.002,v+.498,color);
        v(p.subtract(up).add(r),u+.498,v+.498,color);
        v(p.add(up).add(r),u+.498,v+.002,color);
    }
}
