package com.codex.blacklight.client.renderer;

import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import java.util.*;

/** Short, translucent ribbons sampled from the actual rendered weapon joints. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WeaponTrailRenderer {
    private static final int SLOTS = 9;
    record Sample(double time,long action,int move,PowerForm form,Vec3 inner,Vec3 tip){
        Sample shifted(double delta,long newAction){return new Sample(time+delta,newAction,move,form,inner,tip);}
    }
    private record Freeze(double at,long action,int move){}
    private static final Map<Player,List<ArrayDeque<Sample>>> TRAILS=new WeakHashMap<>();
    private static final Map<Player,Freeze> FROZEN_AT=new WeakHashMap<>();
    public static void capture(AbstractClientPlayer p,PoseStack stack,boolean left,com.codex.blacklight.client.model.ClawArmModel model){
        if(VisionPowerRenderer.drawingSilhouettes()||com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();
        if(form!=PowerForm.BLADE){capture(p,stack,left);return;}
        for(int i=0;i<2;i++){
            String prefix=i==0?"trail":"reverse";
            var root=model.anchor(prefix+"Root_R",new Vector3f(0,.3F,0));
            var tip=model.anchor(prefix+"Tip_R",new Vector3f(0,1.1F,0));
            captureWorld(p,i==0?0:4,BlacklightBoneRendering.worldPoint(stack,grown(p,root,left)),BlacklightBoneRendering.worldPoint(stack,grown(p,tip,left)));
        }
    }
    public static void capture(AbstractClientPlayer p,PoseStack stack,boolean left){
        if(VisionPowerRenderer.drawingSilhouettes()||com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();
        if(form==PowerForm.WHIPFIST)return;
        if(form==PowerForm.BLADE){
            captureBlade(p,stack,0,-.09F,.32F,-.09F,.026729F,1.107F,.026729F);
            captureBlade(p,stack,4,-.09F,.12F,-.09F,-.045821F,-.414F,-.045821F);
            return;
        }
        if(form==PowerForm.CLAWS){
            captureClawFinger(p,stack,left?1:0,left,0F,.42F,0F,1.05F);
            captureClawFinger(p,stack,left?7:5,left,-.085F,.42F,-.11F,.99F);
            captureClawFinger(p,stack,left?8:6,left,.085F,.42F,.11F,.99F);
            return;
        }
        if(form==PowerForm.TENDRILS){
            captureLocal(p,stack,left?1:0,.38F,.85F);
            return;
        }
        float tip=form==PowerForm.HAMMERFISTS?.79F:form==PowerForm.NONE?.53F:.67F;
        captureLocal(p,stack,left?1:0,form==PowerForm.HAMMERFISTS?.28F:.40F,tip);
    }
    private static void captureClawFinger(AbstractClientPlayer p,PoseStack stack,int slot,boolean left,float xInner,float yInner,float xTip,float yTip){
        var a=BlacklightBoneRendering.worldPoint(stack,grown(p,new Vector3f(xInner,yInner,0),left));
        var b=BlacklightBoneRendering.worldPoint(stack,grown(p,new Vector3f(xTip,yTip,.1F),left));
        captureWorld(p,slot,a,b);
    }
    private static Vector3f grown(AbstractClientPlayer p,Vector3f point,boolean left){
        return WeaponScaleRenderer.sample(p,net.minecraft.client.Minecraft.getInstance().getFrameTime())[left?1:0].point(point);
    }
    private static void captureBlade(AbstractClientPlayer p,PoseStack stack,int slot,float x,float y,float z,float tx,float ty,float tz){
        var root=com.codex.blacklight.client.model.BladeShape.point(x,y,z);
        var tip=com.codex.blacklight.client.model.BladeShape.point(tx,ty,tz);
        var a=BlacklightBoneRendering.worldPoint(stack,grown(p,new Vector3f((float)root.x,(float)root.y,(float)root.z),false));
        var b=BlacklightBoneRendering.worldPoint(stack,grown(p,new Vector3f((float)tip.x,(float)tip.y,(float)tip.z),false));
        captureWorld(p,slot,a,b);
    }
    public static void captureLocal(AbstractClientPlayer p,PoseStack stack,int slot,float inner,float tip){
        if(VisionPowerRenderer.drawingSilhouettes()||com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();
        var a=BlacklightBoneRendering.worldPoint(stack,slot<2?grown(p,new Vector3f(0,inner,0),slot==1):new Vector3f(0,inner,0));
        var b=BlacklightBoneRendering.worldPoint(stack,slot<2?grown(p,new Vector3f(form==PowerForm.BLADE?-.08F:0,tip,form==PowerForm.BLADE?-.08F:.1F),slot==1):new Vector3f(form==PowerForm.BLADE?-.08F:0,tip,form==PowerForm.BLADE?-.08F:.1F));
        captureWorld(p,slot,a,b);
    }
    public static void captureWorld(Player p,boolean left,Vec3 inner,Vec3 tip){
        captureWorld(p,left?1:0,inner,tip);
    }
    private static void captureWorld(Player p,int slot,Vec3 inner,Vec3 tip){
        var mc=Minecraft.getInstance();var visual=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);var move=visual.spec();
        double now=p.level().getGameTime()+mc.getFrameTime();
        var lists=TRAILS.computeIfAbsent(p,k->{
            var slots=new ArrayList<ArrayDeque<Sample>>(SLOTS);
            for(int i=0;i<SLOTS;i++)slots.add(new ArrayDeque<>());
            return List.copyOf(slots);
        });
        var list=lists.get(slot);
        double attackTick=visual.attackPose()>=0?visual.attackPose()*20:now-visual.started();
        if(move==null||visual.charging()||visual.traveling()||attackTick<move.start-1||attackTick>move.end+1)return;
        if(move.form==PowerForm.BLADE&&move.contactIndex((int)Math.floor(attackTick))<0)return;
        if(move.form!=PowerForm.WHIPFIST && move.form!=PowerForm.TENDRILS){
            // The added reach is a visible cutting/pressure wake, rooted at the actual limb.
            tip=com.codex.blacklight.combat.AttackReach.visualTip(p,p.getPosition(mc.getFrameTime()),tip);
            var hit=p.level().clip(new net.minecraft.world.level.ClipContext(inner,tip,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
            if(hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK)tip=hit.getLocation();
        }
        if(visual.attackPose()>=0)return;
        while(!list.isEmpty()&&now-list.getFirst().time>4.5)list.removeFirst();
        if(!list.isEmpty()){
            var last=list.getLast();if(now==last.time)return;
            if(now<last.time||tip.distanceToSqr(last.tip)>16||last.action!=visual.started()||last.move!=visual.move()||now-last.time>1.5){list.clear();}
            else if(now-last.time<.08)return;
        }
        var form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();
        list.add(new Sample(now,visual.started(),visual.move(),form,inner,tip));while(list.size()>45)list.removeFirst();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        var mc=Minecraft.getInstance();if(mc.level==null){TRAILS.clear();FROZEN_AT.clear();return;}
        if(TRAILS.isEmpty()){FROZEN_AT.clear();return;}
        double now=mc.level.getGameTime()+e.getPartialTick();
        var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);var buffers=mc.renderBuffers().bufferSource();VertexConsumer out=null;
        var stack=e.getPoseStack();var camera=e.getCamera().getPosition();stack.pushPose();stack.translate(-camera.x,-camera.y,-camera.z);
        try{
            TRAILS.entrySet().removeIf(entry->entry.getKey().isRemoved()||entry.getKey().level()!=mc.level);
            FROZEN_AT.keySet().removeIf(player->player.isRemoved()||player.level()!=mc.level);
            for(var entry:TRAILS.entrySet()){
                var player=entry.getKey();
                if(!ModAttachments.available(player))continue;
                var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
                boolean hitstop=visual.attackPose()>=0&&visual.spec()!=null;
                double sampleNow=now;
                if(hitstop){
                    sampleNow=FROZEN_AT.computeIfAbsent(player,ignored->new Freeze(now,visual.started(),visual.move())).at();
                }else{
                    Freeze freeze=FROZEN_AT.remove(player);
                    if(freeze!=null&&now>freeze.at()){
                        double delta=now-freeze.at();
                        for(var samples:entry.getValue())shiftFrozenSamples(samples,freeze.action(),freeze.move(),delta,visual.started());
                    }
                }
                for(var samples:entry.getValue()){
                    if(!hitstop)while(!samples.isEmpty()&&sampleNow-samples.getFirst().time>4.5)samples.removeFirst();
                    Sample previous=null;for(var sample:samples){
                        double life=trailLife(sample.form);
                        if(sampleNow-sample.time>life)continue;
                        if(previous!=null&&sample.tip.distanceToSqr(previous.tip)>.0009){
                            if(out==null)out=buffers.getBuffer(type);
                            drawSegment(out,stack,previous,sample,sampleNow);
                        }
                        previous=sample;
                    }
                }
            }
        }finally{stack.popPose();if(out!=null)buffers.endBatch(type);}
    }
    static void shiftFrozenSamples(ArrayDeque<Sample> samples,long frozenAction,int frozenMove,double delta,long newAction){
        int count=samples.size();
        for(int i=0;i<count;i++){
            var item=samples.removeFirst();
            samples.addLast(item.action==frozenAction&&item.move==frozenMove?item.shifted(delta,newAction):item);
        }
    }
    private static double trailLife(PowerForm form){
        return switch(form){
            case HAMMERFISTS -> 4.2;
            case BLADE -> 3.6;
            case WHIPFIST,TENDRILS -> 3.4;
            case CLAWS -> 3.0;
            default -> 2.5;
        };
    }
    private static void drawSegment(com.mojang.blaze3d.vertex.VertexConsumer out,PoseStack stack,Sample previous,Sample sample,double now){
        switch(sample.form){
            case BLADE -> {
                ribbon(out,stack,previous,sample,now,.18,.64,3.6,130,0x4c171b);
                ribbon(out,stack,previous,sample,now,.48,1.0,2.8,175,0xc7b5b0);
                ribbon(out,stack,previous,sample,now,.86,1.0,1.3,200,0xffe4d4);
            }
            case CLAWS -> {
                ribbon(out,stack,previous,sample,now,.18,.78,3.0,165,0x7a141c);
                ribbon(out,stack,previous,sample,now,.58,1.0,1.6,210,0xf2dcd6);
            }
            case HAMMERFISTS -> {
                ribbon(out,stack,previous,sample,now,.08,.75,4.2,175,0x2b211f);
                ribbon(out,stack,previous,sample,now,.35,1.0,3.2,150,0x8f3a29);
            }
            case WHIPFIST -> {
                ribbon(out,stack,previous,sample,now,.10,.72,3.4,160,0x6b141a);
                ribbon(out,stack,previous,sample,now,.45,1.0,2.1,195,0xe8d8d2);
            }
            case TENDRILS -> {
                ribbon(out,stack,previous,sample,now,.10,.78,3.4,165,0x261519);
                ribbon(out,stack,previous,sample,now,.48,1.0,2.0,215,0xe02836);
            }
            default -> {
                ribbon(out,stack,previous,sample,now,.18,.75,2.5,115,0x7d534e);
                ribbon(out,stack,previous,sample,now,.60,1.0,1.5,155,0xf0e4de);
            }
        }
    }
    private static void ribbon(com.mojang.blaze3d.vertex.VertexConsumer out,PoseStack stack,Sample old,Sample next,double now,double from,double to,double life,int opacity,int rgb){
        int a=(int)(opacity*net.minecraft.util.Mth.clamp(1-(now-old.time)/life,0,1)),b=(int)(opacity*net.minecraft.util.Mth.clamp(1-(now-next.time)/life,0,1));
        double mid=(from+to)*.5;
        vertex(out,stack,old.inner.lerp(old.tip,from),rgb);vertex(out,stack,old.inner.lerp(old.tip,mid),a<<24|rgb);
        vertex(out,stack,next.inner.lerp(next.tip,mid),b<<24|rgb);vertex(out,stack,next.inner.lerp(next.tip,from),rgb);
        vertex(out,stack,old.inner.lerp(old.tip,mid),a<<24|rgb);vertex(out,stack,old.inner.lerp(old.tip,to),rgb);
        vertex(out,stack,next.inner.lerp(next.tip,to),rgb);vertex(out,stack,next.inner.lerp(next.tip,mid),b<<24|rgb);
    }
    private static void vertex(com.mojang.blaze3d.vertex.VertexConsumer out,PoseStack stack,Vec3 point,int color){
        out.vertex((stack.last()).pose(),(float)point.x,(float)point.y,(float)point.z).color(color).uv(.5F,.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xf000f0).normal((stack.last()).normal(),0,1,0).endVertex();
    }
}
