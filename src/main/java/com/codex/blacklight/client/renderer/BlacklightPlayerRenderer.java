package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BlacklightPlayerModel;
import com.codex.blacklight.client.model.HoodedJacket;
import com.codex.blacklight.client.renderer.layer.BlacklightClawLayer;
import com.codex.blacklight.client.renderer.layer.UtilityPowerLayer;
import com.codex.blacklight.client.PrototypeAnimationController;
import com.codex.blacklight.client.animation.NativeConsumePose;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;

/** Standalone player rendering retains vanilla equipment layers and uses Blacklight's own articulated skin. */
public final class BlacklightPlayerRenderer extends PlayerRenderer {
    private final BlacklightPlayerModel nativeBody;
    /** Dedicated native renderer retains its own rig across optional selectors. */
    public void restoreNativeModel() { if(nativeBody!=null)this.model=nativeBody; }
    @Override public void render(AbstractClientPlayer player,float yaw,float partial,PoseStack stack,
                                 net.minecraft.client.renderer.MultiBufferSource buffers,int light) {
        try(var scope=NativePlayerRenderScope.enter(player)) {
            super.render(player,yaw,partial,stack,buffers,light);
        }
    }
    public record RenderedView(com.codex.blacklight.client.animation.FirstPersonPose.Result result,double gameTime,String route) {
        public RenderedView(com.codex.blacklight.client.animation.FirstPersonPose.Result result,double gameTime){this(result,gameTime,"native arm");}
    }
    /** Native shields need projected bounds only when a diagnostic reads this draw.
     * Snapshot both matrices, since the hand and the projection can change before the read. */
    static final class ViewCapture {
        private final org.joml.Matrix4f frame=new org.joml.Matrix4f(), projection=new org.joml.Matrix4f();
        private com.codex.blacklight.client.model.BlockShieldModel shield;
        private double time;
        private RenderedView view;
        void arm(com.codex.blacklight.client.animation.FirstPersonPose.Result result,double now){
            shield=null;
            view=new RenderedView(result,now);
        }
        void shield(com.codex.blacklight.client.model.BlockShieldModel model,org.joml.Matrix4f base,
                    org.joml.Matrix4f pose,org.joml.Matrix4f lens,double now){
            frame.set(base).mul(pose);
            projection.set(lens);
            time=now;
            shield=model;
            view=null;
        }
        RenderedView read(){
            if(view==null&&shield!=null)
                view=new RenderedView(shield.projectedItem(frame,projection),time,"native shield item");
            return view;
        }
    }
    private static final java.util.Map<AbstractClientPlayer,ViewCapture> VIEWS=new java.util.WeakHashMap<>();
    public static RenderedView renderedView(AbstractClientPlayer player){
        var capture=VIEWS.get(player);
        return capture==null?null:capture.read();
    }
    private final com.codex.blacklight.client.renderer.layer.SymbioteLayer symbiote;
    private final BlacklightClawLayer biological;
    private final UtilityPowerLayer utility;
    private final com.codex.blacklight.client.renderer.layer.SovereignWingLayer wings;
    private final net.minecraft.client.model.PlayerModel<AbstractClientPlayer> handModel;
    private final java.util.Map<HoodedJacket.Sleeve,net.minecraft.client.model.geom.ModelPart> sleeveCache=new java.util.IdentityHashMap<>();
    public void renderCuff(AbstractClientPlayer player,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,int light,boolean left,float growth,boolean guard){
        handModel.attackTime=0;handModel.crouching=false;handModel.swimAmount=0;
        handModel.setupAnim(player,0,0,0,0,0);
        var arm=left?handModel.leftArm:handModel.rightArm;
        arm.xRot=0;
        stack.pushPose();
        try{
            arm.translateAndRotate(stack);
            stack.translate((left?1:-1)*(slimHands?.5F:1F)/16F,-2F/16F,0);
            var out=buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutout(com.codex.blacklight.client.renderer.layer.JacketLayer.FABRIC));
            for(var layer:HoodedJacket.SLEEVES)
                if(layer.visible(growth,guard))cuff(stack,out,light,layer);
        }finally{stack.popPose();}
    }
    private void cuff(PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer out,int light,HoodedJacket.Sleeve layer){
        int tint=layer.color();
        var part=sleeveCache.computeIfAbsent(layer,k->{
            var mesh=new net.minecraft.client.model.geom.builders.MeshDefinition();
            float thickness=k.thickness();
            float w=(slimHands?3:4)+thickness*2;
            mesh.getRoot().addOrReplaceChild("cloth",net.minecraft.client.model.geom.builders.CubeListBuilder.create()
                    .texOffs(0,0).addBox(-w/2,k.y(),-2-thickness,w,k.height(),4+thickness*2),net.minecraft.client.model.geom.PartPose.ZERO);
            return net.minecraft.client.model.geom.builders.LayerDefinition.create(mesh,64,64).bakeRoot();
        });
        part.render(stack,out,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,((tint>>16)&255)/255F,((tint>>8)&255)/255F,(tint&255)/255F,1F);
    }
    private final boolean slimHands;
    private com.codex.blacklight.client.model.BlockShieldModel handShield;
    private com.codex.blacklight.client.model.BlockShieldModel hellerHandShield;
    public BlacklightPlayerRenderer(EntityRendererProvider.Context context,boolean slim) {
        super(context,slim);
        slimHands=slim;handModel=new net.minecraft.client.model.PlayerModel<>(context.bakeLayer(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER),slim);
        this.model=nativeBody=new BlacklightPlayerModel(context.bakeLayer(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER),slim);
        // Keep vanilla equipment effects, but deform its cuboids with our body.
        layers.removeIf(layer->layer instanceof net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<?,?,?>);
        var body=(BlacklightPlayerModel)this.model;
        addLayer(new net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<>(this,
                new com.codex.blacklight.client.model.BlacklightArmorModel(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR),body),
                new com.codex.blacklight.client.model.BlacklightArmorModel(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR),body),context.getModelManager()));
        biological=new BlacklightClawLayer(this);utility=new UtilityPowerLayer(this);
        wings=new com.codex.blacklight.client.renderer.layer.SovereignWingLayer(this);
        symbiote=new com.codex.blacklight.client.renderer.layer.SymbioteLayer(this);
        addLayer(new com.codex.blacklight.client.renderer.layer.JacketLayer(this));
        addLayer(symbiote);
        addLayer(biological);addLayer(utility);addLayer(wings);
    }
    /** YSM owns the body pass; only Blacklight's weapon, shield and wing attachments are drawn here. */
    public void renderYsmAttachments(AbstractClientPlayer player,float partial,PoseStack stack,
            net.minecraft.client.renderer.MultiBufferSource buffers,int light) {
        stack.pushPose();
        try {
            float facing=com.codex.blacklight.client.animation.BlacklightRenderPose.facing(player,partial);
            stack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-facing));
            // YSM decodes Bedrock pivots with an X reflection. Match that basis
            // for attachments as well as the live pose channels.
            stack.scale(-1,1,1);
            stack.scale(-1,-1,1); stack.scale(.9375F*1.5F,.9375F*1.5F,.9375F*1.5F);
            stack.translate(0,-1.501F,0);
            model.prepareMobModel(player,0,0,partial);
            model.setupAnim(player,0,0,player.tickCount+partial,0,0);
            symbiote.render(stack,buffers,light,player,0,0,partial,player.tickCount+partial,0,0);
            biological.render(stack,buffers,light,player,0,0,partial,player.tickCount+partial,0,0);
            utility.render(stack,buffers,light,player,0,0,partial,player.tickCount+partial,0,0);
            wings.render(stack,buffers,light,player,0,0,partial,player.tickCount+partial,0,0);
        } finally { stack.popPose(); }
    }
    public void renderPoweredArm(AbstractClientPlayer player,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,int light,float partial,boolean left,FirstPersonConsumeTendrils.Scene weave,boolean probeOnly) {
        // A plain vanilla model is isolated from the third-person animated skin.
        handModel.attackTime=0;handModel.crouching=false;handModel.swimAmount=0;
        handModel.setupAnim(player,0,0,0,0,0);
        var arm=left?handModel.leftArm:handModel.rightArm;arm.xRot=0;
        stack.pushPose();
        try {
            arm.translateAndRotate(stack);
            stack.translate((left?1:-1)*(slimHands?.5F:1F)/16F,-2F/16F,0);
            var morph=WeaponMorphTracker.sample(player,partial);
            var form=morph.projectionForm(left);
            boolean plated=com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,com.codex.blacklight.power.PowerForm.ARMOR,partial)>0;
            boolean shielded=com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,com.codex.blacklight.power.PowerForm.SHIELD,partial)>0;
            var pose=new com.codex.blacklight.animation.BlacklightPose();
            var weapon=com.codex.blacklight.animation.WeaponMotionClock.sample(com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL),player.level().getGameTime()+partial);
            String preview=com.codex.blacklight.animation.PlayerMotionController.previewKey(player);
            if(preview!=null&&!preview.startsWith("basic_idle"))pose=com.codex.blacklight.animation.MotionLibrary.pose(preview,com.codex.blacklight.animation.PlayerMotionController.elapsed(player,partial),false);
            else if(weapon!=null)pose=com.codex.blacklight.animation.BlacklightPose.interpolatePose(pose,
                    com.codex.blacklight.animation.MotionLibrary.pose(weapon.key(),weapon.seconds(),weapon.looping()),weapon.blend());
            else {
                var action=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_ACTION);
                if(action.active(com.codex.blacklight.animation.PlayerMotionController.actionTime(player,partial))&&(!action.clipId().startsWith("basic_")||action.clipId().equals("basic_jump_charge"))
                        ||com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.GRAB_STAGE)!=com.codex.blacklight.combat.ConsumeVisual.NONE)
                    pose=com.codex.blacklight.client.animation.BlacklightRenderPose.sample(player,partial);
            }
            pose=com.codex.blacklight.client.animation.FirstPersonArmMotion.apply(player,pose,weapon!=null,preview!=null,partial,left,probeOnly);
            var matrices=com.codex.blacklight.animation.PlayerMotionController.skeleton().getPoseMatrices(pose);
            var frame=new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
            var side=left?com.codex.blacklight.client.tuning.ClawTransformSettings.HandSide.LEFT:com.codex.blacklight.client.tuning.ClawTransformSettings.HandSide.RIGHT;
            var hammer=WeaponScaleRenderer.hand(player,partial,left);
            var bounds=java.util.EnumSet.of(form);
            for(var part:morph.parts())if(part.uses(left))bounds.add(part.form());
            var view=com.codex.blacklight.client.animation.FirstPersonPose.projectArm(matrices,plated,
                    (float)com.codex.blacklight.client.tuning.ClawTransformSettings.limbWidth(side),
                    (float)com.codex.blacklight.client.tuning.ClawTransformSettings.talonLength(side),
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix(),frame,form==PowerForm.HAMMERFISTS?hammer.maximumScale():1F,left,
                    bounds,.045F*morph.flow(),
                    weave != null && HeavyConsumeLinks.active(weave.visual().heavyMove()) ? weave.envelope() : 0);
            VIEWS.computeIfAbsent(player,k->new ViewCapture()).arm(view,player.level().getGameTime()+partial);
            if(weave!=null){
                boolean useMesh=plated||morph.visible(left);
                String suffix=left?"_L":"_R";
                var rig=com.codex.blacklight.animation.PlayerMotionController.skeleton();
                var forearmPose=view.matrices()[rig.searchJointByName("Arm"+suffix).getId()];
                var handPose=view.matrices()[rig.searchJointByName("Hand"+suffix).getId()];
                // Plain arms keep Minecraft's static cuboid. Transformed hands use the same matrices as their visible mesh.
                var wrist=useMesh?new net.minecraft.world.phys.Vec3(handPose.getTranslation(new org.joml.Vector3f())):new net.minecraft.world.phys.Vec3(0,.65,-.08);
                var forearm=useMesh?new net.minecraft.world.phys.Vec3(forearmPose.getTranslation(new org.joml.Vector3f())).lerp(wrist,.60):new net.minecraft.world.phys.Vec3(0,.34,-.07);
                var settleWrist=wrist;var settleForearm=forearm;
                if(useMesh&&weave.residue()>.004F){
                    var endpoints=com.codex.blacklight.client.animation.FirstPersonPose.consumeSurface(form,plated,left,view.matrices(),frame,
                            com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix(),
                            (float)com.codex.blacklight.client.tuning.ClawTransformSettings.limbWidth(side),
                            (float)com.codex.blacklight.client.tuning.ClawTransformSettings.talonLength(side),hammer.maximumScale());
                    if(endpoints!=null){
                        settleWrist=new net.minecraft.world.phys.Vec3(endpoints[0]);settleForearm=new net.minecraft.world.phys.Vec3(endpoints[1]);
                    }
                    // During the residue tail lift the actual arm and all its layers together if only a sliver remains on screen.
                    var projection=com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
                    var eye=frame.transformPosition(settleWrist.lerp(settleForearm,.4).toVector3f());
                    if(eye.z<-.10F){
                        var ndc=projection.transformProject(eye,new org.joml.Vector3f());
                        float weight=Math.min(1,weave.residue()*3);
                        float dy=Math.max(0,Math.min(.83F,-.77F-ndc.y));
                        float dx=-Math.copySign(Math.max(0,Math.min(.38F,Math.abs(ndc.x)-.85F)),ndc.x);
                        var shift=new org.joml.Vector3f(dx*(-eye.z)/projection.m00(),dy*(-eye.z)/projection.m11(),0).mul(weight);
                        new org.joml.Matrix4f(frame).invert().transformDirection(shift);
                        stack.translate(shift.x,shift.y,shift.z);
                    }
                }
                FirstPersonConsumeTendrils.draw(player,stack,buffers,light,partial,left,wrist,forearm,settleWrist,settleForearm,weave);
            }
            if(probeOnly)return;
            biological.renderFirstPerson(player,stack,buffers,light,view.matrices(),partial,left?1:0);
            utility.renderFirstPerson(player,stack,buffers,light,view.matrices(),partial,left?1:0);
        }finally{stack.popPose();}
    }
    public void renderPoweredShield(AbstractClientPlayer player,PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,int light,float partial,boolean rightHand) {
        boolean heller=com.codex.blacklight.power.ShieldGuard.dual(player);
        if(heller&&hellerHandShield==null)hellerHandShield=new com.codex.blacklight.client.model.BlockShieldModel("/assets/blacklight/models/shield_heller_spiked.json");
        if(!heller&&handShield==null)handShield=new com.codex.blacklight.client.model.BlockShieldModel();
        var activeShield=heller?hellerHandShield:handShield;
        stack.pushPose();
        try {
            com.codex.blacklight.client.ClientPoseMatrices.multiply(stack,activeShield.itemFrame());
            VIEWS.computeIfAbsent(player,k->new ViewCapture()).shield(activeShield,
                    com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(),stack.last().pose(),
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix(),player.level().getGameTime()+partial);
            activeShield.render(player,stack,buffers,light,partial,false,rightHand);
        }finally{stack.popPose();}
    }
    @Override protected void scale(AbstractClientPlayer player,PoseStack stack,float partial) {
        super.scale(player,stack,partial);
        float scale=com.codex.blacklight.client.model.BlockArmorModel.get().bodyScale(player,partial);
        stack.scale(scale,scale,scale);
    }
    @Override protected void setupRotations(AbstractClientPlayer player,PoseStack stack,float bob,float bodyYaw,float partial) {
        float facing=com.codex.blacklight.client.animation.BlacklightRenderPose.facing(player,partial);
        super.setupRotations(player,stack,bob,facing,partial);
    }
}
