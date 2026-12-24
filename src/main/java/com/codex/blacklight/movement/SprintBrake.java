package com.codex.blacklight.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Identical prediction on both sides. Braking can only take energy out of a recent grounded sprint. */
public final class SprintBrake {
    private int remaining;
    private int last=Integer.MIN_VALUE;
    void reset() { remaining=0; last=Integer.MIN_VALUE; }
    Vec3 step(int now,Vec3 current,Vec3 drive,boolean free) {
        if(!free || !Double.isFinite(current.lengthSqr()) || !Double.isFinite(drive.lengthSqr())) {
            reset();return current;
        }
        if(now==last)return current;
        if((long)now-last!=1)remaining=0;
        if(remaining==0 && drive.horizontalDistanceSqr()>=.42 && drive.dot(current)>.065)remaining=3;
        last=now;
        if(remaining==0)return current;
        double cap=switch(remaining--){case 3 -> .41; case 2 -> .17; default -> .055;};
        double speed=current.horizontalDistance();
        if(speed<.02){remaining=0;return current;}
        double scale=Math.min(.78,cap/speed);
        return new Vec3(current.x*scale,current.y,current.z*scale);
    }
    static boolean supported(Player p) {
        return p.onGround() && p.isAlive() && !p.isSpectator() && !p.isPassenger() && !p.isSwimming()
                && !p.isInWaterOrBubble() && !p.isInLava() && !p.getAbilities().flying
                && !p.isFallFlying() && !p.horizontalCollision && p.hurtTime<=0 && !p.isShiftKeyDown()
                && Math.abs(p.getDeltaMovement().y)<.15;
    }
    public static void release(Player player,MovementState state,boolean free) {
        var brake=state.brake();
        Vec3 old=player.getDeltaMovement();
        if(brake.remaining==0 && state.sprintDrive(player.tickCount)==Vec3.ZERO)return;
        Vec3 next=brake.step(player.tickCount,old,state.sprintDrive(player.tickCount),free && supported(player));
        if(next==old)return;
        player.setDeltaMovement(next);
        if(player.level() instanceof ServerLevel level) {
            player.hurtMarked=true;
            if(brake.remaining==2){
                var feet=BlockPos.containing(player.getX(),player.getBoundingBox().minY-.08,player.getZ());
                var floor=level.getBlockState(feet);
                if(floor.isAir() || !floor.getFluidState().isEmpty())return;
                var material=floor.getSoundType(level,feet,player);
                level.playSound(null,feet,com.codex.blacklight.registry.ModWeaponSounds.event("move.brake"),SoundSource.PLAYERS,.54F,1F);
                level.playSound(null,feet,material.getStepSound(), SoundSource.PLAYERS,.23F*material.getVolume(),.79F*material.getPitch());
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,floor),
                        player.getX(),player.getY()+.035,player.getZ(),7,.19,.024,.19,.047);
            }
        }
    }
}
