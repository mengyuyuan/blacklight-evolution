package com.codex.blacklight.client.vehicle;
import net.minecraftforge.event.TickEvent.ClientTickEvent;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;

/** Cosmetic spring response shared by first/third person; inputs and server aim are untouched. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleCombatVisuals {
    @SubscribeEvent public static void optic(ViewportEvent.ComputeFov event){
        if(!event.usedConfiguredFov()||event.getCamera()!=Minecraft.getInstance().gameRenderer.getMainCamera())return;
        double zoom=VehicleCamera.magnification(event.getPartialTick());
        if(zoom>1)event.setFOV(VehicleCamera.zoomFov(event.getFOV(),zoom));
    }
    /** Apply after VehicleCamera places the optic; Camera.setup's earlier event is overwritten there. */
    public static void camera(net.minecraft.client.Camera camera,MilitaryVehicle vehicle,float partial){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.isPaused()||camera.getEntity()!=mc.player
                ||!com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())return;
        double comfort=com.codex.blacklight.client.PresentationSettings.shake()/.75;
        if(comfort<=0)return;
        var pose=vehicle.feedback(partial);
        var drive=VehicleDrivingAnimation.current(vehicle);
        double scale=comfort*(mc.options.getCameraType().isFirstPerson()?.79:.61)/VehicleCamera.magnification(partial);
        double driveScale=comfort*(mc.options.getCameraType().isFirstPerson()?.45:.28);
        double rawPitch=pose.pitch()*scale+drive.pitchDeg()*driveScale;
        double rawRoll=pose.roll()*scale+drive.rollDeg()*driveScale;
        double yaw=Math.toRadians(camera.getYRot()+vehicle.getYRot());
        double pitch=rawPitch*Math.cos(yaw)-rawRoll*Math.sin(yaw),roll=rawRoll*Math.cos(yaw)+rawPitch*Math.sin(yaw);
        double shotAge=vehicle.primaryShot()<0?-1:mc.level.getGameTime()+partial-vehicle.primaryShot();
        double kick=VehicleFeedbackMotion.recoil(shotAge)*(vehicle.lastPrimaryWeapon().startsWith("tank_")?1.72:.51);
        kick+=com.codex.blacklight.client.renderer.VehicleDestructionVisuals.pressure(camera,partial);
        ((com.codex.blacklight.mixin.client.PrototypeCameraAccess)camera).blacklight$setRotation(camera.getYRot(),
                camera.getXRot()+(float)(pitch-kick*scale));
        camera.rotation().rotateZ((float)Math.toRadians(roll));
    }
    @SubscribeEvent public static void tick(ClientTickEvent e){
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null||mc.isPaused())return;
        breech(mc);
        var vehicles=com.codex.blacklight.client.ClientEntityTracker.vehicles(mc.level);
        var helicopters=com.codex.blacklight.client.ClientEntityTracker.helicopters(mc.level);
        if(vehicles.isEmpty()&&helicopters.isEmpty())return;
        int budget=8,driveBudget=14,washBudget=4;
        for(var v:vehicles){
            if(v.isRemoved())continue;
            double distSq=v.distanceToSqr(mc.player);
            if(distSq<=48*48&&driveBudget>0&&v.health()>0){
                if(emitDrivingEffects(mc,v))driveBudget--;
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
            if(craft.isRemoved()||craft.distanceToSqr(mc.player)>64*64)continue;
            VehicleLoadAudio.air(mc.level,craft);
            if(washBudget>0&&craft.distanceToSqr(mc.player)<42*42
                    &&VehicleSurfaceEffects.downwash(mc.level,craft))washBudget--;
            if(budget==0)continue;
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
    private static java.util.UUID reloadLease;
    private static long reloadTick;
    /** Only the current shooter hears the breech lock. Silently forget the cue
     * on dismount/seat changes, or if the next round was fired immediately. */
    private static void breech(Minecraft mc){
        if(!(mc.player.getVehicle() instanceof MilitaryVehicle v)||!v.chassisId().equals("tank")
                ||!VehicleCamera.armed(v,mc.player)){reloadLease=null;reloadTick=0;return;}
        String selected=v.selectedPrimaryWeapon();
        var def=v.definition().weapons().get(selected);if(def==null)return;
        var lease=v.controlLease(mc.player.getUUID());
        long at=v.cooldownUntil(selected),now=mc.level.getGameTime();
        if(!lease.equals(reloadLease)){reloadLease=lease;reloadTick=0;}
        if(at>now){reloadTick=at;return;}
        if(reloadTick==0)return;
        boolean trigger=now-reloadTick<=2&&v.ammunition(def.ammunitionId())>0;
        reloadTick=0;
        if(trigger&&!v.isSilent()){
            var eye=mc.gameRenderer.getMainCamera().getPosition();
            float gain=com.codex.blacklight.client.PresentationSettings.audio()*.68F;
            if(gain>0)mc.level.playLocalSound(eye.x,eye.y,eye.z,com.codex.blacklight.military.vehicle.VehicleSounds.event("breech_ready"),
                    net.minecraft.sounds.SoundSource.PLAYERS,gain,1F,false);
        }
    }
    private static boolean emitDrivingEffects(Minecraft mc,MilitaryVehicle v){
        boolean exhaustPuff=false;
        int age=v.tickCount+v.getId();
        float yawRad=(float)Math.toRadians(v.getYRot());
        float load=v.driveLoad();
        if(v.engineRunning()&&age%(load>.35F?3:11)==0){
            exhaustPuff=true;
            Vec3 exhaust=v.position().add(new Vec3(-v.definition().width()*.36,v.definition().height()*.58,-v.definition().length()*.42).yRot(yawRad));
            Vec3 drift=new Vec3(0,0,-.05).yRot(yawRad);
            mc.level.addParticle(ParticleTypes.SMOKE,exhaust.x,exhaust.y,exhaust.z,drift.x,.03+load*.03,drift.z);
        }
        return VehicleSurfaceEffects.tyres(mc.level,v,age,yawRad)||exhaustPuff;
    }
    private VehicleCombatVisuals(){}
}
