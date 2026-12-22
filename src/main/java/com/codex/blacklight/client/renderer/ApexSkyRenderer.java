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
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Matrix4f;

/** Camera-independent, server-synchronized sky changes. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ApexSkyRenderer {
    private static final float CUBE_HALF = 10.0F;
    private static ShaderInstance skyShader;
    private static boolean preload;
    private static Uniform uApexParams;
    private static Uniform uApexSkyTint;
    private static Uniform uEclipseDir;

    private ApexSkyRenderer() {}

    @EventBusSubscriber(modid = "blacklight", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void registerShaders(RegisterShadersEvent event) {
            preload = true;
            SkyMesh.material = null;
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        new ResourceLocation("blacklight", "apex_sky_detail"), DefaultVertexFormat.POSITION_TEX_COLOR),
                        loaded -> SkyMesh.material = loaded);
            } catch (IOException | RuntimeException e) {
                BlacklightNeoMod.LOGGER.warn("Fallback to vanilla sky material", e);
            }
            OrbitBatch.material = null;
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        new ResourceLocation("blacklight", "orbit"), DefaultVertexFormat.POSITION_TEX_COLOR),
                        loaded -> OrbitBatch.material = loaded);
            } catch (IOException | RuntimeException e) {
                BlacklightNeoMod.LOGGER.warn("Fallback to vanilla introduction material", e);
            }
            skyShader = null;
            uApexParams = null;
            uApexSkyTint = null;
            uEclipseDir = null;
            try {
                event.registerShader(
                        new ShaderInstance(
                                event.getResourceProvider(),
                                new ResourceLocation("blacklight", "apex_sky"),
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
        float f=ApexSkyMotion.ramp(1.55,4.75,stage);
        return new float[]{Mth.lerp(f,.74F,.84F),Mth.lerp(f,.53F,.32F),Mth.lerp(f,.47F,.21F),f};
    }

    /** Keep the original sky for the first bite. Do not turn a night sky into daylight. */
    public static Vec3 tintColor(Vec3 base, float stage, boolean cloud) {
        if (base==null || stage<=1 || !Float.isFinite(stage)) return base;
        float early=ApexSkyMotion.ramp(1,2,stage);
        float film=ApexSkyMotion.ramp(2,3.2,stage);
        float closed=ApexSkyMotion.ramp(3,5,stage);
        double luminance=base.x*.299+base.y*.587+base.z*.114;
        double k=early*.13+film*.59+closed*.21;
        double light=Math.min(1,.12+1.42*luminance)*(cloud?.91:1);
        double r=(.81-.36*closed)*light;
        double g=(.45-.32*closed)*light;
        double b=(.44-.28*closed)*light;
        return new Vec3(Mth.clamp(Mth.lerp(k,base.x,r),0,1),
                Mth.clamp(Mth.lerp(k,base.y,g),0,1),Mth.clamp(Mth.lerp(k,base.z,b),0,1));
    }

    public static Vec3 tintSkyColor(Vec3 base, float pt) {
        return visibleSky() ? tintColor(base,ApexClientState.displayStage(pt),false) : base;
    }

    public static Vec3 tintCloudColor(Vec3 base, float pt) {
        return visibleSky() ? tintColor(base,ApexClientState.displayStage(pt),true) : base;
    }

    public static boolean suppressVanillaClouds() {
        // At lower stages the real clouds remain a useful depth reference for the far web.
        return ApexClientState.displayStage(1)>=4.8F && !ShaderPackCompat.active() && visibleSky();
    }

    private static boolean exposed;
    private static final SkyViewFrame packFrame = new SkyViewFrame();

    @SubscribeEvent
    public static void beginRenderFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) packFrame.reset();
    }

    private static boolean visibleSky() {
        Minecraft mc=Minecraft.getInstance();
        return exposed && mc.level!=null && mc.player!=null
                && com.codex.blacklight.config.PassiveHudConfig.skyEffectsEnabled()
                && mc.level.effects().skyType()==DimensionSpecialEffects.SkyType.NORMAL
                && mc.gameRenderer.getMainCamera().getFluidInCamera()==FogType.NONE;
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float stage=ApexClientState.displayStage((float)event.getPartialTick());
        if (stage<=1.15 || !visibleSky() || event.getCamera().getFluidInCamera()!=FogType.NONE) return;
        float[] tint=computeHorizonTint(stage);
        float strength=.49F*tint[3];
        float light=Mth.clamp(.04F+Math.max(event.getRed(),event.getBlue()),.04F,1);
        event.setRed(Mth.lerp(strength,event.getRed(),light*tint[0]));
        event.setGreen(Mth.lerp(strength,event.getGreen(),light*tint[1]));
        event.setBlue(Mth.lerp(strength,event.getBlue(),light*tint[2]));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc=Minecraft.getInstance();
        if (preload) {
            // Once per resource reload, while the menu/level is loading. Never wait for IO in a frame.
            preload=false;
            var textures=mc.getTextureManager();
            var pool=net.minecraft.Util.backgroundExecutor();
            textures.preload(OrbitBatch.MAP,pool);
            textures.preload(SkyMesh.UMBRA,pool);
            textures.preload(SkyMesh.FILAMENTS,pool);
            textures.preload(SkyMesh.MEMBRANE,pool);
            textures.preload(SkyMesh.SUSPENSOR,pool);
            textures.preload(SkyMesh.VAULT,pool);
        }
        if (mc.level==null || mc.player==null || ApexClientState.effectiveSkyStage()==0
                || !com.codex.blacklight.config.PassiveHudConfig.skyEffectsEnabled()
                || mc.level.effects().skyType()!=DimensionSpecialEffects.SkyType.NORMAL) {
            exposed=false;
            CloudShadow.clear();
            return;
        }
        if (mc.isPaused()) return;
        var camera=mc.gameRenderer.getMainCamera();
        BlockPos at=camera.getBlockPosition();
        exposed=camera.getFluidInCamera()==FogType.NONE && mc.level.hasChunkAt(at)
                && mc.level.canSeeSky(at)
                && at.getY()>=mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                        at.getX(),at.getZ());
        CloudShadow.update(mc.level, camera.getPosition(), exposed && ApexClientState.effectiveSkyStage()==3
                && ApexClientState.burstTicks()>0);
        if (!exposed || mc.player.tickCount%5!=0 || ApexClientState.displayStage(1)<3.3F) return;
        float amount=com.codex.blacklight.client.PresentationSettings.effects();
        if (amount<=.4F || mc.level.random.nextFloat()>=amount*.65F) return;
        var p=camera.getPosition();
        double x=p.x+mc.level.random.nextDouble()*22-11;
        double y=p.y+3+mc.level.random.nextDouble()*8;
        double z=p.z+mc.level.random.nextDouble()*22-11;
        if (mc.level.canSeeSky(BlockPos.containing(x,y,z))) {
            mc.level.addParticle(ParticleTypes.CRIMSON_SPORE,x,y,z,.009,-.034,.004);
        }
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (ApexClientState.effectiveSkyStage()==0 || !exposed) return;
        var pass=event.getStage();
        boolean afterSky=pass==RenderLevelStageEvent.Stage.AFTER_SKY;
        boolean afterLevel=pass==RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (pass==RenderLevelStageEvent.Stage.AFTER_ENTITIES || afterSky) {
            // Oculus can skip the vanilla sky pass. Capture again after entities,
            // excluding the shadow map, while the pose stack still contains the view.
            if (ShaderPackCompat.active() && !ShaderPackCompat.shadowPass()) {
                packFrame.capture(event.getPoseStack().last().pose(),event.getProjectionMatrix());
            }
            if (!afterSky) return;
        }
        boolean crossing=ApexClientState.burstTicks()>0 && ApexClientState.effectiveSkyStage()==3;
        boolean terrain=crossing && pass==RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if (!terrain && !afterSky && !afterLevel) return;
        boolean pack=ShaderPackCompat.active();
        if (pack ? !afterLevel : !terrain && !afterSky) return;
        if (!visibleSky() || ShaderPackCompat.shadowPass()) return;
        Minecraft mc=Minecraft.getInstance();
        float pt=event.getPartialTick();
        float stage=ApexClientState.displayStage(pt);
        float burst=ApexClientState.burstProgress(pt);
        if (stage<.005F) return;
        Vec3 eye=event.getCamera().getPosition();
        if (terrain && burst>0) {
            try (SkyMesh floor=new SkyMesh(event.getPoseStack(),null,true)) {
                CloudShadow.render(floor,eye,burst);
            }
        }
        if (!(pack ? afterLevel : afterSky)) return;
        float dayAngle=mc.level.getTimeOfDay(pt);
        float tilt=pack ? SkyOrbit.packAngle() : 0;
        Vec3 pole=SkyOrbit.rotate(ApexSkyGeometry.dominantCelestial(dayAngle),tilt);
        boolean moon=ApexSkyGeometry.sunDirection(dayAngle).y<-.05;
        float vis=ApexSkyMotion.ramp(.04,.20,pole.y)*(1-mc.level.getRainLevel(pt)*.84F);
        float day=Mth.clamp(Mth.cos(dayAngle*Mth.TWO_PI)*1.45F+.54F,0,1);
        float time=((mc.level.getGameTime()%1_000_000L)+pt)*.05F;
        float beat=ApexClientState.effectiveSkyStage()==5 ? ApexSkyMotion.pulse(burst) : 0;
        if (pack && !packFrame.take()) return;
        Matrix4f view=pack ? packFrame.view : new Matrix4f(event.getPoseStack().last().pose()).setTranslation(0,0,0);
        Matrix4f projection=pack ? packFrame.projection : event.getProjectionMatrix();
        // A pack composites its sky after entities. AFTER_LEVEL still has world depth,
        // whereas GUI rendering runs after the hand has cleared it. Project z=w to affect
        // only untouched far pixels; no depth copy, readback or full-screen color flash.
        Matrix4f originalProjection=new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting=RenderSystem.getVertexSorting();
        int priorMask=RenderSystem.getShaderTexture(1);
        Matrix4f far=new Matrix4f(projection);
        far.m02(far.m03()).m12(far.m13()).m22(far.m23()).m32(far.m33());
        SkyBlendState packBlend = pack ? SkyBlendState.enter() : null;
        int comparison=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_DEPTH_FUNC);
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
        try {
            if (pack && crossing && burst>0) {
                // Some packs replace translucent entity shading. Composite the moving shadow
                // onto the finished terrain with the original depth test, before moving the sky to infinity.
                RenderSystem.setProjectionMatrix(projection,sorting);
                try (SkyMesh floor=new SkyMesh(event.getPoseStack(),view,false)) {
                    CloudShadow.render(floor,eye,burst);
                }
            }
            RenderSystem.setProjectionMatrix(far,sorting);
            if (shaderReady() && stage>1.03F) {
                renderProceduralBackdrop(view,stage,beat,time,day,vis,pole);
            }
            float radius=ApexSkyGeometry.computeSkyRadius(mc.options.getEffectiveRenderDistance());
            boolean details=com.codex.blacklight.client.PresentationSettings.effects()>=.45F;
            var bounds=stage>3 ? ApexSkyMotion.bounds(projection,view) : null;
            try (SkyMesh sky=new SkyMesh(event.getPoseStack(),view,false)) {
                if (vis>.01 && stage<1.48F && pack) {
                    EclipseExposure.sample(view,projection,pole,moon,1-ApexSkyMotion.ramp(1,1.48,stage));
                }
                LivingSky.render(sky,eye,pole,tilt,radius,stage,time,vis,day,beat,!shaderReady(),details,moon,
                        bounds);
            }
        } finally {
            EclipseExposure.reset();
            RenderSystem.setShaderTexture(1,priorMask);
            RenderSystem.setProjectionMatrix(originalProjection,sorting);
            RenderSystem.depthFunc(comparison);
            if (packBlend != null) packBlend.apply();
        }
    }

    @SubscribeEvent
    public static void onStageCaption(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.screen != null
                || ApexClientState.burstTicks() == 0
                || !com.codex.blacklight.config.PassiveHudConfig.skyEffectsEnabled()
                || com.codex.blacklight.client.camera.OpeningAwakeningCamera.active()) return;

        int stage = ApexClientState.effectiveSkyStage();
        boolean memory = com.codex.blacklight.config.PassiveHudConfig.apexMemoryCaptions();
        boolean hidden = !visibleSky();
        if (stage < 1 || (!memory && !hidden)) return;
        float t = ApexClientState.burstProgress(0);
        float alpha = ApexSkyMotion.ramp(0, .09, t) * (1 - ApexSkyMotion.ramp(.73, .92, t));
        if (alpha < .03F) return;

        var gui = event.getGuiGraphics();
        int x = gui.guiWidth() / 2;
        int y = Math.max(26, gui.guiHeight() / 6);
        var line = net.minecraft.network.chat.Component.translatable(
                "hud.blacklight.apex." + (memory ? "memory_" : "sky_stage_") + stage);
        var status = memory && hidden
                ? net.minecraft.network.chat.Component.translatable("hud.blacklight.apex.sky_stage_" + stage) : null;
        int width = Math.max(mc.font.width(line), status == null ? 0 : mc.font.width(status));
        float scale = Math.min(1F, (gui.guiWidth() - 20F) / Math.max(1, width));
        int half = (width + 1) / 2;
        int bottom = status == null ? 12 : 24;
        var pose = gui.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 0);
            pose.scale(scale, scale, 1);
            gui.fill(-half-5, -4, half+5, bottom, OrbitBatch.ink(0x0b0711, alpha*.70));
            gui.fill(-half-6, -4, -half-5, bottom, OrbitBatch.ink(0xdb5352, alpha));
            gui.drawCenteredString(mc.font, line, 0, 0, OrbitBatch.ink(0xffeee9, alpha));
            if (status != null) {
                gui.drawCenteredString(mc.font, status, 0, 12, OrbitBatch.ink(0xc7b4ad, alpha));
            }
        } finally {
            pose.popPose();
        }
    }

    public static void resetScene() {
        packFrame.reset();
        exposed=false;
        CloudShadow.clear();
        EclipseExposure.release();
    }

    private static void renderProceduralBackdrop(Matrix4f view, float stage, float burst, float time,
                                                 float dayFactor, float celestialVis, Vec3 celestialPole) {
        Matrix4f rot = new Matrix4f(view);
        rot.m30(0.0F);
        rot.m31(0.0F);
        rot.m32(0.0F);

        float[] tint = computeHorizonTint(stage);
        PoseStack mv = RenderSystem.getModelViewStack();
        mv.pushPose();
        mv.setIdentity();
        mv.mulPoseMatrix(rot);
        RenderSystem.applyModelViewMatrix();

        var before=RenderSystem.getShader();
        boolean blend=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        boolean depth=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        boolean cull=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        boolean mask=org.lwjgl.opengl.GL11.glGetBoolean(org.lwjgl.opengl.GL11.GL_DEPTH_WRITEMASK);
        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, SkyMesh.FILAMENTS);
        RenderSystem.setShaderTexture(1, SkyMesh.MEMBRANE);
        RenderSystem.setShaderTexture(2, SkyMesh.VAULT);
        RenderSystem.setShader(() -> skyShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        try {
            uApexParams.set(stage, time, burst, dayFactor);
            uApexSkyTint.set(tint[0], tint[1], tint[2], celestialVis);
            uEclipseDir.set((float) celestialPole.x, (float) celestialPole.y, (float) celestialPole.z);

            BufferBuilder mesh = Tesselator.getInstance().getBuilder();
            mesh.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            emitSkyboxCube(mesh, CUBE_HALF);
            BufferUploader.drawWithShader(mesh.end());
        } finally {
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderTexture(1, prevTex1);
            RenderSystem.setShaderTexture(2, prevTex2);
            if (before!=null) RenderSystem.setShader(() -> before);
            if (!depth) RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull();
            RenderSystem.depthMask(mask);
            RenderSystem.defaultBlendFunc();
            if (!blend) RenderSystem.disableBlend();
            mv.popPose();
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
        mesh.vertex(x0, y0, z0).endVertex();
        mesh.vertex(x1, y1, z1).endVertex();
        mesh.vertex(x2, y2, z2).endVertex();
        mesh.vertex(x0, y0, z0).endVertex();
        mesh.vertex(x2, y2, z2).endVertex();
        mesh.vertex(x3, y3, z3).endVertex();
    }
}
