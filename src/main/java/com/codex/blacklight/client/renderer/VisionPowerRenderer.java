package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.power.*;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;

/** Real posed silhouettes over a world colour pass. Does not change entity glowing flags. */
@EventBusSubscriber(modid="blacklight", value=Dist.CLIENT)
public final class VisionPowerRenderer {
    private static PostChain effect;
    private static com.mojang.blaze3d.pipeline.RenderTarget depthCopy;
    private static int effectMode, width, height;
    private static boolean failed, drawing;
    private static int displayedMode;
    private static float strength;
    private static double lastFrame = -1;
    private static net.minecraft.client.multiplayer.ClientLevel previousLevel;
    private static final org.joml.Matrix4f worldView = new org.joml.Matrix4f();
    private static final org.joml.Matrix3f worldNormal = new org.joml.Matrix3f();
    private static boolean worldViewReady;
    public static boolean effectFailed() { return failed; }
    public static boolean drawingSilhouettes() { return drawing; }
    private static int mode() {
        var p = Minecraft.getInstance().player;
        return p == null ? 0 : UtilityPowerSystem.active(p, PowerForm.INFECTED_VISION) ? 2
                : UtilityPowerSystem.active(p, PowerForm.THERMAL_VISION) ? 1 : 0;
    }
    private static void closeEffect() {
        boolean destroyed = effect != null || depthCopy != null;
        if (effect != null) { effect.close(); effect = null; }
        if (depthCopy != null) { depthCopy.destroyBuffers(); depthCopy = null; }
        effectMode = 0;
        width = height = -1;
        if (destroyed) Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Reload {
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent e) {
        e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                Minecraft.getInstance().execute(() -> { closeEffect(); failed = false; }));
    }
    }
    @SubscribeEvent public static void tick(ClientTickEvent e){if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var current = Minecraft.getInstance().level;
        if (current != previousLevel) {
            closeEffect(); previousLevel = current; displayedMode = 0; strength = 0; lastFrame = -1; failed = false; worldViewReady = false;
        }
    }
    private static int transition(Minecraft mc, float partial) {
        int wanted = mode(); double now = mc.level.getGameTime() + partial;
        float elapsed = lastFrame < 0 ? 0 : (float)com.codex.blacklight.util.MathCompat.clamp((now - lastFrame) / 20, 0, .25);
        lastFrame = now;
        if (displayedMode == 0) displayedMode = wanted;
        boolean entering = wanted != 0 && wanted == displayedMode;
        strength = com.codex.blacklight.util.MathCompat.clamp(strength + elapsed * (entering ? 5 : -5), 0, 1);
        if (strength == 0 && !entering) { closeEffect(); displayedMode = wanted; }
        return displayedMode;
    }
    private static void colourWorld(Minecraft mc, int mode, float partial, float passStrength) {
        if (failed) return;
        var main = mc.getMainRenderTarget();
        if (org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.frameBufferId) return;
        boolean savedDepth = false;
        boolean wasBlend = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        boolean wasDepth = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        try {
            if (effect == null || effectMode != mode) {
                closeEffect();
                effect = new PostChain(mc.getTextureManager(), mc.getResourceManager(), main,
                        new ResourceLocation("blacklight", "shaders/post/" + (mode == 1 ? "thermal" : "infected") + ".json"));
                effectMode = mode;
                width = height = -1;
            }
            if (width != main.width || height != main.height || (!com.codex.blacklight.client.ShaderPackCompat.active() && (depthCopy == null || depthCopy.isStencilEnabled() != main.isStencilEnabled()))) {
                width = main.width; height = main.height;
                effect.resize(width, height);
                if (depthCopy != null) { depthCopy.destroyBuffers(); depthCopy = null; }
                if (!com.codex.blacklight.client.ShaderPackCompat.active()) {
                    depthCopy = new com.mojang.blaze3d.pipeline.TextureTarget(width, height, true, Minecraft.ON_OSX);
                    if (main.isStencilEnabled()) depthCopy.enableStencil();
                }
            } else if (com.codex.blacklight.client.ShaderPackCompat.active() && depthCopy != null) {
                depthCopy.destroyBuffers();
                depthCopy = null;
            }
            if (!com.codex.blacklight.client.ShaderPackCompat.active() && depthCopy != null) {
                depthCopy.copyDepthFrom(main);
                savedDepth = true;
            }
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"Strength", passStrength * passStrength * (3 - 2 * passStrength));
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.resetTextureMatrix();
            effect.process(partial);
            if (savedDepth && depthCopy != null) main.copyDepthFrom(depthCopy);
        } catch (Exception ex) {
            if (savedDepth && depthCopy != null) main.copyDepthFrom(depthCopy);
            failed = true;
            BlacklightNeoMod.LOGGER.error("Sensory colour pass unavailable; reload resources to retry", ex);
        } finally {
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            if (wasDepth) com.mojang.blaze3d.systems.RenderSystem.enableDepthTest(); else com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            if (wasBlend) com.mojang.blaze3d.systems.RenderSystem.enableBlend(); else com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            if (failed) closeEffect();
            else main.bindWrite(false);
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        // Forge 1.20 passes GameRenderer's projection PoseStack to AFTER_LEVEL.
        // Capture the actual camera view while LevelRenderer still supplies it.
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            worldView.set(e.getPoseStack().last().pose());
            worldNormal.set(e.getPoseStack().last().normal());
            worldViewReady = true;
            return;
        }
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || drawing) return;
        boolean capturedView = worldViewReady;
        worldViewReady = false;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !capturedView) return;
        float partial = e.getPartialTick();
        int mode = transition(mc, partial);
        if (mode == 0 || strength <= 0) return;
        final float passStrength = strength;
        mc.renderBuffers().bufferSource().endBatch();
        double radius = mode == 2 ? 32 : 24;
        var targets = mc.level.getEntitiesOfClass(LivingEntity.class, mc.player.getBoundingBox().inflate(radius),
                v -> v != mc.player && v.isAlive() && !v.isSpectator() && !v.isInvisibleTo(mc.player)
                        && v.distanceToSqr(mc.player) < radius * radius);
        targets.sort(java.util.Comparator.comparingDouble(mc.player::distanceToSqr));
        var passTargets = java.util.List.copyOf(targets.subList(0, Math.min(48, targets.size())));
        var camera = e.getCamera().getPosition();
        var modelView = new org.joml.Matrix4f(worldView);
        var modelNormal = new org.joml.Matrix3f(worldNormal);
        var stageProj = new org.joml.Matrix4f(e.getProjectionMatrix());
        com.codex.blacklight.client.ShaderPackCompat.afterLevel(() -> {
            colourWorld(mc, mode, partial, passStrength);
            drawSilhouettes(mc, mode, partial, passStrength, passTargets, camera, modelView, modelNormal, stageProj);
        });
    }
    private static void drawSilhouettes(Minecraft mc, int mode, float partial, float passStrength, java.util.List<LivingEntity> targets,
            net.minecraft.world.phys.Vec3 camera, org.joml.Matrix4f modelView, org.joml.Matrix3f modelNormal, org.joml.Matrix4f stageProj) {
        if (targets.isEmpty() || mc.level == null) return;
        var savedProjection = new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
        var savedSorting = com.mojang.blaze3d.systems.RenderSystem.getVertexSorting();
        var buffer = com.codex.blacklight.client.ShaderPackCompat.buffers();
        // Transform model vertices by the captured world view exactly once.
        // PostChain replaces global matrices; restore both after the pass.
        var stack = new PoseStack();
        stack.last().pose().set(modelView);
        stack.last().normal().set(modelNormal);
        var viewToWorld = new org.joml.Matrix4f(modelView).invert();
        var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(stageProj, VertexSorting.DISTANCE_TO_ORIGIN);
        drawing = true;
        try {
            for (var target : targets) {
                if (!target.isAlive() || target.level() != mc.level) continue;
                boolean infected = BlacklightInfectionSystem.isInfected(target);
                int color = mode == 2 ? (infected ? 0xEFFF5932 : 0x605D8AA0)
                        : target instanceof net.minecraft.world.entity.animal.AbstractGolem ? 0x804D6BB8 : 0xEFFFCE64;
                var out = buffer.getBuffer(RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE));
                var pos = target.getPosition(partial).subtract(camera);
                boolean hot = mode == 1 && !(target instanceof net.minecraft.world.entity.animal.AbstractGolem);
                var tint = new Tint(out, color, passStrength, hot, (float)pos.y, target.getBbHeight(), target.isOnFire(), viewToWorld);
                // Non-entity buffers include labels, fire and debug effects; omit them from this pass.
                var discard = new Tint(null, 0, 0, false, 0, 1, false, null);
                MultiBufferSource colored = type -> type.format() == DefaultVertexFormat.NEW_ENTITY && type.mode() == VertexFormat.Mode.QUADS ? tint : discard;
                // Render only the model. Dispatcher.render also submits its
                // shadow as NEW_ENTITY quads, which turned the floor orange.
                var renderer=mc.getEntityRenderDispatcher().getRenderer(target);
                var offset=renderer.getRenderOffset(target,partial);
                stack.pushPose();
                try{
                    stack.translate(pos.x+offset.x,pos.y+offset.y,pos.z+offset.z);
                    renderer.render(target,target.getYRot(),partial,stack,colored,LightTexture.FULL_BRIGHT);
                }finally{stack.popPose();}
            }
        } finally {
            try { buffer.endBatch(); } finally {
                if (com.codex.blacklight.client.ShaderPackCompat.active()) {
                    com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                }
                drawing = false;
                view.popPose();
                com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
                com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(savedProjection,savedSorting);
            }
        }
    }
    private static final class Tint implements VertexConsumer {
        private final VertexConsumer out; private final int color;
        private final float opacity, baseY, height; private final boolean thermal, burning;
        private final org.joml.Matrix4f viewToWorld;
        private float vertexY;
        Tint(VertexConsumer out, int color, float opacity, boolean thermal, float baseY, float height, boolean burning, org.joml.Matrix4f viewToWorld) {
            this.out=out;this.color=color;this.opacity=opacity;this.thermal=thermal;this.baseY=baseY;this.height=Math.max(.1F,height);this.burning=burning;
            this.viewToWorld=viewToWorld;
        }
        public void endVertex(){if(out!=null)out.endVertex();}
        public void defaultColor(int r,int g,int b,int a){if(out!=null)out.defaultColor(r,g,b,a);}
        public void unsetDefaultColor(){if(out!=null)out.unsetDefaultColor();}
        public VertexConsumer vertex(double x, double y, double z) {
            vertexY=thermal&&viewToWorld!=null?(float)(viewToWorld.m01()*x+viewToWorld.m11()*y+viewToWorld.m21()*z+viewToWorld.m31()):(float)y;
            if (out != null) out.vertex(x,y,z); return this;
        }
        public VertexConsumer color(int r, int g, int b, int a) {
            if (out != null) {
                int alpha=(int)((color>>>24)*opacity);
                if(thermal) {
                    // Minecraft body-height heat palette, not a claim of simulated temperatures.
                    float h=net.minecraft.util.Mth.clamp((vertexY-baseY)/height,0,1);
                    float warmth=burning?1:.3F+.7F*(float)Math.exp(-12*(h-.58F)*(h-.58F));
                    out.color(255,(int)(55+200*warmth),(int)(18+155*warmth*warmth),alpha);
                } else out.color(color>>16&255,color>>8&255,color&255,alpha);
            }
            return this;
        }
        public VertexConsumer uv(float u, float v) { if (out != null) out.uv(.5F,.5F); return this; }
        public VertexConsumer overlayCoords(int u, int v) { if (out != null) out.overlayCoords(0,10); return this; }
        public VertexConsumer uv2(int u, int v) { if (out != null) out.uv2(240,240); return this; }
        public VertexConsumer normal(float x, float y, float z) { if (out != null) out.normal(x,y,z); return this; }
    }
}
