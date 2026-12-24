package com.codex.blacklight.military.aircraft;

/** Tick-driven mechanics. Sampling is read-only, even during extra shadow or
 * first-person passes. The sliding door pose is also used by hull contacts. */
public final class HelicopterMotion {
    // Ten main rotor revolutions correspond to exactly 21 tail revolutions.
    private static final double ROTOR_PERIOD = 20 * Math.PI;
    private double main, mainStep, wheels, rollStep, barrel, barrelStep;
    private float door, previousDoor, load, previousLoad, compression, previousCompression;
    private float yaw, pitch, previousYaw, previousPitch;
    // Nose-down pitch in radians, compression in units of normal static load.
    private float nose, oldNose, noseRate, contact, oldContact, bounce, bounceRate;
    private boolean wasLanded;
    private float touchdown;
    public float touchdown(){return touchdown;}
    private double speed, sink;
    private int burst;
    private boolean ready, sampled;
    private double x,y,z;

    public void cannonShot() {
        burst = 3;
        barrelStep = Math.max(barrelStep, .31);
    }

    /** Entity.xo/yo/zo may already have been copied by the client tick.
     * Use consecutive samples of this craft, independent of render passes. */
    public void sample(float rpm,boolean open,boolean landed,float gunYaw,float gunPitch,
                       double px,double py,double pz,float heading){
        double dx=px-x,dy=py-y,dz=pz-z;
        if(!sampled||!Double.isFinite(dx*dx+dy*dy+dz*dz)||dx*dx+dy*dy+dz*dz>3.24){
            dx=dy=dz=0;
            sink=speed=0;
            bounce=bounceRate=nose=noseRate=0;
        }
        x=px;y=py;z=pz;sampled=true;
        double a=Math.toRadians(heading);
        // A synced landing flag can precede the final interpolated descent.
        tick(rpm,open,landed&&(wasLanded||dy>=-.012),gunYaw,gunPitch,
                dz*Math.cos(a)+dx*Math.sin(a),dy);
    }

    public void tick(float rpm, boolean open, boolean landed, float gunYaw, float gunPitch,
                     double forwardTravel, double verticalTravel) {
        // Interpolate the two mechanical stops, including the over-centre
        // depression joint. Never treat a replicated angle as a free rotor.
        gunYaw = Float.isFinite(gunYaw) ? Math.max(-HelicopterArmament.TRAVERSE, Math.min(HelicopterArmament.TRAVERSE, gunYaw)) : 0;
        gunPitch = Float.isFinite(gunPitch) ? Math.max(HelicopterArmament.RAISE, Math.min(HelicopterArmament.DEPRESS, gunPitch)) : 0;
        if (!ready) {
            ready = true;
            yaw = gunYaw;
            pitch = gunPitch;
            compression = landed ? 1 : 0;
            contact = compression;
            wasLanded=landed;
            load = rpm;
        }
        previousDoor = door;
        previousLoad = load;
        previousCompression = compression;
        previousYaw = yaw;
        previousPitch = pitch;
        yaw = gunYaw;
        pitch = gunPitch;
        door = approach(door, open ? 1 : 0, 1f / 14);
        load += (rpm - load) * .22f;
        // Packets can snap a distant aircraft into view. Never turn that
        // displacement into a violent landing.
        if(!Double.isFinite(forwardTravel)||Math.abs(forwardTravel)>1.8)forwardTravel=0;
        if(!Double.isFinite(verticalTravel)||Math.abs(verticalTravel)>1.8)verticalTravel=0;
        oldNose=nose;
        oldContact=contact;
        double accel=forwardTravel-speed;
        speed+=.41*accel;
        touchdown=0;
        if(!landed){
            sink=Math.max(Math.max(0,-verticalTravel),sink*.82);
        }else if(!wasLanded){
            // The last downward sample often precedes the landing flag.
            float hit=(float)Math.min(1,Math.max(-verticalTravel,sink)*4.1);
            touchdown=hit;
            bounceRate=hit*.88f;
            noseRate+=hit*.014f;
            sink=0;
        }
        wasLanded=landed;
        bounceRate=(bounceRate-bounce*.32f)*.56f;
        bounce=Math.max(-.18f,Math.min(.85f,bounce+bounceRate));
        if(Math.abs(bounce)+Math.abs(bounceRate)<.0001f)bounce=bounceRate=0;
        contact=landed?1:contact*.74f;
        compression=contact+bounce;
        double target=landed?-accel*.146:rpm*(speed*.056+accel*.125);
        float limit=landed?.024f:.055f;
        noseRate=(noseRate+((float)Math.max(-limit,Math.min(limit,target))-nose)*.32f)*.6f;
        nose=Math.max(-limit,Math.min(limit,nose+noseRate));
        if(Math.abs(nose)+Math.abs(noseRate)<.00001f)nose=noseRate=0;
        main = (main + mainStep) % ROTOR_PERIOD;
        mainStep = rpm * 1.25;
        wheels = (wheels + rollStep) % (2 * Math.PI);
        rollStep = landed && Math.abs(forwardTravel) < 1.8 ? forwardTravel / .425 : rollStep * .84;
        barrel = (barrel + barrelStep) % (2 * Math.PI);
        barrelStep = burst > 0 ? Math.min(.63, barrelStep + .18) : barrelStep * .79;
        if (burst > 0) burst--;
    }

    public float main(float alpha) { return (float)(main + mainStep * alpha); }
    public float barrel(float alpha) { return (float)(barrel + barrelStep * alpha); }
    public float recoil() { return burst * .24f; }
    public float wheels(float alpha) { return (float)(wheels + rollStep * alpha); }
    public float yaw(float alpha) { return lerp(previousYaw, yaw, alpha); }
    public float pitch(float alpha) { return lerp(previousPitch, pitch, alpha); }
    public float load(float alpha) { return lerp(previousLoad, load, alpha); }
    public float door(float alpha) {
        float t = lerp(previousDoor, door, alpha);
        return t * t * (3 - 2 * t);
    }
    public float strut(float alpha) { return 1.9f * (lerp(previousCompression, compression, alpha) - 1); }
    public float nose(float alpha){return lerp(oldNose,nose,alpha);}
    public float heave(float alpha){
        return -1.9f/16*(lerp(previousCompression,compression,alpha)-lerp(oldContact,contact,alpha));
    }
    /** Cancel the cabin's pitch at the axles while their tyres bear weight. */
    public float gear(float alpha,boolean front){
        float z=front?2.325f:-1.79f;
        float support=lerp(oldContact,contact,alpha);
        return strut(alpha)+16*z*(float)Math.tan(nose(alpha))*support;
    }
    private static float lerp(float a, float b, float t) { return a + (b-a)*t; }
    private static float approach(float value, float target, float step) {
        return value + Math.max(-step, Math.min(step, target - value));
    }
}
