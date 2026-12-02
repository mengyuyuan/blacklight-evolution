package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.entity.MilitaryUav;
import com.codex.blacklight.military.vehicle.VehicleSounds;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** P1 state roles: idle loop; seeing loop + entry servo; alert entry + idle loop.
 * Recognition timing is still the synchronized Minecraft detector state. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class UavAudio {
    private static final Map<MilitaryUav,Voice> VOICES=new IdentityHashMap<>();
    private static final Map<MilitaryAttackUav,AttackLoop> ATTACK_VOICES=new IdentityHashMap<>();
    private static Object world;
    private static void clear(){
        VOICES.values().forEach(Voice::finish);VOICES.clear();
        ATTACK_VOICES.values().forEach(AttackLoop::finish);ATTACK_VOICES.clear();
        world=null;
    }
    @SubscribeEvent public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event){if(event.getLevel()==world)clear();}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();if(world!=mc.level){clear();world=mc.level;}
        for(var it=VOICES.entrySet().iterator();it.hasNext();){var e=it.next();var drone=e.getKey();if(mc.player==null||!drone.isAlive()||drone.isRemoved()||drone.isSilent()||drone.distanceToSqr(mc.player)>44*44){e.getValue().finish();it.remove();}}
        for(var it=ATTACK_VOICES.entrySet().iterator();it.hasNext();){var e=it.next();var ucav=e.getKey();if(mc.player==null||!ucav.isAlive()||ucav.isRemoved()||ucav.isSilent()||ucav.distanceToSqr(mc.player)>64*64){e.getValue().finish();it.remove();}}
        if(mc.level==null||mc.player==null||mc.isPaused())return;
        boolean audible=mc.options.getSoundSourceVolume(SoundSource.MASTER)>0.001F&&mc.options.getSoundSourceVolume(SoundSource.HOSTILE)>0.001F;
        for(var actor:mc.level.entitiesForRendering()){
            if(actor instanceof MilitaryUav drone&&drone.isAlive()&&!drone.isRemoved()&&!drone.isSilent()&&drone.distanceToSqr(mc.player)<40*40&&!VOICES.containsKey(drone)&&VOICES.size()<4)VOICES.put(drone,new Voice(drone));
            else if(actor instanceof MilitaryAttackUav ucav&&ucav.isAlive()&&!ucav.isRemoved()&&!ucav.isSilent()&&ucav.distanceToSqr(mc.player)<56*56&&!ATTACK_VOICES.containsKey(ucav)&&ATTACK_VOICES.size()<4&&audible){
                var loop=new AttackLoop(ucav);ATTACK_VOICES.put(ucav,loop);mc.getSoundManager().play(loop);
            }
        }
        VOICES.values().forEach(Voice::advance);
        if(!audible){
            if(!ATTACK_VOICES.isEmpty()){ATTACK_VOICES.values().forEach(AttackLoop::finish);ATTACK_VOICES.clear();}
        }else{
            long now=mc.level.getGameTime();
            for(var it=ATTACK_VOICES.entrySet().iterator();it.hasNext();){
                var entry=it.next();var loop=entry.getValue();
                if(loop.isStopped()||(now-loop.started>40&&!mc.getSoundManager().isActive(loop))){loop.finish();it.remove();}
            }
        }
    }
    private static final class Voice {
        final MilitaryUav drone;final ArrayDeque<Cue> entries=new ArrayDeque<>();Cue loop;int state=-1;long loopStarted;
        Voice(MilitaryUav drone){this.drone=drone;}
        void advance(){
            var mc=Minecraft.getInstance();long now=drone.level().getGameTime();int next=drone.warningLamp();
            for(var it=entries.iterator();it.hasNext();){var cue=it.next();if(cue.isStopped()||now>=cue.until||now<cue.started){cue.finish();it.remove();}else cue.position();}
            String wanted=next==1?"uav_seeing":"uav_rotor";
            boolean audible=mc.options.getSoundSourceVolume(SoundSource.MASTER)>0.001F&&mc.options.getSoundSourceVolume(SoundSource.HOSTILE)>0.001F;
            if(!audible){
                if(loop!=null){loop.finish();loop=null;}
                state=next;
                return;
            }
            if(loop==null||!loop.name.equals(wanted)||now-loopStarted>40&&!mc.getSoundManager().isActive(loop)){
                if(loop!=null)loop.finish();loop=new Cue(drone,wanted,true,0);loopStarted=now;mc.getSoundManager().play(loop);
            }
            loop.position();
            if(next!=state){
                // Non-polled original entry clips may finish after a branch change.
                // Stop them with the machine and bound rapid-reacquisition overlap.
                if(next==1)entry("uav_scan",11);else if(next==2)entry("uav_alert",50);
                state=next;
            }
        }
        void entry(String name,int ticks){while(entries.size()>=2)entries.removeFirst().finish();var cue=new Cue(drone,name,false,ticks);entries.addLast(cue);Minecraft.getInstance().getSoundManager().play(cue);}
        void finish(){if(loop!=null)loop.finish();entries.forEach(Cue::finish);entries.clear();}
    }
    private static final class Cue extends AbstractTickableSoundInstance {
        final MilitaryUav drone;final String name;final long started,until;
        Cue(MilitaryUav drone,String name,boolean repeat,int ticks){
            super(VehicleSounds.event(name),SoundSource.HOSTILE,SoundInstance.createUnseededRandom());this.drone=drone;this.name=name;
            started=drone.level().getGameTime();until=repeat?Long.MAX_VALUE:started+ticks;looping=repeat;delay=0;volume=repeat?.45F:.65F;pitch=1;position();
        }
        void position(){x=drone.getX();y=drone.getY()+.6;z=drone.getZ();}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !drone.isSilent();}
        @Override public void tick(){position();if(!drone.isAlive()||drone.isRemoved()||drone.isSilent()||drone.level()!=Minecraft.getInstance().level||drone.level().getGameTime()>=until)finish();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
    }
    private static final class AttackLoop extends AbstractTickableSoundInstance {
        final MilitaryAttackUav ucav;final long started;
        AttackLoop(MilitaryAttackUav ucav){
            super(VehicleSounds.event("uav_rotor"),SoundSource.HOSTILE,SoundInstance.createUnseededRandom());
            this.ucav=ucav;this.started=ucav.level().getGameTime();looping=true;delay=0;volume=0.62F;pitch=0.84F;position();
        }
        void position(){x=ucav.getX();y=ucav.getY()+0.8;z=ucav.getZ();}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !ucav.isSilent();}
        @Override public void tick(){
            position();
            if(!ucav.isAlive()||ucav.isRemoved()||ucav.isSilent()||ucav.level()!=Minecraft.getInstance().level)finish();
        }
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
    }
    private UavAudio(){}
}
