package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.movement.MovementTuningSettings;
import com.codex.blacklight.movement.PrototypeLocomotion;
import com.codex.blacklight.power.MovementUpgrade;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ViewportEvent;

/** Bounded, short-lived camera impulses driven by authoritative server actions. */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPhysicalFeedback {
    private static float previousStrength;
    private static float strength;
    private static float fovImpulse;
    private static float previousFovImpulse;
    private static float previousVerticalKick;
    private static float verticalKick;
    private static float previousRunStrength;
    private static float runStrength;
    private static float previousWallStrength;
    private static float wallStrength;
    private static int ticksRemaining;
    private static int phase;
    private static float chargeTension,previousChargeTension;
    private static float divePressure,previousDivePressure;

    static boolean sprintFading() {
        return runStrength > .01F || previousRunStrength > .01F;
    }

    private ClientPhysicalFeedback() {
    }

    public static void accept(PhysicalFeedbackPayload payload) {
        var pattern = payload.effect().pattern();
        boolean direct = pattern == payload.effect();
        if (direct) com.codex.blacklight.client.animation.StrikeResponse.local(payload);
        CombatCinematics.accept(payload);
        // Secondary impacts already have a spatial voice at the remote point.
        // Never add another body thud at the listener's feet.
        if (direct) com.codex.blacklight.client.audio.MovementAudio.contact(payload);
        if (com.codex.blacklight.client.camera.ContactCamera.accepts(payload)) {
            com.codex.blacklight.client.camera.ContactCamera.accept(payload);
            return;
        }
        if(com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()) {
            com.codex.blacklight.client.camera.PrototypeChaseCamera.impact(payload);
            return;
        }
        // Only traversal and anticipation retain the continuous movement wave.
        float effectScale = switch (payload.effect()) {
            case LIGHT_LANDING -> .22F;
            case JUMP_LAUNCH -> .40F;
            case AIR_DASH, WALL_RUN_START -> .72F;
            case SPRINT_COLLISION, WALL_MANTLE -> .82F;
            case SPRINT_START -> .55F;
            case CHARGE_SURGE -> .36F;
            default -> 0F;
        };
        if (effectScale<=0) return;
        strength = Math.max(strength, payload.intensity() * effectScale);
        previousStrength = Math.max(previousStrength, strength);
        fovImpulse = Math.max(fovImpulse, payload.intensity() * effectScale);
        previousFovImpulse = Math.max(previousFovImpulse, fovImpulse);
        float kickScale = switch (payload.effect()) {
            case WALL_MANTLE -> 1.18F;
            case SPRINT_COLLISION -> 1.05F;
            case WALL_RUN_START -> .72F;
            default -> 0F;
        };
        float signedKick=payload.intensity() * kickScale;
        if (kickScale!=0 && Math.abs(signedKick)>=Math.abs(verticalKick)) {
            verticalKick=signedKick;
            previousVerticalKick=verticalKick;
        }
        int duration=switch(payload.effect()) {
            case SPRINT_COLLISION -> 6;
            case WALL_RUN_START -> 8;
            case CHARGE_SURGE -> 5;
            default -> 7;
        };
        ticksRemaining = Math.max(ticksRemaining, duration);
    }

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event){if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        com.codex.blacklight.client.renderer.ConsumeContactAudio.tick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                ||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(minecraft.player)
                ||com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()) {
            reset();
            return;
        }
        previousStrength = strength;
        previousVerticalKick = verticalKick;
        previousRunStrength = runStrength;
        previousWallStrength = wallStrength;
        previousFovImpulse = fovImpulse;
        previousChargeTension = chargeTension;
        previousDivePressure = divePressure;
        if (ticksRemaining > 0) {
            ticksRemaining--;
            strength *= 0.72F;
            fovImpulse *= 0.68F;
            phase++;
        } else {
            strength = 0.0F;
            fovImpulse = 0.0F;
        }
        verticalKick *= 0.56F;

        float runTarget = 0.0F;
        var blacklight = com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        if (blacklight.isInfected() && blacklight.isPrototypeMode()
                && (minecraft.options.getCameraType().isFirstPerson()
                    ? ClientMovementEvents.steadySprintView(minecraft)
                    : minecraft.player.onGround() && ClientMovementEvents.isRunningForAttack(minecraft))
                && !ClientClawEvents.isGroundSpikeActionActive()) {
            runTarget = PrototypeLocomotion.sprintVisualIntensity(
                    minecraft.player.getDeltaMovement().horizontalDistance(),
                    MovementTuningSettings.sprintMaxSpeed()
                            * MovementUpgrade.sprintMultiplier(blacklight.getMovementUpgradeMask()));
        }
        float smoothing = runTarget > runStrength ? 0.28F : 0.16F;
        runStrength += (runTarget - runStrength) * smoothing;
        float wallTarget = ClientMovementEvents.isWallRunning() ? 1.0F : 0.0F;
        wallStrength += (wallTarget - wallStrength) * (wallTarget > wallStrength ? 0.36F : 0.24F);
        var visual = ModAttachments.getData(minecraft.player, ModAttachments.WEAPON_VISUAL);
        float chargeTarget = 0F;
        if (visual.charging() && visual.spec() != null) {
            chargeTarget = Mth.clamp((minecraft.level.getGameTime() - visual.started()) / 14F, 0F, 1F);
        }
        chargeTension += (chargeTarget - chargeTension) * (chargeTarget > chargeTension ? 0.32F : 0.28F);
        float diveTarget = 0F;
        if (!minecraft.player.onGround() && visual.spec() != null && visual.spec().divingStrike()) {
            diveTarget = (float)Mth.clamp((-minecraft.player.getDeltaMovement().y - 0.15) / 1.15, 0.0, 1.0);
        }
        divePressure += (diveTarget - divePressure) * (diveTarget > divePressure ? 0.35F : 0.25F);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if(com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())return;
        if(com.codex.blacklight.client.camera.HydraCinematicCamera.active())return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || event.getCamera().getEntity() != minecraft.player) return;
        if (!com.codex.blacklight.mode.PrototypeModeSystem.isActive(minecraft.player)) return;
        if(com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView())return;
        float partial = (float)event.getPartialTick();
        var impact=com.codex.blacklight.client.camera.ContactCamera.rotation(minecraft.options.getCameraType().isFirstPerson());
        if (impact!=net.minecraft.world.phys.Vec3.ZERO) {
            event.setPitch(event.getPitch()+(float)impact.x);
            event.setYaw(event.getYaw()+(float)impact.y);
            event.setRoll(event.getRoll()+(float)impact.z);
        }
        float amplitude = Mth.lerp(partial, previousStrength, strength);
        float kick = Mth.lerp(partial, previousVerticalKick, verticalKick);
        // Keep authored impacts, wall motion and other mods' angles. Do not
        // continuously steer the first-person crosshair with the gait wave.
        float running = minecraft.options.getCameraType().isFirstPerson()
                ? 0F : Mth.lerp(partial, previousRunStrength, runStrength);
        float wall = Mth.lerp(partial, previousWallStrength, wallStrength);
        float charge = Mth.lerp(partial, previousChargeTension, chargeTension);
        float dive = Mth.lerp(partial, previousDivePressure, divePressure);
        if (amplitude < 0.001F && Math.abs(kick) < 0.001F && running < 0.001F && wall < 0.001F
                && charge < .001F && dive < .001F) return;
        float scale=minecraft.options.screenEffectScale().get().floatValue()*PresentationSettings.shake();
        if(scale<=0)return;
        amplitude*=scale;
        kick*=scale;
        running*=scale;
        wall*=scale;
        charge*=scale;
        dive*=scale;
        double time = phase + partial;
        double stride = (minecraft.player.tickCount + partial) * 1.08D;
        event.setPitch(event.getPitch() + kick
                + (float)Math.sin(time * 2.73D) * amplitude * 1.15F
                + (float)Math.sin(stride * 2.0D) * running * 0.34F
                + (float)Math.sin(stride * 2.4D) * wall * 0.42F
                + (float)Math.sin(stride * 5.6D) * charge * 0.18F
                + (float)Math.sin(stride * 4.8D) * dive * 0.24F);
        event.setYaw(event.getYaw() + (float)Math.cos(time * 2.11D) * amplitude * 0.54F
                + (float)Math.sin(stride) * running * 0.14F
                + (float)Math.cos(stride * 6.1D) * charge * 0.14F);
        event.setRoll(event.getRoll() + (float)Math.sin(time * 3.37D) * amplitude * 0.72F
                + (float)Math.cos(stride) * running * 0.68F
                + (float)Math.sin(stride * 1.2D) * wall * 0.92F
                + (float)Math.cos(stride * 3.9D) * dive * 0.32F);
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        if(!event.usedConfiguredFov()||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())return;
        if(com.codex.blacklight.client.camera.HydraCinematicCamera.active())return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || event.getCamera().getEntity() != minecraft.player
                ||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(minecraft.player)) return;
        if(com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView())return;
        float partial = (float)event.getPartialTick();
        float running = Mth.lerp(partial, previousRunStrength, runStrength);
        float wall = Mth.lerp(partial, previousWallStrength, wallStrength);
        float impulse = Mth.lerp(partial, previousFovImpulse, fovImpulse);
        float charge = Mth.lerp(partial, previousChargeTension, chargeTension);
        float dive = Mth.lerp(partial, previousDivePressure, divePressure);
        if (impulse < 0.001F && running < 0.001F
                && wall < 0.001F && charge < 0.001F && dive < 0.001F) return;
        double runFov = running * 4.5D;
        if (minecraft.options.getCameraType().isFirstPerson()) {
            runFov = minecraft.player.isUsingItem() || minecraft.player.isScoping() ? 0
                    : com.codex.blacklight.movement.SprintView.extraDegrees(running, MovementTuningSettings.fovBoost());
        }
        double offset=impulse * 1.65D + runFov + wall * 3.2D
                - charge * 2.4D + dive * 3.8D;
        event.setFOV(event.getFOV()+offset*PresentationSettings.fov()*minecraft.options.fovEffectScale().get());
    }

    private static void reset() {
        previousStrength = 0.0F;
        strength = 0.0F;
        fovImpulse = 0.0F;
        previousFovImpulse = 0.0F;
        previousVerticalKick = 0.0F;
        verticalKick = 0.0F;
        previousRunStrength = 0.0F;
        runStrength = 0.0F;
        previousWallStrength = 0.0F;
        wallStrength = 0.0F;
        ticksRemaining = 0;
        phase = 0;
        chargeTension = previousChargeTension = 0F;
        divePressure = previousDivePressure = 0F;
    }
}
