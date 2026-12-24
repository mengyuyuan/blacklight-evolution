package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;

/** Contact points on the stationary vehicle shell, in chassis space. The feet,
 * hands, camera and server reach test all use the same side of the same plate. */
public final class GroundRail {
    private GroundRail() {}

    /** The free-running preview has no rail stop. The tank passes the rail on
     * the way to the hatch; only the other ground vehicles pause on this rail. */
    public static boolean live(VehicleBoarding b){
        return !b.air()&&(b.awaitingTakeover()||b.pulls()>0||!b.tank()&&b.paused()!=0);
    }
    public static int at(VehicleBoarding b){return Math.max(1,Math.round(.25f*b.approach()));}
    public static float weight(VehicleBoarding b,float t){
        if(!live(b))return 0;
        float at=at(b);
        return ease(t,0,at)*(1-ease(t,at+.08f,Math.min(at+2.3f,b.approach()*.55f)));
    }
    public static boolean end(VehicleBoarding b){
        return switch(b.route()){
            case BOW -> true;
            // A truck can also have been approached at the side of its cargo bed.
            case STERN -> !b.cab()||Math.abs(b.start().z)*1.45>Math.abs(b.start().x)*3.75;
            case UNDER_GUN -> Math.abs(b.start().z)>2*Math.abs(b.start().x);
            default -> false;
        };
    }
    public static float facing(VehicleBoarding b){
        if(b.route()==Route.TOP&&b.start().horizontalDistanceSqr()>.04)
            return (float)Math.toDegrees(Math.atan2(b.start().x,-b.start().z));
        if(end(b))return b.start().z>0?b.side()*180:0;
        return b.side()*90;
    }

    /** Measured deck and bumper positions, independent of turret rotation.
     * Keep both palms inside the ends of the rail, including at a corner. */
    public static Vec3 point(VehicleBoarding b){
        if(!live(b))return b.grip();
        if(b.route()==Route.TOP){
            var at=feet(b);
            return at.add(new Vec3(0,.072,.63).yRot((float)Math.toRadians(-facing(b))));
        }
        if(end(b)){
            double limit=b.cab()?.92:b.tank()?1.48:1.12;
            boolean front=b.start().z>0;
            double z=front?(b.cab()?3.71:b.tank()?3.8:3.33):-(b.cab()?3.67:b.tank()?3.75:3.49);
            return new Vec3(clamp(b.start().x,-limit,limit),front?1.49:1.58,z);
        }
        double z=b.start().z;
        if(b.cab()){
            if(z>=1.15)return new Vec3(b.side()*1.24,1.76,clamp(z,1.56,2.64));
            return new Vec3(b.side()*1.32,1.62,clamp(z,-3.18,.68));
        }
        double stop=b.tank()?3.38:2.89;
        return new Vec3(b.side()*(b.tank()?1.99:1.63),1.58,clamp(z,-stop,stop));
    }
    public static Vec3 feet(VehicleBoarding b){
        if(b.route()==Route.TOP){
            // Stay on the plate the player came down on. Do not bury the
            // pelvis in the turret or leave it hovering above the canvas.
            var from=b.start();
            double w=b.cab()?1.02:b.tank()?1.61:1.31;
            double z=b.cab()?3.12:b.tank()?3.28:2.78;
            return new Vec3(clamp(from.x,-w,w),clamp(from.y,1.86,b.cab()?3.7:b.tank()?3.4:3.3),clamp(from.z,-z,z));
        }
        var g=point(b);
        return end(b)?g.add(0,-1.306,Math.copySign(.638,g.z)):g.add(.607*b.side(),-1.306,0);
    }

    /** Find the nearest shoulder-width opening beside a traversed barrel. Keep
     * the rider below the muzzle until the boots have moved clear of its line. */
    private static double station(VehicleBoarding b,double x,double z){
        if(!b.tank())return z;
        float a=BoardingPath.hatchYaw(b);
        double c=Math.cos(a),s=Math.sin(a);
        if(x*s+z*c<1.25||Math.abs(x*c-z*s)>=1.07)return z;
        double best=z,distance=Double.POSITIVE_INFINITY;
        for(int side=-1;side<=1;side+=2){
            if(Math.abs(s)<.0001)continue;
            double candidate=(x*c+side*1.12)/s;
            if(Math.abs(candidate)<=2.92&&Math.abs(candidate-z)<distance){
                best=candidate;distance=Math.abs(candidate-z);
            }
        }
        return best;
    }

    static Vec3 approach(VehicleBoarding b,float u,Vec3 brace){
        int side=b.side();
        var rail=feet(b);
        float grab=at(b)/(float)b.approach();
        if(u<=grab)return BoardingPath.arc(b.start(),rail,u/grab,b.route()==Route.TOP?.035:.09);
        float v=(u-grab)/(1-grab);
        if(b.route()==Route.TOP){
            if(!b.cab())return BoardingPath.arc(rail,brace,v,.29);
            var edge=new Vec3(side*1.99,Math.max(3.55,rail.y),1.41);
            return v<.56f?BoardingPath.arc(rail,edge,v/.56f,.24)
                    :BoardingPath.arc(edge,brace,(v-.56f)/.44f,.03);
        }
        double outer=b.cab()?1.98:b.tank()?2.59:2.23;
        if(end(b)){
            // Never join the end plate and flank with a diagonal through the hull.
            var corner=new Vec3(side*outer,rail.y+.057,rail.z);
            float turn=b.cab()?.32f:.275f;
            if(v<turn)return BoardingPath.arc(rail,corner,v/turn,.048);
            v=(v-turn)/(1-turn);
            rail=corner;
        }
        if(b.cab())return BoardingPath.arc(rail,brace,v,.23);
        double z=station(b,side*outer,clamp(rail.z,-2.65,2.65));
        double deck=b.tank()?1.98:2.10;
        // Move the hips past the barrel before rising. Only commit the
        // shoulders inboard once the shins can clear the track guards.
        double along=ease(v,0,.36f);
        double up=b.tank()?ease(v,.32f,.58f):ease(v,.095f,.55f);
        double crest=ease(v,b.tank()?.51f:.39f,.78f);
        double over=ease(v,b.tank()?.55f:.48f,1);
        double y=rail.y+(deck-rail.y)*up+(brace.y-deck)*crest+.24*peak(v,.47f,.76f,1);
        double x=rail.x+(side*outer-rail.x)*along;
        double station=rail.z+(z-rail.z)*along;
        return new Vec3(x+(brace.x-x)*over,y,station+(brace.z-station)*over);
    }
}
