package com.codex.blacklight.combat;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.animation.NativePlayerActionBackend;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Last line of defence against input locks that outlive their owner. Every lock
 * (weapon visual, grab/consume flag, devastator, long sessions) is checked each
 * server tick against the system that is supposed to own it; an orphaned or
 * runaway lock is released and synchronized, and the cause is logged.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ActionLockWatchdog {
    /** No ordinary action lasts this long; a charged hold auto-releases far sooner. */
    static final int WEAPON_SESSION_LIMIT = 400;
    static final int CONSUME_LOCK_LIMIT = 260;
    static final int DEVASTATOR_GROUND_LIMIT = 320;
    static final int ORPHAN_GRACE = 3;
    private static final class LockAges {
        int weapon,grab,grounded;
    }
    private static final Map<ServerPlayer,LockAges> AGES=new WeakHashMap<>();

    /** A long dive can legitimately outlast the entire grounded timeout.
     * Count only consecutive grounded lock ticks and never inherit time from a prior session. */
    static int groundedAge(int previous,int sessionAge,boolean lockedOnGround) {
        return lockedOnGround && sessionAge>=0 ? Math.min(previous+1,sessionAge) : 0;
    }

    private ActionLockWatchdog() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p) || p.isRemoved() || !ModAttachments.available(p)) return;
        var age = AGES.computeIfAbsent(p, k -> new LockAges());

        // 1. Weapon visual without any owning session: the client keeps clearing input.
        var visual = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL);
        if (visual.spec() != null && !WeaponCombatSystem.active(p) && !DevastatorSystem.active(p)) {
            if (++age.weapon >= ORPHAN_GRACE) {
                warn(p, "orphaned weapon visual " + visual.spec().id);
                com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL, WeaponVisual.EMPTY);
                if (com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).action() == ClawCombatState.Action.TRANSFORM)
                    com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).reset();
                NativePlayerActionBackend.clear(p);
                age.weapon = 0;
            }
        } else age.weapon = 0;

        // 2. Grab/consume flag without a consume session or a held block.
        boolean consuming = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING);
        int stage = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GRAB_STAGE);
        if ((consuming || stage != ConsumeVisual.NONE) && !ConsumeSystem.active(p)
                && BlockThrowSystem.held(p) == null) {
            if (++age.grab >= ORPHAN_GRACE) {
                warn(p, "orphaned grab lock consuming=" + consuming + " stage=" + stage);
                BlockThrowSystem.clear(p);
                age.grab = 0;
            }
        } else age.grab = 0;

        // 3. Owned but runaway sessions.
        int weaponAge = WeaponCombatSystem.sessionAge(p);
        if (weaponAge > WEAPON_SESSION_LIMIT) {
            warn(p, "weapon session exceeded " + WEAPON_SESSION_LIMIT + " ticks");
            WeaponCombatSystem.cancel(p);
        }
        int consumeAge = ConsumeSystem.sessionAge(p);
        if (consumeAge > CONSUME_LOCK_LIMIT && consuming && ConsumeVisual.blocksInput(stage)) {
            warn(p, "consume stage " + stage + " held input for " + consumeAge + " ticks");
            ConsumeSystem.cancel(p);
        }
        int sessionAge = DevastatorSystem.sessionAge(p);
        age.grounded = groundedAge(age.grounded,sessionAge,sessionAge>=0 && p.onGround() && DevastatorSystem.busy(p));
        if (age.grounded > DEVASTATOR_GROUND_LIMIT) {
            warn(p, "devastator kept a grounded body for " + age.grounded + " ticks");
            DevastatorSystem.cancel(p);
        }
    }

    /** Death never carries an action into the next life or a corpse-held lock. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p)) return;
        releaseAll(p);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) releaseAll(p);
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) releaseAll(p);
    }

    public static void releaseAll(ServerPlayer p) {
        if (!ModAttachments.available(p)) return;
        WeaponCombatSystem.cancel(p);
        DevastatorSystem.cancel(p);
        ConsumeSystem.cancelTails(p);
        ConsumeSystem.cancel(p);
        p.getPersistentData().remove("GreeneGrasp");
        var block = BlockThrowSystem.held(p);
        if (block != null) block.drop();
        BlockThrowSystem.clear(p);
        if (com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL).spec() != null) {
            com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WEAPON_VISUAL, WeaponVisual.EMPTY);
        }
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).reset();
        com.codex.blacklight.movement.PrototypeMovementSystem.suspendForTransport(p);
        AGES.remove(p);
    }

    private static void warn(ServerPlayer p, String reason) {
        BlacklightNeoMod.LOGGER.warn("Action lock watchdog released {}: {}", p.getGameProfile().getName(), reason);
    }
}
