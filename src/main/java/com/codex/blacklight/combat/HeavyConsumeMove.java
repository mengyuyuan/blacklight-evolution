package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Server-selected choreography for grounded large receivers. The low byte
 * in a HUNTER_CONSUME scene is independent of the small victim variant set.
 * Never derive this from a client's currently selected weapon or body yaw.
 */
public enum HeavyConsumeMove {
    ORIGINAL(0, PowerForm.NONE, 20, 45, 60, 75, 106),
    VAULT(16, PowerForm.NONE, 8, 38, 72, 81, 102),
    KNEE(17, PowerForm.NONE, 55, 89, 97, 128, 171),
    PRESS(18, PowerForm.NONE, 58, 80, 89, 92, 126),
    RAKE(19, PowerForm.CLAWS, 15, 30, 68, 71, 101),
    CRUSH(20, PowerForm.HAMMERFISTS, 20, 59, 65, 105, 116),
    LASH(21, PowerForm.WHIPFIST, 37, 60, 63, 65, 105),
    BIND(22, PowerForm.TENDRILS, 25, 50, 67, 80, 121),
    FLURRY(23, PowerForm.TENDRILS, 56, 124, 190, 200, 255);

    private static final HeavyConsumeMove[] ALL = values();
    private final int id;
    private final PowerForm weapon;
    private final int first, second, draw, release, end;

    HeavyConsumeMove(int id, PowerForm weapon, int first, int second, int draw, int release, int end) {
        this.id = id;
        this.weapon = weapon;
        this.first = first;
        this.second = second;
        this.draw = draw;
        this.release = release;
        this.end = end;
    }

    public int id() { return id; }
    public PowerForm weapon() { return weapon; }
    public static HeavyConsumeMove byId(int id) {
        for (HeavyConsumeMove move : ALL) if (move.id == id) return move;
        return ORIGINAL;
    }

    static HeavyConsumeMove choose(PowerForm form, LivingEntity victim, int approach) {
        if (!HeavyConsume.braced(victim)) return ORIGINAL;
        boolean broad = HeavyConsume.brood(victim) || victim.getBbWidth() >= .78F * victim.getBbHeight();
        return finish(form, broad, approach, BattleWounds.state(victim),
                victim.getHealth() / Math.max(1F, victim.getMaxHealth()));
    }

    static HeavyConsumeMove finish(PowerForm form, boolean broad, int approach, int wounds, float health) {
        // Commit once on the server. The selected paired actor and receiver
        // use the same variant even if a short injury expires during the hold.
        if (form == PowerForm.TENDRILS && (wounds & InjuryRules.STRAIN) != 0)
            return approach == ConsumeGrip.REAR || health <= .14F ? BIND : FLURRY;
        if (form == PowerForm.NONE || form == PowerForm.MUSCLE_MASS) {
            if ((wounds & (InjuryRules.LEGS | InjuryRules.FRACTURE)) != 0) return PRESS;
            if ((wounds & InjuryRules.EXPOSED) != 0) return approach == ConsumeGrip.REAR ? VAULT : KNEE;
            if (health <= .12F && approach != ConsumeGrip.REAR) return broad ? PRESS : KNEE;
        }
        if (form == PowerForm.BLADE && (wounds & InjuryRules.EXPOSED) != 0) return ORIGINAL;
        return select(form, broad, approach);
    }

    static HeavyConsumeMove select(PowerForm form, boolean broad, int approach) {
        return switch (form) {
            case CLAWS -> RAKE;
            case HAMMERFISTS -> CRUSH;
            case WHIPFIST -> LASH;
            case TENDRILS -> broad ? FLURRY : BIND;
            case MUSCLE_MASS -> broad ? KNEE : PRESS;
            case NONE, BLADE -> {
                if (approach == ConsumeGrip.REAR) yield VAULT;
                if (approach == ConsumeGrip.FRONT) yield form == PowerForm.BLADE ? ORIGINAL : KNEE;
                yield PRESS;
            }
            default -> ORIGINAL;
        };
    }

    /**
     * Retiming landmarks in 30 Hz authoring frames, not a second gameplay clock.
     * Only the two existing hit windows deal damage. The short vault ends after
     * its first separation, and the lash keeps a landing after detachment.
     */
    public float frame(float tick) {
        if (tick < 13) return segment(tick, 0, 13, 0, first);
        if (tick < 30) return segment(tick, 13, 30, first, second);
        int pull = this == CRUSH ? 35 : this == FLURRY ? 44 : 40;
        if (tick < pull) return segment(tick, 30, pull, second, draw);
        if (tick < HunterConsume.COMPLETE_TICKS)
            return segment(tick, pull, HunterConsume.COMPLETE_TICKS, draw, release);
        return segment(tick, HunterConsume.COMPLETE_TICKS, HunterConsume.ACTOR_TICKS, release, end);
    }

    /**
     * Break cue, retimed independently from damage. The seven matched
     * receiver markers are in 30 Hz authoring frames. Frontal blade and
     * vault use authored timing. Reserve the final ten ticks for gathering.
     */
    public int separationFrame() {
        return switch (this) {
            case KNEE -> 97;
            case PRESS -> 88;
            case RAKE -> 71;
            case CRUSH -> 65;
            case LASH -> 63;
            case BIND -> 72;
            case FLURRY -> 190;
            case VAULT -> 57;
            case ORIGINAL -> 54;
        };
    }

    public float separationTick() {
        int marker = separationFrame();
        for (int t = 30; t < 40; t++) {
            float b = frame(t + 1);
            if (b < marker) continue;
            float a = frame(t);
            return t + Mth.clamp((marker - a) / Math.max(.001F, b - a), 0, 1);
        }
        return 40;
    }

    private static float segment(float t, float start, float stop, float a, float b) {
        return Mth.lerp(Mth.clamp((t - start) / (stop - start), 0, 1), a, b);
    }
}
