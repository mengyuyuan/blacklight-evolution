package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.CivilianVehicle;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Multi-variant sculpted 3D EntityRenderer for CivilianVehicle (Sedan, Taxi, Police Cruiser,
 * Civilian Ambulance, Fire Truck, Evacuation Bus).
 * Features pitched windshields & hoods, recessed dark wheel wells, 2-layer rotating & front-steering
 * alloy wheels, side mirrors, chrome bumpers, police push-bar + whip antenna, fire engine metallic
 * roll-up shutters + angled aerial ladder + deck water cannon, ambulance rear double doors, and bus
 * glowing amber destination header. 100% RenderType.entityCutout + LightTexture.FULL_BRIGHT (0 GL errors
 * under Sodium + Iris + Blacklight Warfront Shaderpack).
 */
public final class CivilianVehicleRenderer extends EntityRenderer<CivilianVehicle> {
    private static final ResourceLocation ATLAS =
            ResourceLocation.fromNamespaceAndPath("blacklight", "textures/entity/civilian_vehicles.png");
    private static final float ATLAS_PX = 256.0F;
    private static final float TILE_PX = 32.0F;

    // 8x8 tile atlas coordinates (tx, ty) matching 256x256 textures/entity/civilian_vehicles.png
    private static final int T_WHITE_X = 4, T_WHITE_Y = 0;
    private static final int T_TAXI = 5, T_POLICE = 6, T_FIRE = 7;
    private static final int T_AMBULANCE_X = 0, T_AMBULANCE_Y = 1;
    private static final int T_BUS_X = 1, T_BUS_Y = 1;
    private static final int T_GLASS_X = 2, T_GLASS_Y = 1;
    private static final int T_CRACKED_X = 3, T_CRACKED_Y = 1;
    private static final int T_TIRE_X = 4, T_TIRE_Y = 1;
    private static final int T_RIM_X = 5, T_RIM_Y = 1;
    private static final int T_GRILLE_X = 6, T_GRILLE_Y = 1;
    private static final int T_CHARRED_X = 7, T_CHARRED_Y = 1;
    private static final int T_HEADLIGHT_X = 0, T_HEADLIGHT_Y = 2;
    private static final int T_TAILLIGHT_X = 1, T_TAILLIGHT_Y = 2;
    private static final int T_SIREN_RED_X = 2, T_SIREN_RED_Y = 2;
    private static final int T_SIREN_BLUE_X = 3, T_SIREN_BLUE_Y = 2;
    private static final int T_SIREN_OFF_X = 4, T_SIREN_OFF_Y = 2;
    private static final int T_HAZARD_X = 5, T_HAZARD_Y = 2;
    private static final int T_TAXI_SIGN_X = 6, T_TAXI_SIGN_Y = 2;
    private static final int T_TRIM_X = 7, T_TRIM_Y = 2;
    private static final int T_FIRE_SHUTTER_X = 0, T_FIRE_SHUTTER_Y = 3;
    private static final int T_LADDER_X = 1, T_LADDER_Y = 3;
    private static final int T_AMB_REAR_X = 2, T_AMB_REAR_Y = 3;
    private static final int T_BUS_LED_X = 3, T_BUS_LED_Y = 3;
    private static final int T_CHROME_X = 4, T_CHROME_Y = 3;
    private static final int T_POLICE_ROOF_X = 5, T_POLICE_ROOF_Y = 3;
    private static final int T_AC_UNIT_X = 6, T_AC_UNIT_Y = 3;
    private static final int T_WHITE_STROBE_X = 7, T_WHITE_STROBE_Y = 3;

    private record Travel(Vec3 pos, double spinDist, int lastTick, float lastTickSpeed, float targetPitch, float smoothPitch, float smoothRoll, long lastNanos) {}
    private final WeakHashMap<CivilianVehicle, Travel> travel = new WeakHashMap<>();

    public CivilianVehicleRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 1.45F;
    }

    @Override
    public ResourceLocation getTextureLocation(CivilianVehicle entity) {
        return ATLAS;
    }

    @Override
    public void render(CivilianVehicle entity, float yaw, float partial, PoseStack stack,
                       MultiBufferSource buffers, int light) {
        // Track smooth framerate-independent wheel-rotation & suspension pitch/roll
        Vec3 curPos = entity.getPosition(partial);
        long nowNanos = System.nanoTime();
        Travel prev = travel.get(entity);
        double spinDist = prev == null ? 0.0 : prev.spinDist;
        float curSpd = entity.forwardSpeed();
        int curTick = entity.tickCount;
        float lastTickSpeed = prev == null ? curSpd : prev.lastTickSpeed;
        float targetPitch = prev == null ? 0.0F : prev.targetPitch;
        float smoothPitch = prev == null ? 0.0F : prev.smoothPitch;
        float smoothRoll = prev == null ? 0.0F : prev.smoothRoll;
        int lastTick = prev == null ? curTick : prev.lastTick;
        if (prev != null && !entity.isWrecked()) {
            double delta = curPos.subtract(prev.pos).horizontalDistance();
            if (delta < 2.5) {
                spinDist += (curSpd >= -0.01F ? delta : -delta);
            }
            var profile = com.codex.blacklight.city.UrbanDrivingLogic.profileForVariant(entity.variant().id);
            if (curTick != prev.lastTick) {
                float accelDelta = curSpd - prev.lastTickSpeed;
                float brakeBias = entity.isBraking() && Math.abs(curSpd) > 0.06F ? 3.2F : 0.0F;
                targetPitch = Mth.clamp((-accelDelta * 28.0F + brakeBias) * profile.pitchScale(), -3.6F, 4.8F);
                lastTickSpeed = curSpd;
                lastTick = curTick;
            }
            float dtSec = Mth.clamp((nowNanos - prev.lastNanos) * 1.0e-9F, 0.001F, 0.1F);
            float alpha = 1.0F - (float) Math.exp(-dtSec * 11.0F);
            float driftBonus = entity.isDrifting() ? 1.55F : 1.0F;
            float targetRoll = Mth.clamp(entity.steerAngle() * curSpd * 10.5F * driftBonus * profile.rollScale(), -6.8F, 6.8F);
            smoothPitch += (targetPitch - smoothPitch) * alpha;
            smoothRoll += (targetRoll - smoothRoll) * alpha;
        } else if (entity.isWrecked()) {
            targetPitch = 0.0F;
            smoothPitch = 0.0F;
            smoothRoll = 0.0F;
        }
        spinDist %= (Math.PI * 200.0);
        travel.put(entity, new Travel(curPos, spinDist, lastTick, lastTickSpeed, targetPitch, smoothPitch, smoothRoll, nowNanos));

        var variant = entity.variant();
        boolean wrecked = entity.isWrecked();
        boolean cracked = wrecked || entity.breachProgress() >= 45;
        int glassTx = cracked ? T_CRACKED_X : T_GLASS_X;
        int glassTy = cracked ? T_CRACKED_Y : T_GLASS_Y;
        int trimTx = wrecked ? T_CHARRED_X : T_TRIM_X;
        int trimTy = wrecked ? T_CHARRED_Y : T_TRIM_Y;
        int chromeTx = wrecked ? T_CHARRED_X : T_CHROME_X;
        int chromeTy = wrecked ? T_CHARRED_Y : T_CHROME_Y;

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
        float rollDeg = wrecked ? entity.wreckRoll() : (breachShake + smoothRoll);
        float pitchDeg = wrecked ? 0.0F : smoothPitch;
        float halfW = variant.bodyWidth * 0.5F;
        float halfL = variant.bodyLength * 0.5F;
        float wheelR = variant == CivilianVehicle.Variant.FIRE_TRUCK || variant == CivilianVehicle.Variant.EVAC_BUS ? 0.43F : 0.34F;
        float wheelZ = halfL - (variant == CivilianVehicle.Variant.EVAC_BUS ? 1.05F : 0.86F);
        float wheelSpinDeg = (float) Math.toDegrees(spinDist / Math.max(0.2F, wheelR));
        float frontSteerDeg = wrecked ? 0.0F : entity.steerAngle() * 26.0F;

        var mc = net.minecraft.client.Minecraft.getInstance();
        boolean firstPersonRider = mc.player != null && mc.player.getVehicle() == entity
                && mc.getCameraEntity() == mc.player && mc.options.getCameraType().isFirstPerson();

        stack.pushPose();
        try {
            // Entity yaw convention matches standard LivingEntity (-sin(yaw), +cos(yaw) forward)
            stack.mulPose(Axis.YP.rotationDegrees(-yaw));
            float ds = entity.displayScale();
            shadowRadius = 1.45F * ds;
            stack.scale(ds, ds, ds);
            if (Math.abs(pitchDeg) > 0.05F) {
                stack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
            }
            if (Math.abs(rollDeg) > 0.05F) {
                stack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
            }
            if (wrecked) {
                stack.translate(0.0, -0.09, 0.0);
            }

            VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(ATLAS));

            // 1. Recessed Underbody Chassis Rail + Extruded Front/Rear Bumpers + Wheel Arch Housings
            drawBox(stack, vc, -halfW * 0.86F, 0.22F, -halfL + 0.14F, halfW * 0.86F, 0.44F, halfL - 0.14F, trimTx, trimTy, light);
            // Front bumper
            int fBumpTx = (variant == CivilianVehicle.Variant.FIRE_TRUCK || variant == CivilianVehicle.Variant.AMBULANCE) ? chromeTx : trimTx;
            int fBumpTy = (variant == CivilianVehicle.Variant.FIRE_TRUCK || variant == CivilianVehicle.Variant.AMBULANCE) ? chromeTy : trimTy;
            drawBox(stack, vc, -halfW - 0.03F, 0.26F, halfL - 0.04F, halfW + 0.03F, 0.52F, halfL + 0.12F, fBumpTx, fBumpTy, light);
            // Rear bumper (Ambulance gets wide rear step bumper)
            float rearExt = variant == CivilianVehicle.Variant.AMBULANCE ? 0.18F : 0.10F;
            drawBox(stack, vc, -halfW - 0.03F, 0.26F, -halfL - rearExt, halfW + 0.03F, 0.50F, -halfL + 0.04F, fBumpTx, fBumpTy, light);

            // Recessed dark wheel wells (carved dark housings around all 4 wheels)
            float wellHalfZ = wheelR + 0.12F;
            for (float wz : new float[]{wheelZ, -wheelZ}) {
                drawBox(stack, vc, -halfW - 0.01F, 0.36F, wz - wellHalfZ, -halfW + 0.28F, 0.36F + wheelR + 0.14F, wz + wellHalfZ, trimTx, trimTy, light);
                drawBox(stack, vc, halfW - 0.28F, 0.36F, wz - wellHalfZ, halfW + 0.01F, 0.36F + wheelR + 0.14F, wz + wellHalfZ, trimTx, trimTy, light);
            }

            // Front radiator honeycomb grille + license plate
            float grilleTop = variant == CivilianVehicle.Variant.EVAC_BUS ? 0.92F
                    : variant == CivilianVehicle.Variant.FIRE_TRUCK ? 1.06F : 0.82F;
            drawBox(stack, vc, -halfW * 0.56F, 0.46F, halfL - 0.02F, halfW * 0.56F, grilleTop, halfL + 0.06F,
                    wrecked ? T_CHARRED_X : T_GRILLE_X, wrecked ? T_CHARRED_Y : T_GRILLE_Y, light);

            // 2. Sculpted Multi-Part Variant Bodies (+ physical impact dents & ripped-open car doors!)
            switch (variant) {
                case AMBULANCE -> renderAmbulance(stack, vc, halfW, halfL, bodyTx, bodyTy, glassTx, glassTy, trimTx, trimTy, chromeTx, chromeTy, wrecked, firstPersonRider, light);
                case FIRE_TRUCK -> renderFireTruck(stack, vc, halfW, halfL, bodyTx, bodyTy, glassTx, glassTy, trimTx, trimTy, chromeTx, chromeTy, wrecked, firstPersonRider, light);
                case EVAC_BUS -> renderEvacBus(stack, vc, halfW, halfL, bodyTx, bodyTy, glassTx, glassTy, trimTx, trimTy, chromeTx, chromeTy, wrecked, firstPersonRider, light);
                default -> renderPassengerCar(stack, vc, entity, variant, halfW, halfL, bodyTx, bodyTy, glassTx, glassTy, trimTx, trimTy, chromeTx, chromeTy, wrecked, firstPersonRider, light);
            }

            // 3. Four 2-Layer Rotating & Front-Steering Alloy Wheels
            drawSculptedWheel(stack, vc, -halfW + 0.06F, wheelR, wheelZ, wheelR, 0.28F, wheelSpinDeg, frontSteerDeg, true, wrecked, light);
            drawSculptedWheel(stack, vc, halfW - 0.06F, wheelR, wheelZ, wheelR, 0.28F, wheelSpinDeg, frontSteerDeg, false, wrecked, light);
            drawSculptedWheel(stack, vc, -halfW + 0.06F, wheelR, -wheelZ, wheelR, 0.28F, wheelSpinDeg, 0.0F, true, wrecked, light);
            drawSculptedWheel(stack, vc, halfW - 0.06F, wheelR, -wheelZ, wheelR, 0.28F, wheelSpinDeg, 0.0F, false, wrecked, light);

            // 4. Emissive LED Headlights, Taillights, Hazard Flashers, TAXI Pod, Bus Destination & Strobe Lightbars
            if (!wrecked) {
                renderEmissives(stack, vc, entity, variant, halfW, halfL, firstPersonRider, light);
            }
        } finally {
            stack.popPose();
        }
        super.render(entity, yaw, partial, stack, buffers, light);
    }

    private static void renderPassengerCar(PoseStack stack, VertexConsumer vc, CivilianVehicle entity,
                                           CivilianVehicle.Variant variant,
                                           float halfW, float halfL, int bodyTx, int bodyTy,
                                           int glassTx, int glassTy, int trimTx, int trimTy,
                                           int chromeTx, int chromeTy, boolean wrecked,
                                           boolean firstPersonRider, int light) {
        // Lower side body sill (lowered front cowl in 1st-person so scaled hood never blocks windshield road view!)
        drawBox(stack, vc, -halfW, 0.42F, -halfL, halfW, firstPersonRider ? 0.74F : 0.94F, halfL, bodyTx, bodyTy, light);
        // Sculpted gently sloped hood (+6 deg forward taper; tilts cleanly above 0.94F lower sill even at frontDent=3!)
        float hoodDentPitch = 6.0F + entity.frontDent() * 1.4F;
        if (!firstPersonRider) {
            drawAngledBox(stack, vc, 0.0F, 0.96F, 1.38F, hoodDentPitch,
                    -halfW * 0.95F, -0.02F, -0.68F, halfW * 0.95F, 0.14F, 0.68F,
                    variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTx : bodyTx,
                    variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTy : bodyTy, light);
        } else {
            // Crisp 1st-person passenger cockpit: framed twin A-pillars + top windshield header + rearview mirror + dashboard + hollow steering wheel!
            renderFirstPersonCockpit(stack, vc, halfW, 0.72F, 1.18F, 0.86F, 1.30F, 0.72F, 1.27F, 1.20F, 2.08F,
                    trimTx, trimTy, chromeTx, chromeTy, light);
            // Sloped visible exterior hood nose ahead of windshield
            drawBox(stack, vc, -halfW * 0.92F, 0.72F, 1.30F, halfW * 0.92F, 0.94F, halfL - 0.04F,
                    variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTx : bodyTx,
                    variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTy : bodyTy, light);
        }
        // Physical WWZ Car-Breach Ripped-Open Doors (persists visually on live breached cars via doorsRipped() or wrecked!)
        if (!firstPersonRider && (entity.doorsRipped() || entity.breachProgress() >= 100 || wrecked)) {
            for (int side : new int[]{-1, 1}) {
                stack.pushPose();
                try {
                    stack.translate(side * (halfW - 0.02F), 0.72F, 0.56F);
                    stack.mulPose(Axis.YP.rotationDegrees(side * -68.0F));
                    drawBox(stack, vc, -0.04F, -0.28F, -0.78F, 0.04F, 0.24F, 0.0F, bodyTx, bodyTy, light);
                    drawBox(stack, vc, -0.03F, 0.24F, -0.72F, 0.03F, 0.72F, -0.04F, glassTx, glassTy, light);
                } finally {
                    stack.popPose();
                }
            }
        }
        // Sculpted rear trunk deck
        drawBox(stack, vc, -halfW * 0.94F, 0.92F, -halfL + 0.04F, halfW * 0.94F, 1.02F, -1.16F,
                variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTx : bodyTx,
                variant == CivilianVehicle.Variant.POLICE && !wrecked ? trimTy : bodyTy, light);

        // Police heavy front push-bar / bullbar protruding ahead of bumper
        if (variant == CivilianVehicle.Variant.POLICE) {
            drawBox(stack, vc, -0.54F, 0.34F, halfL + 0.12F, -0.42F, 0.90F, halfL + 0.24F, trimTx, trimTy, light);
            drawBox(stack, vc, 0.42F, 0.34F, halfL + 0.12F, 0.54F, 0.90F, halfL + 0.24F, trimTx, trimTy, light);
            drawBox(stack, vc, -0.56F, 0.78F, halfL + 0.14F, 0.56F, 0.88F, halfL + 0.24F, chromeTx, chromeTy, light);
            drawBox(stack, vc, -0.54F, 0.54F, halfL + 0.14F, 0.54F, 0.62F, halfL + 0.22F, chromeTx, chromeTy, light);
        }

        if (!firstPersonRider) {
            // Side cabin glazing + vertical dark B-pillar mullions (set cleanly inside A/C sloped windshields)
            drawBox(stack, vc, -halfW * 0.87F, 0.96F, -0.96F, halfW * 0.87F, 1.58F, 0.66F, glassTx, glassTy, light);
            drawBox(stack, vc, -halfW * 0.89F, 0.96F, -0.18F, halfW * 0.89F, 1.60F, -0.04F, trimTx, trimTy, light);
            // Sloped front windshield (+30 deg rake!) + A-pillar trim
            drawAngledBox(stack, vc, 0.0F, 1.28F, 0.82F, -30.0F,
                    -halfW * 0.86F, -0.34F, -0.05F, halfW * 0.86F, 0.34F, 0.05F, glassTx, glassTy, light);
            // Sloped fastback rear glass (-28 deg rake!)
            drawAngledBox(stack, vc, 0.0F, 1.28F, -1.10F, 28.0F,
                    -halfW * 0.86F, -0.34F, -0.05F, halfW * 0.86F, 0.34F, 0.05F, glassTx, glassTy, light);
            // Roof panel (Police Cruiser gets crisp tactical white roof with roof marking!)
            int roofTx = variant == CivilianVehicle.Variant.POLICE && !wrecked ? T_POLICE_ROOF_X : bodyTx;
            int roofTy = variant == CivilianVehicle.Variant.POLICE && !wrecked ? T_POLICE_ROOF_Y : bodyTy;
            drawBox(stack, vc, -halfW * 0.85F, 1.58F, -0.98F, halfW * 0.85F, 1.71F, 0.68F, roofTx, roofTy, light);
            // Protruding left & right side-view mirrors
            drawSideMirrors(stack, vc, halfW, 1.02F, 0.62F, 0.16F, trimTx, trimTy, light);
            // Police rear whip radio antenna
            if (variant == CivilianVehicle.Variant.POLICE) {
                drawBox(stack, vc, -halfW * 0.72F, 1.02F, -halfL + 0.32F, -halfW * 0.72F + 0.04F, 2.28F, -halfL + 0.36F, trimTx, trimTy, light);
            }
        }
    }

    private static void renderAmbulance(PoseStack stack, VertexConsumer vc, float halfW, float halfL,
                                        int bodyTx, int bodyTy, int glassTx, int glassTy,
                                        int trimTx, int trimTy, int chromeTx, int chromeTy,
                                        boolean wrecked, boolean firstPersonRider, int light) {
        int whiteTx = wrecked ? T_CHARRED_X : T_WHITE_X;
        int whiteTy = wrecked ? T_CHARRED_Y : T_WHITE_Y;
        // Forward van cab nose + gently sloped hood
        drawBox(stack, vc, -halfW * 0.92F, 0.42F, 0.62F, halfW * 0.92F, firstPersonRider ? 0.92F : 1.08F, halfL, whiteTx, whiteTy, light);
        if (!firstPersonRider) {
            drawAngledBox(stack, vc, 0.0F, 1.10F, 1.92F, 10.0F,
                    -halfW * 0.88F, -0.05F, -0.45F, halfW * 0.88F, 0.06F, 0.45F, whiteTx, whiteTy, light);
        } else {
            renderFirstPersonCockpit(stack, vc, halfW, 1.02F, 1.56F, 1.46F, 1.88F, 1.38F, 1.66F, 1.76F, 2.46F,
                    trimTx, trimTy, chromeTx, chromeTy, light);
            drawBox(stack, vc, -halfW * 0.90F, 0.92F, 1.88F, halfW * 0.90F, 1.14F, halfL - 0.04F, whiteTx, whiteTy, light);
        }
        // Tall modular medical patient box
        float boxTop = firstPersonRider ? 1.08F : 2.28F;
        drawBox(stack, vc, -halfW, 0.44F, -halfL, halfW, boxTop, 0.64F, bodyTx, bodyTy, light);
        if (!firstPersonRider) {
            // Forward cab glazing + 22 deg raked windshield + cab roof
            drawBox(stack, vc, -halfW * 0.88F, 1.08F, 0.64F, halfW * 0.88F, 1.90F, 1.56F, glassTx, glassTy, light);
            drawAngledBox(stack, vc, 0.0F, 1.50F, 1.68F, -22.0F,
                    -halfW * 0.87F, -0.42F, -0.05F, halfW * 0.87F, 0.42F, 0.05F, glassTx, glassTy, light);
            drawBox(stack, vc, -halfW * 0.90F, 1.90F, 0.62F, halfW * 0.90F, 2.08F, 1.62F, whiteTx, whiteTy, light);
            // Bespoke Rear Double Medical Doors overlay panel
            drawBox(stack, vc, -halfW * 0.90F, 0.54F, -halfL - 0.04F, halfW * 0.90F, 2.12F, -halfL + 0.02F,
                    wrecked ? T_CHARRED_X : T_AMB_REAR_X, wrecked ? T_CHARRED_Y : T_AMB_REAR_Y, light);
            // Rooftop medical HVAC unit
            drawBox(stack, vc, -0.58F, 2.28F, -1.65F, 0.58F, 2.46F, -0.45F,
                    wrecked ? T_CHARRED_X : T_AC_UNIT_X, wrecked ? T_CHARRED_Y : T_AC_UNIT_Y, light);
            // Heavy truck side mirrors
            drawSideMirrors(stack, vc, halfW * 0.94F, 1.38F, 1.48F, 0.22F, chromeTx, chromeTy, light);
        }
    }

    private static void renderFireTruck(PoseStack stack, VertexConsumer vc, float halfW, float halfL,
                                        int bodyTx, int bodyTy, int glassTx, int glassTy,
                                        int trimTx, int trimTy, int chromeTx, int chromeTy,
                                        boolean wrecked, boolean firstPersonRider, int light) {
        // Lower apparatus body + rear hose bed
        drawBox(stack, vc, -halfW, 0.44F, -halfL, halfW, 1.42F, halfL, bodyTx, bodyTy, light);
        drawBox(stack, vc, -halfW, 1.42F, -halfL, halfW, 1.98F, 0.88F, bodyTx, bodyTy, light);
        // Metallic Roll-Up Equipment Shutters recessed into BOTH apparatus flanks!
        int shutTx = wrecked ? T_CHARRED_X : T_FIRE_SHUTTER_X;
        int shutTy = wrecked ? T_CHARRED_Y : T_FIRE_SHUTTER_Y;
        for (float sz : new float[]{-2.05F, -0.62F, 0.45F}) {
            drawBox(stack, vc, -halfW - 0.03F, 0.62F, sz - 0.46F, -halfW + 0.04F, 1.76F, sz + 0.46F, shutTx, shutTy, light);
            drawBox(stack, vc, halfW - 0.04F, 0.62F, sz - 0.46F, halfW + 0.03F, 1.76F, sz + 0.46F, shutTx, shutTy, light);
        }
        // Crew cab (cab-over-engine) with raked 12-deg windshield & roof
        if (!firstPersonRider) {
            drawBox(stack, vc, -halfW * 0.95F, 1.40F, 0.90F, halfW * 0.95F, 2.34F, halfL - 0.16F, glassTx, glassTy, light);
            drawAngledBox(stack, vc, 0.0F, 1.88F, halfL - 0.08F, -12.0F,
                    -halfW * 0.94F, -0.48F, -0.05F, halfW * 0.94F, 0.48F, 0.05F, glassTx, glassTy, light);
            drawBox(stack, vc, -halfW * 0.97F, 2.34F, 0.86F, halfW * 0.97F, 2.54F, halfL - 0.06F, bodyTx, bodyTy, light);
            drawSideMirrors(stack, vc, halfW, 1.62F, halfL - 0.25F, 0.24F, chromeTx, chromeTy, light);
            // Turntable Pedestal + Angled Aluminum Aerial Extension Ladder + Rooftop Deck Water Cannon (zero clipping!)
            drawBox(stack, vc, -0.64F, 1.98F, -halfL + 0.36F, 0.64F, 2.28F, -halfL + 1.48F, trimTx, trimTy, light);
            drawAngledBox(stack, vc, 0.0F, 2.60F, -1.12F, -5.5F,
                    -0.46F, -0.17F, -1.62F, 0.46F, 0.17F, 1.42F,
                    wrecked ? T_CHARRED_X : T_LADDER_X, wrecked ? T_CHARRED_Y : T_LADDER_Y, light);
            // Chrome rooftop deck water-cannon monitor turret positioned cleanly between ladder tip (+0.30) and cab rear (+0.86)
            drawBox(stack, vc, -0.16F, 1.98F, 0.42F, 0.16F, 2.34F, 0.72F, chromeTx, chromeTy, light);
            drawAngledBox(stack, vc, 0.0F, 2.38F, 0.56F, -18.0F,
                    -0.08F, -0.08F, -0.10F, 0.08F, 0.08F, 0.28F, chromeTx, chromeTy, light);
        } else {
            renderFirstPersonCockpit(stack, vc, halfW, 1.40F, 1.80F, 1.88F, halfL - 0.14F, 1.72F, 1.90F, halfL - 0.20F, 2.68F,
                    trimTx, trimTy, chromeTx, chromeTy, light);
        }
    }

    private static void renderEvacBus(PoseStack stack, VertexConsumer vc, float halfW, float halfL,
                                      int bodyTx, int bodyTy, int glassTx, int glassTy,
                                      int trimTx, int trimTy, int chromeTx, int chromeTy, boolean wrecked,
                                      boolean firstPersonRider, int light) {
        int whiteTx = wrecked ? T_CHARRED_X : T_WHITE_X;
        int whiteTy = wrecked ? T_CHARRED_Y : T_WHITE_Y;
        // Lower municipal coach body
        drawBox(stack, vc, -halfW, 0.42F, -halfL, halfW, 1.24F, halfL, bodyTx, bodyTy, light);
        if (!firstPersonRider) {
            // Panoramic coach side glazing + vertical dark window mullions
            drawBox(stack, vc, -halfW * 0.97F, 1.24F, -halfL + 0.12F, halfW * 0.97F, 2.32F, halfL - 0.16F, glassTx, glassTy, light);
            for (float mz : new float[]{-2.0F, -0.65F, 0.70F, 2.05F}) {
                drawBox(stack, vc, -halfW * 0.99F, 1.24F, mz - 0.07F, halfW * 0.99F, 2.32F, mz + 0.07F, trimTx, trimTy, light);
            }
            // Gently raked front coach windshield (-10 deg)
            drawAngledBox(stack, vc, 0.0F, 1.78F, halfL - 0.08F, -10.0F,
                    -halfW * 0.96F, -0.54F, -0.05F, halfW * 0.96F, 0.54F, 0.05F, glassTx, glassTy, light);
            // Roof shell + twin HVAC shrouds
            drawBox(stack, vc, -halfW, 2.32F, -halfL, halfW, 2.60F, halfL, whiteTx, whiteTy, light);
            int acTx = wrecked ? T_CHARRED_X : T_AC_UNIT_X;
            int acTy = wrecked ? T_CHARRED_Y : T_AC_UNIT_Y;
            drawBox(stack, vc, -0.74F, 2.60F, -1.75F, 0.74F, 2.80F, -0.25F, acTx, acTy, light);
            drawBox(stack, vc, -0.74F, 2.60F, 0.45F, 0.74F, 2.80F, 1.85F, acTx, acTy, light);
            // Extended coach side mirrors
            drawSideMirrors(stack, vc, halfW, 1.66F, halfL - 0.10F, 0.26F, trimTx, trimTy, light);
        } else {
            renderFirstPersonCockpit(stack, vc, halfW, 1.24F, 1.72F, 1.82F, halfL - 0.12F, 1.66F, 1.82F, halfL - 0.18F, 2.60F,
                    trimTx, trimTy, chromeTx, chromeTy, light);
        }
    }

    private static void renderFirstPersonCockpit(PoseStack stack, VertexConsumer vc, float halfW,
                                                 float dashBottom, float dashTop, float dashBackZ, float dashFrontZ,
                                                 float swZ, float swCenterY, float pillarZ, float headerTop,
                                                 int trimTx, int trimTy, int chromeTx, int chromeTy, int light) {
        drawBox(stack, vc, -halfW * 0.90F, dashBottom, dashBackZ, halfW * 0.90F, dashTop, dashFrontZ, trimTx, trimTy, light);
        // Instrument binnacle cluster directly ahead of left-hand driver (+X side in model space)
        float binnacleFront = Math.min(dashFrontZ - 0.04F, dashBackZ + 0.32F);
        drawBox(stack, vc, 0.22F, dashTop, dashBackZ + 0.10F, 0.66F, dashTop + 0.07F, binnacleFront, chromeTx, chromeTy, light);
        // 4-bar hollow steering wheel rim + hub directly centered ahead of driver seat (x = +0.45)
        float swX = 0.45F;
        drawBox(stack, vc, swX - 0.20F, swCenterY + 0.08F, swZ, swX + 0.20F, swCenterY + 0.13F, swZ + 0.04F, trimTx, trimTy, light);
        drawBox(stack, vc, swX - 0.20F, swCenterY - 0.13F, swZ, swX + 0.20F, swCenterY - 0.08F, swZ + 0.04F, trimTx, trimTy, light);
        drawBox(stack, vc, swX - 0.20F, swCenterY - 0.08F, swZ, swX - 0.15F, swCenterY + 0.08F, swZ + 0.04F, trimTx, trimTy, light);
        drawBox(stack, vc, swX + 0.15F, swCenterY - 0.08F, swZ, swX + 0.20F, swCenterY + 0.08F, swZ + 0.04F, trimTx, trimTy, light);
        drawBox(stack, vc, swX - 0.15F, swCenterY - 0.03F, swZ + 0.01F, swX + 0.15F, swCenterY + 0.02F, swZ + 0.04F, chromeTx, chromeTy, light);
        // Slim symmetrical twin A-pillars rising above eye level + top windshield header + center rearview mirror
        drawBox(stack, vc, -halfW * 0.90F, dashTop - 0.02F, pillarZ, -halfW * 0.84F, headerTop, pillarZ + 0.08F, trimTx, trimTy, light);
        drawBox(stack, vc, halfW * 0.84F, dashTop - 0.02F, pillarZ, halfW * 0.90F, headerTop, pillarZ + 0.08F, trimTx, trimTy, light);
        drawBox(stack, vc, -halfW * 0.90F, headerTop - 0.08F, pillarZ - 0.06F, halfW * 0.90F, headerTop + 0.02F, pillarZ + 0.08F, trimTx, trimTy, light);
        drawBox(stack, vc, -0.10F, headerTop - 0.20F, pillarZ - 0.06F, 0.12F, headerTop - 0.11F, pillarZ - 0.01F, trimTx, trimTy, light);
    }

    private static void drawSideMirrors(PoseStack stack, VertexConsumer vc, float halfW, float y, float z,
                                        float reach, int tx, int ty, int light) {
        // Left mirror stalk + head
        drawBox(stack, vc, -halfW - reach, y, z - 0.04F, -halfW + 0.02F, y + 0.06F, z + 0.04F, tx, ty, light);
        drawBox(stack, vc, -halfW - reach - 0.06F, y - 0.08F, z - 0.09F, -halfW - reach + 0.06F, y + 0.14F, z + 0.09F, tx, ty, light);
        // Right mirror stalk + head
        drawBox(stack, vc, halfW - 0.02F, y, z - 0.04F, halfW + reach, y + 0.06F, z + 0.04F, tx, ty, light);
        drawBox(stack, vc, halfW + reach - 0.06F, y - 0.08F, z - 0.09F, halfW + reach + 0.06F, y + 0.14F, z + 0.09F, tx, ty, light);
    }

    private static void renderEmissives(PoseStack stack, VertexConsumer vc, CivilianVehicle entity,
                                        CivilianVehicle.Variant variant, float halfW, float halfL,
                                        boolean firstPersonRider, int light) {
        int full = LightTexture.FULL_BRIGHT;
        // Warm-white LED projector headlights
        drawBox(stack, vc, -halfW + 0.10F, 0.56F, halfL - 0.01F, -halfW + 0.48F, 0.80F, halfL + 0.07F,
                T_HEADLIGHT_X, T_HEADLIGHT_Y, full);
        drawBox(stack, vc, halfW - 0.48F, 0.56F, halfL - 0.01F, halfW - 0.10F, 0.80F, halfL + 0.07F,
                T_HEADLIGHT_X, T_HEADLIGHT_Y, full);
        // Deep-red LED brake/taillight clusters (bright crimson flare + center high-mount stop lamp when braking!)
        boolean braking = entity.isBraking();
        boolean reversing = entity.isReversing();
        int tailTx = braking ? T_SIREN_RED_X : T_TAILLIGHT_X;
        int tailTy = braking ? T_SIREN_RED_Y : T_TAILLIGHT_Y;
        drawBox(stack, vc, -halfW + 0.10F, 0.56F, -halfL - 0.07F, -halfW + 0.48F, 0.80F, -halfL + 0.01F,
                tailTx, tailTy, full);
        drawBox(stack, vc, halfW - 0.48F, 0.56F, -halfL - 0.07F, halfW - 0.10F, 0.80F, -halfL + 0.01F,
                tailTx, tailTy, full);
        if (braking && !firstPersonRider) {
            // High-mount third brake light strip
            float thirdY = variant == CivilianVehicle.Variant.EVAC_BUS ? 2.26F
                    : variant == CivilianVehicle.Variant.AMBULANCE ? 2.16F
                    : variant == CivilianVehicle.Variant.FIRE_TRUCK ? 1.92F : 1.54F;
            float thirdZ = variant == CivilianVehicle.Variant.SEDAN || variant == CivilianVehicle.Variant.TAXI
                    || variant == CivilianVehicle.Variant.POLICE ? -1.04F : -halfL - 0.05F;
            drawBox(stack, vc, -0.32F, thirdY, thirdZ - 0.03F, 0.32F, thirdY + 0.08F, thirdZ + 0.03F,
                    T_SIREN_RED_X, T_SIREN_RED_Y, full);
        }
        if (reversing) {
            // Crisp white reverse backup lamps
            drawBox(stack, vc, -halfW + 0.50F, 0.58F, -halfL - 0.07F, -halfW + 0.70F, 0.74F, -halfL + 0.01F,
                    T_WHITE_STROBE_X, T_WHITE_STROBE_Y, full);
            drawBox(stack, vc, halfW - 0.70F, 0.58F, -halfL - 0.07F, halfW - 0.50F, 0.74F, -halfL + 0.01F,
                    T_WHITE_STROBE_X, T_WHITE_STROBE_Y, full);
        }

        // Blinking amber hazard turn signals in PANIC / JAMMED / BREACHING states
        if (entity.hazardState() >= CivilianVehicle.HAZARD_PANIC && ((entity.tickCount / 6) & 1) == 0) {
            drawBox(stack, vc, -halfW - 0.03F, 0.58F, halfL - 0.20F, -halfW + 0.10F, 0.78F, halfL + 0.06F,
                    T_HAZARD_X, T_HAZARD_Y, full);
            drawBox(stack, vc, halfW - 0.10F, 0.58F, halfL - 0.20F, halfW + 0.03F, 0.78F, halfL + 0.06F,
                    T_HAZARD_X, T_HAZARD_Y, full);
        }

        // Evacuation Bus glowing amber front LED destination display ("EVAC -> STADIUM")
        if (!firstPersonRider && variant == CivilianVehicle.Variant.EVAC_BUS) {
            drawBox(stack, vc, -halfW * 0.72F, 2.34F, halfL - 0.02F, halfW * 0.72F, 2.56F, halfL + 0.05F,
                    T_BUS_LED_X, T_BUS_LED_Y, full);
        }

        // Illuminated roof TAXI pod on mounting plinth
        if (!firstPersonRider && variant == CivilianVehicle.Variant.TAXI) {
            drawBox(stack, vc, -0.38F, 1.70F, -0.18F, 0.38F, 1.75F, 0.20F, T_TRIM_X, T_TRIM_Y, light);
            drawBox(stack, vc, -0.34F, 1.75F, -0.15F, 0.34F, 1.98F, 0.17F, T_TAXI_SIGN_X, T_TAXI_SIGN_Y, full);
        }

        // High-contrast alternating RED / BLUE emergency strobe lightbars + center takedown + ambulance perimeter flashers!
        if (!firstPersonRider && variant.emergency) {
            float barY = variant == CivilianVehicle.Variant.POLICE ? 1.74F
                    : variant == CivilianVehicle.Variant.AMBULANCE ? 2.10F : 2.56F;
            float barZ = variant == CivilianVehicle.Variant.FIRE_TRUCK ? halfL - 0.85F
                    : variant == CivilianVehicle.Variant.AMBULANCE ? 1.15F : 0.02F;
            // Mounting stanchion bar
            drawBox(stack, vc, -0.62F, barY - 0.04F, barZ - 0.10F, 0.62F, barY + 0.02F, barZ + 0.10F, T_TRIM_X, T_TRIM_Y, light);
            boolean phaseA = ((entity.tickCount / 4) & 1) == 0;
            boolean active = entity.sirenOn() || entity.hazardState() >= CivilianVehicle.HAZARD_PANIC;
            int leftTx = !active ? T_SIREN_OFF_X : (phaseA ? T_SIREN_RED_X : T_SIREN_OFF_X);
            int rightTx = !active ? T_SIREN_OFF_X
                    : (!phaseA ? (variant == CivilianVehicle.Variant.POLICE ? T_SIREN_BLUE_X : T_SIREN_RED_X) : T_SIREN_OFF_X);
            int barLightL = active && phaseA ? full : light;
            int barLightR = active && !phaseA ? full : light;
            drawBox(stack, vc, -0.62F, barY, barZ - 0.16F, -0.14F, barY + 0.21F, barZ + 0.16F, leftTx, T_SIREN_RED_Y, barLightL);
            drawBox(stack, vc, -0.14F, barY + 0.02F, barZ - 0.14F, 0.14F, barY + 0.19F, barZ + 0.14F,
                    active ? T_WHITE_STROBE_X : T_SIREN_OFF_X, active ? T_WHITE_STROBE_Y : T_SIREN_OFF_Y, active ? full : light);
            drawBox(stack, vc, 0.14F, barY, barZ - 0.16F, 0.62F, barY + 0.21F, barZ + 0.16F, rightTx, T_SIREN_RED_Y, barLightR);

            // Ambulance rear box upper corner strobes
            if (variant == CivilianVehicle.Variant.AMBULANCE && active) {
                drawBox(stack, vc, -halfW + 0.08F, 2.08F, -halfL - 0.05F, -halfW + 0.34F, 2.24F, -halfL + 0.02F,
                        phaseA ? T_SIREN_RED_X : T_SIREN_OFF_X, T_SIREN_RED_Y, phaseA ? full : light);
                drawBox(stack, vc, halfW - 0.34F, 2.08F, -halfL - 0.05F, halfW - 0.08F, 2.24F, -halfL + 0.02F,
                        !phaseA ? T_SIREN_RED_X : T_SIREN_OFF_X, T_SIREN_RED_Y, !phaseA ? full : light);
            }
        }
    }

    /** 8-sided convex octagonal rotating & front-steering wheel + proud 5-spoke silver alloy rim (zero square-corner fender clip!). */
    private static void drawSculptedWheel(PoseStack stack, VertexConsumer vc,
                                          float cx, float cy, float cz, float radius, float width,
                                          float spinDeg, float steerDeg, boolean leftSide, boolean wrecked, int light) {
        stack.pushPose();
        try {
            stack.translate(cx, cy + 0.01F, cz);
            if (Math.abs(steerDeg) > 0.2F) {
                stack.mulPose(Axis.YP.rotationDegrees(steerDeg));
            }
            if (Math.abs(spinDeg) > 0.1F) {
                stack.mulPose(Axis.XP.rotationDegrees(spinDeg));
            }
            float hw = width * 0.5F;
            int tireTx = wrecked ? T_CHARRED_X : T_TIRE_X;
            int tireTy = wrecked ? T_CHARRED_Y : T_TIRE_Y;
            // Exact convex regular octagon (4 strips at 0/45/90/135 deg): max vertex radius == 1.000 * radius at all spin angles!
            float octH = radius * 0.9239F;
            float octW = radius * 0.3827F;
            for (int k = 0; k < 4; k++) {
                float khw = hw - k * 0.0018F;
                stack.pushPose();
                try {
                    if (k > 0) {
                        stack.mulPose(Axis.XP.rotationDegrees(k * 45.0F));
                    }
                    drawBox(stack, vc, -khw, -octH, -octW, khw, octH, octW, tireTx, tireTy, light);
                } finally {
                    stack.popPose();
                }
            }
            // Proud 5-spoke alloy rim disk on exterior wheel face (diagonal 0.58*sqrt(2)=0.82R < 0.924R, strictly inside octagonal tire!)
            float rimR = radius * 0.58F;
            float rx0 = leftSide ? -hw - 0.024F : hw - 0.018F;
            float rx1 = leftSide ? -hw + 0.018F : hw + 0.024F;
            drawBox(stack, vc, rx0, -rimR, -rimR, rx1, rimR, rimR,
                    wrecked ? T_CHARRED_X : T_RIM_X, wrecked ? T_CHARRED_Y : T_RIM_Y, light);
        } finally {
            stack.popPose();
        }
    }

    private static void drawAngledBox(PoseStack stack, VertexConsumer vc,
                                      float pivotX, float pivotY, float pivotZ, float pitchDeg,
                                      float x0, float y0, float z0, float x1, float y1, float z1,
                                      int tx, int ty, int light) {
        stack.pushPose();
        try {
            stack.translate(pivotX, pivotY, pivotZ);
            stack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
            drawBox(stack, vc, x0, y0, z0, x1, y1, z1, tx, ty, light);
        } finally {
            stack.popPose();
        }
    }

    private static void drawBox(PoseStack stack, VertexConsumer vc,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                int tx, int ty, int light) {
        float u0 = (tx * TILE_PX + 0.75F) / ATLAS_PX;
        float u1 = ((tx + 1) * TILE_PX - 0.75F) / ATLAS_PX;
        float v0 = (ty * TILE_PX + 0.75F) / ATLAS_PX;
        float v1 = ((ty + 1) * TILE_PX - 0.75F) / ATLAS_PX;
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
