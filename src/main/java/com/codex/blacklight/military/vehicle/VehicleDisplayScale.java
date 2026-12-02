package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.CivilianVehicle;

/**
 * Single source of truth for real-world Minecraft display scale factors (1 block = 1m, Steve = 1.8m tall x 0.85m shoulders).
 * Scales rendered hulls, shadows, muzzles, cameras, and wrecks coherently while preserving VehicleCatalog / model-test math.
 */
public final class VehicleDisplayScale {
    public static final float TANK = 1.28F;
    public static final float APC = 1.24F;
    public static final float TRUCK = 1.22F;
    public static final float HELICOPTER = 1.42F;
    public static final float WING_JET = 1.22F;
    public static final float STRIKE_UCAV = 2.15F;
    public static final float LOITER_UAV = 1.35F;
    public static final float C130_TRANSPORT = 1.55F;

    private VehicleDisplayScale() {}

    public static float militaryChassis(String chassisId) {
        if (chassisId == null) return 1.0F;
        return switch (chassisId) {
            case "tank" -> TANK;
            case "apc" -> APC;
            case "truck" -> TRUCK;
            default -> 1.0F;
        };
    }

    public static float civilianVariant(CivilianVehicle.Variant variant) {
        if (variant == null) return 1.18F;
        return switch (variant) {
            case SEDAN, TAXI -> 1.18F;
            case POLICE -> 1.20F;
            case AMBULANCE -> 1.26F;
            case FIRE_TRUCK -> 1.34F;
            case EVAC_BUS -> 1.38F;
        };
    }
}
