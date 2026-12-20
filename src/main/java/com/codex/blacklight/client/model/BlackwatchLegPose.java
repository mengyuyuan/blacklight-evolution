package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.P1MilitaryMotion;
import com.codex.blacklight.client.model.BlackwatchRigPose.*;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Original foot trajectories on the native 6+5-pixel legs, with an independent boot joint.
 * Source translation is removed at 16 px/m (the server's root scale), so planted feet
 * do not inherit the actor's forward stride a second time. Native limb proportions
 * still require IK and a small pelvis adjustment; this is not the original skin. */
final class BlackwatchLegPose {
    private static final String[] FOOT_JOINTS={"Pelvis","Knee_R","Knee_L","Ankle_R","Ankle_L"};
    private static final Vec THIGH=new Vec(0,6,0),SHIN=new Vec(0,5,0),ZERO=new Vec(0,0,0);
    private static final double SOURCE_SCALE=13,GROUND=24.05;
    private record Goal(Vec hip,Vec ankle,Vec knee,Quaterniond boot){}
    private record Leg(Vec hip,Vec thigh,Vec shin,Vec foot){}
    /** Authored boot pitch can put a toe through the support plane even when its ankle is above it. */
    static Pose support(Pose base){
        Leg r=supported(base.rightLegPosition(),base.rightLegRotation(),base.rightKneeRotation(),base.rightFootRotation());
        Leg l=supported(base.leftLegPosition(),base.leftLegRotation(),base.leftKneeRotation(),base.leftFootRotation());
        // No correction on either side. All pose records are immutable.
        if(r==null&&l==null)return base;
        if(r==null)r=new Leg(base.rightLegPosition(),base.rightLegRotation(),base.rightKneeRotation(),base.rightFootRotation());
        if(l==null)l=new Leg(base.leftLegPosition(),base.leftLegRotation(),base.leftKneeRotation(),base.leftFootRotation());
        return new Pose(base.right(),base.left(),base.torsoPosition(),base.torsoRotation(),base.carryPosition(),base.carryRotation(),
                base.headPosition(),base.headRotation(),r.hip,r.thigh,l.hip,l.thigh,r.shin,l.shin,r.foot,l.foot,
                base.leftHanded(),base.supportWeight(),base.weight());
    }
    private static Leg supported(Vec hip,Vec thigh,Vec shin,Vec foot){
        Quaterniond upper=rotation(thigh),lower=new Quaterniond(upper).mul(rotation(shin)),boot=new Quaterniond(lower).mul(rotation(foot));
        Vec knee=hip.add(transform(upper,THIGH)),ankle=knee.add(transform(lower,SHIN));
        double penetration=ankle.y()+lowestSole(boot)-GROUND;
        if(penetration<=.00001)return null;
        return solve(new Goal(hip,ankle.add(new Vec(0,-penetration,0)),knee,boot),ZERO);
    }
    static Pose original(Pose base,P1MilitaryMotion.Frame frame,double influence){
        return original(base,frame,influence,16);
    }
    /** Walking is driven by actual distance at the retargeted limb scale, without the source root's world offset. */
    static Pose locomotion(Pose base,P1MilitaryMotion.Frame frame,double influence){
        return original(base,frame,influence,SOURCE_SCALE);
    }
    private static Pose original(Pose base,P1MilitaryMotion.Frame frame,double influence,double rootScale){
        double weight=Double.isFinite(influence)?Math.max(0,Math.min(1,influence)):0;
        if(weight==0)return base;
        for(String joint:FOOT_JOINTS)if(frame.joint(joint)==null)return base;
        boolean mirror=base.leftHanded();
        Vec pelvis=delta(frame,"Pelvis",mirror,rootScale).mul(weight);
        Goal right=goal(base,frame,true,mirror,weight,pelvis,rootScale),left=goal(base,frame,false,mirror,weight,pelvis,rootScale);
        // Lower the shared pelvis only enough to keep both fixed-length chains reachable.
        double drop=Math.max(requiredDrop(right),requiredDrop(left));drop=Math.min(6,Math.max(0,drop));
        Vec shift=new Vec(0,drop,0),adjustment=pelvis.add(shift);
        Leg r=solve(right,shift),l=solve(left,shift);
        return new Pose(shift(base.right(),adjustment),shift(base.left(),adjustment),base.torsoPosition().add(adjustment),base.torsoRotation(),
                base.carryPosition(),base.carryRotation(),base.headPosition().add(adjustment),base.headRotation(),
                r.hip,r.thigh,l.hip,l.thigh,r.shin,l.shin,r.foot,l.foot,base.leftHanded(),base.supportWeight(),base.weight());
    }
    private static Goal goal(Pose base,P1MilitaryMotion.Frame frame,boolean right,boolean mirror,double weight,Vec pelvis,double rootScale){
        String ankleJoint=right!=mirror?"Ankle_R":"Ankle_L",kneeJoint=right!=mirror?"Knee_R":"Knee_L";
        Vec oldHip=right?base.rightLegPosition():base.leftLegPosition();
        Quaterniond oldUpper=rotation(right?base.rightLegRotation():base.leftLegRotation());
        Quaterniond oldLower=new Quaterniond(oldUpper).mul(rotation(right?base.rightKneeRotation():base.leftKneeRotation()));
        Quaterniond oldBoot=new Quaterniond(oldLower).mul(rotation(right?base.rightFootRotation():base.leftFootRotation()));
        Vec oldKnee=oldHip.add(transform(oldUpper,THIGH));
        Vec oldAnkle=oldKnee.add(transform(oldLower,SHIN));
        Vec sourceAnkle=new Vec(right?-1.9:1.9,23,0).add(delta(frame,ankleJoint,mirror,rootScale));
        Vec sourceKnee=new Vec(right?-1.9:1.9,18,0).add(delta(frame,kneeJoint,mirror,rootScale));
        Quaterniond boot=oldBoot.slerp(sourceRotation(frame,ankleJoint,mirror),weight).normalize();
        Vec ankle=mix(oldAnkle,sourceAnkle,weight);
        // Keep the complete sole above the actor's supporting plane, including toe roll.
        ankle=new Vec(ankle.x(),Math.min(ankle.y(),GROUND-lowestSole(boot)),ankle.z());
        Vec socket=base.torsoPosition().add(transform(rotation(base.torsoRotation()),new Vec(right?-1.9:1.9,12,0)));
        return new Goal(mix(oldHip,socket,weight).add(pelvis),ankle,mix(oldKnee,sourceKnee,weight),boot);
    }
    private static double requiredDrop(Goal goal){
        Vec d=goal.ankle.sub(goal.hip);double horizontal=d.x()*d.x()+d.z()*d.z();
        return d.y()-Math.sqrt(Math.max(.01,10.999*10.999-horizontal));
    }
    private static Leg solve(Goal goal,Vec drop){
        Vec hip=goal.hip.add(drop),d=goal.ankle.sub(hip);double length=Math.max(1.001,Math.min(10.999,d.length()));Vec axis=d.normal();
        double along=(36-25+length*length)/(2*length),height=Math.sqrt(Math.max(0,36-along*along));
        Vec hint=goal.knee.sub(hip),bend=hint.sub(axis.mul(hint.dot(axis)));
        if(bend.length()<1e-5){hint=new Vec(0,0,-1);bend=hint.sub(axis.mul(hint.dot(axis)));}
        Vec knee=hip.add(axis.mul(along)).add(bend.normal().mul(height));
        Vec ankle=hip.add(axis.mul(length));
        Quaterniond thigh=pointDown(knee.sub(hip)),lower=pointDown(ankle.sub(knee));
        return new Leg(hip,angles(thigh),angles(new Quaterniond(thigh).invert().mul(lower)),angles(new Quaterniond(lower).invert().mul(goal.boot)));
    }
    private static Vec delta(P1MilitaryMotion.Frame frame,String joint,boolean mirror,double rootScale){
        var p=new Vector3d(frame.joint(joint).position()).sub(frame.rest(joint).position());
        var root=new Vector3d(frame.joint("Motion_Root").position()).sub(frame.rest("Motion_Root").position());
        return new Vec((p.x*SOURCE_SCALE-root.x*rootScale)*(mirror?-1:1),-(p.y-root.y)*SOURCE_SCALE,p.z*SOURCE_SCALE-root.z*rootScale);
    }
    private static Quaterniond sourceRotation(P1MilitaryMotion.Frame frame,String joint,boolean mirror){
        var q=new Quaterniond(frame.joint(joint).rotation()).mul(new Quaterniond(frame.rest(joint).rotation()).invert());
        q.set(-q.x,q.y,-q.z,q.w);if(mirror)q.set(q.x,-q.y,-q.z,q.w);return q.normalize();
    }
    private static double lowestSole(Quaterniond boot){
        // Y is linear in all three local axes. Select the supporting corner
        // first and then run the same JOML transform as the eight-corner scan.
        var v=new Vector3d();
        double x=boot.transform(v.set(1,0,0)).y<0?-2.1:2.1;
        double y=boot.transform(v.set(0,1,0)).y<0?.45:1.05;
        double z=boot.transform(v.set(0,0,1)).y<0?-2.55:2.2;
        return boot.transform(v.set(x,y,z)).y;
    }
    private static Quaterniond pointDown(Vec direction){return new Quaterniond().rotationTo(new Vector3d(0,1,0),new Vector3d(direction.x(),direction.y(),direction.z()).normalize());}
    private static Quaterniond rotation(Vec r){return new Quaterniond().rotationZYX(r.z(),r.y(),r.x());}
    private static Vec angles(Quaterniond q){
        var m=new org.joml.Matrix3d().set(q);double y=Math.asin(Math.max(-1,Math.min(1,-m.m02())));
        return Math.abs(Math.cos(y))>1e-7?new Vec(Math.atan2(m.m12(),m.m22()),y,Math.atan2(m.m01(),m.m00())):new Vec(0,y,Math.atan2(-m.m10(),m.m11()));
    }
    private static Vec transform(Quaterniond q,Vec p){var v=q.transform(new Vector3d(p.x(),p.y(),p.z()));return new Vec(v.x,v.y,v.z);}
    private static Vec mix(Vec a,Vec b,double t){return a.add(b.sub(a).mul(t));}
    private static Arm shift(Arm arm,Vec delta){return new Arm(arm.shoulder().add(delta),arm.upper(),arm.forearm());}
    private BlackwatchLegPose(){}
}
