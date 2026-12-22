package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

/** Short local load transitions, separate from engine loops. */
final class VehicleLoadAudio {
    private VehicleLoadAudio(){}
    private static final Map<MilitaryVehicle,Gate> GATES=new WeakHashMap<>();
    private static long tick=Long.MIN_VALUE;
    private static int voices;

    private static SoundEvent local(String cue){
        String name="vehicle."+cue;
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",name));
    }

    private static final SoundEvent AIR=local("brake_air"),TREAD=local("brake_tread"),
            STRUT=local("strut"),GEAR=local("gear_touch");

    static final class Gate {
        private int lastBrake=-30,lastStrut=-30;
        private boolean armed=true,unloaded=true;

        boolean brake(int age,double load){
            if(load<.15)armed=true;
            if(!armed||load<.5)return false;
            armed=false;
            if(age-lastBrake<16)return false;
            lastBrake=age;
            return true;
        }

        boolean strut(int age,double heave,double drop){
            if(heave>-.019)unloaded=true;
            if(drop<=.34&&(!unloaded||heave>-.051))return false;
            unloaded=false;
            if(age-lastStrut<8)return false;
            lastStrut=age;
            return true;
        }
    }

    private static void play(ClientLevel level,Entity e,SoundEvent sound,float gain,float pitch){
        float volume=PresentationSettings.audio()*gain;
        if(e.isSilent()||volume<=.001f)return;
        long now=level.getGameTime();
        if(now!=tick){tick=now;voices=0;}
        if(voices>=4)return;
        voices++;
        level.playLocalSound(e.getX(),e.getY()+.3,e.getZ(),sound,SoundSource.HOSTILE,volume,pitch,false);
    }

    static void ground(ClientLevel level,MilitaryVehicle v,double brake,double drop){
        if(v.isSilent())return;
        var pose=VehicleDrivingAnimation.current(v);
        Gate gate=GATES.get(v);
        if(gate==null){
            if(brake<.5&&drop<=.34&&pose.heaveBlocks()>-.051)return;
            GATES.put(v,gate=new Gate());
        }
        boolean truck="truck".equals(v.chassisId());
        boolean heavy="tank".equals(v.chassisId());
        if(gate.brake(v.tickCount,brake)){
            play(level,v,truck?AIR:TREAD,(float)(.2+.18*brake),heavy?.86f:1.03f);
        }
        if(gate.strut(v.tickCount,pose.heaveBlocks(),drop)){
            play(level,v,STRUT,(float)(.17+.18*drop+Math.min(.1,Math.abs(pose.heaveBlocks()))),
                    heavy?.75f:truck?1.05f:.92f);
        }
    }
    static void air(ClientLevel level,BlackwatchHelicopter craft){
        float impact=craft.mechanics().touchdown();
        if(impact>.105f&&craft.health()>0)
            play(level,craft,GEAR,.19f+.53f*impact,1.04f-.27f*impact);
    }
}
