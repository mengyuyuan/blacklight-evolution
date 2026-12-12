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
        double now=(double)p.level().getGameTime()+mc.getFrameTime();
        double attackTick=visual.attackPose()>=0?visual.attackPose()*20:now-visual.started();
        if(move==null||visual.charging()||visual.traveling()||attackTick<move.start-1||attackTick>move.end+1)return;
        if(move.form==PowerForm.BLADE&&move.contactIndex((int)Math.floor(attackTick))<0)return;
        if(visual.attackPose()>=0)return;
        var lists=TRAILS.computeIfAbsent(p,k->{
            var slots=new ArrayList<ArrayDeque<Sample>>(SLOTS);
            for(int i=0;i<SLOTS;i++)slots.add(new ArrayDeque<>());
            return List.copyOf(slots);
        });
        var list=lists.get(slot);
        // Captures happen before the render event. Thaw here before stale
        // samples or a shifted attack start would erase the pose at contact.
        thaw(p,lists,now,visual.started());
        if(!list.isEmpty() && list.getLast().action==visual.started() && list.getLast().move==visual.move()
                && now>=list.getLast().time && now-list.getLast().time<.08)return;
        if(move.form!=PowerForm.WHIPFIST && move.form!=PowerForm.TENDRILS){
            // The added reach is a visible cutting/pressure wake, rooted at the actual limb.
            tip=com.codex.blacklight.combat.AttackReach.visualTip(p,p.getPosition(mc.getFrameTime()),tip);
            var hit=p.level().clip(new net.minecraft.world.level.ClipContext(inner,tip,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
            if(hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK)tip=hit.getLocation();
        }
        while(!list.isEmpty()&&now-list.getFirst().time>4.5)list.removeFirst();
        if(!list.isEmpty()){
            var last=list.getLast();
            if(now<last.time||tip.distanceToSqr(last.tip)>16||last.action!=visual.started()||last.move!=visual.move()||now-last.time>1.5){list.clear();}
        }
        var form=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower();
        list.add(new Sample(now,visual.started(),visual.move(),form,inner,tip));while(list.size()>45)list.removeFirst();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=com.codex.blacklight.client.ShaderPackCompat.effectStage()
                ||com.codex.blacklight.client.ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes())return;
        var mc=Minecraft.getInstance();if(mc.level==null){TRAILS.clear();FROZEN_AT.clear();return;}
        if(TRAILS.isEmpty()){FROZEN_AT.clear();return;}
        double now=(double)mc.level.getGameTime()+e.getPartialTick();
        var type=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);var buffers=com.codex.blacklight.client.ShaderPackCompat.buffers();VertexConsumer out=null;
        var stack=e.getPoseStack();var camera=e.getCamera().getPosition();stack.pushPose();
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
                    thaw(player,entry.getValue(),now,visual.started());
                }
                if(player.distanceToSqr(camera)>96*96)continue;
                for(var samples:entry.getValue()){
                    if(!hitstop)while(!samples.isEmpty()&&sampleNow-samples.getFirst().time>4.5)samples.removeFirst();
                    if(samples.size()<2)continue;
                    var it=samples.iterator();
                    Sample a=null,b=it.next(),c=it.next();
                    double energy=energy(b,c,camera);
                    while(true){
                        Sample d=it.hasNext()?it.next():null;
                        double nextEnergy=d==null?energy:energy(c,d,camera);
                        double end=d==null?energy:.5*(energy+nextEnergy);
                        if(sampleNow-c.time<trailLife(c.form)&&Math.max(energy,end)>.005&&c.tip.distanceToSqr(b.tip)>1e-7){
                            if(out==null)out=buffers.getBuffer(type);
                            drawArc(out,stack,a,b,c,d,sampleNow,camera,energy,end);
                        }
                        if(d==null)break;
                        a=b;b=c;c=d;
                        energy=end;
                    }
                }
            }
        }finally{stack.popPose();if(out!=null)buffers.endBatch(type);}
    }
    private static double energy(Sample a,Sample b,Vec3 camera){
        // Thin and dim the wake as it crosses the lens. Retain the rest of the arc.
        double near=Math.min(b.inner.distanceToSqr(camera),b.tip.distanceToSqr(camera));
        return WeaponEffectMotion.sweep(b.tip.distanceToSqr(a.tip),b.time-a.time)
                *(.20+.80*WeaponEffectMotion.ease((near-.06)/.70));
    }
    private static void thaw(Player player,List<ArrayDeque<Sample>> slots,double now,long started){
        Freeze freeze=FROZEN_AT.remove(player);
        if(freeze!=null&&now>freeze.at()){
            double delta=now-freeze.at();
            for(var samples:slots)shiftFrozenSamples(samples,freeze.action(),freeze.move(),delta,started);
        }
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
    private record Edge(Vec3 inner,Vec3 tip,double age,double energy){}
    private static void drawArc(VertexConsumer out,PoseStack stack,Sample a,Sample b,Sample c,Sample d,
                                double now,Vec3 camera,double startEnergy,double endEnergy){
        // Subdivide only long motion steps. Keep the actual samples fixed, even
        // under hitstop. Subtract the camera before narrowing to float.
        int steps=b.tip.distanceToSqr(camera)>32*32?1:Math.min(4,1+(int)(b.tip.distanceTo(c.tip)/.42));
        if(a==null)a=b;
        if(d==null)d=c;
        Edge previous=new Edge(b.inner.subtract(camera),b.tip.subtract(camera),now-b.time,startEnergy);
        for(int i=1;i<=steps;i++){
            double t=(double)i/steps;
            Vec3 inner=i==steps?c.inner:WeaponEffectMotion.arc(a.inner,b.inner,c.inner,d.inner,t);
            Vec3 tip=i==steps?c.tip:WeaponEffectMotion.arc(a.tip,b.tip,c.tip,d.tip,t);
            Edge next=new Edge(inner.subtract(camera),tip.subtract(camera),
                    now-b.time-(c.time-b.time)*t,startEnergy+(endEnergy-startEnergy)*t);
            drawSegment(out,stack,previous,next,c.form);
            previous=next;
        }
    }
    private static void drawSegment(VertexConsumer out,PoseStack stack,Edge previous,Edge sample,PowerForm form){
        switch(form){
            case BLADE -> {
                ribbon(out,stack,previous,sample,.18,.64,3.6,130,0x4c171b);
                ribbon(out,stack,previous,sample,.48,1.0,2.8,175,0xc7b5b0);
                ribbon(out,stack,previous,sample,.86,1.0,1.3,200,0xffe4d4);
            }
            case CLAWS -> {
                ribbon(out,stack,previous,sample,.18,.78,3.0,165,0x7a141c);
                ribbon(out,stack,previous,sample,.58,1.0,1.6,210,0xf2dcd6);
            }
            case HAMMERFISTS -> {
                ribbon(out,stack,previous,sample,.08,.75,4.2,175,0x2b211f);
                ribbon(out,stack,previous,sample,.35,1.0,3.2,150,0x8f3a29);
            }
            case WHIPFIST -> {
                ribbon(out,stack,previous,sample,.10,.72,3.4,160,0x6b141a);
                ribbon(out,stack,previous,sample,.45,1.0,2.1,195,0xe8d8d2);
            }
            case TENDRILS -> {
                ribbon(out,stack,previous,sample,.10,.78,3.4,165,0x261519);
                ribbon(out,stack,previous,sample,.48,1.0,2.0,215,0xe02836);
            }
            default -> {
                ribbon(out,stack,previous,sample,.18,.75,2.5,115,0x7d534e);
                ribbon(out,stack,previous,sample,.60,1.0,1.5,155,0xf0e4de);
            }
        }
    }
    private static void ribbon(VertexConsumer out,PoseStack stack,Edge old,Edge next,double from,double to,double life,int opacity,int rgb){
        double f0=WeaponEffectMotion.fade(old.age,life),f1=WeaponEffectMotion.fade(next.age,life);
        int a=(int)(opacity*f0*old.energy),b=(int)(opacity*f1*next.energy);
        if((a|b)==0)return;
        // As the stroke dissipates the broad pigment contracts toward the edge.
        double w0=(to-from)*(.14+.86*f0)*(.55+.45*old.energy);
        double w1=(to-from)*(.14+.86*f1)*(.55+.45*next.energy);
        Vec3 i0=old.inner.lerp(old.tip,to-w0),m0=old.inner.lerp(old.tip,to-w0*.42),o0=old.inner.lerp(old.tip,to);
        Vec3 i1=next.inner.lerp(next.tip,to-w1),m1=next.inner.lerp(next.tip,to-w1*.42),o1=next.inner.lerp(next.tip,to);
        vertex(out,stack,i0,rgb);vertex(out,stack,m0,a<<24|rgb);
        vertex(out,stack,m1,b<<24|rgb);vertex(out,stack,i1,rgb);
        vertex(out,stack,m0,a<<24|rgb);vertex(out,stack,o0,rgb);
        vertex(out,stack,o1,rgb);vertex(out,stack,m1,b<<24|rgb);
    }
    private static void vertex(com.mojang.blaze3d.vertex.VertexConsumer out,PoseStack stack,Vec3 point,int color){
        out.vertex((stack.last()).pose(),(float)point.x,(float)point.y,(float)point.z).color(color).uv(.5F,.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xf000f0).normal((stack.last()).normal(),0,1,0).endVertex();
    }
}
