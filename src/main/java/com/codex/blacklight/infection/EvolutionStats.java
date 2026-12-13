package com.codex.blacklight.infection;

/** One biological step. Stage and body modify the starting chassis, never the meal ledger. */
public record EvolutionStats(long age, int branch, double volume, EvolutionGain permanent,
                             EvolutionTraits traits, OrganQuality quality, boolean mutated) {
    static final EvolutionStats EMPTY = new EvolutionStats(0, -1, 1, EvolutionGain.EMPTY,
            EvolutionTraits.EMPTY, OrganQuality.COMMON, false);

    static EvolutionStats of(long age, int branch, double volume, EvolutionGain permanent,
                             TissueInheritance genes, TissueCore primary, long seed) {
        double[] points = new double[12];
        var grade = genes.quality(primary, primary, seed);
        boolean mutation = express(points, genes, primary, primary, seed, age);
        for (var core : genes.organs().keySet()) {
            if (core != primary) mutation |= express(points, genes, core, primary, seed, age);
        }
        points[0] *= EvolutionTuning.mass(volume, 0);
        return new EvolutionStats(age, branch, volume, permanent,
                permanent.traits().plus(EvolutionTraits.from(points)), grade, mutation);
    }

    // Exhaustive mapping. A new organ needs an explicit pair of functional attributes.
    static int role(TissueCore core) {
        return switch (core) {
            case MUSCLE, JAW, CHELA, PHARYNX, GRASP, HYDROSTAT -> 0;
            case GILL_LAMELLA, LUNG, BOOK_LUNG, TRACHEA, HEART, BRANCHIAL_HEART -> 1;
            case TENDON, HYDRAULIC, PATAGIAL_WING, CAUDAL_PROPULSOR, SETAL_PAD, AIRFLOW -> 2;
            case HORN, BLADE, CLUB, CNIDOCYTE, ELECTRIC_ORGAN, BIPARTITE_REACTOR -> 3;
            case CARAPACE, OSTEODERM, NACRE, MUCUS_SHEATH, ROLLING_SHIELD, QUILL_FIELD -> 4;
            case CREST, SADDLE, SPLEEN, AUTOTOMY_RING, SILK_GLAND, SPINNERET -> 5;
            case VASCULAR, BLASTEMA_NICHE, HEMATOPOIETIC_MARROW, LYMPH_NODE_CHAIN, THYMIC_ORGAN -> 6;
            case GIZZARD, FERMENT, ABSORPTIVE, PANCREAS, CROP, FAT, GILL_RAKER, EXTRAORAL -> 7;
            case COMPOUND_EYE, INFRARED_PIT, ECHOLOCATION, OLFACTORY_TURBINATE,
                    ELECTRORECEPTOR, LATERAL_LINE -> 8;
            case TONGUE, VESTIBULAR_ORGAN, ADRENAL_COMPLEX, ADHESIVE_PAPILLA,
                    ALARM_GLAND, INK_SAC -> 9;
            case HEPATIC_LOBE, NEPHRIC_FILTER, SALT_GLAND, MALPIGHIAN_TUBULE,
                    COUNTERCURRENT_RETE, CHROMATOPHORE -> 10;
            case VENOM_GLAND, CORROSIVE_GLAND, ECDYSIAL_COMPLEX, BROOD_POUCH, BUDDING_DISC -> 11;
        };
    }
    private static final int[] SUPPORT = {3, 6, 9, 0, 5, 1, 11, 1, 9, 2, 7, 10};
    private static boolean express(double[] points, TissueInheritance genes, TissueCore core,
                                   TissueCore primary, long seed, long age) {
        double power = genes.power(core, primary, seed, age);
        if (power <= 0) return false;
        int role = role(core);
        points[role] += power * EvolutionTuning.points();
        points[SUPPORT[role]] += .5 * power * EvolutionTuning.points();
        return genes.quality(core, primary, seed) == OrganQuality.MUTATED;
    }

    public int stage() { return EvolutionTuning.stage(age); }
    private double factor(int index) { return EvolutionTuning.branch(branch, index); }
    public double healthFactor() { return (1 + EvolutionTuning.ageBonus(age, true)) * factor(0); }
    public double attackFactor() { return (1 + EvolutionTuning.ageBonus(age, false)) * factor(1); }
    public double speed() { return factor(2) * (1 + traits.speedBonus()); }
    public double cadence() { return factor(3) * (1 + traits.reflexBonus()); }
    public double armor() { return factor(4) + permanent.armor() + traits.armorBonus(); }
    public double healing() { return factor(5); }
    public double regen() { return (permanent.regen() + traits.regenBonus()) * healing(); }
    public double cost() {
        // phaseFood already pays for natural size each generation. Charge additional volume
        // relative to a same-age body, otherwise cubic size consumes a meal in one tick.
        double ordinary = TissueEvolution.desiredScale(age);
        double relative = volume / (ordinary * ordinary * ordinary);
        return factor(6) * EvolutionTuning.mass(relative, 2) / (1 + traits.metabolismBonus());
    }
    /** R25 tissue maturation adds support independently of the R26 age bracket. */
    public double tissueSupport() { return 1.8 * TissueGrowth.progress(age); }
    public double resistance() { return EvolutionTuning.mass(volume, 1) * (1 + traits.resistanceBonus()); }
    public double health() { return permanent.health() + traits.healthBonus(); }
    public double attack() { return permanent.attack() + traits.attackBonus(); }
    public double integration() { return 1 + traits.potentialBonus(); }
    public int recover(int ticks) {
        return ticks <= 0 ? ticks : Math.max(1, (int)Math.round(ticks / cadence()));
    }
    public double stagger(double ticks) { return ticks / resistance(); }

    /** A victim's innate and banked attributes are distinct from the effects of its traits. */
    static EvolutionGain inherit(EvolutionGain donor) {
        return inherit(donor, false);
    }
    static EvolutionGain inherit(EvolutionGain donor, boolean competition) {
        return new EvolutionGain(donor.health() * EvolutionTuning.rate(competition ? 6 : 0),
                donor.attack() * EvolutionTuning.rate(1), donor.armor() * EvolutionTuning.rate(2),
                donor.toughness() * EvolutionTuning.rate(3), donor.regen() * EvolutionTuning.rate(4),
                donor.traits().scale(EvolutionTuning.rate(5)));
    }
}
