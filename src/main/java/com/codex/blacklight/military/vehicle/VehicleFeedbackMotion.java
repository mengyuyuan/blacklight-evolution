package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

/** Bounded presentation impulses. Never changes the authoritative hull, aim or damage. */
public final class VehicleFeedbackMotion {
    public enum Impact { BULLET, HEAVY, EXPLOSIVE, WEAPON }
    public record Pose(double pitch,double roll,double heave,double primaryRecoil,double secondaryRecoil) {}
    public static double strength(float damage,float health,Impact kind){
        if(!Float.isFinite(damage)||!Float.isFinite(health)||damage<=0||health<=0)return 0;
        double fraction=Math.sqrt(Math.min(1,damage/health));
        if (kind == Impact.WEAPON) return Math.min(1.2, .29 + fraction * 3.8);
        return kind==Impact.BULLET?Math.min(.15,.035+fraction*.35):Math.min(1.2,.18+fraction*(kind==Impact.EXPLOSIVE?3.2:2.8));
    }
    public static double recoil(double age){
        if(!Double.isFinite(age)||age<0||age>=12)return 0;
        // Fast compression, a visibly slower hydraulic return; no kick before a shot.
        return age<.65?age/.65:Math.pow(Math.max(0,1-(age-.65)/11.35),2);
    }
    /** Compression transmitted through a track, a wheel or a hanging fuselage.
     * Normalized for a visible first stroke, with a slower and weaker return. */
    public static double armorStroke(double age,boolean aircraft,boolean tracked) {
        if(!Double.isFinite(age)||age<=0||age>=18)return 0;
        double time=age/(aircraft?1.27:tracked?.94:1.09);
        double fade=Math.min(1,(18-age)/5);
        return Math.sin(time*.723)*Math.exp(-.142*time)*1.33*fade*fade;
    }
    public static double spring(double age){
        if(!Double.isFinite(age)||age<0||age>=18)return 0;
        double end=1-age/18;
        return Math.sin(age*.85)*Math.exp(-age*.19)*end*end;
    }
    public static Pose sample(String weapon,double shotAge,double secondaryAge,double turretYaw,
                              double hitAge,double strength,Vec3 localPush){
        return sample(weapon,shotAge,secondaryAge,turretYaw,hitAge,strength,localPush,Vec3.ZERO);
    }
    /** Contact X/Z is normalized by the chassis half width/length, relative to its center. */
    public static Pose sample(String weapon,double shotAge,double secondaryAge,double turretYaw,
                              double hitAge,double strength,Vec3 localPush,Vec3 contact){
        double primary=weapon.equals("tank_he")?.59:weapon.equals("tank_ap")?.64:weapon.equals("autocannon")?.166:0;
        double kick=recoil(shotAge),secondary=recoil(secondaryAge),a=Math.toRadians(turretYaw);
        double response=spring(hitAge)*net.minecraft.util.Mth.clamp(Double.isFinite(strength)?strength:0,0,1.2);
        Vec3 push=localPush!=null&&Double.isFinite(localPush.lengthSqr())?localPush.normalize():Vec3.ZERO;
        Vec3 lever=contact!=null&&Double.isFinite(contact.lengthSqr())?new Vec3(net.minecraft.util.Mth.clamp(contact.x,-1,1),0,net.minecraft.util.Mth.clamp(contact.z,-1,1)):Vec3.ZERO;
        // The breech moves first. The sprung hull receives the longer
        // impulse through the trunnions and settles after the barrel.
        double fire=primary>.2?(primary>.60?4.45:4.06)*gunLoad(shotAge):primary>0?.93*spring(shotAge):0;
        // Positive-Y model coordinates: positive X rotation tips the roof toward +Z;
        // positive Z rotation tips it toward -X. Firing pushes opposite the barrel.
        double pitch=net.minecraft.util.Mth.clamp((push.z-lever.z*push.y)*response*5.2-Math.cos(a)*fire,-4.5,4.5);
        double roll=net.minecraft.util.Mth.clamp((-push.x+lever.x*push.y)*response*5.2+Math.sin(a)*fire,-4.5,4.5);
        double heave=net.minecraft.util.Mth.clamp(response*push.y*.13-Math.abs(response)*.055-Math.abs(fire)*.022,-.16,.10);
        return new Pose(pitch,roll,heave,primary*kick,.038*secondary);
    }
    /** Brief suspension loading under the outside foot and the two timed impulses.
     * This is presentation only. It never submits a hit, a projectile or a repair. */
    public static Pose boarding(Pose prior,VehicleBoarding action,float t){
        if(action==null||action.air()||t<=0||t>=action.complete())return prior;
        double contact=spring(t-action.approach()*.49)*.56;
        double breach=spring(t-action.impact())*(1+.36*action.firstEffort(t));
        // Sharp release of the tank latch and the heavier counter-impulse
        // through the hinge. These two loads must not cancel gun recoil.
        if(action.tank()){
            double attempts=(.48+.22*action.firstEffort(t))*spring(t-action.firstPull())
                    +(.78+.27*action.secondEffort(t))*spring(t-action.secondPull());
            // Body weight compresses the near suspension before the hinge releases it.
            contact+=.32*TankHatch.brace(action,t-.16f);
            double heave=action.secondEffort(t);
            breach=(1.26+.19*heave)*breach-(.84+.22*heave)*spring(t-action.stop())+attempts;
        }
        double pull=action.tank()?.58*spring(t-action.secondPull()-.88):spring(t-action.release())*(.58+.25*action.secondEffort(t));
        double scale=action.cab()?1.41:action.kind()==VehicleBoarding.Kind.APC?1.04:.73;
        scale*=1-action.enter(t);
        double pitch=scale*(contact*action.grip().z*.38+breach*action.port().z*.47+pull*.55);
        double roll=scale*action.side()*(contact*1.31+breach*.85-pull);
        double heave=scale*(-contact*.048-breach*.063+.024*pull);
        return new Pose(Math.max(-4.5,Math.min(4.5,prior.pitch+pitch)),Math.max(-4.5,Math.min(4.5,prior.roll-roll)),
                Math.max(-.16,Math.min(.10,prior.heave+heave)),prior.primaryRecoil,prior.secondaryRecoil);
    }
    static double gunLoad(double age){
        if(!Double.isFinite(age)||age<=.28||age>=18)return 0;
        double t=age-.28;
        double tail=1-t/17.72;
        return Math.sin(.55*t)*Math.exp(-.153*t)*tail*tail;
    }
    private VehicleFeedbackMotion(){}
}
