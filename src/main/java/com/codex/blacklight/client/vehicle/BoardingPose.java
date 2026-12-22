package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.BoneTransform;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.BoardingPath;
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
        if(b.absorbs()&&!b.departing()){
            if(!attacker)return operator(b,t);
            if(t>=b.approach())return contact(b,t,attackStance(b,t));
        }
        float drop=b.roof()?5:0;
        float impact=pulse(t,b.impact()+.7f,b.fast()?2.7f:4.5f);
        float grab=ease(t,b.impact(),b.wrench());
        float lift=b.pull(t);
        float throwArm=ease(t,b.release()-2,b.extract());
        if (!attacker) {
            float recoil=pulse(t,b.impact()+1,3.7f);
            float fear=ease(t,b.approach()*.45f,b.impact());
            float flail=(float)Math.sin((t-b.release())*.82)*throwArm;
            float lunge=pulse(t,b.wrench()+.7f,4);
            float rise=1.52f*lift;
            return new Pose(-.43f*recoil+.59f*grab-.92f*lift+.52f*throwArm,
                    s*(.21f*fear-.57f*lunge+.76f*throwArm),s*(.18f*recoil+.29f*lift+.52f*throwArm),
                    -.48f*recoil-.31f*grab+.48f*throwArm,
                    -1.05f-.99f*fear+.89f*lift+.59f*flail,-1.05f-.58f*fear-.62f*lunge+.39f*lift-.43f*flail,
                    .54f*lift+.36f*throwArm,-.39f*lift-.72f*throwArm,
                    -1.57f+rise-.57f*throwArm+.47f*flail,-1.57f+rise+.28f*throwArm-.6f*flail,
                    .47f*lift+.56f*throwArm,.74f*lift-.51f*flail,-.32f-.55f*lunge,drop*(1-grab),-.14f,.14f);
        }

        float u=Math.min(1,t/b.approach());
        float climb=1-ease(u,.60f,1);
        float reach=pulse(u,.23f,.32f);
        float heave=pulse(u,.57f,.32f);
        float palm=(float)Math.sin(u*(b.route()==Route.TAIL?6:3)*Math.PI)*climb;
        float crouch=pulse(u,.91f,.21f);
        float low=b.route()==Route.UNDER_GUN?heave:0;
        float rear=b.route()==Route.STERN||b.route()==Route.TAIL?1:0;
        float wind=b.absorbs()?0:pulse(t,b.impact()-(b.fast()?2.3f:4.4f),b.fast()?2.6f:4.8f);
        float rip=pulse(t,b.release(),b.fast()?2.5f:5.8f);
        float sit=b.enter(t);
        float turn=pulse(sit,.44f,.43f);
        float hold=1-sit;
        float overhead=b.roof()?1:0;
        float slam=b.early()>=0?1.16f:1;
        float yank=b.late()>=0?1.19f:1;
        // The lead shoulder winds back while the other hand stays braced on the rim.
        float pitch=(.22f+.24f*overhead+.27f*heave+.32f*low+.23f*crouch-.36f*wind+
                .47f*slam*impact+.25f*grab-.81f*rip*yank-.29f*throwArm)*hold+.36f*turn;
        float twist=s*(.17f*palm-.51f*wind+.43f*impact-.17f*grab+.73f*throwArm+.3f*rip)*hold;
        float roll=s*(.13f+.21f*reach+.16f*heave-.29f*wind+.17f*impact-.29f*rip+.22f*throwArm)*hold;
        float look=(.23f*overhead-.48f*reach+.27f*heave+.22f*impact-.33f*rip)*hold;
        float planted=b.handPlant(t);
        pitch=Mth.lerp(planted,pitch,.085f);
        twist=Mth.lerp(planted,twist,s*.025f);
        roll=Mth.lerp(planted,roll,s*.04f);
        look=Mth.lerp(planted,look,-.25f);
        float rest=-1.42f+.73f*overhead;
        float strong=Mth.lerp(climb,rest,-1.8f-1.03f*reach+.48f*palm+.59f*heave);
        strong=Mth.lerp(wind,strong,-3.0f);
        strong=Mth.lerp(impact,strong,rest+.29f);
        strong=Mth.lerp(grab,strong,rest-.18f-.62f*rip-.83f*throwArm);
        float support=Mth.lerp(climb,rest-.06f,-1.78f-.83f*reach-.52f*palm)+.25f*wind-.37f*lift+.46f*throwArm;
        float knee=-.81f-.33f*overhead-.48f*heave-.35f*wind-.16f*rear*reach+.28f*lift;
        float trail=.29f+.52f*climb-.11f*wind-.44f*impact-.48f*lift+.32f*low;
        boolean right=s<0;
        float spread=.15f+.5f*wind+.16f*grab+.56f*throwArm;
        var climbPose=new Pose(pitch,twist,roll,look,
                Mth.lerp(sit,right?strong:support,-1.05f),Mth.lerp(sit,right?support:strong,-1.05f),
                hold*(right?spread:.21f),-hold*(right?.21f:spread),
                Mth.lerp(sit,right?knee:trail,-1.57f)-.29f*turn,
                Mth.lerp(sit,right?trail:knee,-1.57f)+.33f*turn,
                hold*(right?1.04f:.38f)+.31f*heave,hold*(right?.38f:1.04f)+.18f*reach,
                (-.17f-.58f*wind-.56f*rip)*hold,drop*sit,twist*.52f-.09f,twist*.52f+.09f);
        // Finish the vault already reaching for the lock. Solve the wrists
        // once after blending so neither hand teleports on the landing frame.
        if(b.absorbs()&&!b.departing()&&t>b.approach()-2.6f){
            var next=attackStance(b,t);
            float d=ease(t,b.approach()-2.6f,b.approach());
            climbPose=blend(climbPose,next,d);
        }
        return contact(b,t,climbPose);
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
        float resist=peak(t,b.wrench()-.04f,b.release()-.37f,b.release()+2.11f);
        float draw=b.draw(t);
        float elbow=-.37f-.58f*hold+.16f*resist;
        return new Pose(-.49f*startle+.24f*hold-.42f*resist+.77f*draw+.23f*b.tug(t),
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
        float kick=TankHatch.recoil(b,t),snap=b.heave(t);
        float carry=ease(t,b.impact()+.17f,b.stop()-.05f);
        float descend=TankHatch.descent(b,t);
        float legOver=peak(descend,0,.26f,.67f),sit=ease(descend,.47f,.98f);
        float lean=peak(t,b.stop()+.45f,b.entryStart()+.75f,b.entryStart()+4.4f);
        float pitch=1.055f+.24f*press-.277f*lift+.11f*kick-1.20f*snap-.34f*carry+.33f*lean;
        float twist=s*(.077f-.114f*press+.132f*lift+.51f*snap-.21f*lean+.47f*legOver);
        float roll=s*(.042f-.082f*press+.11f*lift+.235f*snap-.22f*legOver);
        float look=.37f+.21f*TankHatch.brace(b,t-.32f)-.25f*TankHatch.tension(b,t-.26f)
                -.72f*b.heave(t-.39f)+.17f*lean;
        float lead=-.85f-1.89f*b.heave(t-.19f)-.43f*lean+.44f*legOver;
        float other=-.73f-1.42f*b.heave(t-.34f)-.21f*lean+.23f*legOver;
        float knee=-1.06f-.24f*press+.12f*lift+.18f*snap-.55f*legOver;
        float heel=.68f+.18f*press-.17f*lift-.466f*snap-.22f*carry-.92f*legOver;
        float up=1-sit;
        return new Pose(pitch*up,twist*up,roll*up,look*up,
                Mth.lerp(sit,right?lead:other,-1.05f),Mth.lerp(sit,right?other:lead,-1.05f),
                up*(.21f+.45f*legOver),-up*(.21f+.31f*legOver),
                Mth.lerp(sit,right?knee:heel,-1.57f),Mth.lerp(sit,right?heel:knee,-1.57f),
                up*(right?1.06f:.41f),up*(right?.41f:1.06f),
                up*(-.13f-.25f*press-.51f*snap),5*sit,up*(twist*.44f-.09f),up*(twist*.44f+.09f));
    }

    private static Pose attackStance(VehicleBoarding b,float t) {
        if(b.tank())return pry(b,t);
        int s=b.side();
        boolean right=s<0;
        float plant=ease(t,b.approach()-.92f,b.impact()-2.12f);
        float strain=b.strain(t)*(b.early()>=0?1.07f:1);
        float yank=b.heave(t);
        float reach=b.reach(t);
        float grip=ease(t,b.stop()+.36f,b.wrench());
        float pull=b.tug(t)*(b.late()>=0?1.15f:1);
        float draw=b.draw(t);
        float sit=b.enter(t),up=1-sit;
        float over=peak(sit,0,.31f,.78f);
        // The planted hip moves first, followed by the trunk, forearms and head.
        // The opposite shoulder keeps the pull legible against the open panel.
        float pitch=.23f+.18f*plant+.31f*strain-.77f*yank+.31f*reach-.46f*pull-.53f*draw;
        float twist=s*(.16f*plant-.33f*strain+.55f*yank-.33f*reach+.49f*pull-.1f*draw);
        float roll=s*(.13f-.17f*strain+.22f*yank+.13f*reach-.26f*pull);
        float look=.12f*strain-.57f*b.heave(t-.41f)+.17f*reach-.24f*draw-.19f*b.tug(t-.36f);
        float lead=-1.42f;
        float off=lead-.06f;
        lead+=.16f*strain-1.85f*b.heave(t-.24f)-.18f*grip-.52f*pull-.6f*draw;
        off-=.94f*b.heave(t-.38f)+.08f*grip+.14f*draw;
        float knee=-.81f-.21f*strain+.2f*yank+.14f*draw-.44f*plant-.12f*reach;
        float heel=.29f-.53f*strain+.16f*yank-.27f*grip+plant*(.22f+.11f*yank-.36f*draw);
        return new Pose(up*pitch+.55f*over,up*twist+s*.50f*over,up*roll-s*.2f*over,
                up*look+.24f*over,Mth.lerp(sit,right?lead:off,-1.05f),Mth.lerp(sit,right?off:lead,-1.05f),
                up*(right?.22f:.26f),-up*(right?.26f:.22f),
                Mth.lerp(sit,right?knee:heel,-1.57f)-s*.48f*over,
                Mth.lerp(sit,right?heel:knee,-1.57f)+s*.42f*over,
                up*(right?1.04f:.38f)+.31f*over,up*(right?.38f:1.04f)+.19f*over,
                up*(-.17f-.54f*yank-.33f*draw),0,up*(twist*.52f-.09f),up*(twist*.52f+.09f));
    }

    /** Aim from each already posed shoulder at the actual rim / opposing collar. */
    private static Pose contact(VehicleBoarding b,float t,Pose base) {
        float u=t/b.approach();
        float climb=b.air()?b.handPlant(t):pulse(u,.25f,.21f);
        float brace=ease(u,.74f,1)*(1-ease(t,b.impact()+.2f,b.wrench()));
        float punch=pulse(t,b.impact()+.7f,b.fast()?1.65f:2.45f);
        float pull=ease(t,b.wrench()-(b.fast()?2.5f:5),b.wrench())*(1-ease(t,b.release()-.55f,b.release()+1.5f));
        if(b.tank()){
            // Both hands stay pinned to the same lip until it flies past reach.
            brace=ease(u,.77f,1)*(1-ease(t,b.impact()+.72f,b.impact()+1.61f));
            punch=brace;
            pull=0;
        }else if(b.air()&&!b.departing()){
            brace=ease(u,.74f,1)*(1-ease(t,b.stop()-.02f,b.wrench()));
            punch=peak(t,b.impact()-2.46f,b.impact()+.16f,b.stop());
            pull=ease(t,b.stop()-.1f,b.wrench())*(1-ease(t,b.release()+1,b.extract()));
        }
        if(Math.max(Math.max(climb,brace),Math.max(punch,pull))<.001f)return base;
        Vec3 at=BoardingPath.actor(b,t);
        float yaw=(float)Math.toRadians(BoardingPath.yaw(b,t,true));
        var torso=new Matrix4f().rotateZYX(base.roll,base.twist,base.pitch);
        var panel=b.port().add(0,b.roof()?.08:.74,0);
        if(b.tank())panel=BoardingPath.catchBar(b,t);
        var throat=b.tank()?panel:BoardingPath.driver(b,b.seat(),t).add(b.side()*.07,1.26,b.air()?.13:0);
        double span=.145;
        var across=new Vec3(Math.cos(yaw),0,Math.sin(yaw));
        Vector3f right=aim(base,true,!b.tank()&&b.side()<0,torso,at,yaw,b.grip(),panel,throat,across,span,climb,brace,punch,pull);
        Vector3f left=aim(base,false,!b.tank()&&b.side()>0,torso,at,yaw,b.grip(),panel,throat,across,span,climb,brace,punch,pull);
        return new Pose(base.pitch,base.twist,base.roll,base.look,right.x,left.x,right.z,left.z,
                base.rightHip,base.leftHip,base.rightKnee,base.leftKnee,base.elbow*(1-.77f*pull),base.drop,right.y,left.y);
    }
    private static Vector3f aim(Pose base,boolean right,boolean striking,Matrix4f torso,Vec3 at,float yaw,
                                Vec3 grip,Vec3 panel,Vec3 throat,Vec3 across,double span,float climb,float brace,float punch,float pull){
        int hand=right?-1:1;
        float rx=right?base.right:base.left,ry=right?base.rightYaw:base.leftYaw,rz=right?base.rightSpread:base.leftSpread;
        float weight=Math.max(climb,Math.max(striking?punch:brace,pull));
        if(weight<=.001f)return new Vector3f(rx,ry,rz);
        var goal=(climb>.01f?grip:panel).add(across.scale(hand*(striking&&climb<=.01f?.05:.25)));
        if(pull>0)goal=goal.lerp(throat.add(across.scale(span*hand)),Mth.clamp(pull*2,0,1));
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
        var p=sample(b,t,true);
        var skeleton=BlacklightSkeleton.get();
        var pose=new BlacklightPose();
        var bind=skeleton.getPoseMatrices(pose);
        var target=new Matrix4f[bind.length];
        var hip=bind[skeleton.torso.getId()].getTranslation(new Vector3f());
        var torso=around(hip,-p.pitch,-p.twist,p.roll);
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
            target[id]=change==null?base:new Matrix4f(change).mul(bind[id]);
            if(change!=null)pose.getJointTransformData().put(name,BoneTransform.fromMatrix(new Matrix4f(base).invert().mul(target[id])));
        }
        if(p.drop>0)pose.getJointTransformData().put("Root",BoneTransform.fromMatrix(new Matrix4f().translation(0,-p.drop/16f,0)));
        return pose;
    }
    private static Matrix4f anchored(Matrix4f torso,Vector3f joint,float x,float y,float z){
        var at=torso.transformPosition(new Vector3f(joint));
        return new Matrix4f().translation(at).rotateZYX(z,y,x).translate(-joint.x,-joint.y,-joint.z);
    }
    private static Matrix4f around(Vector3f joint,float x,float y,float z){
        return new Matrix4f().translation(joint).rotateZYX(z,y,x).translate(-joint.x,-joint.y,-joint.z);
    }
}
