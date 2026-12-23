package com.codex.blacklight.client.renderer;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import java.util.IdentityHashMap;

/**
 * Death notifications and fatal impact payloads can be delivered in either order.
 * Dispatch the original physics callback once for ordinary deaths. An intact
 * physical body and a cut body both outlive removal of the native entity.
 * No per-entity polling when the optional mod is absent.
 */
public final class PhysicsDeathBridge {
    private static final int MAX_WAITING = 128;
    private static final IdentityHashMap<LivingEntity, Entry> WAITING = new IdentityHashMap<>();
    // Identity matters: an entity id can be reused by a new spawn.
    private static final IdentityHashMap<LivingEntity, Long> DELEGATED = new IdentityHashMap<>();
    private static long scenePass;
    private record Entry(long at, Runnable original, FrameGate gate) {}

    // A client catching up can run ten ticks between two rendered frames.
    // Always give the mesh collector a real, non-shadow entity pass after the payload arrived.
    static final class FrameGate {
        private long sincePass;
        private boolean capturing;

        FrameGate(long pass) { sincePass = pass; }

        boolean release(long age, boolean pending, long pass) {
            if (pending && !capturing) {
                capturing = true;
                sincePass = pass;
            }
            // If no usable view is ever drawn, hand back before vanilla removes the entity.
            return age >= 16 || pass != sincePass && ready(age, capturing);
        }
    }

    static void afterEntities() {
        if (!WAITING.isEmpty() && !com.codex.blacklight.client.ShaderPackCompat.shadowPass()) scenePass++;
    }

    private PhysicsDeathBridge() {}

    static boolean delegated(LivingEntity mob) {
        return !DELEGATED.isEmpty() && DELEGATED.containsKey(mob);
    }

    private static void handOff(LivingEntity mob, long now) {
        // Record the decision before the original callback renders the mob.
        // Its render and any delayed impact must not construct a second body.
        DELEGATED.put(mob, now);
        AdaptiveRagdoll.yieldDeath(mob);
    }

    public static boolean offer(Level level, LivingEntity mob, Runnable original) {
        if (level == null || !level.isClientSide || mob == null || mob instanceof Player) return false;
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread() || mc.level != level || mob.level()!=level) return false;
        if (delegated(mob) || WAITING.containsKey(mob) || AdaptiveRagdoll.ownsDeath(mob)) return true;
        if (mob.isRemoved() || !AdaptiveRagdoll.supports(mob)) return false;
        if (mob.isInvisible() || mc.player==null || mc.player.distanceToSqr(mob)>64*64 || WAITING.size()>=MAX_WAITING) {
            handOff(mob,level.getGameTime());
            return false;
        }
        WAITING.put(mob,new Entry(level.getGameTime(), original, new FrameGate(scenePass)));
        return true;
    }

    static void tick(Level level, long now) {
        if (!DELEGATED.isEmpty()) DELEGATED.entrySet().removeIf(entry -> {
            var mob=entry.getKey();
            long age=now-entry.getValue();
            return mob.isRemoved() || mob.level()!=level || age<0 || age>120 || age>1 && mob.isAlive();
        });
        if (WAITING.isEmpty()) return;
        var it = WAITING.entrySet().iterator();
        java.util.ArrayList<Runnable> callbacks = null;
        while (it.hasNext()) {
            var entry=it.next();
            var mob=entry.getKey();
            var job=entry.getValue();
            if (level!=mob.level() || mob.isRemoved() || now<job.at() || AdaptiveRagdoll.ownsDeath(mob)) {
                it.remove();
                continue;
            }
            if (!job.gate().release(now-job.at(), AdaptiveRagdoll.awaitingBody(mob), scenePass)) continue;
            it.remove();
            handOff(mob,now);
            if (callbacks==null) callbacks=new java.util.ArrayList<>();
            callbacks.add(job.original());
        }
        // Independent of the map iterator: the original mod is allowed to render entities recursively.
        if (callbacks!=null) for (var callback : callbacks) callback.run();
    }

    static boolean ready(long age, boolean awaitingBody) {
        return age >= (awaitingBody ? 6 : 2);
    }
    static void clear() { WAITING.clear(); DELEGATED.clear(); scenePass=0; }
}
