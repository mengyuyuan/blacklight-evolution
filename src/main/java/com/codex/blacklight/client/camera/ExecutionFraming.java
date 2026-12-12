package com.codex.blacklight.client.camera;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Select a clear shoulder for paired actions. Never sends a facing change to the server. */
final class ExecutionFraming {
    private LivingEntity receiver;
    private long searched = Long.MIN_VALUE, sampled = Long.MIN_VALUE;
    private int side;
    private double blend;

    void reset() {
        searched = sampled = Long.MIN_VALUE;
        receiver = null;
        side = 0;
        blend = 0;
    }

    private boolean held(LocalPlayer p, LivingEntity target) {
        if (target == null || target.isRemoved() || target.level()!=p.level()) return false;
        var visual = ModAttachments.peekData(target, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        return visual.active() && visual.consumerId() == p.getId();
    }

    LivingEntity target(LocalPlayer p, boolean grapple) {
        if (!grapple) {
            receiver = null;
            searched = sampled = Long.MIN_VALUE;
            return null;
        }
        long tick = p.level().getGameTime();
        if (searched != tick) {
            searched = tick;
            if (!held(p,receiver)) {
                receiver = null;
                var candidates=p.level().getEntitiesOfClass(LivingEntity.class,p.getBoundingBox().inflate(18));
                for (var e : candidates) if (e!=p && held(p,e)) {receiver=e; break;}
            }
        }
        return receiver;
    }

    Vec3 adjust(LocalPlayer p, Vec3 anchor, Vec3 position, Vec3 forward, double desired,
                float partial, double dt, boolean manual) {
        if (manual) {
            side = 0;
            blend = 0;
            sampled = Long.MIN_VALUE;
            return position;
        }
        if (receiver==null && Math.abs(blend)<.001) {side=0;blend=0;return position;}
        var right = new Vec3(-forward.z,0,forward.x).normalize();
        long tick = p.level().getGameTime();
        if (receiver == null) side = 0;
        else if (sampled != tick) {
            sampled = tick;
            var focus = p.getPosition(partial).add(0,p.getBbHeight()*.62,0)
                    .lerp(receiver.getPosition(partial).add(0,receiver.getBbHeight()*.54,0),.30);
            var ideal = anchor.subtract(forward.scale(desired));
            var area = new AABB(anchor,ideal).inflate(2.2);
            var blockers = p.level().getEntitiesOfClass(LivingEntity.class,area,
                    e -> e!=p && e!=receiver && !e.isInvisible() && !e.isSpectator() && e.isAlive());
            var offset = right.scale(Math.min(1.35,desired*.48));
            double center = score(p,anchor,ideal,focus,blockers);
            if (center >= .99) side=0;
            else side = TraversalLens.shoulder(center,
                    score(p,anchor,ideal.subtract(offset),focus,blockers),
                    score(p,anchor,ideal.add(offset),focus,blockers),side);
        }
        blend += (side-blend)*-Math.expm1(-dt/.14);
        if (Math.abs(blend)<.001) return position;
        // Ease away from an obstruction. The final camera safety sweep still clips this candidate.
        var shoulder = position.add(right.scale(Math.min(1.35,desired*.48)*blend));
        var eye = anchor.subtract(forward.scale(desired)).add(right.scale(Math.min(1.35,desired*.48)*blend));
        var hit = p.level().clip(new ClipContext(anchor,eye,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,p));
        if (hit.getType()!=HitResult.Type.MISS) return shoulder;
        return shoulder.lerp(eye, Math.abs(blend));
    }

    private static double score(LocalPlayer p, Vec3 anchor, Vec3 eye, Vec3 focus, java.util.List<LivingEntity> blockers) {
        var hit = p.level().clip(new ClipContext(anchor,eye,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,p));
        double value = hit.getType()==HitResult.Type.MISS ? 1 :
                anchor.distanceTo(hit.getLocation())/Math.max(.01,anchor.distanceTo(eye))*.78;
        if (p.level().clip(new ClipContext(eye,focus,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,p))
                .getType()!=HitResult.Type.MISS) value -= .45;
        for (var e : blockers) {
            AABB box=e.getBoundingBox().inflate(.08);
            if (box.contains(eye) || box.clip(eye,focus).isPresent()) {value-=.51;break;}
        }
        return value;
    }
}
