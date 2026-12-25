package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;

/** Local air strikes get a short step. Only an explicit special can own a pursuit. */
public final class AirComboControl {
    static final double MAX_STEP = 1.65;
    static final int HITS = 4;
    // At this spacing both fists can already reach a normal standing body.
    // Leave room for the in-flight motion packet from the previous tick.
    static final double STAND_OFF = 1.82;
    private AirComboControl() {}

    /** One jump has a finite attack budget. Real flight can start a fresh series after recovery. */
    record Series(int strikes, int lastStart) {
        static Series start(Series previous, int tick, boolean flying, boolean opener, boolean idle) {
            int used = previous == null ? 0 : previous.strikes;
            if (used >= HITS) {
                if (!flying || !opener || !idle || (long)tick - previous.lastStart < 14) return null;
                used = 0;
            }
            return new Series(used + 1, tick);
        }
    }

    /** Cap the complete vector, including climbs. A diagonal approach must not be faster. */
    public static Vec3 limit(Vec3 v, double max) {
        double length2=v.lengthSqr();
        if (!Double.isFinite(length2) || !Double.isFinite(max) || max <= 0) return Vec3.ZERO;
        return length2 <= max*max ? v : v.scale(max/Math.sqrt(length2));
    }

    static Vec3 advance(Vec3 delta, Vec3 facing, double used, double speed, int ticksToContact) {
        double remaining = Math.min(MAX_STEP - used, speed);
        if (!(remaining > 0) || !Double.isFinite(delta.lengthSqr())) return Vec3.ZERO;
        double length = delta.horizontalDistance();
        // Never drag a player through the opponent or reverse an already committed swing.
        if (length > .12 && (delta.x*facing.x + delta.z*facing.z) < .46*length) return Vec3.ZERO;
        double step = Math.max(0, length - STAND_OFF) / Math.max(2, Math.min(4, ticksToContact));
        double scale = length > .001 ? Math.min(.47,step) / length : 0;
        double height = Math.copySign(Math.min(.26, Math.max(0, Math.abs(delta.y)-.16)*.41), delta.y);
        return limit(new Vec3(delta.x*scale,height,delta.z*scale), Math.min(.49,remaining));
    }

    /** After a real contact the victim may momentarily leave the crosshair vertically.
     * Never transfer that grace to another entity, a side target or a target behind us. */
    /** A brief load into the fourth blow. Only a plate already in reach
     * can influence it. Reserve the final three ticks for downward travel. */
    static Vec3 plateStep(Vec3 step, int ticksLeft, boolean finisher, boolean charging,
                          double remaining) {
        if (remaining<=0) return Vec3.ZERO;
        double y=step.y;
        if(finisher && !charging && ticksLeft<=3) {
            y=Math.min(y,ticksLeft<=0?-.235:-.24+.054*ticksLeft);
        } else if (Math.abs(y)<.038) {
            y=finisher?.064:-.049;
        }
        return limit(new Vec3(step.x,y,step.z),Math.min(.49,remaining));
    }

    // Briefly absorb the impulse between contacts without planting the player
    // in the air. The four-hit series limit is unchanged.
    static Vec3 afterPlate(Vec3 motion) {
        double y=Math.max(-.097,Math.min(-.046,motion.y*.38));
        return new Vec3(motion.x,y,motion.z);
    }

    static boolean linked(Vec3 delta, Vec3 forward) {
        double flat=delta.horizontalDistance();
        return Double.isFinite(flat) && flat>.16 && flat<=3.6 && Math.abs(delta.y)<=2.45
                && delta.x*forward.x+delta.z*forward.z>=.92*flat;
    }

    /** A velocity received during approach may be replayed by a later client travel tick.
     * Brake at the actual target plane, including when a server packet is delayed. Only
     * remove speed, never synthesize a step or force an input direction on the client. */
    public static Vec3 predict(Vec3 velocity, Vec3 delta) {
        if(!Double.isFinite(delta.lengthSqr()))return Vec3.ZERO;
        Vec3 v=limit(velocity,.49);
        double length=v.horizontalDistance();
        double room=Math.max(0,delta.horizontalDistance()-(STAND_OFF-.14));
        double scale=length<1.e-6||delta.x*v.x+delta.z*v.z<=0?0:Math.min(1,room/length);
        double up=delta.y*v.y>0?Math.copySign(Math.min(Math.abs(v.y),Math.abs(delta.y)),v.y):0;
        return new Vec3(v.x*scale,up,v.z*scale);
    }

    /** Mobile follow-through may keep existing tangent velocity. Only the component
     * closing the receiver is stopped at the contact plane. No new pursuit or lift. */
    public static Vec3 coast(Vec3 previous, Vec3 delta, boolean finisher) {
        if (!Double.isFinite(delta.lengthSqr())) return Vec3.ZERO;
        var v=limit(previous,.45);
        double length=delta.horizontalDistance();
        double x=v.x, z=v.z;
        if(length>1e-5){
            double nx=delta.x/length, nz=delta.z/length;
            double closing=nx*x+nz*z;
            double remove=Math.max(0,closing-Math.max(0,length-(STAND_OFF-.14)));
            x-=nx*remove;
            z-=nz*remove;
        }
        double carry=finisher?.53:.73;
        return new Vec3(x*carry, Math.max(-.11,Math.min(finisher?0:.10,v.y*.46)), z*carry);
    }

    static Vec3 release(Vec3 previous, boolean flight, boolean finisher) {
        Vec3 slowed=limit(previous, .45);
        double vertical=flight ? slowed.y*.32 : Math.max(-.095, Math.min(.10,slowed.y*.56));
        if (finisher) vertical=Math.min(0,vertical);
        return new Vec3(slowed.x*.43,vertical,slowed.z*.43);
    }
}
