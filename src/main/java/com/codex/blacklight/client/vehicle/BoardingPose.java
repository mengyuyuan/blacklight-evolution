package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.BoneTransform;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.GroundRail;
import com.codex.blacklight.military.vehicle.TankHatch;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Quaternionf;

/** Native joints, vanilla skins and actual infantry share the same asymmetric contact beats. */
public final class BoardingPose {
    public record Pose(float pitch,float twist,float roll,float look,float right,float left,
                       float rightSpread,float leftSpread,float rightHip,float leftHip,
                       float rightKnee,float leftKnee,float elbow,float drop,float rightYaw,float leftYaw) {}
    private BoardingPose() {}
    public static VehicleBoarding action(Entity rider){
        if(rider==null)return null;
        var host=rider.getVehicle();
        var b=host instanceof MilitaryVehicle v?v.boarding():
                host instanceof BlackwatchHelicopter c?c.pilot().hijack().boarding():null;
        return b!=null&&(b.actor(rider.getUUID())||b.driver(rider.getUUID()))?b:null;
    }
    public static boolean attacking(Entity rider){
        var b=action(rider);
        return b!=null&&b.actor(rider.getUUID());
    }
    public static float heading(Entity rider,VehicleBoarding b,float partial) {
        var host=rider.getVehicle();
        return -Mth.rotLerp(partial,host.yRotO,host.getYRot())+
                BoardingPath.yaw(b,b.time(rider.level().getGameTime(),partial),b.actor(rider.getUUID()));
    }
    public static Pose sample(VehicleBoarding b,float t,boolean attacker) {
        return sample(b,t,attacker,false);
    }
    private static Pose sample(VehicleBoarding b,float t,boolean attacker,boolean nativeGrip) {
        int s=b.side();
        if(b.departing()){
            if(!attacker)t=0;
            else if(t>=b.leapAt()){
                float u=b.leapPhase(t);
                float coil=pulse(u,.14f,.17f),kick=pulse(u,.37f,.31f),glide=ease(u,.29f,.85f);
                float catchArm=1-ease(u,.04f,.32f);
                return new Pose(.34f+.36f*coil-.48f*kick+.16f*glide,s*(.14f+.42f*kick),s*(.22f*kick-.15f*glide),
                    -.26f+.19f*kick,-1.87f*catchArm+.74f*kick-.51f*glide,-1.77f*catchArm+.59f*kick-.45f*glide,
                    .25f+.72f*glide,-.26f-.94f*glide,
                    -.47f-.52f*coil+s*.69f*kick,-.47f-.52f*coil-s*.69f*kick,
                    .61f+.53f*coil+s*.31f*kick,.61f+.53f*coil-s*.31f*kick,
                    -.17f-.31f*coil,0,-.13f,.13f);
            }
        }
        if(!attacker)return b.absorbs()?operator(b,t):passenger(b,t);
        if(t>=b.approach()&&!b.departing()){
            var stance=attackStance(b,t);
            return nativeGrip?stance:contact(b,t,stance);
        }

        float u=Math.min(1,t/b.approach());
        float climb=1-ease(u,.60f,1);
        float reach=pulse(u,.23f,.32f);
        float heave=pulse(u,.57f,.32f);
        float palm=(float)Math.sin(u*(b.route()==Route.TAIL?6:3)*Math.PI)*climb;
        float crouch=pulse(u,.91f,.21f);
        float low=b.route()==Route.UNDER_GUN?heave:0;
        float rear=b.route()==Route.STERN||b.route()==Route.TAIL?1:0;
        float overhead=b.roof()?1:0;
        float planted=b.air()?b.handPlant(t):0;
        float pitch=Mth.lerp(planted,.22f+.24f*overhead+.27f*heave+.32f*low+.23f*crouch,.085f);
        float twist=Mth.lerp(planted,s*.17f*palm,s*.025f);
        float roll=Mth.lerp(planted,s*(.13f+.21f*reach+.16f*heave),s*.04f);
        float look=Mth.lerp(planted,.23f*overhead-.48f*reach+.27f*heave,-.25f);
        float rest=-1.42f+.73f*overhead;
        float strong=Mth.lerp(climb,rest,-1.8f-1.03f*reach+.48f*palm+.59f*heave);
        float support=Mth.lerp(climb,rest-.06f,-1.78f-.83f*reach-.52f*palm);
        float knee=-.81f-.33f*overhead-.48f*heave-.16f*rear*reach;
        float trail=.29f+.52f*climb;
        boolean right=s<0;
        var climbPose=new Pose(pitch,twist,roll,look,
                right?strong:support,right?support:strong,right?.15f:.21f,right?-.21f:-.15f,
                right?knee:trail,right?trail:knee,(right?1.04f:.38f)+.31f*heave,
                (right?.38f:1.04f)+.18f*reach,-.17f,0,twist*.52f-.09f,twist*.52f+.09f);
        float rail=GroundRail.weight(b,t);
        if(rail>0)climbPose=blend(climbPose,railStance(b),rail);
        // Finish the vault already reaching for the lock. Solve the wrists
        // once after blending so neither hand teleports on the landing frame.
        if(!b.departing()&&t>b.approach()-2.6f){
            var next=attackStance(b,t);
            float d=ease(t,b.approach()-2.6f,b.approach());
            climbPose=blend(climbPose,next,d);
        }
        if(nativeGrip&&(rail>0||(b.tank()?u>=.67f:t>b.approach()-1.97f)))return climbPose;
        return contact(b,t,climbPose);
    }

    /** A hanging rider looks into the plate with two feet against it, not
     * a suspended running stride. A rider on the roof crouches on the deck. */
    private static Pose railStance(VehicleBoarding b){
        int side=b.side();
        boolean lead=side<0;
        if(b.route()==Route.TOP)return new Pose(1.22f,.013f*side,.012f*side,.75f,
                -.28f,-.31f,.11f,-.11f,lead?-1.54f:-1.46f,lead?-1.46f:-1.54f,
                lead?1.68f:1.86f,lead?1.86f:1.68f,-.24f,5.66f,-.08f,.08f);
        return new Pose(.124f,.013f*side,.016f*side,-.18f,
                -1.74f,-1.71f,.13f,-.13f,lead?-1.34f:-1.01f,lead?-1.01f:-1.34f,
                lead?.815f:.368f,lead?.368f:.815f,-.22f,0,-.07f,.07f);
    }

    private static Pose blend(Pose a,Pose b,float k) {
        return new Pose(Mth.lerp(k,a.pitch,b.pitch),Mth.lerp(k,a.twist,b.twist),
                Mth.lerp(k,a.roll,b.roll),Mth.lerp(k,a.look,b.look),
                Mth.lerp(k,a.right,b.right),Mth.lerp(k,a.left,b.left),
                Mth.lerp(k,a.rightSpread,b.rightSpread),Mth.lerp(k,a.leftSpread,b.leftSpread),
                Mth.lerp(k,a.rightHip,b.rightHip),Mth.lerp(k,a.leftHip,b.leftHip),
                Mth.lerp(k,a.rightKnee,b.rightKnee),Mth.lerp(k,a.leftKnee,b.leftKnee),
                Mth.lerp(k,a.elbow,b.elbow),Mth.lerp(k,a.drop,b.drop),
                Mth.lerp(k,a.rightYaw,b.rightYaw),Mth.lerp(k,a.leftYaw,b.leftYaw));
    }

    /** The pilot resists outside the canopy. A tank driver remains seated below the armour. */
    private static Pose operator(VehicleBoarding b,float t) {
        if(b.tank())return new Pose(0,0,0,0,-1.05f,-1.05f,0,0,-1.57f,-1.57f,0,0,0,5,0,0);
        int s=b.side();
        float warning=ease(t,b.approach()*.53f,b.impact());
        float startle=peak(t,b.impact(),b.impact()+1.08f,b.wrench()-.06f);
        float hold=ease(t,b.impact()+1,b.wrench());
        float resist=peak(t,b.wrench()-.56f,b.release()-.19f,b.release()+2.72f);
        float draw=b.draw(t);
        float elbow=-.37f-.58f*hold+.16f*resist;
        return new Pose(-.41f*startle-.23f*hold-.11f*resist+.172f*draw+.062f*b.tug(t),
                s*(.21f*warning-.41f*resist+.31f*draw),s*(.14f*startle-.2f*hold+.14f*draw),
                -.46f*startle-.31f*hold+.93f*draw+.21f*b.tug(t-.45f),
                -1.05f-.68f*warning-.37f*resist+1.28f*draw,-1.05f-.44f*warning-.52f*hold+.8f*draw,
                .11f+.39f*resist+.08f*hold,-.17f-.39f*startle-.17f*hold,
                -1.57f+.93f*hold,-1.57f+.65f*hold,
                .46f*hold,.66f*hold,elbow,0,-.15f+.25f*hold,.15f-.32f*hold);
    }

    /** Three uninterrupted pulls. Do not re-grab between efforts. Offset hip,
     * shoulders and neck slightly so the elbow takes the shock before the head. */
    private static Pose pry(VehicleBoarding b,float t){
        int s=b.side();
        boolean right=s<0;
        float press=TankHatch.brace(b,t),lift=TankHatch.tension(b,t);
        float kick=TankHatch.recoil(b,t),drive=TankHatch.drive(b,t);
        float e=b.entryStart(),hit=b.impact(),stop=b.stop();
        float land=1-ease(t,b.approach(),b.approach()+1.74f);
        float open=ease(t,hit-.84f,stop+.43f);
        float turn=ease(t,stop+.36f,e+4.18f);
        float carry=peak(t,hit-.55f,stop+.26f,e+3.62f);
        float over=peak(t,stop-.09f,e+.41f,e+4.53f);
        float settle=ease(t,e+3.59f,e+7.54f);
        float sit=ease(t,e+7.11f,b.release());
        // The legs lead the break. Lift the chest once, stay over the
        // feet and look into the opening during the change of support.
        float pitch=1.154f+.26f*land+.185f*press-.161f*lift+.062f*kick
                -.084f*drive-.988f*open+.413f*turn+.174f*over-.314f*settle;
        float twist=s*(.066f-.155f*press+.071f*lift+.248f*carry-.17f*over-.066f*turn);
        float roll=s*(.03f-.052f*press+.021f*lift+.088f*carry-.168f*over-.03f*turn);
        float look=.316f+.109f*TankHatch.brace(b,t-.37f)-.16f*TankHatch.tension(b,t-.32f)
                -.228f*ease(t,hit-.31f,stop+.84f)+.284f*ease(t,stop+.71f,e+2.38f)-.285f*settle;
        // The near arm leaves the free edge first. The pushing arm
        // finishes on the far side of the sight and comes back to the rim.
        float fling=peak(t,hit-.04f,stop+.12f,e+2.65f);
        float shove=peak(t,hit-.14f,hit+1.96f,stop+1.52f);
        // The lock yields before the shoulder can stop. Let the trailing elbow
        // follow through and catch it with the torso as the panel hits its stop.
        float rebound=peak(t,stop-.23f,stop+.96f,e+.44f)*(1+.32f*b.secondEffort(t));
        twist-=s*.079f*rebound;
        roll+=s*.058f*rebound;
        float lead=-.56f-1.02f*shove-.32f*over+.07f*turn-.57f*settle+.14f*rebound;
        float other=-.73f-1.09f*fling-.07f*over+.36f*turn-.83f*settle-.236f*rebound;
        // The two boots touch different plates. Fold the near knee first,
        // then take the trailing foot off its support while pivoting.
        var delta=BoardingPath.actor(b,Mth.clamp(t,b.approach(),stop)).subtract(b.port())
                .yRot(-BoardingPath.hatchYaw(b));
        double x=s*delta.x,height=.703125+delta.y;
        var foot=plant(x-(s<0?.92:.443),height);
        var brace=plant(x-(s<0?.54:.63),height+(s<0?0:.184));
        float extend=ease(t,stop-1.51f,stop+.03f);
        float step=ease(t,hit-.38f,stop+.38f);
        float through=ease(t,stop+.68f,e+3.89f);
        float trail=peak(t,stop+.28f,e+1.34f,e+5.07f);
        float knee=Mth.lerp(step,brace.hip(),-.82f-.51f*over)*(1-through);
        float leadBend=Mth.lerp(step,brace.knee(),1.07f+.21f*over)*(1-through);
        float heel=Mth.lerp(extend,foot.hip(),0)-.63f*trail;
        float bend=Mth.lerp(extend,foot.knee(),0)+1.24f*trail;
        float up=1-sit;
        return new Pose(pitch*up,twist*up,roll*up,look*up,
                Mth.lerp(sit,right?lead:other,-1.05f),Mth.lerp(sit,right?other:lead,-1.05f),
                up*(.17f+.12f*over),-up*(.17f+.12f*over),
                Mth.lerp(sit,right?knee:heel,-1.57f),Mth.lerp(sit,right?heel:knee,-1.57f),
                up*(right?leadBend:bend),up*(right?bend:leadBend),
                up*(-.16f-.22f*press-.147f*carry-.12f*over),5*sit,
                up*Mth.lerp(fling,twist*.44f-.09f,right?.25f:.23f),
                up*Mth.lerp(fling,twist*.44f+.09f,right?-.23f:-.25f));
    }

    private record Plant(float hip,float knee) {}
    /** Solve a two-segment leg to the leading edge of the block boot.
     * The toe is 2 pixels ahead of the shin, each segment is 6 pixels long. */
    private static Plant plant(double distance,double down){
        final double shank=6*.9375/16,toe=2*.9375/16,sole=Math.hypot(shank,toe);
        double advance=distance+toe;
        double cosine=(down*down+advance*advance-shank*shank-sole*sole)/(2*shank*sole);
        double flex=Math.acos(Mth.clamp(cosine,-1,1));
        double hip=-Math.atan2(advance,down)-Math.atan2(sole*Math.sin(flex),shank+sole*Math.cos(flex));
        return new Plant((float)hip,(float)(flex+Math.atan2(toe,shank)));
    }

    private static Pose attackStance(VehicleBoarding b,float t) {
        if(b.tank())return pry(b,t);
        if(!b.air())return wrench(b,t);
        int s=b.side();
        boolean right=s<0;
        float strain=b.strain(t),swing=b.heave(t),reach=b.reach(t);
        float grab=ease(t,b.stop()-.69f,b.wrench());
        float tug=b.tug(t)*(1+.16f*b.secondEffort(t));
        float draw=b.draw(t);
        float u=t-b.extract(),duck=peak(u,-.14f,3.48f,8.27f);
        float sit=ease(u,4.47f,b.complete()-b.extract()-1),up=1-sit;
        // Drop the outside shoulder under the canopy, then pull the trailing leg through.
        float cross=peak(u,2.71f,4.63f,6.65f);
        // The front hand hooks the fixed rail. The opposite arm prises the
        // panel up, reaches rearward, and pulls the pilot onto the sill.
        float pitch=.272f+.262f*strain-.185f*swing+.251f*reach-.175f*tug+.04f*draw+.58f*duck+.115f*cross;
        float twist=s*(.063f+.145f*strain-.19f*swing+.176f*reach-.172f*tug+.135f*duck);
        float roll=s*(.051f-.069f*strain+.094f*swing+.052f*reach-.098f*tug-.10f*duck-.146f*cross);
        float look=.074f+.11f*strain-.21f*b.heave(t-.23f)+.12f*reach-.136f*tug+.155f*duck;
        float front=-1.63f+.14f*strain-.17f*swing+.336f*grab+.34f*draw+.18f*duck;
        float rear=-1.29f+.22f*strain-1.41f*b.heave(t-.17f)-.43f*grab+.32f*draw+.26f*duck;
        var root=BoardingPath.actor(b,Mth.clamp(t,b.approach(),b.extract()));
        double down=root.y+.703125-.664;
        var foot=plant(.056+s*(root.x-b.side()*1.858)*.65,down);
        var brace=plant(.165+s*(root.x-b.side()*1.858)*.62,down);
        float hook=ease(u,-.07f,3.94f),trail=ease(u,1.53f,5.76f);
        float hip=Mth.lerp(trail,foot.hip(),-1.56f)-.195f*cross;
        float lead=Mth.lerp(hook,brace.hip(),-1.75f);
        float knee=Mth.lerp(trail,foot.knee(),1.26f)+.23f*cross;
        float bend=Mth.lerp(hook,brace.knee(),.908f);
        return new Pose(up*pitch,up*twist,up*roll,up*look,
                Mth.lerp(sit,right?front:rear,-1.05f),Mth.lerp(sit,right?rear:front,-1.05f),
                up*(right?.16f:.24f),-up*(right?.24f:.16f),
                Mth.lerp(sit,right?hip:lead,-1.57f),Mth.lerp(sit,right?lead:hip,-1.57f),
                up*(right?knee:bend),up*(right?bend:knee),
                up*(-.29f-.28f*swing-.25f*draw),0,up*(twist*.45f-.13f),up*(twist*.45f+.13f));
    }

    private static Pose passenger(VehicleBoarding b,float t) {
        int s=b.side();
        float alarm=ease(t,b.approach()-.71f,b.impact());
        float recoil=peak(t,b.impact()-.31f,b.impact()+.92f,b.stop()+.3f);
        float grab=ease(t,b.impact()+.62f,b.wrench());
        float rise=b.pull(t);
        float fly=ease(t,b.release()-.13f,b.extract()-.57f);
        float turn=peak(t,b.release()-1.41f,b.release()+2.16f,b.extract()+1);
        float flail=(float)Math.sin((t-b.release())*.69f)*turn;
        // Shoulders come out first, legs follow. Keep the knees folded
        // past the edge of the door or the top of the armoured hull.
        float drop=b.roof()?5*(1-grab):0;
        float legs=-1.57f+(b.cab()?.62f:1.19f)*rise+.26f*fly;
        // Keep the helmets apart. The armoured operator recoils into
        // the opening while a cab passenger rolls toward the front jamb.
        float pitch=b.cab()?.16f*grab-.11f*rise+.19f*turn:
                -.521f*grab+.091f*rise-.11f*turn+.205f*fly;
        float roll=b.cab()?.056f*rise-.337f*turn:-.077f*rise-.18f*turn;
        return new Pose(-.31f*recoil+pitch,
                s*(.12f*alarm-.21f*grab+.38f*turn),s*(.16f*recoil+roll),
                -.31f*recoil-.23f*grab+.3f*fly,
                -1.05f-.58f*alarm+.4f*rise+.46f*flail,-1.05f-.33f*alarm-.36f*grab+.51f*rise-.38f*flail,
                .12f+.21f*rise+.49f*turn,-.12f-.19f*rise-.57f*turn,
                legs-.38f*turn+.33f*flail,legs+.18f*turn-.34f*flail,
                .61f*rise+.42f*turn,.56f*rise-.21f*flail,-.27f-.24f*grab,drop,-.14f,.14f);
    }

    private static Pose wrench(VehicleBoarding b,float t) {
        int s=b.side();
        boolean cab=b.cab(),right=s<0;
        float hit=peak(t,b.approach(),b.impact()-.13f,b.stop()+.46f);
        float swing=b.heave(t);
        float take=peak(t,b.stop()-.62f,b.wrench()+1.04f,b.release()+.32f);
        float yank=peak(t,b.release()-2.07f,b.release()+.81f,b.extract()-.34f)*(1+.131f*b.secondEffort(t));
        float cast=peak(t,b.release()-.12f,b.release()+2.08f,b.extract()+.37f);
        float u=t-b.extract(),over=peak(u,-2.36f,1.92f,cab?5.46f:4.91f);
        float sit=ease(t,b.extract()+(cab?3.34f:4.46f),b.complete()-1),up=1-sit;
        float pitch=cab?.23f+.16f*hit+.31f*take-.21f*yank+.43f*over:
                         .89f+.34f*hit-.39f*swing+.02f*take-.64f*yank-.46f*cast-.41f*over;
        float twist=s*(.08f-.17f*hit+.18f*swing-.17f*take+.32f*cast-.19f*over);
        float roll=s*(.08f+.07f*hit-.104f*take+.127f*cast-.092f*over);
        float look=(cab?-.07f:.26f)+.115f*hit-.19f*swing+.11f*take-.28f*cast+.13f*over;
        if(!cab){
            // Straighten over the small APC well as the hands take the weight.
            // The leaning throw stance would put the head through the solid deck.
            pitch=Mth.lerp(ease(u,1.14f,4.09f),pitch,-.023f);
            float centre=ease(u,2.42f,4.61f);
            twist*=1-.73f*centre;
            roll*=1-.92f*centre;
            look=Mth.lerp(centre,look,.13f);
        }
        float arm=(cab?-1.41f:-.71f)-.75f*swing-.56f*take-.68f*yank-.71f*cast+.21f*over;
        float other=(cab?-1.38f:-.67f)-.46f*swing-.72f*take-.58f*yank-.26f*cast+.11f*over;
        var root=BoardingPath.actor(b,Mth.clamp(t,b.approach(),b.extract()));
        double down=root.y+.703125-(cab?.839:b.port().y-.015);
        var front=plant(cab?.258:.079,down);
        var rear=plant(cab?.132:-.11,down);
        float step=ease(u,-2.59f,.54f),follow=ease(u,1.01f,4.42f);
        float knee=Mth.lerp(step,front.hip(),-1.39f)*(1-follow);
        float heel=Mth.lerp(follow,rear.hip(),0)-.38f*over;
        float bend=Mth.lerp(step,front.knee(),1.21f)*(1-follow);
        float trail=Mth.lerp(follow,rear.knee(),0)+.19f*over;
        return new Pose(up*pitch,up*twist,up*roll,up*look,
                Mth.lerp(sit,right?arm:other,-1.05f),Mth.lerp(sit,right?other:arm,-1.05f),
                up*(.19f+.34f*cast),-up*(.19f+.34f*cast),
                Mth.lerp(sit,right?knee:heel,-1.57f),Mth.lerp(sit,right?heel:knee,-1.57f),
                up*(right?bend:trail),up*(right?trail:bend),up*(-.19f-.14f*take-.09f*yank),
                cab?0:5*sit,up*(twist*.49f-.13f),up*(twist*.49f+.13f));
    }

    private record Hold(Vec3 point,float weight) {}

    /** World-facing targets in chassis space. Solve the same contacts for
     * both player rigs, including when one hand releases ahead of the other. */
    private static Hold hold(VehicleBoarding b,float t,boolean right) {
        if(b.departing())return null;
        if(b.tank()){
            float e=b.entryStart();
            boolean near=right==(b.side()<0);
            float weight=ease(t,e+(near?.72f:1.29f),e+3.83f)
                    *(1-ease(t,e+(near?4.92f:4.63f),e+(near?5.91f:5.65f)));
            return weight<=0?null:new Hold(rim(b,right),weight);
        }
        if(!b.air())return groundHold(b,t,right);
        int s=b.side();
        boolean front=right==(s<0);
        float u=t-b.extract();
        float weight=ease(t,b.approach()-1.97f,b.approach())*
                (1-ease(u,front?3.22f:3.62f,front?5.16f:5.74f));
        if(weight<=0)return null;
        var rail=b.port().add(s*.077,.995,.781);
        var latch=b.port().add(s*.102,.652,.259);
        var collar=BoardingPath.driver(b,b.seat(),t).add(s*.078,1.214,front?.31:.102);
        var sill=b.port().add(s*.02,.109,front?.432:-.071);
        float take=ease(t,front?b.stop()+.17f:b.stop()-.46f,b.wrench());
        var point=(front?rail:latch).lerp(collar,take);
        if(!front){
            // Let the free edge fly through the arc. Do not pin a hand
            // to the far face of the panel after the catch lets go.
            float lift=ease(t,b.impact()-.46f,b.stop()-.12f);
            point=point.add(s*.27*lift*(1-take),.52*lift*(1-take),.11*lift*(1-take));
            weight*=1-.79f*peak(t,b.impact()+.41f,b.stop()+.07f,b.wrench()-.26f);
        }
        return new Hold(point.lerp(sill,ease(u,front?-1.19f:-.82f,front?2.81f:2.38f)),weight);
    }

    private static Hold groundHold(VehicleBoarding b,float t,boolean right) {
        int s=b.side();
        float u=t-b.extract();
        boolean lead=right==(s<0),cab=b.cab();
        if(t>b.release()+2.38f){
            float weight=ease(u,-1.72f,2.54f)*(1-ease(u,cab?2.07f:4.11f,cab?3.83f:5.33f));
            if(weight<=0)return null;
            var sill=cab?b.port().add(s*.07,lead?1.082:.48,lead?-.59:.045):rim(b,right);
            if(!cab){
                // Slide the hands in before they drop below the lip.
                var tuck=b.port().add(right?-.141:.141,.09-.31*ease(u,3.72f,4.32f),.051);
                sill=sill.lerp(tuck,ease(u,3.23f,4.08f));
            }
            return new Hold(sill,weight);
        }
        float weight=ease(t,b.approach()-1.97f,b.approach())*(1-ease(t,b.release()-.33f,b.release()+2.38f));
        if(weight<=0)return null;
        var catchPoint=cab?b.port().add(s*.082,lead?.758:1.119,lead?-.618:-.196):
                b.port().add(s*(lead?.249:.073),.106,lead?.105:-.159);
        // On the narrow cab only the forward hand reaches the driver.
        // The other one braces on the rear pillar for the entire pull.
        if(cab&&!lead)return new Hold(b.port().add(s*.104,.843,-.721),weight);
        var person=BoardingPath.driver(b,b.seat(),t);
        var collar=cab?person.add(s*.231,1.097,-.196):
                person.add(s*(lead?.242:-.019),lead?1.304:1.245,lead?.074:-.279);
        float take=ease(t,b.stop()-.59f,b.wrench());
        float push=b.heave(t);
        var point=catchPoint.add((cab?.324:.044)*s*push,(cab?.042:.532)*push,(cab?.149:-.184)*push);
        return new Hold(point.lerp(collar,take),weight);
    }

    /** Straight-arm fallback for the vanilla player mesh. The force and
     * release times are the same as on the native two-segment arms. */
    private static Pose contact(VehicleBoarding b,float t,Pose base) {
        float u=t/b.approach();
        float climb=b.air()?b.handPlant(t):GroundRail.live(b)?GroundRail.weight(b,t):pulse(u,.25f,.21f);
        if(b.air()&&!b.departing())climb*=1-ease(t,b.holdAt()+.46f,b.approach()-1.97f);
        float bar=b.tank()?ease(u,.77f,1)*(1-ease(t,b.impact()+1.15f,b.impact()+2.51f)):0;
        float sample=bar>0?Mth.clamp(t,b.approach(),b.impact()+.46f):t;
        var r=hold(b,t,true);
        var l=hold(b,t,false);
        if(r==null&&l==null&&Math.max(bar,climb)<=.001f)return base;
        float yaw=(float)Math.toRadians(BoardingPath.yaw(b,sample,true));
        var across=new Vec3(Math.cos(yaw),0,Math.sin(yaw));
        if(climb>.001f||bar>.001f){
            var point=bar>0?BoardingPath.catchBar(b,sample):GroundRail.point(b);
            var offset=across.scale(bar>0?.19:.25);
            float weight=Math.max(climb,bar);
            if(bar>0&&GroundRail.live(b)){
                r=new Hold(BoardingPath.palmSeat(b,sample,true),weight);
                l=new Hold(BoardingPath.palmSeat(b,sample,false),weight);
            }else{
                r=new Hold(point.subtract(offset),weight);
                l=new Hold(point.add(offset),weight);
            }
        }
        var at=BoardingPath.actor(b,sample);
        if(bar>0&&GroundRail.live(b)){
            float fit=bar*(1-ease(t,b.impact()-.7f,b.impact()+1.31f));
            base=braceVanilla(base,at,yaw,across,r,l,fit);
        }
        var anchor=t==sample?base:pry(b,sample);
        var torso=new Matrix4f().rotateZYX(anchor.roll,anchor.twist,anchor.pitch);
        var right=direct(base,true,torso,at,yaw,across,r);
        var left=direct(base,false,torso,at,yaw,across,l);
        return new Pose(base.pitch,base.twist,base.roll,base.look,right.x,left.x,right.z,left.z,
                base.rightHip,base.leftHip,base.rightKnee,base.leftKnee,base.elbow,base.drop,right.y,left.y);
    }
    /** The vanilla arm is one straight box. Match its fixed length by
     * hinging at the hips instead of letting the wrists pierce the lid as
     * the knees compress. Native rigs retain their two-segment solve.
     * In the untwisted torso frame each upper-arm pivot lies on a
     * ten-pixel radius. Solve the mean squared wrist distance for pitch. */
    private static Pose braceVanilla(Pose p,Vec3 at,float yaw,Vec3 across,Hold right,Hold left,float weight){
        if(weight<=0)return p;
        var a=wristLocal(p,at,yaw,across,right.point);
        var b=wristLocal(p,at,yaw,across,left.point);
        a.x+=5;b.x-=5;
        double y=a.y+b.y,z=a.z+b.z,r=Math.hypot(y,z);
        if(r<.001)return p;
        double d=(2*(9.6*9.6-100)-a.lengthSquared()-b.lengthSquared())/(20*r);
        double pitch=Math.atan2(z,y)+Math.acos(Mth.clamp(d,-1,1));
        float angle=Mth.lerp(weight,p.pitch,Mth.clamp((float)pitch,.58f,1.49f));
        return new Pose(angle,p.twist,p.roll,p.look,p.right,p.left,p.rightSpread,p.leftSpread,
                p.rightHip,p.leftHip,p.rightKnee,p.leftKnee,p.elbow,p.drop,p.rightYaw,p.leftYaw);
    }
    private static Vector3f wristLocal(Pose p,Vec3 at,float yaw,Vec3 across,Vec3 point){
        Vec3 d=point.subtract(at);
        double unit=16/.9375;
        return new Vector3f((float)(d.dot(across)*unit),(float)(12-p.drop-d.y*unit),
                (float)((d.x*Math.sin(yaw)-d.z*Math.cos(yaw))*unit)).rotateZ(-p.roll).rotateY(-p.twist);
    }
    private static Vector3f direct(Pose base,boolean right,Matrix4f torso,Vec3 at,float yaw,Vec3 across,Hold grip){
        int hand=right?-1:1;
        float rx=right?base.right:base.left,ry=right?base.rightYaw:base.leftYaw,rz=right?base.rightSpread:base.leftSpread;
        if(grip==null)return new Vector3f(rx,ry,rz);
        var goal=grip.point;
        float weight=grip.weight;
        // Convert from chassis coordinates into the scaled vanilla player model basis.
        Vec3 d=goal.subtract(at);
        double unit=16/.9375;
        var shoulder=torso.transformPosition(new Vector3f(hand*5,-10,0)).add(0,12+base.drop,0);
        var target=new Vector3f((float)(d.dot(across)*unit),(float)(24-d.y*unit),
                (float)((d.x*Math.sin(yaw)-d.z*Math.cos(yaw))*unit)).sub(shoulder);
        if(target.lengthSquared()<.01f)return new Vector3f(rx,ry,rz);
        // Swing the arm's +Y axis directly toward the contact. Solving it in the
        // shoulder frame avoids mirrored Euler flips when the collar is above the wrist.
        target.normalize();
        float twist=rz*(1-weight*.74f);
        target.rotateZ(-twist);
        float x=-(float)Math.acos(Mth.clamp(target.y,-1,1));
        float y=(float)Math.atan2(-target.x,-target.z);
        if(weight>.999f)return new Vector3f(x,y,twist);
        var from=new org.joml.Quaternionf().rotationZYX(rz,ry,rx);
        var to=new org.joml.Quaternionf().rotationZYX(twist,y,x);
        return from.slerp(to,weight).getEulerAnglesZYX(new Vector3f());
    }

    /** Chassis-local points on the rendered vanilla rig for tissue anchors and contact tests. */
    public record Grip(Vec3 left,Vec3 right,Vec3 chest) {}
    public static Grip anchors(VehicleBoarding b,float t) {
        var p=sample(b,t,true);
        float yaw=(float)Math.toRadians(BoardingPath.yaw(b,t,true));
        var torso=new Matrix4f().rotateZYX(p.roll,p.twist,p.pitch);
        var at=BoardingPath.actor(b,t);
        var left=torso.transformPosition(new Vector3f(5,-10,0));
        var right=torso.transformPosition(new Vector3f(-5,-10,0));
        left.add(new org.joml.Quaternionf().rotationZYX(p.leftSpread,p.leftYaw,p.left).transform(new Vector3f(0,9.6f,0)));
        right.add(new org.joml.Quaternionf().rotationZYX(p.rightSpread,p.rightYaw,p.right).transform(new Vector3f(0,9.6f,0)));
        return new Grip(toHost(at,left,p.drop,yaw),toHost(at,right,p.drop,yaw),
                toHost(at,torso.transformPosition(new Vector3f(0,-8,-1.6f)),p.drop,yaw));
    }
    private static Vec3 toHost(Vec3 base,Vector3f off,float drop,float yaw) {
        return base.add(new Vec3(off.x,12-drop-off.y,-off.z).scale(.9375/16).yRot(-yaw));
    }

    public static void apply(HumanoidModel<?> model,Pose p){
        model.attackTime=0;model.crouching=false;model.swimAmount=0;
        var turn=new Matrix4f().rotateZYX(p.roll,p.twist,p.pitch);
        // Rotate about the hips and move the neck and both shoulders with the trunk.
        // Rotating the boxes alone leaves the arm caps behind during the wrench.
        var neck=turn.transformPosition(new Vector3f(0,-12,0));
        model.body.setPos(neck.x,12+p.drop+neck.y,neck.z);
        model.body.setRotation(p.pitch,p.twist,p.roll);
        model.head.setPos(neck.x,12+p.drop+neck.y,neck.z);
        model.head.setRotation(p.look,p.twist*.36F,p.roll*.56F);
        for(int i=-1;i<=1;i+=2){
            boolean right=i<0;
            var arm=right?model.rightArm:model.leftArm;
            var rest=arm.getInitialPose();
            var shoulder=turn.transformPosition(new Vector3f(rest.x,rest.y-12,rest.z));
            arm.setPos(shoulder.x,12+p.drop+shoulder.y,shoulder.z);
            arm.setRotation(right?p.right:p.left,right?p.rightYaw:p.leftYaw,right?p.rightSpread:p.leftSpread);
            var leg=right?model.rightLeg:model.leftLeg;
            leg.setPos(i*1.9F,11.5F+p.drop,0);
            leg.setRotation(right?p.rightHip:p.leftHip,-i*.09f,0);
        }
        model.hat.copyFrom(model.head);
        if(model instanceof PlayerModel<?> player){
            player.jacket.copyFrom(model.body);
            player.rightSleeve.copyFrom(model.rightArm);player.leftSleeve.copyFrom(model.leftArm);
            player.rightPants.copyFrom(model.rightLeg);player.leftPants.copyFrom(model.leftLeg);
        }
    }
    public static BlacklightPose skeleton(VehicleBoarding b,float t){
        // Aim the native elbows once. The vanilla fallback already blends
        // away from a straight-arm target and would release the hands twice.
        var p=sample(b,t,true,!b.departing());
        var skeleton=BlacklightSkeleton.get();
        var pose=new BlacklightPose();
        var bind=skeleton.getPoseMatrices(pose);
        var target=new Matrix4f[bind.length];
        var hip=bind[skeleton.torso.getId()].getTranslation(new Vector3f());
        var torso=around(hip,-p.pitch,-p.twist,p.roll);
        Pull rightPull=null,leftPull=null;
        float rail=GroundRail.weight(b,t);
        if(rail>0){
            // Root translation is applied after the native joint pass, so
            // compensate it here for the low, folded stance on the deck.
            var railPoint=GroundRail.point(b).add(0,p.drop*.9375/16,0);
            var across=new Vec3(.25,0,0).yRot((float)Math.toRadians(-BoardingPath.yaw(b,t,true)));
            rightPull=solveArm(b,t,true,torso,bind[skeleton.armR.getId()],railPoint.subtract(across),rail);
            leftPull=solveArm(b,t,false,torso,bind[skeleton.armL.getId()],railPoint.add(across),rail);
        }
        if(b.tank()){
            // Keep the hands on the actual sight and lip until the panel
            // leaves arm's reach. Carry that direction through release.
            float hold=ease(t,b.approach()-1.96f,b.approach())
                    *(1-ease(t,b.impact()+.53f,b.stop()+.11f));
            if(hold>0){
                float contact=Mth.clamp(t,b.approach(),b.impact()+.58f);
                var held=torso;
                if(contact!=t){
                    var release=pry(b,contact);
                    held=around(hip,-release.pitch,-release.twist,release.roll);
                }
                rightPull=solveArm(b,contact,true,held,bind[skeleton.armR.getId()],BoardingPath.palmSeat(b,contact,true),hold);
                leftPull=solveArm(b,contact,false,held,bind[skeleton.armL.getId()],BoardingPath.palmSeat(b,contact,false),hold);
            }
        }
        if(!b.departing()&&(!b.tank()||t>b.stop())){
            var r=hold(b,t,true);
            var l=hold(b,t,false);
            float contact=Math.max(t,b.approach());
            if(!b.absorbs())contact=Math.min(contact,b.extract()+(b.cab()?2.07f:4.32f));
            var held=torso;
            if(t!=contact){
                var landing=attackStance(b,contact);
                held=around(hip,-landing.pitch,-landing.twist,landing.roll);
            }
            if(r!=null)rightPull=solveArm(b,contact,true,held,bind[skeleton.armR.getId()],r.point,r.weight);
            if(l!=null)leftPull=solveArm(b,contact,false,held,bind[skeleton.armL.getId()],l.point,l.weight);
        }
        for(var bone:skeleton.bones()){
            int id=bone.getId();
            var parent=bone.parent();
            var local=bone.getLocalTransform();
            var base=parent==null?local:new Matrix4f(target[parent.getId()]).mul(local);
            var name=bone.getName();
            boolean right=name.endsWith("_R");
            var joint=bind[id].getTranslation(new Vector3f());
            var change=switch(name){
                case "Torso" -> torso;
                case "Head" -> anchored(torso,joint,-p.look,-p.twist*.36f,p.roll*.56f);
                case "Arm_R","Arm_L" -> anchored(torso,joint,-(right?p.right:p.left),
                        -(right?p.rightYaw:p.leftYaw),right?p.rightSpread:p.leftSpread);
                case "Thigh_R","Thigh_L" -> around(joint,-(right?p.rightHip:p.leftHip),right?-.09f:.09f,0);
                case "Hand_R","Hand_L","Leg_R","Leg_L" -> {
                    var parentDelta=new Matrix4f(target[parent.getId()]).mul(new Matrix4f(bind[parent.getId()]).invert());
                    float angle=name.startsWith("Hand")?-p.elbow:-(right?p.rightKnee:p.leftKnee);
                    yield parentDelta.mul(around(joint,angle,0,0));
                }
                default -> null;
            };
            // Keep the original shoulder and elbow pivots. Blend orientation only,
            // including during release, so the skin never detaches at a joint.
            Pull pull=right?rightPull:leftPull;
            if(pull!=null && (bone==skeleton.armR||bone==skeleton.armL||bone==skeleton.handR||bone==skeleton.handL)){
                Vector3f to=bone==skeleton.armR||bone==skeleton.armL?pull.arm:pull.forearm;
                var pivot=change.transformPosition(new Vector3f(joint));
                var rot=change.getNormalizedRotation(new Quaternionf());
                // Swing the authored arm axis onto the target. Keep its twist
                // so reaching up cannot switch between two half-turns.
                var down=rot.transform(new Vector3f(0,-1,0));
                var swing=new Quaternionf().rotationTo(down,to);
                rot.premul(new Quaternionf().slerp(swing,pull.weight));
                change=new Matrix4f().translation(pivot).rotate(rot).translate(-joint.x,-joint.y,-joint.z);
            }
            target[id]=change==null?base:new Matrix4f(change).mul(bind[id]);
            if(change!=null)pose.getJointTransformData().put(name,BoneTransform.fromMatrix(new Matrix4f(base).invert().mul(target[id])));
        }
        if(p.drop>0)pose.getJointTransformData().put("Root",BoneTransform.fromMatrix(new Matrix4f().translation(0,-p.drop/16f,0)));
        return pose;
    }
    private record Pull(Vector3f arm,Vector3f forearm,float weight) {}

    static Vec3 rim(VehicleBoarding b,boolean right) {
        if(b.kind()==Kind.APC){
            // The APC rider faces the hull after the throw. Pick the edge under
            // each shoulder in hull space, then intersect the rotated square rim.
            // A fixed pair of turret-space corners crosses the arms at 180 degrees.
            int side=right?-1:1;
            float bearing=BoardingPath.hatchYaw(b);
            var ray=new Vec3(side*.89,0,.18+side*b.side()*.43).yRot(-bearing);
            double scale=.339/Math.max(Math.abs(ray.x),Math.abs(ray.z));
            // Keep the palms on this side of the raised rear hinge.
            return BoardingPath.hatch(b,ray.x*scale,.087,Math.max(-.245,ray.z*scale));
        }
        return BoardingPath.hatch(b,right?-.408:.408,.079,.335);
    }

    /** Two rigid segments in skin bind space. The elbow bends back and out under
     * compression and opens as the hips rise. Never stretch to chase a free lid. */
    private static Pull solveArm(VehicleBoarding b,float t,boolean right,Matrix4f torso,Matrix4f arm,
                                 Vec3 target,float weight){
        float yaw=(float)Math.toRadians(BoardingPath.yaw(b,t,true));
        var local=target.subtract(BoardingPath.actor(b,t)).yRot(yaw).scale(1/.9375);
        var shoulder=torso.transformPosition(arm.getTranslation(new Vector3f()));
        var along=new Vector3f((float)-local.x,(float)local.y,(float)-local.z).sub(shoulder);
        final float upper=.30f,lower=.275f;
        float distance=Math.max(along.length(),upper-lower+.001f);
        // Soften the singularity at full reach. A rigid cutoff can snap the
        // elbow straight between render frames just as the latch lets go.
        float lock=upper+lower-.029f;
        if(distance>lock)distance=upper+lower-.029f/(1+(distance-lock)/.029f);
        if(along.lengthSquared()<.000001f)along.set(0,-1,0);
        along.normalize();
        float raised=b.air()||b.cab()?1-ease(t,b.extract()-1,b.extract()+2):0;
        float out=.72f-.31f*raised;
        var pole=new Vector3f(right?out:-out,.04f-.80f*raised,1);
        pole.fma(-pole.dot(along),along);
        if(pole.lengthSquared()<.000001f)pole.set(0,1,0).cross(along);
        pole.normalize();
        float reach=(upper*upper-lower*lower+distance*distance)/(2*distance);
        float bend=(float)Math.sqrt(Math.max(0,upper*upper-reach*reach));
        var elbow=new Vector3f(along).mul(reach).fma(bend,pole);
        var palm=along.mul(distance).sub(elbow);
        return new Pull(elbow,palm,weight);
    }

    private static Matrix4f anchored(Matrix4f torso,Vector3f joint,float x,float y,float z){
        var at=torso.transformPosition(new Vector3f(joint));
        return new Matrix4f().translation(at).rotateZYX(z,y,x).translate(-joint.x,-joint.y,-joint.z);
    }
    private static Matrix4f around(Vector3f joint,float x,float y,float z){
        return new Matrix4f().translation(joint).rotateZYX(z,y,x).translate(-joint.x,-joint.y,-joint.z);
    }
}
