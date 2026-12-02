package com.codex.blacklight.military.aircraft;

import java.util.Comparator;
import java.util.List;

/**
 * Pure deterministic emergency diversion & recovery policy for airborne military aircraft
 * when their home aircraft carrier sinks or home airfield falls to infection.
 * Guarantees aircraft NEVER enter an infinite hover/circling deadlock.
 */
public final class AirDiversionPolicy {
    private AirDiversionPolicy() {}

    public enum AirframeClass {
        FIXED_WING_LAND,
        FIXED_WING_CARRIER,
        HELICOPTER,
        STRIKE_UCAV
    }

    public enum BaseType {
        MAIN_AIRPORT,
        RELIEF_AIRFIELD,
        CARRIER_DECK,
        FORWARD_HELIPAD,
        EMERGENCY_STRIP
    }

    public enum Action {
        RETURN_HOME,
        DIVERT_AIRBASE,
        EMERGENCY_LAND,
        LAST_STAND_STRIKE,
        EXFIL_OFFMAP
    }

    public record AirbaseCandidate(
            String baseId,
            BaseType type,
            boolean operational,
            boolean hasFreeBerth,
            boolean hasRearmStock,
            double distanceSq,
            int x, int y, int z
    ) {}

    public record Decision(Action action, AirbaseCandidate targetBase) {}

    /** True if the airframe class is physically able to land at the given base type. */
    public static boolean compatible(AirframeClass airframe, BaseType baseType) {
        if (airframe == null || baseType == null) return false;
        return switch (airframe) {
            case FIXED_WING_LAND -> baseType == BaseType.MAIN_AIRPORT
                    || baseType == BaseType.RELIEF_AIRFIELD
                    || baseType == BaseType.EMERGENCY_STRIP;
            case FIXED_WING_CARRIER -> baseType == BaseType.CARRIER_DECK
                    || baseType == BaseType.MAIN_AIRPORT
                    || baseType == BaseType.RELIEF_AIRFIELD
                    || baseType == BaseType.EMERGENCY_STRIP;
            case HELICOPTER, STRIKE_UCAV -> true;
        };
    }

    /**
     * Evaluates the 5-tier emergency recovery hierarchy:
     * 1) Return home if home base is still operational.
     * 2) Divert to the best operational compatible alternate airfield / carrier / helipad (preferring stocked & closer).
     * 3) Perform emergency field landing if an emergency strip / safe friendly LZ exists.
     * 4) If ALL bases are lost/unavailable AND ordnance + high-value hostile target remain -> LAST_STAND_STRIKE.
     * 5) Otherwise -> EXFIL_OFFMAP out of the theater border so the airframe never loops infinitely.
     */
    public static Decision evaluate(
            AirframeClass airframe,
            boolean homeOperational,
            boolean hasOffensiveOrdnance,
            boolean hasHighValueTarget,
            List<AirbaseCandidate> candidates) {
        if (homeOperational) {
            return new Decision(Action.RETURN_HOME, null);
        }
        if (candidates != null && !candidates.isEmpty()) {
            // Tier 2: Operational proper airbases (Main Airport / Carrier / Relief Airfield / Helipad)
            AirbaseCandidate properBase = candidates.stream()
                    .filter(c -> c != null && c.operational() && c.hasFreeBerth()
                            && c.type() != BaseType.EMERGENCY_STRIP
                            && compatible(airframe, c.type()))
                    .min(Comparator
                            .comparingInt((AirbaseCandidate c) -> c.hasRearmStock() ? 0 : 1)
                            .thenComparingInt(c -> priorityRank(airframe, c.type()))
                            .thenComparingDouble(AirbaseCandidate::distanceSq))
                    .orElse(null);
            if (properBase != null) {
                return new Decision(Action.DIVERT_AIRBASE, properBase);
            }

            // Tier 3: Emergency strip / forward safe LZ
            AirbaseCandidate emergencyStrip = candidates.stream()
                    .filter(c -> c != null && c.operational() && c.hasFreeBerth()
                            && c.type() == BaseType.EMERGENCY_STRIP
                            && compatible(airframe, c.type()))
                    .min(Comparator.comparingDouble(AirbaseCandidate::distanceSq))
                    .orElse(null);
            if (emergencyStrip != null) {
                return new Decision(Action.EMERGENCY_LAND, emergencyStrip);
            }
        }

        // Tier 4: All airbases & carriers lost — expend remaining ordnance in a final high-value strike
        if (hasOffensiveOrdnance && hasHighValueTarget) {
            return new Decision(Action.LAST_STAND_STRIKE, null);
        }

        // Tier 5: Winchester or no valid target — climb out and exfiltrate off-map cleanly
        return new Decision(Action.EXFIL_OFFMAP, null);
    }

    private static int priorityRank(AirframeClass airframe, BaseType type) {
        if (airframe == AirframeClass.FIXED_WING_CARRIER) {
            return switch (type) {
                case CARRIER_DECK -> 0;
                case MAIN_AIRPORT -> 1;
                case RELIEF_AIRFIELD -> 2;
                default -> 3;
            };
        }
        if (airframe == AirframeClass.HELICOPTER || airframe == AirframeClass.STRIKE_UCAV) {
            return switch (type) {
                case FORWARD_HELIPAD -> 0;
                case MAIN_AIRPORT -> 1;
                case CARRIER_DECK -> 2;
                case RELIEF_AIRFIELD -> 3;
                default -> 4;
            };
        }
        return switch (type) {
            case MAIN_AIRPORT -> 0;
            case RELIEF_AIRFIELD -> 1;
            default -> 2;
        };
    }
}
