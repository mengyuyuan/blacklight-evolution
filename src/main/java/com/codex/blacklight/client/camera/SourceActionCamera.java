package com.codex.blacklight.client.camera;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** One source animation clock for body pose, camera events, impact pause and consume recovery. */
final class SourceActionCamera {
    record Values(double dolly,double zoom,double reAim,Vec3 offset) {
        static final Values NEUTRAL=new Values(1,1,0,Vec3.ZERO);
        Values blend(Values next,double weight){return new Values(Mth.lerp(weight,dolly,next.dolly),Mth.lerp(weight,zoom,next.zoom),Mth.lerp(weight,reAim,next.reAim),offset.lerp(next.offset,weight));}
    }
    private record Clock(String key,long started,double seconds,float facing) {}
    private Clock previous;
    private Values current=Values.NEUTRAL,leaving=Values.NEUTRAL;
    private Values entry=Values.NEUTRAL;
    private double exitTime,exitDuration;
    private double entryAt,entryOut,highWater;
    private float facing;
    private LivingEntity cachedVictim;
    private long victimTick=Long.MIN_VALUE;
    private final ImpactEnvelope contact=new ImpactEnvelope();
    private double contactTime;
    private double smoothedDollyScale=1;
    private final SourceCameraShake shake=new SourceCameraShake();
    void reset(){previous=null;current=leaving=entry=Values.NEUTRAL;exitTime=exitDuration=0;entryAt=entryOut=0;highWater=-.000001;cachedVictim=null;victimTick=Long.MIN_VALUE;contactTime=0;contact.clear();smoothedDollyScale=1;shake.reset();}
    Values update(LocalPlayer player,float partial,double dt,Vec3 camera) {
        Clock clock=clock(player,partial);
        if(clock==null) {
            Values proc=proceduralConsume(player,partial);
            if(proc!=null){
                current=proc;previous=null;leaving=proc;exitTime=0;exitDuration=0.25;
            }else{
                if(previous!=null){leaving=current;exitTime=0;exitDuration=Math.max(.001,remainingOut());previous=null;}
                exitTime+=dt;current=leaving.blend(Values.NEUTRAL,ease(exitTime/Math.max(.001,exitDuration)));
            }
        }else {
            boolean same=previous!=null&&clock.key.equals(previous.key)&&clock.started==previous.started;
            if(!same) {
                double out=previous==null?Math.max(0,exitDuration-exitTime):remainingOut();
                entry=current;entryAt=clock.seconds;entryOut=out;
                highWater=-.000001;
            }
            var events=SourceCameraEvents.events(clock.key);
            for(var event:events) {
                if(event.start()>clock.seconds)break;
                if(event.kind().equals("cameraShakeRequest")&&event.start()>highWater
                        &&clock.seconds-event.start()<.2)shake.request(event.size(),event.range(),player.position(),camera);
            }
            highWater=Math.max(highWater,clock.seconds);
            SourceCameraEvents.Event active=null;Values from=Values.NEUTRAL;
            double bodyHeight=clock.key.startsWith("consume_") && clock.key.endsWith("_actor")
                    ? player.getBbHeight() / Math.max(.01, player.getScale()) : 0;
            for(var event:events) {
                if(!event.kind().equals("punchinCamera")||event.start()>clock.seconds)continue;
                from=active==null?entryValue(event.start()):sample(active,from,event.start(),bodyHeight);active=event;
            }
            current=active==null?entryValue(clock.seconds):sample(active,from,clock.seconds,bodyHeight);
            previous=clock;facing=clock.facing;leaving=current;exitTime=0;
        }
        if(dt>0)contactTime+=dt;
        shake.update(dt);
        double push=contact.value(contactTime);
        var visual=ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);
        double targetScale=1;
        if(visual.charging()&&visual.spec()!=null){
            double age=com.codex.blacklight.util.MathCompat.clamp((player.level().getGameTime()-visual.started()+partial)/14D,0D,1D);
            targetScale=1+.055*age;
        }else if(!player.onGround()&&visual.spec()!=null&&visual.spec().divingStrike()){
            double dive=com.codex.blacklight.util.MathCompat.clamp((-player.getDeltaMovement().y-.15)/1.15,0D,1D);
            targetScale=1-.07*dive;
        }
        double alpha=1-Math.exp(-Math.max(0,dt)*18D);
        smoothedDollyScale+=(targetScale-smoothedDollyScale)*alpha;
        if(Math.abs(targetScale-smoothedDollyScale)<1e-4)smoothedDollyScale=targetScale;
        double lens=push>0?net.minecraft.client.Minecraft.getInstance().options.fovEffectScale().get():0;
        double dollyScale=smoothedDollyScale*(1+push*lens);
        double zoomScale=1+push*.40*lens;
        return dollyScale==1&&zoomScale==1?current:new Values(current.dolly()*dollyScale,current.zoom()*zoomScale,current.reAim(),current.offset());
    }
    private Values proceduralConsume(LocalPlayer player,float partial){
        if(cachedVictim==null||cachedVictim.isRemoved())return null;
        var scene=com.codex.blacklight.registry.ModAttachments.getData(cachedVictim, ModAttachments.CONSUME_VISUAL);
        if(!scene.active()||scene.consumerId()!=player.getId())return null;
        int stage=scene.stage();
        if(stage==ConsumeVisual.WHIP_PULL){
            float p=scene.phaseProgress(player.level().getGameTime(),partial);
            double dolly=p<0.35F?Mth.lerp(ease(p/0.35F),1.0,0.94):Mth.lerp(ease((p-0.35F)/0.65F),0.94,1.08);
            return new Values(dolly,1.03,0,Vec3.ZERO);
        }
        if(stage==ConsumeVisual.MOUNT_HOLD){
            return new Values(1.04,1.02,0,Vec3.ZERO);
        }
        if(scene.consuming()&&(ConsumeSequence.mountedStage(stage)||stage==ConsumeVisual.CONSUME)){
            if(scene.grip()!=0 && stage==ConsumeVisual.CONSUME){
                // The two actors share a low or upright hold. A close-up on the old impact socket
                // would crop out the smaller body and the keeper's free hand.
                facing=scene.facing();
                float u=scene.progress(player.level().getGameTime(),partial);
                double w=ease(u/.105)*(1-ease((u-.53)/.18));
                double center=.5*(player.getBbHeight()*.57+cachedVictim.getY()-player.getY()+cachedVictim.getBbHeight()*.55);
                return new Values(1-.06*w,1,w*.66,new Vec3(0,Math.max(.78,Math.min(1.23,center)),-.35));
            }
            float t=scene.motionProgress(player.level().getGameTime(),partial);
            double w=ease(t/0.18)*(1.0-ease((t-0.76)/0.22));
            double peakDolly=ConsumeSequence.mountedStage(stage)?0.10:0.13;
            return new Values(1.0+peakDolly*w,1.0+0.065*w,0,Vec3.ZERO);
        }
        return null;
    }
    private Values entryValue(double time) {
        if(time<entryAt-.001)return Values.NEUTRAL;
        return entry.blend(Values.NEUTRAL,ease((time-entryAt)/Math.max(.001,entryOut)));
    }
    /** The authored offsets are torso-relative. The game origin is at the feet.
     * Keep the upward toss and downward strike distinct, with a soft limit near
     * either edge of the frame. The chase camera applies actor scale once. */
    static double aimHeight(double y, double bodyHeight) {
        if (bodyHeight <= 0) return y;
        double reach = bodyHeight * (y < 0 ? .34 : .66);
        return bodyHeight * .64 + reach * Math.tanh(y / reach);
    }

    private static Values sample(SourceCameraEvents.Event e,Values from,double time,double bodyHeight) {
        double age=time-e.start();
        Vec3 offset=e.offset();
        if (bodyHeight > 0 && e.reAim())
            offset = new Vec3(offset.x, aimHeight(offset.y, bodyHeight), offset.z);
        var target=new Values(e.dolly(),e.zoom(),e.reAim()?1:0,offset);
        double in=inSeconds(e.inTime());
        if(age<in)return from.blend(target,ease(age/in));
        if(time<e.end()-e.outTime())return target;
        return target.blend(Values.NEUTRAL,ease(net.minecraft.util.Mth.clamp((time-e.end()+e.outTime())/Math.max(.000001,e.outTime()),0,1)));
    }
    /** Source punch-ins ramp in 0.07-0.17 s at constant speed; on a third-person chase rig that is
     * a 1.5-block cut with a hard start and stop. Keep the authored target, ease both ends, and give
     * the push at least {@link #MIN_IN_SECONDS}. */
    static final double MIN_IN_SECONDS=.18;
    static double inSeconds(double authored){return Math.max(MIN_IN_SECONDS,authored);}
    static double ease(double t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
    private static double lastOut(Clock clock) {
        double out=0;
        for(var e:SourceCameraEvents.events(clock.key))if(e.kind().equals("punchinCamera")&&e.start()<=clock.seconds)out=e.outTime();
        return out;
    }
    private double remainingOut(){return Math.max(lastOut(previous),Math.max(0,entryOut-(previous.seconds-entryAt)));}
    float facing(){return facing;}
    Vec3 rotation(){
        double roll=contact.value(contactTime)*contact.direction(contactTime)*13;
        Vec3 angles=shake.rotation().add(0,0,roll);
        return angles.scale(net.minecraft.client.Minecraft.getInstance().options.screenEffectScale().get()*com.codex.blacklight.client.PresentationSettings.shake());
    }
    Vec3 translation(){
        return shake.translation().scale(net.minecraft.client.Minecraft.getInstance().options.screenEffectScale().get()*com.codex.blacklight.client.PresentationSettings.shake());
    }
    void impact(com.codex.blacklight.network.PhysicalFeedbackPayload payload,LocalPlayer player,Vec3 camera) {
        var move=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec();
        boolean authoredShake=move!=null&&SourceCameraEvents.events(move.id).stream().anyMatch(e->e.kind().equals("cameraShakeRequest"));
        // Minecraft contact/landing events bridge to source common/light/medium/heavy presets.
        // Traversal starts have no matching source shake event, so they do not invent a pulse.
        int size=switch(payload.effect()) {
            case LIGHT_LANDING,CLAW_HIT,CLAW_RETURN,BLADE_CUT,BLADE_RETURN,BOSS_ARMOR,BOSS_HIT,MUSCLE_IMPACT,WHIP_SNAP,WHIP_RETURN_SNAP,
                 CHARGE_SURGE,SPINE_SHOT_LEFT,SPINE_SHOT_RIGHT -> 0;
            case HEAVY_LANDING,CLAW_HEAVY,BLADE_HEAVY,GROUND_SPIKE,SPRINT_COLLISION,HAMMER_IMPACT,UPPERCUT_LAUNCH,
                 SHIELD_PARRY,SHIELD_BRACE,SPINE_VOLLEY -> 1;
            case BOSS_WEAK,BOSS_STRIKE -> 1;
            case DEVASTATING_LANDING,BOSS_BREAK,HAMMER_SLAM -> 2;
            default -> -1;
        };
        if(size>=0&&payload.intensity()>0) {
            if(!authoredShake||size>=1||payload.intensity()>=.9F)
                shake.request(authoredShake&&size==0?1:size,Math.max(1,size),player.position(),camera);
            if(payload.combatImpact()) {
                double force=Math.min(1.5,payload.intensity());
                double push=(size==0?.020:size==1?.039:.060)+.019*force;
                contact.hit(contactTime,push,payload.lateralSign(),1,
                        size==0?.024:.035,size==2?.024:.006,size==0?.105:size==1?.155:.215);
            }
        }
    }
    boolean hint(String name) {
        if(previous==null)return false;
        for(var e:SourceCameraEvents.events(previous.key))if(e.kind().equals("cameraHint")&&e.hint().equals(name)&&previous.seconds>=e.start()&&previous.seconds<e.end())return true;
        return false;
    }
    private Clock clock(LocalPlayer player,float partial) {
        var recovery=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CONSUME_RECOVERY);
        if(recovery.active()&&!com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CONSUMING)&&com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL).spec()==null
                &&recovery.phaseProgress(player.level().getGameTime(),partial)<1)return consumeClock(player,recovery,partial);
        if(com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.GRAB_STAGE)!=ConsumeVisual.NONE) {
            long tick=player.level().getGameTime();
            if(victimTick!=tick) {
                victimTick=tick;
                cachedVictim=player.level().getEntitiesOfClass(LivingEntity.class,player.getBoundingBox().inflate(18),
                        e->com.codex.blacklight.registry.ModAttachments.getData(e, ModAttachments.CONSUME_VISUAL).drivesActor(player.getId())).stream().findFirst().orElse(null);
            }
            if(cachedVictim!=null&&!cachedVictim.isRemoved()){
                var scene=com.codex.blacklight.registry.ModAttachments.getData(cachedVictim, ModAttachments.CONSUME_VISUAL);
                if(scene.drivesActor(player.getId()))return consumeClock(player,scene,partial);
            }
        }
        var visual=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.WEAPON_VISUAL);var move=visual.spec();
        if(move==null)return null;
        String key=visual.charging()?LocalWeaponMotion.find(move.id).flatMap(LocalWeaponMotion.Definition::charge).map(LocalWeaponMotion.Charge::animation).orElse(""):move.id;
        if(SourceCameraEvents.events(key).isEmpty())return null;
        if(!PlayerMotionController.isPlaying(player,key))return null;
        double seconds=PlayerMotionController.elapsed(player,partial);
        return new Clock(key,visual.started(),seconds,visual.yaw());
    }
    private Clock consumeClock(LocalPlayer player,ConsumeVisual visual,float partial) {
        if(!visual.consuming()||visual.grip()!=0)return null;
        String key="consume_"+GrappleMotion.sceneKey(player,visual)+"_actor";
        float duration=PlayerMotionController.duration(key);
        if(duration<=0||SourceCameraEvents.events(key).isEmpty())return null;
        double max=Math.max(0,duration-.001F);
        double time=visual.stage()==ConsumeVisual.HUNTER_CONSUME?Math.min(HunterConsume.seconds(visual,player.level().getGameTime(),partial),max)
                :GrappleMotion.sceneProgress(player,visual,partial)*max;
        return new Clock(key,visual.started(),time,visual.facing());
    }
}
