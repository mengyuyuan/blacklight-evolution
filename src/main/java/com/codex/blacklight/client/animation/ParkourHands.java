package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.movement.WallPoseState;
import com.codex.blacklight.movement.WallTraversal;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Pin a palm to a real lip for the push, then release it as the hips pass over. */
public final class ParkourHands {
    private record Plant(long tick, Vec3 left, Vec3 right) {}
    private static final java.util.Map<LivingEntity,Plant> PLANTS = new java.util.WeakHashMap<>();
    private ParkourHands() {}

    public static void commit(LivingEntity actor, boolean crossing) {
        if (!crossing) { PLANTS.remove(actor); return; }
        var wall=WallPoseState.get(actor);
        if (wall==null || wall.retiring() || wall.mode()!=WallTraversal.Mode.PARKOUR || PLANTS.containsKey(actor)) return;
        Vec3 origin=new Vec3(actor.xo,actor.yo+.19,actor.zo);
        Vec3 inward=new Vec3(-wall.normalX(),0,-wall.normalZ());
        var face=actor.level().clip(new ClipContext(origin,origin.add(inward.scale(1.15)),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        if (face.getType()!=HitResult.Type.BLOCK || face.getDirection().getAxis().isVertical()) return;
        Vec3 plane=face.getLocation().add(inward.scale(.085));
        Vec3 tangent=new Vec3(inward.z,0,-inward.x);
        Vec3 middle=top(actor,plane);
        if (middle==null) return;
        Vec3 left=top(actor,plane.add(tangent.scale(.215)));
        Vec3 right=top(actor,plane.add(tangent.scale(-.215)));
        if (left!=null && Math.abs(left.y-middle.y)>.11) left=null;
        if (right!=null && Math.abs(right.y-middle.y)>.11) right=null;
        if (left==null && right==null) left=middle; // single post
        PLANTS.put(actor,new Plant(actor.tickCount,left,right));
    }

    private static Vec3 top(LivingEntity actor, Vec3 plane) {
        var hit=actor.level().clip(new ClipContext(plane.add(0,2.02,0),plane.add(0,.08,0),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        if (hit.getType()!=HitResult.Type.BLOCK || hit.isInside() || hit.getDirection()!=Direction.UP) return null;
        return hit.getLocation().add(0,.035,0);
    }

    static float weight(float age,double lipHeight) {
        float enter=BiomassSurface.smooth(age/1.05F);
        float release=BiomassSurface.smooth((float)((lipHeight+.08)/.48));
        return enter*release*BiomassSurface.smooth((4.2F-age)/1.35F);
    }

    static void apply(LivingEntity actor,BlacklightSkeleton rig,BlacklightPose pose,float partial) {
        var plant=PLANTS.get(actor);
        if (plant==null) return;
        Vec3 origin=actor.getPosition(partial);
        Vec3 hand=plant.left!=null ? plant.left : plant.right;
        float w=weight(actor.tickCount-plant.tick+partial,hand.y-origin.y);
        if (w<=.001F) return;
        float yaw=BlacklightRenderPose.facing(actor,partial);
        var inverse=new Matrix4f().rotationY((float)Math.toRadians(180-yaw)).scale(.9375F*actor.getScale()).invert();
        if (plant.left!=null) reach(rig,pose,"L",inverse,plant.left.subtract(origin),w);
        if (plant.right!=null) reach(rig,pose,"R",inverse,plant.right.subtract(origin),w);
    }

    private static void reach(BlacklightSkeleton rig,BlacklightPose pose,String side,Matrix4f inverse,Vec3 delta,float weight) {
        Vector3f target=inverse.transformDirection(new Vector3f((float)delta.x,(float)delta.y,(float)delta.z));
        var arm=pose.orElseEmpty("Arm_"+side).rotation();
        var hand=pose.orElseEmpty("Hand_"+side).rotation();
        var oldArm=new org.joml.Quaternionf(arm);
        var oldHand=new org.joml.Quaternionf(hand);
        BlacklightBoneIk.reachTwoBone(rig,pose,side,target,new Vector3f());
        arm.set(oldArm.slerp(arm,weight)).normalize();
        hand.set(oldHand.slerp(hand,weight)).normalize();
    }
}
