package com.codex.blacklight.military.logistics;

import java.util.Comparator;
import java.util.List;

/**
 * Pure headless-testable rules for R14 M3 Tri-Service Land/Sea Logistics,
 * Smart Infected Interdiction Escalation, Frontline Contraction, and Multi-Stage Ammo Cook-Off.
 * Zero Minecraft bootstrap dependencies.
 */
public final class LogisticsConvoyRules {

    public enum SupplyCorridor {
        LAND_NW_GATE("land_nw_lianhua", true, 303, 64, 149),
        LAND_NE_GATE("land_ne_yuanling", true, 1160, 64, 260),
        LAND_W_GATE("land_w_xiangmihu", true, 256, 64, 520),
        LAND_E_GATE("land_e_huanggang", true, 1280, 64, 960),
        SEA_PORT_BARGE("sea_futian_port", false, 820, 64, 1100),
        SEA_HARBOR_RORO("sea_harbor_roro", false, 644, 64, 1212),
        AIR_VERTREP("air_offshore_vertrep", false, 220, 88, 1780);

        public final String id;
        public final boolean land;
        public final int x;
        public final int y;
        public final int z;

        SupplyCorridor(String id, boolean land, int x, int y, int z) {
            this.id = id;
            this.land = land;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public enum EscortTier {
        NONE(0, false, false),
        ARMORED_APC(1, true, false),
        HEAVY_ARMOR_AND_AIR_COVER(2, true, true);

        public final int escortVehicles;
        public final boolean hasApc;
        public final boolean requestAirCover;

        EscortTier(int escortVehicles, boolean hasApc, boolean requestAirCover) {
            this.escortVehicles = escortVehicles;
            this.hasApc = hasApc;
            this.requestAirCover = requestAirCover;
        }
    }

    public enum SupplyPosture {
        FULL_COMBAT,
        CONSERVE_AMMO,
        DEPLETED_FALLBACK
    }

    public record CorridorCandidate(
            SupplyCorridor corridor,
            boolean operational,
            int dangerWeight,
            double distanceBlocks
    ) {}

    public record CookoffYield(
            boolean detonates,
            double blastRadius,
            float primaryDamage,
            int secondaryBlasts,
            int scorchRadius
    ) {}

    private LogisticsConvoyRules() {}

    /**
     * Selects the safest operational off-map entry corridor (land highway vs maritime port/Ro-Ro/VERTREP).
     * High ambush danger on highway gates automatically shifts resupply toward alternate gates or sea lanes.
     */
    public static SupplyCorridor pickBestCorridor(List<CorridorCandidate> candidates, boolean preferMaritime) {
        if (candidates == null || candidates.isEmpty()) return null;
        return candidates.stream()
                .filter(c -> c != null && c.corridor() != null && c.operational()
                        && Double.isFinite(c.distanceBlocks()) && c.dangerWeight() < 95)
                .min(Comparator.comparingDouble(c -> {
                    double base = Math.max(0.0, c.distanceBlocks());
                    double dangerPenalty = Math.max(0, c.dangerWeight()) * 22.0;
                    double modeBias = (preferMaritime && !c.corridor().land) ? -140.0
                            : (!preferMaritime && c.corridor().land) ? -60.0 : 0.0;
                    return base + dangerPenalty + modeBias;
                }))
                .map(CorridorCandidate::corridor)
                .orElse(null);
    }

    /** Computes military escort escalation from corridor ambush history and cargo priority. */
    public static EscortTier computeEscortTier(int corridorDangerWeight, boolean highValueOrdnance) {
        int effective = Math.max(0, corridorDangerWeight) + (highValueOrdnance ? 15 : 0);
        if (effective >= 55) return EscortTier.HEAVY_ARMOR_AND_AIR_COVER;
        if (effective >= 22) return EscortTier.ARMORED_APC;
        return EscortTier.NONE;
    }

    /** Evaluates frontline combat posture & contraction when a depot runs low or completely dry. */
    public static SupplyPosture evaluatePosture(int currentAmmo, int nominalStock, boolean hasInboundConvoy) {
        if (currentAmmo <= 0) {
            return hasInboundConvoy ? SupplyPosture.CONSERVE_AMMO : SupplyPosture.DEPLETED_FALLBACK;
        }
        int ref = Math.max(1, nominalStock);
        double ratio = (double) currentAmmo / ref;
        if (ratio < 0.25) {
            return SupplyPosture.CONSERVE_AMMO;
        }
        return SupplyPosture.FULL_COMBAT;
    }

    /**
     * Scales multi-stage ammo depot sympathetic cook-off strictly from actual remaining explosive energy.
     * Empty/spent depots produce zero cook-off; stocked artillery/JDAM magazines trigger spectacular secondary chains.
     */
    public static CookoffYield computeCookoffYield(float cookoffEnergy) {
        if (!Float.isFinite(cookoffEnergy) || cookoffEnergy < 8.0F) {
            return new CookoffYield(false, 0.0, 0.0F, 0, 0);
        }
        double logScale = Math.log10(1.0 + cookoffEnergy); // ~0.95 at 8, ~2.0 at 100, ~3.0 at 1000
        double blastRadius = Math.max(5.5, Math.min(15.0, 4.2 + logScale * 3.6));
        float damage = (float) Math.max(28.0, Math.min(110.0, 18.0 + logScale * 30.0));
        int secondaries = Math.max(1, Math.min(6, (int) Math.round(logScale * 2.0)));
        int scorchRadius = Math.max(4, Math.min(12, (int) Math.round(blastRadius * 0.78)));
        return new CookoffYield(true, blastRadius, damage, secondaries, scorchRadius);
    }

    /** Exponentially decays corridor ambush danger once patrols clear a highway. */
    public static int decayDanger(int currentDanger, int decayAmount) {
        return Math.max(0, Math.min(100, currentDanger - Math.max(0, decayAmount)));
    }

    /** Pure elapsed-time fire cooldown step used by PersistentDisasterSiteLedger wrecks. */
    public static int advanceFireCooldown(int fireRemainingTicks, long lastSimTick, long nowTick) {
        if (fireRemainingTicks <= 0) return 0;
        if (nowTick <= lastSimTick) return fireRemainingTicks;
        long elapsed = Math.min(Integer.MAX_VALUE, nowTick - lastSimTick);
        return (int) Math.max(0L, fireRemainingTicks - elapsed);
    }

    /**
     * Places a compact map label pill near (anchorX, anchorY) inside [minX..maxX, minY..maxY]
     * while avoiding overlaps with existing hub pins, ammo bars, summary chips, and sibling pills.
     * Returns {@code {x1, y1, x2, y2}}.
     */
    public static int[] placeCompactMapLabel(int anchorX, int anchorY, int w, int h,
                                             int minX, int minY, int maxX, int maxY,
                                             List<int[]> occupied) {
        int safeMaxX = Math.max(minX, maxX - w);
        int safeMaxY = Math.max(minY, maxY - h);
        int[][] candidates = {
                {anchorX + 7, anchorY - h / 2},
                {anchorX - w - 7, anchorY - h / 2},
                {anchorX - w / 2, anchorY - h - 7},
                {anchorX - w / 2, anchorY + 8},
                {anchorX + 7, anchorY - h - 5},
                {anchorX - w - 7, anchorY - h - 5},
                {anchorX + 7, anchorY + 7},
                {anchorX - w - 7, anchorY + 7},
                {anchorX + 16, anchorY - h / 2},
                {anchorX - w - 16, anchorY - h / 2},
                {anchorX - w / 2, anchorY - h - 18},
                {anchorX - w / 2, anchorY + 18},
                {anchorX + 18, anchorY - h - 14},
                {anchorX - w - 18, anchorY + 14},
                {anchorX + 28, anchorY - h / 2},
                {anchorX - w - 28, anchorY - h / 2},
                {anchorX - w / 2, anchorY - h - 26},
                {anchorX - w / 2, anchorY + 26},
                {anchorX + 26, anchorY - h - 22},
                {anchorX - w - 26, anchorY - h - 22},
                {anchorX + 26, anchorY + 22},
                {anchorX - w - 26, anchorY + 22},
                {anchorX + 36, anchorY - h / 2},
                {anchorX - w - 36, anchorY - h / 2},
                {anchorX - w / 2, anchorY - h - 36},
                {anchorX - w / 2, anchorY + 36}
        };
        int bestX = Math.max(minX, Math.min(safeMaxX, anchorX + 7));
        int bestY = Math.max(minY, Math.min(safeMaxY, anchorY - h / 2));
        long bestPenalty = Long.MAX_VALUE;
        for (int[] c : candidates) {
            int cx = Math.max(minX, Math.min(safeMaxX, c[0]));
            int cy = Math.max(minY, Math.min(safeMaxY, c[1]));
            long penalty = 0L;
            if (occupied != null) {
                for (int[] box : occupied) {
                    if (box == null || box.length < 4) continue;
                    int ow = Math.min(cx + w + 2, box[2]) - Math.max(cx - 2, box[0]);
                    int oh = Math.min(cy + h + 2, box[3]) - Math.max(cy - 2, box[1]);
                    if (ow > 0 && oh > 0) {
                        penalty += 100_000L + (long) ow * oh * 200L;
                    }
                }
            }
            int dist = Math.abs((cx + w / 2) - anchorX) + Math.abs((cy + h / 2) - anchorY);
            penalty += dist;
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestX = cx;
                bestY = cy;
                if (penalty < 40L) break;
            }
        }
        return new int[]{bestX, bestY, bestX + w, bestY + h};
    }
}
