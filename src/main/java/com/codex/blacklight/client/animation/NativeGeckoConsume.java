package com.codex.blacklight.client.animation;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.model.GeoModel;

public final class NativeGeckoConsume {
    private NativeGeckoConsume() {}
    public static boolean apply(GeoModel<?> model,LivingEntity entity,float partial) {
        var visual=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);if(!visual.active())return false;
        if(entity instanceof com.codex.blacklight.entity.EncounterMob mob&&mob.kind()==com.codex.blacklight.entity.EncounterKind.FLYER){
            FlyerCarryPose.apply(model,mob,partial);
            ReceiverPoseDiagnostics.record(entity,model,com.codex.blacklight.combat.GrappleMotion.sceneKey(entity,visual),com.codex.blacklight.combat.FlyerMotion.table().bones.length);
            return true;
        }
        boolean large=com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage());
        if(large && HeavyConsume.brood(entity))return false;
        java.util.Optional<double[]> projection=large && HeavyConsume.braced(entity)
                ? java.util.Optional.empty() : com.codex.blacklight.combat.ConsumePlacementTrack.projection(com.codex.blacklight.combat.GrappleMotion.sceneKey(entity,visual),com.codex.blacklight.combat.GrappleMotion.receiverProgress(entity,visual,partial));
        var bones=model.getAnimationProcessor().getRegisteredBones();
        if(bones.isEmpty())return false;
        var root=model.getAnimationProcessor().getBone("root");
        if(root!=null){var bind=root.getInitialSnapshot();root.updateRotation(bind.getRotX(),bind.getRotY(),bind.getRotZ());}
        if (visual.stage() == com.codex.blacklight.combat.ConsumeVisual.HUNTER_CONSUME && HeavyConsume.braced(entity)) {
            int joints = HeavyGeckoPose.apply(model, entity, visual, partial);
            if (joints > 0) {
                ReceiverPoseDiagnostics.record(entity, model, visual.heavyMove().name(), joints);
                return true;
            }
        }
        var worlds=new java.util.IdentityHashMap<software.bernie.geckolib.core.animatable.model.CoreGeoBone,org.joml.Quaternionf>();
        int bound=0;
        if(projection.isPresent()){
            double[] frame=projection.get();
            for(var bone:bones){
                int joint=classifyBone(bone.getName());if(joint<0)continue;
                var q=com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(frame,7+joint*4);
                // Projection is in vanilla's Y-down model space; Gecko's geometry uses Y-up.
                q.set(-q.x,q.y,-q.z,q.w);
                boolean support=joint==4||joint==5||joint==9||joint==10;
                q=new org.joml.Quaternionf().slerp(q,large?(support?0:.85F):1);
                applyBoneWorld(bone,q,worlds);
                bound++;
            }
            if(bound>0){
                ReceiverPoseDiagnostics.record(entity,model,com.codex.blacklight.combat.GrappleMotion.sceneKey(entity,visual),bound);
                return true;
            }
        }
        var pose=ConsumeVictimPose.reaction(entity,partial);
        float time=entity.level().getGameTime()+partial;
        for(var bone:bones){
            String name=bone.getName();
            if(name.equalsIgnoreCase("root"))continue;
            int joint=classifyBone(name);
            var q=proceduralJoint(name,joint,pose,time,large);
            if(q==null)continue;
            applyBoneWorld(bone,q,worlds);
            bound++;
        }
        if(bound==0){
            for(var bone:bones){
                if(bone.getName().equalsIgnoreCase("root"))continue;
                if(bone.getParent()!=null&&!bone.getParent().getName().equalsIgnoreCase("root"))continue;
                var q=new org.joml.Quaternionf().rotationZYX(pose.twist()*.24F,pose.twist()*.18F,-pose.bend()*.32F);
                applyBoneWorld(bone,q,worlds);
                bound++;
            }
        }
        ReceiverPoseDiagnostics.record(entity,model,com.codex.blacklight.combat.GrappleMotion.sceneKey(entity,visual),bound);
        return bound>0;
    }
    private static int classifyBone(String name){
        return switch(name){
            case "hips"->6;
            case "torso","body"->1;
            case "head"->0;
            case "right_arm"->2;
            case "left_arm"->3;
            case "right_forearm"->7;
            case "left_forearm"->8;
            case "right_thigh","right_leg"->4;
            case "left_thigh","left_leg"->5;
            case "right_shin"->9;
            case "left_shin"->10;
            default->ReceiverModelPose.joint(name);
        };
    }
    private static org.joml.Quaternionf proceduralJoint(String name,int joint,com.codex.blacklight.combat.ConsumeReaction.Pose pose,float time,boolean mounted){
        if(joint<0)return null;
        String lower=name.toLowerCase(java.util.Locale.ROOT);
        float pitch=0,yaw=0,roll=0;
        if(joint==0){
            if(lower.contains("jaw")||lower.contains("mouth")||lower.contains("mandible")){
                pitch=(Math.max(0F,-pose.bend())+Math.abs(pose.twist())*.45F)*.55F;
            }else{
                pitch=-(pose.head()+pose.bend()*.35F);
                yaw=pose.twist()*.42F;roll=pose.twist()*.24F;
            }
        }else if(joint==1){
            pitch=-pose.bend()*.52F;roll=pose.twist()*.42F;yaw=pose.twist()*.16F;
        }else if(joint==6){
            pitch=pose.bend()*.30F-pose.slump()*.24F;
            yaw=(float)Math.sin(time*.55F)*.28F+pose.twist()*.32F;
        }else if(joint==2||joint==3||joint==7||joint==8){
            float sign=joint==3||joint==8?1F:-1F;
            pitch=Math.abs(pose.brace())*.70F+pose.bend()*.22F;
            roll=sign*(.22F+Math.abs(pose.brace())*.52F);
        }else if(joint==4||joint==5||joint==9||joint==10){
            pitch=mounted?(float)Math.sin(time*.48F+(joint==5||joint==10?1.5F:0F))*.14F:-pose.kick()*.62F;
        }
        return new org.joml.Quaternionf().rotationZYX(roll,yaw,pitch);
    }
    private static void applyBoneWorld(software.bernie.geckolib.core.animatable.model.CoreGeoBone bone,org.joml.Quaternionf q,
            java.util.Map<software.bernie.geckolib.core.animatable.model.CoreGeoBone,org.joml.Quaternionf> worlds){
        var world=new org.joml.Quaternionf(q).mul(bindWorld(bone));worlds.put(bone,world);
        var parent=bone.getParent();
        var parentWorld=parent==null?new org.joml.Quaternionf():worlds.getOrDefault(parent,bindWorld(parent));
        var local=new org.joml.Quaternionf(parentWorld).invert().mul(world);
        var angles=local.getEulerAnglesZYX(new org.joml.Vector3f());
        bone.updateRotation(angles.x,angles.y,angles.z);
    }
    private static org.joml.Quaternionf bindWorld(software.bernie.geckolib.core.animatable.model.CoreGeoBone bone){
        var bind=bone.getInitialSnapshot();
        var local=new org.joml.Quaternionf().rotationZYX(bind.getRotZ(),bind.getRotY(),bind.getRotX());
        return bone.getParent()==null?local:bindWorld(bone.getParent()).mul(local);
    }
}
