package com.codex.blacklight.animation;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.ClientMovementEvents;
import com.codex.blacklight.client.ClientWallMotion;
import com.codex.blacklight.client.PrototypeAnimationController;
import com.codex.blacklight.movement.*;
import com.codex.blacklight.network.NativeRootMotionPayload;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

/** Independent player clocks, action/locomotion arbitration and seekable preview. Never applies combat damage. */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class PlayerMotionController {
    private static final Map<LivingEntity, Runtime> STATES = new WeakHashMap<>();
    private static Object level;
    private static long lastRootTick = Long.MIN_VALUE, lastRootRevision = Long.MIN_VALUE;
    static final class Clock {
        String key;
        double at;
        float seconds;
        boolean paused, reverse;
        float time(double now) {
            // Render passes may ask for another partial tick in either order.
            // Sampling must never move the command's time origin or cursor.
            return paused ? seconds : Math.max(0,
                    seconds + (float)Math.max(0, now - at) / 20 * (reverse ? -1 : 1));
        }
        void commit(double now) {
            seconds=time(now);at=now;
        }
        boolean finished(double now,boolean looping,float duration) {
            float time=time(now);
            return !paused&&(reverse?time<=.0001F:!looping&&time>=duration);
        }
    }
    private static final class Runtime {
        Clock override, preview;
        long revision = -1, suppressedRevision = -1;
        long anchorRevision = Long.MIN_VALUE, anchorStarted; double anchorBias, anchorLast; long anchorNanos;
        float previousSpineStride, spineStride;
        float previousGroundLook, groundLook;
        String locomotion;
        LocomotionPhase phase;
        long diagnosticsAt=Long.MIN_VALUE;
        final LocomotionBlend gaitBlend = new LocomotionBlend();
        final com.codex.blacklight.client.animation.LocomotionDetail detail =
                new com.codex.blacklight.client.animation.LocomotionDetail();
        net.minecraft.world.phys.Vec3 committedPosition;
        final LocomotionClock gait=new LocomotionClock();
        final ChargePoseClock charge=new ChargePoseClock();
        final CombatPoseTransition combat=new CombatPoseTransition();
        final CommittedPoseInterval interval=new CommittedPoseInterval();
        final CombatFacingTransition facing=new CombatFacingTransition();
        BlacklightPose last,spineDrawFrom;
        String previousAction="";
        com.codex.blacklight.combat.WeaponMove lastWeaponMove;
    }
    private PlayerMotionController() {}
    public static BlacklightSkeleton skeleton() { return BlacklightSkeleton.get(); }
    private static Runtime state(LivingEntity player) { return STATES.computeIfAbsent(player, ignored -> new Runtime()); }
    /** Old LocalPlayer references can outlive capability invalidation during respawn. */
    private static boolean available(LivingEntity entity) {
        if (ModAttachments.available(entity)) return true;
        discard(entity);
        return false;
    }
    /** Retire only this controller's clocks; never read or revive the old entity's data. */
    public static void discard(LivingEntity entity) {
        if (entity != null) STATES.remove(entity);
    }
    private static double now(LivingEntity entity, float partial) { return entity.level().getGameTime() + (double)partial; }
    /**
     * Client clock for the synchronized action lease. Between server time packets the
     * client game time can run ahead of the server (lag spikes) or jump back; a short
     * clip whose server start already looks expired would then never be shown. The
     * clock is anchored at the tick the revision was first seen and kept continuous.
     */
    public static double actionTime(LivingEntity entity, float partial) {
        double raw = now(entity, partial);
        if (!entity.level().isClientSide || !available(entity)) return raw;
        var action = com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        var runtime = state(entity);
        if (runtime.anchorRevision != action.revision() || runtime.anchorStarted != action.started()) {
            runtime.anchorRevision = action.revision(); runtime.anchorStarted = action.started();
            double lead = raw - partial - action.started();
            runtime.anchorBias = action.clipId().isEmpty() || lead <= 3 ? 0 : lead;
        } else {
            double step = raw - runtime.anchorLast;
            double expected = (System.nanoTime() - runtime.anchorNanos) / 5.0E7;
            if (step < -1.5) runtime.anchorBias += step;
            else if (step > expected + 4) runtime.anchorBias += step - expected;
        }
        runtime.anchorLast = raw; runtime.anchorNanos = System.nanoTime();
        return raw - runtime.anchorBias;
    }
    private static void reconcileAction(LivingEntity entity,Runtime runtime) {
        long revision=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION).revision();
        if(runtime.revision!=revision){runtime.revision=revision;runtime.override=null;}
    }

    public static void request(LivingEntity player, PlayerAction action, float offset) { request(player, MotionLibrary.resolve(action), offset); }
    public static void request(LivingEntity player, String key, float offset) {
        if (!available(player)) return;
        key = MotionLibrary.canonical(key); MotionLibrary.clip(key);
        var runtime=state(player);reconcileAction(player,runtime);
        var action=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION);
        var weapon=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL);
        // A live weapon phase owns its clock even after the initial finite action
        // lease expires during pursuit, an airborne hold or a charged pose.
        if(key.equals(WeaponMotionClock.actionKey(weapon))
                ||key.equals(action.clipId())&&action.active(actionTime(player,0))) {
            runtime.suppressedRevision=-1;
            if(runtime.override!=null&&!key.equals(runtime.override.key))runtime.override=null;
            return;
        }
        var clock = new Clock(); clock.key = key; clock.at = now(player, 0); clock.seconds = Math.max(0, offset);
        runtime.override = clock; runtime.revision = action.revision();
    }
    public static boolean isPlaying(LivingEntity player, PlayerAction action) { return isPlaying(player, MotionLibrary.resolve(action)); }
    public static boolean isPlaying(LivingEntity player, String key) {
        if (!available(player)) return false;
        var runtime = state(player); var current = clockKey(player, runtime);
        return MotionLibrary.canonical(key).equals(current) && !ended(player);
    }
    private static String clockKey(LivingEntity player,Runtime runtime) {
        reconcileAction(player,runtime);
        if(runtime.preview!=null)return runtime.preview.key;
        if(runtime.override!=null)return runtime.override.key;
        var weapon=WeaponMotionClock.sample(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL),now(player,0));
        if(weapon!=null)return weapon.key();
        var action=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION);
        return action.revision()!=runtime.suppressedRevision&&action.active(actionTime(player,0))?action.clipId():runtime.locomotion;
    }
    public static float elapsed(LivingEntity player){return elapsed(player,0);}
    public static float elapsed(LivingEntity player,float partial) {
        if(!available(player))return 0;
        var runtime=state(player);reconcileAction(player,runtime);
        var clock=runtime.preview!=null?runtime.preview:runtime.override;
        if(clock!=null)return clock.time(now(player,partial));
        var weapon=WeaponMotionClock.sample(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL),now(player,partial));
        if(weapon!=null)return weapon.seconds();
        var action=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION);
        return action.revision()!=runtime.suppressedRevision&&action.active(actionTime(player,partial))
                ?action.seconds(actionTime(player,partial)):(float)runtime.gait.seconds(partial);
    }
    public static float duration(PlayerAction action) { return duration(MotionLibrary.resolve(action)); }
    public static float duration(String key) { return MotionLibrary.duration(key); }
    public static boolean ended(LivingEntity player) {
        if(!available(player))return true;
        var runtime=state(player);reconcileAction(player,runtime);
        var clock=runtime.preview!=null?runtime.preview:runtime.override;
        if(clock!=null){
            float time=clock.time(now(player,0));
            if(clock.paused)return false;
            return clock.reverse?time<=.0001F:!MotionLibrary.looping(clock.key)&&time>=duration(clock.key)-.0001F;
        }
        // A travel/landing/charge hold finishes when the authoritative visual is
        // cleared, rather than when its original one-shot animation lease elapsed.
        if(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL).spec()!=null)return false;
        String key=clockKey(player,runtime);
        return key==null||!MotionLibrary.looping(key)&&elapsed(player)>=duration(key)-.0001F;
    }
    private static Clock mutableClock(LivingEntity player) {
        var runtime=state(player);reconcileAction(player,runtime);
        if(runtime.preview!=null)return runtime.preview;
        if(runtime.override==null){
            String key=clockKey(player,runtime);if(key==null)key=PlayerStance.REST;
            float seconds=elapsed(player);
            var clock=new Clock();clock.key=key;clock.at=now(player,0);clock.seconds=seconds;
            runtime.override=clock;
        }
        return runtime.override;
    }
    public static void seek(LivingEntity player, float seconds) {
        if (!available(player)) return;
        if (!Float.isFinite(seconds)) throw new IllegalArgumentException("Non-finite seek time");
        var clock = mutableClock(player); clock.seconds = com.codex.blacklight.util.MathCompat.clamp(seconds, 0, duration(clock.key)); clock.at = now(player, 0);
    }
    public static void pause(LivingEntity player, boolean paused) {
        if (!available(player)) return;
        var clock = mutableClock(player); clock.commit(now(player, 0)); clock.paused = paused;
    }
    public static void reverse(LivingEntity player, boolean reversed) {
        if (!available(player)) return;
        var clock = mutableClock(player); clock.commit(now(player, 0)); clock.reverse = reversed;
    }
    public static void clear(LivingEntity player) {
        if (!available(player)) return;
        var runtime = state(player); runtime.override = null;
        runtime.suppressedRevision = com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION).revision();
    }
    public static void preview(LivingEntity player, String key, float seconds) {
        if (!available(player)) return;
        var clock = new Clock(); clock.key = MotionLibrary.canonical(key); clock.seconds = com.codex.blacklight.util.MathCompat.clamp(seconds, 0, duration(key));
        clock.at = now(player, 0); clock.paused = true; state(player).preview = clock;
    }
    /** Selected paused editor/QA clip; real movement has no preview key. */
    public static String previewKey(LivingEntity entity) {
        var runtime=available(entity)?STATES.get(entity):null;
        return runtime==null||runtime.preview==null?null:runtime.preview.key;
    }
    public static void seekPreview(LivingEntity player, float seconds) { if (available(player) && STATES.containsKey(player) && state(player).preview != null) seek(player, seconds); }
    public static void clearPreview(LivingEntity player) { if (player != null) { var runtime=STATES.get(player); if(runtime!=null)runtime.preview=null; } }

    private static BlacklightPose samplePose(String key, float time, boolean loop) {
        var pose = MotionLibrary.pose(key, time, loop);
        var action = key.equals("legacy_claw_groundspike")
                ? com.codex.blacklight.client.tuning.AnimationPoseSettings.Action.GROUND_SPIKE
                : key.equals("basic_jump_charge")
                ? com.codex.blacklight.client.tuning.AnimationPoseSettings.Action.CHARGED_JUMP : null;
        if (action != null) com.codex.blacklight.client.tuning.AnimationPoseSettings.apply(action, pose, time);
        return pose;
    }

    public static BlacklightPose pose(LivingEntity entity, float partial) {
        if(!available(entity))return new BlacklightPose();
        var runtime=state(entity);
        if(runtime.preview!=null)return utilityPose(entity,partial);
        var visual=ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL);
        if (entity.onGround() && !visual.charging()
                && com.codex.blacklight.combat.HammerQuakeContact.owns(visual.spec())) {
            var strike=WeaponMotionClock.sample(visual,now(entity,partial));
            if(strike.seconds()>=visual.spec().start/20F) {
                // The fist contact solver, hitstop and mesh must sample the same instant.
                // A cached pair of tick endpoints can still straddle the frame the server froze.
                var pose=samplePose(strike.key(),strike.seconds(),false);
                com.codex.blacklight.client.animation.NativeUtilityPose.apply(entity,pose,partial);
                pose=com.codex.blacklight.client.animation.SovereignFlightPose.apply(entity,pose,partial);
                return com.codex.blacklight.client.animation.DefenseImpactPose.apply(entity,pose,partial);
            }
        }
        var raw=runtime.interval.ready()?runtime.interval.sample(partial):utilityPose(entity,partial);
        return com.codex.blacklight.client.animation.DefenseImpactPose.apply(entity,runtime.combat.sample(raw,partial),partial);
    }
    /** Read the already committed distance-driven gait without action overlays. */
    public static BlacklightPose locomotionPose(LivingEntity entity,float partial) {
        if(!available(entity))return new BlacklightPose();
        return locomotion(entity,state(entity),now(entity,partial),partial);
    }
    /** Fade the neck constraint when feet lift or land, including externally forced hops. */
    public static float groundLook(LivingEntity entity,float partial) {
        var runtime=STATES.get(entity);
        if(runtime==null || runtime.gait.key()==null)return entity.onGround()?1F:0F;
        return net.minecraft.util.Mth.lerp(partial,runtime.previousGroundLook,runtime.groundLook);
    }
    public static float facing(LivingEntity entity,float partial) {
        if(!available(entity))return entity==null?0:net.minecraft.util.Mth.rotLerp(partial,entity.yBodyRotO,entity.yBodyRot);
        var facing=state(entity).facing;
        return facing.ready()?facing.sample(partial)
                :com.codex.blacklight.client.animation.BlacklightRenderPose.rawFacing(entity,partial);
    }
    private static BlacklightPose utilityPose(LivingEntity entity,float partial) {
        var pose=rawPose(entity,partial);
        com.codex.blacklight.client.animation.NativeUtilityPose.apply(entity,pose,partial);
        return com.codex.blacklight.client.animation.SovereignFlightPose.apply(entity,pose,partial);
    }
    private static BlacklightPose rawPose(LivingEntity entity, float partial) {
        var runtime = state(entity); double now = now(entity, partial);
        reconcileAction(entity,runtime);
        var action=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        BlacklightPose base = locomotion(entity, runtime, now, partial);
        if (runtime.preview != null) return samplePose(runtime.preview.key, runtime.preview.time(now), false);
        boolean shooting=action.clipId().startsWith("spines_")&&action.active(actionTime(entity,partial));
        if(shooting&&RooftopRig.groundShot(action.clipId())&&(!entity.onGround()
                ||runtime.phase!=null&&runtime.phase!=LocomotionPhase.IDLE&&!runtime.phase.isGroundMovement()))return base;
        if(shooting&&runtime.override!=null&&runtime.override.key.startsWith("basic_"))runtime.override=null;
        if(!shooting&&runtime.phase==LocomotionPhase.CHARGING&&com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL).spec()==null)
            return base;
        var visual=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL);
        var activeWeapon=visual.spec();
        // Cache the plate recovery with the actor itself. The transition to
        // walking must not blend from the unused floor-smash frame.
        if (!visual.charging() && com.codex.blacklight.combat.HullImpact.brace(activeWeapon)) {
            var braced=com.codex.blacklight.client.animation.HammerPlatePose.adjust(entity,visual,partial,base);
            if (braced!=null) return braced;
        }
        if(activeWeapon!=null&&(activeWeapon.id.startsWith("dev_")||activeWeapon==com.codex.blacklight.combat.WeaponMove.BULLETDIVE_DROP))
            runtime.override=null; // The synchronized skill owns airborne holds and aim blending.
        if (runtime.override != null) {
            var clock = runtime.override;
            float time = clock.time(now);
            // An end sample does not retire the clock: another pass can ask for
            // an earlier partial in this same interval. Retirement owns a tick.
            if (!clock.finished(now,MotionLibrary.looping(clock.key),duration(clock.key))) {
                var sampled=samplePose(clock.key,time,MotionLibrary.looping(clock.key));
                if(LandingMotionPolicy.isLanding(clock.key)){
                    if(!entity.onGround())return base;
                    NativeLandingPose.stripHorizontalRoot(sampled);
                    if(movingGrounded(entity,runtime)&&LandingMotionPolicy.permitsStride(clock.key,time))
                        return NativeLandingPose.blendUpper(base,sampled,LandingMotionPolicy.movingCushionWeight(time));
                }
                return sampled;
            }
        }
        var weapon=WeaponMotionClock.sample(com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL),now);
        if(weapon!=null){
            var sampled=samplePose(weapon.key(),weapon.seconds(),weapon.looping());
            var dev=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.DEVASTATOR_VISUAL);
            if(dev.kind()==2&&!com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL).charging()){
                // The decoded vertical-aim track supplies actual up/down clips.
                // Blend their source poses using the authoritative release ray.
                var direction=dev.direction();
                float weight=(float)com.codex.blacklight.util.MathCompat.clamp(Math.abs(Math.atan2(direction.y,direction.horizontalDistance()))/(Math.PI/2),0,1);
                String variant=weapon.key()+(direction.y>=0?"_aim_up":"_aim_down");
                if(weight>.001F&&MotionLibrary.find(variant).isPresent())
                    sampled=BlacklightPose.interpolatePose(sampled,samplePose(variant,weapon.seconds(),false),weight);
            }
            return SourceClawRecovery.apply(weapon.key(),weapon.seconds(),sampled);
        }
        double actionNow = actionTime(entity, partial);
        if (action.revision() != runtime.suppressedRevision && action.active(actionNow)
                && !isLocomotionAction(action.clipId())) {
            float actionSeconds=action.seconds(actionNow);
            float poseSeconds=actionSeconds;
            if(action.heldTime()>=0&&action.clipId().startsWith("spines_air_")&&action.clipId().endsWith("_draw")){
                double heldTicks=Math.max(0,actionNow-action.started());
                poseSeconds=.5F+(float)(heldTicks%10)/20;
            }
            if(LandingMotionPolicy.ROLL.equals(action.clipId())){
                if(!entity.onGround())return base;
                float u=actionSeconds/LandingMotionPolicy.ROLL_SECONDS;
                var roll=samplePose("basic_dodge_roll",u*MotionLibrary.duration("basic_dodge_roll"),false);
                NativeLandingPose.stripHorizontalRoot(roll);
                float blend=LandingMotionPolicy.rollBlend(actionSeconds);
                if(u>.78F){
                    var running=NativeLandingPose.blendUpper(base,roll,1);
                    roll=BlacklightPose.interpolatePose(roll,running,Math.min(1,(u-.78F)/.20F));
                }
                return BlacklightPose.interpolatePose(base,roll,blend);
            }
            var sampled=samplePose(action.clipId(),poseSeconds,action.looping());
            if(action.clipId().startsWith("spines_light")){
                if(runtime.spineDrawFrom!=null&&actionSeconds<.10F)
                    sampled=BlacklightPose.interpolatePose(runtime.spineDrawFrom,sampled,actionSeconds/.10F);
                if(action.clipId().contains("_flight_")){
                    if(entity.onGround())return NativeLandingPose.blendUpper(base,sampled,1);
                    float envelope=net.minecraft.util.Mth.clamp(Math.min(actionSeconds/.10F,(action.duration()-actionSeconds)/.16F),0,1);
                    return BlacklightPose.interpolatePose(base,sampled,envelope);
                }
                return !entity.onGround()?NativeLandingPose.blendUpper(base,sampled,1):scapulaStride(entity,partial,base,sampled);
            }
            if(action.clipId().startsWith("spines_ground")||action.clipId().startsWith("spines_air")){
                if(runtime.spineDrawFrom!=null&&action.clipId().equals(runtime.previousAction)&&actionSeconds<.10F)
                    sampled=BlacklightPose.interpolatePose(runtime.spineDrawFrom,sampled,actionSeconds/.10F);
                if(action.clipId().startsWith("spines_ground"))return entity.onGround()?scapulaStride(entity,partial,base,sampled):base;
                if(!action.clipId().endsWith("_draw")){
                    float exit=net.minecraft.util.Mth.clamp((action.duration()-actionSeconds)/.16F,0,1);
                    return BlacklightPose.interpolatePose(base,sampled,exit);
                }
                return NativeLandingPose.blendUpper(base,sampled,ScapulaVolley.ease(actionSeconds/.12F));
            }
            if(action.clipId().startsWith("spines_scapula_land")&&!entity.onGround())return base;
            if(action.clipId().equals("basic_dodge_roll")){
                NativeLandingPose.stripHorizontalRoot(sampled);
                float enter=net.minecraft.util.Mth.clamp(actionSeconds/.1F,0,1),exit=net.minecraft.util.Mth.clamp((action.duration()-actionSeconds)/.2F,0,1);
                if(entity.onGround()&&actionSeconds>.7F)
                    return NativeLandingPose.blendUpper(base,sampled,Math.min(enter,exit));
                return BlacklightPose.interpolatePose(base,sampled,Math.min(enter,exit));
            }
            if(LandingMotionPolicy.isLanding(action.clipId())) {
                // An old landing packet cannot plant a character who has jumped again.
                if(!entity.onGround())return base;
                NativeLandingPose.stripHorizontalRoot(sampled);
                if(movingGrounded(entity,runtime)&&LandingMotionPolicy.permitsStride(action.clipId(),actionSeconds))
                    return NativeLandingPose.blendUpper(base,sampled,LandingMotionPolicy.movingCushionWeight(actionSeconds)
                            *com.codex.blacklight.util.MathCompat.clamp((float)((actionNow-action.started())/20/Math.max(.001,action.transition())),0,1));
            }
            boolean legacyClawCombo=action.clipId().equals("legacy_claw_auto1")||action.clipId().equals("legacy_claw_auto2")||action.clipId().equals("legacy_claw_auto3");
            if(legacyClawCombo&&sampled.hasTransform("Root")) {
                // Authoritative entity Coord supplies the horizontal lunge once.
                // The visual root may still carry the authored crouch and rotation.
                sampled.get("Root").translation().x=0;sampled.get("Root").translation().z=0;
            }
            boolean walking=entity.getDeltaMovement().horizontalDistance()>.018
                    ||PrototypeAnimationController.phaseFor(entity).isGroundMovement();
            if((action.clipId().equals("transform_claws")||legacyClawCombo)&&entity.onGround()&&walking) {
                var upper=base.copy();
                if(legacyClawCombo&&sampled.hasTransform("Root"))upper.getJointTransformData().put("Root",sampled.get("Root").copy());
                for(String joint:new String[]{"Torso","Chest","Head","Shoulder_R","Arm_R","Elbow_R","Hand_R","Tool_R","Shoulder_L","Arm_L","Elbow_L","Hand_L","Tool_L"})
                    if(sampled.hasTransform(joint))upper.getJointTransformData().put(joint,sampled.get(joint).copy());
                sampled=upper;
            }
            float blend = com.codex.blacklight.util.MathCompat.clamp((float)((actionNow - action.started()) / 20 / Math.max(.001, action.transition())), 0, 1);
            return action.clipId().startsWith("legacy_claw_") ? sampled : BlacklightPose.interpolatePose(base, sampled, blend);
        }
        return base;
    }
    private static BlacklightPose scapulaStride(LivingEntity entity,float partial,BlacklightPose base,BlacklightPose shot){
        float weight=spineStride(entity,partial);
        if(weight<=0)return shot;
        var walkingShot=NativeLandingPose.blendUpper(base,shot,1);
        return weight>=1?walkingShot:BlacklightPose.interpolatePose(shot,walkingShot,weight);
    }
    private static boolean movingGrounded(LivingEntity entity,Runtime runtime) {
        return entity.onGround()&&(runtime.phase!=null&&runtime.phase.isGroundMovement()
                ||entity.getDeltaMovement().horizontalDistance()>.018
                ||LocomotionVisualState.get(entity.getId()).speed()>.018);
    }
    static boolean isLocomotionAction(String key) {
        return key.startsWith("basic_") && !key.equals("basic_dodge_roll") && !key.equals("basic_jump_charge") && !key.startsWith("basic_land_") && !key.startsWith("basic_air_dash");
    }
    /** Reduce the double session clock before converting to the float clip API. */
    static float loopSampleTime(double seconds,float duration) {
        return duration<=0?0:(float)(Math.max(0,seconds)%duration);
    }
    private static void commitLocomotion(LivingEntity entity,Runtime runtime) {
        reconcileAction(entity,runtime);
        if(runtime.override!=null) {
            var clock=runtime.override;
            if(clock.finished(now(entity,0),MotionLibrary.looping(clock.key),duration(clock.key)))runtime.override=null;
        }
        // World time can be corrected backwards by a server time packet. Entity
        // ticks own local interpolation; a time correction must not freeze gait.
        long tick=entity.tickCount;
        if(runtime.gait.key()!=null&&tick<=runtime.gait.tick())return;
        runtime.charge.commit(entity==Minecraft.getInstance().player?ClientMovementEvents.visualJumpCharge()
                :com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.JUMP_CHARGE),MovementTuningSettings.jumpChargeTicks());
        float groundLook=entity.onGround()?1F:0F;
        runtime.previousGroundLook=runtime.gait.key()==null?groundLook:runtime.groundLook;
        runtime.groundLook=net.minecraft.util.Mth.approach(runtime.previousGroundLook,groundLook,.22F);
        var velocity=entity.getDeltaMovement();
        var travel=runtime.committedPosition==null?net.minecraft.world.phys.Vec3.ZERO:entity.position().subtract(runtime.committedPosition);
        // Teleports and large corrections do not become an authored foot cycle.
        if(travel.length()>Math.max(4,velocity.length()*3+1)){
            travel=net.minecraft.world.phys.Vec3.ZERO;
            runtime.detail.resetInertia();
        }
        runtime.committedPosition=entity.position();
        double ticks=runtime.gait.key()==null?1:Math.max(1,tick-runtime.gait.tick());
        double distance=travel.horizontalDistance();
        String key=PlayerStance.REST;boolean ground=false;
        double speed=distance/ticks;
        WallTraversal.Mode wall=WallTraversal.Mode.NONE;
        LocomotionPhase phase=LocomotionPhase.IDLE;
        if(entity instanceof AbstractClientPlayer player) {
            phase=PrototypeAnimationController.phaseFor(player);
            if(!com.codex.blacklight.mode.PrototypeModeSystem.isActive(player))
                phase=entity.onGround()?(speed>.018?player.isSprinting()?LocomotionPhase.RUN:LocomotionPhase.WALK:LocomotionPhase.IDLE)
                        :velocity.y>.035?LocomotionPhase.RISE:LocomotionPhase.FALL;
            var snapshot=LocomotionVisualState.get(entity.getId());
            if(runtime.gait.key()==null)speed=Math.max(velocity.horizontalDistance(),Math.max(0,snapshot.speed()));
            runtime.previousSpineStride=runtime.spineStride;
            boolean backspines=ModAttachments.getData(player,ModAttachments.PLAYER_STATE).getActivePower()==com.codex.blacklight.power.PowerForm.BACKSPINES;
            boolean grounded=entity.onGround()&&!entity.isPassenger();
            // Local recoil also moves the entity. Only player-driven travel should replace the recoil step.
            boolean stepping=!(player instanceof net.minecraft.client.player.LocalPlayer local)
                    ||Math.abs(local.input.forwardImpulse)+Math.abs(local.input.leftImpulse)>.01F;
            float desired=grounded&&stepping&&backspines?net.minecraft.util.Mth.clamp((float)((speed-.002)/.045),0,1):0;
            runtime.spineStride=net.minecraft.util.Mth.approach(runtime.spineStride,desired,.32F);
            if(backspines&&grounded&&stepping&&speed>.012&&phase==LocomotionPhase.IDLE)
                phase=player.isSprinting()?LocomotionPhase.RUN:LocomotionPhase.WALK;
            wall=ClientWallMotion.modeFor(player);
            double right=TraversalMotionSelector.rightward(velocity.x,velocity.z,entity.yBodyRot);
            var surface=WallPoseState.get(entity);
            if(surface!=null)right=velocity.x*surface.normalZ()-velocity.z*surface.normalX();
            if(wall!=WallTraversal.Mode.NONE) {
                double traveledRight=surface==null?TraversalMotionSelector.rightward(travel.x,travel.z,entity.yBodyRot)
                        :travel.x*surface.normalZ()-travel.z*surface.normalX();
                distance=Math.hypot(travel.y,traveledRight);
                speed=distance/ticks;
                if(distance>1e-8){right=traveledRight/ticks;velocity=new net.minecraft.world.phys.Vec3(velocity.x,travel.y/ticks,velocity.z);}
                key=switch(wall) {
                    case RUN,CLIMB -> TraversalMotionSelector.wall(wall==WallTraversal.Mode.RUN,velocity.y,right);
                    case CLING -> "basic_wall_cling";case LEAP -> "basic_wall_leap";case MANTLE -> "basic_wall_mantle";
                    case VAULT -> "basic_wall_vault";case TOP -> "basic_wall_top";case PARKOUR -> "basic_parkour_small";
                    default -> "basic_fall";
                };
            } else if(!entity.onGround()&&com.codex.blacklight.movement.GlideWindow.active(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.GLIDE_UNTIL), entity.level().getGameTime())) {
                double yaw=Math.toRadians(entity.yBodyRot);
                key=TraversalMotionSelector.glide(-velocity.x*Math.sin(yaw)+velocity.z*Math.cos(yaw),right);
            } else {
                var currentAction=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
                if(entity.onGround()&&speed>.018&&phase.isLanding()
                        &&LandingMotionPolicy.permitsStride(currentAction.clipId(),currentAction.seconds(actionTime(entity,0))))
                    phase=snapshot.sprint()||player.isSprinting()||speed>=PrototypeLocomotion.WALK_VISUAL_MAX?LocomotionPhase.RUN:LocomotionPhase.WALK;
                ground=phase.isGroundMovement();
                key=ground?TraversalMotionSelector.stableGround(phase,snapshot.sprint(),speed,runtime.locomotion)
                        :switch(phase) {
                            case CHARGING -> "basic_jump_charge";
                            // A rising one-shot chooses its identity once. Decelerating
                            // vertical speed must not restart it as another jump clip.
                            case JUMP_LAUNCH,RISE -> runtime.phase==phase&&runtime.locomotion!=null
                                    &&runtime.locomotion.startsWith("basic_jump_")?runtime.locomotion
                                    :speed>.3?"basic_jump_running":velocity.y<.8?"basic_jump_tactical":"basic_jump_rise";
                            case FALL -> "basic_fall";case LAND_LIGHT -> "basic_land_light";
                            case LAND_HEAVY -> "basic_land_heavy";case LAND_DEVASTATING -> "basic_land_devastating";
                            default -> PlayerStance.REST;
                        };
            }
        }
        boolean groundContactStride=ground&&runtime.phase!=null
                &&(runtime.phase==LocomotionPhase.FALL||runtime.phase==LocomotionPhase.RISE
                ||runtime.phase==LocomotionPhase.JUMP_LAUNCH||runtime.phase.isLanding());
        runtime.phase=phase;
        boolean sameFamily=ground||runtime.locomotion!=null&&(key.startsWith("basic_wall_run")&&runtime.locomotion.startsWith("basic_wall_run")
                ||key.startsWith("basic_wall_climb")&&runtime.locomotion.startsWith("basic_wall_climb")
                ||key.startsWith("basic_glide")&&runtime.locomotion.startsWith("basic_glide"));
        double nominal=MotionLibrary.nominalSpeed(key)*entity.getScale();
        boolean armored=entity instanceof net.minecraft.world.entity.player.Player p
                &&com.codex.blacklight.power.UtilityPowerSystem.active(p,com.codex.blacklight.power.PowerForm.ARMOR);
        nominal=GroundGaitPose.nominal(key,nominal,entity.getScale(),armored);
        runtime.gait.commit(tick,key,duration(key),MotionLibrary.looping(key),sameFamily,distance,nominal,GroundGaitPose.rateLimit(key,armored));
        runtime.gaitBlend.commit(tick,key,runningGuard(entity),groundContactStride,runtime.last);
        runtime.locomotion=key;
        if (entity instanceof AbstractClientPlayer)
            com.codex.blacklight.client.animation.ParkourHands.commit(entity,wall==WallTraversal.Mode.PARKOUR);
        runtime.last=renderLocomotion(entity,runtime,1);
        if (entity instanceof AbstractClientPlayer player)
            runtime.detail.commit(player,key,travel,runtime.last);
        if(Boolean.getBoolean("blacklight.test.motionDiagnostics")&&entity==Minecraft.getInstance().player
                &&(runtime.diagnosticsAt==Long.MIN_VALUE||tick-runtime.diagnosticsAt>=20)) {
            runtime.diagnosticsAt=tick;
            double cadence=nominal>0?Math.min(8,speed/nominal):1;
            BlacklightNeoMod.LOGGER.info("Native committed motion phase={} key={} wall={} time={} distance={} speed={} nominal={} cadence={} action={} weapon={}",
                    phase,key,wall,runtime.gait.current(),distance,speed,nominal,cadence,
                    com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION).clipId(),com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL).move());
        }
    }
    private static BlacklightPose locomotion(LivingEntity entity,Runtime runtime,double now,float partial) {
        if(runtime.gait.key()==null) {
            // Initial rendering can precede the first client tick. Establish one
            // idle interval; subsequent render passes cannot advance or reroute it.
            runtime.gait.commit(entity.tickCount,PlayerStance.REST,duration(PlayerStance.REST),true,false,0,0);
            runtime.locomotion=PlayerStance.REST;runtime.committedPosition=entity.position();
        }
        var pose=renderLocomotion(entity,runtime,partial);
        if (entity instanceof AbstractClientPlayer && runtime.preview==null)
            runtime.detail.apply(skeleton(),pose,partial,entity.getId());
        return pose;
    }
    public static com.codex.blacklight.client.animation.TravelInertia.Frame inertia(LivingEntity entity,float partial){
        var runtime=STATES.get(entity);
        return runtime==null?com.codex.blacklight.client.animation.TravelInertia.Frame.REST:runtime.detail.inertia(partial);
    }
    public static float spineStride(LivingEntity entity,float partial) {
        var runtime=state(entity);
        return net.minecraft.util.Mth.lerp(partial,runtime.previousSpineStride,runtime.spineStride);
    }

    private static BlacklightPose renderLocomotion(LivingEntity entity,Runtime runtime,float partial) {
        String key=runtime.gait.key();
        boolean looping=runtime.gait.looping();
        float clipDuration=runtime.gait.duration();
        float time=runtime.gait.sampleTime(partial);
        // A low vault crosses in roughly 6 ticks; use the push and recovery
        // portions of the authored clip while the motor still owns traversal.
        if (key.equals("basic_parkour_small"))
            time=clipDuration*Math.min(1,time*20/6.5F);
        if (key.equals("basic_jump_charge")) {
            time = duration(key)*runtime.charge.ratio(partial,MovementTuningSettings.jumpChargeTicks());

        }
        var pose=looping ? LocomotionBlend.loop(key,time,clipDuration) : samplePose(key,time,false);
        if(!looping && (runtime.phase==LocomotionPhase.RISE||runtime.phase==LocomotionPhase.JUMP_LAUNCH)
                &&runtime.gait.seconds(partial)>clipDuration) {
            float age=(float)(runtime.gait.seconds(partial)-clipDuration);
            var airborne=LocomotionBlend.loop("basic_fall",age,duration("basic_fall"));
            pose=BlacklightPose.interpolatePose(pose,airborne,com.codex.blacklight.util.MathCompat.clamp(age/.16F,0,1));
        }
        boolean armored=entity instanceof net.minecraft.world.entity.player.Player p
                &&com.codex.blacklight.power.UtilityPowerSystem.active(p,com.codex.blacklight.power.PowerForm.ARMOR);
        GroundGaitPose.apply(pose,key,armored);
        if(clipDuration>.001F && entity instanceof AbstractClientPlayer)
            com.codex.blacklight.client.animation.OpenMotion.locomotion(pose,key,time/clipDuration,armored);
        return runtime.gaitBlend.apply(pose,key,time,clipDuration,runtime.gait.tick(),partial);
    }
    private static String runningGuard(LivingEntity entity){
        if(!(entity instanceof net.minecraft.world.entity.player.Player player))return null;
        var power=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE).getActivePower();
        return PlayerStance.runningGrip(power);
    }
    private record WeaponPoseIdentity(int move,long started,String key) {}
    private record LegacyPoseIdentity(long revision,String key) {}
    private static void commitCombat(LivingEntity entity,Runtime runtime) {
        var visual=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.WEAPON_VISUAL);
        var sample=WeaponMotionClock.sample(visual,now(entity,0));
        var move=visual.spec();
        if(sample!=null&&move!=null)runtime.lastWeaponMove=move;
        Object identity=sample==null?null:new WeaponPoseIdentity(visual.move(),visual.started(),sample.key());
        double exitBlend=2.4;
        if(sample==null&&runtime.lastWeaponMove!=null){
            boolean moving=movingGrounded(entity,runtime);
            exitBlend=switch(runtime.lastWeaponMove.form){
                case HAMMERFISTS -> moving?3.4:4.6;
                case BLADE,WHIPFIST -> moving?3.0:3.8;
                default -> moving?2.6:3.2;
            };
        }
        double transition=sample==null?exitBlend:Math.max(1,MotionLibrary.transition(sample.key())*20);
        var action=com.codex.blacklight.registry.ModAttachments.getData(entity,ModAttachments.PLAYER_ACTION);
        if(sample==null&&action.revision()!=runtime.suppressedRevision&&action.active(actionTime(entity,0))
                &&action.clipId().startsWith("legacy_claw_")) {
            runtime.lastWeaponMove=null;
            identity=new LegacyPoseIdentity(action.revision(),action.clipId());
            transition=Math.max(1,action.transition()*20);
        }
        runtime.facing.commit(identity,entity.tickCount,
                com.codex.blacklight.client.animation.BlacklightRenderPose.rawFacing(entity,0),
                com.codex.blacklight.client.animation.BlacklightRenderPose.rawFacing(entity,1),transition);
        String next=action.clipId();
        if(!next.equals(runtime.previousAction)){
            // A buffered heavy may arrive on any recovery frame. Carry that actual
            // visible pose into the draw before the foot plant, without delaying release.
            boolean spineEntry=next.endsWith("_draw")||runtime.previousAction.startsWith("spines_")
                    &&(next.startsWith("spines_light")||next.startsWith("spines_air_")||next.endsWith("_throw"));
            runtime.spineDrawFrom=next.startsWith("spines_")&&spineEntry&&runtime.interval.ready()
                    ?runtime.interval.sample(1):null;
            runtime.previousAction=next;
        }
        runtime.interval.commit(entity.tickCount,partial->utilityPose(entity,(float)partial));
        runtime.combat.commit(identity,entity.tickCount,runtime.combat.needsInitial(identity) ? renderLocomotion(entity,runtime,0) : null,runtime.interval.sample(1),transition);
    }
    public static void acceptRootMotion(NativeRootMotionPayload packet) {
        var minecraft = Minecraft.getInstance(); var player = minecraft.player;
        if (!available(player) || packet.gameTime() < lastRootTick || packet.gameTime() == lastRootTick && packet.revision() <= lastRootRevision) return;
        if (packet.revision() < com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION).revision()) return;
        lastRootTick = packet.gameTime(); lastRootRevision = packet.revision();
        // Keep previous-tick coordinates for render interpolation and preserve the player's freely moving view.
        player.setPos(packet.x(), packet.y(), packet.z());
        com.codex.blacklight.client.ClientDevastatorMovement.acceptRoot(player);
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void tick(ClientTickEvent event) {if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var current = Minecraft.getInstance().level;
        if (level != current) { STATES.clear(); level = current; lastRootTick = Long.MIN_VALUE; lastRootRevision = Long.MIN_VALUE; }
        STATES.keySet().removeIf(entity -> !ModAttachments.available(entity) || entity.level() != current);
        if(current==null)return;
        // Input prediction and phase snapshots run at normal priority. Commit the
        // resulting displacement once, after them, before any renderer queries it.
        for(var player:current.players())if(available(player)){commitLocomotion(player,state(player));commitCombat(player,state(player));}
        for(var entity:java.util.List.copyOf(STATES.keySet()))
            if(!(entity instanceof AbstractClientPlayer)){commitLocomotion(entity,state(entity));commitCombat(entity,state(entity));}
    }
}
