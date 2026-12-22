package com.codex.blacklight.military;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Per-aircraft cosmetic inertia in radians. Read-only samples during rendering. */
public final class UavFlightMotion {
    private Vec3 last;
    private float pan, tilt, pitch, roll, spin, speed=1.14f;
    private float oldPan, oldTilt, oldPitch, oldRoll;
    private float pitchRate,rollRate;
    private Vec3 velocity=Vec3.ZERO;

    public void tick(int tick, boolean alive, float yaw, Vec3 at, Vec3 aim) {
        Vec3 delta=last==null?Vec3.ZERO:at.subtract(last);
        last=at;
        if(delta.lengthSqr()>4||!Double.isFinite(delta.lengthSqr())){
            velocity=delta=Vec3.ZERO;
            pitchRate=rollRate=0;
        }
        oldPan=pan;oldTilt=tilt;oldPitch=pitch;oldRoll=roll;
        double heading=Math.toRadians(yaw),c=Math.cos(heading),s=Math.sin(heading);
        double forward=delta.z*c-delta.x*s;
        double sideways=delta.x*c+delta.z*s;
        // The frame leans into acceleration, then briefly checks its
        // momentum at a stop. The independent sensor gimbal stays on target.
        Vec3 change=delta.subtract(velocity);
        velocity=velocity.add(change.scale(.42));
        double thrust=change.z*c-change.x*s;
        double slip=change.x*c+change.z*s;
        float wantedPitch=alive?Mth.clamp((float)(-forward*.49-thrust*.63),-.19f,.19f):0;
        float wantedRoll=alive?Mth.clamp((float)(sideways*.56+slip*.72),-.22f,.22f):0;
        pitchRate=(pitchRate+(wantedPitch-pitch)*.34f)*.58f;
        rollRate=(rollRate+(wantedRoll-roll)*.39f)*.55f;
        pitch=Mth.clamp(pitch+pitchRate,-.21f,.21f);
        roll=Mth.clamp(roll+rollRate,-.24f,.24f);
        float wantedPan=0,wantedTilt=0;
        if(alive){
            if(aim!=null){
                double bearing=Math.toDegrees(Math.atan2(-aim.x,aim.z));
                wantedPan=(float)Math.toRadians(Mth.clamp(Mth.wrapDegrees(yaw-bearing),-47,47));
                wantedTilt=(float)Mth.clamp(Math.atan2(aim.y,aim.horizontalDistance()),-1.14,.48);
            }else{
                wantedPan=(float)Math.sin(tick*.039)*.41f;
                wantedTilt=-.22f+.061f*(float)Math.sin(tick*.061);
            }
        }
        pan+=Mth.clamp((wantedPan-pan)*.32f,-.159f,.159f);
        tilt+=Mth.clamp((wantedTilt-tilt)*.33f,-.139f,.139f);
        spin=(spin+speed)%(float)(Math.PI*2);
        speed=alive?speed+.18f*((float)Mth.clamp(1.14+delta.y*.64+delta.horizontalDistance()*.38,.81,1.52)-speed)
                :Math.max(0,speed-.09f);
    }
    public float pitch(float t){return Mth.lerp(t,oldPitch,pitch);}
    public float roll(float t){return Mth.lerp(t,oldRoll,roll);}
    public float tilt(float t){return Mth.lerp(t,oldTilt,tilt);}
    public float pan(float t){return Mth.lerp(t,oldPan,pan);}
    public float fan(float t){return spin+speed*t;}
}
