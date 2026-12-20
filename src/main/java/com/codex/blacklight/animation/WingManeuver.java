package com.codex.blacklight.animation;

import java.util.HashMap;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Continuous local velocity and steering. Positive lateral displacement is to the actor's right. */
public record WingManeuver(float speed, float forward, float lateral, float vertical, float turn, float pitch) {
    public static final WingManeuver STILL = new WingManeuver(0,0,0,0,0,0);
    private static final float RAD = (float)Math.PI / 180;
    private static float signed(double x) { return (float)Math.max(-1,Math.min(1,x)); }
    private static float ease(float x) { return SovereignFlightMotion.smooth(x); }

    public static WingManeuver measure(double ahead, double right, double up, float turnDegrees) {
        double horizontal = Math.hypot(ahead,right);
        double length = Math.hypot(horizontal,up);
        if (!Double.isFinite(length) || length < .012 || length > 35) return STILL;
        // Suppress heading noise on near-vertical paths. Looking around in place must not bank.
        double norm = Math.max(horizontal, Math.max(.10, Math.abs(up) * .18));
        return new WingManeuver((float)length, signed(ahead/norm), signed(right/norm),
                signed(up/.52), Float.isFinite(turnDegrees) ? signed(turnDegrees/9) : 0,
                SovereignFlightMotion.pathPitch(horizontal,up));
    }

    public WingManeuver mix(WingManeuver to, float t) {
        if(t<=0)return this;
        if(t>=1)return to;
        return new WingManeuver(speed+(to.speed-speed)*t,forward+(to.forward-forward)*t,
                lateral+(to.lateral-lateral)*t,vertical+(to.vertical-vertical)*t,
                turn+(to.turn-turn)*t,pitch+(to.pitch-pitch)*t);
    }

    /** The same filtered turn feeds both the wing spars and body, including direction reversals. */
    public record Weights(float side, float back, float rise, float drop, float bank, float dive) {
        public static final Weights NEUTRAL = new Weights(0,0,0,0,0,0);
    }
    public Weights weights() {
        float move = ease((speed-.035F)/.45F);
        if(move<=0)return Weights.NEUTRAL;
        float planar = ease((80-Math.abs(pitch))/25);
        float side = lateral*move*planar;
        float back = Math.max(0,-forward)*move*planar;
        float lift = move*(1-planar)*Math.abs(vertical)*(1-Math.max(0,forward));
        float bank = signed(turn*1.25F+lateral*.52F)*move*Math.max(0,forward)*planar;
        float dive = ease((-pitch-12)/31)*Math.max(0,forward)*move*(1-lift*.9F);
        return new Weights(side,back,vertical>0?lift:0,vertical<0?lift:0,bank,dive);
    }

    /** Use the bind orientation once. Arms and shins have different local axes on this rig. */
    private static final class Axes {
        static final Map<String,Quaternionf> BIND = bind();
        static Map<String,Quaternionf> bind() {
            var rig=BlacklightSkeleton.get();
            var matrices=rig.getPoseMatrices(new BlacklightPose());
            var result=new HashMap<String,Quaternionf>();
            for(var b:rig.bones())result.put(b.getName(),matrices[b.getId()].getNormalizedRotation(new Quaternionf()));
            return Map.copyOf(result);
        }
    }
    private static void rotate(BlacklightPose pose,String name,float x,float y,float z){
        if(x==0&&y==0&&z==0)return;
        var bind=Axes.BIND.get(name);
        var q=new Quaternionf(bind).invert().rotateXYZ(x*RAD,y*RAD,z*RAD).mul(bind);
        pose.orElseEmpty(name).rotation().premul(q).normalize();
    }

    public BlacklightPose body(double seconds, boolean boost) {
        Weights w=weights();
        var pose=SovereignFlightMotion.airborne(seconds,speed,forward,w.side,vertical,-21*w.bank,boost);
        SovereignFlightMotion.followFlightPath(pose,pitch,speed,forward,vertical);
        if(w==Weights.NEUTRAL)return pose;

        float side=w.side, cut=Math.abs(side), back=w.back, up=w.rise, down=w.drop, bank=w.bank;
        float dive=w.dive;
        // Roll is around the flight axis. The head counter-rotates without displacing its neck pivot.
        rotate(pose,"Root",-10*cut+20*back+6*up-23*down,0,-15*side-11*bank);
        rotate(pose,"Torso",5*up-8*down+3*dive,0,0);
        rotate(pose,"Chest",-7*cut-8*back+3*up-7*down-3*dive,-16*side-10*bank+7*back+7*up-8*down,-5*bank);
        // Keep the captured neck lock when prone. Turning the cuboid head there cuts into the shoulder collar.
        float freeNeck=1-ease(Math.max(0,forward));
        rotate(pose,"Head",freeNeck*(7*cut-7*back+11*up+4*down),
                freeNeck*(11*side-6*back-6*up+5*down),freeNeck*12*side);
        var head=pose.orElseEmpty("Head");
        var pivot=new Vector3f(0,0,1.5F/16);
        head.translation().set(pivot).sub(pivot.rotate(head.rotation()));
        limb(pose,w,1,"Arm_R","Hand_R","Thigh_R","Leg_R");
        limb(pose,w,-1,"Arm_L","Hand_L","Thigh_L","Leg_L");
        return pose;
    }

    private static void limb(BlacklightPose p,Weights w,int s,String arm,String hand,String thigh,String shin){
        float cut=Math.abs(w.side), lead=s*w.side, curve=Math.abs(w.bank), inner=s*w.bank;
        float back=w.back, up=w.rise, down=w.drop, dive=w.dive;
        rotate(p,arm,-11*cut+19*lead+34*back-33*up-75*down-2*curve+18*inner-11*dive,
                s*3*back,s*(22*cut-2*lead+19*back+5*up+15*down+16*curve+8*inner-5*dive));
        rotate(p,hand,21*cut+14*lead+9*back+7*up-4*down+3*curve+7*inner-6*dive,
                -s*7*back,-s*(14*cut+6*lead+5*back+3*up+9*down+4*curve+3*dive));
        rotate(p,thigh,4*cut+30*lead+(14+5*s)*back+(17+35*s)*up+(32+16*s)*down+10*curve+16*inner+6*s*dive,
                0,s*(5*cut-9*lead+4*back+5*up+5*down+9*curve-3*inner+2*dive));
        rotate(p,shin,-14*cut-20*lead-(11+5*s)*back-(27+21*s)*up-(23+10*s)*down-16*curve-10*inner-5*dive,
                0,-8*w.side-5*w.bank);
    }

    /** Keep a flying lower body, but recover the strike's aiming plane even during a steep dive. */
    public static BlacklightPose attack(BlacklightPose flight,BlacklightPose action) {
        var result=NativeLandingPose.blendUpper(flight,action,1);
        var root=action.get("Root");
        if(root!=null)result.orElseEmpty("Root").rotation().slerp(root.rotation(),.80F).normalize();
        return result;
    }

    /** Adjust only moving spars. Keep the collar, deployment, wing clock and finger order intact. */
    public SovereignWingMotion.Pose wings(SovereignWingMotion.Pose pose,float air,float brake,float streamline) {
        var w=weights();
        if(w==Weights.NEUTRAL || air<=0)return pose;
        float intensity=ease(air)*(1-.85F*ease(brake));
        float steering=signed(w.side+w.bank);
        float tuck=w.dive*(1-ease(streamline));
        // When prone, the stroke axis runs back through the shoulders. Shorten the
        // power stroke during hard banks and dives to clear the inner wing edges.
        float prone=ease(forward*speed/.68F);
        float glide=Math.max(prone*(.46F+.54F*ease(-pitch/16)),ease(Math.max(Math.abs(w.bank)*1.6F,
                Math.abs(w.side)*Math.max(0,forward)*2.5F)));
        return new SovereignWingMotion.Pose(
                adjust(pose.left(), 1,steering,w,tuck,intensity,glide),
                adjust(pose.right(),-1,steering,w,tuck,intensity,glide));
    }

    // The classic model's left spar is mounted on the +X side of the player bind.
    private static SovereignWingMotion.Wing adjust(SovereignWingMotion.Wing wing,int s,float steering,Weights w,float dive,float amount,float glide) {
        float inner=steering*s, fold=Math.max(0,inner);
        float sweep=amount*(14*fold+5*inner-6*w.back+5*w.rise+12*w.drop+15.5F*dive);
        var root=wing.root();
        var elbow=wing.elbow();
        float stroke=wing.strokeDegrees();
        float hold=amount*Math.max(.45F*w.drop,.94F*glide);
        stroke+=(-s*3-stroke)*hold+s*amount*(7*w.drop-4*inner+3*w.back);
        return new SovereignWingMotion.Wing(
                new SovereignWingMotion.Angles(root.x()+amount*(7*w.back-6*w.drop),root.y()-s*sweep,root.z()),
                stroke,new SovereignWingMotion.Angles(elbow.x(),elbow.y()-s*amount*(4*fold+2*dive),elbow.z()),
                wing.wrist(),wing.fingers());
    }
}
