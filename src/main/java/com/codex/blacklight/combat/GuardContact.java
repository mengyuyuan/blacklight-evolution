package com.codex.blacklight.combat;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.power.UtilityPowerSystem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/**
 * Result of one synchronous impact. Forge can return true after LivingHurtEvent
 * cancelled all damage. Durability deltas alone cannot identify a parry (refund)
 * or distinguish an exact break from overflow. Read the actual shield decision.
 */
public enum GuardContact {
    REJECTED, SHIELD, BODY;

    private static final ThreadLocal<Attempt> CURRENT = new ThreadLocal<>();

    private static final class Attempt {
        final ServerPlayer target;
        final DamageSource source;
        GuardContact decision;

        Attempt(ServerPlayer target, DamageSource source) {
            this.target = target;
            this.source = source;
        }

        boolean matches(ServerPlayer victim, DamageSource event) {
            if (target != victim) return false;
            // Apex may wrap the source to change its tags on dispatch.
            return event == source || source.getEntity() != null && source.getEntity() == event.getEntity()
                    && source.getDirectEntity() == event.getDirectEntity();
        }
    }

    /** The guard reports only a complete interception. Overflow follows normal damage handling. */
    public static void intercepted(ServerPlayer victim, DamageSource source, boolean guarded) {
        Attempt current = CURRENT.get();
        if (current != null && current.matches(victim, source))
            current.decision = guarded ? SHIELD : REJECTED;
    }

    static GuardContact resolve(boolean accepted, GuardContact decision) {
        return decision != null ? decision : accepted ? BODY : REJECTED;
    }

    public static GuardContact weapon(Entity target, DamageSource source, float damage) {
        return apply(target, source, damage, true);
    }

    public static GuardContact direct(Entity target, DamageSource source, float damage) {
        return apply(target, source, damage, false);
    }

    private static GuardContact apply(Entity target, DamageSource source, float damage, boolean boosted) {
        // The horde path has no per-target allocation and no thread-local access.
        if (!(target instanceof ServerPlayer player) || !UtilityPowerSystem.shieldReady(player))
            return resolve(dispatch(target, source, damage, boosted), null);
        Attempt outer = CURRENT.get();
        Attempt attempt = new Attempt(player, source);
        CURRENT.set(attempt);
        try {
            boolean accepted = dispatch(target, source, damage, boosted);
            return resolve(accepted, attempt.decision);
        } finally {
            if (outer == null) CURRENT.remove();
            else CURRENT.set(outer);
        }
    }

    private static boolean dispatch(Entity target, DamageSource source, float damage, boolean boosted) {
        return boosted ? ParasiteSupremacy.hurt(target, source, damage) : target.hurt(source, damage);
    }
}
