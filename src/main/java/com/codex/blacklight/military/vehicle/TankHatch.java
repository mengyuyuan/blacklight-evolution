package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;

/** Turret-local motion. Both wrists, the panel, rider, suspension and camera
 * sample the same contact times, including between accelerated server ticks. */
public final class TankHatch {
    private TankHatch() {}

    /** The first two efforts load the lock without opening a passage. */
    public static float tension(VehicleBoarding b,float t){
        return (b.early()>=0?.87f:.73f)*peak(t,b.firstPull()-2.12f,b.firstPull(),b.firstPull()+1.85f)
             + (b.late()>=0?1.09f:1f)*peak(t,b.secondPull()-2.52f,b.secondPull(),b.secondPull()+1.99f);
    }
    public static float brace(VehicleBoarding b,float t){
        return .81f*peak(t,b.approach(),b.firstPull()-1.95f,b.firstPull())
             + .95f*peak(t,b.firstPull()+.21f,b.secondPull()-2.68f,b.secondPull())
             + peak(t,b.secondPull()+.49f,b.impact()-1.37f,b.impact()+.38f);
    }
    public static float recoil(VehicleBoarding b,float t){
        return .66f*pulse(t,b.firstPull()+1.28f,1.15f)+pulse(t,b.secondPull()+1.35f,1.24f);
    }

    static float open(VehicleBoarding b,float t){
        float dt=t-b.impact();
        if(dt<0)return .068f*tension(b,t-.11f)
                +.012f*recoil(b,t-.69f)+.086f*ease(t,b.impact()-1.24f,b.impact());
        // The lock breaks. Integrate a fast swing into the stop, then lose
        // energy on each contact. The panel stays on its own turret hinge.
        if(t<b.stop()){
            float f=dt/(b.stop()-b.impact());
            return .086f+.974f*f*(1.35f-.35f*f);
        }
        float u=t-b.stop();
        float rest=1+.06f*(float)(Math.exp(-.66*u)*Math.cos(2.56*u))
                -.029f*pulse(t,b.stop()+1.17f,1.13f);
        float close=Math.max(0,Math.min(1,(t-(b.release()-2.72f))/2.72f));
        return rest*(1-close*close)+.036f*pulse(t,b.release()+.49f,.49f);
    }

    static Vec3 rider(VehicleBoarding b,float t,Vec3 start){
        float plant=ease(t,b.approach(),b.approach()+.93f);
        float fold=brace(b,t),load=tension(b,t),kick=recoil(b,t),throwBack=b.heave(t);
        float free=ease(t,b.impact(),b.stop());
        double out=-.144*plant-.038*fold+.08*load-.034*kick+.101*free+.073*throwBack;
        double height=-.135*plant-.078*fold+.054*load-.046*kick+.119*free+.102*throwBack;
        double sweep=.04*plant-.052*load+.023*kick-.145*throwBack;
        var feet=start.add(new Vec3(b.side()*out,height,sweep).yRot(BoardingPath.hatchYaw(b)));
        if(t<b.entryStart())return feet;
        float f=descent(b,t);
        // First swing a boot over the lip, then drop feet-first. Only after the
        // head has cleared the turret ring can the body move toward the hull seat.
        var ring=b.port().add(0,.115,0);
        var down=feet.lerp(ring,ease(f,0,.32f)).add(0,
                .128*peak(f,0,.153f,.356f)-2.062*ease(f,.228f,.735f),0);
        return down.lerp(b.seat(),ease(f,.735f,1));
    }
    public static float descent(VehicleBoarding b,float t){
        return Math.max(0,Math.min(1,(t-b.entryStart())/(float)(b.entryEnd()-b.entryStart())));
    }
}
