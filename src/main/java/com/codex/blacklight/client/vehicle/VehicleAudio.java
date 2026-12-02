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
    private static final class CivPair {
        final CivilianVehicle car;
        final CivLoop engine;
        final CivLoop rolling;
        CivSkidLoop skid;
        CivSirenLoop siren;
        long started;
        long skidStarted;
        long sirenStarted;
        CivPair(CivilianVehicle car, CivLoop engine, CivLoop rolling, long started) {
            this.car = car; this.engine = engine; this.rolling = rolling; this.started = started;
        }
        void stop() {
            engine.finish(); rolling.finish();
            if (skid != null) { skid.finish(); skid = null; }
            if (siren != null) { siren.finish(); siren = null; }
        }
        boolean coreStopped() { return engine.isStopped() && rolling.isStopped(); }
        boolean coreInactive(net.minecraft.client.sounds.SoundManager m) {
            return !m.isActive(engine) || !m.isActive(rolling);
        }
        void release() {
            engine.released = true; rolling.released = true;
            if (skid != null) skid.released = true;
            if (siren != null) siren.released = true;
        }
        void reclaim() {
            engine.released = false; rolling.released = false;
            if (skid != null) skid.released = false;
            if (siren != null) siren.released = false;
        }
        void tickOptional(net.minecraft.client.sounds.SoundManager manager, boolean audible, long now) {
            boolean wantSkid = !engine.released && car.engineRunning() && car.onGround()
                    && (car.isDrifting() || (car.isBraking() && Math.abs(car.forwardSpeed()) >= 0.24F));
            if (skid != null) {
                if (skid.isStopped() || (audible && wantSkid && now - skidStarted > 40 && !manager.isActive(skid))) {
                    skid.finish(); skid = null;
                }
            }
            if (wantSkid && skid == null && audible) {
                skid = new CivSkidLoop(car);
                skidStarted = now;
                manager.play(skid);
            }
            boolean wantSiren = !engine.released && car.variant().emergency && car.sirenOn();
            if (siren != null) {
                if (siren.isStopped() || (audible && wantSiren && now - sirenStarted > 40 && !manager.isActive(siren))) {
                    siren.finish(); siren = null;
                }
            }
            if (wantSiren && siren == null && audible) {
                siren = new CivSirenLoop(car);
                sirenStarted = now;
                manager.play(siren);
            }
        }
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(scene!=mc.level){
            LOOPS.values().forEach(Pair::stop);LOOPS.clear();
            CIV_LOOPS.values().forEach(CivPair::stop);CIV_LOOPS.clear();
            scene=mc.level;
        }
        if(mc.level==null||mc.player==null||mc.isPaused())return;
        boolean masterOn=mc.options.getSoundSourceVolume(SoundSource.MASTER)>0.001F;
        boolean milAudible=masterOn&&mc.options.getSoundSourceVolume(SoundSource.HOSTILE)>0.001F;
        boolean civAudible=masterOn&&mc.options.getSoundSourceVolume(SoundSource.NEUTRAL)>0.001F;
        var candidates=new ArrayList<MilitaryVehicle>();
        var civCandidates=new ArrayList<CivilianVehicle>();
        for(var e:mc.level.entitiesForRendering()){
            if(e instanceof MilitaryVehicle v&&!v.isRemoved()&&!v.isSilent()&&v.engineRunning()&&v.distanceToSqr(mc.player)<64*64)candidates.add(v);
            else if(e instanceof CivilianVehicle cv&&!cv.isRemoved()&&!cv.isWrecked()&&!cv.isSilent()&&(cv.engineRunning()||(cv.variant().emergency&&cv.sirenOn()))&&cv.distanceToSqr(mc.player)<56*56)civCandidates.add(cv);
        }
        candidates.sort(Comparator.comparingDouble(v->v.distanceToSqr(mc.player)));
        var wanted=Collections.newSetFromMap(new IdentityHashMap<MilitaryVehicle,Boolean>());
        wanted.addAll(candidates.subList(0,Math.min(8,candidates.size())));
        var manager=mc.getSoundManager();long now=mc.level.getGameTime();
        if(!milAudible){
            if(!LOOPS.isEmpty()){LOOPS.values().forEach(Pair::stop);LOOPS.clear();}
        }else{
            for(var it=LOOPS.entrySet().iterator();it.hasNext();){var entry=it.next();var pair=entry.getValue();
                if(wanted.contains(entry.getKey())){pair.engine.released=false;pair.rolling.released=false;}
                else{pair.engine.released=true;pair.rolling.released=true;}
                if(pair.engine.isStopped()&&pair.rolling.isStopped()||(now-pair.started>40&&(!manager.isActive(pair.engine)||!manager.isActive(pair.rolling)))){pair.stop();it.remove();}
            }
            for(var v:wanted)if(!LOOPS.containsKey(v)){
                var pair=new Pair(new Loop(v,false),new Loop(v,true),now);LOOPS.put(v,pair);manager.play(pair.engine);manager.play(pair.rolling);
            }
        }

        // Civilian & Emergency Vehicle continuous entity-positioned engine + tire loops (lazy on-demand skid & siren voices!)
        civCandidates.sort(Comparator.<CivilianVehicle>comparingInt(c->mc.player.getVehicle()==c?0:1)
                .thenComparingDouble(c->c.distanceToSqr(mc.player)));
        var civWanted=Collections.newSetFromMap(new IdentityHashMap<CivilianVehicle,Boolean>());
        civWanted.addAll(civCandidates.subList(0,Math.min(6,civCandidates.size())));
        if(!civAudible){
            if(!CIV_LOOPS.isEmpty()){CIV_LOOPS.values().forEach(CivPair::stop);CIV_LOOPS.clear();}
        }else{
            for(var it=CIV_LOOPS.entrySet().iterator();it.hasNext();){var entry=it.next();var pair=entry.getValue();
                if(civWanted.contains(entry.getKey())){pair.reclaim();pair.tickOptional(manager,true,now);}
                else{pair.release();}
                if(pair.coreStopped()||(now-pair.started>40&&pair.coreInactive(manager))){pair.stop();it.remove();}
            }
            for(var cv:civWanted)if(!CIV_LOOPS.containsKey(cv)){
                var pair=new CivPair(cv,new CivLoop(cv,false),new CivLoop(cv,true),now);
                CIV_LOOPS.put(cv,pair);
                manager.play(pair.engine);manager.play(pair.rolling);
                pair.tickOptional(manager,true,now);
            }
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
            super(VehicleSounds.event(rolling?"wheels":engineCue(car.variant())),SoundSource.NEUTRAL,SoundInstance.createUnseededRandom());
            this.car=car;this.rolling=rolling;looping=true;delay=0;volume=0;position();
        }
        private static String engineCue(CivilianVehicle.Variant v){
            return switch(v){
                case POLICE -> "civ_engine_police";
                case FIRE_TRUCK, EVAC_BUS -> "civ_engine_heavy";
                default -> "civ_engine_sedan";
            };
        }
        void position(){x=car.getX();y=car.getY()+car.variant().bodyHeight*.45;z=car.getZ();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !car.isSilent();}
        @Override public void tick(){
            var mc=Minecraft.getInstance();
            if(car.isRemoved()||car.isWrecked()||car.level()!=mc.level||car.isSilent()){finish();return;}
            position();boolean running=!released&&car.engineRunning();
            boolean keepAlive=!released&&(car.engineRunning()||(car.variant().emergency&&car.sirenOn()));
            boolean playerDriven=mc.player!=null&&mc.player.getVehicle()==car;
            float load=car.driveLoad();
            float basePitch=switch(car.variant()){
                case POLICE -> 1.02F;
                case SEDAN, TAXI -> 1.04F;
                case AMBULANCE -> 0.94F;
                case FIRE_TRUCK, EVAC_BUS -> 0.92F;
            };
            float gain=playerDriven?1.0F:0.46F;
            float targetVol=running?(rolling?(load>0.03F?0.32F*load*gain:0F):((0.12F+load*0.28F)*gain)):0F;
            float targetPitch=rolling?(0.74F+load*0.86F):(basePitch+load*0.62F);
            volume=VehicleAudioState.approach(volume,targetVol);
            pitch=VehicleAudioState.approach(pitch,targetPitch);
            if(!keepAlive&&volume<=.003F)finish();
        }
    }
    private static final class CivSkidLoop extends AbstractTickableSoundInstance {
        final CivilianVehicle car;boolean released;
        CivSkidLoop(CivilianVehicle car){
            super(VehicleSounds.event("civ_tire_skid"),SoundSource.NEUTRAL,SoundInstance.createUnseededRandom());
            this.car=car;looping=true;delay=0;volume=0;position();
        }
        void position(){x=car.getX();y=car.getY()+0.25;z=car.getZ();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !car.isSilent();}
        @Override public void tick(){
            var mc=Minecraft.getInstance();
            if(car.isRemoved()||car.isWrecked()||car.level()!=mc.level||car.isSilent()){finish();return;}
            position();boolean active=!released&&car.engineRunning()&&car.onGround()
                    &&(car.isDrifting()||(car.isBraking()&&Math.abs(car.forwardSpeed())>=0.24F));
            boolean playerDriven=mc.player!=null&&mc.player.getVehicle()==car;
            float targetVol=active?(car.isDrifting()?0.42F:0.24F)*(playerDriven?1.0F:0.5F):0.0F;
            volume=VehicleAudioState.approach(volume,targetVol);
            pitch=VehicleAudioState.approach(pitch,car.isDrifting()?1.06F:0.94F);
            if(!active&&volume<=.003F)finish();
        }
    }
    private static final class CivSirenLoop extends AbstractTickableSoundInstance {
        final CivilianVehicle car;boolean released;
        CivSirenLoop(CivilianVehicle car){
            super(VehicleSounds.event(sirenCue(car.variant())),SoundSource.NEUTRAL,SoundInstance.createUnseededRandom());
            this.car=car;looping=true;delay=0;volume=0;position();
        }
        private static String sirenCue(CivilianVehicle.Variant v){
            return switch(v){
                case AMBULANCE -> "civ_siren_hilo";
                case FIRE_TRUCK -> "civ_siren_wail";
                default -> "civ_siren_yelp";
            };
        }
        void position(){x=car.getX();y=car.getY()+car.variant().bodyHeight;z=car.getZ();}
        void finish(){stop();Minecraft.getInstance().getSoundManager().stop(this);}
        @Override public boolean canStartSilent(){return true;}
        @Override public boolean canPlaySound(){return !car.isSilent();}
        @Override public void tick(){
            var mc=Minecraft.getInstance();
            if(car.isRemoved()||car.isWrecked()||car.level()!=mc.level||car.isSilent()){finish();return;}
            position();boolean active=!released&&car.variant().emergency&&car.sirenOn();
            float targetVol=active?0.58F:0.0F;
            volume=VehicleAudioState.approach(volume,targetVol);
            pitch=VehicleAudioState.approach(pitch,car.hazardState()>=CivilianVehicle.HAZARD_PANIC?1.08F:0.98F);
            if(!active&&volume<=.003F)finish();
        }
    }
    private VehicleAudio(){}
}
