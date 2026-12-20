package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.combat.ConsumeReaction;
import com.codex.blacklight.combat.ConsumePlacementTrack;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.ConsumeVariant;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.ConsumeGrip;
import com.codex.blacklight.combat.GrappleMotion;
import com.codex.blacklight.mixin.client.AgeableModelAccessor;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.world.entity.LivingEntity;
import com.codex.blacklight.animation.BlacklightPose;
import java.util.*;

/** Same authored reaction drives vanilla joints, Blacklight bones, and the Hunter's Gecko rig. */
public final class ConsumeVictimPose {
    private static final Map<EntityModel<?>,Map<ModelPart,PartPose>> SAVED=new WeakHashMap<>();
    private ConsumeVictimPose() {}
    public static ConsumeReaction.Pose reaction(LivingEntity entity,float partial) {
        var data=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        if(com.codex.blacklight.combat.ConsumeSequence.mountedStage(data.stage())) {
            var form=PowerForm.values()[net.minecraft.util.Mth.clamp(data.form(),0,PowerForm.values().length-1)];
            float time=entity.level().getGameTime()+partial;
            if(!data.consuming()){
                float buck=(float)Math.sin(time*.42F), thrash=(float)Math.sin(time*.67F+.9F);
                return new ConsumeReaction.Pose(.16F+buck*.24F,thrash*.32F,0,.72F,.45F+buck*.25F,-.25F-buck*.28F,0);
            }
            if (data.stage() == ConsumeVisual.HUNTER_CONSUME && HeavyConsume.braced(entity)) {
                var frame = HunterPairPose.receiver(data, com.codex.blacklight.combat.HunterConsume.seconds(
                        data, entity.level().getGameTime(), partial));
                if (frame != null) return frame.reaction();
            }
            float t=data.motionProgress(entity.level().getGameTime(),partial);
            float[] beats=com.codex.blacklight.combat.ConsumeSequence.mountedBeatFractions(form);
            float hit=com.codex.blacklight.combat.ConsumeSequence.mountedImpactPulse(form,t);
            float shock=com.codex.blacklight.combat.ConsumeSequence.mountedShockEnvelope(form,t);
            float preStruggle=t<beats[0]?(float)Math.sin(time*.52F)*net.minecraft.util.Mth.clamp((beats[0]-t)*4F,.25F,1F)*.22F:0F;
            float shudder=shock*(float)Math.sin(t*78F)*.18F;
            float slump=net.minecraft.util.Mth.clamp((t-beats[1]-.06F)/.45F,0F,1F)*.68F;
            float twist=switch(form){case BLADE->1.05F;case WHIPFIST->-1.05F;case MUSCLE_MASS->-.70F;case CLAWS->.72F;default->.38F;};
            float bend=form==PowerForm.HAMMERFISTS?1.08F:form==PowerForm.MUSCLE_MASS?-.78F:.60F;
            return new ConsumeReaction.Pose(.12F+hit*bend+preStruggle*.5F,hit*twist+preStruggle+shudder,slump,.70F,
                    shock*.65F+Math.abs(hit)*.35F,-hit*(form==PowerForm.CLAWS?1.05F:.68F)-slump*.25F,0);
        }
        if(data.stage()==com.codex.blacklight.combat.ConsumeVisual.WHIP_PULL) {
            float time=entity.level().getGameTime()+partial;
            return new ConsumeReaction.Pose(.46F,(float)Math.sin(time*.80F)*.32F,0,.85F,(float)Math.sin(time*.95F)*.72F,-.45F,0);
        }
        if(!data.consuming()) {
            float time=entity.level().getGameTime()+partial;
            float strength=data.stage()==com.codex.blacklight.combat.ConsumeVisual.CAPTURE
                    ? net.minecraft.util.Mth.clamp((data.phaseProgress(entity.level().getGameTime(),partial)-.35F)*2,0,1):1;
            return new ConsumeReaction.Pose(.12F*strength,(float)Math.sin(time*.17F)*.13F*strength,0,
                    .8F*strength,(.5F+(float)Math.sin(time*.32F)*.18F)*strength,-.2F*strength,0);
        }
        var forms=PowerForm.values();
        return ConsumeReaction.sample(forms[net.minecraft.util.Mth.clamp(data.form(),0,forms.length-1)],data.motionProgress(entity.level().getGameTime(),partial));
    }
    public static org.joml.Matrix4f bodyTransform(LivingEntity entity,float partial) {
        // Rigs solved at their own hips must not get another standing
        // rotation around the entity origin. Unrecognised rigs retain a
        // weight shift even when the renderer exposes no named joints.
        var visual = ModAttachments.peekData(entity, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        if (visual.stage() == ConsumeVisual.HUNTER_CONSUME && HeavyConsume.braced(entity)) {
            var body = new org.joml.Matrix4f();
            if (entity instanceof com.codex.blacklight.entity.BlacklightBioHorror
                    || entity instanceof net.minecraft.world.entity.animal.IronGolem
                    || entity instanceof net.minecraft.world.entity.monster.Ravager
                    || entity instanceof net.minecraft.world.entity.monster.warden.Warden
                    || entity instanceof net.minecraft.world.entity.monster.EnderMan) return body;
            var weight = HeavyReceiverMotion.sample(visual, entity.level().getGameTime(), partial);
            float yaw = (float)Math.toRadians(-visual.facing());
            return body.rotateY(yaw).rotateX(-.11F*weight.fold()).rotateZ(.12F*weight.bank())
                    .scale(1, 1 + .065F*weight.rise() - .046F*weight.collapse(), 1).rotateY(-yaw);
        }
        var p=reaction(entity,partial);float h=entity.getBbHeight(),g=p.grounded();
        var matrix=new org.joml.Matrix4f();
        if(GrappleMotion.greeneGrip(entity,visual))return matrix;
        if(visual.grip()!=0 && visual.consuming()){
            float time=visual.progress(entity.level().getGameTime(),partial);
            float front=ConsumeGrip.fold(visual.grip(),time,true),rear=ConsumeGrip.fold(visual.grip(),time,false);
            float yaw=(float)Math.toRadians(-entity.yBodyRot);
            float size=1-.32F*ConsumeGrip.ease((time-.42F)/.23F);
            if(ConsumeGrip.upright(visual.grip())){
                float bend=ConsumeGrip.kind(visual.grip())==ConsumeGrip.REAR?.38F:.22F;
                return matrix.rotateY(yaw).translate(0,h*.49F,0).rotateX(bend*front)
                        .rotateZ(ConsumeGrip.lead(visual.grip())*.14F*rear)
                        .scale(size,size*(1-.16F*rear),size).translate(0,-h*.49F,0).rotateY(-yaw);
            }
            if(ConsumeGrip.heavy(visual.grip())){
                return matrix.rotateY(yaw).translate(0,h*.46F,0).rotateX(.18F*(front-rear))
                        .rotateZ(ConsumeGrip.lead(visual.grip())*.09F*front)
                        .scale(size,size*(1-.14F*rear),size).translate(0,-h*.46F,0).rotateY(-yaw);
            }
            return matrix.rotateY(yaw).translate(0,h*.46F,0)
                    .rotateX(.23F*(front-rear)).rotateZ(ConsumeGrip.side(visual.grip())*.13F*front)
                    .scale(size,size*(1-.09F*rear),size).translate(0,-h*.46F,0).rotateY(-yaw);
        }
        if(entity instanceof com.codex.blacklight.entity.BlacklightHunter&&NativeReceiverPose.available(entity,partial))return matrix;
        if(com.codex.blacklight.combat.ConsumeSequence.bruteMount(entity)&&com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage()))return matrix;
        if(ConsumeSequence.mountedStage(visual.stage()) && HeavyConsume.braced(entity)) {
            if(HeavyConsume.brood(entity))return matrix;
            float yaw=(float)Math.toRadians(-visual.facing());
            return matrix.rotateY(yaw).rotateX(p.bend()*.04F).rotateZ(p.twist()*.035F)
                    .scale(1,1-.06F*p.slump()-.025F*Math.max(0F,p.bend()),1).rotateY(-yaw);
        }
        if(com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage()))
            return matrix.translate(0,-Math.max(0F,p.bend())*h*.045F-p.slump()*h*.075F,0)
                    .rotateY((float)Math.toRadians(-entity.yBodyRot)).translate(0,h*.65F,0)
                    .rotateX(p.bend()*.34F).rotateZ(p.twist()*.36F).translate(0,-h*.65F,0).rotateY((float)Math.toRadians(entity.yBodyRot));
        var nativePose=NativeConsumePose.sample(entity,visual,"victim",partial);
        if(nativePose!=null && com.codex.blacklight.combat.ConsumeSequence.nativeReceiver(entity)) {
            if(entity instanceof net.minecraft.client.player.AbstractClientPlayer) return matrix;
            var form=PowerForm.values()[com.codex.blacklight.forge.WingMath.clamp(visual.form(),0,PowerForm.values().length-1)];
            var projected=com.codex.blacklight.combat.ConsumePlacementTrack.projection(GrappleMotion.sceneKey(entity,visual),GrappleMotion.receiverProgress(entity,visual,partial));
            if(projected.isPresent()){
                double[] frame=projected.get();float scale=com.codex.blacklight.combat.ConsumeSequence.humanoid(entity)?com.codex.blacklight.combat.ConsumeSequence.receiverScale(entity):com.codex.blacklight.forge.WingMath.clamp(h/1.8F,.3F,1.5F);
                float yaw=(float)Math.toRadians(180-GrappleMotion.facing(entity,visual,partial));
                if(com.codex.blacklight.combat.ConsumePlacementTrack.rigidReceiver(entity))return matrix.rotateY(yaw)
                        .mul(com.codex.blacklight.combat.ConsumePlacementTrack.rigidBody(entity,GrappleMotion.sceneKey(entity,visual),GrappleMotion.receiverProgress(entity,visual,partial))).rotateY(-yaw);
                matrix.rotateY(yaw).translate((float)frame[0]*scale,(float)frame[1]*scale,(float)frame[2]*scale)
                        .translate(0,.9F*scale,0).rotate(com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,3)).translate(0,-.9F*scale,0).rotateY(-yaw);
                float ground=beatdownRest(entity,visual,partial);
                if(ground>0){
                    var prone=new org.joml.Matrix4f().rotateY(yaw)
                            .mul(ConsumePlacementTrack.rigidBody(entity,"normal_beatdown",GrappleMotion.receiverProgress(entity,visual,partial))).rotateY(-yaw);
                    if(ground>=1)return prone;
                    var at=matrix.getTranslation(new org.joml.Vector3f()).lerp(prone.getTranslation(new org.joml.Vector3f()),ground);
                    var turn=matrix.getNormalizedRotation(new org.joml.Quaternionf()).slerp(prone.getNormalizedRotation(new org.joml.Quaternionf()),ground);
                    return matrix.translationRotate(at.x,at.y,at.z,turn);
                }
                return matrix;
            }
        }
        if(visual.stage()==com.codex.blacklight.combat.ConsumeVisual.FLIGHT) {
            float t=visual.phaseProgress(entity.level().getGameTime(),partial);
            float pitch=Math.min(1,t*8)*1.25F;
            return matrix.rotateY((float)Math.toRadians(-entity.yBodyRot)).translate(0,h*.5F,0)
                    .rotateX(pitch).rotateZ((float)Math.sin(t*12)*.18F).translate(0,-h*.5F,0)
                    .rotateY((float)Math.toRadians(entity.yBodyRot));
        }
        if(visual.form()==PowerForm.BLADE.ordinal() && visual.active()) {
            // The puncture is the pivot. Recoil and hanging limbs cannot slide the torso off the blade.
            return matrix.rotateY((float)Math.toRadians(-entity.yBodyRot)).translate(0,h*.6F,0)
                    .rotateX(p.bend()*.30F).rotateZ(p.twist()*.24F).translate(0,-h*.6F,0)
                    .rotateY((float)Math.toRadians(entity.yBodyRot));
        }
        float half=h*.5F,groundHeight=net.minecraft.util.Mth.clamp(entity.getBbWidth()*.35F,.18F,.36F);
        matrix.translate(0,-p.slump()*h*.24F,0).rotateY((float)Math.toRadians(-entity.yBodyRot));
        // Center the entire victim on the ground as it rotates, instead of tipping a standing model around its feet.
        matrix.translate(0,half*(1-g)+groundHeight*g,0).rotateX(-g*(float)Math.PI/2+p.bend()*.22F)
                .rotateZ(p.twist()*.18F).translate(0,-half,0).rotateY((float)Math.toRadians(entity.yBodyRot));
        return matrix;
    }
    public static void body(LivingEntity entity,PoseStack stack,float partial) {
        var visual=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        com.codex.blacklight.client.renderer.ConsumeBodyImpact.fallback(entity,visual,stack,partial);
        if(com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage())&&visual.consuming() && !HeavyConsume.braced(entity)){
            var p=reaction(entity,partial);
            float squash=net.minecraft.util.Mth.clamp(Math.abs(p.bend())*.55F,0F,.85F);
            if(squash>.04F)stack.scale(1F+squash*.095F,1F-squash*.11F,1F+squash*.095F);
        }
        com.codex.blacklight.client.ClientPoseMatrices.multiply(stack,bodyTransform(entity,partial));
    }
    /** Effects follow the posed torso even when Blacklight already applies the pose to its mesh. */
    public static org.joml.Matrix4f effectTransform(LivingEntity entity,float partial) {
        var visual=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        if(!(entity instanceof net.minecraft.client.player.AbstractClientPlayer)||!com.codex.blacklight.combat.ConsumeSequence.humanoid(entity)||(!visual.consuming()&&!GrappleMotion.pairedReceiver(visual))||com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage()))return bodyTransform(entity,partial);
        var form=PowerForm.values()[com.codex.blacklight.forge.WingMath.clamp(visual.form(),0,PowerForm.values().length-1)];
        float t=GrappleMotion.receiverProgress(entity,visual,partial);
        String key=GrappleMotion.sceneKey(entity,visual);
        var frame=com.codex.blacklight.combat.ConsumePlacementTrack.projection(key,t).orElse(null);
        var contact=com.codex.blacklight.combat.ConsumePlacementTrack.contactFrame(key,t).orElse(null);
        if(frame==null||contact==null)return bodyTransform(entity,partial);
        float scale=com.codex.blacklight.combat.ConsumeSequence.receiverScale(entity),yaw=(float)Math.toRadians(180-GrappleMotion.facing(entity,visual,partial));
        var forward=net.minecraft.world.phys.Vec3.directionFromRotation(0,GrappleMotion.facing(entity,visual,partial));
        var right=new net.minecraft.world.phys.Vec3(-forward.z,0,forward.x);
        var center=right.scale(contact[10]*scale).add(forward.scale(contact[12]*scale)).add(0,contact[11]*scale,0);
        var chest=com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,11);
        chest.set(-chest.x,-chest.y,chest.z,chest.w);
        return new org.joml.Matrix4f().translate((float)center.x,(float)center.y,(float)center.z).rotateY(yaw)
                .rotate(com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,3)).rotate(chest)
                .translate(0,-entity.getBbHeight()*.5F,0).rotateY(-yaw);
    }
    public static net.minecraft.world.phys.Vec3 effectPoint(LivingEntity entity,net.minecraft.world.phys.Vec3 point,float partial) {
        var v=effectTransform(entity,partial).transformPosition(new org.joml.Vector3f((float)point.x,(float)point.y,(float)point.z));
        return new net.minecraft.world.phys.Vec3(v.x,v.y,v.z);
    }
    public static net.minecraft.world.phys.Vec3 point(LivingEntity entity,net.minecraft.world.phys.Vec3 point,float partial) {
        var v=bodyTransform(entity,partial).transformPosition(new org.joml.Vector3f((float)point.x,(float)point.y,(float)point.z));
        return new net.minecraft.world.phys.Vec3(v.x,v.y,v.z);
    }
    public static void vanilla(EntityModel<?> model,LivingEntity entity,float partial) {
        restore(model);
        try {
            float pressure=com.codex.blacklight.combat.PlayerGazeField.squeeze(entity,partial);
            if(pressure>0 && model instanceof HumanoidModel<?> h){
                var saved=new IdentityHashMap<ModelPart,PartPose>();
                SAVED.put(model,saved);
                rotate(saved,h.head,.43F*pressure,0,0);
                rotate(saved,h.hat,.43F*pressure,0,0);
                rotate(saved,h.body,.38F*pressure,0,0);
                rotate(saved,h.rightArm,-1.21F*pressure,.32F*pressure,-.40F*pressure);
                rotate(saved,h.leftArm,-1.05F*pressure,-.32F*pressure,.44F*pressure);
                rotate(saved,h.rightLeg,-.64F*pressure,0,.14F*pressure);
                rotate(saved,h.leftLeg,-.42F*pressure,0,-.14F*pressure);
                return;
            }
        if(GrappleMotion.greeneGrip(entity,ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY)))return;
        var parasite=com.codex.blacklight.entity.QuillOrgan.extracting(entity);
        if(parasite!=null){quillStruggle(model,entity,parasite,partial);return;}
        if (!ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).active()) { hit(model,entity,partial); return; }
        var p=reaction(entity,partial);
        var saved=new IdentityHashMap<ModelPart,PartPose>();SAVED.put(model,saved);
        restrain(model,saved);
        var hold = ModAttachments.peekData(entity, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        if (ConsumeSequence.mountedStage(hold.stage()) && HeavyConsume.braced(entity)) {
            if (hold.stage() == ConsumeVisual.HUNTER_CONSUME && HeavyModelPose.apply(model, entity, hold, partial)) {
                if (model instanceof HumanoidModel<?> h) followClothing(h, saved);
                return;
            }
            braceHeavy(model, saved, p);
            return;
        }
        if(applyNative(model,saved,entity,partial)) {
            return;
        }
        if (model instanceof HumanoidModel<?> humanoid) {
            head(saved,humanoid.head,p);head(saved,humanoid.hat,p);
            rotate(saved,humanoid.body,p.bend()*.22F,p.twist()*.45F,0);
            limb(saved,humanoid.rightArm,-p.brace()*1.8F,.15F,-.25F-p.brace()*.22F);
            limb(saved,humanoid.leftArm,-p.brace()*1.65F,-.15F,.25F+p.brace()*.22F);
            limb(saved,humanoid.rightLeg,p.kick()*.66F,0,.12F);
            limb(saved,humanoid.leftLeg,-p.kick()*.48F,0,-.12F);
            followClothing(humanoid, saved);
        } else if (model instanceof HierarchicalModel<?> hierarchy) {
            var root=hierarchy.root();
            if(root.hasChild("head"))head(saved,root.getChild("head"),p);
            if(root.hasChild("body"))rotate(saved,root.getChild("body"),p.bend()*.18F,p.twist()*.35F,0);
            if(root.hasChild("arms"))rotate(saved,root.getChild("arms"),-p.brace()*.75F,0,p.twist()*.4F);
            String[] legs={"right_leg","left_leg","right_front_leg","left_front_leg","right_hind_leg","left_hind_leg"};
            for(int i=0;i<legs.length;i++)if(root.hasChild(legs[i]))limb(saved,root.getChild(legs[i]),(i%2==0?1:-1)*p.kick()*.7F,0,(i%2==0?1:-1)*.15F);
        } else if (model instanceof AgeableModelAccessor ageable) {
            for(var head:ageable.blacklight$heads())head(saved,head,p);
            int index=0;
            for(var part:ageable.blacklight$body()) {
                if(index==0)rotate(saved,part,p.bend()*.13F,p.twist()*.3F,p.twist()*.18F);
                else {
                    float side=index%2==0?1:-1;
                    // Quadrupeds tuck the front legs and kick the rear legs while restrained.
                    limb(saved,part,(index<3?-.6F:1.05F)*p.kick()+side*p.twist()*.35F,0,side*p.brace()*.17F);
                }
                index++;
            }
        }
        } finally {
            // Always sample live motion history. Allocate restoration storage only
            // when a weighted physical pose is actually about to change the model.
            ImpactRagdoll.pose(model,entity,partial,null);
        }
    }
    /** Retain the planted bind legs, including all four ravager feet. */
    private static void braceHeavy(EntityModel<?> model, Map<ModelPart,PartPose> saved, ConsumeReaction.Pose p) {
        float nod = .32F * p.bend() + .26F * p.slump();
        float turn = .22F * p.twist();
        float flinch = -.33F * p.brace() + .15F * p.slump();
        if (model instanceof HumanoidModel<?> h) {
            rotate(saved, h.head, nod, turn, 0);
            rotate(saved, h.hat, nod, turn, 0);
            rotate(saved, h.body, p.bend()*.11F, turn*.50F, 0);
            rotate(saved, h.rightArm, flinch, 0, -.14F);
            rotate(saved, h.leftArm, flinch, 0, .14F);
            followClothing(h, saved);
        } else if (model instanceof HierarchicalModel<?> hierarchy) {
            var root = hierarchy.root();
            if (root.hasChild("neck")) rotate(saved, root.getChild("neck"), nod*.70F, turn, 0);
            if (root.hasChild("head")) rotate(saved, root.getChild("head"), nod, turn, 0);
            if (root.hasChild("body")) rotate(saved, root.getChild("body"), p.bend()*.05F, turn*.35F, 0);
            if (root.hasChild("right_arm")) rotate(saved, root.getChild("right_arm"), flinch, 0, -.10F);
            if (root.hasChild("left_arm")) rotate(saved, root.getChild("left_arm"), flinch, 0, .10F);
        } else if (model instanceof AgeableModelAccessor a) {
            for (var head : a.blacklight$heads()) rotate(saved, head, nod, turn, 0);
            for (var part : a.blacklight$body()) {
                rotate(saved, part, p.bend()*.06F, turn*.35F, 0);
                break;
            }
        }
    }

    private static void quillStruggle(EntityModel<?> model,LivingEntity host,com.codex.blacklight.entity.QuillOrgan organ,float partial){
        float t=organ.age()+partial;
        var local=organ.getPosition(partial).subtract(host.getPosition(partial)).yRot((float)Math.toRadians(host.yBodyRot));
        float side=local.x<0?1:-1;
        float impact=com.codex.blacklight.entity.QuillOrgan.PIERCE_TICK;
        float hit=(float)Math.exp(-Math.pow((t-impact-.2)/1.0,2));
        float clasp=net.minecraft.util.Mth.clamp((t-impact+.35F)/2.5F,0,1);
        float sag=net.minecraft.util.Mth.clamp((t-impact-1)/5F,0,1);
        float spasm=(float)Math.exp(-Math.pow((t-com.codex.blacklight.entity.QuillOrgan.SECOND_DRAW_TICK)/1.15,2));
        var saved=new IdentityHashMap<ModelPart,PartPose>();SAVED.put(model,saved);
        if(model instanceof HumanoidModel<?> h){
            for(var part:new ModelPart[]{h.head,h.hat})rotate(saved,part,-.48F*hit+.36F*sag,side*(.24F*hit-.51F*clasp),side*.16F*spasm);
            rotate(saved,h.body,-.17F*hit+.29F*sag,side*(.26F*hit-.22F*sag),side*.16F*clasp);
            var near=side>0?h.rightArm:h.leftArm;
            var far=side>0?h.leftArm:h.rightArm;
            rotate(saved,near,-.52F*clasp,side*.58F*clasp,-side*.68F*clasp);
            rotate(saved,far,-.28F*clasp-.24F*spasm,-side*.40F*clasp,side*(.67F*hit-.88F*sag));
            rotate(saved,h.rightLeg,side*(.44F*hit+.65F*sag),0,.22F*clasp);
            rotate(saved,h.leftLeg,-side*(.33F*hit+.83F*sag),0,-.17F*clasp);
            followClothing(h,saved);
        }else if(model instanceof AgeableModelAccessor a){
            for(var head:a.blacklight$heads())rotate(saved,head,-.42F*hit+.34F*sag,side*.45F*clasp,0);
            int index=0;
            for(var part:a.blacklight$body()){
                if(index==0)rotate(saved,part,.20F*sag,side*.22F*clasp,side*.13F*hit);
                else rotate(saved,part,(index<3?-1:1)*(.57F*clasp+.29F*spasm),0,(index%2==0?1:-1)*.24F*hit);
                index++;
            }
        }
    }
    private static boolean applyNative(EntityModel<?> model,Map<ModelPart,PartPose> saved,LivingEntity entity,float partial) {
        var visual=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        if(!visual.consuming()&&!GrappleMotion.pairedReceiver(visual))return false;
        if(ConsumeGrip.upright(visual.grip()) && model instanceof HumanoidModel<?> human){
            float t=visual.progress(entity.level().getGameTime(),partial);
            float resist=ConsumeGrip.brace(visual.grip(),t),sink=ConsumeGrip.fold(visual.grip(),t,true);
            int lead=ConsumeGrip.lead(visual.grip());
            limb(saved,human.head,.41F*sink-.22F*resist,lead*.21F*sink,0);
            limb(saved,human.hat,human.head.xRot,human.head.yRot,human.head.zRot);
            limb(saved,human.body,.14F*sink,lead*.18F*sink,0);
            limb(saved,human.leftArm,-1.34F*resist-.37F*sink,.32F*resist,-.18F-.26F*resist);
            limb(saved,human.rightArm,-1.13F*resist-.24F*sink,-.28F*resist,.17F+.21F*resist);
            limb(saved,human.leftLeg,-.25F*sink+lead*.23F*sink,0,-.12F*sink);
            limb(saved,human.rightLeg,-.25F*sink-lead*.23F*sink,0,.12F*sink);
            followClothing(human,saved);
            return true;
        }
        if(visual.grip()!=0 && !ConsumeGrip.upright(visual.grip()) && model instanceof AgeableModelAccessor low){
            float t=visual.progress(entity.level().getGameTime(),partial);
            float front=ConsumeGrip.fold(visual.grip(),t,true),hind=ConsumeGrip.fold(visual.grip(),t,false);
            for(var part:low.blacklight$heads())rotate(saved,part,.39F*front,.17F*ConsumeGrip.lead(visual.grip())*front,0);
            int i=0;
            for(var part:low.blacklight$body()){
                if(i==0)rotate(saved,part,.24F*(front-hind),0,0);
                else if(entity instanceof net.minecraft.world.entity.animal.Chicken){
                    // ChickenModel exposes body, two legs, then two wings. Do not use foreleg angles for wings.
                    float sign=(i&1)==0?-1:1;
                    if(i<=2)limb(saved,part,.97F*hind+sign*.24F*front,0,sign*.095F*front);
                    else if(i<=4)limb(saved,part,.26F*hind,sign*.18F*hind,sign*(.12F+1.02F*ConsumeGrip.wing(t)));
                }
                else if(ConsumeGrip.heavy(visual.grip())&&i<=4){
                    float weight=i<=2?hind:front;
                    limb(saved,part,(i<=2?.71F:-.77F)*weight,0,(i%2==0?1:-1)*.17F*weight);
                    part.y+=1.35F*weight;
                }
                else if(i<=4)limb(saved,part,i<=2?.98F*hind:-1.07F*front,0,(i%2==0?1:-1)*.12F*front);
                i++;
            }
            return true;
        }
        boolean large=com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage());
        var projection=com.codex.blacklight.combat.ConsumePlacementTrack.projection(GrappleMotion.sceneKey(entity,visual),GrappleMotion.receiverProgress(entity,visual,partial));
        if(projection.isEmpty())return false;
        var frame=projection.get();
        var contact=large?null:com.codex.blacklight.combat.ConsumePlacementTrack.contactFrame(GrappleMotion.sceneKey(entity,visual),GrappleMotion.receiverProgress(entity,visual,partial)).orElse(null);
        if(model instanceof HumanoidModel<?> h) {
            projectHumanoid(h,saved,frame,contact,large);
            relaxOnBack(model,saved,beatdownRest(entity,visual,partial));
            if(!large&&visual.form()==PowerForm.WHIPFIST.ordinal()
                    &&visual.variant()==com.codex.blacklight.combat.ConsumeVariant.CLASSIC) {
                var scene=com.codex.blacklight.combat.ConsumeReceiverScene.profile(PowerForm.WHIPFIST,false,visual.variant());
                float seconds=(entity.level().getGameTime()-visual.started()+partial)/20F;
                float hanging=com.codex.blacklight.forge.WingMath.clamp((seconds-.08F)/.20F,0,1)
                        *(1-com.codex.blacklight.forge.WingMath.clamp((seconds-scene.effectSeconds())/.4F,0,1));
                dangleHumanoid(h,saved,seconds,hanging);
            }
            ReceiverPoseDiagnostics.record(entity,model,GrappleMotion.sceneKey(entity,visual),large?5:7);return true;
        }
        int bound=ReceiverModelPose.apply(model,saved,frame,
                com.codex.blacklight.combat.ConsumePlacementTrack.rigidReceiver(entity),large);
        relaxOnBack(model,saved,beatdownRest(entity,visual,partial));
        if(visual.consuming() && com.codex.blacklight.combat.ConsumePlacementTrack.villagerReceiver(entity)){
            var root=ReceiverModelPose.root(model);
            float t=visual.motionProgress(entity.level().getGameTime(),partial);
            float weight=(float)com.codex.blacklight.combat.ConsumePlacementTrack.groundWeight(
                    PowerForm.values()[visual.form()],visual.variant(),t);
            if(root!=null && root.hasChild("arms") &&
                    (visual.form()==PowerForm.NONE.ordinal() && visual.variant()==com.codex.blacklight.combat.ConsumeVariant.DEFAULT ||
                    visual.form()==PowerForm.MUSCLE_MASS.ordinal() && visual.variant()==com.codex.blacklight.combat.ConsumeVariant.CLASSIC)){
                // Vanilla's two folded sleeves are one bone crossing the chest.
                // Let the captive's arms drop away from the entry wound.
                var folded=root.getChild("arms");var rest=folded.getInitialPose();
                float seconds=visual.elapsed(entity.level().getGameTime(),partial)/20F;
                float lower=RagdollDrive.smooth((seconds-.46F)/.24F);
                saved.putIfAbsent(folded,folded.storePose());
                folded.y=rest.y+lower*3.8F;
                folded.xRot+=(.36F-folded.xRot)*lower;
            }
            if(root!=null && weight>0){
                // The folded arms and hat move with their sockets. Relax head and legs
                // toward their bind orientation as the coat takes the body's weight.
                for(String name:new String[]{"head","arms","left_leg","right_leg"})if(root.hasChild(name)){
                    var part=root.getChild(name);var rest=part.getInitialPose();
                    saved.putIfAbsent(part,part.storePose());
                    var rotation=new org.joml.Quaternionf().rotationZYX(part.zRot,part.yRot,part.xRot)
                            .slerp(new org.joml.Quaternionf().rotationZYX(rest.zRot,rest.yRot,rest.xRot+(name.endsWith("leg")?.14F:name.equals("head")?.12F:0)),weight*.96F);
                    var angle=rotation.getEulerAnglesZYX(new org.joml.Vector3f());
                    part.xRot=angle.x;part.yRot=angle.y;part.zRot=angle.z;
                }
            }
        }
        ReceiverPoseDiagnostics.record(entity, model, GrappleMotion.sceneKey(entity,visual), bound);
        return bound>0;
    }
    private static float beatdownRest(LivingEntity entity,ConsumeVisual visual,float partial){
        if(visual.stage()!=ConsumeVisual.CONSUME || visual.form()!=PowerForm.NONE.ordinal()
                || visual.variant()!=ConsumeVariant.BEATDOWN || !ConsumeSequence.humanoid(entity)
                || ConsumePlacementTrack.villagerReceiver(entity))return 0;
        return (float)ConsumePlacementTrack.groundWeight(PowerForm.NONE,ConsumeVariant.BEATDOWN,
                visual.motionProgress(entity.level().getGameTime(),partial));
    }
    private static void relaxOnBack(EntityModel<?> model,Map<ModelPart,PartPose> saved,float weight){
        if(weight<=0)return;
        // The full-body turn now owns the fall. Relax the receiver's local joints
        // onto the floor, retaining a little neck recoil and space between limbs.
        for(var part:saved.keySet()){
            var bind=part.getInitialPose();
            float bend=0,spread=0,blend=weight;
            if(model instanceof HumanoidModel<?> h){
                if(part==h.head || part==h.hat){bend=.08F;blend*=.9F;}
                if(part==h.leftArm)spread=-.32F;
                if(part==h.rightArm)spread=.32F;
                if(part==h.leftLeg || part==h.rightLeg){bend=.07F;spread=part==h.leftLeg?-.10F:.10F;}
            }
            var turn=rotation(part).slerp(new org.joml.Quaternionf().rotationZYX(bind.zRot+spread,bind.yRot,bind.xRot+bend),blend);
            var angle=turn.getEulerAnglesZYX(new org.joml.Vector3f());
            part.setRotation(angle.x,angle.y,angle.z);
            part.x+=(bind.x-part.x)*weight;part.y+=(bind.y-part.y)*weight;part.z+=(bind.z-part.z)*weight;
        }
    }
    static void projectHumanoid(HumanoidModel<?> h,Map<ModelPart,PartPose> saved,double[] frame,double[] contact,boolean large) {
        var body=renderPosition(h.body,h.young,false);var head=renderPosition(h.head,h.young,true);
        var hat=renderPosition(h.hat,h.young,false);var armR=renderPosition(h.rightArm,h.young,false);var armL=renderPosition(h.leftArm,h.young,false);
        var legR=renderPosition(h.rightLeg,h.young,false);var legL=renderPosition(h.leftLeg,h.young,false);
        var referenceRotation=rotation(h.body);
        var bindBody=h.body.getInitialPose();var bindR=h.rightLeg.getInitialPose();var bindL=h.leftLeg.getInitialPose();
        var waist=new org.joml.Vector3f((bindR.x+bindL.x)*.5F-bindBody.x,(bindR.y+bindL.y)*.5F-bindBody.y,(bindR.z+bindL.z)*.5F-bindBody.z)
                .mul(h.body.xScale,h.body.yScale,h.body.zScale).mul(h.young?.5F:1);
        projectedPart(saved,h.head,frame,null,0);projectedPart(saved,h.hat,frame,null,0);
        projectedPart(saved,h.body,frame,null,1);projectedPart(saved,h.rightArm,frame,null,2);projectedPart(saved,h.leftArm,frame,null,3);
        if(!large){projectedPart(saved,h.rightLeg,frame,null,4);projectedPart(saved,h.leftLeg,frame,null,5);}
        // Source contacts describe a hierarchical, bent receiver. Vanilla's
        // cuboid limbs are flat siblings with different neck/shoulder sockets.
        // Retain the authored rotations and pelvis travel, then reconstruct
        // positions from this model's actual sockets instead of moving each
        // body part independently (which tears the neck and waist apart).
        var hips=large?new org.joml.Quaternionf():com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,31);
        var linked=NativeReceiverPose.linkHumanoid(body,referenceRotation,waist,rotation(h.body),hips,head,hat,armR,armL,legR,legL);
        var shift=new org.joml.Vector3f();
        if(contact!=null&&!large)shift.set((float)(contact[25]+contact[28]),(float)(contact[26]+contact[29]),(float)(contact[27]+contact[30])).mul(h.young?4:8);
        position(saved,h.body,linked.body().add(shift),h.young,false);position(saved,h.head,linked.head().add(shift),h.young,true);
        position(saved,h.hat,linked.hat().add(shift),h.young,false);position(saved,h.rightArm,linked.rightArm().add(shift),h.young,false);
        position(saved,h.leftArm,linked.leftArm().add(shift),h.young,false);position(saved,h.rightLeg,linked.rightLeg().add(shift),h.young,false);
        position(saved,h.leftLeg,linked.leftLeg().add(shift),h.young,false);
        followClothing(h, saved);
        // Segmented receivers have actual elbow/knee children. Clearing their
        // locomotion without applying these joints left the captured body rigid.
        projectSegment(saved,h.rightArm,"forearm",frame,7);
        projectSegment(saved,h.leftArm,"forearm",frame,8);
        if(!large){projectSegment(saved,h.rightLeg,"shin",frame,9);projectSegment(saved,h.leftLeg,"shin",frame,10);}
    }
    private static void projectSegment(Map<ModelPart,PartPose> saved,ModelPart parent,String childName,double[] frame,int lower) {
        if(!parent.hasChild(childName))return;
        var child=parent.getChild(childName);saved.putIfAbsent(child,child.storePose());
        var bind=child.getInitialPose();var parentBind=parent.getInitialPose();
        var desired=com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,7+lower*4)
                .mul(new org.joml.Quaternionf().rotationZYX(parentBind.zRot,parentBind.yRot,parentBind.xRot))
                .mul(new org.joml.Quaternionf().rotationZYX(bind.zRot,bind.yRot,bind.xRot));
        var angles=rotation(parent).invert().mul(desired).getEulerAnglesZYX(new org.joml.Vector3f());
        child.xRot=angles.x;child.yRot=angles.y;child.zRot=angles.z;
    }
    /** Minecraft suspended-body follow-through for the old lash's near-straight
     * receiver interval. Contact/root placement and the authored torso stay intact. */
    static void dangleHumanoid(HumanoidModel<?> h,Map<ModelPart,PartPose> saved,float seconds,float weight) {
        if(weight<=0)return;
        float lag=(float)Math.sin(seconds*4.1F),other=(float)Math.sin(seconds*4.1F+1.8F);
        rotate(saved,h.rightLeg,(-.55F+lag*.12F)*weight,-.05F*weight,.10F*weight);
        rotate(saved,h.leftLeg,(-.22F+other*.13F)*weight,.05F*weight,-.10F*weight);
        for(int i=0;i<2;i++) {
            var leg=i==0?h.rightLeg:h.leftLeg;
            if(leg.hasChild("shin"))rotate(saved,leg.getChild("shin"),((i==0?.95F:.72F)+(i==0?lag:other)*.18F)*weight,0,0);
            var arm=i==0?h.rightArm:h.leftArm;
            if(arm.hasChild("forearm"))rotate(saved,arm.getChild("forearm"),-(.25F+(i==0?other:lag)*.10F)*weight,0,0);
        }
        if(h instanceof PlayerModel<?> player) {
            copyPart(saved,player.rightPants,h.rightLeg);copyPart(saved,player.leftPants,h.leftLeg);
        }
    }
    private static org.joml.Vector3f renderPosition(ModelPart part,boolean young,boolean head){return NativeReceiverPose.renderPosition(part.x,part.y,part.z,young,head);}
    private static org.joml.Quaternionf rotation(ModelPart part){return new org.joml.Quaternionf().rotationZYX(part.zRot,part.yRot,part.xRot);}
    private static void position(Map<ModelPart,PartPose> saved,ModelPart part,org.joml.Vector3f rendered,boolean young,boolean head){
        saved.putIfAbsent(part,part.storePose());var local=NativeReceiverPose.modelPosition(rendered,young,head);part.setPos(local.x,local.y,local.z);
    }
    private static void copyPart(Map<ModelPart,PartPose> saved,ModelPart to,ModelPart from){saved.putIfAbsent(to,to.storePose());to.copyFrom(from);}
    private static void followClothing(HumanoidModel<?> body, Map<ModelPart,PartPose> saved) {
        if (body instanceof PlayerModel<?> player) {
            copyPart(saved, player.jacket, body.body);
            copyPart(saved, player.rightSleeve, body.rightArm);
            copyPart(saved, player.leftSleeve, body.leftArm);
            copyPart(saved, player.rightPants, body.rightLeg);
            copyPart(saved, player.leftPants, body.leftLeg);
        }
    }
    private static void restrain(EntityModel<?> model,Map<ModelPart,PartPose> saved){
        var parts=new java.util.HashSet<ModelPart>();
        var root=ReceiverModelPose.root(model);
        if(root!=null)root.getAllParts().forEach(parts::add);
        else if(model instanceof AgeableModelAccessor a){
            for(var p:a.blacklight$heads())p.getAllParts().forEach(parts::add);
            for(var p:a.blacklight$body())p.getAllParts().forEach(parts::add);
        }
        for(var p:parts){saved.putIfAbsent(p,p.storePose());p.loadPose(p.getInitialPose());}
    }
    private static void projectedPart(Map<ModelPart,PartPose> saved,ModelPart part,double[] frame,double[] contact,int joint) {
        projectedPart(saved,part,frame,contact,joint,1,1);
    }
    private static void projectedPart(Map<ModelPart,PartPose> saved,ModelPart part,double[] frame,double[] contact,int joint,float scale,float weight) {
        saved.putIfAbsent(part,part.storePose());var bind=part.getInitialPose();
        var q=new org.joml.Quaternionf().slerp(com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,7+joint*4),weight)
                .mul(new org.joml.Quaternionf().rotationZYX(bind.zRot,bind.yRot,bind.xRot));
        var angles=q.getEulerAnglesZYX(new org.joml.Vector3f());
        part.xRot=angles.x;part.yRot=angles.y;part.zRot=angles.z;
        if(contact!=null){int n=13+joint*3;part.x=bind.x+(float)contact[n]*16*scale;part.y=bind.y+(float)contact[n+1]*16*scale;part.z=bind.z+(float)contact[n+2]*16*scale;}
    }
    private static void head(Map<ModelPart,PartPose> saved,ModelPart part,ConsumeReaction.Pose p) {
        rotate(saved,part,p.head(),p.twist(),p.twist()*.55F);
    }
    private static void rotate(Map<ModelPart,PartPose> saved,ModelPart part,float x,float y,float z) {
        saved.putIfAbsent(part,part.storePose());part.xRot+=x;part.yRot+=y;part.zRot+=z;
    }
    private static void limb(Map<ModelPart,PartPose> saved,ModelPart part,float x,float y,float z) {
        saved.putIfAbsent(part,part.storePose());part.xRot=x;part.yRot=y;part.zRot=z;
    }
    static Map<ModelPart,PartPose> physicalParts(EntityModel<?> model) {
        return SAVED.computeIfAbsent(model,ignored->new IdentityHashMap<>());
    }
    public static void restore(EntityModel<?> model) {
        var saved=SAVED.remove(model);if(saved!=null)saved.forEach(ModelPart::loadPose);
    }
    public static void epic(LivingEntity entity,BlacklightPose pose,float partial) {
        if(!ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).active()) {
            var recoil = FleshRecoil.sample(entity, partial);
            if (recoil != null && !ImpactRagdoll.active(entity) && !com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(entity)) {
                pose.orElseEmpty("Torso").rotation().rotateXYZ(recoil.pitch()*.45F,recoil.twist()*.48F,recoil.roll()*.42F);
                pose.orElseEmpty("Chest").rotation().rotateXYZ(recoil.pitch()*.55F,recoil.twist()*.52F,recoil.roll()*.58F);
                pose.orElseEmpty("Head").rotation().rotateX(recoil.head());
                pose.orElseEmpty("Arm_R").rotation().rotateZ(-.54F*recoil.brace());
                pose.orElseEmpty("Arm_L").rotation().rotateZ(.56F*recoil.brace());
                if(recoil.leg()!=0){
                    String side=recoil.leg()>0?"L":"R";
                    pose.orElseEmpty("Thigh_"+side).rotation().rotateX(-.55F*Math.abs(recoil.leg()));
                    pose.orElseEmpty("Leg_"+side).rotation().rotateX(.94F*Math.abs(recoil.leg()));
                }
                if(recoil.arm()!=0)pose.orElseEmpty(recoil.arm()>0?"Arm_L":"Arm_R").rotation()
                        .rotateXYZ(.74F*Math.abs(recoil.arm()),0,-.36F*recoil.arm());
                return;
            }
            var hit=ModAttachments.peekData(entity,ModAttachments.HIT_REACTION,com.codex.blacklight.combat.HitReaction.EMPTY);float w=hit.weight(entity.level().getGameTime(),partial);
            if(w>0){
                float bend=(hit.kind()==com.codex.blacklight.combat.HitReaction.SLAM?.65F:-.22F)*w;
                pose.orElseEmpty("Torso").rotation().rotateX(bend*.55F);
                pose.orElseEmpty("Chest").rotation().rotateX(bend);
                pose.orElseEmpty("Head").rotation().rotateX(-bend*.55F);
                pose.orElseEmpty("Arm_R").rotation().rotateZ(-.30F*w);
                pose.orElseEmpty("Arm_L").rotation().rotateZ(.30F*w);
                pose.orElseEmpty("Leg_R").rotation().rotateX(.25F*w);
                pose.orElseEmpty("Leg_L").rotation().rotateX(.18F*w);
            }
            return;
        }
        var gripScene=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        if(ConsumeGrip.upright(gripScene.grip())&&gripScene.consuming()){
            float t=gripScene.progress(entity.level().getGameTime(),partial);
            int lead=ConsumeGrip.lead(gripScene.grip());
            float resist=ConsumeGrip.brace(gripScene.grip(),t),sink=ConsumeGrip.fold(gripScene.grip(),t,true);
            pose.orElseEmpty("Root").translation().set(0,-.10F*sink,0);
            pose.orElseEmpty("Root").rotation().identity();
            pose.orElseEmpty("Chest").rotation().rotationXYZ(.15F*sink,lead*.16F*sink,0);
            pose.orElseEmpty("Head").rotation().rotationXYZ(.30F*sink-.22F*resist,lead*.20F*sink,0);
            for(String limb:new String[]{"L","R"}){
                int sign=limb.equals("R")?1:-1;
                pose.orElseEmpty("Arm_"+limb).rotation().rotationXYZ(-1.19F*resist-.28F*sink,-sign*.22F*resist,sign*.22F);
                pose.orElseEmpty("Hand_"+limb).rotation().rotationX(-.67F*resist);
                pose.orElseEmpty("Thigh_"+limb).rotation().rotationX((-.50F-sign*lead*.17F)*sink);
                pose.orElseEmpty("Leg_"+limb).rotation().rotationX(.89F*sink);
            }
            return;
        }
        var source=NativeConsumePose.sample(entity,ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY),"victim",partial);
        if(source!=null && (com.codex.blacklight.combat.ConsumeSequence.humanoid(entity)||com.codex.blacklight.combat.ConsumeSequence.mountedStage(ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).stage()))) {
            if(com.codex.blacklight.combat.ConsumeSequence.mountedStage(ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).stage()))source.orElseEmpty("Root").translation().set(0,0,0);
            pose.getJointTransformData().putAll(source.getJointTransformData());return;
        }
        var p=reaction(entity,partial);
        // Override the captured locomotion rather than adding perpetual walking or attack poses.
        pose.orElseEmpty("Torso").rotation().rotationXYZ(p.bend()*.55F,p.twist()*.4F,0);
        pose.orElseEmpty("Chest").rotation().rotationXYZ(p.bend()*.45F,p.twist()*.6F,0);
        pose.orElseEmpty("Head").rotation().rotationXYZ(-p.head()*.6F,-p.twist(),p.twist()*.5F);
        for(String side:new String[]{"R","L"}) {
            float sign=side.equals("R")?1:-1;
            pose.orElseEmpty("Arm_"+side).rotation().rotationXYZ(-p.brace()*1.25F,sign*.18F,sign*(.18F+p.brace()*.25F));
            pose.orElseEmpty("Hand_"+side).rotation().rotationXYZ(-.3F-p.brace()*.85F,0,0);
            pose.orElseEmpty("Thigh_"+side).rotation().rotationXYZ(-p.kick()*.55F+sign*p.twist()*.2F,0,sign*.12F);
            pose.orElseEmpty("Leg_"+side).rotation().rotationXYZ(p.kick()*.95F,0,0);
        }
    }
    static void strikePose(EntityModel<?> model, Map<ModelPart,PartPose> saved, FleshRecoil.Pose pose) {
        float pitch = pose.pitch(), twist = pose.twist(), roll = pose.roll();
        if (model instanceof HumanoidModel<?> h) {
            // Vanilla humanoid shoulders, head and body are siblings. Rotate their
            // anchor points about the same waist or the head floats off a bent torso.
            var waist = new org.joml.Quaternionf().rotationZYX(roll, twist, pitch);
            for (var part : List.of(h.body, h.head, h.hat, h.leftArm, h.rightArm)) {
                saved.putIfAbsent(part, part.storePose());
                var anchor = waist.transform(new org.joml.Vector3f(part.x, part.y-10, part.z));
                part.setPos(anchor.x, anchor.y+10+pose.dip(), anchor.z);
                rotate(saved, part, pitch, twist, roll);
            }
            rotate(saved, h.head, pose.head(), -.28F*twist, -.22F*roll);
            rotate(saved, h.hat, pose.head(), -.28F*twist, -.22F*roll);
            rotate(saved, h.rightArm, -.65F*pose.brace(), 0, -.45F*pose.brace());
            rotate(saved, h.leftArm, -.42F*pose.brace(), 0, .55F*pose.brace());
            rotate(saved, h.rightLeg, .22F*pose.brace(), 0, .09F*roll);
            rotate(saved, h.leftLeg, -.26F*pose.brace(), 0, .09F*roll);
            if(pose.leg()!=0)rotate(saved,pose.leg()>0?h.leftLeg:h.rightLeg,-.88F*Math.abs(pose.leg()),0,.26F*pose.leg());
            if(pose.arm()!=0)rotate(saved,pose.arm()>0?h.leftArm:h.rightArm,.79F*Math.abs(pose.arm()),0,-.40F*pose.arm());
            followClothing(h, saved);
        } else if (model instanceof HierarchicalModel<?> h) {
            var root = h.root();
            if (root.hasChild("body")) rotate(saved,root.getChild("body"),pitch*.58F,twist*.62F,roll*.60F);
            if (root.hasChild("head")) rotate(saved,root.getChild("head"),pose.head(),twist*.47F,roll*.55F);
        } else if (model instanceof AgeableModelAccessor a) {
            for (var head : a.blacklight$heads()) rotate(saved,head,pose.head(),twist*.6F,roll*.6F);
            int i = 0;
            for (var part : a.blacklight$body()) {
                if (i++ == 0) rotate(saved,part,pitch*.48F,twist*.46F,roll*.5F);
                else rotate(saved,part,(i%2==0?.34F:-.22F)*pose.brace(),0,roll*.2F);
            }
        }
    }
    private static void hit(EntityModel<?> model,LivingEntity entity,float partial) {
        // A full physical receiver captures its own current species pose. Adding a scripted
        // flinch first changes the skin under the authoritative blade path before handoff.
        if(com.codex.blacklight.client.renderer.AdaptiveRagdoll.active(entity))return;
        var recoil = FleshRecoil.sample(entity, partial);
        if (recoil != null && !ImpactRagdoll.active(entity)) {
            var saved = new IdentityHashMap<ModelPart,PartPose>();
            SAVED.put(model, saved);
            strikePose(model, saved, recoil);
            return;
        }
        var hit=ModAttachments.peekData(entity,ModAttachments.HIT_REACTION,com.codex.blacklight.combat.HitReaction.EMPTY);float w=hit.weight(entity.level().getGameTime(),partial);
        if(w<=0)return;
        float bend=(hit.kind()==com.codex.blacklight.combat.HitReaction.SLAM?.60F:-.24F)*w;
        float twist=(float)Math.sin(Math.toRadians(hit.yaw()-entity.yBodyRot))*.28F*w;
        var saved=new IdentityHashMap<ModelPart,PartPose>();SAVED.put(model,saved);
        if(NativeReceiverPose.vanilla(model,entity,partial,saved))return;
        if(model instanceof HumanoidModel<?> h){
            rotate(saved,h.body,bend,twist,twist*.5F);rotate(saved,h.head,-bend*.6F,0,0);rotate(saved,h.hat,-bend*.6F,0,0);
            rotate(saved,h.rightArm,-.45F*w,0,-.22F*w);rotate(saved,h.leftArm,-.35F*w,0,.22F*w);
            rotate(saved,h.rightLeg,.18F*w,0,0);rotate(saved,h.leftLeg,-.14F*w,0,0);
            followClothing(h, saved);
        }else if(model instanceof HierarchicalModel<?> h){
            var root=h.root();
            if(root.hasChild("body"))rotate(saved,root.getChild("body"),bend,twist,0);
            if(root.hasChild("head"))rotate(saved,root.getChild("head"),-bend*.6F,0,0);
        }else if(model instanceof AgeableModelAccessor a){
            for(var head:a.blacklight$heads())rotate(saved,head,-bend*.6F,twist,0);
            int i=0;for(var part:a.blacklight$body())rotate(saved,part,i++==0?bend*.45F:(i%2==0?.30F:-.22F)*w,0,twist*.5F);
        }
    }
}
