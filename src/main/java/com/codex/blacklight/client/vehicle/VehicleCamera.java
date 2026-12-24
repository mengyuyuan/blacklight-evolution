package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.mixin.client.PrototypeCameraAccess;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.function.BiFunction;

/** Vehicle-local observation and chase camera geometry. */
public final class VehicleCamera {
    public record View(Vec3 eye,Vec3 pivot,Vec3 position,float yaw,float pitch,boolean enclosed) {}
    private VehicleCamera() {}
    public static View view(VehicleDefinition definition,String seat,Vec3 origin,float bodyYaw,float turretYaw,float gunPitch,
                            float yaw,float pitch,boolean first,boolean reverse) {
        var location=definition.seats().stream().filter(s->s.id().equals(seat)).findFirst().orElseThrow();
        var at=definition.mountWorld(location.anchorId(),new VehicleDefinition.Vec3(origin.x,origin.y,origin.z),bodyYaw,turretYaw,gunPitch);
        var eye=new Vec3(at.x(),at.y()+1.62,at.z());
        if(first) {
            String id="camera_"+seat;var anchor=definition.anchors().get(id);
            Vec3 optic=eye;
            if(anchor!=null) {
                var p=definition.mountWorld(id,new VehicleDefinition.Vec3(origin.x,origin.y,origin.z),bodyYaw,turretYaw,gunPitch);
                optic=new Vec3(p.x(),p.y(),p.z());
            }
            boolean turret=anchor!=null&&anchor.frame()!=VehicleDefinition.Frame.BODY;
            float heading=-bodyYaw-(turret?turretYaw:0);
            boolean sidePort=definition.id().equals("apc")&&location.job()==VehicleDefinition.Job.PASSENGER;
            if(sidePort&&anchor!=null)heading+=anchor.position().x()<0?90:-90;
            float relative=sidePort?Mth.wrapDegrees(yaw+bodyYaw):Mth.wrapDegrees(yaw-heading);
            float viewYaw=definition.id().equals("truck")?yaw:heading+Mth.clamp(relative,-50,50);
            float viewPitch=location.job()==VehicleDefinition.Job.GUNNER||turret&&anchor.frame()==VehicleDefinition.Frame.GUN_PITCH?gunPitch:Mth.clamp(pitch,-25,25);
            return new View(eye,optic,optic,viewYaw,viewPitch,!definition.id().equals("truck"));
        }
        // Orbit outside the tallest authored body/turret, looking back at the real chassis.
        var pivot=origin.add(0,definition.height()+.35,0);
        float viewYaw=Mth.wrapDegrees(yaw+(reverse?180:0));
        double distance=Math.hypot(definition.width(),definition.length())*.6+2.5;
        var position=pivot.subtract(Vec3.directionFromRotation(Mth.clamp(pitch,10,75),viewYaw).scale(distance));
        var target=origin.add(0,definition.height()*.6,0);
        float viewPitch=(float)Math.toDegrees(Math.atan2(position.y-target.y,position.subtract(target).horizontalDistance()));
        return new View(eye,pivot,position,viewYaw,viewPitch,false);
    }
    /** When one player drives and shoots, use the stabilized turret sight as
     * well. Passengers and drivers with a separate gunner retain their ports. */
    public static boolean armed(MilitaryVehicle vehicle,net.minecraft.world.entity.player.Player player) {
        if(player==null||player.getVehicle()!=vehicle||vehicle.definition().weapons().isEmpty()
                ||vehicle.controlLease(player.getUUID())==null)return false;
        String seat=vehicle.seatOf(player.getUUID());
        if("gunner".equals(seat))return true;
        if(!"driver".equals(seat))return false;
        for(var rider:vehicle.getPassengers())if("gunner".equals(vehicle.seatOf(rider.getUUID())))return false;
        return true;
    }

    public static View sight(VehicleDefinition def,String seat,Vec3 origin,float bodyYaw,float turretYaw,
                             float gunPitch,float yaw,float pitch,boolean first) {
        var base=view(def,seat,origin,bodyYaw,turretYaw,gunPitch,yaw,pitch,true,false);
        // A free optic commands the motor. Never feed the last synchronized
        // elevation or bearing back into the next mouse sample.
        float elevation=Mth.clamp(pitch,-80,80);
        if(first){
            var port=def.anchors().get("camera_gunner").position();
            var top=origin.add(0,Math.max(port.y()+.16,def.height()+.18),0);
            return new View(base.eye(),top,top,yaw,elevation,true);
        }
        // Place the hull below the eye line. Backing the boom away along a
        // flatter arc than the sight lets the reticle reach nearby ground.
        double distance=Math.hypot(def.width(),def.length())*.62+2.55;
        var pivot=origin.add(0,def.height()+2.16,0);
        float boom=Mth.clamp(elevation*.79f-3,-4.5f,64);
        var position=pivot.subtract(Vec3.directionFromRotation(boom,yaw).scale(distance));
        return new View(base.eye(),pivot,position,yaw,elevation,false);
    }
    private static float before,focus;
    private static java.util.UUID scopeLease;
    public static void focusTick(Minecraft mc) {
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle v)||!armed(v,mc.player)
                ||mc.options.getCameraType().isMirrored()||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()){
            before=focus=0;scopeLease=null;return;
        }
        var lease=v.controlLease(mc.player.getUUID());
        if(!lease.equals(scopeLease)){scopeLease=lease;focus=0;}
        before=focus;
        focus=Mth.clamp(focus+(mc.screen==null&&mc.options.keySprint.isDown()?.25f:-.33f),0,1);
    }
    public static double magnification(double partial) {
        if(scopeLease==null||(before==0&&focus==0))return 1;
        var mc=Minecraft.getInstance();
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle v)
                ||!scopeLease.equals(v.controlLease(mc.player.getUUID())))return 1;
        double t=before+(focus-before)*Mth.clamp(partial,0,1);
        return 1+t*t*(3-2*t);
    }
    public static double zoomFov(double original,double factor){
        return Math.toDegrees(2*Math.atan(Math.tan(Math.toRadians(original)*.5)/factor));
    }
    private static java.util.UUID sightVehicle;
    private static long sightTime;
    private static View stable;
    public static View stableSight(MilitaryVehicle v) {
        return v.getUUID().equals(sightVehicle)&&Math.abs(v.level().getGameTime()-sightTime)<=2?stable:null;
    }
    public static Vec3 clear(Vec3 from,Vec3 to,BiFunction<Vec3,Vec3,Vec3> blockHit) {
        var delta=to.subtract(from);double length=delta.length(),fraction=1;
        if(length<1e-7)return from;
        // Eight corners keep the near plane behind real world surfaces as well as the center ray.
        for(int x=-1;x<=1;x+=2)for(int y=-1;y<=1;y+=2)for(int z=-1;z<=1;z+=2) {
            var start=from.add(x*.12,y*.12,z*.12);var hit=blockHit.apply(start,start.add(delta));
            if(hit!=null)fraction=Math.min(fraction,Math.max(0,(hit.distanceTo(start)-.05)/length));
        }
        return from.add(delta.scale(fraction));
    }
    public static boolean apply(Camera camera,float partial) {
        if(BoardingView.apply(camera,partial)||HelicopterView.apply(camera,partial))return true;
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||mc.level==null||camera.getEntity()!=player||!(player.getVehicle() instanceof MilitaryVehicle vehicle))return false;
        var seat=vehicle.seatOf(player.getUUID());
        if(seat==null)return true; // Wait for synchronized seating instead of letting an action camera claim this frame.
        boolean sight=armed(vehicle,player)&&!mc.options.getCameraType().isMirrored();
        var placed=seat(vehicle,seat,partial,sight);
        stable=sight?placed:null;sightVehicle=vehicle.getUUID();sightTime=vehicle.level().getGameTime();
        place(camera,placed);
        VehicleCombatVisuals.camera(camera,vehicle,partial);
        return true;
    }
    /** Preview the same view the next real seat will use, without issuing controls or caching a weapon sight. */
    static View seat(MilitaryVehicle vehicle,String seat,float partial,boolean sight) {
        var mc=Minecraft.getInstance();var player=mc.player;
        var type=mc.options.getCameraType();
        var drive=VehicleRoad.forRider(vehicle,partial);
        var origin=vehicle.getPosition(partial);
        float heading=Mth.rotLerp(partial,vehicle.yRotO,vehicle.getYRot());
        var view=sight?sight(vehicle.definition(),seat,origin,heading,(float)drive.turretYawDeg(),(float)drive.gunPitchDeg(),
                player.getViewYRot(partial),player.getViewXRot(partial),type.isFirstPerson()):
                view(vehicle.definition(),seat,type.isFirstPerson()?origin:origin.add(0,drive.visualYOffset(),0),heading,
                (float)drive.turretYawDeg(),(float)drive.gunPitchDeg(),player.getViewYRot(partial),player.getViewXRot(partial),type.isFirstPerson(),type.isMirrored());
        if(type.isFirstPerson()&&!sight)view=VehicleRide.cabin(view,origin,heading,drive,vehicle,partial);
        BiFunction<Vec3,Vec3,Vec3> hit=(from,to)->{
            var result=mc.level.clip(new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,player));
            return result.getType()==HitResult.Type.MISS?null:result.getLocation();
        };
        var pivot=clear(view.eye(),view.pivot(),hit);
        Vec3 rawTarget=view.position();
        double pullback=drive.chasePullback();
        if(sight&&!type.isFirstPerson()&&com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                &&!com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView())
            pullback+=vehicle.feedback(partial).primaryRecoil()*.57*
                    com.codex.blacklight.client.PresentationSettings.shake()/.75;
        if(!view.enclosed()&&!type.isFirstPerson()&&pullback>1e-4){
            Vec3 away=rawTarget.subtract(view.pivot());
            double len=away.length();
            if(len>1e-4)rawTarget=rawTarget.add(away.scale(pullback/len));
        }
        var position=view.enclosed()||type.isFirstPerson()?pivot:clear(pivot,rawTarget,hit);
        return new View(view.eye(),pivot,position,view.yaw(),view.pitch(),view.enclosed());
    }
    public static void place(Camera camera,View view) {
        var access=(PrototypeCameraAccess)camera;
        access.blacklight$setPosition(view.position());access.blacklight$setRotation(view.yaw(),view.pitch(),0);
    }
}
