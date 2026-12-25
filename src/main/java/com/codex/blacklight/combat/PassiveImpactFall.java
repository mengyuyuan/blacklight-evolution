package com.codex.blacklight.combat;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

/**
 * NoAI mobs skip vanilla travel, even when gravity is enabled. Complete only the
 * short release we initiated. Never enable AI or move through a block to settle.
 */
final class PassiveImpactFall {
    private PassiveImpactFall() {}
    private record Release(Vec3 at, Vec3 motion, long until) {}
    private static final Map<Mob,Release> FALLING = new WeakHashMap<>();

    static void start(Mob mob, Vec3 motion) {
        if (!mob.isNoAi() || mob.isNoGravity() || !mob.isAlive() || mob.isRemoved()
                || mob.isPassenger() || !Double.isFinite(motion.lengthSqr())) return;
        FALLING.put(mob,new Release(mob.position(),motion,mob.level().getGameTime()+24));
    }

    static Vec3 step(Vec3 motion) {
        return new Vec3(motion.x*.88, Math.max(-1.65,(motion.y-.08)*.98), motion.z*.88);
    }

    static boolean settled(boolean grounded, Vec3 moved) {
        // Vanilla resolves Y before X/Z. A grazing step can land on the old
        // edge and leave it again during the horizontal part of that step.
        return grounded && moved.horizontalDistanceSqr()<1.e-10;
    }

    static void tick(Mob mob) {
        if (FALLING.isEmpty()) return;
        var drop=FALLING.remove(mob);
        if (drop==null || !mob.isNoAi() || mob.isNoGravity() || !mob.isAlive() || mob.isRemoved()
                || mob.level().getGameTime()>drop.until() || mob.isPassenger() || mob.isInWater() || mob.isInLava()
                || mob.position().distanceToSqr(drop.at())>1.e-5 || GroundSpikePin.held(mob)
                || ConsumeSystem.inFlight(mob) || ConsumeSystem.isHeldVictim(mob) || BioBombSystem.isArmed(mob)) return;
        var v=step(drop.motion());
        var center=mob.getBoundingBox().getCenter();
        var half=new Vec3(mob.getBbWidth()*.5,mob.getBbHeight()*.5,mob.getBbWidth()*.5);
        if (!BlockThrowCollision.loaded(mob.level(),center,center.add(v),half)) return;
        mob.setDeltaMovement(Vec3.ZERO);
        mob.fallDistance=0;
        mob.move(MoverType.SELF,v);
        var moved=mob.position().subtract(drop.at());
        if (mob.isRemoved() || !mob.isAlive() || settled(mob.onGround(),moved)) return;
        // Recheck support vertically at the new feet on the next tick. In the
        // air retain the actual slide, never reapply a blocked component.
        FALLING.put(mob,new Release(mob.position(),mob.onGround() ? Vec3.ZERO : moved,drop.until()));
    }

    static void forget(Mob mob) { FALLING.remove(mob); }
    static void unload(net.minecraft.server.level.ServerLevel level) { FALLING.keySet().removeIf(m->m.level()==level); }
    static void clearAll() { FALLING.clear(); }
}
