package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Deterministic procedural driving kinematics, 2nd-order spring suspension,
 * differential wheel/track travel, Ackermann steering, step-climb smoothing,
 * and client turret interpolation.
 */
public final class VehicleDrivingAnimation {
    public record Profile(
            boolean tracked,
            double wheelRadius,
            double treadPitch,
            double trackHalfWidth,
            double accelPitchGain,
            double maxPitch,
            double turnRollGain,
            double maxRoll,
            double stepPitchGain,
            double idleRumbleAmp,
            double roadBounceAmp,
            double springStiffness,
            double springDamping,
            double maxSteerRad) {

        private static final Profile TRUCK = new Profile(
                false, 0.6475, 0.0, 1.20,
                14.0, 4.2, 1.45, 4.5, 8.5,
                0.0045, 0.014, 0.24, 0.64, 0.44);

        private static final Profile APC = new Profile(
                true, 0.5304, 5.60, 1.33,
                10.5, 3.5, 0.85, 3.0, 7.5,
                0.0032, 0.011, 0.28, 0.68, 0.0);

        private static final Profile TANK = new Profile(
                true, 0.5464, 5.710769, 1.60,
                8.5, 3.2, 0.50, 2.0, 6.8,
                0.0024, 0.0085, 0.22, 0.72, 0.0);

        public static Profile forChassis(String chassisId) {
            if ("tank".equals(chassisId)) return TANK;
            if ("apc".equals(chassisId)) return APC;
            return TRUCK;
        }
    }

    public record FramePose(
            double leftTravel,
            double rightTravel,
            double steerRad,
            double pitchDeg,
            double rollDeg,
            double heaveBlocks,
            double terrainPitchDeg,
            double terrainRollDeg,
            double visualYOffset,
            double turretYawDeg,
            double gunPitchDeg,
            double roadJitterPhase,
            double roadJitterAmp,
            double speedFraction,
            double chasePullback) {

        public static final FramePose ZERO = new FramePose(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public static final class State {
        private boolean initialized;
        private double lastClock;
        private Vec3 lastPos = Vec3.ZERO;
        private float lastYaw;
        private double leftTravel;
        private double rightTravel;
        private double forwardSpeed;
        private double yawRateDeg;
        private double steerRad;
        private double pitch;
        private double pitchVel;
        private double roll;
        private double rollVel;
        private double heave;
        private double heaveVel;
        private double visualYOffset;
        private double terrainPitch;
        private double terrainRoll;
        private double smoothTurretYaw;
        private double smoothGunPitch;
        private double chasePullback;
        private double lastDropStrength;
        private FramePose cachedPose = FramePose.ZERO;

        public FramePose current() {
            return cachedPose;
        }

        public double consumeDropBurst() {
            double out = lastDropStrength;
            lastDropStrength = 0;
            return out;
        }

        public FramePose step(
                Profile profile,
                double clockTicks,
                Vec3 pos,
                float yawDeg,
                float targetTurretYaw,
                float targetGunPitch,
                boolean engineRunning,
                float driveLoad,
                double maxSpeed,
                double targetSlopePitchDeg,
                double targetSlopeRollDeg) {
            if (profile == null || pos == null || !Double.isFinite(clockTicks) || !Float.isFinite(yawDeg)
                    || !Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
                return cachedPose;
            }
            float safeTurret = Float.isFinite(targetTurretYaw) ? Mth.wrapDegrees(targetTurretYaw) : 0F;
            float safeGunPitch = Float.isFinite(targetGunPitch) ? Mth.clamp(targetGunPitch, -45F, 45F) : 0F;
            double safeMaxSpeed = Double.isFinite(maxSpeed) && maxSpeed > 0.01 ? maxSpeed : 0.35;
            double safeLoad = Float.isFinite(driveLoad) ? Mth.clamp(driveLoad, 0.0, 1.0) : 0.0;
            double safeSlopePitch = Double.isFinite(targetSlopePitchDeg) ? Mth.clamp(targetSlopePitchDeg, -14.0, 14.0) : 0.0;
            double safeSlopeRoll = Double.isFinite(targetSlopeRollDeg) ? Mth.clamp(targetSlopeRollDeg, -7.0, 7.0) : 0.0;

            if (!initialized) {
                initialized = true;
                lastClock = clockTicks;
                lastPos = pos;
                lastYaw = yawDeg;
                smoothTurretYaw = safeTurret;
                smoothGunPitch = safeGunPitch;
                terrainPitch = safeSlopePitch;
                terrainRoll = safeSlopeRoll;
                cachedPose = new FramePose(
                        0, 0, 0, 0, 0, 0, terrainPitch, terrainRoll, 0,
                        smoothTurretYaw, smoothGunPitch, 0, 0, 0, 0);
                return cachedPose;
            }

            double dt = clockTicks - lastClock;
            if (dt < -2.0 || dt > 12.0) {
                resetMotion(clockTicks, pos, yawDeg, safeTurret, safeGunPitch, safeSlopePitch, safeSlopeRoll);
                return cachedPose;
            }
            if (dt < 1e-4) {
                return cachedPose;
            }
            dt = Math.min(dt, 4.0);
            lastClock = clockTicks;

            double dx = pos.x - lastPos.x;
            double dy = pos.y - lastPos.y;
            double dz = pos.z - lastPos.z;
            if (dx * dx + dz * dz > 6.25 || Math.abs(dy) > 2.5) {
                resetMotion(clockTicks, pos, yawDeg, safeTurret, safeGunPitch, safeSlopePitch, safeSlopeRoll);
                return cachedPose;
            }

            // Chassis +Z forward at yaw 0, +X at yaw +90
            double yawRad = Math.toRadians(yawDeg);
            double forwardDelta = dx * Math.sin(yawRad) + dz * Math.cos(yawRad);
            double dYawDeg = Mth.wrapDegrees(yawDeg - lastYaw);
            double dYawRad = Math.toRadians(dYawDeg);

            if (profile.tracked()) {
                leftTravel += forwardDelta + profile.trackHalfWidth() * dYawRad;
                rightTravel += forwardDelta - profile.trackHalfWidth() * dYawRad;
            } else {
                leftTravel += forwardDelta + profile.trackHalfWidth() * dYawRad * 0.5;
                rightTravel += forwardDelta - profile.trackHalfWidth() * dYawRad * 0.5;
            }
            leftTravel = wrapSafeTravel(leftTravel, profile);
            rightTravel = wrapSafeTravel(rightTravel, profile);

            double effDt = Math.max(dt, 0.05);
            double instSpeed = Mth.clamp(forwardDelta / effDt, -safeMaxSpeed * 1.5, safeMaxSpeed * 1.5);
            double alphaV = 1.0 - Math.exp(-dt * 0.65);
            double nextSpeed = forwardSpeed + (instSpeed - forwardSpeed) * alphaV;
            double accel = Mth.clamp((nextSpeed - forwardSpeed) / effDt, -0.35, 0.35);
            forwardSpeed = nextSpeed;

            double instYawRate = Mth.clamp(dYawDeg / effDt, -4.5, 4.5);
            yawRateDeg += (instYawRate - yawRateDeg) * (1.0 - Math.exp(-dt * 0.55));

            double steerSign = forwardSpeed < -0.02 ? -1.0 : 1.0;
            double targetSteer = profile.tracked()
                    ? 0.0
                    : Mth.clamp((yawRateDeg / 3.0) * profile.maxSteerRad() * steerSign,
                            -profile.maxSteerRad(), profile.maxSteerRad());
            steerRad += (targetSteer - steerRad) * (1.0 - Math.exp(-dt * 0.55));

            if (Math.abs(dy) > 0.04 && Math.abs(dy) <= 1.5) {
                visualYOffset = Mth.clamp(visualYOffset - dy, -1.2, 1.2);
                if (dy > 0) {
                    pitchVel -= dy * profile.stepPitchGain() * 0.35;
                    heaveVel -= dy * 0.022;
                } else {
                    heaveVel += dy * 0.065;
                    pitchVel += Math.abs(dy) * profile.stepPitchGain() * 0.28;
                    lastDropStrength = Math.max(lastDropStrength, Math.min(1.0, Math.abs(dy)));
                }
            }
            visualYOffset *= Math.exp(-dt * 0.58);
            if (Math.abs(visualYOffset) < 1e-4) visualYOffset = 0.0;

            double targetPitch = -accel * profile.accelPitchGain();
            double speedRatio = Mth.clamp(forwardSpeed / safeMaxSpeed, -1.2, 1.2);
            double turnRatio = Mth.clamp(yawRateDeg / 3.0, -1.5, 1.5);
            double targetRoll = speedRatio * turnRatio * profile.turnRollGain() * 2.4
                    + turnRatio * profile.turnRollGain() * 0.35;

            int substeps = dt > 1.0 ? (int) Math.ceil(dt) : 1;
            double stepDt = dt / substeps;
            double damp = Math.pow(profile.springDamping(), stepDt);
            for (int i = 0; i < substeps; i++) {
                pitchVel = (pitchVel + (targetPitch - pitch) * profile.springStiffness() * stepDt) * damp;
                pitch = Mth.clamp(pitch + pitchVel * stepDt, -profile.maxPitch(), profile.maxPitch());

                rollVel = (rollVel + (targetRoll - roll) * profile.springStiffness() * stepDt) * damp;
                roll = Mth.clamp(roll + rollVel * stepDt, -profile.maxRoll(), profile.maxRoll());

                heaveVel = (heaveVel - heave * profile.springStiffness() * 1.15 * stepDt) * damp;
                heave = Mth.clamp(heave + heaveVel * stepDt, -0.12, 0.08);
            }

            double speedFrac = Mth.clamp(Math.abs(forwardSpeed) / safeMaxSpeed, 0.0, 1.0);
            double engineAmp = engineRunning
                    ? profile.idleRumbleAmp() * (0.65 + 0.85 * Math.max(safeLoad, speedFrac))
                    : 0.0;
            double idleHeave = engineAmp * (Math.sin(clockTicks * 1.45) * 0.7 + Math.sin(clockTicks * 3.1) * 0.3);
            double idlePitch = engineRunning
                    ? (0.09 + 0.14 * Math.max(safeLoad, speedFrac)) * Math.sin(clockTicks * 1.25 + 0.6)
                    : 0.0;

            double travelSum = leftTravel + rightTravel;
            double travelDiff = leftTravel - rightTravel;
            double roadHeave = speedFrac > 0.04
                    ? profile.roadBounceAmp() * speedFrac * (Math.sin(travelSum * 3.2) * 0.65 + Math.sin(travelDiff * 5.1) * 0.35)
                    : 0.0;
            double roadRoll = speedFrac > 0.04
                    ? 0.45 * speedFrac * Math.sin(travelSum * 2.4 + 1.1)
                    : 0.0;

            double slopeAlpha = 1.0 - Math.exp(-dt * 0.32);
            terrainPitch += (safeSlopePitch - terrainPitch) * slopeAlpha;
            terrainRoll += (safeSlopeRoll - terrainRoll) * slopeAlpha;

            double turretAlpha = 1.0 - Math.exp(-dt * 0.65);
            smoothTurretYaw = Mth.wrapDegrees((float) (smoothTurretYaw
                    + Mth.wrapDegrees(safeTurret - (float) smoothTurretYaw) * turretAlpha));
            smoothGunPitch += (safeGunPitch - smoothGunPitch) * turretAlpha;

            double targetPullback = speedFrac * (profile.tracked() ? 0.42 : 0.58);
            chasePullback += (targetPullback - chasePullback) * (1.0 - Math.exp(-dt * 0.25));

            double jitterPhase = travelSum * 3.8;
            double jitterAmp = speedFrac > 0.03 ? (profile.tracked() ? 0.022 : 0.028) * speedFrac : 0.0;

            lastPos = pos;
            lastYaw = yawDeg;

            double finalPitch = Mth.clamp(pitch + idlePitch, -profile.maxPitch() - 0.5, profile.maxPitch() + 0.5);
            double finalRoll = Mth.clamp(roll + roadRoll, -profile.maxRoll() - 0.5, profile.maxRoll() + 0.5);
            double finalHeave = Mth.clamp(heave + idleHeave + roadHeave, -0.15, 0.10);

            cachedPose = new FramePose(
                    leftTravel, rightTravel, steerRad,
                    finalPitch, finalRoll, finalHeave,
                    terrainPitch, terrainRoll, visualYOffset,
                    smoothTurretYaw, smoothGunPitch,
                    jitterPhase, jitterAmp,
                    speedFrac, chasePullback);
            return cachedPose;
        }

        private void resetMotion(double clockTicks, Vec3 pos, float yawDeg, float turretYaw, float gunPitch, double slopePitch, double slopeRoll) {
            lastClock = clockTicks;
            lastPos = pos;
            lastYaw = yawDeg;
            forwardSpeed = 0;
            yawRateDeg = 0;
            steerRad = 0;
            pitch = pitchVel = 0;
            roll = rollVel = 0;
            heave = heaveVel = 0;
            visualYOffset = 0;
            terrainPitch = slopePitch;
            terrainRoll = slopeRoll;
            smoothTurretYaw = turretYaw;
            smoothGunPitch = gunPitch;
            chasePullback = 0;
            lastDropStrength = 0;
            cachedPose = new FramePose(
                    leftTravel, rightTravel, 0, 0, 0, 0,
                    terrainPitch, terrainRoll, 0,
                    smoothTurretYaw, smoothGunPitch, 0, 0, 0, 0);
        }
    }

    private static double wrapSafeTravel(double travel, Profile profile) {
        if (Math.abs(travel) < 1e5) return travel;
        double wheelCirc = 2.0 * Math.PI * profile.wheelRadius();
        double cycle = profile.treadPitch() > 0 ? (profile.treadPitch() / 16.0) * 100.0 : wheelCirc * 100.0;
        return travel - Math.floor(travel / cycle) * cycle;
    }

    private static final Map<MilitaryVehicle, State> STATES = new WeakHashMap<>();

    public static FramePose update(
            MilitaryVehicle vehicle,
            Vec3 pos,
            float yawDeg,
            float partial,
            double slopePitchDeg,
            double slopeRollDeg) {
        if (vehicle == null) return FramePose.ZERO;
        double clock = (vehicle.level() != null ? vehicle.level().getGameTime() : vehicle.tickCount) + partial;
        State state = STATES.computeIfAbsent(vehicle, ignored -> new State());
        return state.step(
                Profile.forChassis(vehicle.chassisId()),
                clock,
                pos,
                yawDeg,
                vehicle.turretYaw(),
                vehicle.gunPitch(),
                vehicle.engineRunning(),
                vehicle.driveLoad(),
                vehicle.definition().maxSpeed(),
                slopePitchDeg,
                slopeRollDeg);
    }

    public static FramePose current(MilitaryVehicle vehicle) {
        if (vehicle == null) return FramePose.ZERO;
        State state = STATES.get(vehicle);
        return state == null ? FramePose.ZERO : state.current();
    }

    public static double consumeDropBurst(MilitaryVehicle vehicle) {
        if (vehicle == null) return 0;
        State state = STATES.get(vehicle);
        return state == null ? 0 : state.consumeDropBurst();
    }

    public static VehicleFeedbackMotion.Pose combine(VehicleFeedbackMotion.Pose combat, FramePose drive) {
        if (combat == null) combat = new VehicleFeedbackMotion.Pose(0, 0, 0, 0, 0);
        if (drive == null) return combat;
        double pitch = Mth.clamp(combat.pitch() + drive.pitchDeg(), -6.5, 6.5);
        double roll = Mth.clamp(combat.roll() + drive.rollDeg(), -6.5, 6.5);
        double heave = Mth.clamp(combat.heave() + drive.heaveBlocks(), -0.20, 0.12);
        return new VehicleFeedbackMotion.Pose(pitch, roll, heave, combat.primaryRecoil(), combat.secondaryRecoil());
    }

    private VehicleDrivingAnimation() {}
}
