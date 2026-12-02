package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/**
 * Pure, zero-Entity-bootstrap math & decision kernel for:
 * 1) 2D momentum chassis driving physics (class handling, service braking vs reverse, handbrake drifting, lateral grip, pitch/roll).
 * 2) Multi-regime urban traffic AI (pre-outbreak calm, safe-zone regulated, containment lockdown, outbreak panic).
 * 3) Right-hand lane discipline, coordinated intersection traffic lights, military/police checkpoint screening,
 *    time-of-day/weather traffic rhythm, and citizen urban society reactions.
 */
public final class UrbanDrivingLogic {
    private UrbanDrivingLogic() {}

    /** Handling & suspension profile for each CivilianVehicle.Variant (id 0..5). */
    public record HandlingProfile(
            float maxSpeed,
            float reverseSpeed,
            float accel,
            float brakeDecel,
            float coastDrag,
            float handbrakeDrag,
            float turnDeg,
            float normalGrip,
            float driftGrip,
            float driftTurnMult,
            float pitchScale,
            float rollScale
    ) {}

    /** Result of a single server tick of 2D chassis dynamics. */
    public record ChassisStep(
            float nextYawDeg,
            double nextVx,
            double nextVz,
            float forwardSpeed,
            float lateralSpeed,
            int nextReverseHold,
            boolean braking,
            boolean reversing,
            boolean drifting
    ) {}

    /** City traffic operating regime driven by crisis tier, safe-zone status, and local threats. */
    public enum TrafficRegime {
        PRE_OUTBREAK_CALM,
        SAFE_ZONE_REGULATED,
        ALERT_CONTAINMENT,
        OUTBREAK_PANIC
    }

    /** Military / Police roadblock checkpoint screening decision. */
    public enum CheckpointDecision {
        INSPECT_AND_PASS,
        PRIORITY_PASS,
        TURN_BACK,
        BREACH_ALARM
    }

    public static final int FLAG_BRAKING = 1;
    public static final int FLAG_REVERSING = 1 << 1;
    public static final int FLAG_DRIFTING = 1 << 2;
    public static final int FLAG_HANDBRAKE = 1 << 3;

    private static final HandlingProfile SEDAN_PROFILE = new HandlingProfile(
            0.56F, 0.22F, 0.046F, 0.072F, 0.955F, 0.935F, 5.2F, 0.80F, 0.18F, 1.42F, 1.00F, 1.00F);
    private static final HandlingProfile TAXI_PROFILE = new HandlingProfile(
            0.58F, 0.23F, 0.049F, 0.074F, 0.955F, 0.935F, 5.4F, 0.81F, 0.17F, 1.45F, 1.05F, 1.05F);
    private static final HandlingProfile POLICE_PROFILE = new HandlingProfile(
            0.66F, 0.26F, 0.058F, 0.084F, 0.962F, 0.945F, 5.6F, 0.86F, 0.20F, 1.38F, 0.88F, 0.82F);
    private static final HandlingProfile AMBULANCE_PROFILE = new HandlingProfile(
            0.54F, 0.21F, 0.042F, 0.068F, 0.950F, 0.925F, 4.3F, 0.76F, 0.22F, 1.28F, 1.22F, 1.32F);
    private static final HandlingProfile FIRE_TRUCK_PROFILE = new HandlingProfile(
            0.45F, 0.18F, 0.032F, 0.058F, 0.942F, 0.915F, 3.2F, 0.78F, 0.26F, 1.18F, 1.35F, 1.42F);
    private static final HandlingProfile EVAC_BUS_PROFILE = new HandlingProfile(
            0.43F, 0.17F, 0.030F, 0.056F, 0.940F, 0.910F, 3.0F, 0.76F, 0.28F, 1.15F, 1.30F, 1.45F);

    public static HandlingProfile profileForVariant(int variantId) {
        return switch (variantId) {
            case 1 -> TAXI_PROFILE;
            case 2 -> POLICE_PROFILE;
            case 3 -> AMBULANCE_PROFILE;
            case 4 -> FIRE_TRUCK_PROFILE;
            case 5 -> EVAC_BUS_PROFILE;
            default -> SEDAN_PROFILE;
        };
    }

    /**
     * Advances 2D chassis velocity & heading by one server tick (1/20s).
     * Separates heading from momentum so handbrake power-slides feel weighty and controllable,
     * service braking smoothly pauses before reversing, and high-speed steering stays rock-steady.
     */
    public static ChassisStep stepChassis(
            HandlingProfile p,
            float yawDeg,
            double vx,
            double vz,
            float inputForward,
            float inputSteer,
            boolean handbrake,
            boolean hasDriver,
            int reverseHoldTicks,
            boolean wetRoad) {
        if (!Float.isFinite(yawDeg)) yawDeg = 0.0F;
        if (!Double.isFinite(vx)) vx = 0.0;
        if (!Double.isFinite(vz)) vz = 0.0;
        float fwdIn = Float.isFinite(inputForward) ? Mth.clamp(inputForward, -1.0F, 1.0F) : 0.0F;
        float strIn = Float.isFinite(inputSteer) ? Mth.clamp(inputSteer, -1.0F, 1.0F) : 0.0F;

        double yawRad = Math.toRadians(yawDeg);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double vFwd = vx * fx + vz * fz;

        float absFwd = (float) Math.abs(vFwd);
        float lowSpeedScale = Mth.clamp(absFwd / 0.13F, 0.0F, 1.0F);
        float highSpeedT = Mth.clamp((absFwd - 0.24F) / Math.max(0.14F, p.maxSpeed - 0.24F), 0.0F, 1.0F);
        float highSpeedDamp = Mth.lerp(highSpeedT, 1.0F, 0.72F);
        float driftBoost = (handbrake && vFwd > 0.12) ? p.driftTurnMult : 1.0F;
        float dirSign = vFwd >= -0.01 ? 1.0F : -1.0F;

        float yawDelta = 0.0F;
        if (hasDriver && absFwd > 0.015F && Math.abs(strIn) > 0.02F) {
            yawDelta = -strIn * p.turnDeg * lowSpeedScale * highSpeedDamp * driftBoost * dirSign;
        }
        float nextYaw = Mth.wrapDegrees(yawDeg + yawDelta);

        boolean braking = false;
        boolean reversing = false;
        int nextReverseHold = Math.max(0, reverseHoldTicks);

        if (!hasDriver) {
            vFwd *= 0.86;
            if (Math.abs(vFwd) < 0.008) vFwd = 0.0;
            nextReverseHold = 0;
        } else if (handbrake) {
            braking = true;
            vFwd *= p.handbrakeDrag;
            // Allow sustained power-slide when holding both gas + handbrake in a fast turn
            if (fwdIn > 0.15F && vFwd > 0.15) {
                vFwd = Math.min(p.maxSpeed * 0.84, vFwd + p.accel * 0.36);
            }
            if (Math.abs(vFwd) < 0.014) vFwd = 0.0;
            nextReverseHold = 0;
        } else if (fwdIn > 0.02F) {
            nextReverseHold = 0;
            if (vFwd < -0.03) {
                vFwd = Math.min(0.0, vFwd + p.brakeDecel);
                braking = true;
            } else {
                float speedFrac = Mth.clamp((float) vFwd / p.maxSpeed, 0.0F, 1.0F);
                float torqueCurve = 1.18F - 0.56F * speedFrac;
                vFwd = Math.min(p.maxSpeed, vFwd + fwdIn * p.accel * torqueCurve);
            }
        } else if (fwdIn < -0.02F) {
            if (vFwd > 0.04) {
                // Dedicated service braking before engaging reverse
                vFwd = Math.max(0.0, vFwd - Math.abs(fwdIn) * p.brakeDecel);
                braking = true;
                nextReverseHold = 4;
            } else if (nextReverseHold > 0) {
                vFwd = 0.0;
                braking = true;
                nextReverseHold--;
            } else {
                reversing = true;
                vFwd = Math.max(-p.reverseSpeed, vFwd + fwdIn * p.accel * 0.68);
            }
        } else {
            vFwd *= p.coastDrag;
            if (Math.abs(vFwd) < 0.006) vFwd = 0.0;
            if (Math.abs(vFwd) < 0.02) nextReverseHold = 0;
        }

        // Project existing momentum into the new heading frame so cornering builds realistic lateral slip
        double nRad = Math.toRadians(nextYaw);
        double nfx = -Math.sin(nRad);
        double nfz = Math.cos(nRad);
        // Right-hand side vector for MC yaw (yaw=0 -> +Z forward, -X right)
        double nrx = -Math.cos(nRad);
        double nrz = -Math.sin(nRad);

        double prevLatInNewFrame = vx * nrx + vz * nrz;
        float grip = handbrake ? p.driftGrip : p.normalGrip;
        if (wetRoad) {
            grip = Math.max(0.12F, grip - 0.06F);
        }
        double nextLat = prevLatInNewFrame * (1.0 - grip);
        if (Math.abs(nextLat) < 0.004) nextLat = 0.0;
        // Clamp runaway lateral velocity
        double maxLat = p.maxSpeed * (handbrake ? 0.58 : 0.30);
        nextLat = Mth.clamp(nextLat, -maxLat, maxLat);

        boolean drifting = hasDriver && (
                (Math.abs(nextLat) >= 0.055 && Math.abs(vFwd) >= 0.14)
                        || (handbrake && Math.abs(vFwd) >= 0.16 && Math.abs(strIn) > 0.25F)
        );

        double nextVx = nfx * vFwd + nrx * nextLat;
        double nextVz = nfz * vFwd + nrz * nextLat;
        return new ChassisStep(
                nextYaw, nextVx, nextVz,
                (float) vFwd, (float) nextLat,
                nextReverseHold, braking, reversing, drifting
        );
    }

    /** Packs driving status flags into a compact int for SynchedEntityData. */
    public static int packDriveFlags(boolean braking, boolean reversing, boolean drifting, boolean handbrake) {
        return (braking ? FLAG_BRAKING : 0)
                | (reversing ? FLAG_REVERSING : 0)
                | (drifting ? FLAG_DRIFTING : 0)
                | (handbrake ? FLAG_HANDBRAKE : 0);
    }

    /** Resolves city traffic regime from disaster tier, safe-zone context, and immediate threat panic. */
    public static TrafficRegime resolveTrafficRegime(int disasterTier, boolean inSafeZone, boolean localPanic) {
        if (localPanic || (disasterTier >= 4 && !inSafeZone)) {
            return TrafficRegime.OUTBREAK_PANIC;
        }
        if (disasterTier <= 0) {
            return TrafficRegime.PRE_OUTBREAK_CALM;
        }
        if (inSafeZone || disasterTier <= 2) {
            return TrafficRegime.SAFE_ZONE_REGULATED;
        }
        return TrafficRegime.ALERT_CONTAINMENT;
    }

    /**
     * Right-hand lane centerline offset (in blocks toward vehicle's right side from road cross-section center),
     * given contiguous road tile counts to the left and right of the current tile.
     */
    public static double computeRightLaneOffset(int leftRoadTiles, int rightRoadTiles) {
        int left = Math.max(0, leftRoadTiles);
        int right = Math.max(0, rightRoadTiles);
        int totalTiles = left + right + 1;
        double roadCenterFromTileCenter = (right - left) * 2.0;
        double rightShiftFromCenter = totalTiles >= 3 ? 3.0 : (totalTiles == 2 ? 2.05 : 0.85);
        return roadCenterFromTileCenter + rightShiftFromCenter;
    }

    /**
     * Computes exact minimum exit distance along horizontal unit direction (nx, nz) so a dismounting
     * 0.7m-wide passenger AABB strictly clears the vehicle's non-rotating axis-aligned bounding box
     * at ANY heading (including 45°/48° drifted stops where diagonal AABB distance is sqrt(2) * halfBox).
     */
    public static double computeSafeExitDistance(float vehicleBbWidth, double dirX, double dirZ) {
        double len = Math.hypot(dirX, dirZ);
        if (!Double.isFinite(len) || len < 1e-4) return Math.max(1.8, vehicleBbWidth * 0.5 + 0.65);
        double nx = Math.abs(dirX / len);
        double nz = Math.abs(dirZ / len);
        double halfBox = Math.max(0.8, vehicleBbWidth * 0.5);
        // Distance to box edge along (nx, nz) is halfBox / max(nx, nz), plus passenger half-width (0.35) + clearance (0.20)
        return (halfBox / Math.max(0.5, Math.max(nx, nz))) + 0.55;
    }

    /** Oriented vehicle-footprint containment check in the vehicle's rotated local XZ frame. */
    public static boolean orientedOverlap(
            double carX, double carZ, float carYawDeg,
            double halfW, double halfL, double targetX, double targetZ, double margin) {
        double rad = Math.toRadians(Float.isFinite(carYawDeg) ? carYawDeg : 0.0F);
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        double rx = -Math.cos(rad), rz = -Math.sin(rad);
        double dx = targetX - carX;
        double dz = targetZ - carZ;
        double localFwd = dx * fx + dz * fz;
        double localLat = dx * rx + dz * rz;
        return Math.abs(localFwd) <= (halfL + margin) && Math.abs(localLat) <= (halfW + margin);
    }

    /**
     * Deterministic synchronized city-wide intersection traffic light phase (zero SavedData overhead).
     * 260-tick cycle (13s): 110t EW green -> 20t all-red clearance -> 110t NS green -> 20t all-red clearance.
     * Unified timing guarantees orthogonal approaches NEVER see simultaneous green across any coordinate boundary.
     */
    public static boolean isGreenLight(BlockPos intersection, Direction.Axis travelAxis, long gameTime) {
        long t = Math.floorMod(gameTime, 260L);
        if (travelAxis == Direction.Axis.X) {
            return t < 110L;
        }
        return t >= 130L && t < 240L;
    }

    /** Whether an AI driver should smoothly halt before an intersection stop line. */
    public static boolean shouldStopForRedLight(
            TrafficRegime regime,
            boolean emergencySirenOn,
            boolean approachingIntersection,
            boolean alreadyInsideIntersection,
            boolean greenLight) {
        if (regime != TrafficRegime.PRE_OUTBREAK_CALM && regime != TrafficRegime.SAFE_ZONE_REGULATED) {
            return false;
        }
        if (emergencySirenOn || !approachingIntersection || alreadyInsideIntersection) {
            return false;
        }
        return !greenLight;
    }

    /** Military / Police checkpoint screening rule for civilian & emergency vehicles. */
    public static CheckpointDecision evaluateCheckpoint(
            boolean emergencyOrEvacBus,
            boolean hasInfectedAboard,
            boolean breaching,
            int disasterTier,
            boolean curfewNight,
            boolean playerOfficer) {
        if (hasInfectedAboard || breaching) {
            return CheckpointDecision.BREACH_ALARM;
        }
        if (emergencyOrEvacBus || playerOfficer) {
            return CheckpointDecision.PRIORITY_PASS;
        }
        if (disasterTier >= 3 || curfewNight) {
            return CheckpointDecision.TURN_BACK;
        }
        return CheckpointDecision.INSPECT_AND_PASS;
    }

    /**
     * Time-of-day, weather, and crisis-stage traffic density planner (cars per nearby player).
     * Morning rush (0..3000) & evening rush (10000..13500) peak calm traffic; night quiets down;
     * outbreak stages surge with emergency & evacuation vehicles.
     */
    public static int targetTrafficCount(long dayTime, boolean raining, int disasterTier, int maxPerPlayer) {
        int cap = Math.max(4, maxPerPlayer);
        if (disasterTier >= 4) return cap;
        if (disasterTier >= 2) return Math.max(5, cap - 1);
        long hour = Math.floorMod(dayTime, 24000L);
        int base;
        if (hour < 3000L || (hour >= 10000L && hour < 13500L)) {
            base = Math.min(cap, 9); // Morning & evening commuter rush hours
        } else if (hour < 10000L) {
            base = Math.min(cap, 7); // Midday active streets
        } else {
            base = 4; // Late-night calm streets
        }
        if (raining) {
            base = Math.max(3, base - 1);
        }
        return base;
    }

    /** Regime- and weather-tuned AI cruise throttle for non-panicked street traffic. */
    public static float computeAiCruiseThrottle(TrafficRegime regime, boolean emergencySiren, boolean evacShuttle, boolean raining) {
        float base = switch (regime) {
            case OUTBREAK_PANIC -> 0.94F;
            case ALERT_CONTAINMENT -> (emergencySiren || evacShuttle) ? 0.76F : 0.52F;
            case SAFE_ZONE_REGULATED -> (emergencySiren || evacShuttle) ? 0.66F : 0.38F;
            case PRE_OUTBREAK_CALM -> emergencySiren ? 0.72F : 0.48F;
        };
        if (raining && regime != TrafficRegime.OUTBREAK_PANIC) {
            base *= 0.85F;
        }
        return Mth.clamp(base, 0.22F, 1.0F);
    }

    /** True when non-essential strolling/plaza residents should hurry toward indoor/market rain shelter. */
    public static boolean shouldSeekRainShelter(boolean raining, boolean alarmed, int crisisStage) {
        return raining && !alarmed && crisisStage < 3;
    }

    /** True when an AI car should slow and yield to an approaching active-siren emergency vehicle. */
    public static boolean shouldYieldToSiren(
            boolean selfEmergencyWithSiren,
            TrafficRegime regime,
            double sirenDistSq,
            double headingDot) {
        if (selfEmergencyWithSiren || regime == TrafficRegime.OUTBREAK_PANIC) {
            return false;
        }
        return sirenDistSq <= 20.0 * 20.0 && headingDot >= 0.35;
    }
}
