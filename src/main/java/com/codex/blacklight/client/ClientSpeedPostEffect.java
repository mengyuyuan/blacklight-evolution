package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.movement.MovementTuningSettings;
import com.codex.blacklight.movement.PrototypeLocomotion;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;


import java.io.IOException;
import org.lwjgl.opengl.GL11;

/**
 * Velocity-corrected radial post effect inspired by the MIT-licensed
 * AnimeSpeedLines mod, rewritten for NeoForge's native PostChain.
 */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSpeedPostEffect {
    private static final ResourceLocation EFFECT = new ResourceLocation(
            BlacklightNeoMod.MOD_ID, "shaders/post/prototype_speed.json");

    private static PostChain chain;
    private static boolean failed;
    private static int targetWidth = -1;
    private static int targetHeight = -1;
    private static float previousIntensity;
    private static float intensity;
    private static float previousBiasX;
    private static float biasX;
    private static float previousBiasY;
    private static float biasY;
    private static net.minecraft.server.packs.resources.ResourceManager lastResourceManager;

    private ClientSpeedPostEffect() {
    }

    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
    @SubscribeEvent
    public static void onReload(RegisterClientReloadListenersEvent event){
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)manager->
                Minecraft.getInstance().execute(()->{closeChain();failed=false;}));
    }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            com.codex.blacklight.client.audio.MovementAudio.clear();
            // The world unloaded: release the PostChain so a resource reload can
            // never leave us holding stale shader references.
            closeChain();
            resetMotion();
            failed = false;
            return;
        }
        previousIntensity = intensity;
        previousBiasX = biasX;
        previousBiasY = biasY;

        float target = 0.0F;
        float targetBiasX = 0.0F;
        float targetBiasY = 0.0F;
        if (minecraft.player != null && minecraft.level != null) {
            var state = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
            boolean running = state.isInfected() && state.isPrototypeMode()
                    && minecraft.player.onGround()
                    && ClientMovementEvents.isRunningForAttack(minecraft)
                    && !ClientClawEvents.isGroundSpikeActionActive();
            if (running) {
                double speed = minecraft.player.getDeltaMovement().horizontalDistance();
                target = PrototypeLocomotion.sprintVisualIntensity(speed,
                        MovementTuningSettings.sprintMaxSpeed() * com.codex.blacklight.power.MovementUpgrade.sprintMultiplier(state.getMovementUpgradeMask()));

                Vec3 velocity = minecraft.player.getDeltaMovement().multiply(1.0D, 0.0D, 1.0D);
                Vec3 view = minecraft.player.getLookAngle().multiply(1.0D, 0.0D, 1.0D);
                if (velocity.lengthSqr() > 1.0E-5D && view.lengthSqr() > 1.0E-5D) {
                    velocity = velocity.normalize();
                    view = view.normalize();
                    Vec3 right = new Vec3(-view.z, 0.0D, view.x);
                    double side = velocity.dot(right);
                    double forward = velocity.dot(view);
                    targetBiasX = (float)Mth.clamp(-side * 0.105D, -0.105D, 0.105D);
                    targetBiasY = (float)Mth.clamp((1.0D - Math.abs(forward)) * 0.018D,
                            0.0D, 0.018D);
                }
            }
            boolean active = state.isInfected() && state.isPrototypeMode() && !minecraft.player.isSpectator();
            var motion = minecraft.player.getDeltaMovement();
            if (active && !minecraft.player.onGround() && !minecraft.player.isInWaterOrBubble() && motion.y < -.5) {
                float dive = (float)Math.min(.82, (-motion.y - .5) * .5);
                target = Math.max(target, dive);
                targetBiasY = -.09F * dive;
            }
            com.codex.blacklight.client.audio.MovementAudio.tick(minecraft, active, state.getActivePower());
            var wallMode = ClientMovementEvents.wallMode();
            boolean wallRunning = state.isInfected() && state.isPrototypeMode()
                    && (wallMode == com.codex.blacklight.movement.WallTraversal.Mode.RUN
                    || wallMode == com.codex.blacklight.movement.WallTraversal.Mode.LEAP);
            if (wallRunning) {
                double speed = minecraft.player.getDeltaMovement().length();
                target = Math.max(target, PrototypeLocomotion.sprintVisualIntensity(speed,
                        MovementTuningSettings.sprintMaxSpeed()) * 0.92F);
                targetBiasY = -0.04F;
            }
        }

        if(minecraft.player!=null&&com.codex.blacklight.movement.WingFlightSystem.flying(minecraft.player)){
            var flight=com.codex.blacklight.client.animation.WingFlightVisuals.sample(minecraft.player,1);
            target=Math.max(target,flight.flow()*.42F+flight.thrust()*flight.flow()*.16F);
        }
        float riseOrFall = target > intensity ? 0.34F : 0.20F;
        intensity += (target - intensity) * riseOrFall;
        biasX += (targetBiasX - biasX) * 0.28F;
        biasY += (targetBiasY - biasY) * 0.28F;
        if (intensity < 0.001F && target == 0.0F) intensity = 0.0F;
    }

    /** World logout also invalidates the chain; recreate it lazily on next render. */
    @SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        closeChain();
        resetMotion();
        failed = false;
    }

    private static void resetMotion() {
        previousIntensity = 0.0F;
        intensity = 0.0F;
        previousBiasX = 0.0F;
        biasX = 0.0F;
        previousBiasY = 0.0F;
        biasY = 0.0F;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || failed) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.screen != null) return;
        float partial = event.getPartialTick();
        if (speedStrength(minecraft, partial) < 0.015F
                && chain != null && lastResourceManager == minecraft.getResourceManager()) return;
        ShaderPackCompat.afterLevel(() -> apply(event));
    }

    private static float speedStrength(Minecraft mc, float partial) {
        // Let the strike take focus instead of layering two full-strength zoom blurs.
        double screen=mc.options.screenEffectScale().get()*PresentationSettings.effects();
        double impact=com.codex.blacklight.config.PassiveHudConfig.CINEMATIC_COMBAT.get()
                ? Math.min(1,CombatCinematics.pulse()*screen) : 0;
        return (float)(Mth.lerp(partial, previousIntensity, intensity)*screen*(1-.82*impact));
    }

    private static void apply(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || failed) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.screen != null) return;
        float partial = event.getPartialTick();
        float renderedIntensity = speedStrength(minecraft, partial);
        if (renderedIntensity < 0.015F && chain != null && lastResourceManager == minecraft.getResourceManager()) return;
        // Shader packs/portal renderers may own a different output here. Sampling the
        // main texture and rebinding main would discard their view, even at intensity zero.
        var main = minecraft.getMainRenderTarget();
        if (GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.frameBufferId) return;
        boolean preserveDepth=!ShaderPackCompat.active();
        boolean copied=false;
        boolean wasBlend=GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasDepth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        try {
            ensureChain(minecraft);
            if (chain == null) return;
            // Compile and validate the chain as soon as a world renders. Keeping the
            // zero-intensity fast path after that makes shader failures deterministic
            // instead of hiding them until the player happens to sprint.
            if (renderedIntensity < 0.015F) return;
            minecraft.renderBuffers().bufferSource().endBatch();
            if(preserveDepth)copied=ClientSharedDepthBuffer.save(main);
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Time", (minecraft.player.tickCount + partial) / 20.0F);
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Intensity", renderedIntensity);
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"BlurStrength",PresentationSettings.blur());
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"BiasX", Mth.lerp(partial, previousBiasX, biasX));
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"BiasY", Mth.lerp(partial, previousBiasY, biasY));

            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            chain.process(partial);
        } catch (RuntimeException | IOException exception) {
            failed = true;
            BlacklightNeoMod.LOGGER.error("Unable to render Prototype speed post effect", exception);
        } finally {
            // A full-screen post pass clears its output depth. Preserve the scene
            // for later outlines/post effects and never leave hands on a swap FBO.
            if(copied)ClientSharedDepthBuffer.restore(minecraft.getMainRenderTarget());
            RenderSystem.defaultBlendFunc();
            if(wasDepth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            if(wasBlend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
            minecraft.getMainRenderTarget().bindWrite(false);
            if(failed)closeChain();
        }
    }

    private static void ensureChain(Minecraft minecraft) throws IOException {
        // A resource reload replaces the ResourceManager; the cached chain then
        // holds stale shader objects, so rebuild whenever the instance changes.
        net.minecraft.server.packs.resources.ResourceManager current = minecraft.getResourceManager();
        if (chain != null && lastResourceManager != current) {
            closeChain();
            failed = false;
        }
        if (chain == null) {
            chain = new PostChain(minecraft.getTextureManager(), current,
                    minecraft.getMainRenderTarget(), EFFECT);
            lastResourceManager = current;
            targetWidth = -1;
            targetHeight = -1;
            BlacklightNeoMod.LOGGER.info("Loaded Prototype velocity-corrected speed shader");
        }
        var main = minecraft.getMainRenderTarget();
        int width = main.width;
        int height = main.height;
        if (width != targetWidth || height != targetHeight) {
            chain.resize(width, height);
            targetWidth = width;
            targetHeight = height;
        }
    }

    private static void closeChain() {
        boolean destroyed=chain!=null;
        if (chain != null) chain.close();
        chain = null;
        lastResourceManager = null;
        targetWidth = -1;
        targetHeight = -1;
        if(destroyed)Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
}
