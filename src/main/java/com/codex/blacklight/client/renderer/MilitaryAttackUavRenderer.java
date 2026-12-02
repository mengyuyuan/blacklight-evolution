package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.MilitaryAttackUav;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * Crisp 3D procedural airframe renderer for MQ-9 Strike UCAV & Blackwatch Loitering Munition.
 * Uses the bundled metallic airframe finish sheet with dynamic underwing missile stores,
 * spinning rear pusher propeller, and emissive lock-on/targeting seeker beacons.
 */
public final class MilitaryAttackUavRenderer extends EntityRenderer<MilitaryAttackUav> {
    private static final ResourceLocation SKIN =
            ResourceLocation.fromNamespaceAndPath("blacklight", "textures/entity/airframe_finishes.png");

    public MilitaryAttackUavRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        shadowRadius = 1.6F;
    }

    @Override
    public ResourceLocation getTextureLocation(MilitaryAttackUav entity) {
        return SKIN;
    }

    @Override
    public void render(MilitaryAttackUav entity, float yaw, float partial, PoseStack stack,
                       MultiBufferSource buffers, int light) {
        boolean loiter = entity.isLoiterMunition();
        int ammo = entity.ammo();
        int phase = entity.phase();
        float spin = (entity.tickCount + partial) * 34.0F;

        stack.pushPose();
        try {
            stack.translate(0.0, 0.45, 0.0);
            stack.mulPose(Axis.YP.rotationDegrees(-yaw));
            stack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partial, entity.xRotO, entity.getXRot())));
            float s = loiter
                    ? com.codex.blacklight.military.vehicle.VehicleDisplayScale.LOITER_UAV
                    : com.codex.blacklight.military.vehicle.VehicleDisplayScale.STRIKE_UCAV;
            shadowRadius = 1.6F * s;
            stack.scale(s, s, s);

            var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(SKIN));
            if (loiter) {
                renderLoiterMunition(stack, consumer, light, phase, spin);
            } else {
                renderStrikeUcav(stack, consumer, light, ammo, phase, spin);
            }
        } finally {
            stack.popPose();
        }
        super.render(entity, yaw, partial, stack, buffers, light);
    }

    private static void renderStrikeUcav(PoseStack stack, VertexConsumer out, int light,
                                         int ammo, int phase, float spin) {
        int bodyCol = 0xffcfd8d6;
        int darkCol = 0xff5a6669;
        int wingCol = 0xffb7c4c2;
        int missileCol = 0xffe4e8e2;

        // Sleek long MQ-9 fuselage + dorsal satcom bulge + EO/IR optical turret
        box(stack, out, -0.18F, -0.14F, -1.45F, 0.36F, 0.28F, 2.85F, bodyCol, light);
        box(stack, out, -0.15F, 0.14F, 0.45F, 0.30F, 0.14F, 0.88F, wingCol, light);
        box(stack, out, -0.11F, -0.26F, 0.78F, 0.22F, 0.16F, 0.24F, darkCol, light);
        // High-aspect swept wings (3.8m wingspan)
        box(stack, out, -1.90F, 0.01F, -0.20F, 3.80F, 0.06F, 0.48F, wingCol, light);
        // Twin angled V-tail stabilizers
        stack.pushPose();
        stack.translate(-0.14F, 0.12F, -1.28F);
        stack.mulPose(Axis.ZP.rotationDegrees(32.0F));
        box(stack, out, -0.03F, 0.0F, -0.16F, 0.06F, 0.56F, 0.34F, wingCol, light);
        stack.popPose();

        stack.pushPose();
        stack.translate(0.14F, 0.12F, -1.28F);
        stack.mulPose(Axis.ZP.rotationDegrees(-32.0F));
        box(stack, out, -0.03F, 0.0F, -0.16F, 0.06F, 0.56F, 0.34F, wingCol, light);
        stack.popPose();

        // Spinning rear turboprop blades
        stack.pushPose();
        stack.translate(0.0F, 0.0F, -1.52F);
        stack.mulPose(Axis.ZP.rotationDegrees(spin));
        box(stack, out, -0.44F, -0.035F, -0.02F, 0.88F, 0.07F, 0.04F, darkCol, light);
        box(stack, out, -0.035F, -0.44F, -0.02F, 0.07F, 0.88F, 0.04F, darkCol, light);
        stack.popPose();

        // Live underwing micro-missiles (visibly disappear as ammo is expended: 4 -> 0!)
        float[] pylonX = {-0.95F, 0.95F, -0.58F, 0.58F};
        for (int i = 0; i < Math.min(4, ammo); i++) {
            float px = pylonX[i];
            box(stack, out, px - 0.025F, -0.12F, -0.06F, 0.05F, 0.13F, 0.22F, darkCol, light);
            box(stack, out, px - 0.045F, -0.20F, -0.26F, 0.09F, 0.09F, 0.68F, missileCol, light);
            box(stack, out, px - 0.03F, -0.185F, 0.42F, 0.06F, 0.06F, 0.08F, 0xffd9483b, LightTexture.FULL_BRIGHT);
        }

        // Emissive status beacon (emerald orbit / amber weapons-free engagement / sky-cyan RTB rearm)
        int beacon = phase == MilitaryAttackUav.PHASE_ENGAGE ? 0xffffa62b
                : phase == MilitaryAttackUav.PHASE_RTB_REARM ? 0xff38c4ff : 0xff45e082;
        box(stack, out, -0.06F, -0.24F, 1.00F, 0.12F, 0.10F, 0.08F, beacon, LightTexture.FULL_BRIGHT);
    }

    private static void renderLoiterMunition(PoseStack stack, VertexConsumer out, int light,
                                             int phase, float spin) {
        int stealthBody = 0xff2b3338;
        int stealthWing = 0xff3d484f;
        int stripeCol = 0xffb8322c;

        // Compact stealth tube fuselage + tandem X-wings
        box(stack, out, -0.11F, -0.10F, -0.92F, 0.22F, 0.20F, 1.84F, stealthBody, light);
        box(stack, out, -1.05F, 0.02F, -0.10F, 2.10F, 0.045F, 0.26F, stealthWing, light);
        box(stack, out, -0.58F, -0.02F, -0.76F, 1.16F, 0.04F, 0.20F, stealthWing, light);
        // Blackwatch crimson warhead collar
        box(stack, out, -0.115F, -0.105F, 0.56F, 0.23F, 0.21F, 0.18F, stripeCol, light);
        // Twin vertical tail fins
        box(stack, out, -0.54F, 0.02F, -0.84F, 0.04F, 0.28F, 0.22F, stealthBody, light);
        box(stack, out, 0.50F, 0.02F, -0.84F, 0.04F, 0.28F, 0.22F, stealthBody, light);
        // Rear pusher prop
        stack.pushPose();
        stack.translate(0.0F, 0.0F, -0.96F);
        stack.mulPose(Axis.ZP.rotationDegrees(spin * 1.4F));
        box(stack, out, -0.28F, -0.025F, -0.015F, 0.56F, 0.05F, 0.03F, 0xff5a666b, light);
        stack.popPose();
        // Glowing seeker nose (pulses crimson red on terminal dive)
        int seeker = phase == MilitaryAttackUav.PHASE_DIVING ? 0xffff2929 : 0xffff7040;
        box(stack, out, -0.07F, -0.07F, 0.90F, 0.14F, 0.14F, 0.12F, seeker, LightTexture.FULL_BRIGHT);
    }

    /** Emit a crisp shaded 6-face axis-aligned box mapped onto the solid light-metallic swatch of airframe_finishes.png. */
    private static void box(PoseStack stack, VertexConsumer out,
                            float x, float y, float z, float w, float h, float d, int argb, int light) {
        PoseStack.Pose pose = stack.last();
        Matrix4f m = pose.pose();
        float x1 = x + w, y1 = y + h, z1 = z + d;
        float u0 = 0.07F, u1 = 0.11F, v0 = 0.10F, v1 = 0.90F;
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255, a = (argb >>> 24) & 255;

        // Top (+Y)
        quad(m, pose, out, x, y1, z1, x1, y1, z1, x1, y1, z, x, y1, z, 0, 1, 0, r, g, b, a, u0, u1, v0, v1, light);
        // Bottom (-Y)
        quad(m, pose, out, x, y, z, x1, y, z, x1, y, z1, x, y, z1, 0, -1, 0, r * 3 / 4, g * 3 / 4, b * 3 / 4, a, u0, u1, v0, v1, light);
        // Front (+Z)
        quad(m, pose, out, x, y, z1, x1, y, z1, x1, y1, z1, x, y1, z1, 0, 0, 1, r * 9 / 10, g * 9 / 10, b * 9 / 10, a, u0, u1, v0, v1, light);
        // Back (-Z)
        quad(m, pose, out, x1, y, z, x, y, z, x, y1, z, x1, y1, z, 0, 0, -1, r * 8 / 10, g * 8 / 10, b * 8 / 10, a, u0, u1, v0, v1, light);
        // Left (-X)
        quad(m, pose, out, x, y, z, x, y, z1, x, y1, z1, x, y1, z, -1, 0, 0, r * 85 / 100, g * 85 / 100, b * 85 / 100, a, u0, u1, v0, v1, light);
        // Right (+X)
        quad(m, pose, out, x1, y, z1, x1, y, z, x1, y1, z, x1, y1, z1, 1, 0, 0, r * 85 / 100, g * 85 / 100, b * 85 / 100, a, u0, u1, v0, v1, light);
    }

    private static void quad(Matrix4f m, PoseStack.Pose pose, VertexConsumer out,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float nx, float ny, float nz,
                             int r, int g, int b, int a,
                             float u0, float u1, float v0, float v1, int light) {
        out.addVertex(m, x0, y0, z0).setColor(r, g, b, a).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        out.addVertex(m, x1, y1, z1).setColor(r, g, b, a).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        out.addVertex(m, x2, y2, z2).setColor(r, g, b, a).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        out.addVertex(m, x3, y3, z3).setColor(r, g, b, a).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
