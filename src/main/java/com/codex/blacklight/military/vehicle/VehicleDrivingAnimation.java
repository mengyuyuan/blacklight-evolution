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
                false, 0.6475, 0.0, 1.20296296,
                14.0, 4.2, 1.45, 4.5, 8.5,
                0.0045, 0.014, 0.24, 0.64, 0.44);

        private static final Profile APC = new Profile(
                true, 0.51, 4.95448276, 1.33064516,
                10.5, 3.5, 0.85, 3.0, 7.5,
                0.0032, 0.011, 0.28, 0.68, 0.0);

        private static final Profile TANK = new Profile(
                true, 0.522, 5.11015384, 1.60,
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
        // Physics uses whole client ticks. Render passes may have different
        // interpolation fractions (including shadows), even at the same tick.
        private final SpeedWindow linear=new SpeedWindow();
        private final SpeedWindow angular=new SpeedWindow();
        private Vec3 lastSample;
        private float lastHeading;
        private int sampleTick;
        private double velocity=Double.NaN;
        private int missingVelocity;
        private double fallingSpeed, descentHeight, lastLanding=-100;
        private double brakeLoad;
        private boolean grounded;
        private double visualBase;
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

        /** Median of three overlapping two-tick velocities. Packet coalescing
         * can produce e.g. 1, 1, 0, 2, 1; all three estimates still vote for
         * 1, while a genuine stop persists and produces a braking impulse. */
        private static final class SpeedWindow{
            double before,a,b,value;
            int n;
            void reset(){n=0;before=a=b=value=0;}
            void add(double v){
                double pair=n==0?v:(v+before)*.5;
                value=n<3?pair:Math.max(Math.min(a,b),Math.min(pair,Math.max(a,b)));
                before=v;
                a=b;
                b=pair;
                n=Math.min(n+1,3);
            }
        }

        void observe(int tick,Vec3 position,float heading){
            observe(tick,position,heading,null);
        }

        void observe(int tick,Vec3 position,float heading,Vec3 synchronizedMotion){
            if(lastSample!=null&&tick==sampleTick)return;
            double synchronizedSpeed=Double.NaN;
            if(synchronizedMotion!=null&&Double.isFinite(synchronizedMotion.lengthSqr())){
                double yaw=Math.toRadians(heading);
                synchronizedSpeed=synchronizedMotion.x*Math.sin(yaw)+synchronizedMotion.z*Math.cos(yaw);
            }
            int gap=tick-sampleTick;
            double turn=Mth.wrapDegrees(heading-lastHeading);
            if(lastSample==null||gap<=0||gap>4||position.distanceToSqr(lastSample)>6.25||Math.abs(turn)>28){
                linear.reset();
                angular.reset();
                velocity=synchronizedSpeed;
                missingVelocity=0;
            }else{
                double yaw=Math.toRadians(heading-turn*.5);
                double distance=(position.x-lastSample.x)*Math.sin(yaw)+(position.z-lastSample.z)*Math.cos(yaw);
                // An AI movement and the vanilla rest packet can overlap.
                // Accept every nonzero velocity immediately. Bridge at most
                // two zero samples while the positions are still changing.
                if(Double.isFinite(synchronizedSpeed)&&Math.abs(synchronizedSpeed)<.0002
                        &&Double.isFinite(velocity)&&Math.abs(velocity)>.0002){
                    missingVelocity+=gap;
                    if(missingVelocity>2||(missingVelocity>1&&Math.abs(distance)<.0005))
                        velocity=0;
                }else{
                    velocity=synchronizedSpeed;
                    missingVelocity=0;
                }
                for(int i=0;i<gap;i++){
                    linear.add(distance/gap);
                    angular.add(turn/gap);
                }
            }
            lastSample=position;
            sampleTick=tick;
            lastHeading=heading;
        }

        public double brakeLoad(){return brakeLoad;}
        public double sideSpeed(Profile profile,boolean right){
            double turn=Math.toRadians(yawRateDeg)*profile.trackHalfWidth();
            return forwardSpeed+(right?-turn:turn);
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
            return step(profile,clockTicks,pos,yawDeg,targetTurretYaw,targetGunPitch,engineRunning,
                    driveLoad,maxSpeed,targetSlopePitchDeg,targetSlopeRollDeg,null);
        }

        public FramePose step(Profile profile,double clockTicks,Vec3 pos,float yawDeg,float targetTurretYaw,
                float targetGunPitch,boolean engineRunning,float driveLoad,double maxSpeed,
                double targetSlopePitchDeg,double targetSlopeRollDeg,VehicleSuspension contact) {
            if (profile == null || pos == null || !Double.isFinite(clockTicks) || !Float.isFinite(yawDeg)
                    || !Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
                return cachedPose;
            }
            boolean detailed=contact!=null;
            double base=detailed?contact.origin()-pos.y:0;
            if(detailed){
                pos=new Vec3(pos.x,contact.origin(),pos.z);
                targetSlopePitchDeg=contact.pitch();
                targetSlopeRollDeg=contact.roll();
            }
            float safeTurret = Float.isFinite(targetTurretYaw) ? Mth.wrapDegrees(targetTurretYaw) : 0F;
            float safeGunPitch = Float.isFinite(targetGunPitch) ? Mth.clamp(targetGunPitch, -45F, 45F) : 0F;
            double safeMaxSpeed = Double.isFinite(maxSpeed) && maxSpeed > 0.01 ? maxSpeed : 0.35;
            double safeLoad = Float.isFinite(driveLoad) ? Mth.clamp(driveLoad, 0.0, 1.0) : 0.0;
            double safeSlopePitch = Double.isFinite(targetSlopePitchDeg) ? Mth.clamp(targetSlopePitchDeg, -14.0, 14.0) : 0.0;
            double safeSlopeRoll = Double.isFinite(targetSlopeRollDeg) ? Mth.clamp(targetSlopeRollDeg, -10.0, 10.0) : 0.0;

            if (!initialized || grounded!=detailed) {
                initialized=true;
                grounded=detailed;
                visualBase=base;
                resetMotion(clockTicks,pos,yawDeg,safeTurret,safeGunPitch,safeSlopePitch,safeSlopeRoll);
                return cachedPose;
            }

            double dt = clockTicks - lastClock;
            if (dt < -2.0 || dt > 12.0) {
                visualBase=base;
                resetMotion(clockTicks, pos, yawDeg, safeTurret, safeGunPitch, safeSlopePitch, safeSlopeRoll);
                return cachedPose;
            }
            if (dt < 1e-4) {
                return cachedPose;
            }
            visualBase=base;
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
            double dYawDeg = Mth.wrapDegrees(yawDeg - lastYaw);
            double dYawRad = Math.toRadians(dYawDeg);
            // Project on the midpoint of the arc. Reverse travel and turns
            // across the +/-180 degree seam retain their physical direction.
            double yawRad = Math.toRadians(yawDeg) - dYawRad * 0.5;
            double forwardDelta = dx * Math.sin(yawRad) + dz * Math.cos(yawRad);

            leftTravel += forwardDelta + profile.trackHalfWidth() * dYawRad;
            rightTravel += forwardDelta - profile.trackHalfWidth() * dYawRad;
            // Keep the double odometers continuous: a wheel revolution and a
            // full belt loop are not commensurate. Wrap each at its own pose.
            double speed=Double.isFinite(velocity)?velocity:lastSample==null?forwardDelta/dt:linear.value;
            double turn=lastSample==null?dYawDeg/dt:angular.value;
            double instSpeed = Mth.clamp(speed, -safeMaxSpeed * 1.5, safeMaxSpeed * 1.5);
            double nextSpeed=forwardSpeed+(instSpeed-forwardSpeed)*(1-Math.exp(-dt*.66));
            double accel=Mth.clamp((nextSpeed-forwardSpeed)/dt,-.35,.35);
            forwardSpeed=nextSpeed;
            double instYawRate=Mth.clamp(turn,-4.5,4.5);
            yawRateDeg+=(instYawRate-yawRateDeg)*(1-Math.exp(-dt*.55));

            double steerSign = forwardSpeed < -0.02 ? -1.0 : 1.0;
            double targetSteer = profile.tracked()
                    ? 0.0
                    : Mth.clamp((yawRateDeg / 3.0) * profile.maxSteerRad() * steerSign,
                            -profile.maxSteerRad(), profile.maxSteerRad());
            steerRad += (targetSteer - steerRad) * (1.0 - Math.exp(-dt * 0.55));

            double groundPitchDelta = 0, groundRollDelta = 0;
            if (detailed) {
                groundPitchDelta = safeSlopePitch - terrainPitch;
                groundRollDelta = safeSlopeRoll - terrainRoll;
                terrainPitch = safeSlopePitch;
                terrainRoll = safeSlopeRoll;
                // Trigger once as the downhill stroke ends, not every frame in flight.
                fallingSpeed+=(Math.max(0,-dy/dt)-fallingSpeed)*(1-Math.exp(-dt*1.15));
                if(dy<0)descentHeight-=dy;
                else if(dy>.001)descentHeight=Math.max(0,descentHeight-2*dy);
                if(fallingSpeed<.036){
                    if(descentHeight>.145&&clockTicks-lastLanding>=7){
                        lastDropStrength=Math.max(lastDropStrength,Math.min(1,descentHeight*1.23));
                        lastLanding=clockTicks;
                    }
                    descentHeight=0;
                }
            } else {
                if(Math.abs(dy)<=1.5){
                    visualYOffset=Mth.clamp(visualYOffset-dy,-1.2,1.2);
                    pitchVel-=dy*profile.stepPitchGain()*(dy>0?.35:.28);
                    heaveVel-=dy*(dy>0?.022:.065);
                    if(dy<-.04)lastDropStrength=Math.max(lastDropStrength,Math.min(1,-dy));
                }
                visualYOffset*=Math.exp(-dt*.58);
                if(Math.abs(visualYOffset)<1e-4)visualYOffset=0;
                double alpha=1.0-Math.exp(-dt*.32);
                terrainPitch+=(safeSlopePitch-terrainPitch)*alpha;
                terrainRoll+=(safeSlopeRoll-terrainRoll)*alpha;
            }
            if(clockTicks-lastLanding>3&&detailed)lastDropStrength=0;

            double speedRatio = Mth.clamp(forwardSpeed / safeMaxSpeed, -1.2, 1.2);
            double turnRatio = Mth.clamp(yawRateDeg / 3.0, -1.5, 1.5);
            // Acceleration relative to each chassis' available speed gives a
            // long, low pitch on a tracked launch and a sharper truck dive.
            boolean opposing = accel*forwardSpeed < 0;
            double transfer = Mth.clamp(accel/safeMaxSpeed,-.34,.34);
            double braking=opposing&&Math.abs(speedRatio)>.075?Mth.clamp((Math.abs(transfer)-.055)*6.3,0,1):0;
            brakeLoad+=(braking-brakeLoad)*(1-Math.exp(-dt*(braking>brakeLoad?1.35:.58)));
            double targetPitch = Mth.clamp(-transfer*profile.accelPitchGain()*(opposing?1.24:1.45),
                    -profile.maxPitch(),profile.maxPitch());
            double targetRoll = speedRatio*turnRatio*profile.turnRollGain()*2.65;
            // A small internal step keeps the same damping at 20, 60 and 144 fps.
            int substeps=Math.max(1,(int)Math.ceil(dt*8));
            double stepDt=dt/substeps;
            double damp=Math.pow(profile.springDamping(),stepDt);
            double k=profile.springStiffness();
            for(int i=0;i<substeps;i++){
                // Only the sprung mass lags a change of support plane. The
                // spindles and track bed never receive a second base impulse.
                if(detailed){
                    pitch-=groundPitchDelta*.74/substeps;
                    roll-=groundRollDelta*.72/substeps;
                    heave-=dy*.77/substeps;
                }
                pitchVel=(pitchVel+(targetPitch-pitch)*k*stepDt)*damp;
                double p=pitch+pitchVel*stepDt;
                pitch=Mth.clamp(p,-profile.maxPitch(),profile.maxPitch());
                if(p!=pitch&&p*pitchVel>0)pitchVel=0;
                rollVel=(rollVel+(targetRoll-roll)*k*stepDt)*damp;
                double r=roll+rollVel*stepDt;
                roll=Mth.clamp(r,-profile.maxRoll(),profile.maxRoll());
                if(r!=roll&&r*rollVel>0)rollVel=0;
                heaveVel=(heaveVel-heave*k*1.55*stepDt)*damp;
                double h=heave+heaveVel*stepDt;
                heave=Mth.clamp(h,-.145,.105);
                if(h!=heave&&h*heaveVel>0)heaveVel=0;
            }

            // Settle the last fraction of a degree after a load change on
            // level ground, without suppressing the first rebound or a turn.
            if(Math.abs(transfer)<.004&&Math.abs(dy)<1e-6&&Math.abs(targetRoll)<.01
                    &&Math.abs(groundPitchDelta)+Math.abs(groundRollDelta)<.002){
                double settle=Math.exp(-dt*.33);
                if(Math.abs(pitch)+Math.abs(pitchVel)<.67){pitch*=settle;pitchVel*=settle;}
                if(Math.abs(roll)+Math.abs(rollVel)<.67){roll*=settle;rollVel*=settle;}
                if(Math.abs(heave)+Math.abs(heaveVel)<.03){heave*=settle;heaveVel*=settle;}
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
            // On sampled terrain the road already excites the suspension.
            // Retain only a light track-joint ripple on level ground.
            double roadHeave = speedFrac > .04 ? profile.roadBounceAmp()*speedFrac
                    * (detailed?.16:1)*(Math.sin(travelSum*3.2)*.65+Math.sin(travelDiff*5.1)*.35):0;
            double roadRoll = !detailed&&speedFrac>.04?.34*speedFrac*Math.sin(travelSum*2.4+1.1):0;

            double turretAlpha = 1.0 - Math.exp(-dt * 1.52);
            smoothTurretYaw = Mth.wrapDegrees((float) (smoothTurretYaw
                    + Mth.wrapDegrees(safeTurret - (float) smoothTurretYaw) * turretAlpha));
            smoothGunPitch += (safeGunPitch - smoothGunPitch) * turretAlpha;

            double targetPullback = speedFrac * (profile.tracked() ? 0.42 : 0.58);
            chasePullback += (targetPullback - chasePullback) * (1.0 - Math.exp(-dt * 0.25));

            double jitterPhase = (travelSum * 3.8) % (Math.PI * 200);
            double jitterAmp = speedFrac > 0.03 ? (profile.tracked() ? 0.022 : 0.028) * speedFrac : 0.0;

            lastPos = pos;
            lastYaw = yawDeg;

            double finalPitch = Mth.clamp(pitch + idlePitch, -profile.maxPitch() - 0.5, profile.maxPitch() + 0.5);
            double finalRoll = Mth.clamp(roll + roadRoll, -profile.maxRoll() - 0.5, profile.maxRoll() + 0.5);
            double finalHeave = Mth.clamp(heave + idleHeave + roadHeave, -0.15, 0.10);

            cachedPose = new FramePose(
                    leftTravel, rightTravel, steerRad,
                    finalPitch, finalRoll, finalHeave,
                    terrainPitch, terrainRoll, visualBase+visualYOffset,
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
            linear.reset();
            angular.reset();
            fallingSpeed=brakeLoad=descentHeight=0;
            lastLanding=-100;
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
                    terrainPitch, terrainRoll, visualBase,
                    smoothTurretYaw, smoothGunPitch, 0, 0, 0, 0);
        }
    }

    private static final Map<MilitaryVehicle, State> STATES = new WeakHashMap<>();

    public static FramePose update(
            MilitaryVehicle vehicle,
            Vec3 pos,
            float yawDeg,
            float partial,
            double slopePitchDeg,
            double slopeRollDeg) {
        return update(vehicle,pos,yawDeg,partial,slopePitchDeg,slopeRollDeg,null);
    }

    public static FramePose update(MilitaryVehicle vehicle, Vec3 pos, float yawDeg, float partial,
                                   double slopePitchDeg, double slopeRollDeg,VehicleSuspension contact) {
        if (vehicle == null) return FramePose.ZERO;
        double clock = vehicle.tickCount + (double)partial;
        State state = STATES.computeIfAbsent(vehicle, ignored -> new State());
        state.observe(vehicle.tickCount,vehicle.position(),vehicle.getYRot(),vehicle.getDeltaMovement());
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
                slopeRollDeg,contact);
    }

    public static FramePose current(MilitaryVehicle vehicle) {
        if (vehicle == null) return FramePose.ZERO;
        State state = STATES.get(vehicle);
        return state == null ? FramePose.ZERO : state.current();
    }

    public static double sideSpeed(MilitaryVehicle vehicle,boolean right){
        State state=STATES.get(vehicle);
        return state==null?0:state.sideSpeed(Profile.forChassis(vehicle.chassisId()),right);
    }
    public static double braking(MilitaryVehicle vehicle){
        State state=STATES.get(vehicle);
        return state==null?0:state.brakeLoad();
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
