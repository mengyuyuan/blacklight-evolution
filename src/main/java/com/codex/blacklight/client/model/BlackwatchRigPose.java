package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.P1MilitaryMotion;

/** Pure retargeting math. Units are model pixels; rotations are native ZYX radians. */
public final class BlackwatchRigPose {
    public record Vec(double x,double y,double z){
        Vec add(Vec b){return new Vec(x+b.x,y+b.y,z+b.z);}Vec sub(Vec b){return new Vec(x-b.x,y-b.y,z-b.z);}
        Vec addScaled(Vec b,double scale){
            return new Vec(x+b.x*scale,y+b.y*scale,z+b.z*scale);
        }
        Vec mul(double s){return new Vec(x*s,y*s,z*s);}double dot(Vec b){return x*b.x+y*b.y+z*b.z;}
        Vec cross(Vec b){return new Vec(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x);}double length(){return Math.sqrt(dot(this));}
        Vec normal(){double n=length();return n>1e-9?mul(1/n):new Vec(0,1,0);}Vec mirror(){return new Vec(-x,y,z);}
    }
    public record Arm(Vec shoulder,Vec upper,Vec forearm){}
    public record Pose(Arm right,Arm left,Vec torsoPosition,Vec torsoRotation,Vec carryPosition,Vec carryRotation,
                       Vec headPosition,Vec headRotation,Vec rightLegPosition,Vec rightLegRotation,Vec leftLegPosition,Vec leftLegRotation,
                       Vec rightKneeRotation,Vec leftKneeRotation,Vec rightFootRotation,Vec leftFootRotation,
                       boolean leftHanded,double supportWeight,double weight){}
    private record Matrix(double m00,double m01,double m02,
                          double m10,double m11,double m12,
                          double m20,double m21,double m22){
        Vec point(Vec p){
            return new Vec(m00*p.x+m01*p.y+m02*p.z,m10*p.x+m11*p.y+m12*p.z,m20*p.x+m21*p.y+m22*p.z);
        }
        Matrix mul(Matrix b){
            // Preserve the original row-major accumulation, including signed zero.
            return new Matrix(
                    0d+m00*b.m00+m01*b.m10+m02*b.m20,
                    0d+m00*b.m01+m01*b.m11+m02*b.m21,
                    0d+m00*b.m02+m01*b.m12+m02*b.m22,
                    0d+m10*b.m00+m11*b.m10+m12*b.m20,
                    0d+m10*b.m01+m11*b.m11+m12*b.m21,
                    0d+m10*b.m02+m11*b.m12+m12*b.m22,
                    0d+m20*b.m00+m21*b.m10+m22*b.m20,
                    0d+m20*b.m01+m21*b.m11+m22*b.m21,
                    0d+m20*b.m02+m21*b.m12+m22*b.m22);
        }
        Matrix transpose(){return new Matrix(m00,m10,m20,m01,m11,m21,m02,m12,m22);}
        Matrix mirror(){return new Matrix(m00,-m01,-m02,-m10,m11,m12,-m20,m21,m22);}
        // The common shoulder and head paths need only five entries of the
        // product. Preserve mul()'s evaluation order, including signed zeros.
        Vec productAngles(Matrix b){
            double v20=0d+m20*b.m00+m21*b.m10+m22*b.m20;
            double y=Math.asin(Math.max(-1,Math.min(1,-v20)));
            if(Math.abs(Math.cos(y))>1e-7){
                double v21=0d+m20*b.m01+m21*b.m11+m22*b.m21;
                double v22=0d+m20*b.m02+m21*b.m12+m22*b.m22;
                double v10=0d+m10*b.m00+m11*b.m10+m12*b.m20;
                double v00=0d+m00*b.m00+m01*b.m10+m02*b.m20;
                return new Vec(Math.atan2(v21,v22),y,Math.atan2(v10,v00));
            }
            double v01=0d+m00*b.m01+m01*b.m11+m02*b.m21;
            double v11=0d+m10*b.m01+m11*b.m11+m12*b.m21;
            return new Vec(0,y,Math.atan2(-v01,v11));
        }
        Vec angles(){
            double y=Math.asin(Math.max(-1,Math.min(1,-m20)));
            return Math.abs(Math.cos(y))>1e-7?new Vec(Math.atan2(m21,m22),y,Math.atan2(m10,m00)):new Vec(0,y,Math.atan2(-m01,m11));
        }
    }
    private record Reference(Vec shoulder,Matrix upper,Matrix lower,Vec elbow,Vec wrist){}
    /** Shared neutral geometry. All fields are immutable and independent of the current animation. */
    private record RestArm(Vec shoulder, Matrix upper, Matrix lowerWorld, Vec segment,
                           Vec upperAxis, Vec lowerAxis, Vec grip) {
        static RestArm of(Reference arm) {
            Vec segment = arm.elbow.sub(arm.shoulder);
            return new RestArm(arm.shoulder, arm.upper, arm.upper.mul(arm.lower), segment,
                    segment.normal(), arm.wrist.sub(arm.elbow).normal(), arm.wrist.sub(CARRY));
        }
    }
    private record RestGrip(RestArm main, RestArm support, Matrix aim, Vec anchor, Vec supportAnchor) {
        static RestGrip of(Reference dominant, Reference other, Matrix aim) {
            RestArm main = RestArm.of(dominant), support = RestArm.of(other);
            Vec front = aim.point(main.grip), back = aim.point(support.grip);
            Vec neutral = fitCarry(CARRY.add(new Vec(0,-3.25,0)), front, back, main, support);
            return new RestGrip(main, support, aim, neutral.add(front), neutral.add(back));
        }
    }
    private static final BlackwatchReferenceProfile PROFILE=BlackwatchReferenceProfile.load();
    private static final BlackwatchReferenceProfile.Track IDLE_CARRY_ROT=PROFILE.bind("idle","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track WALK_CARRY_ROT=PROFILE.bind("walk","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track RUN_CARRY_ROT=PROFILE.bind("run","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track WALK_TORSO_ROT=PROFILE.bind("walk","Upper Body","rotation");
    private static final BlackwatchReferenceProfile.Track RUN_TORSO_ROT=PROFILE.bind("run","Upper Body","rotation");
    private static final BlackwatchReferenceProfile.Track WALK_ROOT_POS=PROFILE.bind("walk","Blackwatch Rig","position");
    private static final BlackwatchReferenceProfile.Track RUN_ROOT_POS=PROFILE.bind("run","Blackwatch Rig","position");
    private static final BlackwatchReferenceProfile.Track IDLE_CARRY_POS=PROFILE.bind("idle","Two Hand Carry","position");
    private static final BlackwatchReferenceProfile.Track IDLE_HEAD_ROT=PROFILE.bind("idle","Head","rotation");
    private static final BlackwatchReferenceProfile.Track RUN_HEAD_ROT=PROFILE.bind("run","Head","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_TORSO_ROT=PROFILE.bind("crouch","Upper Body","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_CARRY_ROT=PROFILE.bind("crouch","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_ROOT_POS=PROFILE.bind("crouch","Blackwatch Rig","position");
    private static final BlackwatchReferenceProfile.Track CROUCH_HEAD_ROT=PROFILE.bind("crouch","Head","rotation");
    private static final BlackwatchReferenceProfile.Track WALK_LEFT_LEG_ROT=PROFILE.bind("walk","Left Leg","rotation");
    private static final BlackwatchReferenceProfile.Track RUN_LEFT_LEG_ROT=PROFILE.bind("run","Left Leg","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_LEFT_LEG_ROT=PROFILE.bind("crouch","Left Leg","rotation");
    private static final BlackwatchReferenceProfile.Track WALK_RIGHT_LEG_ROT=PROFILE.bind("walk","Right Leg","rotation");
    private static final BlackwatchReferenceProfile.Track RUN_RIGHT_LEG_ROT=PROFILE.bind("run","Right Leg","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_RIGHT_LEG_ROT=PROFILE.bind("crouch","Right Leg","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_LEFT_LEG_POS=PROFILE.bind("crouch","Left Leg","position");
    private static final BlackwatchReferenceProfile.Track CROUCH_RIGHT_LEG_POS=PROFILE.bind("crouch","Right Leg","position");
    private static final BlackwatchReferenceProfile.Track FIRE_ROT=PROFILE.bind("shoot_standing","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track FIRE_POS=PROFILE.bind("shoot_standing","Two Hand Carry","position");
    private static final BlackwatchReferenceProfile.Track CROUCH_FIRE_ROT=PROFILE.bind("shoot_crouching","Two Hand Carry","rotation");
    private static final BlackwatchReferenceProfile.Track CROUCH_FIRE_POS=PROFILE.bind("shoot_crouching","Two Hand Carry","position");
    private static final Vec ZERO=new Vec(0,0,0),SEGMENT=new Vec(0,6,0),WAIST=new Vec(0,12,0),CARRY=vec(PROFILE.vector("carry_origin"));
    // The author's negative-X "Left Arm" becomes the native right arm, not the other way round.
    private static final Reference MAIN=reference("Left",new Vec(-6,0,0)),SUPPORT=reference("Right",new Vec(6,0,0));
    private static final double REACH=PROFILE.number("reach_limit"),AIM_LIMIT=PROFILE.number("relative_aim_limit_radians");
    private static final Vec MAGAZINE=vec(PROFILE.vector("magazine_grip"));
    private static final Matrix RIGHT_BASIS=rotation(vec(PROFILE.vector("weapon_mount_rotation"))).transpose(),LEFT_BASIS=RIGHT_BASIS.mirror();
    private static final Vec RIGHT_AIM=gripAngles(RIGHT_BASIS),LEFT_AIM=gripAngles(LEFT_BASIS);
    private static final RestGrip RIGHT_GRIP=RestGrip.of(MAIN,SUPPORT,RIGHT_BASIS);
    private static final RestGrip LEFT_GRIP=RestGrip.of(mirror(MAIN),mirror(SUPPORT),LEFT_BASIS);
    private static Vec gripAngles(Matrix basis){
        var a=basis.angles();
        return new Vec(-Math.toDegrees(a.x),Math.toDegrees(a.y),-Math.toDegrees(a.z));
    }
    private BlackwatchRigPose(){}
    private static Vec vec(double[] p){return new Vec(p[0],p[1],p[2]);}
    private static Matrix rotation(Vec r){double cx=Math.cos(r.x),sx=Math.sin(r.x),cy=Math.cos(r.y),sy=Math.sin(r.y),cz=Math.cos(r.z),sz=Math.sin(r.z);return new Matrix(cz*cy,cz*sy*sx-sz*cx,cz*sy*cx+sz*sx,sz*cy,sz*sy*sx+cz*cx,sz*sy*cx-cz*sx,-sy,cy*sx,cy*cx);}
    private static Vec nativeDegrees(Vec a){return new Vec(Math.toRadians(-a.x),Math.toRadians(a.y),Math.toRadians(-a.z));}
    private static Vec nativeDegrees(double[] a){return new Vec(Math.toRadians(-a[0]),Math.toRadians(a[1]),Math.toRadians(-a[2]));}
    private static Reference reference(String name,Vec shoulder){var upper=rotation(nativeDegrees(PROFILE.boneRotation(name+" Arm")));var lower=rotation(nativeDegrees(PROFILE.boneRotation(name+" Arm Forearm")));var elbow=shoulder.add(upper.point(SEGMENT));return new Reference(shoulder,upper,lower,elbow,elbow.add(upper.mul(lower).point(SEGMENT)));}
    private static double clamp(double x){return Double.isFinite(x)?Math.max(0,Math.min(1,x)):0;}
    private static Vec mix(Vec a,Vec b,double t){
        return new Vec(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,a.z+(b.z-a.z)*t);
    }
    private static Vec gait(BlackwatchReferenceProfile.Track walk, BlackwatchReferenceProfile.Track run,
                            double walkClock, double runClock, double weight) {
        Vec value=walk.at(walkClock);
        return weight==0 ? value : mix(value,run.at(runClock),weight);
    }
    private static Matrix betweenUnitAndTarget(Vec a,Vec to){
        Vec b=to.normal(),axis=a.cross(b);double c=Math.max(-1,Math.min(1,a.dot(b))),s=axis.length();
        if(s<1e-8)return rotation(ZERO);
        double inv=1/s,t=1-c,x=axis.x*inv,y=axis.y*inv,z=axis.z*inv;
        return new Matrix(t*x*x+c,t*x*y-s*z,t*x*z+s*y,t*x*y+s*z,t*y*y+c,t*y*z-s*x,t*x*z-s*y,t*y*z+s*x,t*z*z+c);
    }
    /** Bend towards a target while preserving the reference elbow plane and wrist twist. */
    private static Reference reach(RestArm reference,Vec target){
        Vec delta=target.sub(reference.shoulder);
        double length=delta.length(),distance=Math.max(.05,Math.min(11.999,length));
        Vec direction=length>1e-9?delta.mul(1/length):new Vec(0,1,0);
        Vec bend=reference.segment.sub(direction.mul(reference.segment.dot(direction)));
        if(bend.length()<1e-6)bend=new Vec(0,0,-1).sub(direction.mul(direction.z*-1));
        Vec elbow=reference.shoulder.addScaled(direction,distance*.5)
                .addScaled(bend.normal(),Math.sqrt(Math.max(0,36-distance*distance*.25)));
        Vec wrist=reference.shoulder.addScaled(direction,distance);
        Matrix upper=betweenUnitAndTarget(reference.upperAxis,elbow.sub(reference.shoulder)).mul(reference.upper);
        Matrix lowerWorld=betweenUnitAndTarget(reference.lowerAxis,wrist.sub(elbow)).mul(reference.lowerWorld);
        return new Reference(reference.shoulder,upper,upper.transpose().mul(lowerWorld),elbow,wrist);
    }
    private static Reference mirror(Reference p){return new Reference(p.shoulder.mirror(),p.upper.mirror(),p.lower.mirror(),p.elbow.mirror(),p.wrist.mirror());}
    private static Vec fitCarry(Vec origin,Vec front,Vec back,RestArm main,RestArm support){
        // A small translation keeps the same rigid weapon's two grips inside both fixed-shoulder reach spheres.
        // This is an explicit retargeting constraint, not an alteration of the author's animation curves.
        for(int pass=0;pass<12;pass++){
            var before=origin;
            origin=withinReach(origin,front,main.shoulder);
            origin=withinReach(origin,back,support.shoulder);
            // The two target offsets and both shoulders are fixed during the solve.
            if(origin==before)break;
        }
        return origin;
    }
    private static Vec withinReach(Vec origin,Vec grip,Vec shoulder){
        double x=origin.x+grip.x-shoulder.x,y=origin.y+grip.y-shoulder.y,z=origin.z+grip.z-shoulder.z;
        double length=Math.sqrt(x*x+y*y+z*z);
        if(!(length>REACH))return origin;
        double k=(length-REACH)/length;
        return new Vec(origin.x-x*k,origin.y-y*k,origin.z-z*k);
    }
    public static Pose solve(double yaw,double pitch,boolean leftHanded,double reloadProgress,double equippedWeight){
        return animated(yaw,pitch,leftHanded,reloadProgress,equippedWeight,0,0,0,Double.POSITIVE_INFINITY);
    }
    public static Pose animated(double yaw,double pitch,boolean leftHanded,double reloadProgress,double equippedWeight,
                                double seconds,double movement,double crouchWeight,double shotAge){
        return animated(yaw,pitch,leftHanded,reloadProgress,equippedWeight,seconds,movement,crouchWeight,shotAge,Double.POSITIVE_INFINITY);
    }
    public static Pose animated(double yaw,double pitch,boolean leftHanded,double reloadProgress,double equippedWeight,
                                double seconds,double movement,double crouchWeight,double shotAge,double meleeAge){
        return animated(yaw,pitch,leftHanded,reloadProgress,equippedWeight,seconds,movement,crouchWeight,shotAge,meleeAge,0);
    }
    public static Pose animated(double yaw,double pitch,boolean leftHanded,double reloadProgress,double equippedWeight,
                                double seconds,double movement,double crouchWeight,double shotAge,double meleeAge,double aimWeight){
        return animated(yaw,pitch,leftHanded,reloadProgress,equippedWeight,seconds,movement,crouchWeight,shotAge,meleeAge,aimWeight,Double.NaN,Double.NaN);
    }
    public static Pose animated(double yaw,double pitch,boolean leftHanded,double reloadProgress,double equippedWeight,
                                double seconds,double movement,double crouchWeight,double shotAge,double meleeAge,double aimWeight,double gaitPhase,double gaitRun){
        double weight=clamp(equippedWeight),move=clamp(movement*2),run=Double.isFinite(gaitRun)?clamp(gaitRun):clamp((movement-.55)/.3),crouch=clamp(crouchWeight);
        double walkClock=Double.isFinite(gaitPhase)?gaitPhase*PROFILE.duration("walk"):seconds,runClock=Double.isFinite(gaitPhase)?gaitPhase*PROFILE.duration("run"):seconds;
        // Standing, walking and aiming actors still use continuous clocks.
        // Only skip a channel when its contribution is exactly zero.
        Vec carryAuth=IDLE_CARRY_ROT.at(seconds),bodyAuth=ZERO,rootAuth=ZERO;
        if (move>0) {
            carryAuth=mix(carryAuth,gait(WALK_CARRY_ROT,RUN_CARRY_ROT,walkClock,runClock,run),move);
            bodyAuth=mix(ZERO,gait(WALK_TORSO_ROT,RUN_TORSO_ROT,walkClock,runClock,run),move);
            rootAuth=mix(ZERO,gait(WALK_ROOT_POS,RUN_ROOT_POS,walkClock,runClock,run),move);
        }
        Vec carryPos=IDLE_CARRY_POS.at(seconds).mul(1-move);
        Vec headAuth=IDLE_HEAD_ROT.at(seconds).mul(1-move);
        if (move*run>0) headAuth=headAuth.addScaled(RUN_HEAD_ROT.at(runClock),move*run);
        double crouchClock=movement>.04?seconds:0;
        if(crouch>0){
            bodyAuth=mix(bodyAuth,CROUCH_TORSO_ROT.at(crouchClock),crouch);
            carryAuth=mix(carryAuth,CROUCH_CARRY_ROT.at(crouchClock),crouch);
            rootAuth=mix(rootAuth,CROUCH_ROOT_POS.at(crouchClock),crouch);
            headAuth=mix(headAuth,CROUCH_HEAD_ROT.at(crouchClock),crouch);
        }
        // Raise the carried weapon and cancel its authored across-chest mount yaw.
        // Both hands are still solved against the same rigid grips below.
        double aim=clamp(aimWeight);
        if(aim>0){
            carryAuth=mix(carryAuth,leftHanded?LEFT_AIM:RIGHT_AIM,aim);
            carryPos=carryPos.add(new Vec(0,3.25,0).mul(aim));
        }
        if(Double.isFinite(shotAge)&&shotAge>=0&&shotAge<=.5){
            var shotTurn=crouch>.5?CROUCH_FIRE_ROT:FIRE_ROT;
            var shotMove=crouch>.5?CROUCH_FIRE_POS:FIRE_POS;
            carryAuth=carryAuth.add(shotTurn.at(shotAge).sub(shotTurn.at(0)));
            carryPos=carryPos.add(shotMove.at(shotAge).sub(shotMove.at(0)));
        }
        // Authored stock-strike fallback for installations without the user's local P1 curves.
        if(Double.isFinite(meleeAge)&&meleeAge>=0&&meleeAge<=1){
            double wind=smooth(meleeAge/.30)*(1-smooth((meleeAge-.30)/.15));
            double strike=smooth((meleeAge-.30)/.15)*(1-smooth((meleeAge-.5)/.5));
            double side=leftHanded?-1:1;
            bodyAuth=bodyAuth.add(new Vec(8*strike,side*(-22*wind+32*strike),0));
            carryAuth=carryAuth.add(new Vec(-12*wind+8*strike,side*(-25*wind+48*strike),side*12*strike));
            carryPos=carryPos.add(new Vec(side*1.5*strike,0,2*wind-3*strike));
        }
        double progress=clamp(reloadProgress);var reload=com.codex.blacklight.firearms.FirearmReloadMotion.sample(progress);double release=reload.release();
        double lookYaw=Double.isFinite(yaw)?yaw:0,lookPitch=Double.isFinite(pitch)?pitch:0;
        double limit=AIM_LIMIT;
        double relativeYaw=Math.max(-limit,Math.min(limit,lookYaw)),relativePitch=Math.max(-limit,Math.min(limit,lookPitch));
        var torsoRotation=nativeDegrees(bodyAuth)
                .add(new Vec(lookPitch-relativePitch,lookYaw-relativeYaw,0)).mul(weight);Matrix torso=rotation(torsoRotation);
        Vec bob=new Vec(rootAuth.x,-rootAuth.y,rootAuth.z).mul(weight),torsoPosition=bob.add(WAIST).sub(torso.point(WAIST));
        Vec carryRotation=nativeDegrees(carryAuth);
        carryRotation=carryRotation.add(new Vec(relativePitch,relativeYaw,0)).add(new Vec(reload.lower()*.16,0,(leftHanded?-1:1)*reload.lower()*-.16));
        Matrix carry=rotation(carryRotation);Vec carryPosition=CARRY.add(new Vec(carryPos.x,-carryPos.y,carryPos.z).mul(weight));
        RestGrip rest=leftHanded?LEFT_GRIP:RIGHT_GRIP;
        RestArm mainReference=rest.main,supportReference=rest.support;
        Vec front=carry.point(mainReference.grip),back=carry.point(supportReference.grip);
        carryPosition=fitCarry(carryPosition,front,back,mainReference,supportReference);
        Vec mainTarget=carryPosition.add(front);
        Vec supportTarget=carryPosition.add(back);
        if(release>0){
            Vec magazine=MAGAZINE.add(new Vec(reload.bolt()*1.6,reload.handDown()*12,-reload.handBack()*4));
            if(leftHanded)magazine=magazine.mirror();
            supportTarget=mix(supportTarget,carryPosition.add(carry.point(magazine.sub(CARRY))),release);
        }
        Reference posedMain=reach(mainReference,mainTarget),posedSupport=reach(supportReference,supportTarget);
        Arm right=poseArm(leftHanded?posedSupport:posedMain,torso,torsoPosition,weight);
        Arm left=poseArm(leftHanded?posedMain:posedSupport,torso,torsoPosition,weight);
        Vec headRotation=torso.productAngles(rotation(nativeDegrees(headAuth)))
                .add(new Vec(relativePitch,relativeYaw,0));
        Vec rLeg=ZERO,lLeg=ZERO,rPos=ZERO,lPos=ZERO;
        if(move>0){
            rLeg=gait(WALK_LEFT_LEG_ROT,RUN_LEFT_LEG_ROT,walkClock,runClock,run).mul(move);
            lLeg=gait(WALK_RIGHT_LEG_ROT,RUN_RIGHT_LEG_ROT,walkClock,runClock,run).mul(move);
        }
        if(crouch>0){
            rLeg=mix(rLeg,CROUCH_LEFT_LEG_ROT.at(crouchClock),crouch);
            lLeg=mix(lLeg,CROUCH_RIGHT_LEG_ROT.at(crouchClock),crouch);
            rPos=CROUCH_LEFT_LEG_POS.at(crouchClock).mul(crouch);
            lPos=CROUCH_RIGHT_LEG_POS.at(crouchClock).mul(crouch);
        }
        return new Pose(right,left,torsoPosition,torsoRotation,carryPosition,carryRotation,torsoPosition,headRotation,
                new Vec(-1.9,12-rPos.y,rPos.z).add(bob),nativeDegrees(rLeg),
                new Vec(1.9,12-lPos.y,lPos.z).add(bob),nativeDegrees(lLeg),ZERO,ZERO,ZERO,ZERO,leftHanded,1-release,weight);
    }
    private static Arm poseArm(Reference reference,Matrix torso,Vec torsoPosition,double weight){
        return new Arm(torsoPosition.add(torso.point(reference.shoulder)),torso.productAngles(reference.upper).mul(weight),reference.lower.angles().mul(weight));
    }
    /** Retarget original wrist/spine motion onto fixed native shoulders and one rigid firearm. */
    public static Pose original(Pose fallback,P1MilitaryMotion.Frame frame,double influence,double reloadProgress,double yaw,double pitch){
        return original(fallback,frame,influence,reloadProgress,yaw,pitch,influence);
    }
    public static Pose original(Pose fallback,P1MilitaryMotion.Frame frame,double influence,double reloadProgress,double yaw,double pitch,double legInfluence){
        return original(fallback,frame,influence,reloadProgress,yaw,pitch,legInfluence,0);
    }
    public static Pose original(Pose fallback,P1MilitaryMotion.Frame frame,double influence,double reloadProgress,double yaw,double pitch,double legInfluence,double supportRelease){
        return original(fallback,frame,influence,reloadProgress,yaw,pitch,legInfluence,supportRelease,null);
    }
    public static Pose radioOriginal(Pose base,P1MilitaryMotion motion,double progress,double weight,double yaw,double pitch){
        return original(base,motion.sample("radio",clamp(progress)*motion.frames("radio")),weight,0,yaw,pitch,0,1,motion.sample("radio",motion.frames("radio")*.5));
    }
    private static Pose original(Pose fallback,P1MilitaryMotion.Frame frame,double influence,double reloadProgress,double yaw,double pitch,double legInfluence,double supportRelease,P1MilitaryMotion.Frame gestureAnchor){
        if(frame==null||influence<=0)return fallback;
        boolean left=fallback.leftHanded;double weight=clamp(influence);
        Matrix torso=sourceDelta(frame,"Spine_3",left);
        Vec torsoPosition=WAIST.sub(torso.point(WAIST));
        RestGrip rest=left?LEFT_GRIP:RIGHT_GRIP;
        Matrix aim=rest.aim;
        RestArm main=rest.main,support=rest.support;
        Vec target=rest.anchor.add(sourceHandDelta(frame,"Wrist_R",left));
        Matrix worldGun=sourceDelta(frame,"Wrist_R",left).mul(aim);
        // Aim remains relative to the NPC, while source root travel stays server-owned.
        Matrix look=rotation(new Vec(pitch,yaw,0));worldGun=look.mul(worldGun);target=look.point(target);
        Matrix toLocal=torso.transpose();
        Matrix carry=toLocal.mul(worldGun);
        Vec localTarget=toLocal.point(target.sub(torsoPosition));
        Vec front=carry.point(main.grip),back=carry.point(support.grip);
        Vec carryPosition=fitCarry(localTarget.sub(front),front,back,main,support);
        Vec supportTarget=carryPosition.add(back);
        double release=Math.max(com.codex.blacklight.firearms.FirearmReloadMotion.sample(clamp(reloadProgress)).release(),clamp(supportRelease));
        if(release>0){
            Vec supportAnchor=rest.supportAnchor;
            Vec moving;
            if(gestureAnchor!=null){
                // Bind the middle of the source call to this rig's earpiece, retaining its head-relative approach and withdrawal.
                var offset=new org.joml.Vector3d(frame.joint("Wrist_L").position()).sub(frame.joint("Head").position());
                var anchorOffset=new org.joml.Vector3d(gestureAnchor.joint("Wrist_L").position()).sub(gestureAnchor.joint("Head").position());
                new org.joml.Quaterniond(frame.joint("Head").rotation()).invert().transform(offset);
                new org.joml.Quaterniond(gestureAnchor.joint("Head").rotation()).invert().transform(anchorOffset);
                frame.rest("Head").rotation().transform(offset.sub(anchorOffset));
                Vec relative=new Vec(offset.x*(left?-20:20),-offset.y*20,offset.z*20).add(new Vec(left?-4.7:4.7,-3.5,-.4));
                moving=torsoPosition.add(look.point(sourceDelta(frame,"Head",left).point(relative)));
            }else if(supportRelease>0){
                // A radio/impact gesture is anchored to the head, not to a magazine grip below the chest.
                var offset=new org.joml.Vector3d(frame.joint("Wrist_L").position()).sub(frame.joint("Head").position());
                Vec nativeOffset=new Vec(offset.x*(left?-20:20),-offset.y*20,offset.z*20);
                moving=torsoPosition.add(look.point(sourceDelta(frame,"Head",left).point(new Vec(0,-4,0)).add(nativeOffset)));
            }else moving=look.point(supportAnchor.add(sourceHandDelta(frame,"Wrist_L",left)));
            supportTarget=mix(supportTarget,toLocal.point(moving.sub(torsoPosition)),release);
        }
        Vec head=look.mul(sourceDelta(frame,"Head",left)).angles();
        Vec torsoBlend=blendRotation(fallback.torsoRotation,torso.angles(),weight),positionBlend=mix(fallback.torsoPosition,torsoPosition,weight);
        Vec carryBlend=blendRotation(fallback.carryRotation,carry.angles(),weight);Matrix blendedTorso=rotation(torsoBlend),blendedCarry=rotation(carryBlend);
        Vec blendedFront=blendedCarry.point(main.grip),blendedBack=blendedCarry.point(support.grip);
        Vec originBlend=fitCarry(mix(fallback.carryPosition,carryPosition,weight),blendedFront,blendedBack,main,support);
        Vec finalMain=originBlend.add(blendedFront);
        Vec finalSupport=originBlend.add(blendedBack);
        if(release>0){
            var fallbackSupport=left?fallback.right:fallback.left;
            Vec from=wrist(fallbackSupport),to=torsoPosition.add(torso.point(supportTarget));
            finalSupport=blendedTorso.transpose().point(mix(from,to,weight).sub(positionBlend));
        }
        Reference mainPose=reach(main,finalMain),supportPose=reach(support,finalSupport);
        Arm right=poseArm(left?supportPose:mainPose,blendedTorso,positionBlend,1),leftArm=poseArm(left?mainPose:supportPose,blendedTorso,positionBlend,1);
        var upper=new Pose(right,leftArm,positionBlend,torsoBlend,originBlend,carryBlend,
                mix(fallback.headPosition,torsoPosition,weight),blendRotation(fallback.headRotation,head,weight),
                fallback.rightLegPosition,fallback.rightLegRotation,fallback.leftLegPosition,fallback.leftLegRotation,
                fallback.rightKneeRotation,fallback.leftKneeRotation,fallback.rightFootRotation,fallback.leftFootRotation,left,1-release,fallback.weight);
        return BlackwatchLegPose.original(upper,frame,legInfluence);
    }
    /** Authored no-private-data radio: keep the dominant hand on its real gun and bring the other hand to the earpiece. */
    public static Pose radio(Pose base,double influence){
        double w=clamp(influence);if(w==0)return base;boolean left=base.leftHanded;
        var torso=rotation(base.torsoRotation);var reference=(left?LEFT_GRIP:RIGHT_GRIP).support;var arm=left?base.right:base.left;
        Vec ear=base.headPosition.add(rotation(base.headRotation).point(new Vec(left?-4.7:4.7,-3.5,-.4)));
        Vec local=torso.transpose().point(mix(wrist(arm),ear,w).sub(base.torsoPosition));
        var support=poseArm(reach(reference,local),torso,base.torsoPosition,1);
        return new Pose(left?support:base.right,left?base.left:support,base.torsoPosition,base.torsoRotation,base.carryPosition,base.carryRotation,
                base.headPosition,base.headRotation,base.rightLegPosition,base.rightLegRotation,base.leftLegPosition,base.leftLegRotation,
                base.rightKneeRotation,base.leftKneeRotation,base.rightFootRotation,base.leftFootRotation,left,1-w,base.weight);
    }
    /** Standing damage never borrows the source hit clip: that clip finishes lying on the ground. */
    public static Pose standingHit(Pose base,double elapsedTicks,double aimWeight){
        if(!Double.isFinite(elapsedTicks)||elapsedTicks<=0||elapsedTicks>=20)return base;
        double envelope=smooth(elapsedTicks/3)*smooth((20-elapsedTicks)/8);
        return flinch(base,envelope*(1-clamp(aimWeight)));
    }
    /** Upper-body reaction about the actual waist leaves the legs and both rigid gun grips attached. */
    public static Pose flinch(Pose base,double influence){
        double w=clamp(influence);if(w==0)return base;Matrix change=rotation(new Vec(-.22*w,.06*w,.10*w));
        Vec pivot=base.torsoPosition.add(rotation(base.torsoRotation).point(WAIST));
        Arm right=new Arm(pivot.add(change.point(base.right.shoulder.sub(pivot))),change.mul(rotation(base.right.upper)).angles(),base.right.forearm);
        Arm left=new Arm(pivot.add(change.point(base.left.shoulder.sub(pivot))),change.mul(rotation(base.left.upper)).angles(),base.left.forearm);
        return new Pose(right,left,pivot.add(change.point(base.torsoPosition.sub(pivot))),change.mul(rotation(base.torsoRotation)).angles(),base.carryPosition,base.carryRotation,
                pivot.add(change.point(base.headPosition.sub(pivot))),change.mul(rotation(base.headRotation)).angles(),base.rightLegPosition,base.rightLegRotation,base.leftLegPosition,base.leftLegRotation,
                base.rightKneeRotation,base.leftKneeRotation,base.rightFootRotation,base.leftFootRotation,base.leftHanded,base.supportWeight,base.weight);
    }
    private static Vec sourceHandDelta(P1MilitaryMotion.Frame frame,String joint,boolean left){
        var current=new org.joml.Vector3d(frame.joint(joint).position()).sub(frame.joint("Neck").position());
        var reference=new org.joml.Vector3d(frame.rest(joint).position()).sub(frame.rest("Neck").position());current.sub(reference);
        // The source has approximately 0.6 m arms; the native rig has two 6-pixel segments.
        return new Vec(current.x*(left?-20:20),-current.y*20,current.z*20);
    }
    private static Matrix sourceDelta(P1MilitaryMotion.Frame frame,String joint,boolean left){
        var q=new org.joml.Quaterniond(frame.joint(joint).rotation()).mul(new org.joml.Quaterniond(frame.rest(joint).rotation()).invert());
        q.set(-q.x,q.y,-q.z,q.w);if(left)q.set(q.x,-q.y,-q.z,q.w);
        var m=new org.joml.Matrix3d().set(q);return new Matrix(m.m00(),m.m10(),m.m20(),m.m01(),m.m11(),m.m21(),m.m02(),m.m12(),m.m22());
    }
    private static Vec wrist(Arm arm){var upper=rotation(arm.upper);return arm.shoulder.add(upper.point(new Vec(0,6,0))).add(upper.mul(rotation(arm.forearm)).point(new Vec(0,6,0)));}
    private static Vec blendRotation(Vec a,Vec b,double t){
        var q=new org.joml.Quaterniond().rotationZYX(a.z,a.y,a.x).slerp(new org.joml.Quaterniond().rotationZYX(b.z,b.y,b.x),t);
        var m=new org.joml.Matrix3d().set(q);return new Matrix(m.m00(),m.m10(),m.m20(),m.m01(),m.m11(),m.m21(),m.m02(),m.m12(),m.m22()).angles();
    }
    private static double smooth(double x){double t=clamp(x);return t*t*(3-2*t);}
}
