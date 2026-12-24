package com.codex.blacklight.military.aircraft;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Shared rendered mount/shot geometry, including the fuselage's bank. Angles are degrees. */
public final class HelicopterArmament {
    // Gun pivot and tip in helicopter-model.json. The barrel fires at full
    // extension. The client starts its short axial recoil after the shot.
    public static final Vec3 GUN=new Vec3(0,.705,4);
    public static final double BARREL_LENGTH=1.2;
    public static final float TRAVERSE=72, RAISE=-20, DEPRESS=118;
    public enum Sight { READY, SLEWING, BLOCKED }
    public record Aim(float yaw,float pitch){}
    public static Vec3 pod(int side){return new Vec3(side*1.9,1.4,1.3);}
    public static Vec3 tube(int index){return new Vec3(index%2==0?-.14:.14,index<2?-.14:.14,.95);}
    public static Vec3 mountOffset(Vec3 offset,float yaw,float pitch){
        double p=Math.toRadians(pitch),y=offset.y*Math.cos(p)-offset.z*Math.sin(p),z=offset.y*Math.sin(p)+offset.z*Math.cos(p),a=Math.toRadians(yaw);
        return new Vec3(offset.x*Math.cos(a)+z*Math.sin(a),y,z*Math.cos(a)-offset.x*Math.sin(a));
    }
    public static Vec3 direction(float yaw,float pitch){
        double y=Math.toRadians(yaw),p=Math.toRadians(pitch);
        return new Vec3(Math.sin(y)*Math.cos(p),-Math.sin(p),Math.cos(y)*Math.cos(p));
    }
    public static Vec3 rotate(Vec3 local,float yaw,float bank){
        double b=Math.toRadians(bank),c=Math.cos(b),s=Math.sin(b);
        double x=local.x*c-local.y*s,y=local.x*s+local.y*c,a=Math.toRadians(yaw);
        return new Vec3(x*Math.cos(a)+local.z*Math.sin(a),y,local.z*Math.cos(a)-x*Math.sin(a));
    }
    private static Vec3 unrotate(Vec3 direction,float yaw,float bank){
        double a=Math.toRadians(yaw);
        Vec3 local=new Vec3(direction.x*Math.cos(a)-direction.z*Math.sin(a),direction.y,direction.z*Math.cos(a)+direction.x*Math.sin(a));
        double b=Math.toRadians(bank),c=Math.cos(b),s=Math.sin(b);
        return new Vec3(local.x*c+local.y*s,-local.x*s+local.y*c,local.z);
    }
    private static Vec3 tilt(Vec3 v,float radians){
        double c=Math.cos(radians),s=Math.sin(radians);
        return new Vec3(v.x,v.y*c-v.z*s,v.z*c+v.y*s);
    }
    private static Aim angles(Vec3 local){
        double horizontal=local.horizontalDistance();
        return new Aim(horizontal<1e-8?0:(float)Math.toDegrees(Math.atan2(local.x,local.z)),
                (float)-Math.toDegrees(Math.atan2(local.y,horizontal)));
    }
    public static Aim aim(Vec3 direction,float yaw,float bank){
        return angles(unrotate(direction,yaw,bank));
    }
    /** Same transform order as the rendered cabin and its physical skin.
     * Nose is the spring angle in radians, heading/bank are in degrees. */
    public record Frame(Vec3 origin,float heading,float bank,float nose,float heave) {
        public Vec3 point(Vec3 local) {
            return origin.add(rotate(tilt(local,nose).add(0,heave,0),heading,bank));
        }
        public Vec3 barrel(Aim joint) {
            return rotate(tilt(direction(joint.yaw,joint.pitch),nose),heading,bank);
        }
        public Aim bearing(Vec3 worldDelta) {
            return angles(tilt(unrotate(worldDelta,heading,bank),-nose));
        }
        public Sight sight(Aim joint,Vec3 delta) {
            if(!inside(joint)||!Double.isFinite(delta.lengthSqr())||delta.lengthSqr()<=BARREL_LENGTH*BARREL_LENGTH)
                return Sight.BLOCKED;
            var raw=bearing(delta);
            if(!reachable(raw))return Sight.BLOCKED;
            return barrel(joint).dot(delta.normalize())>=.99999?Sight.READY:Sight.SLEWING;
        }
    }
    // Keep the AI's own smaller engagement window. It never uses the over-centre fold.
    public static Aim limit(Aim aim){return new Aim(Mth.clamp(aim.yaw,-55,55),Mth.clamp(aim.pitch,-5,65));}
    public static boolean inside(Aim joint){
        return Math.abs(joint.yaw)<=TRAVERSE&&joint.pitch>=RAISE&&joint.pitch<=DEPRESS;
    }
    private static boolean reachable(Aim raw){
        float side=Math.abs(raw.yaw);
        // A steep ray slightly aft of the nose can pass *under* the aircraft.
        // Use the pitch joint past vertical, never a 180-degree yaw through the cabin.
        return side<=TRAVERSE+.001F&&raw.pitch>=RAISE-.001F
                || side>=180-TRAVERSE-.001F&&raw.pitch>=180-DEPRESS-.001F;
    }
    public static Aim bounded(float yaw,float pitch){
        return new Aim(Float.isFinite(yaw)?Mth.clamp(yaw,-TRAVERSE,TRAVERSE):0,
                Float.isFinite(pitch)?Mth.clamp(pitch,RAISE,DEPRESS):0);
    }
    /** Project unreachable bearings onto the stops for presentation only.
     * A rear view parks towards centre instead of swapping sides at +/-180.
     * The fire gate still evaluates the unprojected target. */
    static Aim manualGoal(Aim raw){
        float side=Math.abs(raw.yaw);
        if(side<=TRAVERSE)return bounded(raw.yaw,raw.pitch);
        float sign=Math.copySign(1F,raw.yaw);
        float aft=Math.min(TRAVERSE,180-side);
        // Blend through the blind sector. On its far edge the equivalent
        // yaw and pitch are (yaw - sign*180, 180 - pitch).
        float fold=Mth.clamp((raw.pitch-30F)/(180-DEPRESS-30F),0,1);
        float rearYaw=sign*aft*(1-2*fold);
        float rearPitch=Mth.lerp(fold,raw.pitch,Math.min(DEPRESS,180-raw.pitch));
        float blend=Mth.clamp((side-TRAVERSE)/(180-2*TRAVERSE),0,1);
        return bounded(Mth.lerp(blend,sign*TRAVERSE,rearYaw),Mth.lerp(blend,raw.pitch,rearPitch));
    }
    public static Aim traverse(Aim current,Aim desired,boolean manual){
        Aim start=bounded(current.yaw,current.pitch);
        if(!Float.isFinite(desired.yaw)||!Float.isFinite(desired.pitch))return start;
        Aim goal=manual?manualGoal(desired):limit(desired);
        float step=manual?16F:2.5F;
        // Bounded mechanical joints travel through zero, never around the back.
        return new Aim(Mth.approach(start.yaw,goal.yaw,step),Mth.approach(start.pitch,goal.pitch,step));
    }
    private HelicopterArmament(){}
}
