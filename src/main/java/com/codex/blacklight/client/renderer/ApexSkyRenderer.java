package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.ApexClientState;
import com.codex.blacklight.client.ShaderPackCompat;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * Renders the 5-stage progressive Blacklight living-flesh sky:
 * - Vanilla: per-pixel procedural GLSL apex_sky at AFTER_SKY (sampling hive_flesh & hive_vein behind buildings),
 *   with zenith-anchored storm clouds, Stage 1 elevation-faded Sun/Moon devouring, Stage 2-3 living membrane vault,
 *   and Stage 4-5 dual-depth writhing 3D-lit Blacklight sky-tentacles.
 * - Iris/Oculus shader packs: high-segment zenith-anchored far-sky living flesh canopy & smooth tapered tentacles.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ApexSkyRenderer {
    private static final ResourceLocation TEX_HIVE_FLESH = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/hive_flesh.png");
    private static final ResourceLocation TEX_WEAVE_SINEW = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/weave_sinew.png");
    private static final ResourceLocation TEX_HIVE_MEMBRANE = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/hive_membrane.png");
    private static final ResourceLocation TEX_HIVE_VEIN = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/hive_vein.png");
    private static final ResourceLocation TEX_CITY_VEIN = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/city_vein.png");
    private static final ResourceLocation TEX_HIVE_CARAPACE = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/hive_carapace.png");
    private static final ResourceLocation TEX_HIVE_SAC = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/hive_sac.png");
    private static final ResourceLocation TEX_WEAVE_CORE = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/block/weave_core.png");
    private static final ResourceLocation TEX_CONSUME_FIBER = ConsumeTendrilSegmentMesh.TEXTURE;
    private static final ResourceLocation TEX_CONSUME_SKIN = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/entity/consume_charcoal_skin.png");

    private static final Vec3 ZENITH = new Vec3(0.0, 1.0, 0.0);
    private static final Vec3 ZENITH_RIGHT = new Vec3(1.0, 0.0, 0.0);
    private static final Vec3 ZENITH_UP = new Vec3(0.0, 0.0, 1.0);

    private static final float CUBE_HALF = 10.0F;
    private static final int SKY_LIGHT = LightTexture.pack(10, 15);
    private static final int TENTACLE_COUNT = 16;

    private static ShaderInstance skyShader;
    private static Uniform uApexParams;
    private static Uniform uApexSkyTint;
    private static Uniform uEclipseDir;

    private ApexSkyRenderer() {}

    @EventBusSubscriber(modid = "blacklight", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void registerShaders(RegisterShadersEvent event) {
            skyShader = null;
            uApexParams = null;
            uApexSkyTint = null;
            uEclipseDir = null;
            try {
                event.registerShader(
                        new ShaderInstance(
                                event.getResourceProvider(),
                                ResourceLocation.fromNamespaceAndPath("blacklight", "apex_sky"),
                                DefaultVertexFormat.POSITION),
                        loaded -> {
                            Uniform params = loaded.getUniform("ApexParams");
                            Uniform tint = loaded.getUniform("ApexSkyTint");
                            Uniform dir = loaded.getUniform("EclipseDir");
                            if (params == null || tint == null || dir == null) {
                                BlacklightNeoMod.LOGGER.warn("apex_sky shader missing required uniforms; using far-sky 3D fallback");
                                return;
                            }
                            uApexParams = params;
                            uApexSkyTint = tint;
                            uEclipseDir = dir;
                            skyShader = loaded;
                        });
            } catch (IOException | RuntimeException e) {
                skyShader = null;
                BlacklightNeoMod.LOGGER.warn("apex_sky core shader unavailable; using far-sky 3D fallback", e);
            }
        }
    }

    public static boolean shaderReady() {
        return skyShader != null;
    }

    public static float[] computeHorizonTint(float stage) {
        float t = Mth.clamp((stage - 0.25F) / 4.75F, 0.0F, 1.0F);
        float r = Mth.lerp(t, 0.38F, 0.24F);
        float g = Mth.lerp(t, 0.15F, 0.045F);
        float b = Mth.lerp(t, 0.14F, 0.050F);
        return new float[] { r, g, b, t };
    }

    public static Vec3 tintColor(Vec3 base, float stage, boolean cloud) {
        if (stage <= 0.01F || base == null) return base;
        float[] target = computeHorizonTint(stage);
        float t = target[3];
        float desat = Mth.clamp(stage / 2.2F, 0.0F, 1.0F) * 0.85F;
        double lum = base.x * 0.299 + base.y * 0.587 + base.z * 0.114;
        double br = Mth.lerp(desat, base.x, lum);
        double bg = Mth.lerp(desat, base.y, lum * 0.78);
        double bb = Mth.lerp(desat, base.z, lum * 0.56);

        float blend = cloud
                ? Mth.clamp(0.32F + 0.64F * t, 0.0F, 0.95F)
                : Mth.clamp(0.28F + 0.66F * t, 0.0F, 0.92F);
        double tr = cloud ? target[0] * 0.68 : target[0];
        double tg = cloud ? target[1] * 0.58 : target[1];
        double tb = cloud ? target[2] * 0.64 : target[2];
        // Realistic partial solar-eclipse darkening across Stage 1 -> 5
        double eclipseDim = Mth.lerp(Mth.clamp(stage / 3.5F, 0.0F, 1.0F), 0.82, 0.64);
        return new Vec3(
                Mth.clamp(Mth.lerp(blend, br, tr) * eclipseDim, 0.0, 1.0),
                Mth.clamp(Mth.lerp(blend, bg, tg) * eclipseDim, 0.0, 1.0),
                Mth.clamp(Mth.lerp(blend, bb, tb) * eclipseDim, 0.0, 1.0));
    }

    public static Vec3 tintSkyColor(Vec3 base, float partialTick) {
        if (!skyApplicable()) return base;
        float stage = ApexClientState.displayStage(partialTick);
        if (stage <= 0.01F) return base;
        return tintColor(base, stage, false);
    }

    public static Vec3 tintCloudColor(Vec3 base, float partialTick) {
        if (!skyApplicable()) return base;
        float stage = ApexClientState.displayStage(partialTick);
        if (stage <= 0.01F) return base;
        return tintColor(base, stage, true);
    }

    /** Hide blocky vanilla clouds immediately once infection visuals engage (Stage 1+). */
    public static boolean suppressVanillaClouds() {
        return !ShaderPackCompat.active()
                && shaderReady()
                && skyApplicable()
                && ApexClientState.displayStage(1.0F) >= 0.15F;
    }

    private static boolean skyApplicable() {
        if (!com.codex.blacklight.config.PassiveHudConfig.skyEffectsEnabled()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        return mc.level.effects().skyType() == DimensionSpecialEffects.SkyType.NORMAL;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (!skyApplicable()) return;
        float partial = (float) event.getPartialTick();
        float stage = ApexClientState.displayStage(partial);
        if (stage <= 0.01F) return;
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;

        float[] tint = computeHorizonTint(stage);
        float t = tint[3];
        float pulse = 0.5F + 0.5F * Mth.sin((Minecraft.getInstance().level.getGameTime() + partial) * 0.06F);
        float blend = Mth.clamp(0.14F + 0.62F * t + 0.04F * pulse * t, 0.0F, 0.80F);
        float dim = Mth.lerp(Mth.clamp(stage / 2.8F, 0.0F, 1.0F), 0.78F, 0.62F);

        event.setRed(Mth.lerp(blend, event.getRed() * dim, tint[0]));
        event.setGreen(Mth.lerp(blend, event.getGreen() * dim, tint[1]));
        event.setBlue(Mth.lerp(blend, event.getBlue() * dim, tint[2]));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!skyApplicable()) return;
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN && event.getMode() != FogRenderer.FogMode.FOG_SKY) return;
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;

        float partial = (float) event.getPartialTick();
        float stage = ApexClientState.displayStage(partial);
        if (stage <= 1.05F) return;

        float density = Mth.clamp((stage - 1.0F) / 4.0F, 0.0F, 1.0F);
        float farScale = Mth.lerp(density, 0.96F, 0.78F);
        float nearScale = Mth.lerp(density, 0.94F, 0.60F);
        float origFar = event.getFarPlaneDistance();
        if (!Float.isFinite(origFar) || origFar <= 24.0F) return;
        event.setNearPlaneDistance(event.getNearPlaneDistance() * nearScale);
        event.setFarPlaneDistance(Math.min(origFar, Math.max(96.0F, origFar * farScale)));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || !skyApplicable()) return;
        float stage = ApexClientState.displayStage(1.0F);
        if (stage < 1.35F || (mc.player.tickCount & 1) != 0) return;

        int count = 3 + Math.round((stage - 1.0F) * 2.5F);
        var rand = mc.level.random;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int i = 0; i < count; i++) {
            double px = mc.player.getX() + (rand.nextDouble() - 0.5) * 30.0;
            double py = mc.player.getY() + 3.0 + rand.nextDouble() * 15.0;
            double pz = mc.player.getZ() + (rand.nextDouble() - 0.5) * 30.0;
            probe.set(Mth.floor(px), Mth.floor(py), Mth.floor(pz));
            if (mc.level.canSeeSky(probe) || mc.level.getBrightness(LightLayer.SKY, probe) >= 6) {
                var particle = ParticleTypes.CRIMSON_SPORE;
                if (stage >= 3.5F && (i % 5) == 0) {
                    particle = ParticleTypes.WHITE_ASH;
                } else if (stage >= 3.0F && (i & 1) == 0) {
                    particle = ParticleTypes.ASH;
                } else if (stage >= 4.0F && (i % 7) == 0) {
                    particle = ParticleTypes.SMALL_FLAME;
                }
                mc.level.addParticle(particle, px, py, pz,
                        (rand.nextDouble() - 0.5) * 0.025,
                        -0.022 - rand.nextDouble() * 0.032,
                        (rand.nextDouble() - 0.5) * 0.025);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (ShaderPackCompat.shadowPass() || !skyApplicable()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float stage = ApexClientState.displayStage(partial);
        float burst = ApexClientState.burstProgress(partial);
        if (stage <= 0.01F && burst <= 0.0F) return;

        float time = (mc.level.getGameTime() + partial) * 0.05F;
        float timeOfDay = mc.level.getTimeOfDay(partial);

        // 1. Vanilla path: per-pixel GLSL skybox strictly at AFTER_SKY (never overlaps buildings, crisp 3D shading!)
        if (!ShaderPackCompat.active() && shaderReady()) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
                float dayFactor = Mth.clamp(Mth.cos(timeOfDay * Mth.TWO_PI) * 2.0F + 0.5F, 0.0F, 1.0F);
                float celestialVis = ApexSkyGeometry.celestialVisibility(timeOfDay);
                Vec3 pole = ApexSkyGeometry.dominantCelestial(timeOfDay);
                renderProceduralBackdrop(new Matrix4f(event.getModelViewMatrix()), stage, burst, time, dayFactor, celestialVis, pole);
            }
            return;
        }

        // 2. Shader-pack path (or shader fallback): zenith-anchored smooth far-sky 3D flesh canopy
        if (event.getStage() == ShaderPackCompat.effectStage() && stage > 0.04F) {
            float skyR = ApexSkyGeometry.computeSkyRadius(mc.options.getEffectiveRenderDistance());
            float celestialVis = ApexSkyGeometry.celestialVisibility(timeOfDay);
            Vec3 celestial = ApexSkyGeometry.dominantCelestial(timeOfDay);
            renderShaderPackFleshSky(event.getPoseStack(), skyR, celestial, celestialVis, stage, burst, time);
            return;
        }

        if (ShaderPackCompat.active() && event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL
                && burst > 0.0F && burst < 0.80F) {
            ShaderPackCompat.afterLevel(() -> renderBurstFlash(burst, time));
        }
    }

    /** Shader-pack path: authentic Player-Consume scrolling charcoal lacework + silky continuous S-curve ribbons. */
    private static void renderShaderPackFleshSky(PoseStack stack, float skyR, Vec3 celestial,
                                                 float celestialVis, float stage, float burst, float time) {
        MultiBufferSource.BufferSource buffers = ShaderPackCompat.buffers();
        List<ApexSkyGeometry.CoilStrand> celestialCore = celestialVis > 0.05F
                ? ApexSkyGeometry.buildCelestialWrapStrands(celestial, skyR * 0.985F, stage, celestialVis, time, 1.0F)
                : List.of();
        List<ApexSkyGeometry.CoilStrand> skylineCore = stage >= 2.85F
                ? ApexSkyGeometry.buildSkylineTentacleStrands(skyR, stage, time, 1.0F)
                : List.of();

        stack.pushPose();
        try {
            // 1. ConsumeBodySurface-style scrolling 3D charcoal lacework shell on the Sun/Moon (40% solid, 56% cutout god-rays!)
            if (celestialVis > 0.05F) {
                RenderType skinType = RenderType.entityCutoutNoCull(TEX_CONSUME_SKIN);
                VertexConsumer skinOut = buffers.getBuffer(skinType);
                emitCelestialConsumeShell(skinOut, stack.last(), skyR * 0.990F, celestial, stage, celestialVis, time);
                buffers.endBatch(skinType);
            }

            // 2. Silky continuous (jointed=false) ConsumeResidueKnot & ConsumeExteriorWrap charcoal ribbons at pure 0xffffffff
            RenderType fiberType = RenderType.entityCutoutNoCull(TEX_CONSUME_FIBER);
            VertexConsumer fiberOut = buffers.getBuffer(fiberType);
            if (!celestialCore.isEmpty()) {
                drawCoilStrands(stack, fiberOut, celestialCore, 1.0, false, SKY_LIGHT, 0xffffffff);
            }
            if (!skylineCore.isEmpty()) {
                drawCoilStrands(stack, fiberOut, skylineCore, 1.0, false, SKY_LIGHT, argb(1.0F, 0.92F, 0.92F, 0.95F));
            }
            buffers.endBatch(fiberType);

            // 3. Stage 4-5 chitinous crown horns anchored at zenith
            if (stage >= 3.95F) {
                RenderType carapaceType = RenderType.entityCutoutNoCull(TEX_HIVE_CARAPACE);
                VertexConsumer carapaceOut = buffers.getBuffer(carapaceType);
                emitHiveCrownPlates(carapaceOut, stack.last(), skyR, stage, time, argb(1.0F, 0.14F, 0.12F, 0.15F));
                buffers.endBatch(carapaceType);
            }

            // 4. Sleek light-eating Blacklight dark aura ("发着黑色的光") + dark limb halo + zenith dark charcoal ribs
            RenderType auraType = RenderType.entityTranslucent(TEX_CONSUME_FIBER);
            VertexConsumer auraOut = buffers.getBuffer(auraType);
            if (!celestialCore.isEmpty()) {
                drawCoilStrands(stack, auraOut, celestialCore, 1.28, true, SKY_LIGHT,
                        argb(0.46F * celestialVis, 0.012F, 0.010F, 0.022F));
                emitCelestialBlacklightHalo(auraOut, stack.last(), skyR * 0.992F, celestial, stage, celestialVis, time);
            }
            if (stage >= 1.50F) {
                emitZenithRibs(auraOut, stack.last(), skyR, stage, time, argb(0.72F, 0.08F, 0.08F, 0.11F));
            }
            if (!skylineCore.isEmpty()) {
                drawCoilStrands(stack, auraOut, skylineCore, 1.26, true, SKY_LIGHT, argb(0.45F, 0.012F, 0.010F, 0.020F));
            }
            buffers.endBatch(auraType);

            // 5. Stage 2.2+ restrained zenith scrolling charcoal lacework canopy (matching ConsumeBodySurface)
            if (stage >= 2.20F) {
                RenderType membraneType = RenderType.entityTranslucent(TEX_CONSUME_SKIN);
                VertexConsumer membraneOut = buffers.getBuffer(membraneType);
                emitLivingMembraneDome(membraneOut, stack.last(), skyR * 0.99F, stage, burst, time);
                buffers.endBatch(membraneType);
            }

            // 6. Subtle deep-sky blood-ember zenith arteries at Stage 3.5+ only (leaves celestial charcoal pure & crisp)
            if (stage >= 3.50F) {
                RenderType veinType = RenderType.entityTranslucentEmissive(TEX_HIVE_VEIN);
                VertexConsumer veinOut = buffers.getBuffer(veinType);
                emitDomeArteries(veinOut, stack.last(), skyR * 0.98F, stage, burst, time);
                buffers.endBatch(veinType);
            }

            if (stage >= 4.50F) {
                RenderType coreType = RenderType.entityTranslucentEmissive(TEX_WEAVE_CORE);
                VertexConsumer coreOut = buffers.getBuffer(coreType);
                emitZenithCore(coreOut, stack.last(), skyR * 0.95F, stage, burst, time);
                buffers.endBatch(coreType);
            }
        } finally {
            stack.popPose();
        }
    }

    private static void drawCoilStrands(PoseStack stack, VertexConsumer out, List<ApexSkyGeometry.CoilStrand> strands,
                                        double widthMul, boolean primaryOnly, int light, int color) {
        for (ApexSkyGeometry.CoilStrand s : strands) {
            if (primaryOnly && !s.primary()) continue;
            double[] widths = Math.abs(widthMul - 1.0) < 1.0e-4 ? s.widths() : scaleWidths(s.widths(), widthMul);
            ConsumeTendrilSegmentMesh.draw(stack, out, light, s.points(), widths, s.initialSide(), color, false);
        }
    }

    /** Scrolling ConsumeBodySurface-style charcoal lacework sphere framing & devouring the Sun/Moon. */
    private static void emitCelestialConsumeShell(VertexConsumer out, PoseStack.Pose pose, float skyR, Vec3 cDir,
                                                  float stage, float celestialVis, float time) {
        float s1 = Mth.clamp(stage / 1.15F, 0.0F, 1.0F) * Mth.clamp(celestialVis, 0.0F, 1.0F);
        if (s1 <= 0.04F) return;

        Vec3[] basis = ApexSkyGeometry.basisAround(cDir);
        Vec3 cRight = basis[0];
        Vec3 cUp = basis[1];
        Vec3 eqV = cDir.scale(-1.0);
        Vec3 sphereCenter = cDir.scale(skyR);

        float orbR = skyR * ApexSkyGeometry.CELESTIAL_ORB_ANGULAR_RADIUS * 1.005F;
        float innerPhi = Mth.lerp(Mth.clamp((stage - 0.35F) / 3.4F, 0.0F, 1.0F), 0.72F, 0.02F);
        float outerPhi = 1.52F;
        int rings = 10;
        int segs = 24;
        float du = 0.006F * time;
        float dv = 0.22F * time;

        for (int r = 0; r < rings; r++) {
            float f0 = r / (float) rings;
            float f1 = (r + 1) / (float) rings;
            float phi0 = Mth.lerp(f0, innerPhi, outerPhi);
            float phi1 = Mth.lerp(f1, innerPhi, outerPhi);
            float v0 = f0 * 1.8F + dv;
            float v1 = f1 * 1.8F + dv;

            for (int s = 0; s < segs; s++) {
                double th0 = (s / (double) segs) * Mth.TWO_PI;
                double th1 = ((s + 1) / (double) segs) * Mth.TWO_PI;
                float u0 = (s / (float) segs) * 3.0F + du;
                float u1 = ((s + 1) / (float) segs) * 3.0F + du;

                Vec3 rad0 = cRight.scale(Math.cos(th0)).add(cUp.scale(Math.sin(th0)));
                Vec3 rad1 = cRight.scale(Math.cos(th1)).add(cUp.scale(Math.sin(th1)));

                Vec3 n00 = eqV.scale(Math.cos(phi0)).add(rad0.scale(Math.sin(phi0))).normalize();
                Vec3 n01 = eqV.scale(Math.cos(phi0)).add(rad1.scale(Math.sin(phi0))).normalize();
                Vec3 n11 = eqV.scale(Math.cos(phi1)).add(rad1.scale(Math.sin(phi1))).normalize();
                Vec3 n10 = eqV.scale(Math.cos(phi1)).add(rad0.scale(Math.sin(phi1))).normalize();

                float l00 = 1.0F + 0.022F * Mth.sin((float) (time * 2.4F - phi0 * 5.0F + th0 * 3.0));
                float l01 = 1.0F + 0.022F * Mth.sin((float) (time * 2.4F - phi0 * 5.0F + th1 * 3.0));
                float l11 = 1.0F + 0.022F * Mth.sin((float) (time * 2.4F - phi1 * 5.0F + th1 * 3.0));
                float l10 = 1.0F + 0.022F * Mth.sin((float) (time * 2.4F - phi1 * 5.0F + th0 * 3.0));

                Vec3 p00 = sphereCenter.add(n00.scale(orbR * l00));
                Vec3 p01 = sphereCenter.add(n01.scale(orbR * l01));
                Vec3 p11 = sphereCenter.add(n11.scale(orbR * l11));
                Vec3 p10 = sphereCenter.add(n10.scale(orbR * l10));

                addV(out, pose, p00, 0xffffffff, u0, v0, n00, SKY_LIGHT);
                addV(out, pose, p01, 0xffffffff, u1, v0, n01, SKY_LIGHT);
                addV(out, pose, p11, 0xffffffff, u1, v1, n11, SKY_LIGHT);
                addV(out, pose, p10, 0xffffffff, u0, v1, n10, SKY_LIGHT);
            }
        }
    }

    private static double[] scaleWidths(double[] src, double mul) {
        double[] out = new double[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = src[i] * mul;
        }
        return out;
    }

    /** Soft dark-energy eclipse ring around the Sun/Moon rim so coiled tentacles visually emit black light. */
    private static void emitCelestialBlacklightHalo(VertexConsumer out, PoseStack.Pose pose, float skyR, Vec3 cDir,
                                                    float stage, float celestialVis, float time) {
        float s1 = Mth.clamp(stage / 1.15F, 0.0F, 1.0F) * celestialVis;
        if (s1 <= 0.04F) return;
        Vec3[] basis = ApexSkyGeometry.basisAround(cDir);
        Vec3 cRight = basis[0];
        Vec3 cUp = basis[1];
        Vec3 sphereCenter = cDir.scale(skyR);
        float orbR = skyR * ApexSkyGeometry.CELESTIAL_ORB_ANGULAR_RADIUS;
        int segs = 28;
        int innerCol = argb(0.58F * s1, 0.010F, 0.002F, 0.016F);
        int outerCol = argb(0.0F, 0.010F, 0.002F, 0.016F);
        Vec3 normal = cDir.scale(-1.0);

        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Mth.TWO_PI;
            double a1 = ((i + 1) / (double) segs) * Mth.TWO_PI;
            float beat0 = 1.0F + 0.08F * Mth.sin((float) (a0 * 5.0 - time * 1.4));
            float beat1 = 1.0F + 0.08F * Mth.sin((float) (a1 * 5.0 - time * 1.4));
            double rIn = orbR * 0.92;
            double rOut0 = orbR * (1.36 + 0.14 * s1) * beat0;
            double rOut1 = orbR * (1.36 + 0.14 * s1) * beat1;

            Vec3 d0 = cRight.scale(Math.cos(a0)).add(cUp.scale(Math.sin(a0)));
            Vec3 d1 = cRight.scale(Math.cos(a1)).add(cUp.scale(Math.sin(a1)));
            Vec3 pIn0 = sphereCenter.add(d0.scale(rIn));
            Vec3 pOut0 = sphereCenter.add(d0.scale(rOut0));
            Vec3 pOut1 = sphereCenter.add(d1.scale(rOut1));
            Vec3 pIn1 = sphereCenter.add(d1.scale(rIn));

            addV(out, pose, pIn0, innerCol, (float) i / segs, 0.0F, normal, SKY_LIGHT);
            addV(out, pose, pOut0, outerCol, (float) i / segs, 1.0F, normal, SKY_LIGHT);
            addV(out, pose, pOut1, outerCol, (float) (i + 1) / segs, 1.0F, normal, SKY_LIGHT);
            addV(out, pose, pIn1, innerCol, (float) (i + 1) / segs, 0.0F, normal, SKY_LIGHT);
        }
    }

    private static void emitZenithRibs(VertexConsumer out, PoseStack.Pose pose, float skyR,
                                       float stage, float time, int color) {
        float ribT = Mth.clamp((stage - 1.15F) / 1.6F, 0.0F, 1.0F);
        int ribs = 10;
        int segs = 12;
        float endPhi = Mth.lerp(ribT, 0.55F, 1.34F);
        float scale = skyR / 145.0F;
        for (int r = 0; r < ribs; r++) {
            float baseTh = (r / (float) ribs) * Mth.TWO_PI;
            Vec3[] spine = new Vec3[segs];
            for (int s = 0; s < segs; s++) {
                float p = s / (float) (segs - 1);
                float phi = Mth.lerp(p, 0.08F, endPhi);
                float th = baseTh + Mth.sin(p * 4.2F + r * 1.7F + time * 0.18F) * 0.12F;
                spine[s] = ApexSkyGeometry.pointOnDome(skyR * 0.99F, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi, th);
            }
            emitTube(out, pose, ApexSkyGeometry.buildTentacleRings(spine, 2.2F * ribT * scale, 0.35F * scale, -time * 0.12F, true),
                    SKY_LIGHT, color);
        }
    }

    private static void emitHiveCrownPlates(VertexConsumer out, PoseStack.Pose pose, float skyR,
                                            float stage, float time, int color) {
        float t = Mth.clamp(stage - 3.95F, 0.0F, 1.0F);
        if (t <= 0.01F) return;
        int horns = 10;
        for (int h = 0; h < horns; h++) {
            float th = (h / (float) horns) * Mth.TWO_PI - time * 0.05F;
            Vec3 baseL = ApexSkyGeometry.pointOnDome(skyR * 0.96F, ZENITH, ZENITH_RIGHT, ZENITH_UP, 0.22F, th - 0.10F);
            Vec3 baseR = ApexSkyGeometry.pointOnDome(skyR * 0.96F, ZENITH, ZENITH_RIGHT, ZENITH_UP, 0.22F, th + 0.10F);
            Vec3 tip = ApexSkyGeometry.pointOnDome(skyR * 0.88F, ZENITH, ZENITH_RIGHT, ZENITH_UP, 0.38F + 0.10F * t, th + 0.06F);
            Vec3 rootOuter = ApexSkyGeometry.pointOnDome(skyR * 0.99F, ZENITH, ZENITH_RIGHT, ZENITH_UP, 0.18F, th);
            emitQuad(out, pose, baseL, rootOuter, baseR, tip, 0.0F, 0.0F, 1.0F, 1.0F,
                    0.0F, -1.0F, 0.0F, SKY_LIGHT, color);
        }
    }

    private static void emitLivingMembraneDome(VertexConsumer out, PoseStack.Pose pose, float radius,
                                               float stage, float burst, float time) {
        float cov = Mth.clamp((stage - 1.85F) / 2.6F, 0.0F, 1.0F);
        if (cov <= 0.01F) return;
        int rings = 10;
        int segs = 24;
        float maxPhi = Mth.lerp(cov, 0.55F, 1.42F);

        for (int r = 0; r < rings; r++) {
            float f0 = r / (float) rings;
            float f1 = (r + 1) / (float) rings;
            float phi0 = f0 * maxPhi;
            float phi1 = f1 * maxPhi;

            float breath0 = 1.0F - 0.02F * (0.5F + 0.5F * Mth.sin(time * 1.4F - phi0 * 3.0F));
            float breath1 = 1.0F - 0.02F * (0.5F + 0.5F * Mth.sin(time * 1.4F - phi1 * 3.0F));
            float fade = (1.0F - f0 * 0.88F) * (0.24F + 0.38F * cov);
            if (burst > 0.0F && Math.abs(f0 - burst) < 0.22F) {
                fade = Math.min(0.80F, fade + 0.20F);
            }
            int col0 = argb(fade, 0.34F, 0.32F, 0.38F);
            int col1 = argb(fade * 0.82F, 0.24F, 0.22F, 0.28F);

            for (int s = 0; s < segs; s++) {
                float th0 = (s / (float) segs) * Mth.TWO_PI;
                float th1 = ((s + 1) / (float) segs) * Mth.TWO_PI;
                Vec3 p00 = ApexSkyGeometry.pointOnDome(radius * breath0, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi0, th0);
                Vec3 p01 = ApexSkyGeometry.pointOnDome(radius * breath0, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi0, th1);
                Vec3 p11 = ApexSkyGeometry.pointOnDome(radius * breath1, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi1, th1);
                Vec3 p10 = ApexSkyGeometry.pointOnDome(radius * breath1, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi1, th0);
                Vec3 n = p00.add(p11).scale(-0.5).normalize();

                float dvDome = time * 0.12F;
                addV(out, pose, p00, col0, s / 4.0F, r / 2.0F + dvDome, n, SKY_LIGHT);
                addV(out, pose, p01, col0, (s + 1) / 4.0F, r / 2.0F + dvDome, n, SKY_LIGHT);
                addV(out, pose, p11, col1, (s + 1) / 4.0F, (r + 1) / 2.0F + dvDome, n, SKY_LIGHT);
                addV(out, pose, p10, col1, s / 4.0F, (r + 1) / 2.0F + dvDome, n, SKY_LIGHT);
            }
        }
    }

    private static void emitDomeArteries(VertexConsumer out, PoseStack.Pose pose, float skyR,
                                         float stage, float burst, float time) {
        float reach = Mth.clamp((stage - 1.60F) / 2.5F, 0.0F, 1.0F);
        int arteries = 10;
        int segs = 10;
        float maxPhi = Mth.lerp(reach, 0.50F, 1.32F);
        float scale = skyR / 145.0F;

        for (int a = 0; a < arteries; a++) {
            float baseTh = (a / (float) arteries) * Mth.TWO_PI + 0.16F;
            float pulse = 0.55F + 0.45F * Mth.sin(time * 2.6F - a * 0.5F);
            int col = argb(Math.min(0.65F, 0.22F + 0.38F * reach + (burst > 0 ? 0.12F : 0.0F)),
                    0.62F, 0.08F + 0.14F * pulse, 0.09F);
            Vec3[] spine = new Vec3[segs];
            for (int s = 0; s < segs; s++) {
                float p = s / (float) (segs - 1);
                float phi = Mth.lerp(p, 0.12F, maxPhi);
                float th = baseTh + Mth.sin(p * 5.0F + a * 1.5F + time * 0.25F) * 0.14F;
                spine[s] = ApexSkyGeometry.pointOnDome(skyR, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi, th);
            }
            emitTube(out, pose, ApexSkyGeometry.buildTentacleRings(spine, 1.1F * scale, 0.22F * scale, -time * 0.7F, true),
                    LightTexture.FULL_BRIGHT, col);
        }
    }

    private static void emitZenithBioSacs(VertexConsumer out, PoseStack.Pose pose, float skyR,
                                          float stage, float time) {
        float t = Mth.clamp((stage - 1.55F) / 2.2F, 0.0F, 1.0F);
        int count = 10;
        float scale = skyR / 145.0F;
        for (int i = 0; i < count; i++) {
            float th = (i / (float) count) * Mth.TWO_PI + (i % 2) * 0.18F;
            float phi = Mth.lerp((i % 3) / 2.0F, 0.26F, 0.78F) * (0.65F + 0.35F * t);
            Vec3 c = ApexSkyGeometry.pointOnDome(skyR, ZENITH, ZENITH_RIGHT, ZENITH_UP, phi, th);
            float beat = 1.0F + 0.28F * Mth.sin(time * 2.5F + i * 1.1F);
            float half = (3.6F + 2.2F * t) * beat * scale;
            int col = argb(0.78F + 0.20F * t, 1.0F, 0.44F, 0.36F);
            Vec3 r = ZENITH_RIGHT.scale(half);
            Vec3 u = ZENITH_UP.scale(half);
            emitQuad(out, pose, c.subtract(r).subtract(u), c.subtract(r).add(u), c.add(r).add(u), c.add(r).subtract(u),
                    0.0F, 0.0F, 1.0F, 1.0F, 0.0F, -1.0F, 0.0F, LightTexture.FULL_BRIGHT, col);
        }
    }

    private static void emitZenithCore(VertexConsumer out, PoseStack.Pose pose, float skyR,
                                       float stage, float burst, float time) {
        float t = Mth.clamp((stage - 4.0F), 0.0F, 1.0F);
        if (t <= 0.01F) return;
        Vec3 c = ZENITH.scale(skyR);
        float beat = 1.0F + 0.14F * Mth.sin(time * 3.0F) + (burst > 0 ? 0.16F * (1.0F - burst) : 0.0F);
        float half = (10.0F + 7.0F * t) * beat * (skyR / 145.0F);
        int col = argb(0.82F * t + 0.10F, 1.0F, 0.42F, 0.34F);
        Vec3 r = ZENITH_RIGHT.scale(half);
        Vec3 u = ZENITH_UP.scale(half);
        emitQuad(out, pose, c.subtract(r).subtract(u), c.subtract(r).add(u), c.add(r).add(u), c.add(r).subtract(u),
                0.0F, 0.0F, 1.0F, 1.0F, 0.0F, -1.0F, 0.0F, LightTexture.FULL_BRIGHT, col);
    }

    private static void emitTube(VertexConsumer out, PoseStack.Pose pose, List<ApexSkyGeometry.TubeRing> rings,
                                 int light, int color) {
        if (rings.size() < 2) return;
        float[] cx = { 1.0F, 0.0F, -1.0F, 0.0F };
        float[] sy = { 0.0F, 1.0F, 0.0F, -1.0F };

        for (int i = 0; i < rings.size() - 1; i++) {
            ApexSkyGeometry.TubeRing a = rings.get(i);
            ApexSkyGeometry.TubeRing b = rings.get(i + 1);
            for (int side = 0; side < 4; side++) {
                int next = (side + 1) & 3;
                Vec3 nA0 = a.right().scale(cx[side]).add(a.up().scale(sy[side]));
                Vec3 nA1 = a.right().scale(cx[next]).add(a.up().scale(sy[next]));
                Vec3 nB0 = b.right().scale(cx[side]).add(b.up().scale(sy[side]));
                Vec3 nB1 = b.right().scale(cx[next]).add(b.up().scale(sy[next]));

                Vec3 pA0 = a.center().add(nA0.scale(a.radius()));
                Vec3 pA1 = a.center().add(nA1.scale(a.radius()));
                Vec3 pB1 = b.center().add(nB1.scale(b.radius()));
                Vec3 pB0 = b.center().add(nB0.scale(b.radius()));

                float u0 = side * 0.25F;
                float u1 = (side + 1) * 0.25F;
                addV(out, pose, pA0, color, u0, a.vCoord(), nA0, light);
                addV(out, pose, pA1, color, u1, a.vCoord(), nA1, light);
                addV(out, pose, pB1, color, u1, b.vCoord(), nB1, light);
                addV(out, pose, pB0, color, u0, b.vCoord(), nB0, light);
            }
        }
    }

    private static void emitQuad(VertexConsumer out, PoseStack.Pose pose,
                                 Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                 float u0, float v0, float u1, float v1,
                                 float nx, float ny, float nz, int light, int color) {
        Vec3 n = new Vec3(nx, ny, nz);
        addV(out, pose, p0, color, u0, v0, n, light);
        addV(out, pose, p1, color, u1, v0, n, light);
        addV(out, pose, p2, color, u1, v1, n, light);
        addV(out, pose, p3, color, u0, v1, n, light);
    }

    private static void addV(VertexConsumer out, PoseStack.Pose pose, Vec3 p, int color,
                             float u, float v, Vec3 n, int light) {
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
                .setColor(color)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }

    private static void renderProceduralBackdrop(Matrix4f view, float stage, float burst, float time,
                                                 float dayFactor, float celestialVis, Vec3 celestialPole) {
        Matrix4f rot = new Matrix4f(view);
        rot.m30(0.0F);
        rot.m31(0.0F);
        rot.m32(0.0F);

        float[] tint = computeHorizonTint(stage);
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.set(rot);
        RenderSystem.applyModelViewMatrix();

        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, TEX_HIVE_FLESH);
        RenderSystem.setShaderTexture(1, TEX_CONSUME_SKIN);
        RenderSystem.setShaderTexture(2, TEX_CONSUME_FIBER);
        RenderSystem.setShader(() -> skyShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        try {
            uApexParams.set(stage, time, burst, dayFactor);
            uApexSkyTint.set(tint[0], tint[1], tint[2], celestialVis);
            uEclipseDir.set((float) celestialPole.x, (float) celestialPole.y, (float) celestialPole.z);

            BufferBuilder mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            emitSkyboxCube(mesh, CUBE_HALF);
            var built = mesh.build();
            if (built != null) {
                BufferUploader.drawWithShader(built);
            }
        } finally {
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderTexture(1, prevTex1);
            RenderSystem.setShaderTexture(2, prevTex2);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void emitSkyboxCube(BufferBuilder mesh, float s) {
        cubeQuad(mesh, -s, s, -s, s, s, -s, s, s, s, -s, s, s);
        cubeQuad(mesh, -s, -s, s, s, -s, s, s, -s, -s, -s, -s, -s);
        cubeQuad(mesh, -s, -s, -s, s, -s, -s, s, s, -s, -s, s, -s);
        cubeQuad(mesh, s, -s, s, -s, -s, s, -s, s, s, s, s, s);
        cubeQuad(mesh, -s, -s, s, -s, -s, -s, -s, s, -s, -s, s, s);
        cubeQuad(mesh, s, -s, -s, s, -s, s, s, s, s, s, s, -s);
    }

    private static void cubeQuad(BufferBuilder mesh,
                                 float x0, float y0, float z0,
                                 float x1, float y1, float z1,
                                 float x2, float y2, float z2,
                                 float x3, float y3, float z3) {
        mesh.addVertex(x0, y0, z0);
        mesh.addVertex(x1, y1, z1);
        mesh.addVertex(x2, y2, z2);
        mesh.addVertex(x0, y0, z0);
        mesh.addVertex(x2, y2, z2);
        mesh.addVertex(x3, y3, z3);
    }

    private static void renderBurstFlash(float burst, float time) {
        float fade = (1.0F - burst / 0.80F) * 0.22F;
        if (fade <= 0.005F) return;
        float pulse = 0.92F + 0.08F * Mth.sin(time * 2.5F);
        int topCol = argb(fade * pulse, 0.72F, 0.08F, 0.10F);
        int botCol = argb(fade * 0.35F, 0.35F, 0.04F, 0.05F);

        Matrix4f oldProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSort = RenderSystem.getVertexSorting();
        boolean wasCull = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        var mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        try {
            mv.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0.0F, 1.0F, 1.0F, 0.0F, -1.0F, 1.0F), VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            BufferBuilder mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            Matrix4f id = new Matrix4f();
            tri(mesh, id, 0, 0, 0, topCol, 0, 1, 0, botCol, 1, 1, 0, botCol);
            tri(mesh, id, 0, 0, 0, topCol, 1, 1, 0, botCol, 1, 0, 0, topCol);
            var built = mesh.build();
            if (built != null) BufferUploader.drawWithShader(built);
        } finally {
            RenderSystem.enableDepthTest();
            if (wasCull) RenderSystem.enableCull();
            else RenderSystem.disableCull();
            RenderSystem.disableBlend();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(oldProj, oldSort);
        }
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Mth.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Mth.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Mth.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Mth.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }

    private static void tri(BufferBuilder b, Matrix4f m,
                            float x1, float y1, float z1, int c1,
                            float x2, float y2, float z2, int c2,
                            float x3, float y3, float z3, int c3) {
        b.addVertex(m, x1, y1, z1).setColor(c1);
        b.addVertex(m, x2, y2, z2).setColor(c2);
        b.addVertex(m, x3, y3, z3).setColor(c3);
    }
}
