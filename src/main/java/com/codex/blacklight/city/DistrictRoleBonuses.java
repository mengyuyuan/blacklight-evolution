package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;

/**
 * Functional gameplay modifiers for Futian's 12 real urban districts so zoning drives real
 * logistics throughput, outbreak surge intensity, cordon strength, and armored mobility.
 */
public final class DistrictRoleBonuses {
    public record Modifiers(
            double supplyRate,
            double outbreakSurge,
            double cordonDefense,
            double armorMobility) {}

    private static final Modifiers DEFAULT = new Modifiers(1.0, 1.0, 1.0, 1.0);

    private DistrictRoleBonuses() {}

    public static Modifiers forRole(FutianDistricts.Role role) {
        if (role == null) return DEFAULT;
        return switch (role) {
            case MARKET_HUB -> new Modifiers(1.35, 1.10, 1.00, 0.95);
            case LOGISTICS -> new Modifiers(1.45, 0.95, 1.15, 1.10);
            case HIGH_DENSITY -> new Modifiers(0.85, 1.50, 0.80, 0.72);
            case RESIDENTIAL -> new Modifiers(0.95, 1.25, 0.95, 0.90);
            case TRANSIT_HUB -> new Modifiers(1.20, 1.10, 1.25, 1.20);
            case BORDER_CORDON -> new Modifiers(1.10, 0.90, 1.40, 1.05);
            case CIVIC -> new Modifiers(1.10, 0.95, 1.20, 1.10);
            case COMMERCIAL -> new Modifiers(1.15, 1.15, 1.05, 1.00);
            case NAVAL_PORT -> new Modifiers(1.30, 0.80, 1.45, 1.05);
            case MILITARY_BASE -> new Modifiers(1.40, 0.75, 1.50, 1.15);
        };
    }

    public static Modifiers at(BlockPos pos) {
        var district = FutianDistricts.at(pos);
        return district == null ? DEFAULT : forRole(district.role());
    }

    public static Modifiers byDistrictId(int districtId) {
        var district = FutianDistricts.byId(districtId);
        return district == null ? DEFAULT : forRole(district.role());
    }

    public static String fmt(double multiplier) {
        return String.format(java.util.Locale.ROOT, "%.2f", multiplier);
    }
}
