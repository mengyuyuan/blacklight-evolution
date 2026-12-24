package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.vehicle.VehicleCamera.View;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.military.vehicle.VehicleBoarding.ease;

/** One local hand-off. Angles are unwrapped per arc, so a pan across the back
 * of the vehicle during entry never reverses the direction of the camera. */
final class BoardingTransition {
    private float yawArc=Float.NaN,boomArc=Float.NaN;

    static float intoShot(VehicleBoarding b,float elapsed) {
        return ease(elapsed,0,Math.min(5.6f,b.approach()*.66f));
    }

    static float toSeat(VehicleBoarding b,float t,boolean first) {
        if(b.departing())return ease(b.leapPhase(t),.27f,.98f);
        float start=b.tank()?b.entryStart()+(first?6.25f:3.65f):b.extract();
        return ease(t,start,b.complete()-.65f);
    }

    private static float arc(float previous,float delta){
        return Float.isFinite(previous)?previous+Mth.wrapDegrees(delta-previous):Mth.wrapDegrees(delta);
    }
    private static float angle(Vec3 arm,float fallback){
        return arm.horizontalDistanceSqr()<1e-8?fallback:(float)Math.toDegrees(Math.atan2(arm.x,-arm.z));
    }

    /** Third-person booms orbit the moving pivot. A straight chord can pass right
     * through a turret or cockpit. First-person returns pass through the opening. */
    View blend(View a,View b,float mix,boolean orbit,Vec3 opening) {
        if(mix<=0)return a;
        if(mix>=1)return b;
        yawArc=arc(yawArc,b.yaw()-a.yaw());
        float yaw=a.yaw()+mix*yawArc;
        float pitch=Mth.lerp(mix,a.pitch(),b.pitch());
        var pivot=a.pivot().lerp(b.pivot(),mix);
        Vec3 position;
        if(orbit){
            var start=a.position().subtract(a.pivot());
            var end=b.position().subtract(b.pivot());
            float from=angle(start,a.yaw());
            boomArc=arc(boomArc,angle(end,b.yaw())-from);
            double heading=Math.toRadians(from+mix*boomArc);
            double distance=Mth.lerp(mix,start.horizontalDistance(),end.horizontalDistance());
            position=pivot.add(distance*Math.sin(heading),Mth.lerp(mix,start.y,end.y),-distance*Math.cos(heading));
        }else{
            position=a.position().lerp(b.position(),mix);
            if(opening!=null){
                // Quadratic through the actual door at 60% travel, before the panel swings shut.
                var offset=opening.subtract(a.position().lerp(b.position(),.6));
                position=position.add(offset.scale(mix*(1-mix)/.24));
            }
        }
        return new View(a.eye().lerp(b.eye(),mix),pivot,position,yaw,pitch,false);
    }
}
