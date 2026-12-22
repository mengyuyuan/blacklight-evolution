package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.network.VehicleDestructionPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

/** One bounded receipt at the accepted destruction event; repeated damage cannot replay it. */
public final class VehicleDestructionEffects {
    public static void emit(Entity actor,VehicleDestruction.Chassis chassis,boolean blackwatch,float turret,float pitch,boolean nativeExplosion){
        emit(actor,chassis,blackwatch,turret,pitch,nativeExplosion,actor.getDeltaMovement());
    }
    public static void emit(Entity actor,VehicleDestruction.Chassis chassis,boolean blackwatch,float turret,float pitch,
                            boolean nativeExplosion,net.minecraft.world.phys.Vec3 incomingMotion){
        if(!(actor.level() instanceof ServerLevel level))return;
        var local=incomingMotion.yRot((float)Math.toRadians(chassis==VehicleDestruction.Chassis.UAV?
                actor.getYRot()-180:-actor.getYRot()));
        long seed=level.random.nextLong();
        VehicleWreckImpulse motion;
        if(actor instanceof com.codex.blacklight.entity.MilitaryVehicle v){
            double swept=v.recentTravel();
            if(Math.abs(swept)>.0001)local=new net.minecraft.world.phys.Vec3(local.x,local.y,swept);
            motion=VehicleWreckImpulse.ground(local,v.impactLever(),v.impactPush(),v.impactStrength(),seed);
        }else if(actor instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
            motion=new VehicleWreckImpulse(local,-craft.bank()/32.0,local.z,craft.bank(),craft.rotor(),
                    VehicleWreckImpulse.helicopterVariation(seed,craft.pilot().owned()?craft.combat().rockets():8));
        }else motion=new VehicleWreckImpulse(local,local.x,local.z,0,.45,(int)seed);
        var at=actor.position();boolean submerged=!level.getFluidState(actor.blockPosition().above()).isEmpty();
        var packet=new VehicleDestructionPayload(actor.getId(),chassis.ordinal(),blackwatch,at.x,at.y,at.z,actor.getYRot(),turret,pitch,submerged,level.getGameTime(),motion.encode());
        if(!packet.valid())return;PacketDistributor.sendToPlayersNear(level,null,at.x,at.y,at.z,128,packet);
        // The hit and the delayed breakup have separate sounds. Replaying
        // the hit here stacks two or three identical samples on a fatal round.
        // Preserve the crash callback for listeners, including native blasts.
        level.playSound(null,at.x,at.y+1,at.z,net.minecraft.sounds.SoundEvents.ANVIL_BREAK,net.minecraft.sounds.SoundSource.HOSTILE,nativeExplosion?.24F:.42F,chassis==VehicleDestruction.Chassis.HELICOPTER?.65F:.85F);
    }
    private VehicleDestructionEffects(){}
}
