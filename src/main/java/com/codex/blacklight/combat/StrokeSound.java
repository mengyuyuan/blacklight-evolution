package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One sound per physical stroke. The six-chip visual budget and the damage ledger
 * span several cuts and are deliberately independent of each other and this clock. */
final class StrokeSound {
    private int window=-1, sampled=-1;
    private boolean resolved;
    private double best;
    private BlockHitResult hit;
    private BlockState state;
    private Vec3 velocity;

    void begin(int stroke) {
        if(window==stroke)return;
        window=stroke;
        sampled=-1;
        hit=null;
        state=null;
        velocity=null;
        resolved=stroke<0;
        best=Double.POSITIVE_INFINITY;
    }
    boolean open(){return !resolved && window>=0 && sampled<0;}
    boolean pending(){return hit!=null;}
    boolean wall(){return hit!=null&&hit.getDirection()!=Direction.UP;}
    boolean claim(int tick,boolean anotherSample,boolean receiver) {
        if(resolved||window<0)return false;
        if(receiver){resolved=true;return false;}
        if(sampled<0)sampled=tick;
        if(tick==sampled&&anotherSample)return false;
        resolved=true;
        return true;
    }
    void offer(ServerPlayer player,BlockHitResult h,BlockState material,Vec3 path) {
        if(!open()||h.isInside())return;
        var pos=h.getLocation();
        // A low corner of a wide volume often brushes the very block supporting the
        // player. Actual downpunches, landings and eruptions own that floor sound.
        if(h.getDirection()==Direction.UP && pos.y<=player.getY()+.09)return;
        double d=pos.distanceToSqr(player.getEyePosition());
        if(!Double.isFinite(d)||d>=best||path.lengthSqr()<1.e-8)return;
        hit=h;
        state=material;
        velocity=path.normalize();
        best=d;
    }
    static Vec3 boundsTravel(LocalWeaponMotion.ContactBounds prev,LocalWeaponMotion.ContactBounds next,
                             float yaw, Vec3 feetDelta) {
        if(prev==null||next==null)return Vec3.ZERO;
        var front=Vec3.directionFromRotation(0,yaw);
        var right=new Vec3(-front.z,0,front.x);
        return feetDelta.add(front.scale(next.maxForward()-prev.maxForward()))
                .add(right.scale((next.minRight()+next.maxRight()-prev.minRight()-prev.maxRight())*.5))
                .add(0,(next.minUp()+next.maxUp()-prev.minUp()-prev.maxUp())*.5,0);
    }
    void resolve(ServerPlayer player,WeaponMove move,PowerForm form,int tick,float yaw,
                 Vec3 feetDelta,WeaponCutContact.Sweep sweep,boolean receiver,float charge) {
        if(resolved||window<0)return;
        if(receiver){claim(tick,false,true);hit=null;return;}
        if(hit==null)return;
        if(sampled<0) {
            // Reuse this tick's mesh samples, never request a second animation pose.
            var measured=sweep.contactVelocity(hit.getLocation());
            if(measured.lengthSqr()<1.e-5 && tick>move.start)
                measured=boundsTravel(AttackReach.bounds(player,move,tick-1),AttackReach.bounds(player,move,tick),yaw,feetDelta);
            if(measured.lengthSqr()>.0036)velocity=measured;
        }
        // One extra tick at most lets a receiver in front of a wall win the same sweep.
        if(!claim(tick,move.cutIndex(tick+1)==window,false))return;
        if(!player.level().hasChunkAt(hit.getBlockPos())||player.level().getBlockState(hit.getBlockPos())!=state){
            hit=null;
            return;
        }
        double effort=(WeaponImpact.finisher(move)?1.34:1)*(1+.85*ContactResponse.bound(charge,0,1));
        ContactAudio.terrain(player,WeaponMove.soundForm(form,move),hit,velocity,effort,1.0,1.0,false);
        // Keep only the face for hammer floor arbitration; don't retain the block snapshot.
        state=null;
    }
}
