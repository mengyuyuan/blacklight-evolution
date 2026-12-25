package com.codex.blacklight.combat;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.animation.NativeRootMotion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Single-fist ground contact. A supporting hand or the startup of a rising
 * uppercut must not trigger a second, unrelated impact at the player's feet. */
public final class HammerStroke {
    private HammerStroke() {}
    static boolean left(WeaponMove move) {
        var base=move.uncharged();
        return base==WeaponMove.HAMMER_HOOK || base==WeaponMove.HAMMER_COMBO_D;
    }

    static Vec3 tip(WeaponMove move,float seconds) {
        boolean left=left(move);
        return HammerGroundPose.tip(MotionLibrary.pose(move.id,seconds,false),
                WeaponAttackScales.sample(move.id,seconds,left),left);
    }

    static Vec3 world(Vec3 tip,Vec3 feet,float yaw,float scale) {
        return feet.add(tip.scale(scale).yRot((float)Math.toRadians(180-yaw)));
    }

    static boolean descending(Vec3 a,Vec3 b) {return b.y<a.y-.002;}

    static BlockHitResult contact(ServerPlayer actor,WeaponMove move,int tick,float offset,
                                  Vec3 oldFeet,float oldYaw,float yaw) {
        if(!actor.onGround() || !HullImpact.brace(move) || tick<move.start || tick>move.end)return null;
        float transition=MotionLibrary.transition(move.id);
        float from=NativeRootMotion.weaponClock(tick-1,offset,transition);
        float to=NativeRootMotion.weaponClock(tick,offset,transition);
        if(to<=from)return null;
        var previous=tip(move,from);
        var current=tip(move,to);
        if(!descending(previous,current))return null;
        float scale=.9375F*actor.getScale();
        var a=world(previous,oldFeet,oldYaw,scale);
        var b=world(current,actor.position(),yaw,scale);
        if(!descending(a,b))return null;
        // Do not query a column beyond the loaded area at a chunk edge.
        var level=actor.level();
        if(!level.hasChunkAt(BlockPos.containing(a))||!level.hasChunkAt(BlockPos.containing(b))
                ||!level.hasChunkAt(BlockPos.containing(a.x,a.y,b.z))
                ||!level.hasChunkAt(BlockPos.containing(b.x,b.y,a.z)))return null;
        var hit=level.clip(new ClipContext(a,b.add(0,-.012,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        return top(hit)?hit:null;
    }

    static boolean top(BlockHitResult hit) {
        return hit.getType()==HitResult.Type.BLOCK && hit.getDirection()==Direction.UP && !hit.isInside();
    }

    /** Use each hand's own support column. A gap below the knuckles leaves
     * the authored follow-through free even if the player stands on a ledge. */
    private static float support(LivingEntity actor,Vec3 feet,Vec3 tip,float yaw,float scale) {
        double low=tip.y*scale;
        if(low>1.1)return Float.NEGATIVE_INFINITY;
        var at=world(tip,feet,yaw,scale);
        var from=new Vec3(at.x,feet.y+1.12,at.z);
        var to=new Vec3(at.x,feet.y+Math.max(-1.25,low-.015),at.z);
        var hit=actor.level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        if(!top(hit))return Float.NEGATIVE_INFINITY;
        return (float)((hit.getLocation().y-feet.y)/scale)+.012F;
    }

    /** Keep the pelvis and soles in their authored tracks. A moderate amount
     * of spine extension lets the arms pivot without separating the shoulders. */
    public static void fit(LivingEntity actor,BlacklightPose pose,Vec3 feet,float yaw,
                           WeaponAttackScales.Shape right,WeaponAttackScales.Shape left) {
        float scale=.9375F*Math.max(.1F,actor.getScale());
        float rf=support(actor,feet,HammerGroundPose.tip(pose,right,false),yaw,scale);
        float lf=support(actor,feet,HammerGroundPose.tip(pose,left,true),yaw,scale);
        if(Float.isFinite(rf)||Float.isFinite(lf))
            HammerGroundPose.stabilize(pose,right,left,rf,lf,.58F);
    }
}
