package com.codex.blacklight.city;

/**
 * Pure headless-testable simulation rules for R14 M5 Organic Urban Apocalypse Deepening:
 * 1) Zoned city electrical grid, rolling blackouts, and military emergency generator islands.
 * 2) Infection incubation screening degradation & hospital capacity overload collapse.
 * 3) Shelter defense pressure evaluation.
 * 4) Conservation-preserving Macro-Horde <-> Embodied Entity hydration math.
 * Zero Minecraft bootstrap dependencies.
 */
public final class UrbanApocalypseRules {

    public enum PowerState {
        POWERED,
        BROWNOUT,
        BLACKOUT
    }

    public enum ShelterPressure {
        STABLE,
        STRAINED,
        CRITICAL,
        BREACHED
    }

    public record HospitalEval(
            double loadRatio,
            boolean overloaded,
            double screeningAccuracy,
            boolean collapseTriggered
    ) {}

    public record VariantMix(int common, int hunter, int brute) {
        public int total() { return common + hunter + brute; }
    }

    private UrbanApocalypseRules() {}

    /**
     * Evaluates a district's organic power grid state from substation integrity, local infection,
     * and cascading regional grid failures (neighboring fallen/blacked-out districts).
     */
    public static PowerState evaluateDistrictPower(
            int substationIntegrity,
            int districtInfection,
            int adjacentOutages,
            PowerState manualOverride) {
        if (manualOverride != null) return manualOverride;
        int integrity = Math.max(0, Math.min(100, substationIntegrity));
        int inf = Math.max(0, Math.min(1000, districtInfection));
        int cascadePenalty = Math.max(0, Math.min(10, adjacentOutages)) * 14;
        int effective = integrity - cascadePenalty - (inf >= 700 ? 30 : inf >= 450 ? 15 : 0);
        if (effective <= 22 || integrity <= 15) return PowerState.BLACKOUT;
        if (effective <= 55 || integrity <= 45) return PowerState.BROWNOUT;
        return PowerState.POWERED;
    }

    /** True if a lamp sits inside an operational military emergency generator island (remains lit during blackout!). */
    public static boolean isInsideEmergencyPowerIsland(double distSq, double islandRadius) {
        if (!Double.isFinite(distSq) || distSq < 0.0 || !Double.isFinite(islandRadius) || islandRadius <= 0.0) return false;
        return distSq <= islandRadius * islandRadius;
    }

    /**
     * Evaluates hospital triage saturation & collapse:
     * - Healthy (<85% bed load): 90% bio-screening accuracy catches latent carriers cleanly.
     * - Overloaded (>=85% bed load): screening degrades rapidly down to 20..25%, letting missed latent carriers erupt!
     * - Collapse triggers when full (>=100% beds) with >=2 latent carriers inside and insufficient security (<3 soldiers).
     */
    public static HospitalEval evaluateHospital(int patients, int bedCapacity, int latentInside, int militarySecurity) {
        int cap = Math.max(1, bedCapacity);
        int pts = Math.max(0, patients);
        int lat = Math.max(0, latentInside);
        int sec = Math.max(0, militarySecurity);
        double ratio = (double) pts / cap;
        boolean overloaded = ratio >= 0.85;
        double accuracy;
        if (ratio < 0.70) {
            accuracy = 0.92;
        } else if (ratio < 0.85) {
            accuracy = 0.75;
        } else if (ratio < 1.0) {
            accuracy = 0.42;
        } else {
            accuracy = 0.22;
        }
        // Collapse when full with >=2 latent carriers and weak security (<3), OR severely swamped (>=1.5x beds) with guards outnumbered (< pts/4)!
        boolean severeSwamp = pts >= (cap * 3 + 1) / 2 && lat >= 2 && sec < Math.max(3, pts / 4);
        boolean collapse = (pts >= cap && lat >= 2 && sec < 3) || severeSwamp;
        return new HospitalEval(ratio, overloaded, accuracy, collapse);
    }

    /** Evaluates refugee shelter perimeter pressure from sheltered population, infection, garrison, and real depot ammo. */
    public static ShelterPressure evaluateShelterPressure(
            int shelteredCivilians, int localInfection, int garrisonCount, int depotAmmo) {
        int inf = Math.max(0, Math.min(1000, localInfection));
        int gar = Math.max(0, garrisonCount);
        int ammo = Math.max(0, depotAmmo);
        if (inf >= 820 && (gar < 2 || ammo <= 0)) return ShelterPressure.BREACHED;
        if (inf >= 600 && (gar < 4 || ammo < 120)) return ShelterPressure.CRITICAL;
        if (inf >= 320 || (shelteredCivilians >= 12 && ammo < 200)) return ShelterPressure.STRAINED;
        return ShelterPressure.STABLE;
    }

    /**
     * Computes exact bounded count to hydrate from a finite Macro-Horde pool while respecting
     * BattlefieldBudget slots, local active entity cap, and per-pulse spawn cap.
     */
    public static int computeHydrationAllocation(
            int macroReserve, int currentlyHydrated, int localEntityCap, int budgetSlots, int maxPerPulse) {
        if (macroReserve <= 0 || localEntityCap <= 0 || budgetSlots <= 0 || maxPerPulse <= 0) return 0;
        int headroom = Math.max(0, localEntityCap - Math.max(0, currentlyHydrated));
        if (headroom <= 0) return 0;
        return Math.min(macroReserve, Math.min(headroom, Math.min(budgetSlots, maxPerPulse)));
    }

    /** Splits a hydrated batch into exact Common / Hunter / Brute counts matching sector infection severity. */
    public static VariantMix splitMacroHydrationMix(int count, int sectorInfection) {
        int n = Math.max(0, count);
        if (n == 0) return new VariantMix(0, 0, 0);
        int inf = Math.max(0, Math.min(1000, sectorInfection));
        int brutes = (inf >= 720 && n >= 4) ? Math.max(1, n / 10) : 0;
        int hunters = (inf >= 450 && n >= 3) ? Math.max(1, (int) (((long) n * 18L) / 100L)) : 0;
        int specials = Math.min(n, brutes + hunters);
        if (brutes + hunters > n) {
            brutes = Math.min(brutes, n);
            hunters = Math.max(0, n - brutes);
            specials = n;
        }
        int commons = n - specials;
        return new VariantMix(commons, hunters, brutes);
    }
}
