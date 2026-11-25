package com.codex.blacklight.city;

/**
 * Pure deterministic theater strategic evaluator for Regular Army and Blackwatch posts.
 * Weighs base defense, convoy escort, and district reinforcement against live troop counts,
 * ammunition readiness, ration stocks, hunger, threats, and Futian district strategic value.
 */
public final class TheaterStrategyPlanner {
    public enum Priority { DEFEND_BASE, ESCORT_CONVOY, REINFORCE_DISTRICT }

    public enum SupplyState { HEALTHY, LOW_RATIONS, LOW_AMMO, CRITICAL_BOTH }

    public record Input(
            boolean watch,
            int localTroops,
            int armedTroops,
            int frontAmmo,
            int depotStock,
            int postStock,
            int hunger,
            int waitingCivilians,
            int threats,
            boolean convoyActive,
            boolean baseUnderThreat,
            FutianDistricts.Role districtRole) {}

    public record Assessment(
            Priority priority,
            SupplyState supply,
            int defendScore,
            int escortScore,
            int reinforceScore,
            boolean allowOffensive,
            double offensiveThrottle) {}

    private TheaterStrategyPlanner() {}

    public static String normalizePriority(String raw) {
        if (raw == null || raw.isBlank()) return Priority.DEFEND_BASE.name();
        for (var p : Priority.values()) if (p.name().equals(raw)) return p.name();
        return Priority.DEFEND_BASE.name();
    }

    public static String normalizeSupply(String raw) {
        if (raw == null || raw.isBlank()) return SupplyState.HEALTHY.name();
        for (var s : SupplyState.values()) if (s.name().equals(raw)) return s.name();
        return SupplyState.HEALTHY.name();
    }

    public static int districtValue(FutianDistricts.Role role) {
        if (role == null) return 4;
        return switch (role) {
            case MILITARY_BASE, NAVAL_PORT, CIVIC, BORDER_CORDON -> 18;
            case LOGISTICS, MARKET_HUB, TRANSIT_HUB -> 14;
            case HIGH_DENSITY, COMMERCIAL -> 10;
            case RESIDENTIAL -> 6;
        };
    }

    public static Assessment assess(Input in) {
        double armedRatio = in.localTroops <= 0 ? 1.0 : Math.clamp(in.armedTroops / (double) in.localTroops, 0.0, 1.0);
        boolean severeRation = (in.postStock == 0) || in.hunger >= 120;
        boolean lowRation = severeRation || (in.postStock == 1) || (in.postStock == 2 && in.depotStock <= 0);
        boolean severeAmmo = (in.localTroops > 0 && armedRatio < 0.40) || (in.frontAmmo == 0 && in.depotStock <= 0);
        boolean lowAmmo = severeAmmo || (in.localTroops > 0 && armedRatio < 0.65);

        SupplyState supply;
        if (lowRation && lowAmmo) supply = SupplyState.CRITICAL_BOTH;
        else if (lowAmmo) supply = SupplyState.LOW_AMMO;
        else if (lowRation) supply = SupplyState.LOW_RATIONS;
        else supply = SupplyState.HEALTHY;

        boolean allowOffensive = !(severeAmmo || severeRation)
                && (in.watch ? !(lowAmmo && lowRation) : !(lowAmmo || lowRation));
        double offensiveThrottle = !allowOffensive ? 0.0 : (lowAmmo || lowRation) ? 0.5 : 1.0;

        boolean keyBase = in.districtRole == FutianDistricts.Role.MILITARY_BASE
                || in.districtRole == FutianDistricts.Role.NAVAL_PORT
                || in.districtRole == FutianDistricts.Role.CIVIC
                || in.districtRole == FutianDistricts.Role.BORDER_CORDON;
        boolean supplyHub = in.districtRole == FutianDistricts.Role.LOGISTICS
                || in.districtRole == FutianDistricts.Role.MARKET_HUB
                || in.districtRole == FutianDistricts.Role.TRANSIT_HUB;

        int defend = 24
                + (in.baseUnderThreat ? 38 : 0)
                + Math.min(40, Math.max(0, in.threats) * 9)
                + (severeAmmo ? 34 : lowAmmo ? 16 : 0)
                + (severeRation ? 18 : lowRation ? 8 : 0)
                + (keyBase ? 16 : 0)
                + (in.watch ? -6 : 10);

        int escort = 0;
        if (in.convoyActive || in.depotStock > 0 || lowRation) {
            escort = (in.convoyActive ? 34 : 8)
                    + (in.convoyActive && in.threats > 0 ? 24 : 0)
                    + (severeRation ? 36 : lowRation ? 22 : 0)
                    + (lowAmmo && in.depotStock > 0 ? 22 : 0)
                    + Math.min(20, Math.max(0, in.waitingCivilians) * 4)
                    + (supplyHub ? 14 : 0)
                    + (in.watch ? -8 : 8);
        }

        int reinforce = 18
                + Math.min(36, Math.max(0, in.threats) * 8)
                + Math.min(24, Math.max(0, in.localTroops) * 3)
                + districtValue(in.districtRole)
                + (in.watch ? 20 : 0)
                - (severeAmmo ? 55 : lowAmmo ? 25 : 0)
                - (severeRation ? 50 : lowRation ? 22 : 0)
                - (in.baseUnderThreat ? 26 : 0);

        Priority priority;
        if (escort > defend && escort >= reinforce) priority = Priority.ESCORT_CONVOY;
        else if (reinforce > defend && allowOffensive) priority = Priority.REINFORCE_DISTRICT;
        else priority = Priority.DEFEND_BASE;

        return new Assessment(priority, supply, defend, escort, reinforce, allowOffensive, offensiveThrottle);
    }

    /**
     * Counterattack launch gate used when staging a district-reclaim expedition from a donor post.
     * Prevents starved or ammo-depleted garrisons from launching doomed counterattacks until resupplied.
     */
    public static boolean canLaunchCounterattack(
            boolean watch,
            int eligibleTroops,
            int armedEligible,
            int donorStock,
            int donorHunger,
            int depotStock) {
        if (eligibleTroops <= 0) return false;
        var a = assess(new Input(
                watch,
                eligibleTroops,
                armedEligible,
                -1,
                depotStock,
                donorStock,
                donorHunger,
                0,
                1,
                false,
                false,
                null));
        return a.allowOffensive();
    }
}
