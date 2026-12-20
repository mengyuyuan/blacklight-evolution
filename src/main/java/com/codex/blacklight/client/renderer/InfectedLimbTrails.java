package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import java.util.*;

/** Short, wet fibres follow posed physical limbs, never a guessed orbit beside the actor. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class InfectedLimbTrails {
    private record Sample(double at,Vec3 point){}
    private static final Map<Mob,Map<Integer,ArrayDeque<Sample>>> STATES=new WeakHashMap<>();
    private InfectedLimbTrails(){}
    private static boolean active(Mob mob){
        if(mob.isInvisible()||!mob.isAlive()||com.codex.blacklight.registry.ModAttachments.getData(mob, com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL).active())return false;
        if(mob instanceof BlacklightCommonInfected civilian){
            if(civilian.attackStarted()<0)return false;
            if(civilian.attackHand()==CommonInfectedLeap.HAND)return civilian.leapLandAge(0)<0&&CommonInfectedLeap.damageWindow(civilian.leapPunchAge(0));
            long t=civilian.level().getGameTime()-civilian.attackStarted();return t>=6&&t<=18;
        }
        if(mob instanceof BlacklightHunter hunter){
            if(!hunter.committedAttack())return false;
            float age=hunter.attackAge(0);
            if(hunter.attackMove()==com.codex.blacklight.combat.CreatureAttack.COUNTER)return age>=7.333333F&&age<=22;
            if(hunter.counterBarrage())return java.util.Arrays.stream(hunter.attackMove().windows()).anyMatch(w->age>=w.from()*20&&age<=w.to()*20);
            return hunter.attackMove()!=com.codex.blacklight.combat.CreatureAttack.DODGE&&age>6&&age<34;
        }
        if(mob instanceof BlacklightInfectedHost host){if(host.isEvolved()||!host.nativeAction().isEmpty())return false;float t=host.tissueStrikeElapsed(0);var core=host.organActionCore();boolean organ=false;if(core!=null){var cycle=TissueOrganCycle.cycle(core);float at=host.organActionElapsed(0);organ=at>=cycle.windup()-2&&at<=cycle.retract()+1;}return mob.swinging||t>=7&&t<=19||organ;}
        return mob.swinging||TissueActions.core(mob)!=null;
    }
    public static void capture(Mob mob,int slot,PoseStack.Pose pose,Vec3 local){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes()||!active(mob))return;var mc=Minecraft.getInstance();if(mc.player==null||mc.player.distanceToSqr(mob)>64*64)return;
        float partial=mc.getFrameTime();double now=mob.level().getGameTime()+partial;
        if(STATES.size()>=128&&!STATES.containsKey(mob))return;
        var point=BlacklightBoneRendering.entityWorldRelative(pose.pose(),new Vector3f((float)local.x,(float)local.y,(float)local.z),com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix());var world=new Vec3(point.x,point.y,point.z).add(mc.gameRenderer.getMainCamera().getPosition());
        if(mob instanceof BlacklightHunter hunter&&(hunter.attackMove()==com.codex.blacklight.combat.CreatureAttack.COUNTER||hunter.counterBarrage())){
            boolean left=hunter.attackMove()==com.codex.blacklight.combat.CreatureAttack.COUNTER;
            if(!left){
                float age=hunter.attackAge(0);var window=java.util.Arrays.stream(hunter.attackMove().windows()).filter(w->age>=w.from()*20&&age<=w.to()*20).findFirst();
                if(window.isEmpty())return;left=window.get().left();
            }
            if(slot!=(left?"left_forearm":"right_forearm").hashCode())return;
            world=com.codex.blacklight.combat.HunterContactPose.hand(hunter.attackMove(),hunter.attackAge(partial),left,hunter.getPosition(partial),net.minecraft.util.Mth.rotLerp(partial,hunter.yBodyRotO,hunter.yBodyRot)).tip();
        }
        var q=STATES.computeIfAbsent(mob,k->new HashMap<>()).computeIfAbsent(slot,k->new ArrayDeque<>());
        if(!q.isEmpty()){var previous=q.getLast();if(now<previous.at||now-previous.at>1.5||world.distanceToSqr(previous.point)>9)q.clear();
            else if(now-previous.at<(BattleFrames.dense()&&world.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition())>18*18?.36:.08))return;}
        q.add(new Sample(now,world));while(q.size()>24)q.removeFirst();
    }
    // A narrow trail has no visible rear profile at distance. Keep both the red
    // body and full-bright core, aligned to the same two live limb samples.
    private static void trail(PoseStack pose,VertexConsumer out,int light,Vec3 a,Vec3 b,double radius,int color,Vec3 camera){
        if(!BattleFrames.busy()||camera.distanceToSqr(a)<=18*18){
            ConsumedMobVisuals.tube(pose,out,light,a,b,radius,color);return;
        }
        var face=camera.subtract(a).normalize();
        var side=b.subtract(a).cross(face).normalize().scale(radius);
        ConsumedMobVisuals.vertex(pose,out,light,a.subtract(side),face,color,.5F,.5F);
        ConsumedMobVisuals.vertex(pose,out,light,a.add(side),face,color,.5F,.5F);
        ConsumedMobVisuals.vertex(pose,out,light,b.add(side),face,color,.5F,.5F);
        ConsumedMobVisuals.vertex(pose,out,light,b.subtract(side),face,color,.5F,.5F);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;var mc=Minecraft.getInstance();if(mc.level==null){STATES.clear();return;}
        if(STATES.isEmpty())return;
        double now=mc.level.getGameTime()+e.getPartialTick();STATES.entrySet().removeIf(v->{if(v.getKey().isRemoved()||v.getKey().level()!=mc.level)return true;for(var q:v.getValue().values())while(!q.isEmpty()&&now-q.getFirst().at>2.8)q.removeFirst();return v.getValue().values().stream().allMatch(ArrayDeque::isEmpty);});
        if(STATES.isEmpty())return;
        var outerType=RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);var innerType=RenderType.entityTranslucentEmissive(ConsumedMobVisuals.WHITE);
        var buffers=mc.renderBuffers().bufferSource();com.mojang.blaze3d.vertex.VertexConsumer outOuter=null,outInner=null;var pose=e.getPoseStack();var camera=e.getCamera().getPosition();pose.pushPose();
        try{
            pose.translate(-camera.x,-camera.y,-camera.z);
            for(var state:STATES.entrySet())for(var q:state.getValue().values()){
                while(!q.isEmpty()&&now-q.getFirst().at>2.8)q.removeFirst();Sample old=null;
                for(var sample:q){if(old!=null&&old.point.distanceToSqr(sample.point)>.0002){if(outOuter==null)outOuter=buffers.getBuffer(outerType);float fade=(float)com.codex.blacklight.forge.WingMath.clamp(1-(now-old.at)/2.8,0,1);int a=Math.min(200,Math.round(fade*185));trail(pose,outOuter,0x00b000b0,old.point,sample.point,.024+fade*.042,(a<<24)|0x4a0c16,camera);}old=sample;}
            }
            for(var state:STATES.entrySet())for(var q:state.getValue().values()){
                Sample old=null;
                for(var sample:q){if(old!=null&&old.point.distanceToSqr(sample.point)>.0002){if(outInner==null)outInner=buffers.getBuffer(innerType);float fade=(float)com.codex.blacklight.forge.WingMath.clamp(1-(now-old.at)/2.8,0,1);int a=Math.min(235,Math.round(fade*225));trail(pose,outInner,LightTexture.FULL_BRIGHT,old.point,sample.point,.008+fade*.018,(a<<24)|0xff2e40,camera);}old=sample;}
            }
        }finally{pose.popPose();if(outOuter!=null)buffers.endBatch(outerType);if(outInner!=null)buffers.endBatch(innerType);}
    }
}
