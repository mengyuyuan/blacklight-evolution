package com.codex.blacklight.military.vehicle;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;

/** Authored paths for our vehicle meshes. The client and server move the original two riders. */
public final class BoardingPath {
    private BoardingPath() {}

    /** The hatch centre rotates with the turret. Its offset from the vertical spindle
     * is fixed, so recover the hinge direction without sending another angle. */
    public static float hatchYaw(VehicleBoarding b) {
        return b.tank()?(float)(Math.atan2(b.port().x,b.port().z)-Math.atan2(.594,-.437)):0;
    }
    public static Vec3 hatch(VehicleBoarding b,double x,double y,double z) {
        return b.port().add(new Vec3(x,y,z).yRot(hatchYaw(b)));
    }
    public static float hatchAngle(VehicleBoarding b,float t) {
        return -b.open(t)*(b.tank()?2.04f:1.78f);
    }
    public static Vec3 catchBar(VehicleBoarding b,float t) {
        float angle=hatchAngle(b,t);
        double c=Math.cos(angle),s=Math.sin(angle);
        return hatch(b,0,.18*c-.69*s,.18*s+.69*c-.4123);
    }

    public static Vec3 actor(VehicleBoarding b,float t) {
        int s=b.side();
        var port=b.port();
        float a=b.approach();
        var brace=port.add(s*(b.roof()?.86:b.cab()?.64:.67),b.roof()?-.17:b.cab()?-.56:-.57,
                b.roof()?-.37:b.cab()?-.51:.63);
        if(b.tank())brace=hatch(b,s*.79,-.115,.255);
        if (b.departing() && t>=b.leapAt()) {
            var grip=approach(b,b.leapAt()/a,brace);
            float u=b.leapPhase(t);
            int side=b.side();
            // Push away from the current surface. An actor already past the tail exits sideways.
            var end=grip.z < -3.15 ? new Vec3(grip.x+side*1.47,grip.y+.38,-8.9)
                    : grip.z>3.04 ? new Vec3(grip.x+side*1.47,grip.y+.32,8.05)
                    : new Vec3(side*7.83,grip.y+.27,grip.z+.52);
            // Compress for the first two frames, then let the feet leave the rail.
            double push=Mth.clamp((u-.12)/.88,0,1);
            double travel=push*(1.24-.24*push);
            return grip.lerp(end,travel).add(0,3.06*push*(1-push)-.13*pulse(u,.12f,.12f),0);
        }
        if (t<a) return approach(b,t/a,brace);
        if(b.tank())return TankHatch.rider(b,t,brace);
        if(b.air())return cockpit(b,t,brace);
        double drop=.21*pulse(t,b.impact()+1,3)+.12*pulse(t,b.wrench(),3);
        float lift=ease(t,b.wrench()-1,b.release());
        float twist=ease(t,b.release()-1,b.extract());
        var press=brace.add(-s*(drop*.72-.04*lift),-drop+.19*lift,-.12*lift-.1*twist);
        if(b.air())press=press.add(s*.25*lift,.02*lift,-.23*twist);
        if (t<b.extract()) return press;
        float enter=b.enter(t);
        var rim=port.add(0,b.roof()?.24:-.17,0);
        if(enter<.44f)return press.lerp(rim,ease(enter,0,.44f));
        // For armoured hulls first drop through the hatch, then slide below the roof into the driver's seat.
        if(b.roof()) {
            var inside=port.add(0,-1.78,0);
            if(enter<.83f)return rim.lerp(inside,ease(enter,.44f,.83f));
            return inside.lerp(b.seat(),ease(enter,.83f,1));
        }
        return rim.lerp(b.seat(),ease(enter,.44f,1));
    }
    private static Vec3 cockpit(VehicleBoarding b,float t,Vec3 brace) {
        int s=b.side();
        float strain=b.strain(t), heave=b.heave(t), reach=b.reach(t), tug=b.tug(t);
        float draw=b.draw(t);
        float recoil=peak(t,b.stop()+.06f,b.stop()+.98f,b.wrench());
        // The leg swings away when the latch lets go and hooks back over the sill.
        var root=brace.add(s*(-.15*strain+.224*heave-.087*recoil-.16*reach+.152*tug+.11*draw),
                -.07*peak(t,b.approach(),b.approach()+.94f,b.impact()-1.15f)-.14*strain+.095*heave-.045*reach+.12*tug+.14*draw,
                -.19*heave-.17*reach-.12*draw);
        if(t<b.extract())return root;
        float u=(t-b.extract())/(b.complete()-b.extract()-1);
        var sill=b.port().add(.02*s,-.29,.21);
        var carry=root.lerp(sill,ease(u,0,.53f)).lerp(b.controlSeat(),ease(u,.30f,1));
        return carry.add(0,.18*peak(u,0,.39f,.93f),0);
    }

    private static Vec3 approach(VehicleBoarding b,float u,Vec3 brace) {
        int s=b.side();
        var g=b.grip();
        var from=b.start();
        if (b.route()==Route.TOP) {
            var over=new Vec3(1.03*s,b.cab()?3.34:3.06,1.32);
            return arc(from,b.cab()?over:brace,u,.29).lerp(brace,ease(u,.54f,1));
        }
        if (b.air()) {
            // The tail boom and roof feed the same side rail, clear of the rotor plane.
            // Keep the head outside the nose fairing, tailplane or spar. Contact is at the hands.
            var hang=b.route()==Route.NOSE?g.add(0,-1.55,.58):g.add(.56*s,-1.55,0);
            var step=new Vec3(2.08*s,1.78,1.68);
            // Outboard pods occupy y=1.1..1.8 and z=.55..2.08. Round their front or vault the spar.
            if(b.route()==Route.COCKPIT){
                var front=new Vec3(2.01*s,.46,2.62);
                return u<.46f?arc(from,front,u/.46f,.08):arc(front,brace,(u-.46f)/.54f,.19);
            }
            float grab=b.route()==Route.TAIL?.24f:.38f;
            if(u<grab){
                if(b.route()==Route.ROOF){
                    var edge=new Vec3(1.88*s,Math.max(2.87,from.y-.33),g.z);
                    float v=u/grab;
                    return v<.48f?arc(from,edge,v/.48f,.035):arc(edge,hang,(v-.48f)/.52f,.07);
                }
                return arc(from,hang,u/grab,.16);
            }
            float v=(u-grab)/(1-grab);
            if(b.route()==Route.NOSE){
                var outside=new Vec3(1.88*s,.29,4.02);
                if(v<.34f)return arc(hang,outside,v/.34f,.11);
                hang=outside;v=(v-.34f)/.66f;
                step=new Vec3(1.97*s,.41,3.12);
            }
            if(b.route()==Route.ROOF)step=new Vec3(1.98*s,1.85,1.63);
            if(b.route()==Route.TAIL&&v<.38f)return arc(hang,new Vec3(1.96*s,.82,-1.66),v/.38f,.27);
            if(b.route()==Route.TAIL){hang=new Vec3(1.96*s,.82,-1.66);v=(v-.38f)/.62f;}
            if(b.route()!=Route.NOSE&&v<.39f){
                var heel=new Vec3(s*(b.route()==Route.WING?3.19:2.05),1.8,.43);
                return arc(hang,heel,v/.39f,.20);
            }
            if(b.route()!=Route.NOSE){
                hang=new Vec3(s*(b.route()==Route.WING?3.19:2.05),1.8,.43);
                v=(v-.39f)/.61f;
            }
            var point=v<.45f?arc(hang,step,v/.45f,.10):arc(step,brace,(v-.45f)/.55f,.13);
            return point.add(0,.082*Math.sin(v*4*Math.PI),0);
        }
        if (b.cab()) {
            // Round the bumper instead of passing through the bonnet or covered cargo bed.
            var rail=new Vec3(1.89*s,.26,clamp(from.z,-3.96,3.95));
            if(u<.40f)return arc(from,rail,u/.40f,.22);
            return arc(rail,brace,(u-.40f)/.60f,.34);
        }
        double out=b.kind()==Kind.TANK?2.04:1.68;
        boolean low=b.route()==Route.UNDER_GUN;
        var handhold=g.add(b.route()==Route.FLANK?.26*s:0,-1.29,0);
        if (u<.23f)return arc(from,handhold,u/.23f,.24);
        // Shoulder stays low beside the gun until the outside track is under the planted foot.
        var ledge=new Vec3(s*(out-.33),low?1.17:1.59,clamp(g.z,-2.61,2.61));
        if(u<.52f)return arc(handhold,ledge,(u-.23f)/.29f,low?.04:.18);
        if(b.side()*b.port().x<-.25) {
            var crest=new Vec3(s*.83,3.16,b.port().z-.17);
            if(u<.8f)return arc(ledge,crest,(u-.52f)/.28f,.26);
            return arc(crest,brace,(u-.8f)/.20f,.14);
        }
        return arc(ledge,brace,(u-.52f)/.48f,.39);
    }
    private static Vec3 arc(Vec3 a,Vec3 b,float u,double height) {
        u=Mth.clamp(u,0,1);
        return a.lerp(b,ease(u,0,1)).add(0,4*u*(1-u)*height,0);
    }
    public static Vec3 driver(VehicleBoarding b,Vec3 seat,float t) {
        if(b.departing()||b.tank())return seat;
        float reach=ease(t,b.impact()+1,b.wrench());
        var p=b.port();
        if(b.air()){
            float draw=b.draw(t),strain=peak(t,b.wrench()+.65f,b.release()+.24f,b.release()+2.88f);
            var window=p.add(b.side()*(-.23+.18*b.pull(t)+.076*strain+.15*draw),-.63-.084*b.pull(t)-.09*draw,
                    .185+.104*b.pull(t)+.11*draw);
            return seat.lerp(window,reach);
        }
        var grabbed=p.add(0,b.roof()?-1.13:-.45,.04);
        var lifted=p.add(b.side()*.17,b.roof()?.04:b.air()?-.22:.15,b.air()?-.04:.13);
        var contact=b.roof()?seat.lerp(p.add(0,-1.96,0),ease(reach,0,.46f))
                .lerp(grabbed,ease(reach,.46f,1)):seat.lerp(grabbed,reach);
        if(t<b.release())return contact.lerp(lifted,b.pull(t));
        // Clear the attacker's rear shoulder; the server releases to a validated real exit.
        float v=(t-b.release())/(b.extract()-b.release());
        var out=new Vec3(b.side()*(b.cab()?2.74:b.kind()==Kind.TANK?3.3:2.95),
                b.roof()?1.06:.48,p.z+.66);
        // Hold height over the armour during the first half of the throw.
        var mid=new Vec3(b.side()*(b.roof()?1.96:2.24),b.roof()?p.y+.21:1.72,p.z+.74);
        if (v<.56f)return arc(lifted,mid,v/.56f,.28);
        return arc(mid,out,(v-.56f)/.44f,.17);
    }
    /** Heading relative to the chassis, in Minecraft entity yaw degrees. */
    public static float yaw(VehicleBoarding b,float t,boolean attacker) {
        float s=b.side();
        if((b.departing()||b.tank())&&!attacker)return 0;
        if(!attacker&&b.air()){
            // Pick the shortest turn before easing. atan2 can straddle the rear of a rotated turret.
            float face=Mth.wrapDegrees(s*-67-(float)Math.toDegrees(hatchYaw(b)));
            return face*ease(t,b.impact(),b.wrench())+s*17*b.draw(t);
        }
        if(!attacker)return s*(-54*ease(t,b.impact(),b.wrench())-88*ease(t,b.wrench(),b.extract()));
        float begin=s*90;
        switch(b.route()){
            case STERN, TAIL -> begin=0;
            case BOW, NOSE -> begin=s*170;
            case UNDER_GUN -> begin=(float)Math.toDegrees(Math.atan2(b.start().x,-b.start().z));
            default -> {}
        }
        float face=s*(b.roof()?66:b.air()?132:57);
        if(b.tank())face=Mth.wrapDegrees(s*105-(float)Math.toDegrees(hatchYaw(b)));
        float yaw=Mth.rotLerp(ease(t,0,b.approach()),begin,face);
        yaw=Mth.rotLerp(b.handPlant(t),yaw,s*(b.route()==Route.NOSE?180:90));
        if(b.departing()&&t>=b.leapAt()){
            var d=actor(b,b.leapAt()+b.leapLength()).subtract(actor(b,b.leapAt()));
            float outward=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
            return Mth.rotLerp(ease(b.leapPhase(t),.12f,.72f),yaw,outward);
        }
        if(b.tank()){
            yaw+=s*(4*TankHatch.brace(b,t)-8*TankHatch.tension(b,t)-23*b.heave(t));
            return Mth.rotLerp(ease(TankHatch.descent(b,t),.15f,.86f),yaw,0);
        }
        if(b.air()) {
            yaw+=s*(8*b.strain(t)-23*b.heave(t)-13*b.draw(t)+12*b.reach(t)-6*b.tug(t));
            return Mth.rotLerp(ease(t,b.extract()-.16f,b.complete()-1),yaw,0);
        }
        yaw+=s*(12*pulse(t,b.impact()-2,3)-11*pulse(t,b.impact()+2,3)-49*ease(t,b.release()-2,b.extract()));
        return Mth.rotLerp(ease(t,b.extract(),b.complete()-2),yaw,0);
    }
}
