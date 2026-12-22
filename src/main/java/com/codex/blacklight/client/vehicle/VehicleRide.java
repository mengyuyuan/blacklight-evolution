package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.FramePose;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Reproduce the visible vehicle transform on occupants and the cabin optic.
 * No ride position, crosshair direction or seat packet is ever written. */
public final class VehicleRide {
    private VehicleRide(){}
    private static final VehicleFeedbackMotion.Pose LEVEL=new VehicleFeedbackMotion.Pose(0,0,0,0,0);

    /** Match ModelPart's rotation order with the same JOML trigonometry. */
    static Vec3 point(Vec3 worldDelta,float yaw,FramePose drive,VehicleFeedbackMotion.Pose body){
        float turn=(float)Math.toRadians(yaw);
        var p=new org.joml.Matrix4f().rotateY(turn)
                .rotateX((float)Math.toRadians(drive.terrainPitchDeg()))
                .rotateZ((float)Math.toRadians(drive.terrainRollDeg()))
                .translate(0,(float)body.heave(),0)
                .rotateZ((float)Math.toRadians(body.roll()))
                .rotateX((float)Math.toRadians(body.pitch()))
                .rotateY(-turn).transformPosition(worldDelta.toVector3f());
        return new Vec3(p.x,p.y+drive.visualYOffset(),p.z);
    }

    /** The interpolated vanilla mount position is one tick behind the animated
     * latch. Sample the root and joints at one shared time. Never move the entity. */
    static Vec3 pairedRoot(VehicleBoarding b,boolean actor,float t){
        return actor?BoardingPath.actor(b,t):BoardingPath.driver(b,b.seat(),t);
    }

    public static void passenger(PoseStack stack,MilitaryVehicle vehicle,LivingEntity rider,float partial){
        var drive=VehicleRoad.forRider(vehicle,partial);
        var b=BoardingPose.action(rider);
        if(drive==FramePose.ZERO&&b==null)return;
        var body=VehicleDrivingAnimation.combine(vehicle.feedback(partial),drive);
        float yaw=Mth.rotLerp(partial,vehicle.yRotO,vehicle.getYRot());
        var delta=rider.getPosition(partial).subtract(vehicle.getPosition(partial));
        var target=b==null?delta:pairedRoot(b,b.actor(rider.getUUID()),
                b.time(vehicle.level().getGameTime(),partial)).yRot((float)Math.toRadians(yaw));
        var shift=point(target,yaw,drive,body).subtract(delta);
        stack.translate(shift.x,shift.y,shift.z);
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.mulPose(Axis.XP.rotationDegrees((float)drive.terrainPitchDeg()));
        stack.mulPose(Axis.ZP.rotationDegrees((float)(drive.terrainRollDeg()+body.roll())));
        stack.mulPose(Axis.XP.rotationDegrees((float)body.pitch()));
        stack.mulPose(Axis.YP.rotationDegrees(-yaw));
    }

    static Vec3 airPoint(Vec3 local,BlackwatchHelicopter craft,float partial,float yaw){
        return local.xRot(-craft.mechanics().nose(partial))
                .add(0,craft.mechanics().heave(partial),0)
                .zRot((float)-Math.toRadians(craft.bank()))
                .yRot((float)Math.toRadians(yaw));
    }

    public static void passenger(PoseStack stack,BlackwatchHelicopter craft,LivingEntity rider,float partial){
        float yaw=Mth.rotLerp(partial,craft.yRotO,craft.getYRot());
        var delta=rider.getPosition(partial).subtract(craft.getPosition(partial));
        var b=BoardingPose.action(rider);
        var local=b==null?delta.yRot((float)-Math.toRadians(yaw)):pairedRoot(b,b.actor(rider.getUUID()),
                b.time(craft.level().getGameTime(),partial));
        var shift=airPoint(local,craft,partial,yaw).subtract(delta);
        stack.translate(shift.x,shift.y,shift.z);
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        stack.mulPose(Axis.ZP.rotationDegrees(craft.bank()));
        stack.mulPose(Axis.XP.rotation(craft.mechanics().nose(partial)));
        stack.mulPose(Axis.YP.rotationDegrees(-yaw));
    }

    static VehicleCamera.View cabin(VehicleCamera.View view,Vec3 origin,float yaw,FramePose drive,
                                     MilitaryVehicle vehicle,float partial){
        var body=com.codex.blacklight.config.GunplayClientConfig.CAMERA_KICK.get()
                &&!com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()
                ?VehicleDrivingAnimation.combine(vehicle.feedback(partial),drive):LEVEL;
        var eye=origin.add(point(view.eye().subtract(origin),yaw,drive,body));
        var pivot=origin.add(point(view.pivot().subtract(origin),yaw,drive,body));
        return new VehicleCamera.View(eye,pivot,pivot,view.yaw(),view.pitch(),view.enclosed());
    }
}
