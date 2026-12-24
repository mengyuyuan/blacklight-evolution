package com.codex.blacklight.client.camera;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The orbit and movement use a single stabilized heading. Small motions
 * inside the frame do not tug the camera or rotate the strafe basis. */
final class SourceTargetFramer {
    private SourceTargetFramer() {}

    static SourceCameraOrbit.Pose follow(double yaw, double pitch, Vec3 offset, double dt) {
        // Rapidly crossing the anchor must not spin the camera around. Avoid
        // catch-up jumps after a pause, a shader hitch or an initial load.
        double horizontal=offset.horizontalDistance();
        if (!(horizontal>.85 && dt>0)) return new SourceCameraOrbit.Pose((float)yaw,(float)pitch);
        double turn=Mth.wrapDegrees(SourceCameraOrbit.yaw(offset)-yaw);
        if (!(Math.abs(turn)<85)) return new SourceCameraOrbit.Pose((float)yaw,(float)pitch);
        double tilt=SourceCameraOrbit.pitch(offset);
        if (!Double.isFinite(tilt)) return new SourceCameraOrbit.Pose((float)yaw,(float)pitch);
        double t=Math.min(.05,dt);
        double desiredYaw=yaw+turn-Mth.clamp(turn,-4,4);
        // Limit vertical response at arm's length. Feet, head bob and a
        // rapidly changing boss surface should stay inside one stable frame.
        double desiredPitch=Mth.clamp(tilt,-63,65);
        double dead=horizontal<3 ? 10 : 6;
        desiredPitch-=Mth.clamp(desiredPitch-pitch,-dead,dead);
        return new SourceCameraOrbit.Pose(
                (float)Mth.wrapDegrees(SourceCameraMath.approach(yaw,desiredYaw,138,t,19)),
                (float)SourceCameraMath.approach(pitch,desiredPitch,88,t,16));
    }
}
