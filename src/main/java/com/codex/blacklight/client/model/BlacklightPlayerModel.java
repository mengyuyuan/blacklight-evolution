package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.*;
import com.codex.blacklight.client.tuning.MercerAppearance;
import com.codex.blacklight.client.animation.BlacklightRenderPose;
import com.codex.blacklight.client.renderer.BlacklightBoneRendering;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.client.renderer.layer.JacketLayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.codex.blacklight.combat.ConsumeGrip;
import com.codex.blacklight.combat.ConsumeGiverEffect;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original CPU skin mesh. Subdivided standard skin surfaces stay connected through the authored pose. */
public final class BlacklightPlayerModel extends PlayerModel<AbstractClientPlayer> {
    private NativeModelPartState authoredParts;
    static final class BakedVertex {
        final float px, py, pz, nx, ny, nz, u, v, secondWeight, footFactor;
        final int first, second, legJoint, kneeJoint;
        BakedVertex(float px, float py, float pz, float nx, float ny, float nz, float u, float v,
                    int first, int second, float secondWeight, int legJoint, int kneeJoint, float footFactor) {
            this.px = px; this.py = py; this.pz = pz;
            this.nx = nx; this.ny = ny; this.nz = nz;
            this.u = u; this.v = v;
            this.first = first; this.second = second; this.secondWeight = secondWeight;
            this.legJoint = legJoint; this.kneeJoint = kneeJoint; this.footFactor = footFactor;
        }
    }
    private static final class SkinPiece {
        final String bone;
        final ModelPart visibility;
        final float x, y, z, w, h, d, u, v, from, to, inflation;
        final int anatomy;
        final SkinPatch vertices;
        final SkinPatch bridgeVertices;
        final SkinPatch wrist;
        SkinPiece(String bone, ModelPart visibility, float x, float y, float z,
                  float w, float h, float d, float u, float v, float from, float to, float inflation, int anatomy,
                  SkinPatch vertices, SkinPatch bridgeVertices, SkinPatch wrist) {
            this.bone = bone; this.visibility = visibility;
            this.x = x; this.y = y; this.z = z; this.w = w; this.h = h; this.d = d;
            this.u = u; this.v = v; this.from = from; this.to = to; this.inflation = inflation;
            this.anatomy = anatomy; this.vertices = vertices; this.bridgeVertices = bridgeVertices; this.wrist = wrist;
        }
    }
    private final List<SkinPiece> pieces = new ArrayList<>();
    private final int[] skinDirections;
    private final int headBone, chestBone, armRBone, armLBone, thighRBone, thighLBone, toolRBone, toolLBone, legRBone, kneeRBone, legLBone, kneeLBone;
    private final Matrix4f projectConversion = new Matrix4f().translation(0, 1.501F, 0).scale(-1, -1, 1);
    private final Matrix4f projectInvConversion = new Matrix4f(projectConversion).invert();
    private final Matrix4f projectMatrix = new Matrix4f();
    private final Quaternionf projectQuat = new Quaternionf();
    private final Vector3f projectEuler = new Vector3f(), projectScale = new Vector3f();
    private Matrix4f[] matrices;
    private MercerRig.Frame mercerFrame;
    private final Matrix4f[] bindInverse;
    private Matrix4f[] skinMatrices,scratchSkinMatrices;
    private Matrix3f[] skinNormals,scratchSkinNormals;
    private boolean rightBiological,leftBiological;
    private AbstractClientPlayer renderedPlayer;
    private float renderPartial,footSkinWeight;
    private final SkinFrame skinFrame=new SkinFrame();
    private long skinGeneration;
    private final Vector3f vertexPoint=new Vector3f(), vertexOther=new Vector3f(), vertexPosition=new Vector3f(), vertexNormal=new Vector3f(), vertexFirstNormal=new Vector3f();
    public BlacklightPlayerModel(ModelPart root, boolean slim) {
        super(root, slim);
        slimJacket=slim;
        var skeleton = PlayerMotionController.skeleton();
        headBone = skeleton.searchJointByName("Head").getId();
        chestBone = skeleton.searchJointByName("Chest").getId();
        armRBone = skeleton.searchJointByName("Arm_R").getId();
        armLBone = skeleton.searchJointByName("Arm_L").getId();
        thighRBone = skeleton.searchJointByName("Thigh_R").getId();
        thighLBone = skeleton.searchJointByName("Thigh_L").getId();
        toolRBone = skeleton.searchJointByName("Tool_R").getId();
        toolLBone = skeleton.searchJointByName("Tool_L").getId();
        legRBone = skeleton.searchJointByName("Leg_R").getId();
        kneeRBone = skeleton.searchJointByName("Knee_R").getId();
        legLBone = skeleton.searchJointByName("Leg_L").getId();
        kneeLBone = skeleton.searchJointByName("Knee_L").getId();
        bindInverse = skeleton.getPoseMatrices(new BlacklightPose());
        for (var matrix : bindInverse) matrix.invert();
        add("Head", head, -4,-8,-4,8,8,8,0,0,0,8,0,ConsumeAnatomy.HEAD);
        add("Head", hat, -4,-8,-4,8,8,8,32,0,0,8,.5F,ConsumeAnatomy.HEAD);
        add("neck", head, -1.5F,-1,-1.5F,3,2.5F,3,8,8,0,2.5F,0,ConsumeAnatomy.HEAD);
        split("Chest","Torso",body,-4,0,-2,8,12,4,16,16,0,ConsumeAnatomy.BODY);
        split("Chest","Torso",jacket,-4,0,-2,8,12,4,16,32,.25F,ConsumeAnatomy.BODY);
        float armWidth=slim?3:4;
        split("Arm_R","Hand_R",rightArm,-5-armWidth+1,0,-2,armWidth,12,4,40,16,0,ConsumeAnatomy.RIGHT_ARM);
        split("Arm_L","Hand_L",leftArm,5-1,0,-2,armWidth,12,4,32,48,0,ConsumeAnatomy.LEFT_ARM);
        split("Arm_R","Hand_R",rightSleeve,-5-armWidth+1,0,-2,armWidth,12,4,40,32,.25F,ConsumeAnatomy.RIGHT_ARM);
        split("Arm_L","Hand_L",leftSleeve,5-1,0,-2,armWidth,12,4,48,48,.25F,ConsumeAnatomy.LEFT_ARM);
        split("Thigh_R","Leg_R",rightLeg,-3.9F,12,-2,4,12,4,0,16,0,ConsumeAnatomy.RIGHT_LEG);
        split("Thigh_L","Leg_L",leftLeg,-.1F,12,-2,4,12,4,16,48,0,ConsumeAnatomy.LEFT_LEG);
        split("Thigh_R","Leg_R",rightPants,-3.9F,12,-2,4,12,4,0,32,.25F,ConsumeAnatomy.RIGHT_LEG);
        split("Thigh_L","Leg_L",leftPants,-.1F,12,-2,4,12,4,0,48,.25F,ConsumeAnatomy.LEFT_LEG);
        // Base skin, overlays, wrist cutouts and shoulder bridges use the same
        // palette. Match exact weights only, and never carry values across draws.
        var patches=new ArrayList<SkinPatch>();
        for(var piece:pieces) {
            patches.add(piece.vertices);
            if(piece.bridgeVertices!=null)patches.add(piece.bridgeVertices);
            if(piece.wrist!=null)patches.add(piece.wrist);
        }
        skinDirections=SkinPatch.shareDirections(patches);
    }
    private void add(String bone,ModelPart visibility,float x,float y,float z,float w,float h,float d,float u,float v,float from,float to,float inflation,int anatomy) {
        SkinPatch verts = bakeCube(bone, x, y, z, w, h, d, u, v, from, to, inflation, anatomy);
        SkinPatch bridge = (from == 0 && (anatomy == ConsumeAnatomy.RIGHT_ARM || anatomy == ConsumeAnatomy.LEFT_ARM))
                ? bakeCube(bone, x, y, z, w, h, d, u, v, 0, 2, inflation, anatomy) : null;
        SkinPatch wrist=from>0 && (visibility==leftArm || visibility==rightArm)
                ?bakeCube(bone,x,y,z,w,h,d,u,v,8,to,inflation,anatomy):null;
        pieces.add(new SkinPiece(bone,visibility,x,y,z,w,h,d,u,v,from,to,inflation,anatomy,verts,bridge,wrist));
    }
    private void split(String upper,String lower,ModelPart visible,float x,float y,float z,float w,float h,float d,float u,float v,float inflation,int anatomy) {
        add(upper,visible,x,y,z,w,h,d,u,v,0,h/2,inflation,anatomy);
        add(lower,visible,x,y,z,w,h,d,u,v,h/2,h,inflation,anatomy);
    }
    @Override public void prepareMobModel(AbstractClientPlayer player,float swing,float amount,float partial) {
        // This is the exact interpolation interval passed to this entity render,
        // including paused/frozen rendering; the global timer can be different.
        renderPartial=partial;
        super.prepareMobModel(player,swing,amount,partial);
    }
    @Override public void setupAnim(AbstractClientPlayer player,float swing,float amount,float age,float yaw,float pitch) {
        renderedPlayer=player;
        super.setupAnim(player,swing,amount,age,yaw,pitch);
        resetNativeVisibility(player);
        float partial=renderPartial;
        pose(MercerAppearance.fitting(player)?MercerAppearance.samplePreview():BlacklightRenderPose.sample(player,partial));
        footSkinWeight=0;
        if(com.codex.blacklight.registry.ModAttachments.getData(player,com.codex.blacklight.registry.ModAttachments.PLAYER_STATE).getActivePower()==com.codex.blacklight.power.PowerForm.BACKSPINES){
            footSkinWeight=com.codex.blacklight.client.renderer.RoofPerformance.projectPlayer(player,partial,matrices);
            com.codex.blacklight.client.renderer.QuillReception.pose(player,partial,matrices);
        }
        else if(player.onGround()){
            var attack=com.codex.blacklight.registry.ModAttachments.getData(player,com.codex.blacklight.registry.ModAttachments.WEAPON_VISUAL);
            if(com.codex.blacklight.combat.HammerQuakeContact.owns(attack.spec())){
                var clock=com.codex.blacklight.animation.WeaponMotionClock.sample(attack,player.level().getGameTime()+(double)partial);
                if(clock!=null)footSkinWeight=attack.charging()
                        ?net.minecraft.util.Mth.clamp(clock.seconds()/.06F,0,1)
                        :net.minecraft.util.Mth.clamp((1.36F-clock.seconds())/.045F,0,1);
            }
        }
        mercerFrame=com.codex.blacklight.client.compat.YsmAppearanceBridge.frame(player);
        // Ordinary equipment layers copy ModelPart transforms. Project the same
        // authored pose into their native frame so equipment follows the body.
        project(head,headBone);project(hat,headBone);project(body,chestBone);project(jacket,chestBone);
        project(rightArm,armRBone);project(rightSleeve,armRBone);project(leftArm,armLBone);project(leftSleeve,armLBone);
        project(rightLeg,thighRBone);project(rightPants,thighRBone);project(leftLeg,thighLBone);project(leftPants,thighLBone);
        var armor=BlockArmorModel.get();
        if(armor.covers(player,"head",partial)){head.visible=false;hat.visible=false;}
        if(armor.covers(player,"torso",partial)){body.visible=false;jacket.visible=false;}
        if(armor.covers(player,"left_arm",partial)){leftArm.visible=false;leftSleeve.visible=false;}
        if(armor.covers(player,"right_arm",partial)){rightArm.visible=false;rightSleeve.visible=false;}
        if(armor.covers(player,"left_leg",partial)){leftLeg.visible=false;leftPants.visible=false;}
        if(armor.covers(player,"right_leg",partial)){rightLeg.visible=false;rightPants.visible=false;}
        var state=com.codex.blacklight.registry.ModAttachments.getData(player, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);
        var form=state.getActivePower();
        rightBiological=leftBiological=false;
        leftCovered=rightCovered=false;
        if(state.isPrototypeMode()) {
            var morph=com.codex.blacklight.client.renderer.WeaponMorphTracker.sample(player,partial);
            leftCovered=HoodedJacket.coversForearm(morph.coverage(true));
            rightCovered=HoodedJacket.coversForearm(morph.coverage(false));
            rightBiological=morph.coverage(false)>=.72F;
            leftBiological=morph.coverage(true)>=.72F;
            if(rightBiological){rightArm.visible=false;rightSleeve.visible=false;}
            if(leftBiological){leftArm.visible=false;leftSleeve.visible=false;}
            if(armor.covers(player,"right_arm",partial))rightBiological=false;
            if(armor.covers(player,"left_arm",partial))leftBiological=false;
        }
        jacketFit=HoodedJacket.Fit.NONE;
        legwear=HoodedJacket.Legwear.NONE;
        int choice=mercerFrame==null?MercerAppearance.jacketChoice(player):0;
        if(choice!=0){
            var chest=player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            boolean elytra=chest.is(net.minecraft.world.item.Items.ELYTRA);
            boolean cloak=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.CAPE)
                    && player.getCloakTextureLocation()!=null;
            legwear=HoodedJacket.Legwear.of(choice,
                    !player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS).isEmpty(),
                    !player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty());
            jacketFit=HoodedJacket.Fit.of(com.codex.blacklight.client.tuning.JacketPreference.jacketCut(choice),!head.visible || armor.regionGrowth(player,"head",partial)>.12F
                    || !player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty(),
                    !body.visible || !chest.isEmpty()&&!elytra,elytra || cloak);
            if(jacketFit.body){jacket.visible=false;leftSleeve.visible=false;rightSleeve.visible=false;}
            if(jacketFit.up)hat.visible=false;
        }
        if(authoredParts==null)authoredParts=new NativeModelPartState(head,hat,body,jacket,
                rightArm,rightSleeve,leftArm,leftSleeve,rightLeg,rightPants,leftLeg,leftPants);
        authoredParts.capture();
    }
    private void resetNativeVisibility(AbstractClientPlayer player) {
        // Foreign humanoid animation hooks may already have hidden severed limbs
        // during super.setupAnim. Blacklight builds a complete native body, then
        // applies its own armor/weapon masks below. Retain vanilla skin toggles.
        setAllVisible(!player.isSpectator());
        head.visible=true;
        hat.visible=player.isSpectator()||player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.HAT);
        if(player.isSpectator())return;
        jacket.visible=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.JACKET);
        rightSleeve.visible=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.RIGHT_SLEEVE);
        leftSleeve.visible=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.LEFT_SLEEVE);
        rightPants.visible=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.RIGHT_PANTS_LEG);
        leftPants.visible=player.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.LEFT_PANTS_LEG);
    }
    private void project(ModelPart part,int boneId) {
        var bind=part.getInitialPose();
        var matrix=projectMatrix.set(projectInvConversion).mul(matrices()[boneId]).mul(bindInverse[boneId]).mul(projectConversion)
                .translate(bind.x/16,bind.y/16,bind.z/16);
        var rotation=matrix.getUnnormalizedRotation(projectQuat).normalize().getEulerAnglesZYX(projectEuler);
        part.x=matrix.m30()*16;part.y=matrix.m31()*16;part.z=matrix.m32()*16;
        part.xRot=rotation.x;part.yRot=rotation.y;part.zRot=rotation.z;
        var scale=matrix.getScale(projectScale);part.xScale=scale.x;part.yScale=scale.y;part.zScale=scale.z;
    }
    /** Shared final pose input for the native skin and its equipment projection. */
    public void pose(BlacklightPose pose) { matrices=PlayerMotionController.skeleton().getPoseMatrices(pose); }
    public MercerRig.Frame mercerFrame() { return mercerFrame; }
    public Matrix4f[] matrices() { return mercerFrame==null?matrices:mercerFrame.attachments(); }
    @Override public void renderToBuffer(PoseStack stack,VertexConsumer out,int light,int overlay,float red,float green,float blue,float alpha) {
        // Some mods reset limb visibility/poses after setupAnim, even for custom
        // PlayerModel subclasses (e.g. The Boys' regeneration renderer). Restore
        // only this body's authored projection, immediately before its draw;
        // vanilla equipment layers then copy the same pose. Foreign players,
        // effects, ticking and the renderer's pose-stack transforms stay intact.
        if(authoredParts!=null&&com.codex.blacklight.client.renderer.NativePlayerRenderScope.owns(renderedPlayer))
            authoredParts.restore();
        int color=((int)(alpha*255)<<24)|((int)(red*255)<<16)|((int)(green*255)<<8)|(int)(blue*255);
        if(matrices==null){super.renderToBuffer(stack,out,light,overlay,red,green,blue,alpha);return;}
        int count=mercerFrame==null?matrices.length:mercerFrame.skin().length;
        var client=net.minecraft.client.Minecraft.getInstance();
        // In first person our body can be a shadow-only draw. Do not populate an unused position cache.
        boolean shadow=com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        boolean share=mercerFrame==null && renderedPlayer!=null
                && (client.getCameraEntity()!=renderedPlayer || !client.options.getCameraType().isFirstPerson())
                && com.codex.blacklight.client.ShaderPackCompat.active();
        long previousGeneration=skinGeneration;
        skinGeneration=skinFrame.begin(com.codex.blacklight.client.ShaderPackCompat.renderFrame(),
                renderedPlayer==null?-1:renderedPlayer.getId(),footSkinWeight,matrices,share);
        if(mercerFrame==null){
            if(scratchSkinMatrices==null||scratchSkinMatrices.length!=count){
                scratchSkinMatrices=new Matrix4f[count];scratchSkinNormals=new Matrix3f[count];
                for(int i=0;i<count;i++){scratchSkinMatrices[i]=new Matrix4f();scratchSkinNormals[i]=new Matrix3f();}
            }
            if(skinGeneration==0 || previousGeneration!=skinGeneration)
                skinFrame.prepare(matrices,bindInverse,scratchSkinMatrices,scratchSkinNormals,shadow && !share);
            skinMatrices=scratchSkinMatrices;skinNormals=scratchSkinNormals;
        }else{
            if(scratchSkinNormals==null||scratchSkinNormals.length!=count){
                scratchSkinNormals=new Matrix3f[count];
                for(int i=0;i<count;i++)scratchSkinNormals[i]=new Matrix3f();
            }
            for(int i=0;i<count;i++)scratchSkinNormals[i].set(mercerFrame.skin()[i]).invert().transpose();
            skinMatrices=mercerFrame.skin();skinNormals=scratchSkinNormals;
        }
        stack.pushPose();BlacklightBoneRendering.skeletonFrame(stack);
        try {
            // All four consumers need a world camera and reject the shadow pass.
            if(!shadow){
                if(renderedPlayer!=null)com.codex.blacklight.client.renderer.QuillReception.captureBack(renderedPlayer,stack,matrices());
                com.codex.blacklight.client.renderer.ConsumeTrauma.sampleActor(renderedPlayer,stack,matrices(),skinMatrices,renderPartial);
                if(renderedPlayer!=null&&com.codex.blacklight.registry.ModAttachments.getData(renderedPlayer, com.codex.blacklight.registry.ModAttachments.DEVASTATOR_VISUAL).kind()>=0)
                    com.codex.blacklight.client.renderer.DevastatorEffectRenderer.captureBody(renderedPlayer,stack,matrices());
                if(renderedPlayer!=null)
                    com.codex.blacklight.client.renderer.WallRunStreamlineRenderer.captureBody(renderedPlayer,stack,matrices(),renderPartial);
            }
            if(mercerFrame!=null) {
                MercerPlayerMesh.get().render(this,renderedPlayer,renderPartial,stack,out,light,overlay,color,
                        skinMatrices,skinNormals,rightBiological,leftBiological);
                return;
            }
            try(var group=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)){
                if(group!=null)java.util.Arrays.fill(skinDirections,-1);
                for(var piece:pieces) {
                    SkinPatch verts=piece.vertices;
                    if(!piece.visibility.visible) {
                        boolean bridge=piece.anatomy==ConsumeAnatomy.RIGHT_ARM?rightBiological:piece.anatomy==ConsumeAnatomy.LEFT_ARM&&leftBiological;
                        if(!bridge||piece.from!=0||piece.bridgeVertices==null)continue;
                        // The shoulder band shares its top vertices with the chest.
                        // Its lower vertices overlap the biological shoulder cap.
                        verts=piece.bridgeVertices;
                    }else if(jacketFit.body && (piece.visibility==leftArm && leftCovered || piece.visibility==rightArm && rightCovered)){
                        // A sharply bent arm can fold the underlying skin through the sleeve.
                        // Keep only the hand and its overlap at the wrist until the forearm opens.
                        if(piece.wrist==null)continue;
                        verts=piece.wrist;
                    }
                    if(out instanceof ConsumeAnatomy.Consumer anatomy)anatomy.anatomy(piece.anatomy);
                    renderBaked(verts,stack,out,light,overlay,color,0,0,group,skinDirections);
                }
            }
        }finally{stack.popPose();}
    }
    @Override public void translateToHand(HumanoidArm arm,PoseStack stack) {
        if(matrices==null){super.translateToHand(arm,stack);return;}
        BlacklightBoneRendering.skeletonFrame(stack);
        BlacklightBoneRendering.apply(stack,matrices()[arm==HumanoidArm.RIGHT?toolRBone:toolLBone]);
        // ItemInHandLayer expects a vanilla arm frame at the wrist.
        stack.scale(-1,-1,1);
    }
    private SkinPatch bakeCube(String bone, float x, float y, float z, float w, float h, float d,
                                   float u, float v, float from, float to, float inflation, int anatomy) {
        var out = new ArrayList<BakedVertex>();
        float a=inflation;
        float x0=(x-a)/16,x1=(x+w+a)/16,z0=(z-a)/16,z1=(z+d+a)/16;
        float y0=(y+from-(from==0?a:0))/16,y1=(y+to+(to==h?a:0))/16;
        float row=v+d;
        boolean neck = bone.equals("neck");
        boolean hood=anatomy==ConsumeAnatomy.HEAD && bone.equals("jacket");
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x0,y0,z1},{x0,y0,z0},{x0,y1,z0},{x0,y1,z1}},-1,0,0,u,row+from,u+d,row+to);
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x0,y0,z0},{x1,y0,z0},{x1,y1,z0},{x0,y1,z0}},0,0,-1,u+d,row+from,u+d+w,row+to);
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x1,y0,z0},{x1,y0,z1},{x1,y1,z1},{x1,y1,z0}},1,0,0,u+d+w,row+from,u+2*d+w,row+to);
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x1,y0,z1},{x0,y0,z1},{x0,y1,z1},{x1,y1,z1}},0,0,1,u+2*d+w,row+from,u+2*d+2*w,row+to);
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x0,y0,z1},{x1,y0,z1},{x1,y0,z0},{x0,y0,z0}},0,-1,0,u+d,v,u+d+w,v+d);
        bakeFace(out,anatomy,neck,hood,y,from,to,new float[][]{{x0,y1,z0},{x1,y1,z0},{x1,y1,z1},{x0,y1,z1}},0,1,0,u+d+w,v,u+d+2*w,v+d);
        return new SkinPatch(out);
    }
    private void bakeFace(List<BakedVertex> out, int anatomy, boolean neck, boolean hood, float pieceY, float from, float to,
                          float[][] points, float nx, float ny, float nz, float u0, float v0, float u1, float v1) {
        if(hood){
            // Split at the central fold before shaping. The skin and helmet keep their vanilla geometry.
            if(points[0][0]*points[1][0]<0){
                float[] top={0,points[0][1],points[0][2]},bottom={0,points[3][1],points[3][2]};
                float mid=(u0+u1)*.5F;
                bakeFace(out,anatomy,neck,true,pieceY,from,to,new float[][]{points[0],top.clone(),bottom.clone(),points[3]},nx,ny,nz,u0,v0,mid,v1);
                bakeFace(out,anatomy,neck,true,pieceY,from,to,new float[][]{top,points[1],points[2],bottom},nx,ny,nz,mid,v0,u1,v1);
                return;
            }
            for(var point:points)HoodedJacket.drape(point);
            var normal=new Vector3f(points[1]).sub(new Vector3f(points[0]))
                    .cross(new Vector3f(points[3]).sub(new Vector3f(points[0]))).normalize();
            if(normal.dot(nx,ny,nz)<0)normal.negate();
            nx=normal.x;ny=normal.y;nz=normal.z;
        }
        int columns=1;
        int rows=anatomy==ConsumeAnatomy.HEAD&&!neck?1:Math.max(1,(int)Math.ceil(Math.abs(points[3][1]-points[0][1])*16));
        for(int row=0;row<rows;row++)for(int column=0;column<columns;column++) {
            float a=column/(float)columns,b=(column+1)/(float)columns,c=row/(float)rows,d=(row+1)/(float)rows;
            bakeVertex(out,anatomy,neck,pieceY,from,to,points,nx,ny,nz,a,d,u0+(u1-u0)*a,v0+(v1-v0)*d);
            bakeVertex(out,anatomy,neck,pieceY,from,to,points,nx,ny,nz,b,d,u0+(u1-u0)*b,v0+(v1-v0)*d);
            bakeVertex(out,anatomy,neck,pieceY,from,to,points,nx,ny,nz,b,c,u0+(u1-u0)*b,v0+(v1-v0)*c);
            bakeVertex(out,anatomy,neck,pieceY,from,to,points,nx,ny,nz,a,c,u0+(u1-u0)*a,v0+(v1-v0)*c);
        }
    }
    private void bakeVertex(List<BakedVertex> out, int anatomy, boolean neck, float pieceY, float from, float to,
                            float[][] points, float nx, float ny, float nz, float u, float v, float textureU, float textureV) {
        Vector3f p=new Vector3f(points[0]).lerp(new Vector3f(points[1]),u);
        float bottomX=points[3][0]+(points[2][0]-points[3][0])*u;
        float bottomY=points[3][1]+(points[2][1]-points[3][1])*u;
        float bottomZ=points[3][2]+(points[2][2]-points[3][2])*u;
        p.lerp(new Vector3f(bottomX,bottomY,bottomZ),v);
        // Clothing inflation uses the base skin's weight, keeping copied layers attached.
        float modelY=pieceY+net.minecraft.util.Mth.clamp(p.y*16-pieceY,from,to);
        var weight=BlacklightSkinWeights.sample(anatomy,modelY,neck);
        var skeleton=PlayerMotionController.skeleton();
        int first=skeleton.searchJointByName(weight.first()).getId(),second=skeleton.searchJointByName(weight.second()).getId();
        float footFactor=0F;
        int legJoint=0, kneeJoint=0;
        if(modelY>21&&(anatomy==ConsumeAnatomy.RIGHT_LEG||anatomy==ConsumeAnatomy.LEFT_LEG)){
            float w=net.minecraft.util.Mth.clamp((modelY-21)/2,0,1);
            footFactor=w*w*(3-2*w);
            boolean right=anatomy==ConsumeAnatomy.RIGHT_LEG;
            legJoint=right?legRBone:legLBone;
            kneeJoint=right?kneeRBone:kneeLBone;
        }
        trackJoint(first);
        trackJoint(second);
        if(footFactor>0){trackJoint(legJoint);trackJoint(kneeJoint);}
        out.add(new BakedVertex(-p.x,1.501F-p.y,p.z,-nx,-ny,nz,textureU/64,textureV/64,
                first,second,weight.secondWeight(),legJoint,kneeJoint,footFactor));
    }
    // Jacket panels may be baked lazily after this draw's body has already been prepared.
    private void trackJoint(int joint){
        if(skinFrame.include(joint) && skinMatrices!=null && skinMatrices==scratchSkinMatrices)
            SkinFrame.prepareJoint(joint,matrices,bindInverse,scratchSkinMatrices,scratchSkinNormals);
    }
    // Match the back face's exact rows and bone weights. A small offset keeps the
    // print above the leather but below the seams. Transparent margins clear the hood.
    private SkinPatch bakeBackPrint(){
        var p=HoodedJacket.SHELL;
        float x0=p.x()/16,x1=(p.x()+p.w())/16,y0=p.y()/16,y1=(p.y()+p.h())/16;
        float z=(p.z()+p.d()+.08F)/16;
        var vertices=new ArrayList<BakedVertex>();
        bakeFace(vertices,p.anatomy(),false,false,p.y(),0,p.h(),
                new float[][]{{x1,y0,z},{x0,y0,z},{x0,y1,z},{x1,y1,z}},0,0,1,0,0,64,64);
        return new SkinPatch(vertices);
    }
    private SkinPatch backPrint;
    private record JacketPiece(HoodedJacket.Panel panel,SkinPatch vertices){}
    private final boolean slimJacket;
    private boolean leftCovered,rightCovered;
    private java.util.List<JacketPiece> jacketParts;
    private int[] jacketDirections;
    private HoodedJacket.Fit jacketFit=HoodedJacket.Fit.NONE;
    private HoodedJacket.Legwear legwear=HoodedJacket.Legwear.NONE;
    public boolean hasClothing(AbstractClientPlayer player){
        return player==renderedPlayer && (jacketFit!=HoodedJacket.Fit.NONE || legwear!=HoodedJacket.Legwear.NONE);
    }
    public void renderJacket(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffers,int light){
        if(player!=renderedPlayer || matrices==null || skinMatrices==null || mercerFrame!=null)return;
        if(jacketParts==null){
            jacketParts=new ArrayList<>();
            for(var p:HoodedJacket.panels(slimJacket)){
                var vertices=bakeCube("jacket",p.x(),p.y(),p.z(),p.w(),p.h(),p.d(),0,0,0,p.h(),0,p.anatomy());
                jacketParts.add(new JacketPiece(p,vertices));
            }
            jacketDirections=SkinPatch.shareDirections(jacketParts.stream().map(JacketPiece::vertices).toList());
        }
        var camera=net.minecraft.client.Minecraft.getInstance().getCameraEntity();
        boolean far=camera!=null && player.distanceToSqr(camera)>32*32 && !MercerAppearance.fitting(player);
        var fabric=far||MercerAppearance.fitting(player)?com.codex.blacklight.client.animation.TravelInertia.Frame.REST
                :com.codex.blacklight.animation.PlayerMotionController.inertia(player,renderPartial);
        var stage=ModAttachments.peekData(player,ModAttachments.GRAB_STAGE,ConsumeVisual.NONE);
        var morph=com.codex.blacklight.client.renderer.WeaponMorphTracker.sample(player,renderPartial);
        float leftGrowth=morph.coverage(true),rightGrowth=morph.coverage(false);
        boolean shield=stage==ConsumeVisual.NONE && com.codex.blacklight.power.UtilityPowerSystem.visualWeight(
                player,com.codex.blacklight.power.PowerForm.SHIELD,renderPartial)>.35F;
        boolean dual=shield&&com.codex.blacklight.power.ShieldGuard.dual(player);
        boolean wings=com.codex.blacklight.movement.WingFlightSystem.equipped(player);
        float flare=HoodedJacket.flare(0,0,0,stage!=ConsumeVisual.NONE);
        if(wings&&com.codex.blacklight.movement.WingFlightSystem.flying(player))flare=Math.max(flare,.79F);
        if(far)flare=0;
        else if(MercerAppearance.fitting(player))flare=MercerAppearance.previewFlare();
        var scene=ModAttachments.peekData(player,ModAttachments.CONSUME_BODY_VISUAL,ConsumeVisual.EMPTY);
        float flow=0;
        if(scene.active()&&scene.consumerId()==player.getId()){
            float start=ConsumeGiverEffect.exteriorStart(scene);
            if(Float.isFinite(start))flow=(scene.elapsed(player.level().getGameTime(),renderPartial)/20F-start)/1.42F;
        }
        stack.pushPose();
        try{
            BlacklightBoneRendering.skeletonFrame(stack);
            var out=buffers.getBuffer(RenderType.entityCutout(JacketLayer.FABRIC));
            try(var group=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)){
                if (group!=null) java.util.Arrays.fill(jacketDirections,-1);
                for(var piece:jacketParts){
                    var p=piece.panel();
                    if(p.anatomy()==ConsumeAnatomy.LEFT_LEG || p.anatomy()==ConsumeAnatomy.RIGHT_LEG){
                        if(!legwear.accepts(p,far) || !(p.anatomy()==ConsumeAnatomy.LEFT_LEG?leftLeg:rightLeg).visible)continue;
                    }else if(!jacketFit.accepts(p,far))continue;
                    if(p.anatomy()==ConsumeAnatomy.BODY&&!body.visible || p.anatomy()==ConsumeAnatomy.HEAD&&!head.visible)continue;
                    if(p.anatomy()==ConsumeAnatomy.LEFT_ARM && (!leftArm.visible || leftBiological))continue;
                    if(p.anatomy()==ConsumeAnatomy.RIGHT_ARM && (!rightArm.visible || rightBiological))continue;
                    boolean left=p.anatomy()==ConsumeAnatomy.LEFT_ARM;
                    if(!HoodedJacket.show(p,left?leftGrowth:rightGrowth,left?shield:dual,wings))continue;
                    if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(p.anatomy());
                    float seam=Math.signum(-p.x()-p.w()*.5F);
                    float spread=p.anatomy()==ConsumeAnatomy.BODY?Math.max(flare,fabric.panel(seam,p.z()<-2.45F)):0;
                    int color=HoodedJacket.weave(p,flow,ConsumeGrip.lead(scene.grip()));
                    renderBaked(piece.vertices(),stack,out,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,color,
                            spread,p.z()<-2.45F?seam:0,group,jacketDirections);
                }
            }
            if(body.visible && jacketFit.showBackPrint(far) && MercerAppearance.dragonAvailable()){
                if(backPrint==null)backPrint=bakeBackPrint();
                var ink=buffers.getBuffer(RenderType.entityCutout(JacketLayer.DRAGON));
                if(ink instanceof ConsumeAnatomy.Consumer c)c.anatomy(ConsumeAnatomy.BODY);
                renderBaked(backPrint,stack,ink,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                        0xffffffff,Math.max(flare,fabric.panel(0,false)),0);
            }
        }finally{stack.popPose();}
    }
    private void renderBaked(SkinPatch verts,PoseStack stack,VertexConsumer out,int light,int overlay,int color,
                             float spread,float flap) {
        try(var page=(verts.corners.length&15)==0?com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out):null){
            renderBaked(verts,stack,out,light,overlay,color,spread,flap,page,null);
        }
    }
    private void renderBaked(SkinPatch verts,PoseStack stack,VertexConsumer out,int light,int overlay,int color,
                             float spread,float flap,com.codex.blacklight.client.renderer.ShaderQuads page,int[] directions) {
        var last = stack.last();
        var pose = last.pose();
        float[] xyz = verts.xyz;
        int offset = 0;
        float[] local=null;
        if(skinGeneration!=0){
            if(verts.local==null)verts.local=new float[xyz.length];
            local=verts.local;
        }
        if(local!=null && verts.generation==skinGeneration && verts.spread==spread && verts.flap==flap) {
            for(int at=0;at<xyz.length;at+=3) {
                pose.transformPosition(local[at],local[at+1],local[at+2],vertexPosition);
                xyz[at]=vertexPosition.x;
                xyz[at+1]=vertexPosition.y;
                xyz[at+2]=vertexPosition.z;
            }
        } else {
            for (var v : verts.positions) {
                int first=v.first, second=v.second;
                float weight=v.secondWeight;
                if (footSkinWeight>0 && v.footFactor>0) {
                    first=v.legJoint;
                    second=v.kneeJoint;
                    weight=v.footFactor*footSkinWeight;
                }
                float x=v.px, y=v.py, z=v.pz;
                if (spread>0) {
                    float open=spread*HoodedJacket.hem((1.501F-y)*16);
                    x+=open*flap*.052F;
                    y+=open*.046F;
                    z+=open*(z<0?-.046F:.061F);
                }
                var position=skinMatrices[first].transformPosition(vertexPosition.set(x,y,z));
                if (first!=second && weight!=0)
                    position.lerp(skinMatrices[second].transformPosition(vertexOther.set(x,y,z)),weight);
                if(local!=null){
                    local[offset]=position.x;
                    local[offset+1]=position.y;
                    local[offset+2]=position.z;
                }
                pose.transformPosition(position);
                xyz[offset++]=position.x;
                xyz[offset++]=position.y;
                xyz[offset++]=position.z;
            }
            verts.generation=skinGeneration;
            verts.spread=spread;
            verts.flap=flap;
        }
        var normals=verts.normalData;
        int[] slots=page!=null&&directions!=null?verts.normalSlots:null;
        for (int index=0; index<verts.normals.length; index++) {
            if (slots!=null && directions[slots[index]]>=0) {
                verts.packed[index]=directions[slots[index]];
                continue;
            }
            var v=verts.normals[index];
            int first=v.first, second=v.second;
            float weight=v.secondWeight;
            if (footSkinWeight>0 && v.footFactor>0) {
                first=v.legJoint;
                second=v.kneeJoint;
                weight=v.footFactor*footSkinWeight;
            }
            var firstNormal=skinNormals[first].transform(vertexFirstNormal.set(v.nx,v.ny,v.nz));
            var normal=vertexNormal.set(firstNormal);
            if (first!=second && weight!=0) {
                normal.lerp(skinNormals[second].transform(vertexOther.set(v.nx,v.ny,v.nz)),weight);
                if(normal.lengthSquared()<1e-8F)normal.set(firstNormal);
            }
            normal.normalize();
            last.normal().transform(normal);
            if (page!=null) {
                verts.packed[index]=com.codex.blacklight.client.renderer.ShaderQuads.normal(normal.x,normal.y,normal.z);
                if (slots!=null) directions[slots[index]]=verts.packed[index];
            } else {
                int at=index*3;
                normals[at]=normal.x;
                normals[at+1]=normal.y;
                normals[at+2]=normal.z;
            }
        }
        int[] corners=verts.corners;
        if (page!=null) {
            page.skin(xyz,verts.packed,corners,corners.length,color,overlay,light,verts.uv);
            return;
        }
        for (int i=0; i<corners.length; i+=4) {
            int p=corners[i], n=corners[i+1]*3;
            float u=Float.intBitsToFloat(corners[i+2]), v=Float.intBitsToFloat(corners[i+3]);
            out.vertex(xyz[p],xyz[p+1],xyz[p+2],((color>>>16)&255)/255F,((color>>>8)&255)/255F,
                    (color&255)/255F,(color>>>24)/255F,u,v,overlay,light,
                    normals[n],normals[n+1],normals[n+2]);
        }
    }
}
