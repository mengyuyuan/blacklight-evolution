package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;

/** Local motion at the turret hinge. Plant, loading, resistance and panel travel
 * are sampled by the same clock as the rider and the paired hands. */
public final class TankHatch {
    private TankHatch() {}

    /** Two unequal efforts meet a closed latch. Leave a moment of tension at each peak. */
    public static float tension(VehicleBoarding b,float t){
        int a=b.firstPull(),c=b.secondPull();
        float one=ease(t,a-2.46f,a-.10f)*(1-ease(t,a+.39f,a+2.35f));
        float two=ease(t,c-2.92f,c-.07f)*(1-ease(t,c+.57f,c+2.39f));
        return (.77f+.15f*b.firstEffort(t))*one+(.97f+.14f*b.secondEffort(t))*two+b.flex(t);
    }
    public static float brace(VehicleBoarding b,float t){
        int a=b.firstPull(),c=b.secondPull(),hit=b.impact();
        float set=.83f*peak(t,b.approach(),a-2.51f,a-.06f);
        float reload=.94f*ease(t,a+.83f,c-3.28f)*(1-ease(t,c-2.91f,c-.04f));
        float drive=ease(t,c+1.28f,hit-2.63f)*(1-ease(t,hit-1.34f,hit+1.86f));
        return set+reload+drive;
    }
    public static float recoil(VehicleBoarding b,float t){
        int a=b.firstPull(),c=b.secondPull();
        return .67f*peak(t,a+.47f,a+1.84f,a+3.42f)+peak(t,c+.64f,c+2.13f,c+4.93f);
    }
    /** The hips start to rise while the hands still hold a closed lid. */
    public static float drive(VehicleBoarding b,float t) {
        return ease(t,b.impact()-1.94f,b.stop()-.19f);
    }

    static float open(VehicleBoarding b,float t){
        float dt=t-b.impact();
        if(dt<0)return .069f*tension(b,t-.16f)
                +.009f*recoil(b,t-.27f)+.084f*ease(t,b.impact()-1.14f,b.impact());
        // Build angular velocity after release. Hit the mechanical stop with momentum left.
        // Even a late second stroke must feed the final heave. Keep hinge travel bounded,
        // carry the same overshoot into the recoil, and leave every contact tick unchanged.
        float force=.0175f*b.secondEffort(t);
        if(t<b.stop()){
            float u=dt/(b.stop()-b.impact());
            float swing=u*(.38f+u*(1.6f-.98f*u));
            return .084f+(.974f+force)*swing;
        }
        float u=t-b.stop();
        float rest=1+(.058f+force)*(float)(Math.exp(-.57*u)*Math.cos(2.18*u))
                -.017f*pulse(t,b.stop()+1.31f,1.24f);
        float close=Math.max(0,Math.min(1,(t-(b.release()-3.2f))/3.2f));
        return rest*(1-close*close)+.022f*pulse(t,b.release()+.53f,.53f);
    }

    static Vec3 rider(VehicleBoarding b,float t,Vec3 start){
        float plant=ease(t,b.approach(),b.approach()+1.68f);
        float fold=brace(b,t),load=tension(b,t),kick=recoil(b,t),push=drive(b,t);
        float free=ease(t,b.impact()-.63f,b.stop()+.14f);
        // Stack the hips over the load-bearing boot as the latch breaks.
        // From the outside edge that boot is on the narrow right coaming.
        double out=-.143*plant-.061*fold+.066*load-.018*kick+.094*free+.092*push;
        if(b.side()>0)out-=.178*push+.252*free;
        double height=-.134*plant-.086*fold+.034*load-.026*kick+.126*free+.123*push;
        double sweep=.04*plant-.047*load+.012*kick-.129*push;
        var feet=start.add(new Vec3(b.side()*out,height,sweep).yRot(BoardingPath.hatchYaw(b)));
        if(t<=b.stop())return feet;
        // One foot steps through, the pelvis crosses, then both arms brake the descent.
        // The last movement towards the controls happens entirely below the deck.
        float e=b.entryStart(),cross=ease(t,b.stop()+.24f,e+4.13f);
        var centre=BoardingPath.hatch(b,0,0,.014);
        double lower=.278*ease(t,b.stop()+.32f,e+1.42f)
                    +.428*ease(t,e+.15f,e+4.83f)
                    +1.324*ease(t,e+3.63f,e+8.84f);
        var down=feet.lerp(centre,cross).add(0,-lower,0);
        return down.lerp(b.seat(),ease(descent(b,t),.735f,1));
    }
    public static float descent(VehicleBoarding b,float t){
        return Math.max(0,Math.min(1,(t-b.entryStart())/(float)(b.entryEnd()-b.entryStart())));
    }
}
