package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.CivilianVehicle;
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

/**
 * Multi-variant 3D EntityRenderer for CivilianVehicle (Sedan, Taxi, Police Cruiser,
 * Civilian Ambulance, Fire Truck, Evacuation Bus).
 * Uses 100% standard RenderType.entityCutout + LightTexture.FULL_BRIGHT emissive lamps so
 * Sodium + Iris + Blacklight Warfront Shaderpack stay at 0 GL errors with crisp night strobes!
 */
public final class CivilianVehicleRenderer extends EntityRenderer<CivilianVehicle> {
    private static final ResourceLocation ATLAS =
            ResourceLocation.fromNamespaceAndPath("blacklight", "textures/entity/civilian_vehicles.png");

    // 8x8 tile atlas coordinates (tx, ty) matching textures/entity/civilian_vehicles.png
    private static final int T_TAXI = 5, T_POLICE = 6, T_FIRE = 7;
    private static final int T_AMBULANCE_X = 0, T_AMBULANCE_Y = 1;
    private static final int T_BUS_X = 1, T_BUS_Y = 1;
    private static final int T_GLASS_X = 2, T_GLASS_Y = 1;
    private static final int T_CRACKED_X = 3, T_CRACKED_Y = 1;
    private static final int T_TIRE_X = 4, T_TIRE_Y = 1;
    private static final int T_GRILLE_X = 5, T_GRILLE_Y = 1;
    private static final int T_LADDER_X = 6, T_LADDER_Y = 1;
    private static final int T_CHARRED_X = 7, T_CHARRED_Y = 1;
    private static final int T_HEADLIGHT_X = 0, T_HEADLIGHT_Y = 2;
    private static final int T_TAILLIGHT_X = 1, T_TAILLIGHT_Y = 2;
    private static final int T_SIREN_RED_X = 2, T_SIREN_RED_Y = 2;
    private static final int T_SIREN_BLUE_X = 3, T_SIREN_BLUE_Y = 2;
    private static final int T_SIREN_OFF_X = 4, T_SIREN_OFF_Y = 2;
    private static final int T_HAZARD_X = 5, T_HAZARD_Y = 2;
    private static final int T_TAXI_SIGN_X = 6, T_TAXI_SIGN_Y = 2;
    private static final int T_TRIM_X = 7, T_TRIM_Y = 2;

    public CivilianVehicleRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 1.35F;
    }

    @Override
    public ResourceLocation getTextureLocation(CivilianVehicle entity) {
        return ATLAS;
    }

    @Override
    public void render(CivilianVehicle entity, float yaw, float partial, PoseStack stack,
                       MultiBufferSource buffers, int light) {
        var variant = entity.variant();
        boolean wrecked = entity.isWrecked();
        boolean cracked = wrecked || entity.breachProgress() >= 45;
        int glassTx = cracked ? T_CRACKED_X : T_GLASS_X;
        int glassTy = cracked ? T_CRACKED_Y : T_GLASS_Y;

        int bodyTx, bodyTy;
        if (wrecked) {
            bodyTx = T_CHARRED_X;
            bodyTy = T_CHARRED_Y;
        } else {
            switch (variant) {
                case TAXI -> { bodyTx = T_TAXI; bodyTy = 0; }
                case POLICE -> { bodyTx = T_POLICE; bodyTy = 0; }
                case AMBULANCE -> { bodyTx = T_AMBULANCE_X; bodyTy = T_AMBULANCE_Y; }
                case FIRE_TRUCK -> { bodyTx = T_FIRE; bodyTy = 0; }
                case EVAC_BUS -> { bodyTx = T_BUS_X; bodyTy = T_BUS_Y; }
                default -> { bodyTx = Math.floorMod(entity.paint(), 5); bodyTy = 0; }
            }
        }

        float time = entity.tickCount + partial;
        float breachShake = (!wrecked && (entity.breachProgress() > 0 || entity.hazardState() == CivilianVehicle.HAZARD_BREACHING))
                ? Mth.sin(time * 1.9F) * Math.min(5.5F, 1.8F + entity.breachProgress() * 0.04F) : 0.0F;
        float rollDeg = wrecked ? entity.wreckRoll() : breachShake;
        float halfW = variant.bodyWidth * 0.5F;
        float halfL = variant.bodyLength * 0.5F;

        var mc = net.minecraft.client.Minecraft.getInstance();
        boolean firstPersonRider = mc.player != null && mc.player.getVehicle() == entity
                && mc.getCameraEntity() == mc.player && mc.options.getCameraType().isFirstPerson();

        stack.pushPose();
        try {
            // Entity yaw convention matches standard LivingEntity (-sin(yaw), +cos(yaw) forward)
            stack.mulPose(Axis.YP.rotationDegrees(-yaw));
            if (Math.abs(rollDeg) > 0.05F) {
                stack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
            }
            if (wrecked) {
                stack.translate(0.0, -0.08, 0.0);
            }

            VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(ATLAS));

            // 1. Lower dark frame / bumper skirt
            drawBox(stack, vc, -halfW, 0.24F, -halfL, halfW, 0.44F, halfL, T_TRIM_X, T_TRIM_Y, light);
            // Front chrome/dark grille
            drawBox(stack, vc, -halfW * 0.72F, 0.36F, halfL - 0.02F, halfW * 0.72F, 0.76F, halfL + 0.04F,
                    wrecked ? T_CHARRED_X : T_GRILLE_X, wrecked ? T_CHARRED_Y : T_GRILLE_Y, light);

            // 2. Main Variant Body & Cabin (cull upper cabin/roof in local first-person so driver view is crystal-clear!)
            switch (variant) {
                case AMBULANCE -> {
                    drawBox(stack, vc, -halfW, 0.42F, 0.65F, halfW, 1.05F, halfL, wrecked ? T_CHARRED_X : 4, wrecked ? T_CHARRED_Y : 0, light);
                    if (!firstPersonRider) {
                        drawBox(stack, vc, -halfW * 0.92F, 1.05F, 0.65F, halfW * 0.92F, 1.90F, 1.75F, glassTx, glassTy, light);
                        drawBox(stack, vc, -halfW * 0.94F, 1.90F, 0.62F, halfW * 0.94F, 2.08F, 1.78F, wrecked ? T_CHARRED_X : 4, wrecked ? T_CHARRED_Y : 0, light);
                        drawBox(stack, vc, -halfW, 0.44F, -halfL, halfW, 2.25F, 0.68F, bodyTx, bodyTy, light);
                    } else {
                        drawBox(stack, vc, -halfW, 0.44F, -halfL, halfW, 1.05F, 0.68F, bodyTx, bodyTy, light);
                    }
                }
                case FIRE_TRUCK -> {
                    drawBox(stack, vc, -halfW, 0.44F, -halfL, halfW, 1.38F, halfL, bodyTx, bodyTy, light);
                    drawBox(stack, vc, -halfW, 1.38F, -halfL, halfW, 1.88F, 0.95F, bodyTx, bodyTy, light);
                    if (!firstPersonRider) {
                        drawBox(stack, vc, -halfW * 0.94F, 1.38F, 0.95F, halfW * 0.94F, 2.30F, halfL - 0.12F, glassTx, glassTy, light);
                        drawBox(stack, vc, -halfW * 0.96F, 2.30F, 0.92F, halfW * 0.96F, 2.48F, halfL - 0.08F, bodyTx, bodyTy, light);
                    }
                    drawBox(stack, vc, -0.52F, 1.88F, -halfL + 0.15F, 0.52F, 2.38F, 0.92F,
                            wrecked ? T_CHARRED_X : T_LADDER_X, wrecked ? T_CHARRED_Y : T_LADDER_Y, light);
                }
                case EVAC_BUS -> {
                    drawBox(stack, vc, -halfW, 0.42F, -halfL, halfW, 1.22F, halfL, bodyTx, bodyTy, light);
                    if (!firstPersonRider) {
                        drawBox(stack, vc, -halfW * 0.97F, 1.22F, -halfL + 0.1F, halfW * 0.97F, 2.30F, halfL - 0.06F, glassTx, glassTy, light);
                        drawBox(stack, vc, -halfW, 2.30F, -halfL, halfW, 2.56F, halfL, wrecked ? T_CHARRED_X : 4, wrecked ? T_CHARRED_Y : 0, light);
                        drawBox(stack, vc, -0.68F, 2.56F, -1.6F, 0.68F, 2.74F, -0.2F, T_TRIM_X, T_TRIM_Y, light);
                        drawBox(stack, vc, -0.68F, 2.56F, 0.6F, 0.68F, 2.74F, 1.8F, T_TRIM_X, T_TRIM_Y, light);
                    }
                }
                default -> {
                    drawBox(stack, vc, -halfW, 0.42F, -halfL, halfW, 0.98F, halfL, bodyTx, bodyTy, light);
                    if (!firstPersonRider) {
                        drawBox(stack, vc, -halfW * 0.88F, 0.98F, -1.05F, halfW * 0.88F, 1.60F, 0.88F, glassTx, glassTy, light);
                        int roofTx = variant == CivilianVehicle.Variant.POLICE && !wrecked ? 4 : bodyTx;
                        int roofTy = variant == CivilianVehicle.Variant.POLICE && !wrecked ? 0 : bodyTy;
                        drawBox(stack, vc, -halfW * 0.86F, 1.60F, -0.98F, halfW * 0.86F, 1.72F, 0.78F, roofTx, roofTy, light);
                    }
                }
            }

            // 3. Four Wheels
            float wheelZ = halfL - 0.85F;
            float wheelR = variant == CivilianVehicle.Variant.FIRE_TRUCK || variant == CivilianVehicle.Variant.EVAC_BUS ? 0.42F : 0.34F;
            drawWheel(stack, vc, -halfW - 0.04F, wheelR, wheelZ, wheelR, light);
            drawWheel(stack, vc, halfW - 0.22F, wheelR, wheelZ, wheelR, light);
            drawWheel(stack, vc, -halfW - 0.04F, wheelR, -wheelZ, wheelR, light);
            drawWheel(stack, vc, halfW - 0.22F, wheelR, -wheelZ, wheelR, light);

            // 4. Emissive Lights, Headlights, Taillights, Hazard Flashers & Emergency Lightbars!
            if (!wrecked) {
                int full = LightTexture.FULL_BRIGHT;
                // Warm front headlights
                drawBox(stack, vc, -halfW + 0.12F, 0.56F, halfL - 0.01F, -halfW + 0.48F, 0.78F, halfL + 0.05F,
                        T_HEADLIGHT_X, T_HEADLIGHT_Y, full);
                drawBox(stack, vc, halfW - 0.48F, 0.56F, halfL - 0.01F, halfW - 0.12F, 0.78F, halfL + 0.05F,
                        T_HEADLIGHT_X, T_HEADLIGHT_Y, full);
                // Red rear taillights
                drawBox(stack, vc, -halfW + 0.12F, 0.56F, -halfL - 0.05F, -halfW + 0.48F, 0.78F, -halfL + 0.01F,
                        T_TAILLIGHT_X, T_TAILLIGHT_Y, full);
                drawBox(stack, vc, halfW - 0.48F, 0.56F, -halfL - 0.05F, halfW - 0.12F, 0.78F, -halfL + 0.01F,
                        T_TAILLIGHT_X, T_TAILLIGHT_Y, full);

                // Blinking amber hazard turn signals in PANIC / JAMMED / BREACHING states
                if (entity.hazardState() >= CivilianVehicle.HAZARD_PANIC && ((entity.tickCount / 6) & 1) == 0) {
                    drawBox(stack, vc, -halfW - 0.02F, 0.58F, halfL - 0.18F, -halfW + 0.12F, 0.76F, halfL + 0.04F,
                            T_HAZARD_X, T_HAZARD_Y, full);
                    drawBox(stack, vc, halfW - 0.12F, 0.58F, halfL - 0.18F, halfW + 0.02F, 0.76F, halfL + 0.04F,
                            T_HAZARD_X, T_HAZARD_Y, full);
                }

                // Glowing yellow roof TAXI sign
                if (!firstPersonRider && variant == CivilianVehicle.Variant.TAXI) {
                    drawBox(stack, vc, -0.34F, 1.72F, -0.15F, 0.34F, 1.94F, 0.18F, T_TAXI_SIGN_X, T_TAXI_SIGN_Y, full);
                }

                // High-contrast alternating RED / BLUE emergency strobe lightbars!
                if (!firstPersonRider && variant.emergency) {
                    float barY = variant == CivilianVehicle.Variant.POLICE ? 1.72F
                            : variant == CivilianVehicle.Variant.AMBULANCE ? 2.25F : 2.48F;
                    float barZ = variant == CivilianVehicle.Variant.FIRE_TRUCK ? halfL - 0.85F : 0.15F;
                    boolean phaseA = ((entity.tickCount / 4) & 1) == 0;
                    boolean active = entity.sirenOn() || entity.hazardState() >= CivilianVehicle.HAZARD_PANIC;
                    int leftTx = !active ? T_SIREN_OFF_X : (phaseA ? T_SIREN_RED_X : T_SIREN_OFF_X);
                    int rightTx = !active ? T_SIREN_OFF_X
                            : (!phaseA ? (variant == CivilianVehicle.Variant.POLICE ? T_SIREN_BLUE_X : T_SIREN_RED_X) : T_SIREN_OFF_X);
                    int barLightL = active && phaseA ? full : light;
                    int barLightR = active && !phaseA ? full : light;
                    drawBox(stack, vc, -0.58F, barY, barZ - 0.16F, -0.05F, barY + 0.22F, barZ + 0.16F, leftTx, T_SIREN_RED_Y, barLightL);
                    drawBox(stack, vc, 0.05F, barY, barZ - 0.16F, 0.58F, barY + 0.22F, barZ + 0.16F, rightTx, T_SIREN_RED_Y, barLightR);
                }
            }
        } finally {
            stack.popPose();
        }
        super.render(entity, yaw, partial, stack, buffers, light);
    }

    private static void drawWheel(PoseStack stack, VertexConsumer vc, float x0, float r, float zc, float radius, int light) {
        drawBox(stack, vc, x0, 0.02F, zc - radius, x0 + 0.26F, 0.02F + radius * 2.0F, zc + radius,
                T_TIRE_X, T_TIRE_Y, light);
    }

    private static void drawBox(PoseStack stack, VertexConsumer vc,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                int tx, int ty, int light) {
        float u0 = (tx * 16.0F + 0.5F) / 128.0F;
        float u1 = ((tx + 1) * 16.0F - 0.5F) / 128.0F;
        float v0 = (ty * 16.0F + 0.5F) / 128.0F;
        float v1 = ((ty + 1) * 16.0F - 0.5F) / 128.0F;
        PoseStack.Pose pose = stack.last();
        // Top (+Y)
        quad(pose, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, u0, v0, u1, v1, 0, 1, 0, light);
        // Bottom (-Y)
        quad(pose, vc, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, u0, v0, u1, v1, 0, -1, 0, light);
        // Front (+Z)
        quad(pose, vc, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, u0, v0, u1, v1, 0, 0, 1, light);
        // Back (-Z)
        quad(pose, vc, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, u0, v0, u1, v1, 0, 0, -1, light);
        // Right (+X)
        quad(pose, vc, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, u0, v0, u1, v1, 1, 0, 0, light);
        // Left (-X)
        quad(pose, vc, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, u0, v0, u1, v1, -1, 0, 0, light);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float u0, float v0, float u1, float v1,
                             float nx, float ny, float nz, int light) {
        vc.addVertex(pose, x0, y0, z0).setColor(255, 255, 255, 255).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x1, y1, z1).setColor(255, 255, 255, 255).setUv(u0, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(255, 255, 255, 255).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(255, 255, 255, 255).setUv(u1, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
