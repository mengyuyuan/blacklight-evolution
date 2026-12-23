package com.codex.blacklight.firearms;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GunplaySounds {
    private static final DeferredRegister<SoundEvent> SOUNDS=DeferredRegister.create(Registries.SOUND_EVENT,"blacklight");
    private static final Map<String,Supplier<SoundEvent>> EVENTS=new HashMap<>();
    static{for(String cue:List.of("rifle","heavy","launcher","cannon","reload_out","reload_insert","reload_bolt","impact",
            "carbine","support","breach","launch","seek","pressurize","ampoule","rapid","hellfire","chin",
            "fragment","thrust_hit","guided_hit","heat_wave","steam","aerosol","jet_hit","airburst")){
        String id="firearm."+cue;EVENTS.put(cue,SOUNDS.register(id,()->SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("blacklight",id))));}}
    public static void register(IEventBus bus){SOUNDS.register(bus);}
    private static SoundSource source(LivingEntity actor){return actor instanceof Player?SoundSource.PLAYERS:SoundSource.HOSTILE;}
    public static void fire(ServerLevel level,LivingEntity actor,Vec3 at,int weapon){
        String cue=switch(weapon){
            case 0 -> "rifle";
            case 1 -> "carbine";
            case 2 -> "support";
            case 3 -> "breach";
            case 4 -> "launch";
            case 5 -> "seek";
            case 6 -> "pressurize";
            case 7 -> "ampoule";
            case 13 -> "hellfire";
            case 14 -> "rapid";
            case 15 -> "chin";
            default -> "";
        };
        float gain=weapon>=8?com.codex.blacklight.military.vehicle.VehicleSounds.shotVolume(weapon):
                weapon==6?2.35F:weapon==2||weapon==4||weapon==5?2.05F:1.5F;
        SoundEvent sound;
        if(!cue.isEmpty())sound=EVENTS.get(cue).get();
        else{
            String mount=com.codex.blacklight.military.vehicle.VehicleSounds.shotCue(weapon);
            if(mount.isEmpty())return;
            sound=com.codex.blacklight.military.vehicle.VehicleSounds.event(mount);
        }
        level.playSound(null,at.x,at.y,at.z,sound,source(actor),gain,.962F+level.random.nextFloat()*.076F);
    }
    public static void detonate(ServerLevel level,Vec3 at,int weapon,float size,boolean steam){
        String cue=switch(weapon){
            case 3 -> "fragment";
            case 4,9 -> "thrust_hit";
            case 5 -> "guided_hit";
            case 6 -> steam?"steam":"heat_wave";
            case 7 -> "aerosol";
            case 13 -> "airburst";
            case 14 -> "jet_hit";
            default -> "impact";
        };
        float gain=weapon==6&&!steam?3.6F:weapon==7?1.55F:weapon==14?1.68F:Math.min(3,.95F+size*.38F);
        level.playSound(null,at.x,at.y,at.z,EVENTS.get(cue).get(),SoundSource.HOSTILE,gain,.96F+level.random.nextFloat()*.08F);
    }
    public static void reload(LivingEntity actor,int stage){if(actor.level() instanceof ServerLevel level){
        String cue=stage==0?"reload_out":stage==1?"reload_insert":"reload_bolt";
        level.playSound(null,actor.getX(),actor.getY()+1,actor.getZ(),EVENTS.get(cue).get(),source(actor),.65F,1F);}}
    public static void impact(ServerLevel level,Vec3 at,float radius){level.playSound(null,at.x,at.y,at.z,EVENTS.get("impact").get(),SoundSource.HOSTILE,Math.min(3,.9F+radius*.35F),.92F+level.random.nextFloat()*.12F);}
    private GunplaySounds(){}
}
