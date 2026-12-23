package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

/** Turret aim angles in native MC yaw/pitch, measured from the gun rather than the player's eye. */
public final class VehicleAim {
    public static final float MIN_PITCH=-25, MAX_PITCH=15;
    public record Bearing(float yaw,float pitch) {
        public boolean atLimit(){return pitch<MIN_PITCH-.01f||pitch>MAX_PITCH+.01f;}
        public float reachablePitch(){return net.minecraft.util.Mth.clamp(pitch,MIN_PITCH,MAX_PITCH);}
    }
    public record Traverse(float yaw,float pitch) {}
    /** Measured about the ring, not the old breech. The paired weapon rides
     * off the gun axis, so both its lateral and vertical offsets matter. */
    public static Bearing solve(VehicleDefinition d,Vec3 origin,float hullYaw,Vec3 target,boolean secondary){
        var ring=d.turretPivot();var hinge=d.gunPivot();
        var bore=d.anchors().get(secondary?"breech_secondary":"breech_primary").position();
        var center=origin.add(new Vec3(ring.x(),hinge.y(),ring.z()).yRot((float)Math.toRadians(hullYaw)));
        var delta=target.subtract(center);
        double r=Math.max(.001,delta.horizontalDistance());
        double x=bore.x()-ring.x(),h=bore.y()-hinge.y();
        double yaw=yaw(center,target)+Math.toDegrees(Math.asin(net.minecraft.util.Mth.clamp(x/r,-1,1)));
        double f=Math.max(.001,Math.sqrt(Math.max(0,r*r-x*x))-(hinge.z()-ring.z()));
        double pitch=Math.asin(net.minecraft.util.Mth.clamp(h/Math.hypot(f,delta.y),-1,1))-Math.atan2(delta.y,f);
        return new Bearing(net.minecraft.util.Mth.wrapDegrees((float)yaw),(float)Math.toDegrees(pitch));
    }
    /** Player-only servos, degrees per simulation tick. Return unwrapped yaw
     * across the seam so the collision sweep always takes the short arc. */
    public static Traverse traverse(boolean tank,float yaw,float pitch,double desired,double elevation){
        double turn=tank?7.5:9.0,lift=tank?3.8:4.5;
        double delta=net.minecraft.util.Mth.wrapDegrees(desired-yaw);
        return new Traverse((float)(yaw+net.minecraft.util.Mth.clamp(delta,-turn,turn)),
                (float)net.minecraft.util.Mth.clamp(pitch+net.minecraft.util.Mth.clamp(elevation-pitch,-lift,lift),MIN_PITCH,MAX_PITCH));
    }
    /** Wait for the tank's next physical traverse step. A short tap can
     * bridge a small correction, but cannot follow another target, another
     * seat, a reload or a weapon switch. Other weapons stream normally. */
    public static final class Trigger {
        private Bearing tap;
        private long deadline;
        public void clear(){tap=null;}
        public boolean fire(long tick,boolean down,boolean loaded,Bearing aim,
                            float currentYaw,float currentPitch) {
            if(!loaded){clear();return false;}
            if(!down && (tap==null||tick>deadline||tick<deadline-4
                    ||Math.abs(net.minecraft.util.Mth.wrapDegrees(tap.yaw()-aim.yaw()))>1.5
                    ||Math.abs(tap.reachablePitch()-aim.reachablePitch())>1.5)){
                clear();return false;
            }
            var next=traverse(true,currentYaw,currentPitch,aim.yaw(),aim.reachablePitch());
            if(Math.abs(net.minecraft.util.Mth.wrapDegrees(next.yaw()-aim.yaw()))<.06
                    && Math.abs(next.pitch()-aim.reachablePitch())<.06){
                clear();return true;
            }
            if(down){tap=aim;deadline=tick+4;}
            return false;
        }
    }
    /** Constant-speed, zero-gravity ground shells. A lost solution keeps the reticle on the visible point. */
    public static Vec3 intercept(Vec3 muzzle,Vec3 point,Vec3 movement,double speed,double range) {
        if(!(speed>0&&range>0)||!Double.isFinite(speed+range+movement.lengthSqr()))return null;
        Vec3 offset=point.subtract(muzzle);
        double a=speed*speed-movement.lengthSqr(),b=offset.dot(movement);
        if(a<=1e-8||!Double.isFinite(offset.lengthSqr()))return null;
        double ticks=(b+Math.sqrt(b*b+a*offset.lengthSqr()))/a;
        return speed*ticks<=range?point.add(movement.scale(ticks)):null;
    }
    private VehicleAim(){}
    public static float yaw(Vec3 from,Vec3 to){var d=to.subtract(from);return (float)Math.toDegrees(Math.atan2(-d.x,d.z));}
    public static float pitch(Vec3 from,Vec3 to){var d=to.subtract(from);return (float)-Math.toDegrees(Math.atan2(d.y,Math.sqrt(d.x*d.x+d.z*d.z)));}
}
