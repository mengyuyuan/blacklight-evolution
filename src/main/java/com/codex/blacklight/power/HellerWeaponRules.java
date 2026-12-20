package com.codex.blacklight.power;

import net.minecraft.world.phys.Vec3;

/**
 * Pure server-side rules and math for Prototype 2 James Heller's signature combat mechanics:
 * Tendrils Black Hole Web, Bio-Bomb implant & detonation, and Dual-Arm Spiked Shield Perfect Parry.
 */
public final class HellerWeaponRules {
    private HellerWeaponRules() {}

    // --- Tendrils & Black Hole Web ---
    public static final int SNARE_DURATION_TICKS = 16;
    public static final double SNARE_RADIUS = 4.6D;
    public static final double SNARE_PULL_FORCE = 0.46D;
    public static final float SNARE_SNAP_DAMAGE = 6.0F;

    public static final int CROSS_TEAR_DURATION_TICKS = 26;
    public static final double CROSS_TEAR_RADIUS = 6.4D;
    public static final double CROSS_TEAR_PULL_FORCE = 0.56D;
    public static final float CROSS_TEAR_SNAP_DAMAGE = 12.0F;

    public static final int BLACK_HOLE_DURATION_TICKS = 48;
    public static final double BLACK_HOLE_RADIUS = 9.0D;
    public static final double BLACK_HOLE_PULL_FORCE = 0.58D;
    public static final float BLACK_HOLE_TICK_DAMAGE = 3.0F;
    public static final float BLACK_HOLE_SNAP_DAMAGE = 22.0F;
    public static final double BLACK_HOLE_CAST_RANGE = 12.0D;
    public static final int TENDRIL_SNAG_SLOW_TICKS = 36;

    // --- Bio-Bomb (Prototype 2: ai_SetBioBomb 1.75s thrown / 3.5s stealth / 0.5s convulse / Lv5 12m web) ---
    public static final int BIO_BOMB_FUSE_TICKS = 35;
    public static final int BIO_BOMB_STEALTH_FUSE_TICKS = 70;
    public static final int BIO_BOMB_HELD_MAX_TICKS = 140;
    public static final int BIO_BOMB_CONVULSE_TICKS = 10;
    public static final double BIO_BOMB_IMPACT_TRIGGER_RADIUS = 2.4D;
    public static final int BIO_BOMB_WEB_DURATION_TICKS = 56;
    public static final double BIO_BOMB_RADIUS = 12.0D;
    public static final double BIO_BOMB_PULL_FORCE = 0.85D;
    public static final float BIO_BOMB_INITIAL_DAMAGE = 26.0F;
    public static final float BIO_BOMB_CRUSH_DAMAGE = 6.5F;
    public static final float BIO_BOMB_DETONATION_DAMAGE = 34.0F;
    public static final int BIO_BOMB_COOLDOWN_TICKS = 40;
    public static final double BIO_BOMB_THROW_SPEED = 1.75D;
    public static final double BIO_BOMB_STEALTH_RANGE = 3.5D;

    public static final int BIO_BOMB_STAGE_NONE = 0;
    public static final int BIO_BOMB_STAGE_ARMED = 1;
    public static final int BIO_BOMB_STAGE_CONVULSE = 2;

    public static boolean canUseBioBomb(com.codex.blacklight.state.BlacklightState state) {
        return state != null && state.isInfected() && state.isPrototypeMode()
                && (state.hasCombatSkill(CombatSkill.BIO_BOMB)
                    || state.hasUnlocked(PowerForm.TENDRILS)
                    || state.getActivePower() == PowerForm.TENDRILS);
    }

    public static int bioBombCooldownTicks(com.codex.blacklight.state.BlacklightState state) {
        return (state != null && state.hasCombatSkill(CombatSkill.BIO_BOMB)) ? 30 : BIO_BOMB_COOLDOWN_TICKS;
    }

    public static float bioBombDamageMultiplier(com.codex.blacklight.state.BlacklightState state) {
        return (state != null && state.hasCombatSkill(CombatSkill.BIO_BOMB)) ? 1.20F : 1.0F;
    }

    // One watcher update carries both clocks. 43 bits of level time (>13,000 years
    // at 20 TPS), 8 bits of carry history, 10 bits of duration and 2 of stage.
    private static final long STAGE_TIME_MASK = (1L << 43) - 1;

    public static long packBioBombHost(long startTick, int fuseTicks, int stage) {
        return packHost(startTick, fuseTicks, stage, 0L);
    }

    /** Released from a grip. A zero-duration grip still has a distinct free hand. */
    public static long packBioBombHost(long startTick, int fuseTicks, int stage, long implantedAt) {
        long elapsed = Math.min(254L, Math.max(0L, startTick - Math.max(0L, implantedAt)));
        return packHost(startTick, fuseTicks, stage, elapsed + 1);
    }

    private static long packHost(long startTick, int fuseTicks, int stage, long carryHistory) {
        if (stage <= 0) return 0L;
        long s = (long) (stage & 3);
        long f = (long) Math.max(1, Math.min(1023, fuseTicks));
        long t = Math.max(0L, startTick) & STAGE_TIME_MASK;
        return (carryHistory << 55) | (t << 12) | (f << 2) | s;
    }

    public static int bioBombHostStage(long packed) {
        return packed == 0L ? 0 : (int) (packed & 3L);
    }

    public static int bioBombHostFuse(long packed) {
        return packed == 0L ? 0 : (int) ((packed >>> 2) & 1023L);
    }

    public static long bioBombHostStart(long packed) {
        return (packed >>> 12) & STAGE_TIME_MASK;
    }

    public static long bioBombImplantedAt(long packed) {
        return bioBombHostStart(packed) - Math.max(0L, (packed >>> 55) - 1);
    }

    public static boolean bioBombFromGrip(long packed) {
        return bioBombHostFuse(packed) == BIO_BOMB_HELD_MAX_TICKS || (packed >>> 55) != 0;
    }

    // --- Heller Dual-Arm Spiked Shield & Perfect Parry ---
    public static final int PARRY_WINDOW_TICKS = 8;
    public static final float PARRY_SHIELD_REFUND = 15.0F;
    public static final int PARRY_STUN_TICKS = 45;
    public static final float PARRY_COUNTER_DAMAGE = 8.0F;
    public static final double PARRY_KNOCKBACK = 1.15D;
    public static final double PARRY_PROJECTILE_SPEED_MULT = 2.2D;
    public static final double PARRY_PROJECTILE_DAMAGE_MULT = 2.0D;

    /** True when shield deployment happened within the 8-tick (0.4s) Perfect Parry window. */
    public static boolean isPerfectParryWindow(long now, long changedAt) {
        return changedAt >= 0L && now >= changedAt && (now - changedAt) < PARRY_WINDOW_TICKS;
    }

    /** Compute smooth inward pull impulse toward the web core without overshooting or throwing past center. */
    public static Vec3 computePullVelocity(double dx, double dy, double dz, double radius, double maxForce) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)
                || !Double.isFinite(radius) || radius <= 1.0E-4D
                || !Double.isFinite(maxForce) || maxForce <= 0.0D) {
            return Vec3.ZERO;
        }
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq <= 0.36D) {
            return Vec3.ZERO;
        }
        double dist = Math.sqrt(distSq);
        if (dist > radius) {
            return Vec3.ZERO;
        }
        double proximity = 0.45D + 0.55D * (1.0D - dist / radius);
        double mag = Math.min(maxForce * proximity, Math.max(0.06D, (dist - 0.5D) * 0.25D));
        return new Vec3(dx / dist * mag, dy / dist * mag * 0.72D, dz / dist * mag);
    }

    /** Compute grounded Bio-Bomb web hub height (chest height above solid terrain) instead of floating mid-air. */
    public static double groundedBioBombY(double victimY, double victimHeight, double solidGroundY, boolean hasGround) {
        if (hasGround && (victimY - solidGroundY) <= 6.5D) {
            return solidGroundY + 0.92D;
        }
        return victimY + Math.max(0.75D, victimHeight * 0.55D);
    }

    /** Compute pulse interval (in ticks) that speeds up from 10t -> 6t -> 3t as Bio-Bomb nears detonation. */
    public static int bioBombPulseInterval(int elapsedTicks, int fuseTicks) {
        if (fuseTicks <= 0) return 3;
        float ratio = Math.max(0.0F, Math.min(1.0F, (float) elapsedTicks / (float) fuseTicks));
        if (ratio >= 0.72F) return 3;
        if (ratio >= 0.40F) return 6;
        return 10;
    }
}
