package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;
import com.codex.blacklight.animation.BlacklightPose;

/** Both participants sample the same synchronized server phase, including the controlling player. */
public final class NativeConsumePose {
    private NativeConsumePose() {}
    private static final java.util.Map<LivingEntity,CarryBlend> CARRY_BLEND=new java.util.WeakHashMap<>();
    private static final class CarryBlend {
        String key="";
        long changed, seen=Long.MIN_VALUE;
        int stage,owner;
        long started;
        BlacklightPose from,last;
    }
    private static final java.util.Map<LivingEntity,CarryBlend> ACTOR_BLEND=new java.util.WeakHashMap<>();
    private static float ease(float t) {
        t=net.minecraft.util.Mth.clamp(t,0,1);
        return t*t*(3-2*t);
    }
    // Hold locomotion and the victim's paired capture/consume sample. Never
    // interpolate from an offscreen scene or from a previous carrier.
    private static BlacklightPose blendCarry(LivingEntity entity,ConsumeVisual visual,String key,BlacklightPose pose,float partial){
        int stage=visual.stage();
        boolean victim=entity.getId()!=visual.consumerId();
        if(!ConsumeVisual.holding(stage) && stage!=ConsumeVisual.THROW
                && !(victim && (stage==ConsumeVisual.CAPTURE || stage==ConsumeVisual.CONSUME || stage==ConsumeVisual.AIR_THROW))){
            CARRY_BLEND.remove(entity);return pose;
        }
        var blend=CARRY_BLEND.computeIfAbsent(entity,ignored->new CarryBlend());
        long now=entity.level().getGameTime();
        String identity=visual.consumerId()+":"+visual.started()+":"+key;
        if(!blend.key.equals(identity)){
            blend.key=identity;blend.changed=now;
            blend.from=blend.seen>=now-2 && blend.owner==visual.consumerId()?blend.last:null;
        }
        if(blend.from!=null){
            if(now-blend.changed>=3)blend.from=null;
            else pose=BlacklightPose.interpolatePose(blend.from,pose,ease((now-blend.changed+partial)/3F));
        }
        blend.seen=now;blend.owner=visual.consumerId();blend.last=pose.copy();
        return pose;
    }

    /** Blend from the actual last presented actor pose across adjacent scenes.
     * This keeps the shoulder in motion across consume -> grab -> consume. */
    private static BlacklightPose handoff(LivingEntity actor,ConsumeVisual visual,BlacklightPose normal,float weight) {
        int stage=visual.stage();
        if(stage!=ConsumeVisual.CAPTURE && stage!=ConsumeVisual.CONSUME && !ConsumeVisual.carrying(stage)){
            ACTOR_BLEND.remove(actor);return normal;
        }
        var state=ACTOR_BLEND.computeIfAbsent(actor,ignored->new CarryBlend());
        long now=actor.level().getGameTime();
        if(state.stage!=stage || state.started!=visual.started()){
            state.from=state.seen>=now-2?state.last:null;
            state.stage=stage;state.started=visual.started();
        }
        if(weight>=1)state.from=null;
        state.seen=now;
        // The renderer owns a new pose for every sample. Keep its final fitted
        // joints instead of allocating a second copy for each render pass.
        state.last=normal;
        return state.from!=null?state.from:normal;
    }
    /** First-person wounds use the same pose even when the actor mesh is culled. */
    public static BlacklightPose mountedActor(LivingEntity actor, LivingEntity victim, ConsumeVisual scene, float partial) {
        if (scene.stage() == ConsumeVisual.HUNTER_CONSUME) {
            return HunterPairPose.actor(actor, victim, scene, partial);
        }
        if (scene.stage() == ConsumeVisual.MOUNT_CONSUME && HeavyConsume.braced(victim)) {
            return BracedConsumePose.sample(actor, victim, scene, partial);
        }
        return sample(actor, scene, "actor", partial);
    }

    public static BlacklightPose sample(LivingEntity entity,ConsumeVisual visual,String role,float partial) {
        if (role.equals("actor") && visual.heavyMove() != com.codex.blacklight.combat.HeavyConsumeMove.ORIGINAL)
            return HeavyPairPose.sample(entity, null, visual, partial);
        boolean paired = role.equals("victim") ? GrappleMotion.pairedReceiver(visual) : GrappleMotion.active(visual);
        if(!visual.consuming()&&!paired)return null;
        var form=PowerForm.values()[net.minecraft.util.Mth.clamp(visual.form(),0,PowerForm.values().length-1)];
        boolean mounted=ConsumeSequence.mountedStage(visual.stage());
        String type=GrappleMotion.sceneKey(entity,visual);
        String key="consume_"+type+"_"+role;
        var accessor=MotionLibrary.find(key).orElse(null);
        if(accessor==null)return null;
        var clip=accessor;
        float time=visual.stage()==ConsumeVisual.HUNTER_CONSUME
                ?Math.min(HunterConsume.seconds(visual,entity.level().getGameTime(),partial),Math.max(0,clip.duration()-.001F))
                :(role.equals("victim")?GrappleMotion.receiverProgress(entity,visual,partial):GrappleMotion.sceneProgress(entity,visual,partial))*Math.max(0,clip.duration()-.001F);
        if(visual.consuming() && role.equals("actor") && form==PowerForm.NONE && visual.variant()==ConsumeVariant.BEATDOWN){
            var scene=ConsumeReceiverScene.profile(form,false,visual.variant());
            float follow=scene.hitSeconds().get(scene.hitSeconds().size()-1)+.12F;
            float consumed=ConsumeReceiverScene.absorptionSeconds(form,visual.variant());
            // Hold the follow-through while the tendrils are carrying the body.
            // Rejoin the original recovery smoothly as the material disappears.
            if(time>follow && time<scene.finishSeconds()){
                float release=RagdollDrive.smooth((time-consumed)/(scene.finishSeconds()-consumed));
                time=follow+(time-follow)*release;
            }
        }
        if (visual.stage()!=ConsumeVisual.HUNTER_CONSUME) time=com.codex.blacklight.client.renderer.ConsumeImpactResponse.poseSeconds(entity,visual,partial,time);
        BlacklightPose copy=new BlacklightPose();MotionLibrary.pose(key,time,false).getJointTransformData().forEach((name,transform)->copy.getJointTransformData().put(name,transform.copy()));
        if(mounted&&role.equals("victim")){
            // A giant reacts at the contact site; a small receiver's whole-body toss must not tow it.
            copy.getJointTransformData().forEach((name,transform)->{
                transform.translation().set(0,0,0);
                float weight=name.equals("Head")?.8F:name.startsWith("Arm")||name.startsWith("Hand")?.55F:.4F;
                transform.rotation().set(new org.joml.Quaternionf().slerp(transform.rotation(),weight));
            });
            for(String joint:new String[]{"Root","Thigh_L","Thigh_R","Leg_L","Leg_R","Knee_L","Knee_R"})copy.orElseEmpty(joint).rotation().identity();
        }
        if(visual.stage()!=ConsumeVisual.HUNTER_CONSUME && role.equals("actor"))com.codex.blacklight.client.renderer.ConsumeBodyImpact.actor(entity,visual,copy,partial);
        return blendCarry(entity,visual,key,copy,partial);
    }
    public static boolean actor(LivingEntity entity,BlacklightPose pose,float partial) {
        if(recovery(entity,pose,partial,false))return true;
        int stage=com.codex.blacklight.registry.ModAttachments.getData(entity, ModAttachments.GRAB_STAGE);
        if(stage!=ConsumeVisual.CONSUME&&stage!=ConsumeVisual.CAPTURE&&stage!=ConsumeVisual.HOLD&&stage!=ConsumeVisual.AIR_HOLD&&stage!=ConsumeVisual.AIR_THROW&&stage!=ConsumeVisual.GRAB_ATTACK&&!ConsumeSequence.mountedStage(stage))return false;
        var victims=entity.level().getEntitiesOfClass(LivingEntity.class,entity.getBoundingBox().inflate(18),e->com.codex.blacklight.registry.ModAttachments.getData(e, ModAttachments.CONSUME_VISUAL).drivesActor(entity.getId()));
        // The victim scene may clear one packet before CONSUMING/GRAB_STAGE; keep sampling the recovery copy.
        if(victims.isEmpty())return recovery(entity,pose,partial,true);
        var visual=com.codex.blacklight.registry.ModAttachments.getData(victims.get(0), ModAttachments.CONSUME_VISUAL);
        if(GrappleMotion.greeneGrip(victims.get(0),visual))return false;
        if (visual.stage()!=ConsumeVisual.HUNTER_CONSUME && ConsumeSequence.mountedStage(visual.stage()) && HeavyConsume.grounded(victims.get(0))) {
            BracedConsumePose.apply(entity, victims.get(0), visual, pose, partial);
            return true;
        }
        if(stage==ConsumeVisual.MOUNT||stage==ConsumeVisual.MOUNT_HOLD) {
            float age=entity.level().getGameTime()-visual.started()+partial;
            float stroke=stage==ConsumeVisual.MOUNT?(float)Math.sin(age*.55F)*.32F:0;
            float counter=stage==ConsumeVisual.MOUNT_HOLD?(float)Math.sin(age*.42F):0F;
            float sway=stage==ConsumeVisual.MOUNT_HOLD?(float)Math.sin(age*.67F+.9F):0F;
            float grip=stage==ConsumeVisual.MOUNT_HOLD?counter*.18F:0F;
            for(String joint:new String[]{"Root","Torso","Chest","Head","Arm_L","Arm_R","Hand_L","Hand_R","Thigh_L","Thigh_R","Leg_L","Leg_R"})
                pose.orElseEmpty(joint).rotation().identity();
            pose.orElseEmpty("Torso").rotation().rotationXYZ(-counter*.10F,sway*.12F,-sway*.16F);
            pose.orElseEmpty("Chest").rotation().rotationXYZ(.35F+Math.max(0F,-counter)*.16F-Math.max(0F,counter)*.08F,-sway*.14F,-sway*.20F);
            pose.orElseEmpty("Head").rotation().rotateX(-.18F-counter*.10F);
            pose.orElseEmpty("Arm_L").rotation().rotateX(-2.1F+stroke+grip);
            pose.orElseEmpty("Arm_R").rotation().rotateX(-2.1F-stroke-grip);
            pose.orElseEmpty("Hand_L").rotation().rotateX(-.7F);
            pose.orElseEmpty("Hand_R").rotation().rotateX(-.7F);
            pose.orElseEmpty("Thigh_L").rotation().rotationXYZ(-1.2F-stroke,0,.4F);
            pose.orElseEmpty("Thigh_R").rotation().rotationXYZ(-1.2F+stroke,0,-.4F);
            pose.orElseEmpty("Leg_L").rotation().rotateX(1.6F);
            pose.orElseEmpty("Leg_R").rotation().rotateX(1.6F);
            if(stage==ConsumeVisual.MOUNT_HOLD&&ConsumeSequence.bruteMount(victims.get(0))){
                var before=pose.copy();fitBruteRider(entity,victims.get(0),visual,pose,partial,false);
                float enter=PhaseEntryBlend.CONSUME_ACTOR.weight(entity,visual.started(),stage,partial,4F);
                pose.getJointTransformData().putAll(BlacklightPose.interpolatePose(before,pose,enter).getJointTransformData());
            }
            return true;
        }
        BlacklightPose sample = visual.stage() == ConsumeVisual.HUNTER_CONSUME
                ? HunterPairPose.actor(entity, victims.get(0), visual, partial) : sample(entity,visual,"actor",partial);
        if (sample == null) return false;
        String carryKey=GrappleMotion.sceneKey(entity,visual);
        if(ConsumeVisual.holding(stage)&&!carryKey.equals("carry_air")&&!carryKey.equals("carry_sprint")) {
            var movement=entity.onGround()?com.codex.blacklight.animation.PlayerMotionController.locomotionPose(entity,partial):pose;
            // The paired source carry clips grip with the right hand for every form.
            sample=com.codex.blacklight.animation.CarryPoseLayer.holdCreature(sample,movement,!entity.onGround(),true);
        }
        boolean hunter=victims.get(0) instanceof com.codex.blacklight.entity.BlacklightHunter;
        if(stage==ConsumeVisual.MOUNT_CONSUME&&!hunter) {
            sample.orElseEmpty("Root").translation().set(0,0,0);
            var form=PowerForm.values()[net.minecraft.util.Mth.clamp(visual.form(),0,PowerForm.values().length-1)];
            float t=visual.motionProgress(entity.level().getGameTime(),partial);
            // Keep the complete weapon torso + both-arm action. Only the supporting legs are adapted.
            var root=sample.orElseEmpty("Root").rotation();root.set(new org.joml.Quaternionf().slerp(root,.68F));
            float pulse=ConsumeSequence.mountedImpactPulse(form,t);
            sample.orElseEmpty("Chest").rotation().rotateX(pulse*.22F);
            sample.orElseEmpty("Head").rotation().rotateX(-pulse*.12F);
            float grip=1-net.minecraft.util.Mth.clamp((t-.08F)/.12F,0,1)+net.minecraft.util.Mth.clamp((t-.86F)/.12F,0,1);
            sample.orElseEmpty("Arm_L").rotation().slerp(new org.joml.Quaternionf().rotationXYZ(-2.1F,0,-.2F),grip);
            sample.orElseEmpty("Hand_L").rotation().slerp(new org.joml.Quaternionf().rotationXYZ(-.7F,0,0),grip);
            sample.orElseEmpty("Thigh_L").rotation().rotationXYZ(-1.1F,0,.38F);
            sample.orElseEmpty("Thigh_R").rotation().rotationXYZ(-1.1F,0,-.38F);
            sample.orElseEmpty("Leg_L").rotation().rotationXYZ(1.5F,0,0);
            sample.orElseEmpty("Leg_R").rotation().rotationXYZ(1.5F,0,0);
        }
        float enter=PhaseEntryBlend.CONSUME_ACTOR.weight(entity,visual.started(),visual.stage(),partial,4F);
        var from = stage == ConsumeVisual.HUNTER_CONSUME && enter < 1
                ? BracedConsumePose.lastGrip(entity, victims.get(0), visual, pose) : handoff(entity,visual,pose,enter);
        pose.getJointTransformData().putAll(BlacklightPose.interpolatePose(from,sample,
                ConsumeSequence.mountedStage(stage)?enter:ease(enter)).getJointTransformData());
        if(stage==ConsumeVisual.MOUNT_CONSUME&&ConsumeSequence.bruteMount(victims.get(0)))fitBruteRider(entity,victims.get(0),visual,pose,partial,true);
        else if(stage==ConsumeVisual.MOUNT_CONSUME)com.codex.blacklight.client.renderer.MountedBodyFit.apply(entity,victims.get(0),visual,pose,partial,facing(entity,visual.facing(),partial));
        return true;
    }
    private static void fitBruteRider(LivingEntity actor,LivingEntity victim,ConsumeVisual visual,BlacklightPose pose,float partial,boolean consuming){
        BruteRiderPose.apply(pose,actor.getPosition(partial),victim.getPosition(partial),visual.facing(),
                BruteMountedBody.pose(visual,victim.level().getGameTime(),partial,victim.tickCount),consuming,visual.motionProgress(victim.level().getGameTime(),partial),PowerForm.values()[net.minecraft.util.Mth.clamp(visual.form(),0,PowerForm.values().length-1)]);
    }
    private static boolean recovery(LivingEntity entity,BlacklightPose pose,float partial,boolean lingering) {
        var visual=com.codex.blacklight.registry.ModAttachments.getData(entity, ModAttachments.CONSUME_RECOVERY);
        if(!visual.active()||!entity.isAlive()||!lingering&&com.codex.blacklight.registry.ModAttachments.getData(entity, ModAttachments.CONSUMING)
                ||!com.codex.blacklight.registry.ModAttachments.getData(entity, ModAttachments.PLAYER_STATE).isPrototypeMode()
                ||com.codex.blacklight.registry.ModAttachments.getData(entity, ModAttachments.WEAPON_VISUAL).spec()!=null)return false;
        float progress=visual.phaseProgress(entity.level().getGameTime(),partial);
        if(progress>=1)return false;
        BlacklightPose braced=visual.stage()==ConsumeVisual.MOUNT_CONSUME?BracedConsumePose.recovery(entity,visual):null;
        BlacklightPose sample=braced!=null?braced:sample(entity,visual,"actor",partial);if(sample==null)return false;
        float remaining=visual.duration()*(1-progress),weight=net.minecraft.util.Mth.clamp(remaining/3F,0,1);
        boolean moving=entity.getDeltaMovement().horizontalDistance()>.018||!entity.onGround();
        if(visual.stage()==ConsumeVisual.MOUNT_CONSUME)sample.orElseEmpty("Root").translation().set(0,0,0);
        // When moving, keep locomotion root and legs. The absorption torso/arms
        // continue on the original scene clock, then fade into the current gait.
        BlacklightPose blended=BlacklightPose.interpolatePose(pose,sample,weight);
        if(moving) {
            for(String joint:new String[]{"Torso","Chest","Head","Shoulder_R","Arm_R","Elbow_R","Hand_R","Tool_R","Shoulder_L","Arm_L","Elbow_L","Hand_L","Tool_L"})
                pose.getJointTransformData().put(joint,blended.orElseEmpty(joint).copy());
        } else pose.getJointTransformData().putAll(blended.getJointTransformData());
        return true;
    }
    public static float facing(LivingEntity actor,float fallback,float partial){
        // Mounted roots are placed at the creature's back. Only body yaw follows the
        // actual target, as on the server; camera orbit remains free.
        if(ModAttachments.getData(actor,ModAttachments.GRAB_STAGE)==ConsumeVisual.MOUNT_CONSUME){
            var matches=actor.level().getEntitiesOfClass(LivingEntity.class,actor.getBoundingBox().inflate(18),
                    e->ModAttachments.getData(e,ModAttachments.CONSUME_VISUAL).drivesActor(actor.getId())&&ModAttachments.getData(e,ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.MOUNT_CONSUME);
            if(!matches.isEmpty()){
                var target=matches.get(0);
                if(ConsumeSequence.bruteMount(target)||HeavyConsume.braced(target))return ModAttachments.getData(target,ModAttachments.CONSUME_VISUAL).facing();
                var aim=ConsumeSequence.contact(target).subtract(actor.getPosition(partial));
                if(aim.horizontalDistanceSqr()>1e-9)return (float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
            }
        }
        int stage = com.codex.blacklight.registry.ModAttachments.getData(actor, ModAttachments.GRAB_STAGE);
        if (ConsumeVisual.holding(stage)) return net.minecraft.util.Mth.rotLerp(partial,actor.yRotO,actor.getYRot());
        if (stage != ConsumeVisual.CONSUME && stage != ConsumeVisual.AIR_THROW && stage != ConsumeVisual.GRAB_ATTACK
                && stage != ConsumeVisual.HUNTER_CONSUME) return fallback;
        var victims=actor.level().getEntitiesOfClass(LivingEntity.class,actor.getBoundingBox().inflate(18),e->com.codex.blacklight.registry.ModAttachments.getData(e, ModAttachments.CONSUME_VISUAL).drivesActor(actor.getId()));
        return victims.isEmpty()?fallback:com.codex.blacklight.registry.ModAttachments.getData(victims.get(0), ModAttachments.CONSUME_VISUAL).facing();
    }
}
