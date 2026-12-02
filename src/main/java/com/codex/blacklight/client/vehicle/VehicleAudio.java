package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Entity-positioned loops. One pair per nearby vehicle, never one new sound per tick. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleAudio {
    private static final Map<MilitaryVehicle,Pair> LOOPS=new IdentityHashMap<>();
    private static final Map<CivilianVehicle,CivPair> CIV_LOOPS=new IdentityHashMap<>();
    private static Object scene;
    private record Pair(Loop engine,Loop rolling,long started) {
        void stop(){engine.finish();rolling.finish();}
    }
    private record CivPair(CivLoop engine,CivLoop rolling,long started) {
        void stop(){engine.finish();rolling.finish();}
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(scene!=mc.level){
            LOOPS.values().forEach(Pair::stop);LOOPS.clear();
            CIV_LOOPS.values().forEach(CivPair::stop);CIV_LOOPS.clear();
            scene=mc.level;
        }
        if(mc.level==null||mc.player==null||mc.isPaused())return;
        var candidates=new ArrayList<MilitaryVehicle>();
        var civCandidates=new ArrayList<CivilianVehicle>();
        for(var e:mc.level.entitiesForRendering()){
            if(e instanceof MilitaryVehicle v&&!v.isRemoved()&&!v.isSilent()&&v.engineRunning()&&v.distanceToSqr(mc.player)<64*64)candidates.add(v);
            else if(e instanceof CivilianVehicle cv&&!cv.isRemoved()&&!cv.isSilent()&&cv.engineRunning()&&cv.distanceToSqr(mc.player)<42*42)civCandidates.add(cv);
        }
        candidates.sort(Comparator.comparingDouble(v->v.distanceToSqr(mc.player)));
        var wanted=Collections.newSetFromMap(new IdentityHashMap<MilitaryVehicle,Boolean>());
        wanted.addAll(candidates.subList(0,Math.min(8,candidates.size())));
        var manager=mc.getSoundManager();long now=mc.level.getGameTime();
        for(var it=LOOPS.entrySet().iterator();it.hasNext();){var entry=it.next();var pair=entry.getValue();
            if(!wanted.contains(entry.getKey())){pair.engine.released=true;pair.rolling.released=true;}
            if(pair.engine.isStopped()&&pair.rolling.isStopped()||now-pair.started>40&&(!manager.isActive(pair.engine)||!manager.isActive(pair.rolling))){pair.stop();it.remove();}
        }
        for(var v:wanted)if(!LOOPS.containsKey(v)){
            var pair=new Pair(new Loop(v,false),new Loop(v,true),now);LOOPS.put(v,pair);manager.play(pair.engine);manager.play(pair.rolling);
        }

        // Civilian & Emergency Vehicle continuous entity-positioned engine + tire loops (player vehicle priority #1)
        civCandidates.sort(Comparator.<CivilianVehicle>comparingInt(c->mc.player.getVehicle()==c?0:1)
                .thenComparingDouble(c->c.distanceToSqr(mc.player)));
        var civWanted=Collections.newSetFromMap(new IdentityHashMap<CivilianVehicle,Boolean>());
        civWanted.addAll(civCandidates.subList(0,Math.min(6,civCandidates.size())));
        for(var it=CIV_LOOPS.entrySet().iterator();it.hasNext();){var entry=it.next();var pair=entry.getValue();
            if(!civWanted.contains(entry.getKey())){pair.engine.released=true;pair.rolling.released=true;}
            if(pair.engine.isStopped()&&pair.rolling.isStopped()||now-pair.started>40&&(!manager.isActive(pair.engine)||!manager.isActive(pair.rolling))){pair.stop();it.remove();}
        }
        for(var cv:civWanted)if(!CIV_LOOPS.containsKey(cv)){
            var pair=new CivPair(new CivLoop(cv,false),new CivLoop(cv,true),now);CIV_LOOPS.put(cv,pair);manager.play(pair.engine);manager.play(pair.rolling);
        }
    }
    private static final class Loop extends AbstractTickableSoundInstance {
        final MilitaryVehicle vehicle;final boolean rolling;boolean released;
        Loop(MilitaryVehicle v,boolean rolling){
            super(VehicleSounds.event(rolling?v.chassisId().equals("truck")?"wheels":"tracks":v.chassisId()+"_engine"),SoundSource.HOSTILE,SoundInstance.createUnseededRandom());
            vehicle=v;this.rolling=rolling;looping=true;delay=0;volume=0;position();
        }
        void position(){x=vehicle.getX();y=vehicle.getY()+vehicle.definition().height()*.4;z=vehicle.getZ();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !vehicle.isSilent();}
        @Override public void tick(){
            var mc=Minecraft.getInstance();
            if(vehicle.isRemoved()||vehicle.health()<=0||vehicle.level()!=mc.level||vehicle.isSilent()){finish();return;}
            position();boolean running=!released&&vehicle.engineRunning();
            var mix=VehicleAudioState.mix(running,vehicle.driveLoad(),vehicle.chassisId());
            volume=VehicleAudioState.approach(volume,rolling?mix.rolling():mix.engine());
            pitch=VehicleAudioState.approach(pitch,rolling?mix.rollingPitch():mix.enginePitch());
            if(!running&&volume<=.003F)finish();
        }
    }
    private static final class CivLoop extends AbstractTickableSoundInstance {
        final CivilianVehicle car;final boolean rolling;boolean released;
        CivLoop(CivilianVehicle car,boolean rolling){
            super(VehicleSounds.event(rolling?"wheels":"truck_engine"),SoundSource.NEUTRAL,SoundInstance.createUnseededRandom());
            this.car=car;this.rolling=rolling;looping=true;delay=0;volume=0;position();
        }
        void position(){x=car.getX();y=car.getY()+car.variant().bodyHeight*.45;z=car.getZ();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !car.isSilent();}
        @Override public void tick(){
            var mc=Minecraft.getInstance();
            if(car.isRemoved()||car.isWrecked()||car.level()!=mc.level||car.isSilent()){finish();return;}
            position();boolean running=!released&&car.engineRunning();
            boolean playerDriven=mc.player!=null&&mc.player.getVehicle()==car;
            float load=car.driveLoad();
            float basePitch=switch(car.variant()){
                case POLICE -> 1.18F;
                case SEDAN, TAXI -> 1.26F;
                case AMBULANCE -> 1.02F;
                case FIRE_TRUCK, EVAC_BUS -> 0.78F;
            };
            float gain=playerDriven?1.0F:0.48F;
            float targetVol=running?(rolling?(load>0.03F?0.36F*load*gain:0F):((0.11F+load*0.24F)*gain)):0F;
            float targetPitch=rolling?(0.72F+load*0.88F+(car.isDrifting()?0.32F:0F)):(basePitch+load*0.56F);
            volume=VehicleAudioState.approach(volume,targetVol);
            pitch=VehicleAudioState.approach(pitch,targetPitch);
            if(!running&&volume<=.003F)finish();
        }
    }
    private VehicleAudio(){}
}
