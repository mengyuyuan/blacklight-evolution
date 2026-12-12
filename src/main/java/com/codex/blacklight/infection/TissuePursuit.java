package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCore.*;

/** Changes the approach to an existing target, never reach, attack rate or target choice.
 * Gap is the clearance between the two bodies in units of the pursuer's width. */
public record TissuePursuit(double close, double chase, double approach) {
    public enum Medium { GROUND, WATER, AIR }
    static final TissuePursuit NORMAL = new TissuePursuit(1, 1, 1);

    public double factor(double gap) {
        if (!Double.isFinite(gap)) return 1;
        double t = unit(gap / approach);
        return close + (chase - close) * (t * t * (3 - 2 * t));
    }

    public static TissuePursuit derive(Medium medium, int plan, long age, float scale,
                                       TissueCore primary, TissueInheritance genes, TissueCore learned) {
        if (age < TissueGrowth.MATURITY_TICKS || primary == null || genes == null || medium == null
                || plan < 0 || plan > 2 || !Float.isFinite(scale) || scale <= 0) return NORMAL;
        // Named O(1) slots. A new bud has no effect until mature. A further meal in
        // an existing organ contributes just the integrated portion, once.
        double spring = Math.max(power(genes, primary, TENDON), power(genes, primary, HYDRAULIC));
        double grip = Math.max(power(genes, primary, TONGUE), power(genes, primary, CHELA));
        double shell = Math.max(power(genes, primary, OSTEODERM), power(genes, primary, NACRE));
        double pump = Math.max(power(genes, primary, HEART), power(genes, primary, VASCULAR));
        double gut = Math.max(power(genes, primary, GIZZARD), power(genes, primary, FERMENT));
        double mass = unit((scale - 1) / 1.6);
        double growth = .5 * TissueGrowth.overgrowth(age);
        double drive = .032 * growth + .054 * pump + .026 * gut - .045 * mass - .075 * shell;
        double braking = .046 * mass + .052 * shell;
        double reach = 3.2 + 1.4 * mass;
        switch (medium) {
            case GROUND -> {
                double elastic = Math.max(spring, power(genes, primary, SADDLE));
                // Upright gait, long-striding quadruped, low radial stance.
                drive += .116 * elastic + .045 * power(genes, primary, MUSCLE)
                        + (plan == 1 ? .028 : plan == 2 ? -.018 : .011);
                braking += .038 * elastic - .022 * grip - (plan == 2 ? .055 : 0);
            }
            case WATER -> {
                double gill = Math.max(power(genes, primary, GILL_LAMELLA), power(genes, primary, GILL_RAKER));
                drive += .016 + .128 * gill + .064 * power(genes, primary, BRANCHIAL_HEART);
                braking += .059 - .063 * grip - .034 * gill;
                reach += .9;
            }
            case AIR -> {
                double breath = Math.max(power(genes, primary, AIRFLOW), power(genes, primary, TRACHEA));
                drive += .028 + .132 * breath + .043 * power(genes, primary, LUNG);
                braking += .088 - .051 * grip - .031 * breath;
                reach += 2;
            }
        }
        // Only the most recently paid, fully expressed niche organ gets a small
        // specialization. Learning progress or a stale memory cannot grant one.
        if (learned != null && learned != primary && integrated(genes, learned) > 0) {
            switch (learned) {
                case TENDON, TONGUE, CHELA -> drive += .034;
                case GILL_LAMELLA, GILL_RAKER -> { if (medium == Medium.WATER) drive += .034; }
                case OSTEODERM, NACRE -> braking += .026;
                case GIZZARD, FERMENT, VASCULAR, HEART -> drive += .021;
                default -> { }
            }
        }
        return new TissuePursuit(bounded(1 - braking), bounded(1 + drive), reach);
    }

    private static double integrated(TissueInheritance genes, TissueCore organ) {
        var tissue = genes.organ(organ);
        return tissue != null && tissue.mature() && tissue.integrated() > 0 ? tissue.integrated() : 0;
    }

    private static double power(TissueInheritance genes, TissueCore primary, TissueCore organ) {
        double amount = integrated(genes, organ);
        return Math.max(organ == primary ? .6 : 0, amount / (amount + 28));
    }

    private static double unit(double d) { return Math.max(0, Math.min(1, d)); }
    private static double bounded(double d) { return Math.max(.86, Math.min(1.19, d)); }
}
