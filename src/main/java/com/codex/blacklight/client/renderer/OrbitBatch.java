package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.camera.CosmicOpeningTimeline.Frame;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Small compatibility layer for the GUI pass. The scene has a single material atlas. */
final class OrbitBatch {
    static final ResourceLocation MAP = new ResourceLocation("blacklight", "textures/sky/orbit.png");
    static ShaderInstance material;
    private final Matrix4f view = new Matrix4f();
    private BufferBuilder mesh;
    private static final SkyVertexPage PAGE = new SkyVertexPage();
    private final Frame frame;
    final float aspect;
    final Vec3 right;
    final Vec3 up;

    OrbitBatch(Frame frame, float aspect) {
        this.frame = frame;
        this.aspect = aspect;
        up = frame.camUp();
        right = frame.lookAt().subtract(frame.camPos()).cross(up).normalize();
        RenderSystem.setShaderTexture(0, MAP);
        RenderSystem.setShader(() -> material != null ? material : GameRenderer.getPositionTexColorShader());
    }

    void screen() {
        view.identity();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(-aspect, aspect, -1, 1, -1, 1),
                VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        start();
    }

    void perspective() {
        Vec3 eye = frame.camPos(), focus = frame.lookAt();
        view.setLookAt((float) eye.x, (float) eye.y, (float) eye.z,
                (float) focus.x, (float) focus.y, (float) focus.z, (float) up.x, (float) up.y, (float) up.z);
        float tan = (float) Math.tan(Math.toRadians(frame.fov() * 0.5));
        float fov = (float) (2 * Math.atan(tan * Math.max(1, 1.23 / aspect)));
        float near = switch (frame.stage()) {
            case SOLAR_OVERVIEW, SUN_WRAP -> 2.4F;
            case MOON_WRAP -> 0.35F;
            default -> 0.08F;
        };
        RenderSystem.setProjectionMatrix(new Matrix4f().setPerspective(fov, aspect, near, 480),
                VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableDepthTest();
    }

    void solid() {
        RenderSystem.depthMask(true);
        start();
    }

    void surface() {
        RenderSystem.depthMask(false);
        start();
    }

    private void start() {
        PAGE.begin();
        mesh = Tesselator.getInstance().getBuilder();
        mesh.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    void finish() {
        PAGE.submit(mesh);
        var built = mesh.endOrDiscardIfEmpty();
        if (built != null) BufferUploader.drawWithShader(built);
    }

    private void vertex(float x, float y, float z, float u, float v, int color) {
        PAGE.vertex(mesh, view, x, y, z, u, v, color);
    }

    void vertex(Vec3 v, double u, double t, int tile, int color) {
        float tx = ((tile & 7) * 128 + 0.5F + (float)u * 127) / 1024;
        float ty = ((tile >> 3) * 128 + 0.5F + (float)t * 127) / 1024;
        vertex((float)v.x, (float)v.y, (float)v.z, tx, ty, color);
    }

    void rect(double x, double y, double w, double h, float u, float v, float du, float dv, int color) {
        float left = (float)(x-w), right = (float)(x+w), top = (float)(y+h), bottom = (float)(y-h);
        vertex(left, top, 0, u, v, color);
        vertex(left, bottom, 0, u, v+dv, color);
        vertex(right, bottom, 0, u+du, v+dv, color);
        vertex(right, top, 0, u+du, v, color);
    }

    void stamp(double x, double y, double w, double h, int tile, int color) {
        rect(x, y, w, h, (tile & 7)*0.125F+0.0005F, (tile >> 3)*0.125F+0.0005F, 0.124F, 0.124F, color);
    }

    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int tile, int color) {
        vertex(a, 0, 0, tile, color);
        vertex(b, 0, 1, tile, color);
        vertex(c, 1, 1, tile, color);
        vertex(d, 1, 0, tile, color);
    }

    void sprite(Vec3 p, double w, double h, int tile, int color) {
        Vec3 r = right.scale(w), v = up.scale(h);
        quad(p.subtract(r).add(v), p.subtract(r).subtract(v), p.add(r).subtract(v), p.add(r).add(v), tile, color);
    }

    void strip(Vec3 a, Vec3 b, Vec3 wa, Vec3 wb, int ca, int cb) {
        vertex(a.subtract(wa), 0, 0, 27, ca);
        vertex(a.add(wa), 0, 1, 27, ca);
        vertex(b.add(wb), 1, 1, 27, cb);
        vertex(b.subtract(wb), 1, 0, 27, cb);
    }

    void line(Vec3 a, Vec3 b, double width, int color) {
        Vec3 side = b.subtract(a).cross(frame.camPos().subtract(a)).normalize().scale(width);
        strip(a, b, side, side, color, color);
    }

    static int ink(int rgb, double opacity) {
        return ((int)Math.min(255, Math.max(0, opacity*255+0.5)) << 24) | (rgb & 0xFFFFFF);
    }

    static int shade(int color, double k) {
        int r = (int)Math.min(255, (color >> 16 & 255) * k);
        int g = (int)Math.min(255, (color >> 8 & 255) * k);
        int b = (int)Math.min(255, (color & 255) * k);
        return color & 0xff000000 | (r << 16) | (g << 8) | b;
    }
}
