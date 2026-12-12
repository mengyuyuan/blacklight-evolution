package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Weapon reach is visible: a lash grows out of the rendered hand, quake follows contact. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WeaponAttackRenderer {
    private record ArmSocket(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up, long gameTime) {}
    private static final Map<Integer, ArmSocket> TENDRIL_ARM_R = new HashMap<>();
    private static final Map<Integer, ArmSocket> TENDRIL_ARM_L = new HashMap<>();
    private static final double MIN_ARM_LEN = 0.86;

    public static void captureTendrilArm(AbstractClientPlayer player, PoseStack stack, boolean left) {
        if (VisionPowerRenderer.drawingSilhouettes()
                || com.codex.blacklight.client.ShaderPackCompat.shadowPass()
                || StandalonePlayerRendering.nativeHandPass()) return;
        Vec3 origin = BlacklightBoneRendering.worldPoint(stack, new Vector3f(0F, 0.28F, 0F));
        Vec3 tipPt = BlacklightBoneRendering.worldPoint(stack, new Vector3f(0F, 0.68F, 0F));
        Vec3 rightPt = BlacklightBoneRendering.worldPoint(stack, new Vector3f(0.25F, 0.28F, 0F));
        Vec3 forward = safeNorm(tipPt.subtract(origin), new Vec3(0, 0, 1));
        Vec3 rawRight = rightPt.subtract(origin);
        Vec3 fallbackPerp = Math.abs(forward.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = safeNorm(rawRight, forward.cross(fallbackPerp));
        Vec3 up = safeNorm(right.cross(forward), fallbackPerp);
        right = safeNorm(forward.cross(up), right);
        (left ? TENDRIL_ARM_L : TENDRIL_ARM_R).put(player.getId(), new ArmSocket(origin, forward, right, up, player.level().getGameTime()));
    }

    public static boolean tendrilArmExtended(AbstractClientPlayer player, boolean left, float partial) {
        if (player.getData(ModAttachments.PLAYER_STATE).getActivePower() != PowerForm.TENDRILS) return false;
        var visual = player.getData(ModAttachments.WEAPON_VISUAL);
        var move = visual.spec();
        if (move == null || move.form != PowerForm.TENDRILS || visual.charging() || visual.traveling()) return false;
        double tick = visual.attackPose() >= 0 ? visual.attackPose() * 20.0 : player.level().getGameTime() + partial - visual.started();
        if (tick < move.start - 1.0 || tick > move.end + 4.5) return false;
        if (move == WeaponMove.TENDRIL_SLASH_1) return left;
        if (move == WeaponMove.TENDRIL_SLASH_2) return !left;
        return true;
    }

    private static Vec3 safeNorm(Vec3 v, Vec3 fallback) {
        double l2 = v.lengthSqr();
        return l2 > 1e-6 ? v.scale(1.0 / Math.sqrt(l2)) : safeNormRaw(fallback);
    }

    private static Vec3 safeNormRaw(Vec3 fallback) {
        double l2 = fallback.lengthSqr();
        return l2 > 1e-6 ? fallback.scale(1.0 / Math.sqrt(l2)) : new Vec3(0, 0, 1);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        var stage=e.getStage();
        boolean whipStage=stage==RenderLevelStageEvent.Stage.AFTER_ENTITIES;
        boolean tendrilStage=stage==com.codex.blacklight.client.ShaderPackCompat.effectStage()
                && !com.codex.blacklight.client.ShaderPackCompat.shadowPass()
                && !VisionPowerRenderer.drawingSilhouettes();
        if(!whipStage && !tendrilStage)return;
        var mc=Minecraft.getInstance();if(mc.level==null){TENDRIL_ARM_R.clear();TENDRIL_ARM_L.clear();return;}
        float partial=e.getPartialTick().getGameTimeDeltaPartialTick(false);var camera=e.getCamera().getPosition();
        var buffers=whipStage?mc.renderBuffers().bufferSource():null;
        var type=RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE);
        VertexConsumer out=null;
        net.minecraft.client.renderer.MultiBufferSource.BufferSource tendrilBuffers=null;
        var veinType=RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE);
        var stack=e.getPoseStack();
        for(var player:mc.level.players()){
            if(player.distanceToSqr(camera)>96*96)continue;
            var visual=player.getData(ModAttachments.WEAPON_VISUAL);var move=visual.spec();if(move==null)continue;
            if(visual.traveling())continue;
            if(move.form==PowerForm.WHIPFIST && player instanceof net.minecraft.client.player.AbstractClientPlayer client
                    && WhipTetherRenderer.deployedGrab(client))continue;
            double tick=visual.attackPose()>=0?visual.attackPose()*20:mc.level.getGameTime()+partial-visual.started();
            if(move.form==PowerForm.TENDRILS){
                if(!tendrilStage||visual.charging()||tick<move.start-1.0||tick>move.end+4.5)continue;
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                var pos=player.getPosition(partial);
                int light=mc.getEntityRenderDispatcher().getPackedLightCoords(player,partial);
                stack.pushPose();
                try{
                    stack.translate(-camera.x,-camera.y,-camera.z);
                    renderTendrilAttack(player,visual,move,tick,mc.level.getGameTime()+partial,pos,stack,tendrilBuffers,light);
                }finally{stack.popPose();}
                continue;
            }
            if(!whipStage)continue;
            var definition=LocalWeaponMotion.find(move.id);
            WhipCurve sourceCurve=null;
            if(definition.isPresent()){
                var local=definition.get();
                if(visual.charging()&&local.charge().isPresent()){
                    var charge=LocalVisualMotion.find(local.charge().get().animation());
                    if(charge.isPresent())sourceCurve=charge.get().whipCurve().orElse(null);
                }else sourceCurve=local.whipCurve().orElse(null);
            }
            double attackTick=tick;
            if(sourceCurve==null&&(visual.charging()||attackTick<move.start-4||attackTick>move.end+5))continue;
            var pos=player.getPosition(partial);int light=mc.getEntityRenderDispatcher().getPackedLightCoords(player,partial);
            stack.pushPose();
            try{
                stack.translate(-camera.x,-camera.y,-camera.z);
                if(move.form==PowerForm.WHIPFIST){
                    if(sourceCurve!=null){
                        // Use the exact skeletal clock, including charge holds and
                        // attackPose. Re-applying transition to a held pose detached it.
                        var clock=com.codex.blacklight.animation.WeaponMotionClock.sample(visual,mc.level.getGameTime()+partial);
                        double time=clock.seconds();
                        var points=new java.util.ArrayList<>(WhipCurveContact.worldPoints(sourceCurve,time,pos,visual.yaw(),player));
                        var hand=WhipTetherRenderer.capturedHand(player.getId());
                        if(hand!=null)points=new java.util.ArrayList<>(WhipCurveContact.attachHand(points,hand));
                        var visible=WhipCurveContact.visiblePoints(points,mc.level,player);
                        boolean tipVisible=!visible.isEmpty() && visible.size()==points.size() && visible.getLast().distanceToSqr(points.getLast())<1e-8;
                        if(out==null)out=buffers.getBuffer(type);
                        boolean whipForm=player.getData(ModAttachments.PLAYER_STATE).getActivePower()==PowerForm.WHIPFIST;
                        WhipArmSurface.render(stack,out,light,visible,Math.max(.105,sourceCurve.radius()),tipVisible&&whipForm);
                        if(tipVisible && visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.getLast());
                        continue;
                    }
                    tick=attackTick;
                    var forward=WeaponCombatSystem.strikeDirection(move,visual.yaw(),tick);
                    var hand=WhipTetherRenderer.capturedHand(player.getId());if(hand==null)hand=pos.add(0,1.1,0).add(forward.scale(.4));
                    double extent=Math.clamp((tick-move.start+4)/4,0,1)*Math.clamp((move.end+5-tick)/5,0,1);
                    var end=pos.add(0,1.15,0).add(forward.scale(AttackReach.reach(player,move)*extent));
                    // The middle of a flexible lash trails behind its cutting tip.
                    // Keep the tip on the same swept ray used by server hit detection.
                    var trailing=WeaponCombatSystem.strikeDirection(move,visual.yaw(),Math.max(move.start,tick-2));
                    var control=pos.add(0,1.05,0).add(trailing.scale(AttackReach.reach(player,move)*extent*.58));
                    var points=new java.util.ArrayList<Vec3>();
                    for(int i=0;i<=32;i++)points.add(curve(hand,control,end,i/32.));
                    var visible=WhipCurveContact.visiblePoints(points,mc.level,player);
                    if(out==null)out=buffers.getBuffer(type);
                    boolean whipForm=player.getData(ModAttachments.PLAYER_STATE).getActivePower()==PowerForm.WHIPFIST;
                    WhipArmSurface.render(stack,out,light,visible,.105,whipForm);
                    if(visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.getLast());
                }
            }finally{stack.popPose();}
        }
        if(out!=null)buffers.endBatch(type);
        if(tendrilStage){
            double now=mc.level.getGameTime()+partial;
            for(var entity:mc.level.entitiesForRendering()){
                if(entity instanceof com.codex.blacklight.entity.TendrilWebEntity web){
                    if(web.distanceToSqr(camera)>96*96)continue;
                    if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                    int light=mc.getEntityRenderDispatcher().getPackedLightCoords(web,partial);
                    stack.pushPose();
                    try{
                        stack.translate(-camera.x,-camera.y,-camera.z);
                        renderTendrilWebSculpted(web,partial,stack,tendrilBuffers,light);
                    }finally{stack.popPose();}
                }else if(entity instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()){
                    long packed=ModAttachments.peekData(living,ModAttachments.BIO_BOMB_HOST,0L);
                    if(packed!=0L && living.distanceToSqr(camera)<=96*96){
                        if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                        int light=mc.getEntityRenderDispatcher().getPackedLightCoords(living,partial);
                        stack.pushPose();
                        try{
                            stack.translate(-camera.x,-camera.y,-camera.z);
                            renderBioBombHost(living,packed,partial,now,stack,tendrilBuffers,light);
                        }finally{stack.popPose();}
                    }
                }
            }
        }
        if(tendrilBuffers!=null){
            tendrilBuffers.endBatch(veinType);
            AuthoredDevastatorMesh.finish(tendrilBuffers);
            if(com.codex.blacklight.client.ShaderPackCompat.active())tendrilBuffers.endBatch();
        }
    }

    private static void renderTendrilAttack(net.minecraft.world.entity.player.Player player,WeaponVisual visual,WeaponMove move,
                                            double attackTick,double now,Vec3 pos,PoseStack stack,
                                            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        double shootRaw=Math.clamp((attackTick-(move.start-1.0))/1.8,0.0,1.0);
        double shootEase=1.0-Math.pow(1.0-shootRaw,3.0);
        double overshoot=1.0+0.04*Math.sin(shootRaw*Math.PI);
        double retractRaw=Math.clamp((move.end+4.5-attackTick)/3.3,0.0,1.0);
        double retractEase=retractRaw*retractRaw*(3.0-2.0*retractRaw);
        double stretchFrac=Math.min(1.04,shootEase*overshoot*retractEase);
        if(stretchFrac<=0.005)return;

        Vec3 fwd=Vec3.directionFromRotation(0,visual.yaw());
        Vec3 right=new Vec3(-fwd.z,0,fwd.x).normalize();
        Vec3 fallbackR=pos.add(0,1.18,0).add(right.scale(.32)).add(fwd.scale(.25));
        Vec3 fallbackL=pos.add(0,1.18,0).subtract(right.scale(.32)).add(fwd.scale(.25));
        ArmSocket sockR=TENDRIL_ARM_R.get(player.getId());
        ArmSocket sockL=TENDRIL_ARM_L.get(player.getId());

        float pitch=move==WeaponMove.TENDRIL_AIR_WEB?Math.max(18.0F,player.getXRot()+14.0F):Math.clamp(player.getXRot(),-35.0F,35.0F);
        Vec3 aimDir=Vec3.directionFromRotation(pitch,visual.yaw());
        Vec3 aimRight=new Vec3(-aimDir.z,0,aimDir.x);
        if(aimRight.lengthSqr()<1e-4)aimRight=new Vec3(1,0,0);else aimRight=aimRight.normalize();
        Vec3 aimUp=aimRight.cross(aimDir).normalize();

        double maxReach=(move==WeaponMove.TENDRIL_BLACK_HOLE||move==WeaponMove.TENDRIL_AIR_WEB)
                ?com.codex.blacklight.power.HellerWeaponRules.BLACK_HOLE_CAST_RANGE
                :AttackReach.reach(player,move);
        Vec3 shoulderCenter=pos.add(0,1.18,0);
        Vec3 rawFocus=shoulderCenter.add(aimDir.scale(maxReach));
        Vec3 lockedCenter=null;
        if(visual.targetId()>=0){
            var target=player.level().getEntity(visual.targetId());
            if(target instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()){
                Vec3 center=living.getBoundingBox().getCenter();
                if(center.distanceToSqr(shoulderCenter)<=(maxReach+3.0)*(maxReach+3.0)){
                    rawFocus=center;
                    lockedCenter=center;
                }
            }
        }
        Vec3 focus=clipToWorld(player,shoulderCenter,rawFocus);

        String segModel=AuthoredDevastatorMesh.skillModel(player,"tendril_segment");
        String spikeModel=AuthoredDevastatorMesh.skillModel(player,"tendril_spike");

        // Scan up to 2 nearby live enemies in the front cone for multi-target biomass latches
        var nearby=new java.util.ArrayList<Vec3>(2);
        var clientLevel=Minecraft.getInstance().level;
        if(clientLevel!=null){
            double scanSq=(maxReach+1.8)*(maxReach+1.8);
            for(var ent:clientLevel.entitiesForRendering()){
                if(!(ent instanceof net.minecraft.world.entity.LivingEntity living)||living==player||!living.isAlive()||living.isSpectator())continue;
                Vec3 lc=living.getBoundingBox().getCenter();
                Vec3 rel=lc.subtract(shoulderCenter);
                double dSq=rel.lengthSqr();
                if(dSq<0.5||dSq>scanSq)continue;
                if(rel.normalize().dot(aimDir)<0.35)continue;
                if(lockedCenter!=null&&lc.distanceToSqr(lockedCenter)<0.64)continue;
                nearby.add(lc);
                if(nearby.size()>=2)break;
            }
        }

        Vec3 goal=lockedCenter!=null?lockedCenter:focus;
        if(move==WeaponMove.TENDRIL_SLASH_1 || move==WeaponMove.TENDRIL_SLASH_2){
            boolean leftHand=move==WeaponMove.TENDRIL_SLASH_1;
            ArmSocket sock=leftHand?sockL:sockR;
            Vec3 fallbackOrig=leftHand?fallbackL:fallbackR;
            Vec3 tip=renderStretchedArm(player,leftHand,sock,fallbackOrig,aimDir,aimRight,aimUp,goal,maxReach,stretchFrac,now,stack,buffers,light,segModel,spikeModel,0xFFE82636,true);
            Vec3 armOrig=(sock!=null && Math.abs(player.level().getGameTime()-sock.gameTime())<=2L)?sock.origin():fallbackOrig;
            Vec3 branchOrig=armOrig.lerp(tip,0.68);
            for(int n=0;n<nearby.size();n++){
                Vec3 targetPos=clipToWorld(player,branchOrig,branchOrig.lerp(nearby.get(n),Math.min(1.0,stretchFrac)));
                Vec3 ctrlSub=branchOrig.lerp(targetPos,.48).add(aimUp.scale(0.22*(n==0?1:-1)));
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,branchOrig,ctrlSub,targetPos,0.68,255,now*.26+n);
                emitSpike(stack,buffers,light,spikeModel,ctrlSub,targetPos,1.35,stretchFrac,n);
            }
            return;
        }

        if(move==WeaponMove.TENDRIL_CROSS_TEAR){
            for(int side=0;side<2;side++){
                boolean leftHand=side==1;
                ArmSocket sock=leftHand?sockL:sockR;
                Vec3 fallbackOrig=leftHand?fallbackL:fallbackR;
                Vec3 tip=renderStretchedArm(player,leftHand,sock,fallbackOrig,aimDir,aimRight,aimUp,goal,maxReach,stretchFrac,now,stack,buffers,light,segModel,spikeModel,0xFFE82636,true);
                if(side<nearby.size()){
                    Vec3 armOrig=(sock!=null && Math.abs(player.level().getGameTime()-sock.gameTime())<=2L)?sock.origin():fallbackOrig;
                    Vec3 branchOrig=armOrig.lerp(tip,0.68);
                    Vec3 nt=clipToWorld(player,branchOrig,branchOrig.lerp(nearby.get(side),Math.min(1.0,stretchFrac)));
                    Vec3 nc=branchOrig.lerp(nt,.48).add(aimUp.scale(0.20));
                    AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,branchOrig,nc,nt,0.72,255,now*.28);
                    emitSpike(stack,buffers,light,spikeModel,nc,nt,1.50,stretchFrac,side);
                }
            }
            return;
        }

        // TENDRIL_BLACK_HOLE / TENDRIL_AIR_WEB: twin stretching arm-tendrils + 6-way splash crown from arm tips
        double focusDist=Math.max(2.5,Math.min(shoulderCenter.distanceTo(focus),maxReach));
        Vec3 vortexCenter=clipToWorld(player,shoulderCenter,shoulderCenter.add(aimDir.scale(focusDist)));
        Vec3 tipR=renderStretchedArm(player,false,sockR,fallbackR,aimDir,aimRight,aimUp,vortexCenter,maxReach,stretchFrac,now,stack,buffers,light,segModel,spikeModel,0xFFFF2A3B,true);
        Vec3 tipL=renderStretchedArm(player,true,sockL,fallbackL,aimDir,aimRight,aimUp,vortexCenter,maxReach,stretchFrac,now,stack,buffers,light,segModel,spikeModel,0xFFFF2A3B,true);
        if(stretchFrac>0.50){
            Vec3 crownCenter=tipL.lerp(tipR,0.5);
            double splashGrow=Math.clamp((stretchFrac-0.50)/0.50,0.0,1.0);
            for(int k=0;k<6;k++){
                double ka=k*Math.PI/3.0+now*0.18;
                Vec3 outDir=aimRight.scale(Math.cos(ka)*1.95).add(aimUp.scale(Math.sin(ka)*1.45)).add(aimDir.scale(0.55));
                Vec3 splashEnd=clipToWorld(player,crownCenter,crownCenter.add(outDir.scale(splashGrow)));
                Vec3 splashCtrl=crownCenter.lerp(splashEnd,.50).add(aimDir.scale(0.40));
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,crownCenter,splashCtrl,splashEnd,0.82,255,ka);
                emitSpike(stack,buffers,light,spikeModel,splashCtrl,splashEnd,1.55,splashGrow,ka);
            }
        }
    }

    private static Vec3 renderStretchedArm(net.minecraft.world.entity.player.Player player,boolean left,ArmSocket socket,Vec3 fallbackOrigin,
                                           Vec3 aimDir,Vec3 aimRight,Vec3 aimUp,Vec3 goalPoint,double maxReach,double stretchFrac,double now,
                                           PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light,
                                           String segModel,String spikeModel,int veinColor,boolean captureTrail){
        boolean validSocket=socket!=null && Math.abs(player.level().getGameTime()-socket.gameTime())<=2L;
        Vec3 origin=validSocket?socket.origin():fallbackOrigin;
        Vec3 armDir=validSocket?socket.forward():aimDir;
        Vec3 armRight=validSocket?socket.right():aimRight;
        Vec3 armUp=validSocket?socket.up():aimUp;

        Vec3 rawGoalVec=goalPoint.subtract(origin);
        Vec3 goalDir=rawGoalVec.lengthSqr()>1e-4?rawGoalVec.normalize():aimDir;
        double goalDist=Math.max(MIN_ARM_LEN,Math.min(origin.distanceTo(goalPoint),maxReach));
        double len=MIN_ARM_LEN+(goalDist-MIN_ARM_LEN)*stretchFrac;

        double steer=armDir.dot(goalDir)>-0.25?0.72*Math.min(1.0,stretchFrac):0.0;
        Vec3 tipDir=safeNorm(armDir.scale(1.0-steer).add(goalDir.scale(steer)),armDir);
        Vec3 rawTip=origin.add(tipDir.scale(len));
        Vec3 tip=clipToWorld(player,origin,rawTip);
        double actualLen=Math.max(0.45,origin.distanceTo(tip));
        Vec3 ctrl=origin.add(armDir.scale(actualLen*0.46));

        double handSign=left?-1.0:1.0;
        AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,origin,ctrl,tip,1.52,255,now*0.18+handSign);
        emitGlowVein(stack,buffers,origin,ctrl,tip,0.040,veinColor,now*0.30+handSign);

        double[] subW={0.84,0.72,0.60};
        for(int c=0;c<3;c++){
            double ang=now*0.28+c*2.094+(left?0.0:1.05);
            Vec3 cOrig=origin.add(armRight.scale(Math.cos(ang)*0.045)).add(armUp.scale(Math.sin(ang)*0.045));
            double splay=(0.14+0.12*c)*Math.min(1.0,stretchFrac);
            Vec3 splayVec=armRight.scale(Math.cos(ang)*splay).add(armUp.scale(Math.sin(ang)*splay));
            double frac=0.88+0.06*c;
            Vec3 cTip=clipToWorld(player,cOrig,origin.lerp(tip,frac).add(splayVec));
            double coilR=0.09+0.04*c;
            Vec3 cCtrl=ctrl.add(armRight.scale(Math.cos(ang+0.7)*coilR)).add(armUp.scale(Math.sin(ang+0.7)*coilR));
            AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,cOrig,cCtrl,cTip,subW[c],255,now*0.26+c*1.9);
            if(stretchFrac>0.35 && c<2){
                emitSpike(stack,buffers,light,spikeModel,cCtrl,cTip,1.45,stretchFrac,ang);
            }
        }
        if(stretchFrac>0.25){
            emitSpike(stack,buffers,light,spikeModel,ctrl,tip,2.30,stretchFrac,handSign*0.5);
        }
        if(captureTrail && stretchFrac>0.15 && tip.distanceToSqr(ctrl)>0.04){
            Vec3 endDir=tip.subtract(ctrl).normalize();
            WeaponTrailRenderer.captureWorld(player,left,tip.subtract(endDir.scale(0.70)),tip);
        }
        return tip;
    }

    private static void renderBioBombHost(net.minecraft.world.entity.LivingEntity living,long packed,float partial,double now,
                                          PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        int stage=com.codex.blacklight.power.HellerWeaponRules.bioBombHostStage(packed);
        int fuse=Math.max(1,com.codex.blacklight.power.HellerWeaponRules.bioBombHostFuse(packed));
        long start=com.codex.blacklight.power.HellerWeaponRules.bioBombHostStart(packed);
        double elapsed=Math.max(0.0,now-start);
        double progress=Math.clamp(elapsed/fuse,0.0,1.0);
        double pulse=0.5+0.5*Math.sin(now*(stage>=2?1.85:0.45+1.15*progress));

        Vec3 bodyCenter=living.getPosition(partial).add(0.0,living.getBbHeight()*0.52,0.0);
        double rx=Math.max(0.28,living.getBbWidth()*0.52);
        double ry=Math.max(0.42,living.getBbHeight()*0.42);
        String segModel=AuthoredDevastatorMesh.has("skill_tendril_segment")?"skill_tendril_segment":"tendril_segment";
        String spikeModel=AuthoredDevastatorMesh.has("skill_tendril_spike")?"skill_tendril_spike":"tendril_spike";

        if(stage<2){
            // Stage 1: 6 tight dark obsidian tendrils hugging torso/shoulders + thin arterial glow veins
            double wrapW=0.44+0.18*progress;
            for(int i=0;i<6;i++){
                double a0=i*(Math.PI*2.0/6.0)+now*0.24;
                double a1=a0+1.45;
                Vec3 p0=bodyCenter.add(Math.cos(a0)*(rx*0.92),-ry*0.50+(i%3)*0.15,Math.sin(a0)*(rx*0.92));
                Vec3 p1=bodyCenter.add(Math.cos(a1)*(rx*0.98),ry*0.48-((i+1)%3)*0.14,Math.sin(a1)*(rx*0.98));
                Vec3 c=bodyCenter.add(Math.cos((a0+a1)*0.5)*(rx*1.12),Math.sin(a0)*0.18,Math.sin((a0+a1)*0.5)*(rx*1.12));
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,p0,c,p1,wrapW,255,a0);
            }
            // Freshly acquire emissive glow buffer AFTER AuthoredDevastatorMesh.strand (Iris/Sodium safety)
            for(int v=0;v<4;v++){
                double va=v*(Math.PI*2.0/4.0)-now*0.32;
                Vec3 v0=bodyCenter.add(Math.cos(va)*(rx*0.88),-ry*0.42,Math.sin(va)*(rx*0.88));
                Vec3 v1=bodyCenter.add(Math.cos(va+1.30)*(rx*0.92),ry*0.42,Math.sin(va+1.30)*(rx*0.92));
                Vec3 vc=bodyCenter.add(Math.cos(va+0.65)*(rx*1.08),0.0,Math.sin(va+0.65)*(rx*1.08));
                emitGlowVein(stack,buffers,v0,vc,v1,0.020+0.009*pulse,0xDDE02230,now*0.35+v);
            }
            VertexConsumer coreOut=buffers.getBuffer(RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE));
            double coreS=0.11+0.08*progress+0.04*pulse;
            BiomassGeometry.ellipsoid(stack,coreOut,LightTexture.FULL_BRIGHT,bodyCenter,coreS,coreS*1.08,coreS,now*1.5,0xCCEE2434);
            return;
        }

        // Stage 2 (Convulsion - Prototype 2 tendril_spikes_out): 8 jagged barbed spikes erupting radially from torso
        double burstGrow=Math.clamp(0.48+0.65*progress+0.12*pulse,0.48,1.18);
        for(int k=0;k<8;k++){
            double a=k*(Math.PI/4.0)+now*0.38;
            double pitch=(k%2==0?0.42:-0.18);
            Vec3 dir=new Vec3(Math.cos(a),pitch,Math.sin(a)).normalize();
            double len=(1.05+0.70*(k%2==0?1.0:0.78))*burstGrow;
            Vec3 tip=clipToWorld(Minecraft.getInstance().player,bodyCenter,bodyCenter.add(dir.scale(len)));
            Vec3 ctrl=bodyCenter.lerp(tip,0.45).add(0.0,0.22*(k%2==0?1.0:-0.35),0.0);
            AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bodyCenter,ctrl,tip,0.88,255,a);
            emitSpike(stack,buffers,light,spikeModel,ctrl,tip,1.85,1.0,a);
            emitGlowVein(stack,buffers,bodyCenter,ctrl,tip,0.032,0xFFFF3644,now*0.5+k);
        }
        VertexConsumer coreOut=buffers.getBuffer(RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE));
        double coreS=0.28+0.08*pulse;
        BiomassGeometry.ellipsoid(stack,coreOut,LightTexture.FULL_BRIGHT,bodyCenter,coreS,coreS,coreS,now*2.2,0xEEFF3E4C);
    }

    private static void renderTendrilWebSculpted(com.codex.blacklight.entity.TendrilWebEntity web,float partial,
                                                 PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        String segModel=AuthoredDevastatorMesh.has("skill_tendril_segment")?"skill_tendril_segment":"tendril_segment";
        String spikeModel=AuthoredDevastatorMesh.has("skill_tendril_spike")?"skill_tendril_spike":"tendril_spike";
        double age=web.tickCount+partial;
        double progress=Math.clamp(age/Math.max(1.0,web.maxLife()),0.0,1.0);
        int tier=web.webTier();
        boolean bioBomb=tier>=3;
        double extend;
        double tighten;
        if(bioBomb){
            // 3-phase Prototype 2 Bio-Bomb web: explosive outward shoot -> muscular cinch -> high-tension writhing
            if(age<6.0){
                double shootRaw=Math.clamp(age/6.0,0.10,1.0);
                extend=(1.0-Math.pow(1.0-shootRaw,2.4))*(1.0+0.06*Math.sin(shootRaw*Math.PI));
                tighten=1.0;
            }else if(age<38.0){
                double cinch=Math.clamp((age-6.0)/32.0,0.0,1.0);
                extend=1.06-0.06*cinch;
                tighten=1.0-0.54*cinch;
            }else{
                extend=1.0+0.025*Math.sin(age*3.4);
                tighten=0.46+0.05*Math.sin(age*4.1);
            }
        }else{
            double shootRaw=Math.clamp(age/2.2,0.05,1.0);
            extend=shootRaw<1.0?(1.0-Math.pow(1.0-shootRaw,2.5))*(1.0+0.05*Math.sin(shootRaw*Math.PI)):1.0;
            tighten=Math.max(0.45,1.0-0.55*progress);
        }
        double baseW=bioBomb?1.24:tier==0?0.78:tier==1?0.96:1.12;
        double spikeW=bioBomb?2.40:tier==0?1.45:tier==1?1.85:2.15;
        Vec3 webPos=web.getPosition(partial);
        Vec3 bundleHub=webPos;

        // Dense writhing central biomass knot at grounded chest height
        int knotStrands=bioBomb?10:5;
        double knotR=bioBomb?0.52:0.30;
        for(int k=0;k<knotStrands;k++){
            double ka=k*(Math.PI*2.0/knotStrands)+age*(bioBomb?0.34:0.26);
            Vec3 r1=new Vec3(Math.cos(ka)*knotR,Math.sin(ka*1.5)*(knotR*0.65),Math.sin(ka)*knotR);
            Vec3 r2=new Vec3(-r1.x,-r1.y*0.8,-r1.z);
            Vec3 c=new Vec3(-Math.sin(ka)*(knotR*1.45),(k%2==0?knotR*1.15:-knotR*0.85),Math.cos(ka)*(knotR*1.45));
            AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bundleHub.add(r1),bundleHub.add(c),bundleHub.add(r2),baseW*0.68,255,ka);
            if(bioBomb && k<8){
                double sPitch=k%2==0?0.58:-0.12;
                double sLen=0.85+0.18*(k%3);
                Vec3 sOut=new Vec3(Math.cos(ka+0.22),sPitch,Math.sin(ka+0.22)).normalize().scale(sLen);
                emitSpike(stack,buffers,light,spikeModel,bundleHub,bundleHub.add(sOut),1.95,1.0,ka);
            }
        }

        var targets=web.strandOffsets();
        for(int i=0;i<targets.size();i++){
            Vec3 off=targets.get(i);
            if(off.lengthSqr()<0.08)continue;
            Vec3 end=webPos.add(off.scale(extend));
            Vec3 span=end.subtract(bundleHub);
            double len=span.length();
            if(len<0.15)continue;
            Vec3 dir=span.scale(1.0/len);
            Vec3 perp=dir.cross(Math.abs(dir.y)>0.9?new Vec3(1,0,0):new Vec3(0,1,0)).normalize();
            Vec3 up=perp.cross(dir).normalize();
            double phase=i*1.73+age*(0.24+0.35*progress);
            double wave=(bioBomb?0.55:0.42)*tighten;
            double archLift=Math.max(0.25,Math.min(1.35,len*0.14))*(off.y<=0.18?1.0:0.45);
            Vec3 ctrl=bundleHub.lerp(end,0.34).add(0.0,archLift,0.0).add(perp.scale(Math.sin(phase)*wave)).add(up.scale(Math.cos(phase*0.8)*wave*0.7));
            double strandW=baseW*(len>5.5?1.15:0.92);
            AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bundleHub,ctrl,end,strandW,255,phase*0.35);

            if(tier>=1 || (i&1)==0){
                Vec3 ctrl2=bundleHub.lerp(end,0.52).add(0.0,archLift*0.70,0.0).add(perp.scale(-Math.sin(phase+1.2)*wave*0.95)).add(up.scale(Math.sin(phase*0.9)*wave*0.85));
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bundleHub,ctrl2,end,baseW*0.48,255,-phase*0.45);
            }
            if(extend>0.70){
                emitSpike(stack,buffers,light,spikeModel,ctrl,end,spikeW,extend,i);
            }
        }
        // Interlaced cross-webbing snare net across anchors
        if((bioBomb || tier>=2) && targets.size()>=3){
            int n=targets.size();
            for(int i=0;i<n;i++){
                Vec3 a=targets.get(i);
                Vec3 b=targets.get((i+1)%n);
                if(a.lengthSqr()>=0.16 && b.lengthSqr()>=0.16){
                    Vec3 ea=webPos.add(a.scale(extend));
                    Vec3 eb=webPos.add(b.scale(extend));
                    if(ea.distanceToSqr(eb)<=72.0){
                        Vec3 ma=bundleHub.lerp(ea,0.44).add(0.0,0.32,0.0);
                        Vec3 mb=bundleHub.lerp(eb,0.44).add(0.0,0.32,0.0);
                        Vec3 mc=ma.lerp(mb,0.5).add(0.0,0.14+0.08*Math.sin(age*0.4+i),0.0);
                        AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,ma,mc,mb,baseW*0.42,255,i*0.9);
                    }
                }
                if(bioBomb && (i&1)==0 && n>=5){
                    Vec3 b2=targets.get((i+2)%n);
                    Vec3 ea=webPos.add(a.scale(extend));
                    Vec3 eb2=webPos.add(b2.scale(extend));
                    if(ea.distanceToSqr(eb2)<=72.0){
                        Vec3 ma=bundleHub.lerp(ea,0.58).add(0.0,0.18,0.0);
                        Vec3 mb=bundleHub.lerp(eb2,0.58).add(0.0,0.18,0.0);
                        Vec3 mc=ma.lerp(mb,0.5).add(0.0,0.12,0.0);
                        AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,ma,mc,mb,baseW*0.36,255,i*1.3);
                    }
                }
            }
        }
    }

    private static void emitSpike(PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light,
                                  String spikeModel,Vec3 ctrl,Vec3 tip,double width,double extent,double twist){
        if(extent>0.40 && tip.distanceToSqr(ctrl)>0.04){
            Vec3 tipDir=tip.subtract(ctrl).normalize();
            AuthoredDevastatorMesh.strand(stack,buffers,light,spikeModel,
                    tip.subtract(tipDir.scale(.48)),tip.subtract(tipDir.scale(.18)),tip.add(tipDir.scale(.24)),width,255,twist);
        }
    }

    private static void emitGlowVein(PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
                                     Vec3 origin,Vec3 ctrl,Vec3 tip,double radius,int color,double phase){
        if(buffers==null || tip.distanceToSqr(origin)<0.04)return;
        VertexConsumer out=buffers.getBuffer(RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE));
        final int steps=9;
        Vec3[] pts=new Vec3[steps];
        Vec3 axis=tip.subtract(origin).normalize();
        Vec3 p1=axis.cross(Math.abs(axis.y)>0.9?new Vec3(1,0,0):new Vec3(0,1,0)).normalize();
        Vec3 p2=p1.cross(axis).normalize();
        for(int s=0;s<steps;s++){
            double t=s/(steps-1.0), env=Math.sin(t*Math.PI)*0.08;
            double a=t*Math.PI*3.0+phase;
            pts[s]=curve(origin,ctrl,tip,t).add(p1.scale(Math.cos(a)*env)).add(p2.scale(Math.sin(a)*env));
        }
        BiomassGeometry.strand(stack,out,LightTexture.FULL_BRIGHT,pts,radius,radius*0.35,color);
    }

    private static Vec3 clipToWorld(net.minecraft.world.entity.player.Player player,Vec3 from,Vec3 to){
        var hit=player.level().clip(new net.minecraft.world.level.ClipContext(from,to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK?hit.getLocation():to;
    }

    private static Vec3 curve(Vec3 hand,Vec3 control,Vec3 tip,double t){
        return hand.scale((1-t)*(1-t)).add(control.scale(2*t*(1-t))).add(tip.scale(t*t));
    }
}
