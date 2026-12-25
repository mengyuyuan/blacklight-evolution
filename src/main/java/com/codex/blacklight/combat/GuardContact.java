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

    // Forge calls LivingHurtEvent inside actuallyHurt, after setting the cooldown but
    // before the hurt animation, knockback and attacker's post-hit processing. Give
    // each vanilla invocation its own entry. An unrelated counter-hit must never
    // stop the outer attack, even when both run synchronously in one tick.
    public static final class Attempt implements AutoCloseable {
        private final ServerPlayer target;
        private final DamageSource source;
        private final Attempt parent;
        private final boolean vanilla;
        private final float priorDamage;
        private final int priorCooldown;
        private GuardContact decision;

        private Attempt(ServerPlayer target, DamageSource source, boolean vanilla, float priorDamage) {
            this.target = target;
            this.source = source;
            this.vanilla = vanilla;
            this.priorDamage = priorDamage;
            priorCooldown = target.invulnerableTime;
            parent = CURRENT.get();
            CURRENT.set(this);
        }

        @Override public void close() {
            if (parent == null) CURRENT.remove();
            else {
                CURRENT.set(parent);
                if (vanilla && !parent.vanilla && decision != null && parent.matches(target, source))
                    parent.decision = decision;
            }
        }

        public float priorDamage() { return priorDamage; }
        public int priorCooldown() { return priorCooldown; }

        boolean matches(ServerPlayer victim, DamageSource event) {
            if (target != victim) return false;
            // Apex may wrap the source to change its tags on dispatch.
            return event == source || source.getEntity() != null && source.getEntity() == event.getEntity()
                    && source.getDirectEntity() == event.getDirectEntity();
        }
    }

    public static Attempt openVanilla(ServerPlayer target, DamageSource source, float priorDamage) {
        return new Attempt(target, source, true, priorDamage);
    }

    public static Attempt stoppedVanilla(ServerPlayer target, DamageSource source) {
        var hit = CURRENT.get();
        return hit != null && hit.vanilla && hit.decision != null && hit.matches(target, source) ? hit : null;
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
        try (var attempt = new Attempt(player, source, false, 0)) {
            boolean accepted = dispatch(target, source, damage, boosted);
            return resolve(accepted, attempt.decision);
        }
    }

    private static boolean dispatch(Entity target, DamageSource source, float damage, boolean boosted) {
        return boosted ? ParasiteSupremacy.hurt(target, source, damage) : target.hurt(source, damage);
    }
}
