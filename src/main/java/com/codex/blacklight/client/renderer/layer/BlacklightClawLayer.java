package com.codex.blacklight.client.renderer.layer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.model.ClawArmModel;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.client.animation.NativeUtilityPose;
import com.codex.blacklight.combat.WeaponAttackScales.Shape;
import com.codex.blacklight.power.ShieldGuard;
import com.codex.blacklight.power.UtilityPowerSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.client.renderer.WeaponMorphTracker;
import com.codex.blacklight.client.renderer.LiquidBiomassMaterial;
import com.codex.blacklight.client.animation.BiomassSurface;
import com.codex.blacklight.client.animation.WeaponMorphTiming;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.client.tuning.ClawTransformSettings;
import com.codex.blacklight.client.tuning.ClawTransformSettings.HandSide;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;

/** Renders directly on Blacklight's animated shoulder and elbow joints; no held-item transform is involved. */
public final class BlacklightClawLayer extends net.minecraft.client.renderer.entity.layers.RenderLayer<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>> {
    private final BackspineRack backspines=new BackspineRack();
    public BlacklightClawLayer(net.minecraft.client.renderer.entity.RenderLayerParent<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>> parent){
        super(parent);
        com.codex.blacklight.combat.WeaponAttackScales.preload();
        com.codex.blacklight.client.renderer.AuthoredDevastatorMesh.available();
        // Parse authored surfaces during renderer setup, rather than hitching the
        // first visible liquid frame each time a weapon is selected.
        for(var form:PowerForm.values())if(WeaponMorphTiming.weapon(form))
            forms.put(form,new ClawArmModel(form==PowerForm.CLAWS?"claw_blender":"form_"+form.id()));
    }
    @Override public void render(PoseStack stack,MultiBufferSource buffer,int light,AbstractClientPlayer player,float swing,float amount,float partial,float age,float yaw,float pitch) {
        if(!(getParentModel() instanceof com.codex.blacklight.client.model.BlacklightPlayerModel parent))return;
        var poses=parent.matrices();if(poses==null)return;
        stack.pushPose();
        try {
            com.codex.blacklight.client.renderer.BlacklightBoneRendering.skeletonFrame(stack);
            backspines.render(player,stack,buffer,light,poses,partial);
            renderSkeleton(player,stack,buffer,light,poses,age,yaw,pitch,partial);
        }finally{stack.popPose();}
    }
    private static final ResourceLocation TEXTURE = new ResourceLocation(
            BlacklightNeoMod.MOD_ID, "textures/entity/claw_white.png");
    // Load at renderer setup, after resources are available. These meshes do not
    // depend on LayerDefinition registration order.
    private final java.util.Map<com.codex.blacklight.power.PowerForm, ClawArmModel> forms = new java.util.EnumMap<>(com.codex.blacklight.power.PowerForm.class);
    private record Coil(float intensity,float lastCharged){}
    private final java.util.Map<AbstractClientPlayer,Coil> coils=new java.util.WeakHashMap<>();

    /** Camera-space arms share the exact third-person skeleton and morph clock. */
    public void renderFirstPerson(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffer,int light,org.joml.Matrix4f[] poses,float partial) {
        renderFirstPerson(player,stack,buffer,light,poses,partial,-1);
    }
    public void renderFirstPerson(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffer,int light,org.joml.Matrix4f[] poses,float partial,int side) {
        com.codex.blacklight.client.renderer.MobileConsumeWrap.renderArm(player,stack,buffer,light,poses,partial,side);
        renderParts(player,stack,buffer,light,poses,partial,side,false);
    }

    private void renderSkeleton(AbstractClientPlayer player,
                               PoseStack poseStack,
                               MultiBufferSource buffer,
                               int packedLight,
                               org.joml.Matrix4f[] poses,
                               float bob,
                               float yRot,
                               float xRot,
                               float partialTicks) {
        var state = com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);
        var form = state.getActivePower();
        com.codex.blacklight.client.renderer.MobileConsumeWrap.render(player,poseStack,buffer,packedLight,poses,partialTicks,((com.codex.blacklight.client.model.BlacklightPlayerModel)getParentModel()).mercerFrame());
        if(com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.DEVASTATOR_VISUAL).kind()>=0){
            for(int side=0;side<2;side++){
                var bone=com.codex.blacklight.animation.PlayerMotionController.skeleton().searchJointByName(side==0?"Tool_R":"Tool_L");
                poseStack.pushPose();applyJoint(poseStack,poses[bone.getId()]);
                com.codex.blacklight.client.renderer.DevastatorEffectRenderer.captureHand(player,poseStack,side==1);poseStack.popPose();
            }
        }
        if(state.isPrototypeMode()) {
            int charge=player==Minecraft.getInstance().player?com.codex.blacklight.client.ClientMovementEvents.visualJumpCharge():com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.JUMP_CHARGE);
            float now=player.tickCount+partialTicks;
            if(charge>0)coils.put(player,new Coil(com.codex.blacklight.util.MathCompat.clamp(charge/(float)com.codex.blacklight.movement.MovementTuningSettings.jumpChargeTicks(),0,1),now));
            var coil=coils.get(player);
            float intensity=coil==null?0:coil.intensity()*com.codex.blacklight.util.MathCompat.clamp(1-(now-coil.lastCharged())/6,0,1);
            if(intensity>.001F){
                var out=buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
                for(String joint:new String[]{"Thigh_R","Leg_R","Thigh_L","Leg_L"}) {
                    var bone=com.codex.blacklight.animation.PlayerMotionController.skeleton().searchJointByName(joint);
                    poseStack.pushPose();applyJoint(poseStack,poses[bone.getId()]);
                    BiomassTendrils.charge(poseStack,out,packedLight,intensity,.43F,player.tickCount+partialTicks);
                    poseStack.popPose();
                }
            }else coils.remove(player);
        }
        if(state.isPrototypeMode()&&form==com.codex.blacklight.power.PowerForm.NONE){
            for(int side=0;side<2;side++){
                var bone=com.codex.blacklight.animation.PlayerMotionController.skeleton().searchJointByName(side==0?"Hand_R":"Hand_L");
                poseStack.pushPose();applyJoint(poseStack,poses[bone.getId()]);
                com.codex.blacklight.client.renderer.WeaponTrailRenderer.capture(player,poseStack,side==1);poseStack.popPose();
            }
        }
        var attack=com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.WEAPON_VISUAL).spec();
        if(state.isPrototypeMode()&&attack!=null&&(attack.id.contains("kick")||attack.id.contains("knee")||attack.id.contains("spin")||attack==com.codex.blacklight.combat.WeaponMove.COMBO_AXE)){
            for(int side=0;side<2;side++){
                var bone=com.codex.blacklight.animation.PlayerMotionController.skeleton().searchJointByName(side==0?"Leg_R":"Leg_L");
                poseStack.pushPose();applyJoint(poseStack,poses[bone.getId()]);
                com.codex.blacklight.client.renderer.WeaponTrailRenderer.captureLocal(player,poseStack,side+2,.23F,.56F);poseStack.popPose();
            }
        }
        renderParts(player,poseStack,buffer,packedLight,poses,partialTicks,-1,true);
    }

    // The existing hand shader and glow share Shape.point and its inverse-transpose
    // normals. Retain the original elbow seam and taper the distal volume into the cuff.
    private static final Shape GUARD_CLAW=new Shape(.72F,.88F,.72F,.155F,.067F,.155F);
    private static final Shape GUARD_FIST=new Shape(.79F,.88F,.79F,.245F,.080F,.245F);
    private static final Shape GUARD_BIND=new Shape(.74F,.88F,.74F,.29F,.070F,.29F);
    private static final class GuardEntry {
        double leftFree=Double.NEGATIVE_INFINITY,rightFree=Double.NEGATIVE_INFINITY;
        float left,right;
    }
    private final java.util.Map<AbstractClientPlayer,GuardEntry> guards=new java.util.WeakHashMap<>();
    private static float foldWeight(float shield,double elapsed){
        float t=net.minecraft.util.Mth.clamp(Math.min(shield*1.20F,(float)elapsed/2.4F),0F,1F);
        return t*t*(3-2*t);
    }
    private static boolean stance(String id){
        return id==null||id.isEmpty()||id.startsWith("basic_idle")||id.equals("basic_walk")
                ||id.equals("basic_run")||id.equals("basic_sprint")||id.startsWith("utility_shield_");
    }
    private static boolean holdingGuard(AbstractClientPlayer player,float partial){
        // Match the body layer's authority over wall, jump, grab, recovery and attack poses.
        var pose=NativeUtilityPose.select(player,partial);
        if(pose==null||pose.plated()||player.swinging||ModAttachments.getData(player, ModAttachments.CONSUMING)
                ||ModAttachments.getData(player, ModAttachments.CONSUME_VISUAL).active()||ModAttachments.getData(player, ModAttachments.DEVASTATOR_VISUAL).kind()>=0
                ||!stance(PlayerMotionController.previewKey(player)))return false;
        var action=ModAttachments.getData(player, ModAttachments.PLAYER_ACTION);
        return stance(action.clipId())||!action.active(PlayerMotionController.actionTime(player,partial));
    }
    private GuardEntry guardEntry(AbstractClientPlayer player,float partial,double now){
        float shield=UtilityPowerSystem.visualWeight(player,PowerForm.SHIELD,partial);
        if(shield<=.001F||player.isInvisible()){
            guards.remove(player);
            return null;
        }
        var entry=guards.computeIfAbsent(player,p->new GuardEntry());
        // The utility clock covers raising/lowering. An in-place swap or a return
        // from an action has no new raise timestamp, so ease only the newly held arm.
        if(!holdingGuard(player,partial)){
            entry.leftFree=entry.rightFree=now;
            return null;
        }
        if(!ShieldGuard.dual(player))entry.rightFree=now;
        entry.left=foldWeight(shield,now-entry.leftFree);
        entry.right=foldWeight(shield,now-entry.rightFree);
        return entry;
    }

    private void renderParts(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffer,int light,
                             org.joml.Matrix4f[] poses,float partial,int side,boolean thirdPerson) {
        var morph=WeaponMorphTracker.sample(player,partial);
        var parts=morph.parts();
        var guard=parts.isEmpty()?null:guardEntry(player,partial,morph.materialTime());
        var hammer=com.codex.blacklight.client.renderer.WeaponScaleRenderer.sample(player,partial);
        // All wave frequencies repeat after 50,000 ticks. Reduce before casting
        // to float so old worlds retain sub-tick liquid motion.
        float materialTime=(float)(morph.materialTime()%50_000D);
        // Fit only this character's third-person weapons. Keep attachment positions,
        // first-person projections and the existing armour's proportions unchanged.
        float fit=1F;
        if(thirdPerson&&com.codex.blacklight.client.model.MercerPlayerMesh.active(player)) {
            float armor=com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,PowerForm.ARMOR,partial);
            fit=net.minecraft.util.Mth.lerp(net.minecraft.util.Mth.clamp(armor,0F,1F),.82F,1F);
        }
        if(morph.transitioning()){
            var viewer=net.minecraft.client.Minecraft.getInstance();
            boolean simple=thirdPerson&&player!=viewer.player&&com.codex.blacklight.client.renderer.CombatDetail.at(
                    player.distanceToSqr(viewer.gameRenderer.getMainCamera().getPosition())).simpleSleeve();
            var rig=PlayerMotionController.skeleton();
            for(int hand=0;hand<2;hand++){
                if(side>=0&&side!=hand)continue;
                boolean left=hand==1;
                var limb=morph.arm(left);
                float fill=limb.lining();
                if(fill<=.01F)continue;
                var out=buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
                for(int section=0;section<2;section++){
                    boolean forearm=section==1;
                    var joint=forearm?(left?rig.handL:rig.handR):(left?rig.armL:rig.armR);
                    stack.pushPose();
                    try{
                        applyJoint(stack,poses[joint.getId()]);
                        stack.scale(fit,forearm?fit:1F,fit);
                        LimbWeave.segment(out,stack.last(),light,forearm,fill,materialTime,morph.flow(),left,simple);
                    }finally{stack.popPose();}
                }
            }
        }
        for(var part:parts) {
            if(part.surface().growth()<=.001F)continue;
            var form=part.form();var mesh=forms.computeIfAbsent(form,
                    f->new ClawArmModel(f==PowerForm.CLAWS?"claw_blender":"form_"+f.id()));
            if(side!=1&&part.uses(false))renderHand(player,InteractionHand.MAIN_HAND,poses,false,stack,buffer,light,mesh,form,part.surface(),partial,materialTime,
                    form==morph.target()?hammer[0]:null,fit,guard==null?0F:guard.right);
            if(side!=0&&part.uses(true))renderHand(player,InteractionHand.OFF_HAND,poses,true,stack,buffer,light,mesh,form,part.surface(),partial,materialTime,
                    form==morph.target()?hammer[1]:null,fit,guard==null?0F:guard.left);
        }
        if (!player.isInvisible())
            com.codex.blacklight.client.renderer.WeaponMorphTendrils.arms(morph,poses,stack,buffer,light,side,fit);
    }

    private void renderHand(AbstractClientPlayer player,
                            InteractionHand hand,
                            org.joml.Matrix4f[] poses,
                            boolean mirror,
                            PoseStack poseStack,
                            MultiBufferSource buffer,
                            int packedLight,
                            ClawArmModel model,PowerForm form,BiomassSurface.Frame surface,float partial,float time,
                            com.codex.blacklight.combat.WeaponAttackScales.Shape hammer,float fit,float fold) {
        float morphProgress=surface.growth();
        if (morphProgress <= 0.001F) return;
        com.codex.blacklight.animation.BlacklightSkeleton armature = com.codex.blacklight.animation.PlayerMotionController.skeleton();
        var handJoint = hand == InteractionHand.MAIN_HAND ? armature.handR : armature.handL;
        var armJoint = hand == InteractionHand.MAIN_HAND ? armature.armR : armature.armL;
        HandSide side = mirror ? HandSide.LEFT : HandSide.RIGHT;
        boolean claw = form==PowerForm.CLAWS;
        boolean authoritative=form==com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE).getActivePower();
        float width = claw ? (float) ClawTransformSettings.limbWidth(side) : 1;

        // Arm_R/L is the shoulder pivot; Hand_R/L is the actual elbow pivot.
        // Pose matrices already contain the complete animated hierarchy. Applying an
        // inverse bind-hand offset and arbitrary tuner translations detached the limb.
        // Keep both segment origins on their real joints and overlap their end rings.
        poseStack.pushPose();
        try{
            applyJoint(poseStack, poses[armJoint.getId()]);
            poseStack.scale(width*fit, 1.0F, width*fit);
            renderMesh(model,mirror ? "Arm_L" : "Arm_R",poseStack,buffer,packedLight,morphProgress,1,null,Float.POSITIVE_INFINITY,null,surface,time);
            LiquidBiomassRenderer.render(poseStack,buffer,packedLight,surface,.34F,time,false);
        }finally{poseStack.popPose();}

        poseStack.pushPose();
        try{
            applyJoint(poseStack, poses[handJoint.getId()]);
        poseStack.scale(width*fit, fit, width*fit);
        var visual=com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.WEAPON_VISUAL);
        if(authoritative&&visual.charging()&&visual.spec()!=null&&visual.spec().form==form&&com.codex.blacklight.client.animation.WeaponMorphTiming.arm(form,mirror)){
            float age=player.level().getGameTime()-visual.started()+partial;
            BiomassTendrils.charge(poseStack,buffer.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)),packedLight,com.codex.blacklight.util.MathCompat.clamp(.35F+age/18F,0,1),form==PowerForm.CLAWS?.52F:.68F,time);
        }
        org.joml.Matrix4f wristDelta=null;
        boolean traversal=com.codex.blacklight.movement.WallPoseState.get(player)!=null||!player.onGround();
        boolean paired=com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.GRAB_STAGE)
                !=com.codex.blacklight.combat.ConsumeVisual.NONE
                ||com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.CONSUME_RECOVERY).active();
        if(claw&&(traversal||paired)){
            var wrist=armature.searchJointByName(mirror?"Tool_L":"Tool_R");
            var relative=new org.joml.Matrix4f(poses[handJoint.getId()]).invert().mul(poses[wrist.getId()]);
            wristDelta=new org.joml.Matrix4f(relative).mul(new org.joml.Matrix4f(wrist.getLocalTransform()).invert());
        }
        boolean extendingWhip=authoritative&&!mirror&&com.codex.blacklight.client.renderer.WhipTetherRenderer.extended(player);
        float whipLimit=model.anchor("tether_R",new org.joml.Vector3f(0,.30F,.05F)).y+.02F;
        boolean extendingTendril=authoritative&&form==PowerForm.TENDRILS
                &&!com.codex.blacklight.client.renderer.StandalonePlayerRendering.nativeHandPass()
                &&com.codex.blacklight.client.renderer.WeaponAttackRenderer.tendrilArmExtended(player,mirror,partial);
        float distalLimit=extendingWhip
                ?(com.codex.blacklight.client.renderer.WhipTetherRenderer.deployedGrab(player)?ClawArmModel.DEPLOYED_GRAB:whipLimit)
                :(extendingTendril?0.34F:Float.POSITIVE_INFINITY);
        if(extendingWhip||extendingTendril||paired||visual.spec()!=null)fold=0;
        float length=claw?(float)ClawTransformSettings.talonLength(side):1F;
        boolean foldBlade=fold>.001F&&form==PowerForm.BLADE;
        if(fold>.001F&&!foldBlade){
            var cuff=switch(form){
                case CLAWS -> GUARD_CLAW;
                case HAMMERFISTS,MUSCLE_MASS -> GUARD_FIST;
                default -> GUARD_BIND;
            };
            hammer=fold>=1F?cuff:(hammer==null?Shape.IDENTITY:hammer).blend(cuff,fold);
            length+=(1F-length)*fold;
        }
        if(foldBlade)poseStack.pushPose();
        try{
            // The blade has a reverse spur reaching behind the elbow (local Y=-1).
            // A wrist-only scale leaves that spur exposed. Compress both ends about
            // the middle of the forearm, scoped to the two material passes only.
            if(foldBlade){
                poseStack.translate(0,.135F*fold,0);
                poseStack.scale(1F-.63F*fold,1F-.827F*fold,1F-.63F*fold);
            }
            try(var cutting=com.codex.blacklight.client.renderer.ConsumeBladeContact.begin(player,form,model,mirror?"Hand_L":"Hand_R",poseStack,partial)){
                renderMesh(model,mirror ? "Hand_L" : "Hand_R",poseStack,buffer,packedLight,morphProgress,
                        length,wristDelta,distalLimit,hammer,surface,time);
            }
            if(!mirror&&!extendingWhip&&form==PowerForm.WHIPFIST)
                renderMesh(model,"Tip_R",poseStack,buffer,packedLight,morphProgress,1,null,Float.POSITIVE_INFINITY,fold>.001F?hammer:null,surface,time);
        }finally{if(foldBlade)poseStack.popPose();}
        if(authoritative&&mirror && claw && com.codex.blacklight.combat.ConsumeVisual.carrying(com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.GRAB_STAGE)))
            com.codex.blacklight.client.renderer.WhipTetherRenderer.captureGrip(player,poseStack,model.anchor("palm_L",new org.joml.Vector3f(.00267F,.32362F,.07666F)));
        if(authoritative&&!mirror && form==PowerForm.BLADE)
            com.codex.blacklight.client.renderer.WhipTetherRenderer.captureGrip(player,poseStack,model.anchor("bladeGrip_R",new org.joml.Vector3f(-.0636396F,.68F,-.0636396F)));
        if (authoritative&&!mirror && form==PowerForm.WHIPFIST)
            com.codex.blacklight.client.renderer.WhipTetherRenderer.capture(player, poseStack,model.anchor("tether_R",new org.joml.Vector3f(0,.30F,.05F)));
        if (authoritative && form==PowerForm.TENDRILS)
            com.codex.blacklight.client.renderer.WeaponAttackRenderer.captureTendrilArm(player, poseStack, mirror);
        if(authoritative&&!extendingTendril)com.codex.blacklight.client.renderer.WeaponTrailRenderer.capture(player,poseStack,mirror,model);
        LiquidBiomassRenderer.render(poseStack,buffer,packedLight,surface,.44F,time,true);
        }finally{poseStack.popPose();}
    }

    private static void renderMesh(ClawArmModel model,String joint,PoseStack stack,MultiBufferSource buffers,int light,
                                   float progress,float length,org.joml.Matrix4f wrist,float limit,
                                   com.codex.blacklight.combat.WeaponAttackScales.Shape hammer,BiomassSurface.Frame surface,float time) {
        var material=surface.liquid()?LiquidBiomassMaterial.mesh(TEXTURE):RenderType.entityCutoutNoCull(model.texture());
        model.renderJoint(joint,stack,buffers.getBuffer(material),light,OverlayTexture.NO_OVERLAY,progress,length,wrist,limit,hammer,surface,time);
        // Draw only the raised vein faces. Both passes sample identical deformation,
        // clipping and wrist/hammer transforms, so the glow cannot lag behind the limb.
        model.renderJoint(joint,stack,buffers.getBuffer(RenderType.entityTranslucentEmissive(model.emissiveTexture())),
                light,OverlayTexture.NO_OVERLAY,progress,length,wrist,limit,hammer,surface,time,true);
    }

    private static void applyJoint(PoseStack stack, org.joml.Matrix4f joint) {
        com.codex.blacklight.client.renderer.BlacklightBoneRendering.apply(stack,joint);
    }
}
