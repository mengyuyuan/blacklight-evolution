package com.codex.blacklight.combat;

import com.codex.blacklight.network.CombatImpactPayload;
import net.minecraft.core.particles.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.forge.PacketDistributor;
import org.joml.Vector3f;

/** Contact-only cutting feedback. Trail movement is sampled separately from the posed blade. */
public final class BladeEffects {
    private static final DustParticleOptions RED=new DustParticleOptions(new Vector3f(.55F,.012F,.025F),.8F);
    private static final DustParticleOptions DARK=new DustParticleOptions(new Vector3f(.07F,.015F,.02F),.7F);
    private BladeEffects(){}
    public static boolean heavy(WeaponMove move){return WeaponImpact.finisher(move)||move==WeaponMove.BLADE_DIVE||move==WeaponMove.BLADE_RUSH;}
    public static boolean ground(ServerPlayer player){return ground(player,1F);}
    public static boolean ground(ServerPlayer player,float heightScale){
        var center=player.position().add(Vec3.directionFromRotation(0,player.getYRot()).scale(.7));
        var surface=player.level().clip(new net.minecraft.world.level.ClipContext(center.add(0,.8,0),center.add(0,-1.2,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        if(surface.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK||surface.getDirection()!=net.minecraft.core.Direction.UP)return false;
        float scale=net.minecraft.util.Mth.clamp(heightScale,1F,1.85F);
        var at=surface.getLocation();var block=player.level().getBlockState(surface.getBlockPos());
        player.serverLevel().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,block),at.x,at.y+.06,at.z,Math.round(16*scale),.4*scale,.08,.4*scale,.16*scale);
        player.serverLevel().sendParticles(com.codex.blacklight.registry.ModParticles.CONTACT_DUST.get(),at.x,at.y+.08,at.z,Math.round(4*scale),.4*scale,.06,.4*scale,.035*scale);
        if(scale>=1.2F){
            for(int i=0;i<8;i++){
                double a=i*Math.PI/4,dx=Math.cos(a),dz=Math.sin(a);
                player.serverLevel().sendParticles(com.codex.blacklight.registry.ModParticles.HAMMER_WAVE_DUST.get(),at.x+dx*.55,at.y+.12,at.z+dz*.55,0,dx*.14*scale,0,dz*.14*scale,1);
            }
            player.serverLevel().sendParticles(com.codex.blacklight.registry.ModParticles.HAMMER_BURST_DUST.get(),at.x,at.y+.1,at.z,4,.4,.06,.4,.09);
        }
        var forward=Vec3.directionFromRotation(0,player.getYRot());
        for(int i=-2;i<=2;i++){
            var point=at.add(forward.scale(i*.25));
            var ground=player.level().clip(new net.minecraft.world.level.ClipContext(point.add(0,.25,0),point.add(0,-.3,0),net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
            if(ground.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK||ground.getDirection()!=net.minecraft.core.Direction.UP)continue;
            var state=player.level().getBlockState(ground.getBlockPos());
            var side=new Vec3(-forward.z,0,forward.x).scale(i%2==0?.16:-.16);
            com.codex.blacklight.movement.LandingDebrisSystem.fragment(player.serverLevel(),ground.getLocation().add(0,.19,0),state,side.add(0,.26+Math.abs(i)*.025,0),.25F*scale,12);
        }
        CombatEnvironmentEffects.disturbLooseItems(player,at,1.6*scale,.2*scale);
        TerrainImpactEffects.weaponGroundSound(player,com.codex.blacklight.power.PowerForm.BLADE,surface,Math.min(1.25F,scale),Math.max(.74F,.88F-(scale-1F)*.14F));
        if(scale>1.05F)
            WeaponCombatSystem.feedback(player,WeaponMove.BLADE_DIVE,new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.BLADE_HEAVY,Math.min(1.45F,.65F*scale)));
        return true;
    }
    public static void hit(ServerPlayer player,LivingEntity target,WeaponMove move){
        CombatImpactEffects.target(player,target,move);
    }
}
