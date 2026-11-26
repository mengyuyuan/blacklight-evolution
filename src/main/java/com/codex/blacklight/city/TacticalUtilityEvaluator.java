package com.codex.blacklight.city;

/**
 * Pure deterministic multi-factor Utility AI evaluator with hysteresis anti-jitter (+12 bonus),
 * shared by human tactical squad leaders and smart infected leaders (Evolved hosts / Arbiters).
 * Zero world references; 100% unit-testable offline.
 */
public final class TacticalUtilityEvaluator {
    public static final double HYSTERESIS_BONUS = 12.0;

    public enum HumanPosture {
        HOLD_COVER,
        SUPPRESS_FLANK,
        CALL_RECON_FIRE,
        RESCUE_CONSOLIDATE,
        TACTICAL_FALLBACK
    }

    public enum InfectedPosture {
        VANGUARD_PILE_ASSAULT,
        AMBUSH_RESCUE,
        FLANK_LOGISTICS,
        REGROUP_CONSOLIDATE
    }

    public record HumanInput(
            double coverDensity,       // 0..1
            double ammoRatio,          // 0..1
            double casualtyRatio,      // 0..1 (downed + severely wounded)
            boolean outnumbered,
            boolean flanked,
            boolean hasSideAlley,
            boolean hasHeavyWeapon,
            boolean highValueThreat,   // Prototype / Evolved / Boss / Hunter pack
            boolean airOrTankReady,
            boolean underMeleePressure,
            boolean hasDownedAlly,
            int healthyBuddies,
            boolean overrun,
            boolean keyBaseDefense,
            HumanPosture current) {}

    public record HumanDecision(HumanPosture posture, double score, TacticalCommandKernel.OrderIntent intent) {}

    public record InfectedInput(
            double leaderHealthRatio,  // 0..1
            int availableUnits,
            int enemyCount,
            boolean enemyDraggingCasualty,
            boolean enemyHasRadioOrHeavy,
            boolean enemySupplyNearby,
            boolean nearBarricade,
            boolean hasFlankers,       // Hunters / Lurkers / fast strikers
            InfectedPosture current) {}

    public record InfectedDecision(InfectedPosture posture, double score, TacticalCommandKernel.OrderIntent intent) {}

    private TacticalUtilityEvaluator() {}

    public static HumanDecision evaluateHuman(HumanInput in, boolean blackwatch) {
        double cover = Math.clamp(in.coverDensity(), 0.0, 1.0);
        double ammo = Math.clamp(in.ammoRatio(), 0.0, 1.0);
        double cas = Math.clamp(in.casualtyRatio(), 0.0, 1.0);

        double uHold = 30.0 + 25.0 * cover + (in.outnumbered() ? 30.0 : 0.0) - (in.flanked() ? 20.0 : 0.0);
        double uSuppress = 25.0 + 25.0 * ammo + (in.hasSideAlley() ? 20.0 : 0.0)
                + (in.hasHeavyWeapon() ? 15.0 : 0.0) - 35.0 * cas + (blackwatch ? 6.0 : 0.0);
        double uRecon = 15.0 + (in.highValueThreat() ? 40.0 : 0.0)
                + (in.airOrTankReady() ? 25.0 : 0.0) - (in.underMeleePressure() ? 30.0 : 0.0);
        double uRescue = in.hasDownedAlly()
                ? (10.0 + 55.0 + (in.healthyBuddies() >= 2 ? 20.0 : -15.0) - (in.overrun() ? 40.0 : 0.0))
                : -100.0;
        double uFallback = 5.0 + 50.0 * cas + 40.0 * (1.0 - ammo)
                + (in.overrun() ? 30.0 : 0.0) - (in.keyBaseDefense() ? 20.0 : 0.0);

        double[] scores = {uHold, uSuppress, uRecon, uRescue, uFallback};
        HumanPosture[] values = HumanPosture.values();
        if (in.current() != null) {
            scores[in.current().ordinal()] += HYSTERESIS_BONUS;
        }
        int bestIdx = 0;
        for (int i = 1; i < scores.length; i++) {
            if (scores[i] > scores[bestIdx]) bestIdx = i;
        }
        HumanPosture chosen = values[bestIdx];
        return new HumanDecision(chosen, scores[bestIdx], TacticalCommandKernel.fromHumanPosture(chosen, blackwatch));
    }

    public static InfectedDecision evaluateInfected(InfectedInput in) {
        double hp = Math.clamp(in.leaderHealthRatio(), 0.0, 1.0);
        double ratio = in.enemyCount() <= 0 ? 2.0 : Math.min(3.0, in.availableUnits() / (double) in.enemyCount());

        double uAssault = 32.0 + 18.0 * Math.min(2.0, ratio) + (in.nearBarricade() ? 14.0 : 0.0) - (hp < 0.35 ? 35.0 : 0.0);
        double uAmbush = in.enemyDraggingCasualty()
                ? (42.0 + (in.hasFlankers() ? 24.0 : 10.0) + (hp >= 0.4 ? 10.0 : -20.0))
                : -100.0;
        double uFlank = (in.enemyHasRadioOrHeavy() || in.enemySupplyNearby())
                ? (28.0 + (in.enemyHasRadioOrHeavy() ? 28.0 : 0.0) + (in.enemySupplyNearby() ? 20.0 : 0.0)
                        + (in.hasFlankers() ? 18.0 : 0.0) - (hp < 0.35 ? 25.0 : 0.0))
                : -50.0;
        double uRegroup = 10.0 + (hp < 0.35 ? 68.0 : (1.0 - hp) * 28.0) + (ratio < 0.45 ? 30.0 : 0.0);

        double[] scores = {uAssault, uAmbush, uFlank, uRegroup};
        InfectedPosture[] values = InfectedPosture.values();
        if (in.current() != null) {
            scores[in.current().ordinal()] += HYSTERESIS_BONUS;
        }
        int bestIdx = 0;
        for (int i = 1; i < scores.length; i++) {
            if (scores[i] > scores[bestIdx]) bestIdx = i;
        }
        InfectedPosture chosen = values[bestIdx];
        return new InfectedDecision(chosen, scores[bestIdx], TacticalCommandKernel.fromInfectedPosture(chosen));
    }
}
