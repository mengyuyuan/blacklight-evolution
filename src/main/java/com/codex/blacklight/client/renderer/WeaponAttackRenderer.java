package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;

/** Weapon reach is visible: a lash grows out of the rendered hand, quake follows contact. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WeaponAttackRenderer {
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        float partial=e.getPartialTick();var camera=e.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();var type=RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE);
        com.mojang.blaze3d.vertex.VertexConsumer out=null;
        var stack=e.getPoseStack();
        for(var player:mc.level.players()){
            if(player.distanceToSqr(camera)>96*96)continue;
            var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);var move=visual.spec();if(move==null)continue;
            if(visual.traveling())continue;
            if(move.form==PowerForm.WHIPFIST && WhipTetherRenderer.deployedGrab(player))continue;
            double tick=visual.attackPose()>=0?visual.attackPose()*20:mc.level.getGameTime()+partial-visual.started();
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
                        boolean tipVisible=!visible.isEmpty() && visible.size()==points.size() && visible.get(visible.size()-1).distanceToSqr(points.get(points.size()-1))<1e-8;
                        if(out==null)out=buffers.getBuffer(type);
                        WhipArmSurface.render(stack,out,light,visible,Math.max(.105,sourceCurve.radius()),tipVisible);
                        if(tipVisible && visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.get(visible.size()-1));
                        continue;
                    }
                    tick=attackTick;
                    var forward=WeaponCombatSystem.strikeDirection(move,visual.yaw(),tick);
                    var hand=WhipTetherRenderer.capturedHand(player.getId());if(hand==null)hand=pos.add(0,1.1,0).add(forward.scale(.4));
                    double extent=com.codex.blacklight.util.MathCompat.clamp((tick-move.start+4)/4,0,1)*com.codex.blacklight.util.MathCompat.clamp((move.end+5-tick)/5,0,1);
                    var end=pos.add(0,1.15,0).add(forward.scale(AttackReach.reach(player,move)*extent));
                    // The middle of a flexible lash trails behind its cutting tip.
                    // Keep the tip on the same swept ray used by server hit detection.
                    var trailing=WeaponCombatSystem.strikeDirection(move,visual.yaw(),Math.max(move.start,tick-2));
                    var control=pos.add(0,1.05,0).add(trailing.scale(AttackReach.reach(player,move)*extent*.58));
                    var points=new java.util.ArrayList<Vec3>();
                    for(int i=0;i<=32;i++)points.add(curve(hand,control,end,i/32.));
                    var visible=WhipCurveContact.visiblePoints(points,mc.level,player);
                    if(out==null)out=buffers.getBuffer(type);
                    WhipArmSurface.render(stack,out,light,visible,.105);
                    if(visible.size()>1)WeaponTrailRenderer.captureWorld(player,false,visible.get(visible.size()-2),visible.get(visible.size()-1));
                }
            }finally{stack.popPose();}
        }
        if(out!=null)buffers.endBatch(type);
    }
    private static Vec3 curve(Vec3 hand,Vec3 control,Vec3 tip,double t){
        return hand.scale((1-t)*(1-t)).add(control.scale(2*t*(1-t))).add(tip.scale(t*t));
    }
}
