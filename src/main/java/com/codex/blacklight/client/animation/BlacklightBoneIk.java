package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original constrained CCD solver. Joint lengths and the shared bind rig remain immutable. */
public final class BlacklightBoneIk {
    private BlacklightBoneIk() { }
    /** Fit a rigid forearm mesh, whose contact does not follow wrist rotation. */
    public static void reachHand(BlacklightSkeleton skeleton,BlacklightPose pose,String side,
                                 Vector3f target,Vector3f contact,int iterations){
        var wrist=skeleton.searchJointByName("Tool_"+side);
        var hand=skeleton.searchJointByName("Hand_"+side);
        if(wrist==null||hand==null)return;
        var endpoint=new Matrix4f(skeleton.getBoundTransformFor(pose,wrist)).invert()
                .mul(skeleton.getBoundTransformFor(pose,hand)).transformPosition(new Vector3f(contact));
        reach(skeleton,pose,side,target,endpoint,iterations);
    }
    /** Exact two-segment contact. Preserve the authored elbow side and both bone lengths. */
    public static void reachTwoBone(BlacklightSkeleton skeleton,BlacklightPose pose,String side,Vector3f target,Vector3f palmLocal){
        var upper=skeleton.searchJointByName("Arm_"+side);var lower=skeleton.searchJointByName("Hand_"+side);var tip=skeleton.searchJointByName("Tool_"+side);
        reachLimb(skeleton,pose,upper,lower,tip,target,palmLocal);
    }
    static void reachLimb(BlacklightSkeleton skeleton,BlacklightPose pose,BlacklightSkeleton.Bone upper,
                          BlacklightSkeleton.Bone lower,BlacklightSkeleton.Bone tip,Vector3f target,Vector3f endpoint){
        if(upper==null||lower==null||tip==null)return;
        Vector3f shoulder=skeleton.getBoundTransformFor(pose,upper).getTranslation(new Vector3f());
        Vector3f elbow=skeleton.getBoundTransformFor(pose,lower).getTranslation(new Vector3f());
        Vector3f end=skeleton.getBoundTransformFor(pose,tip).transformPosition(endpoint,new Vector3f());
        float a=shoulder.distance(elbow),b=elbow.distance(end),distance=shoulder.distance(target);
        if(!Float.isFinite(a+b+distance)||a<1e-5F||b<1e-5F||distance<1e-5F)return;
        Vector3f forward=target.sub(shoulder,new Vector3f()).normalize();
        float reach=net.minecraft.util.Mth.clamp(distance,Math.abs(a-b)+1e-5F,a+b-1e-5F);
        float along=(a*a-b*b+reach*reach)/(2*reach),height=(float)Math.sqrt(Math.max(0,a*a-along*along));
        Vector3f bend=elbow.sub(shoulder,new Vector3f());bend.fma(-bend.dot(forward),forward);
        if(bend.lengthSquared()<1e-8F){
            if(Math.abs(forward.y)<.9F)bend.set(0,1,0);else bend.set(1,0,0);
            bend.fma(-bend.dot(forward),forward);
        }
        bend.normalize();
        Vector3f desiredElbow=new Vector3f(shoulder).fma(along,forward).fma(height,bend);
        Quaternionf scratchRot=new Quaternionf();
        Vector3f dirA=elbow.sub(shoulder,new Vector3f()).normalize();
        Vector3f dirB=desiredElbow.sub(shoulder).normalize();
        turn(skeleton,pose,upper,scratchRot.rotationTo(dirA,dirB));
        skeleton.getBoundTransformFor(pose,lower).getTranslation(elbow);
        skeleton.getBoundTransformFor(pose,tip).transformPosition(endpoint,end);
        Vector3f clamped=desiredElbow.set(shoulder).fma(reach,forward);
        dirA.set(end).sub(elbow).normalize();
        dirB.set(clamped).sub(elbow).normalize();
        turn(skeleton,pose,lower,scratchRot.rotationTo(dirA,dirB));
    }
    static void aimJoint(BlacklightSkeleton rig,BlacklightPose pose,BlacklightSkeleton.Bone pivot,
                         BlacklightSkeleton.Bone end,Vector3f target){
        var origin=rig.getBoundTransformFor(pose,pivot).getTranslation(new Vector3f());
        var from=rig.getBoundTransformFor(pose,end).getTranslation(new Vector3f()).sub(origin);
        var to=new Vector3f(target).sub(origin);
        if(from.lengthSquared()>1e-8F && to.lengthSquared()>1e-8F)
            turn(rig,pose,pivot,new Quaternionf().rotationTo(from.normalize(),to.normalize()));
    }
    static void turn(BlacklightSkeleton skeleton,BlacklightPose pose,BlacklightSkeleton.Bone bone,Quaternionf rotation){
        var local=pose.orElseEmpty(bone.getName()).rotation();
        var world=skeleton.getBoundTransformFor(pose,bone).getUnnormalizedRotation(new Quaternionf()).normalize();
        var basis=new Quaternionf(world).mul(new Quaternionf(local).invert());
        var invBasis=new Quaternionf(basis).invert();
        local.premul(invBasis.mul(rotation).mul(basis)).normalize();
    }
    public static void reach(BlacklightSkeleton skeleton, BlacklightPose pose, String side,
                             Vector3f target, Vector3f palmLocal, int iterations) {
        var wrist = skeleton.searchJointByName("Tool_" + side);
        if (wrist == null) return;
        String handName = "Hand_" + side, armName = "Arm_" + side;
        var handBone = skeleton.searchJointByName(handName);
        var armBone = skeleton.searchJointByName(armName);
        Vector3f center = new Vector3f(), palm = new Vector3f(), current = new Vector3f(), desired = new Vector3f();
        Quaternionf turn = new Quaternionf(), identity = new Quaternionf(), worldRotation = new Quaternionf(),
                invLocal = new Quaternionf(), basis = new Quaternionf(), localTurn = new Quaternionf();
        for (int i = 0; i < iterations; i++) {
            for (int j = 0; j < 2; j++) {
                var bone = j == 0 ? handBone : armBone;
                if (bone == null) continue;
                String name = j == 0 ? handName : armName;
                Matrix4f world = skeleton.getBoundTransformFor(pose, bone);
                world.getTranslation(center);
                skeleton.getBoundTransformFor(pose, wrist).transformPosition(palmLocal, palm);
                palm.sub(center, current);
                target.sub(center, desired);
                if (current.lengthSquared() < 1e-8F || desired.lengthSquared() < 1e-8F) continue;
                turn.rotationTo(current.normalize(), desired.normalize());
                // Damp large corrections to avoid elbow jitter when the target crosses the shoulder.
                identity.identity();
                turn.set(identity.slerp(turn, .7F));
                world.getUnnormalizedRotation(worldRotation).normalize();
                Quaternionf poseRotation = pose.orElseEmpty(name).rotation();
                invLocal.set(poseRotation).invert();
                basis.set(worldRotation).mul(invLocal);
                localTurn.set(basis).invert().mul(turn).mul(basis);
                poseRotation.premul(localTurn).normalize();
            }
            skeleton.getBoundTransformFor(pose, wrist).transformPosition(palmLocal, palm);
            if (palm.distanceSquared(target) < .000025F) break;
        }
    }
}
