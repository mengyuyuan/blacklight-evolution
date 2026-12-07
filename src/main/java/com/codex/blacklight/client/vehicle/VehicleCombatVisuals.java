package com.codex.blacklight.client.vehicle;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;

/** Cosmetic spring response shared by first/third person; inputs and server aim are untouched. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleCombatVisuals {
    /** Apply after VehicleCamera places the optic; Camera.setup's earlier event is overwritten there. */
    public static void camera(net.minecraft.client.Camera camera,MilitaryVehicle vehicle,float partial){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.isPaused()||camera.getEntity()!=mc.player
                ||!com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())return;
        var pose=vehicle.feedback(partial);
        var drive=VehicleDrivingAnimation.current(vehicle);
        double scale=mc.options.getCameraType().isFirstPerson()?1:.65;
        double driveScale=mc.options.getCameraType().isFirstPerson()?.45:.28;
        double rawPitch=pose.pitch()*scale+drive.pitchDeg()*driveScale;
        double rawRoll=pose.roll()*scale+drive.rollDeg()*driveScale;
        double yaw=Math.toRadians(camera.getYRot()+vehicle.getYRot());
        double pitch=rawPitch*Math.cos(yaw)-rawRoll*Math.sin(yaw),roll=rawRoll*Math.cos(yaw)+rawPitch*Math.sin(yaw);
        double shotAge=vehicle.primaryShot()<0?-1:mc.level.getGameTime()+partial-vehicle.primaryShot();
        double kick=VehicleFeedbackMotion.recoil(shotAge)*(vehicle.lastPrimaryWeapon().startsWith("tank_")?1.3:.35);
        ((com.codex.blacklight.mixin.client.PrototypeCameraAccess)camera).blacklight$setRotation(camera.getYRot(),
                camera.getXRot()+(float)(pitch-kick*scale));
        camera.rotation().rotateZ((float)Math.toRadians(roll));
    }
    @SubscribeEvent public static void tick(ClientTickEvent e){
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||mc.isPaused())return;
        var vehicles=com.codex.blacklight.client.ClientEntityTracker.vehicles(mc.level);
        var helicopters=com.codex.blacklight.client.ClientEntityTracker.helicopters(mc.level);
        if(vehicles.isEmpty()&&helicopters.isEmpty())return;
        int budget=8,driveBudget=14;
        for(var v:vehicles){
            if(v.isRemoved())continue;
            double distSq=v.distanceToSqr(mc.player);
            if(distSq<=48*48&&driveBudget>0&&v.health()>0){
                emitDrivingEffects(mc,v);
                driveBudget--;
            }
            if(distSq>64*64||budget==0)continue;
            double fraction=v.health()/v.maxHealth();
            if(fraction<=0||fraction>.6)continue;
            int age=v.tickCount+v.getId();
            int interval=fraction<=.2?3:fraction<=.35?5:10;
            if(age%interval!=0)continue;
            Vec3 engine=v.position().add(new Vec3(0,v.definition().height()*.65,-v.definition().length()*.28).yRot((float)Math.toRadians(v.getYRot())));
            mc.level.addParticle(fraction<=.35?ParticleTypes.LARGE_SMOKE:ParticleTypes.SMOKE,engine.x,engine.y,engine.z,0,.055,0);
            if(fraction<=.2&&age%2==0)mc.level.addParticle(ParticleTypes.FLAME,engine.x,engine.y,engine.z,0,.04,0);
            budget--;
        }
        for(var craft:helicopters){
            if(craft.isRemoved()||budget==0||craft.distanceToSqr(mc.player)>64*64)continue;
            double fraction=craft.health()/BlackwatchHelicopter.MAX_HEALTH;
            if(fraction>.6)continue;
            int age=craft.tickCount+craft.getId();
            int interval=fraction<=.2?3:fraction<=.35?5:10;
            if(age%interval!=0)continue;
            Vec3 engine=craft.weaponPoint(new Vec3((age&4)==0?.62:-.62,3.35,-1.1));
            mc.level.addParticle(fraction<=.35?ParticleTypes.LARGE_SMOKE:ParticleTypes.SMOKE,engine.x,engine.y,engine.z,0,.055,0);
            if(fraction<=.2&&age%2==0)mc.level.addParticle(ParticleTypes.FLAME,engine.x,engine.y,engine.z,0,.04,0);
            budget--;
        }
    }
    private static void emitDrivingEffects(Minecraft mc,MilitaryVehicle v){
        int age=v.tickCount+v.getId();
        float yawRad=(float)Math.toRadians(v.getYRot());
        float load=v.driveLoad();
        if(v.engineRunning()&&age%(load>.35F?3:11)==0){
            Vec3 exhaust=v.position().add(new Vec3(-v.definition().width()*.36,v.definition().height()*.58,-v.definition().length()*.42).yRot(yawRad));
            Vec3 drift=new Vec3(0,0,-.05).yRot(yawRad);
            mc.level.addParticle(ParticleTypes.SMOKE,exhaust.x,exhaust.y,exhaust.z,drift.x,.03+load*.03,drift.z);
        }
        var drive=VehicleDrivingAnimation.current(v);
        double drop=VehicleDrivingAnimation.consumeDropBurst(v);
        if(drive.speedFraction()<=.18&&Math.abs(drive.steerRad())<=.15&&drop<=.15)return;
        if(drop<=.15&&age%(drive.speedFraction()>.65?1:2)!=0)return;
        double hw=v.definition().width()*.38,rz=-v.definition().length()*.36;
        int burst=drop>.15?4:1;
        for(int side=-1;side<=1;side+=2){
            Vec3 w=v.position().add(new Vec3(side*hw,0,rz).yRot(yawRad));
            var bPos=BlockPos.containing(w.x,v.getY()-.15,w.z);
            var state=mc.level.getBlockState(bPos);
            if(state.isAir()||state.getCollisionShape(mc.level,bPos).isEmpty())continue;
            var kick=new Vec3(side*.02,0,-.06-.05*drive.speedFraction()).yRot(yawRad);
            for(int b=0;b<burst;b++){
                mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,state),
                        w.x,v.getY()+.05,w.z,kick.x,.05+.07*drive.speedFraction()+drop*.07,kick.z);
            }
            if((age&3)==(side<0?0:2)&&(state.is(BlockTags.DIRT)||state.is(BlockTags.SAND)||state.is(BlockTags.SNOW)
                    ||state.getSoundType()==SoundType.GRASS||state.getSoundType()==SoundType.GRAVEL||state.getSoundType()==SoundType.SAND)){
                mc.level.addParticle(ParticleTypes.POOF,w.x,v.getY()+.1,w.z,kick.x*.35,.018+drop*.025,kick.z*.35);
            }
        }
    }
    private VehicleCombatVisuals(){}
}
