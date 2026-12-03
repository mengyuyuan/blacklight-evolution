package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.NavalSupplyBarge;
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
 * Sculpted 3D LCU Amphibious Ro-Ro Naval Supply Barge renderer (11m x 5.2m hull):
 * naval grey hull with anti-fouling red boot-top, hinged bow Ro-Ro ramp, armored aft wheelhouse
 * with illuminated bridge glass & red/green navigation lights, rotating radar mast, visible stacked
 * deck ordnance containers (reflecting live cargoLoad & battle damage), and smooth wave heave /
 * sinking pitch & roll animation. 100% RenderType.entityCutout compatible with Sodium + Iris + v4.2.0.
 */
public final class NavalSupplyBargeRenderer extends EntityRenderer<NavalSupplyBarge> {
    private static final ResourceLocation ATLAS =
            ResourceLocation.fromNamespaceAndPath("blacklight", "textures/entity/civilian_vehicles.png");
    private static final float ATLAS_PX = 256.0F;
    private static final float TILE_PX = 32.0F;

    // Clean atlas tiles from existing 256x256 vehicle sheet (zero missing-texture risk!)
    private static final int T_STEEL_X = 7, T_STEEL_Y = 2;       // Dark steel trim
    private static final int T_LIGHT_STEEL_X = 4, T_LIGHT_STEEL_Y = 3; // Light naval grey
    private static final int T_BOOT_RED_X = 7, T_BOOT_RED_Y = 0; // Anti-fouling red waterline
    private static final int T_CHARRED_X = 7, T_CHARRED_Y = 1;   // Battle-damaged / charred hull
    private static final int T_GLASS_X = 2, T_GLASS_Y = 1;       // Tinted wheelhouse bridge glass
    private static final int T_CARGO_TAN_X = 5, T_CARGO_TAN_Y = 0; // Ordnance crate / ammo stack
    private static final int T_CARGO_OLIVE_X = 6, T_CARGO_OLIVE_Y = 0; // Military container
    private static final int T_NAV_RED_X = 2, T_NAV_RED_Y = 2;   // Port navigation light
    private static final int T_NAV_BLUE_X = 3, T_NAV_BLUE_Y = 2; // Starboard/bridge beacon
    private static final int T_WHITE_GLOW_X = 0, T_WHITE_GLOW_Y = 2; // Searchlight / bridge floodlight

    public NavalSupplyBargeRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 2.8F;
    }

    @Override
    public ResourceLocation getTextureLocation(NavalSupplyBarge entity) {
        return ATLAS;
    }

    @Override
    public void render(NavalSupplyBarge entity, float yaw, float partial, PoseStack stack,
                       MultiBufferSource buffers, int light) {
        stack.pushPose();
        try {
            renderHull(entity, partial, stack, buffers, light);
        } finally {
            stack.popPose();
        }
        super.render(entity, yaw, partial, stack, buffers, light);
    }

    private void renderHull(NavalSupplyBarge entity, float partial, PoseStack stack,
                            MultiBufferSource buffers, int light) {

        float time = entity.tickCount + partial;
        int sinkTicks = entity.sinkingTicks();
        float sinkFrac = Mth.clamp(sinkTicks / (float) NavalSupplyBarge.MAX_SINKING_TICKS, 0.0F, 1.0F);
        float heave = sinkFrac > 0.0F ? 0.0F : Mth.sin(time * 0.09F) * 0.06F;
        float waveRoll = sinkFrac > 0.0F ? sinkFrac * 24.0F : Mth.cos(time * 0.07F) * 1.4F;
        float pitch = sinkFrac > 0.0F ? sinkFrac * 22.0F : Mth.sin(time * 0.06F) * 0.8F;

        stack.translate(0.0F, heave, 0.0F);
        float interpYaw = Mth.rotLerp(partial, entity.yRotO, entity.getYRot());
        stack.mulPose(Axis.YP.rotationDegrees(-interpYaw));
        stack.mulPose(Axis.XP.rotationDegrees(pitch));
        stack.mulPose(Axis.ZP.rotationDegrees(waveRoll));

        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(ATLAS));
        boolean damaged = entity.health() < entity.maxHealth() * 0.35F || sinkFrac > 0.0F;
        boolean hitFlash = entity.clientHurtFlashTicks() > 0;
        boolean watch = entity.isBlackwatch();
        int hullTx = damaged ? T_CHARRED_X : (watch ? T_STEEL_X : T_LIGHT_STEEL_X);
        int hullTy = damaged ? T_CHARRED_Y : (watch ? T_STEEL_Y : T_LIGHT_STEEL_Y);
        float hr = hitFlash ? 1.0F : (watch ? 0.34F : 0.54F);
        float hg = hitFlash ? 0.45F : (watch ? 0.37F : 0.58F);
        float hb = hitFlash ? 0.38F : (watch ? 0.42F : 0.62F);

        // 1) Red anti-fouling lower waterline keel (10.6m long x 4.8m wide)
        box(stack, vc, -2.4F, -0.35F, -5.3F, 2.4F, 0.28F, 5.3F, T_BOOT_RED_X, T_BOOT_RED_Y, light, 0.72F, 0.25F, 0.22F);

        // 2) Main armored steel hull & flat cargo well deck
        box(stack, vc, -2.55F, 0.28F, -5.5F, 2.55F, 1.05F, 5.1F, hullTx, hullTy, light, hr, hg, hb);

        // 3) Port & starboard steel gunwales / side bulwarks protecting well deck
        box(stack, vc, -2.55F, 1.05F, -4.8F, -2.15F, 1.95F, 4.9F, T_STEEL_X, T_STEEL_Y, light, 0.42F, 0.46F, 0.50F);
        box(stack, vc, 2.15F, 1.05F, -4.8F, 2.55F, 1.95F, 4.9F, T_STEEL_X, T_STEEL_Y, light, 0.42F, 0.46F, 0.50F);

        // 4) Hinged Bow Ro-Ro Landing Ramp (at +Z bow, smoothly interpolated 16° <-> 78°!)
        stack.pushPose();
        stack.translate(0.0F, 0.95F, 5.05F);
        float rampAngle = Mth.lerp(entity.rampProgress(partial), 16.0F, 78.0F);
        stack.mulPose(Axis.XP.rotationDegrees(rampAngle));
        box(stack, vc, -2.10F, 0.0F, -0.18F, 2.10F, 2.15F, 0.18F, T_STEEL_X, T_STEEL_Y, light, 0.38F, 0.41F, 0.44F);
        stack.popPose();

        // 5) Aft Armored Wheelhouse & Navigation Bridge (at -Z stern)
        box(stack, vc, -2.05F, 1.05F, -5.15F, 2.05F, 3.15F, -2.75F, hullTx, hullTy, light,
                watch ? 0.30F : 0.48F, watch ? 0.33F : 0.52F, watch ? 0.38F : 0.56F);
        // Illuminated panoramic bridge windows (FULL_BRIGHT when afloat, dark when sinking)
        int bridgeLight = sinkFrac > 0.0F ? light : LightTexture.FULL_BRIGHT;
        box(stack, vc, -1.75F, 2.25F, -2.78F, 1.75F, 2.85F, -2.68F, T_GLASS_X, T_GLASS_Y, bridgeLight, 0.72F, 0.92F, 1.0F);
        // Exhaust funnel behind bridge
        box(stack, vc, 1.15F, 3.15F, -4.65F, 1.65F, 4.15F, -4.05F, T_STEEL_X, T_STEEL_Y, light, 0.25F, 0.26F, 0.28F);

        // 6) Mast + Rotating Radar Crossbar + Navigation Running Lights
        box(stack, vc, -0.10F, 3.15F, -3.95F, 0.10F, 4.95F, -3.75F, T_STEEL_X, T_STEEL_Y, light, 0.36F, 0.38F, 0.40F);
        stack.pushPose();
        stack.translate(0.0F, 4.75F, -3.85F);
        stack.mulPose(Axis.YP.rotationDegrees(sinkFrac > 0.0F ? 0.0F : time * 7.5F));
        box(stack, vc, -0.95F, -0.08F, -0.10F, 0.95F, 0.12F, 0.10F, T_LIGHT_STEEL_X, T_LIGHT_STEEL_Y, light, 0.78F, 0.80F, 0.82F);
        stack.popPose();
        if (sinkFrac == 0.0F) {
            // Right-handed +Z bow: Port (+X) red & Starboard (-X) cyan-green navigation lamps + Bow searchlight
            box(stack, vc, 2.18F, 2.02F, -2.95F, 2.45F, 2.26F, -2.68F, T_NAV_RED_X, T_NAV_RED_Y, LightTexture.FULL_BRIGHT, 1.0F, 0.25F, 0.20F);
            box(stack, vc, -2.45F, 2.02F, -2.95F, -2.18F, 2.26F, -2.68F, T_NAV_BLUE_X, T_NAV_BLUE_Y, LightTexture.FULL_BRIGHT, 0.25F, 1.0F, 0.55F);
            box(stack, vc, -0.25F, 3.18F, -2.80F, 0.25F, 3.45F, -2.55F, T_WHITE_GLOW_X, T_WHITE_GLOW_Y, LightTexture.FULL_BRIGHT, 1.0F, 0.96F, 0.82F);
        }

        // 7) Visible Stacked Ordnance Containers & Artillery Shell Crates in Well Deck (scaled to cargoLoad!)
        int crates = Math.max(0, (int) Math.ceil(entity.cargoLoad() / 17.0));
        float[][] slots = {
                {-1.75F, 1.05F, 2.45F, -0.20F, 2.35F, 4.20F},
                {0.20F, 1.05F, 2.45F, 1.75F, 2.35F, 4.20F},
                {-1.75F, 1.05F, 0.35F, -0.20F, 2.45F, 2.15F},
                {0.20F, 1.05F, 0.35F, 1.75F, 2.45F, 2.15F},
                {-1.75F, 1.05F, -1.95F, -0.20F, 2.50F, 0.05F},
                {0.20F, 1.05F, -1.95F, 1.75F, 2.50F, 0.05F},
        };
        for (int i = 0; i < Math.min(crates, slots.length); i++) {
            float[] s = slots[i];
            boolean olive = (i % 2) == 0;
            int ctx = damaged ? T_CHARRED_X : (olive ? T_CARGO_OLIVE_X : T_CARGO_TAN_X);
            int cty = damaged ? T_CHARRED_Y : (olive ? T_CARGO_OLIVE_Y : T_CARGO_TAN_Y);
            float cr = damaged ? 0.32F : (olive ? 0.36F : 0.72F);
            float cg = damaged ? 0.28F : (olive ? 0.44F : 0.62F);
            float cb = damaged ? 0.26F : (olive ? 0.30F : 0.42F);
            box(stack, vc, s[0], s[1], s[2], s[3], s[4], s[5], ctx, cty, light, cr, cg, cb);
        }
    }

    private static void box(PoseStack stack, VertexConsumer vc,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int tx, int ty, int light, float r, float g, float b) {
        float u0 = (tx * TILE_PX + 1.0F) / ATLAS_PX;
        float v0 = (ty * TILE_PX + 1.0F) / ATLAS_PX;
        float u1 = ((tx + 1) * TILE_PX - 1.0F) / ATLAS_PX;
        float v1 = ((ty + 1) * TILE_PX - 1.0F) / ATLAS_PX;
        PoseStack.Pose pose = stack.last();
        Matrix4f m = pose.pose();
        // Top (+Y)
        quad(vc, m, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, u0, v0, u1, v1, light, r, g, b, 0, 1, 0);
        // Bottom (-Y)
        quad(vc, m, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, u0, v0, u1, v1, light, r * 0.65F, g * 0.65F, b * 0.65F, 0, -1, 0);
        // North (-Z)
        quad(vc, m, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, u0, v0, u1, v1, light, r * 0.84F, g * 0.84F, b * 0.84F, 0, 0, -1);
        // South (+Z)
        quad(vc, m, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, u0, v0, u1, v1, light, r * 0.90F, g * 0.90F, b * 0.90F, 0, 0, 1);
        // West (-X)
        quad(vc, m, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, u0, v0, u1, v1, light, r * 0.78F, g * 0.78F, b * 0.78F, -1, 0, 0);
        // East (+X)
        quad(vc, m, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, u0, v0, u1, v1, light, r * 0.82F, g * 0.82F, b * 0.82F, 1, 0, 0);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, PoseStack.Pose pose,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float u0, float v0, float u1, float v1, int light,
                             float r, float g, float b, float nx, float ny, float nz) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, 1.0F).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, 1.0F).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, 1.0F).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, 1.0F).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
