package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;

/** Short input windows use the authoritative weapon clock. Hitstop suspends that clock. */
public final class CombatCadence {
    public static final int EVADE_BUFFER = 3;
    static final int JUMP_BUFFER = 4;
    private CombatCadence() {}

    /** A deliberate jump after queuing a follow-up changes that link to an aerial opener. */
    static int jumpBuffer(WeaponMove move,boolean linked) {
        if (!linked || !move.basicCombo() || move.aerial()) return JUMP_BUFFER;
        return Math.max(JUMP_BUFFER, move.evadeRecoveryTick() - move.comboBufferTick());
    }

    static boolean canBuffer(int tick, int window, int lead) {
        return tick >= 0 && tick >= window - lead;
    }

    static boolean ready(int tick, int requested, int window, int lead) {
        return requested >= 0 && tick >= window && tick >= requested && tick - requested <= lead;
    }

    /** Lead only measured lateral displacement. Never extend reach or predict through a teleport. */
    static float closeLead(Vec3 delta, Vec3 movement, int untilContact) {
        double distance = delta.horizontalDistance();
        if (distance < .45 || distance >= 4 || movement.horizontalDistanceSqr() > .64 || untilContact <= 0) return 0;
        double lateral = (delta.x * movement.z - delta.z * movement.x) / distance;
        double lead = lateral * Math.min(1.35, untilContact * .65) * Math.min(1, 4 - distance);
        return (float)Math.max(-9, Math.min(9, Math.toDegrees(Math.atan2(lead, distance))));
    }

    /** Count consecutive confirmed swings, never the number of victims cleaved in one swing. */
    static int nextBeat(int previous, long interval) {
        return previous > 0 && interval > 0 && interval <= 28 ? Math.min(previous + 1, 4) : 1;
    }

    static float strength(PowerForm form, float base, int beat) {
        float weight = switch(form) {
            case HAMMERFISTS -> 1.09F;
            case MUSCLE_MASS -> 1.04F;
            case CLAWS -> .95F;
            case WHIPFIST -> .90F;
            case TENDRILS -> .98F;
            default -> 1F;
        };
        return Math.min(1.75F, base * (weight + .055F * Math.max(0, Math.min(3, beat - 1))));
    }

    /** Total action time added by a confirmed hit, including mobile follow-through. */
    static int actorHold(PowerForm form, ImpactTier tier, int beat, boolean charged, boolean lethal, boolean pvp) {
        int ticks = tier.hitstop;
        if (!pvp && !charged) {
            if (form == PowerForm.HAMMERFISTS && tier != ImpactTier.FINISHER) ticks++;
            if ((form == PowerForm.CLAWS || form == PowerForm.WHIPFIST) && ticks > 1 && tier != ImpactTier.FINISHER) ticks--;
            if (beat >= 3 && tier.atLeast(ImpactTier.HEAVY)) ticks++;
        }
        if (lethal && (tier.atLeast(ImpactTier.HEAVY) || charged)) ticks++;
        return Math.min(7, ticks);
    }

    /**
     * Contact locks only the loaded joint for a brief beat. The rest of the original
     * timing budget is spent moving through recovery. PvP retains its old lock.
     */
    static int brake(WeaponMove move, int budget, boolean full, boolean pvp) {
        if (pvp || budget <= 0) return budget;
        WeaponMove base = move.uncharged();
        int frames = switch (base) {
            case AIR_AUTO1, AIR_AUTO2, AIR_AUTO3 -> 0;
            case AIR_AUTO4, AIR_KICK, AIR_LAUNCH_FOLLOW, WHIP_AIR, MUSCLE_AIR, CLAW_POUNCE -> 1;
            case CLAW_AUTO1 -> full ? 2 : 0;
            case CLAW_AUTO2 -> full ? 2 : 1;
            case CLAW_AUTO3, BLADE_COMBO_D, BLADE_CLEAVE, BLADE_DIVE, BLADE_RUSH,
                 MUSCLE_UPPERCUT, MUSCLE_COMBO_C, MUSCLE_RUSH, MUSCLE_SUPERMAN,
                 TENDRIL_CROSS_TEAR, TENDRIL_BLACK_HOLE, TENDRIL_AIR_WEB -> 2;
            case WHIP_LASH, WHIP_RETURN, WHIP_SWEEP -> full ? 1 : 0;
            case WHIP_COMBO_C, WHIP_LONGSHOT, WHIP_LUNGE, TENDRIL_SLASH_1, TENDRIL_SLASH_2 -> full ? 2 : 1;
            case HAMMER_JAB, HAMMER_COMBO_C -> full ? 3 : 1;
            case HAMMER_HOOK, HAMMER_COMBO_D, HAMMER_QUAKE, HAMMER_COMBO_SPECIAL,
                 HAMMER_DROP, HAMMER_RAM -> full ? 3 : 2;
            default -> full || ImpactTier.of(move).atLeast(ImpactTier.HEAVY) ? 2 : 1;
        };
        return Math.min(frames, budget);
    }

    /** Clip time keeps moving after brake. The input clock never reverses or earns a faster combo. */
    static int inputAge(int clipAge, int contact, int carry) {
        return carry <= 0 || clipAge <= contact ? clipAge : Math.max(contact, clipAge - carry);
    }
}
