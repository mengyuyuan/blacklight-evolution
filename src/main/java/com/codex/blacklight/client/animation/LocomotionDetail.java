package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.WallSurfacePose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Cosmetics sampled from committed movement. Never writes to player position or velocity. */
public final class LocomotionDetail {
    private record Frame(float pitch, float turn, float roll, float spread, float idle, float left, float right) {}
    private static final Frame REST = new Frame(0,0,0,0,0,0,0);
    private Frame previous = REST, current = REST;
    private final TravelInertia inertia=new TravelInertia();
    public TravelInertia.Frame inertia(float partial){return inertia.sample(partial);}
    public void resetInertia(){inertia.reset();speed=0;previous=current=REST;}
    private float speed;
    private long last = Long.MIN_VALUE;

    public void commit(AbstractClientPlayer player, String key, Vec3 travel, BlacklightPose pose) {
        long tick = player.tickCount;
        if (tick == last) return;
        boolean continuous = tick == last + 1;
        last = tick;
        previous = continuous ? current : REST;
        float next = (float)Math.min(1.65, travel.horizontalDistance());
        float acceleration = continuous ? next-speed : 0;
        speed = next;
        boolean ground = key.startsWith("basic_idle") || key.equals("basic_walk") || key.equals("basic_run")
                || key.startsWith("basic_sprint") || key.equals("basic_turn") || key.equals("basic_brake");
        if(!continuous||player.isPassenger()||player.isSwimming()||player.isInWater()||player.getAbilities().flying)
            inertia.reset();
        else inertia.commit(travel,ground&&player.onGround(),key.equals("basic_parkour_small")
                ||key.equals("basic_wall_top")||key.equals("basic_wall_vault"),player.isCrouching(),key.startsWith("basic_wall_"));
        boolean air = key.equals("basic_fall") || key.startsWith("basic_jump_") && !key.equals("basic_jump_charge");
        if ((!ground && !air) || player.isPassenger() || player.isSwimming() || player.isFallFlying()
                || player.isInWater() || player.getAbilities().flying) {
            current = REST;
            return;
        }
        float yaw = net.minecraft.util.Mth.wrapDegrees(player.yBodyRot - player.yBodyRotO);
        float turn = (float)Math.tanh(yaw / 23F);
        float vertical = (float)player.getDeltaMovement().y;
        float pitch = pitch(air, next, acceleration, vertical);
        float bank = turn * Math.min(1, next*2);
        float spread = air ? Math.min(1, .55F*next + .45F*Math.max(0,-vertical)) : 0;
        float idle = key.startsWith("basic_idle") && next < .035F ? 1 : 0;
        float left = 0, right = 0;
        var camera = Minecraft.getInstance().getCameraEntity();
        if (ground && player.onGround() && next < .8F && (camera == null || camera.distanceToSqr(player)<32*32)) {
            var rig = BlacklightSkeleton.get();
            float scale = player.getScale() * .9375F;
            if (scale > .2F) {
                left = sampleFloor(player, sole(rig,pose,rig.legL), scale);
                right = sampleFloor(player, sole(rig,pose,rig.legR), scale);
            }
        }
        current = new Frame(mix(previous.pitch,pitch,.48F), mix(previous.turn,turn,.37F),
                mix(previous.roll,bank,.46F), mix(previous.spread,spread,.38F), mix(previous.idle,idle,.24F),
                approachFloor(previous.left,left), approachFloor(previous.right,right));
    }

    static float pitch(boolean air, float speed, float acceleration, float vertical) {
        if (air) return (float)(-.15*Math.tanh(speed*1.3) + .105*Math.tanh(vertical*1.5));
        return (float)(-.052*Math.tanh(speed*1.5) - .19*Math.tanh(acceleration*4));
    }
    private static float mix(float a, float b, float t) { return a + (b-a)*t; }
    static float approachFloor(float old, float target) {
        if (Math.abs(target-old)<.003F) return target;
        return old + Math.max(-.135F,Math.min(.255F,target-old));
    }

    /** Probe the actual collidable step, including split stair and slab shapes. */
    private static float sampleFloor(AbstractClientPlayer player, Vector3f sole, float scale) {
        var offset = new Vec3(sole.x*scale,0,sole.z*scale).yRot((float)Math.toRadians(180-player.yBodyRot));
        Vec3 center = player.position().add(offset);
        if (!player.level().hasChunkAt(BlockPos.containing(center))) return 0;
        var hit = player.level().clip(new ClipContext(center.add(0,.59,0), center.add(0,-.59,0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType()!=HitResult.Type.BLOCK || hit.isInside() || hit.getDirection()!=Direction.UP) return 0;
        float diff = (float)(hit.getLocation().y-center.y) / scale;
        return Math.abs(diff) < .008F || Math.abs(diff) > .62F ? 0 : diff;
    }

    public void apply(BlacklightSkeleton rig, BlacklightPose pose, float partial, int seed) {
        if (previous == REST && current == REST) return;
        float t = Math.max(0,Math.min(1,partial));
        float pitch = mix(previous.pitch,current.pitch,t);
        float turn = mix(previous.turn,current.turn,t);
        float bank = mix(previous.roll,current.roll,t);
        float spread = mix(previous.spread,current.spread,t);
        float idle = mix(previous.idle,current.idle,t);
        double time = last+t+seed*11.0;
        float breath = idle*(float)(Math.sin(time*.081)*.014 + Math.sin(time*.162-.5)*.003);
        float grip = idle*(float)Math.pow(.5+.5*Math.sin(time*.056),6);
        pose.orElseEmpty("Torso").rotation().rotateXYZ(.62F*pitch,-.10F*turn,-.135F*bank);
        pose.orElseEmpty("Chest").rotation().rotateXYZ(.38F*pitch+breath,-.074F*turn,-.04F*bank);
        pose.orElseEmpty("Head").rotation().rotateXYZ(-.43F*pitch-breath,.085F*turn,.065F*bank);
        side(pose,"L",1,spread,breath,grip,turn);
        side(pose,"R",-1,spread,breath,grip,turn);
        inertia.sample(t).support(pose);
        fitFeet(rig,pose,mix(previous.left,current.left,t),mix(previous.right,current.right,t));
    }

    private static void side(BlacklightPose p,String side,int sign,float spread,float breath,float grip,float turn) {
        p.orElseEmpty("Shoulder_"+side).rotation().rotateZ(sign*(breath+.035F*spread));
        p.orElseEmpty("Arm_"+side).rotation().rotateXYZ(-.115F*spread+sign*.06F*turn,sign*.032F*grip,
                sign*(.19F*spread+.45F*breath));
        // The block hand is rigid. Curl at the forearm and wrist without deforming item sockets.
        p.orElseEmpty("Hand_"+side).rotation().rotateXYZ(-.07F*grip,sign*.055F*grip,0);
    }

    static Vector3f sole(BlacklightSkeleton rig,BlacklightPose p,BlacklightSkeleton.Bone lower) {
        return rig.getBoundTransformFor(p,lower).transformPosition(new Vector3f(0,.40F,0));
    }
    static void fitFeet(BlacklightSkeleton rig, BlacklightPose pose, float left, float right) {
        if (Math.abs(left)+Math.abs(right)<.002F) return;
        Vector3f l=sole(rig,pose,rig.legL), r=sole(rig,pose,rig.legR);
        // Keep the authored swing leg free. Lower the pelvis toward a downhill
        // plant; the other leg bends to keep its own contact rather than skating.
        float supportL=plant(l.y), supportR=plant(r.y);
        float hip=Math.max(-.405F,Math.min(.055F,Math.min(left*supportL,right*supportR)*.81F
                + Math.max(0,Math.max(left*supportL,right*supportR))*.1F));
        WallSurfacePose.translate(pose,rig,0,hip,0);
        fitLeg(rig,pose,rig.thighL,rig.legL,l,left,supportL,hip);
        fitLeg(rig,pose,rig.thighR,rig.legR,r,right,supportR,hip);
    }
    private static float plant(float y) {
        float u=Math.max(0,Math.min(1,(.24F-y)/.16F));
        return u*u*(3-2*u);
    }
    private static void fitLeg(BlacklightSkeleton rig,BlacklightPose p,BlacklightSkeleton.Bone upper,
                               BlacklightSkeleton.Bone lower,Vector3f point,float floor,float support,float hip) {
        float initial=point.y+hip;
        float goal=mix(initial,floor+.012F,support);
        if (floor>0) goal=Math.max(goal,floor+.012F);
        if (Math.abs(goal-initial)<.002F) return;
        point.y=goal;
        BlacklightBoneIk.reachLimb(rig,p,upper,lower,lower,point,new Vector3f(0,.40F,0));
    }
}
