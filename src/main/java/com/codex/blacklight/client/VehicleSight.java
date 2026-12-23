package com.codex.blacklight.client;

import com.codex.blacklight.client.vehicle.VehicleCamera;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.*;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** One sight per local crew member. Only an angle and button state leave the client. */
final class VehicleSight {
    record Ray(Vec3 at,boolean hit){}
    record Solution(java.util.UUID vehicle,VehicleAim.Bearing request,Vec3 point,Vec3 bore,boolean secondary,
                    boolean obstruction,boolean outOfRange,boolean measured,double distance,float error) {}
    private static Solution latest;
    private VehicleSight(){}
    static void clear(){latest=null;}
    private static VehicleDefinition.Vec3 nativePoint(Vec3 p){return new VehicleDefinition.Vec3(p.x,p.y,p.z);}
    private static Vec3 point(VehicleDefinition.Vec3 p){return new Vec3(p.x(),p.y(),p.z());}

    /** The proxy AABB includes the whole turning barrel. Pick its real hull instead. */
    private static Ray ray(Minecraft mc,MilitaryVehicle source,Vec3 start,Vec3 direction,double reach){
        Vec3 end=start.add(direction.scale(reach));
        var wall=mc.level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
        boolean hit=wall.getType()!=HitResult.Type.MISS;
        if(hit)end=wall.getLocation();
        double best=start.distanceTo(end);
        var candidates=mc.level.getEntities(mc.player,new AABB(start,end).inflate(.55),e->
                e.isPickable()&&!e.isSpectator()&&!VehicleControls.ownVehicle(source,e));
        for(var e:candidates){
            var other=VehicleDamageBridge.vehicle(e);
            if(other!=null){
                if(e!=other)continue;
                var distance=VehicleHullShape.from(other.definition(),other.turretYaw(),other.gunPitch())
                        .raycast(nativePoint(other.position()),other.getYRot(),nativePoint(start),nativePoint(direction),best);
                if(distance.isEmpty())continue;
                if(distance.getAsDouble()<best){best=distance.getAsDouble();hit=true;end=start.add(direction.scale(best));}
            }else{
                if(e.getRootVehicle() instanceof MilitaryVehicle)continue;
                var clip=e.getBoundingBox().inflate(e.getPickRadius()).clip(start,end);
                if(clip.isPresent()){best=start.distanceTo(clip.get());end=clip.get();hit=true;}
            }
        }
        return new Ray(end,hit);
    }

    private static Vec3 clear(Minecraft mc,Vec3 from,Vec3 to){
        var clip=mc.level.clip(new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player));
        return clip.getType()==HitResult.Type.MISS?to:clip.getLocation().lerp(from,.02);
    }

    static Solution sample(Minecraft mc,MilitaryVehicle vehicle,boolean secondary){
        var def=vehicle.definition();
        var stable=VehicleCamera.stableSight(vehicle);
        float yaw=mc.player.getYRot();
        float pitch=Mth.clamp(mc.player.getXRot(),-80,80);
        boolean first=mc.options.getCameraType().isFirstPerson();
        Vec3 eye;
        if(com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()){
            var camera=mc.gameRenderer.getMainCamera();
            yaw=camera.getYRot();pitch=camera.getXRot();eye=camera.getPosition();
        }else if(stable==null||first!=stable.enclosed()||
                Math.abs(Mth.wrapDegrees(stable.yaw()-yaw))>.3||Math.abs(stable.pitch()-pitch)>.3){
            // On mount, rapid turns and F5 the last rendered camera can be a
            // cinematic or a stale boom. Never use it to steer the gun.
            var view=VehicleCamera.sight(def,vehicle.seatOf(mc.player.getUUID()),vehicle.position(),
                    vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch(),yaw,pitch,first);
            var pivot=clear(mc,view.eye(),view.pivot());
            eye=first?pivot:clear(mc,pivot,view.position());
        }else eye=stable.position();
        Vec3 look=Vec3.directionFromRotation(pitch,yaw).normalize();
        var version=secondary?vehicle.secondaryWeapon():vehicle.selectedPrimaryWeapon();
        var weapon=VehicleWeaponDefinition.require(version);
        double range=weapon.weapon().range();
        var origin=vehicle.position();
        var lock=ClientTargetLock.entityTarget();
        boolean locked=lock!=null&&ClientTargetLock.visibleInRange(lock);
        var sight=locked?new Ray(ClientTargetLock.focusPoint(lock),true):
                ray(mc,vehicle,eye,look,range+eye.distanceTo(origin)+4);
        Vec3 at=sight.at();
        if(locked&&weapon.speed()>0){
            var bore=point(def.mountWorld(weapon.muzzle(),nativePoint(origin),vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch()));
            var velocity=com.codex.blacklight.firearms.OrdnanceTuning.leadVelocity(lock);
            var future=VehicleAim.intercept(bore,at,velocity,weapon.speed(),range);
            if(future!=null)at=future;
        }
        // Steep views can hit the pavement between camera and tank. It must
        // never make the gun swing 180 degrees back at the driver.
        double forward=(at.x-origin.x)*look.x+(at.z-origin.z)*look.z;
        boolean inside=!locked && forward<1.4*look.horizontalDistance();
        if(inside)at=origin.add(0,def.gunPivot().y(),0).add(look.scale(range));
        var bearing=VehicleAim.solve(def,origin,vehicle.getYRot(),at,secondary);
        float y=vehicle.turretYaw(),p=vehicle.gunPitch();
        var base=nativePoint(origin);
        var breech=point(def.mountWorld(weapon.breech(),base,vehicle.getYRot(),y,p));
        var muzzle=point(def.mountWorld(weapon.muzzle(),base,vehicle.getYRot(),y,p));
        var axis=muzzle.subtract(breech).normalize();
        var ideal=point(def.mountWorld(weapon.muzzle(),base,vehicle.getYRot(),-bearing.yaw()-vehicle.getYRot(),bearing.reachablePitch()));
        double distance=at.distanceTo(ideal);
        float error=Math.max(Math.abs(Mth.wrapDegrees(-bearing.yaw()-vehicle.getYRot()-y)),Math.abs(bearing.reachablePitch()-p));
        var wall=mc.level.clip(new ClipContext(breech,muzzle.add(axis.scale(.15)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
        boolean blocked=wall.getType()!=HitResult.Type.MISS;
        Ray impact=blocked?new Ray(wall.getLocation(),true):ray(mc,vehicle,muzzle,axis,range);
        Vec3 actual=impact.at();
        boolean shortfall=impact.hit()&&error<.65&&!bearing.atLimit()
                &&actual.distanceTo(muzzle)+.75<distance&&sight.hit();
        return latest=new Solution(vehicle.getUUID(),bearing,at,actual,secondary,blocked||shortfall||inside,
                sight.hit()&&distance>range+.1,sight.hit()&&!inside,distance,error);
    }
    static Solution current(MilitaryVehicle vehicle){return latest!=null&&latest.vehicle().equals(vehicle.getUUID())?latest:null;}
}
