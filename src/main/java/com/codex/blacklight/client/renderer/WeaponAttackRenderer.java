package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.client.ClientEntityTracker;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.util.MathCompat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.WeakHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

/** Weapon reach is visible: a lash grows out of the rendered hand, quake follows contact. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WeaponAttackRenderer {
    private record ArmSocket(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up, long gameTime) {}
    private static final Map<net.minecraft.world.entity.player.Player, ArmSocket> TENDRIL_ARM_R = new WeakHashMap<>();
    private static final Map<net.minecraft.world.entity.player.Player, ArmSocket> TENDRIL_ARM_L = new WeakHashMap<>();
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
        (left ? TENDRIL_ARM_L : TENDRIL_ARM_R).put(player, new ArmSocket(origin, forward, right, up, player.level().getGameTime()));
    }

    public static boolean tendrilArmExtended(AbstractClientPlayer player, boolean left, float partial) {
        if (com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE).getActivePower() != PowerForm.TENDRILS) return false;
        var visual = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
        var move = visual.spec();
        if (move == null || move.form != PowerForm.TENDRILS || visual.charging() || visual.traveling()) return false;
        double tick = visual.attackPose() >= 0 ? visual.attackPose() * 20.0 : (double) (player.level().getGameTime() - visual.started()) + partial;
        tick=TendrilCastMesh.contactClock(tick,move.start,visual.attackPose()>=0);
        if (tick <= move.start - 1.0 || tick >= move.end + 4.4) return false;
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
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes())return;
        var stage=e.getStage();
        boolean whipStage=stage==RenderLevelStageEvent.Stage.AFTER_ENTITIES;
        boolean tendrilStage=stage==com.codex.blacklight.client.ShaderPackCompat.effectStage();
        if(!whipStage && !tendrilStage)return;
        var mc=Minecraft.getInstance();if(mc.level==null){TENDRIL_ARM_R.clear();TENDRIL_ARM_L.clear();return;}
        float partial=e.getPartialTick();var camera=e.getCamera().getPosition();
        var buffers=whipStage?mc.renderBuffers().bufferSource():null;
        var type=RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE);
        VertexConsumer out=null;
        net.minecraft.client.renderer.MultiBufferSource.BufferSource tendrilBuffers=null;
        var veinType=RenderType.entityTranslucentEmissive(BiomassGeometry.TEXTURE);
        RenderType slipstream=null;
        int plunges=0;
        var stack=e.getPoseStack();
        for(var player:mc.level.players()){
            if(player.distanceToSqr(camera)>96*96)continue;
            var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);var move=visual.spec();if(move==null)continue;
            if(AirDescent.owns(move)){
                if(!tendrilStage || visual.charging() || visual.attackPose()>=0 || player.onGround()
                        || player.isInvisible() || player.isSpectator() || !player.isAlive() || player.isPassenger()
                        || player.isInWater() || player.isInLava() || player.distanceToSqr(camera)>42*42
                        || (player==mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson())
                        || (plunges>=8 && player!=mc.player))continue;
                double drop=player.yo-player.getY();
                if(drop<.32 || drop>4)continue;
                float effects=com.codex.blacklight.client.PresentationSettings.effects();
                if(effects<=0)continue;
                Vec3 step=player.position().subtract(player.xo,player.yo,player.zo);
                if(step.lengthSqr()>20 || !e.getFrustum().isVisible(player.getBoundingBox().inflate(3)))continue;
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                if(slipstream==null)slipstream=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
                PlungeWake.draw(stack,tendrilBuffers.getBuffer(slipstream),player.getPosition(partial).subtract(camera),
                        step,visual.yaw(),player.tickCount+partial,move,Math.min(1,effects));
                plunges++;
                continue;
            }
            if(visual.traveling())continue;
            if(move.form==PowerForm.WHIPFIST && WhipTetherRenderer.deployedGrab(player))continue;
            double tick=visual.attackPose()>=0?visual.attackPose()*20:(double)mc.level.getGameTime()+partial-visual.started();
            if(move.form==PowerForm.TENDRILS){
                tick=TendrilCastMesh.contactClock(tick,move.start,visual.attackPose()>=0);
                if(!tendrilStage||visual.charging()||tick<move.start-1.0||tick>move.end+4.5)continue;
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                var pos=player.getPosition(partial);
                int light=mc.getEntityRenderDispatcher().getPackedLightCoords(player,partial);
                stack.pushPose();
                try{
                    renderTendrilAttack(player,visual,move,tick,partial,pos,camera,stack,tendrilBuffers,light);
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
                        var clock=com.codex.blacklight.animation.WeaponMotionClock.sample(visual,(double)mc.level.getGameTime()+partial);
                        double time=clock.seconds();
                        var points=new java.util.ArrayList<>(WhipCurveContact.worldPoints(sourceCurve,time,pos,visual.yaw(),player));
                        var hand=WhipTetherRenderer.capturedHand(player.getId());
                        if(hand!=null)points=new java.util.ArrayList<>(WhipCurveContact.attachHand(points,hand));
                        var visible=WhipCurveContact.visiblePoints(points,mc.level,player);
                        boolean tipVisible=!visible.isEmpty() && visible.size()==points.size() && visible.get(visible.size()-1).distanceToSqr(points.get(points.size()-1))<1e-8;
                        if(out==null)out=buffers.getBuffer(type);
                        boolean whipForm=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE).getActivePower()==PowerForm.WHIPFIST;
                        WhipArmSurface.render(stack,out,light,visible,Math.max(.105,sourceCurve.radius()),tipVisible&&whipForm);
                        if(tipVisible && visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.get(visible.size()-1));
                        continue;
                    }
                    tick=attackTick;
                    var forward=WeaponCombatSystem.strikeDirection(move,visual.yaw(),tick);
                    var hand=WhipTetherRenderer.capturedHand(player.getId());if(hand==null)hand=pos.add(0,1.1,0).add(forward.scale(.4));
                    double extent=MathCompat.clamp((tick-move.start+4)/4,0,1)*MathCompat.clamp((move.end+5-tick)/5,0,1);
                    var end=pos.add(0,1.15,0).add(forward.scale(AttackReach.reach(player,move)*extent));
                    // The middle of a flexible lash trails behind its cutting tip.
                    // Keep the tip on the same swept ray used by server hit detection.
                    var trailing=WeaponCombatSystem.strikeDirection(move,visual.yaw(),Math.max(move.start,tick-2));
                    var control=pos.add(0,1.05,0).add(trailing.scale(AttackReach.reach(player,move)*extent*.58));
                    var points=new java.util.ArrayList<Vec3>();
                    for(int i=0;i<=32;i++)points.add(curve(hand,control,end,i/32.));
                    var visible=WhipCurveContact.visiblePoints(points,mc.level,player);
                    if(out==null)out=buffers.getBuffer(type);
                    boolean whipForm=com.codex.blacklight.registry.ModAttachments.getData(player,ModAttachments.PLAYER_STATE).getActivePower()==PowerForm.WHIPFIST;
                    WhipArmSurface.render(stack,out,light,visible,.105,whipForm);
                    if(visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.get(visible.size()-1));
                }
            }finally{stack.popPose();}
        }
        if(out!=null)buffers.endBatch(type);
        if(tendrilStage){
            double now=(double)mc.level.getGameTime()+partial;
            for(var web:ClientEntityTracker.webs(mc.level)){
                if(web.isRemoved()||mc.level.getEntity(web.getId())!=web)continue;
                double range=web.webRadius()+48;
                if(web.distanceToSqr(camera)>range*range || !e.getFrustum().isVisible(web.getBoundingBox().inflate(web.webRadius()+3)))continue;
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                int light=mc.getEntityRenderDispatcher().getPackedLightCoords(web,partial);
                stack.pushPose();
                try{
                    if (web.bioBombMode() || web.strandFrame().contains(";!A")) {
                        BioBombWeb.render(web,partial,stack,tendrilBuffers,light,camera);
                    } else {
                        stack.translate(-camera.x,-camera.y,-camera.z);
                        renderTendrilWebSculpted(web,partial,stack,tendrilBuffers,light);
                    }
                }finally{stack.popPose();}
            }
            for(var living:ClientEntityTracker.bombHosts(mc.level)){
                if(!living.isAlive()||mc.level.getEntity(living.getId())!=living)continue;
                long packed=ModAttachments.peekData(living,ModAttachments.BIO_BOMB_HOST,0L);
                if(packed!=0L && living.distanceToSqr(camera)<=64*64 && !living.isInvisible()
                        && e.getFrustum().isVisible(living.getBoundingBox().inflate(2))){
                    if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                    int light=mc.getEntityRenderDispatcher().getPackedLightCoords(living,partial);
                    stack.pushPose();
                    try{
                        Vec3 origin=BioBombContact.hostCenter(living,partial).subtract(camera);
                        stack.translate(origin.x,origin.y,origin.z);
                        BioBombSurface.host(new BioBombSkin(stack,tendrilBuffers.getBuffer(BioBombWeb.type()),light)
                                        .viewedFrom(origin.scale(-1)),
                                living,packed,now,partial,origin.lengthSqr()<24*24);
                    }finally{stack.popPose();}
                }
            }
            for (var caster:mc.level.players()) {
                if (caster.isInvisible() || caster.distanceToSqr(camera)>32*32) continue;
                var cast=BioBombContact.read(caster,partial);
                if (cast==null) continue;
                ArmSocket arm=(cast.left()?TENDRIL_ARM_L:TENDRIL_ARM_R).get(caster);
                Vec3 hand=arm!=null && Math.abs(now-arm.gameTime())<2
                        ? arm.origin().add(arm.forward().scale(.34)) : null;
                if (tendrilBuffers==null) tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                int light=mc.getEntityRenderDispatcher().getPackedLightCoords(caster,partial);
                BioBombContact.draw(new BioBombSkin(stack,tendrilBuffers.getBuffer(BioBombWeb.type()),light),
                        caster,cast,partial,camera,hand);
            }
            if (TendrilKnot.pending(mc.level,now)) {
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                TendrilKnot.finish(stack,tendrilBuffers,camera,now);
            }
            if (BioBombWeb.pending(mc.level,now)) {
                if(tendrilBuffers==null)tendrilBuffers=com.codex.blacklight.client.ShaderPackCompat.buffers();
                BioBombWeb.echoes(stack,tendrilBuffers,camera,now);
            }
        }
        if(tendrilBuffers!=null){
            if(slipstream!=null)tendrilBuffers.endBatch(slipstream);
            tendrilBuffers.endBatch(BioBombWeb.type());
            tendrilBuffers.endBatch(veinType);
            AuthoredDevastatorMesh.finish(tendrilBuffers);
            if(com.codex.blacklight.client.ShaderPackCompat.active())tendrilBuffers.endBatch();
        }
    }

    private static final Map<net.minecraft.world.entity.player.Player,TendrilCastMesh.Binding> TENDRIL_CASTS=new WeakHashMap<>();

    private static void renderTendrilAttack(net.minecraft.world.entity.player.Player player,WeaponVisual visual,WeaponMove move,
                                            double attackTick,float partial,Vec3 pos,Vec3 camera,PoseStack stack,
                                            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        if(player.isInvisible() || attackTick<=move.start-1.0 || attackTick>=move.end+4.4)return;
        double stretchFrac=TendrilCastMesh.reach(attackTick,move.start,move.end);
        var style=switch(move){
            case TENDRIL_CROSS_TEAR -> TendrilCastMesh.Style.CROSS;
            case TENDRIL_BLACK_HOLE -> TendrilCastMesh.Style.VORTEX;
            case TENDRIL_AIR_WEB -> TendrilCastMesh.Style.AIR;
            default -> TendrilCastMesh.Style.LASH;
        };
        boolean ranged=move==WeaponMove.TENDRIL_BLACK_HOLE || move==WeaponMove.TENDRIL_AIR_WEB;
        double reach=ranged ? com.codex.blacklight.power.HellerWeaponRules.BLACK_HOLE_CAST_RANGE : AttackReach.reach(player,move);
        Vec3 fwd=Vec3.directionFromRotation(0,visual.yaw());
        Vec3 right=new Vec3(-fwd.z,0,fwd.x);
        Vec3 shoulder=pos.add(0,1.18,0);
        Vec3 aim=Vec3.directionFromRotation(ranged?player.getXRot():Math.max(-35F,Math.min(35F,player.getXRot())),visual.yaw());
        Vec3 goal=ranged?player.getEyePosition(partial).add(aim.scale(Math.min(8.5,reach))):shoulder.add(aim.scale(reach));
        // A nearby entity is not proof of a hit. Only accept a matching web from this cast.
        com.codex.blacklight.entity.TendrilWebEntity found=null;
        int tier=ranged?2:move==WeaponMove.TENDRIL_CROSS_TEAR?1:0;
        if(attackTick>=move.start){
            var linked=TENDRIL_CASTS.get(player);
            if(linked!=null && player.level().getEntity(linked.web()) instanceof com.codex.blacklight.entity.TendrilWebEntity current
                    && !current.isRemoved() && current.ownerId()==player.getId() && !current.bioBombMode()
                    && current.distanceToSqr(shoulder)<(reach+3)*(reach+3)
                    && linked.sameCast(current.getId(),current.birthTick(),visual.move(),visual.started()))found=current;
            if(found==null)for(var web:player.level().getEntitiesOfClass(com.codex.blacklight.entity.TendrilWebEntity.class,
                    player.getBoundingBox().inflate(reach+3))){
                if(web.isRemoved() || web.bioBombMode() || web.ownerId()!=player.getId()
                        || web.distanceToSqr(shoulder)>(reach+3)*(reach+3)
                        || (web.webTier()!=tier && web.webTier()!=2)
                        || !TendrilCastMesh.current(web.birthTick(),visual.started(),web.tickCount,attackTick,move.start,move.end))continue;
                if(found==null || web.birthTick()>found.birthTick())found=web;
            }
            if(found==null)TENDRIL_CASTS.remove(player);
            else if(linked==null || linked.web()!=found.getId())
                TENDRIL_CASTS.put(player,new TendrilCastMesh.Binding(found.getId(),found.birthTick(),visual.move(),visual.started()));
        }
        double progress=TendrilCastMesh.smooth((attackTick-move.start)/Math.max(1,move.end-move.start));
        if(found!=null)goal=found.getPosition(partial);
        else if(!ranged){
            double sign=move==WeaponMove.TENDRIL_SLASH_1?-1:move==WeaponMove.TENDRIL_SLASH_2?1:0;
            double angle=sign*(.42-.88*progress);
            goal=shoulder.add(aim.scale(reach*Math.cos(angle))).add(right.scale(reach*Math.sin(angle)));
        }
        Vec3 focus=clipToWorld(player,shoulder,goal);
        boolean contact=found!=null && focus.distanceToSqr(goal)<.0001;
        double detail=com.codex.blacklight.client.PresentationSettings.effects()
                *(1-TendrilCastMesh.smooth((camera.distanceTo(pos)-14)/19));
        double phase=(attackTick-move.start)*.46;
        for(int side=0;side<2;side++){
            boolean left=side==1;
            if(style==TendrilCastMesh.Style.LASH && left!=(move==WeaponMove.TENDRIL_SLASH_1))continue;
            var socket=(left?TENDRIL_ARM_L:TENDRIL_ARM_R).get(player);
            Vec3 fallback=shoulder.add(right.scale(left?-.32:.32)).add(fwd.scale(.25));
            renderStretchedArm(player,left,socket,fallback,aim,right,focus,camera,style,stretchFrac,phase,
                    contact,detail,stack,buffers,light);
        }
    }

    private static void renderStretchedArm(net.minecraft.world.entity.player.Player player,boolean left,ArmSocket socket,
            Vec3 fallback,Vec3 aim,Vec3 right,Vec3 goal,Vec3 camera,TendrilCastMesh.Style style,
            double stretchFrac,double phase,boolean contact,double detail,PoseStack stack,
            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        boolean valid=socket!=null && Math.abs(player.level().getGameTime()-socket.gameTime())<=2L
                && socket.origin().distanceToSqr(fallback)<9;
        Vec3 origin=valid?socket.origin():fallback;
        Vec3 forward=valid?socket.forward():aim;
        Vec3 rest=origin.add(forward.scale(MIN_ARM_LEN));
        Vec3 desired=rest.lerp(goal,stretchFrac);
        Vec3 tip=clipToWorld(player,origin,desired);
        boolean bound=contact && tip.distanceToSqr(goal)<.01;
        Vec3 local=tip.subtract(origin);
        Vec3 shift=origin.subtract(camera);
        stack.pushPose();
        try{
            stack.translate(shift.x,shift.y,shift.z);
            var skin=new BioBombSkin(stack,buffers.getBuffer(BioBombWeb.type()),light).viewedFrom(camera.subtract(origin));
            if (style==TendrilCastMesh.Style.VORTEX || style==TendrilCastMesh.Style.AIR) {
                Vec3 shoulder=fallback.subtract(aim.scale(.22)).add(0,.18,0);
                Vec3 elbow=shoulder.lerp(origin,.63).subtract(origin).add(0,-.096,0);
                Vec3 elbowTip=local.lerp(elbow,TendrilCastMesh.elbowRelease(phase,stretchFrac,left));
                TendrilCastMesh.elbow(skin,elbow,elbowTip.add(0,-.14*stretchFrac,0),right,left?-1:1,phase,
                        stretchFrac,detail>.34,(a,b)->clipToWorld(player,origin.add(a),origin.add(b)).subtract(origin));
            }
            TendrilCastMesh.draw(skin,style,local,forward,right,left,phase,stretchFrac,bound,detail,
                    (a,b)->clipToWorld(player,origin.add(a),origin.add(b)).subtract(origin));
        }finally{stack.popPose();}
        if(stretchFrac>.15 && local.lengthSqr()>.04)
            WeaponTrailRenderer.captureWorld(player,left,tip.subtract(local.scale(Math.min(1,.70/local.length()))),tip);
    }

    private static void renderTendrilWebSculpted(com.codex.blacklight.entity.TendrilWebEntity web,float partial,
                                                 PoseStack stack,net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,int light){
        String segModel=AuthoredDevastatorMesh.has("skill_tendril_segment")?"skill_tendril_segment":"tendril_segment";
        String spikeModel=AuthoredDevastatorMesh.has("skill_tendril_spike")?"skill_tendril_spike":"tendril_spike";
        double age=web.tickCount+(double)partial;
        int tier=web.webTier();
        boolean bioBomb=tier>=3;
        double extend=WeaponEffectMotion.reach(age,bioBomb);
        double detail=TendrilWebRenderer.detail(Math.sqrt(web.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())));
        double baseW=bioBomb?1.24:tier==0?0.78:tier==1?0.96:1.12;
        double spikeW=bioBomb?2.40:tier==0?1.45:tier==1?1.85:2.15;
        Vec3 webPos=web.getPosition(partial);
        Vec3 bundleHub=webPos;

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

        var strands=TendrilWebRenderer.sample(web,age);
        for(int i=0;i<strands.length;i++){
            var strand=strands[i];
            if(strand==null)continue;
            Vec3 end=webPos.add(strand.tip());
            Vec3 ctrl=webPos.add(strand.control());
            double len=strand.tip().length();
            double strandW=baseW*(.92+.23*WeaponEffectMotion.ease((len-4.5)/2));
            AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bundleHub,ctrl,end,strandW,255,strand.phase()*.35);
            if(detail>.05 && (tier>=1 || (i&1)==0)){
                Vec3 ctrl2=webPos.add(strand.tip().scale(.82).subtract(strand.control()))
                        .add(0,Math.min(1.25,len*.21),0);
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,bundleHub,ctrl2,end,baseW*.48*detail,255,-strand.phase()*.45);
            }
            double spikeGrowth=WeaponEffectMotion.ease((extend-.62)/.38)*WeaponEffectMotion.ease(len/1.15);
            if(spikeGrowth>.04){
                emitSpike(stack,buffers,light,spikeModel,ctrl,end,spikeW*spikeGrowth,1,i);
            }
            // Crosslinks attach to points on the current animated strands.
            if(tier<2 || strands.length<3 || detail<=.05)continue;
            for(int step=1;step<=2;step++){
                if(step==2 && (!bioBomb || (i&1)!=0 || strands.length<5))break;
                var other=strands[(i+step)%strands.length];
                if(other==null)continue;
                double span=strand.tip().distanceToSqr(other.tip());
                if(span<=.5 || span>=72)continue;
                double t=step==1?.44:.58;
                Vec3 ma=webPos.add(strand.at(t)),mb=webPos.add(other.at(t));
                Vec3 mid=ma.lerp(mb,.5).add(0,step==1?.14+.08*Math.sin(age*.4+i):.12,0);
                AuthoredDevastatorMesh.strand(stack,buffers,light,segModel,ma,mid,mb,baseW*(step==1?.42:.36)*detail,255,i*.9);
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

    private static Vec3 clipToWorld(net.minecraft.world.entity.LivingEntity player,Vec3 from,Vec3 to){
        var hit=player.level().clip(new net.minecraft.world.level.ClipContext(from,to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK?hit.getLocation():to;
    }

    private static Vec3 curve(Vec3 hand,Vec3 control,Vec3 tip,double t){
        return hand.scale((1-t)*(1-t)).add(control.scale(2*t*(1-t))).add(tip.scale(t*t));
    }
}
