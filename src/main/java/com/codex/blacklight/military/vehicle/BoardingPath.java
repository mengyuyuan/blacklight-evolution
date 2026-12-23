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
        if(b.tank())return (float)(Math.atan2(b.port().x,b.port().z)-Math.atan2(.594,-.437));
        if(b.kind()==Kind.APC)return (float)(Math.atan2(b.port().x,b.port().z-.12069)-Math.atan2(-.16,-.30769));
        return 0;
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

    /** The fingertips of one hand hook the lip. The other palm bears on the
     * raised sight. Both surfaces rotate about the model's actual hinge. */
    public static Vec3 palmSeat(VehicleBoarding b,float t,boolean right) {
        boolean front=right==(b.side()<0);
        double x=b.side()*(front?.101:.132),y=front?.239:.337,z=front?.784:.420;
        float angle=hatchAngle(b,t);
        double c=Math.cos(angle),s=Math.sin(angle);
        return hatch(b,x,y*c-z*s,y*s+z*c-.4123);
    }

    public static Vec3 actor(VehicleBoarding b,float t) {
        int s=b.side();
        var port=b.port();
        float a=b.approach();
        Vec3 brace;
        if(b.tank())brace=hatch(b,s*.79,-.115,.255);
        else if(b.air())brace=port.add(s*.438,-.653,.914);
        else if(b.cab())brace=port.add(s*.475,-.437,-.846);
        else brace=port.add(s*.677,-.177,-.441);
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
        return disarm(b,t,brace);
    }

    private static Vec3 disarm(VehicleBoarding b,float t,Vec3 brace) {
        int s=b.side();
        boolean cab=b.cab();
        float strike=peak(t,b.approach(),b.impact()-.08f,b.stop()+.42f);
        float take=peak(t,b.stop()-.61f,b.wrench()+.77f,b.release()+.09f);
        float yank=peak(t,b.release()-2.56f,b.release()+.8f,b.extract()-.73f);
        float give=ease(t,b.release()-1.27f,b.release()+2.61f);
        float step=ease(t,b.extract()-2.67f,b.extract()+2.24f);
        float force=yank*(1+.19f*b.secondEffort(t));
        var at=brace.add(s*(-.063*strike-(cab?.071:-.018)*take+.071*force-.139*step),
                -.114*strike-(cab?.11:.133)*take+.083*force-.037*give+.098*step,
                .065*strike+(cab?.081:-.024)*take-(cab?.067:.107)*force-.066*give+.289*step);
        if(t<=b.extract())return at;
        float u=t-b.extract(),end=b.complete()-b.extract()-1;
        if(cab){
            // Pull up on the rear pillar, get a knee onto the running
            // board, and enter behind the open door.
            var sill=b.port().add(s*.018,-.028,-.318);
            return at.lerp(sill,ease(u,0,3.57f)).lerp(b.seat(),ease(u,1.81f,end));
        }
        // Lead boot was already in motion while the driver was clear.
        // Duck through the top opening before sliding to the fixed seat.
        // Bring the hips above the opening before the arms catch the load.
        // Keep the last slide to the seat below the rotating gunner's ring.
        float cross=ease(u,0,2.88f);
        double down=.738*ease(u,0,2.97f)+1.254*ease(u,2.96f,5.78f);
        var low=at.lerp(b.port(),cross).add(0,-down,0);
        return low.lerp(b.seat(),ease(u,5.16f,end));
    }

    private static Vec3 cockpit(VehicleBoarding b,float t,Vec3 brace) {
        int s=b.side();
        float pry=b.strain(t),swing=b.heave(t)*(1+.11f*b.firstEffort(t));
        float grab=b.reach(t),tug=b.tug(t)*(1+.15f*b.secondEffort(t)),draw=b.draw(t);
        // Pull from the fixed nose step, ahead of the panel swept by the
        // overhead hinge. Keep the pilot and the attacker on opposite jambs.
        var root=brace.add(s*(-.067*pry+.081*swing-.058*grab+.087*tug+.011*draw),
                -.08*pry+.076*swing-.076*grab+.048*tug+.031*draw,
                -.055*pry+.124*swing-.173*grab-.171*tug-.23*draw);
        if(t<=b.extract())return root;
        // Only after assimilation: duck, lead with one knee, take the
        // weight on the sill, then slide across to the real pilot seat.
        float u=t-b.extract();
        var sill=b.port().add(.073*s,-.394,.031);
        var crossing=root.lerp(sill,ease(u,0,4.84f)).add(0,.074*peak(u,.17f,3.11f,5.59f),0);
        return crossing.lerp(b.controlSeat(),ease(u,2.94f,b.complete()-b.extract()-1));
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
            return arc(crest,brace,(u-.8f)/.20f,b.tank()?.026:.14);
        }
        return arc(ledge,brace,(u-.52f)/.48f,.39);
    }
    private static Vec3 arc(Vec3 a,Vec3 b,float u,double height) {
        u=Mth.clamp(u,0,1);
        // Zero vertical velocity at a plant. Adjacent arcs must not reverse foot speed in one frame.
        float arch=4*u*(1-u);
        return a.lerp(b,ease(u,0,1)).add(0,arch*arch*height,0);
    }
    public static Vec3 driver(VehicleBoarding b,Vec3 seat,float t) {
        if(b.departing()||b.tank())return seat;
        float reach=ease(t,b.impact()+1,b.wrench());
        var p=b.port();
        if(b.air()){
            float lift=b.pull(t),draw=b.draw(t);
            float resist=peak(t,b.wrench()+.42f,b.release()+.27f,b.release()+3.03f);
            var window=p.add(b.side()*(.098+.14*lift+.054*resist+.089*draw),
                    -.612+.047*lift-.056*resist-.044*draw,-.109+.191*lift+.032*draw);
            return seat.lerp(window,reach);
        }
        // Bring the driver to the opening before the throw. Do not
        // stand a seated soldier upright on top of the roof or door.
        int s=b.side();
        boolean cab=b.cab();
        var collar=p.add(s*(cab?-.168:.006),cab?-.103:-.936,cab?-.128:.089);
        Vec3 under=cab?seat:p.add(0,-1.89,0);
        float rise=ease(t,b.impact()+(cab?.45f:1.44f),b.wrench());
        var contact=cab?seat.lerp(collar,rise):
                seat.lerp(under,ease(t,b.approach()-.27f,b.impact()+1.44f)).lerp(collar,rise);
        float lift=b.pull(t);
        var raised=contact.add(s*(cab?.413:.096)*lift,(cab?.137:.857)*lift,
                (cab?-.051:.119)*lift);
        float u=Mth.clamp((t-b.release()+.64f)/(b.extract()-b.release()+.64f),0,1);
        // Keep the direction of travel through the old mid-flight join.
        // Clear the outer plate before gravity takes over. End at the
        // standard, collision-checked dismount point used by the server.
        double launch=u*u*(2.15-1.15*u);
        double x=Mth.lerp(launch,raised.x,s*(cab?2.75:2.95));
        double z=Mth.lerp(cab?ease(u,.35f,1):ease(u,0,.8f),raised.z,p.z+.66);
        double fall=u*u*(cab?1:u);
        double arc=(cab?.38:.66)*u*(1-u);
        double y=Mth.lerp(fall,raised.y,cab?.48:1.06)+arc;
        return new Vec3(x,y,z);
    }

    /** Heading relative to the chassis, in Minecraft entity yaw degrees. */
    public static float yaw(VehicleBoarding b,float t,boolean attacker) {
        float s=b.side();
        if((b.departing()||b.tank())&&!attacker)return 0;
        if(!attacker&&b.air()){
            // Pick the shortest turn before easing. atan2 can straddle the rear of a rotated turret.
            float face=-s*39;
            return face*ease(t,b.impact(),b.wrench())+s*17*b.draw(t);
        }
        if(!attacker)return s*(-(b.cab()?98:126)*ease(t,b.impact(),b.wrench()+.53f)
                +73*ease(t,b.release()-1.31f,b.extract()));
        float begin=s*90;
        switch(b.route()){
            case STERN, TAIL -> begin=0;
            case BOW, NOSE -> begin=s*170;
            case UNDER_GUN -> begin=(float)Math.toDegrees(Math.atan2(b.start().x,-b.start().z));
            default -> {}
        }
        float face=s*(b.roof()?54:b.air()?142:41);
        if(b.tank())face=Mth.wrapDegrees(s*105-(float)Math.toDegrees(hatchYaw(b)));
        float yaw=Mth.rotLerp(ease(t,0,b.approach()),begin,face);
        yaw=Mth.rotLerp(b.handPlant(t),yaw,s*(b.route()==Route.NOSE?180:90));
        if(b.departing()&&t>=b.leapAt()){
            var d=actor(b,b.leapAt()+b.leapLength()).subtract(actor(b,b.leapAt()));
            float outward=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
            return Mth.rotLerp(ease(b.leapPhase(t),.12f,.72f),yaw,outward);
        }
        if(b.tank()){
            // Unwind toward the front of the *turret*. Only turn toward
            // the controls after the shoulders have gone through the ring.
            float settle=ease(t,b.stop()+.38f,b.entryStart()+4.35f);
            float load=4*TankHatch.brace(b,t)-6*TankHatch.tension(b,t);
            yaw+=s*(load+4*ease(t,b.impact()-.55f,b.stop()+.16f)-109*settle);
            return Mth.rotLerp(ease(t,b.entryStart()+7,b.release()),yaw,0);
        }
        if(b.air()) {
            float duck=ease(t,b.extract(),b.extract()+4.55f);
            yaw+=s*(4*b.strain(t)-9*b.heave(t)+5*b.reach(t)-6*b.tug(t)-8*b.draw(t)-51*duck);
            return Mth.rotLerp(ease(t,b.extract()+3.6f,b.complete()-1),yaw,0);
        }
        yaw+=s*(5*b.strain(t)-6*b.heave(t)+4*b.reach(t)-46*ease(t,b.release()-1.07f,b.release()+2.92f)
                +(b.cab()?61:28)*ease(t,b.extract()-2.52f,b.extract()+2.14f));
        return Mth.rotLerp(ease(t,b.extract()+1.62f,b.complete()-1),yaw,0);
    }
}
