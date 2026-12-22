package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.client.vehicle.VehicleSeatPose;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleDrivingAnimationTest {
    @Test void authoredWheelRadiiAndReverseRotationAreExactAcrossAllChassis() {
        var truck = new MilitaryVehicleModel("truck");
        var apc = new MilitaryVehicleModel("apc");
        var tank = new MilitaryVehicleModel("tank");

        assertEquals(0.6475, truck.wheelRadius(), 1e-4);
        assertEquals(0.51, apc.wheelRadius(), 1e-4);
        assertEquals(0.522, tank.wheelRadius(), 1e-4);

        double dist = truck.wheelRadius() * Math.PI * 0.5; // 90 deg rotation
        truck.pose(0, 0, dist, dist, 0, 0, 0);
        assertEquals(Math.PI * 0.5, truck.root().getChild("body").getChild("left_wheel_1").xRot, 1e-5);

        truck.pose(0, 0, -dist, -dist, 0, 0, 0);
        assertEquals(-Math.PI * 0.5, truck.root().getChild("body").getChild("left_wheel_1").xRot, 1e-5);
    }

    @Test void trackedVehiclesCounterRotateTracksWhileTruckUsesAckermannFrontSteering() {
        var tankState = new VehicleDrivingAnimation.State();
        var tankProf = VehicleDrivingAnimation.Profile.forChassis("tank");
        tankState.step(tankProf, 0, Vec3.ZERO, 0F, 0F, 0F, true, 0F, 0.25, 0, 0);
        // Pivot in place (+yawDelta -> turning toward +X / right side): left track moves forward (+), right track reverses (-)
        var tankTurn = tankState.step(tankProf, 1, Vec3.ZERO, 3F, 0F, 0F, true, 0.5F, 0.25, 0, 0);
        assertTrue(tankTurn.leftTravel() > 0.05 && tankTurn.rightTravel() < -0.05,
                "tank pivot turn should counter-rotate tracks: " + tankTurn);
        assertEquals(0.0, tankTurn.steerRad(), 1e-9);

        // Truck driving forward while steering toward +X (+yawDelta -> right side is inner wheel)
        var truckState = new VehicleDrivingAnimation.State();
        var truckProf = VehicleDrivingAnimation.Profile.forChassis("truck");
        truckState.step(truckProf, 0, Vec3.ZERO, 0F, 0F, 0F, true, 0F, 0.40, 0, 0);
        VehicleDrivingAnimation.FramePose truckTurn = VehicleDrivingAnimation.FramePose.ZERO;
        for (int t = 1; t <= 10; t++) {
            float yaw = t * 2.5F;
            double rad = Math.toRadians(yaw);
            Vec3 pos = new Vec3(Math.sin(rad) * 0.35 * t, 0, Math.cos(rad) * 0.35 * t);
            truckTurn = truckState.step(truckProf, t, pos, yaw, 0F, 0F, true, 0.7F, 0.40, 0, 0);
        }
        assertTrue(truckTurn.steerRad() > 0.1, "truck forward +yaw should steer positively: " + truckTurn.steerRad());

        var truckModel = new MilitaryVehicleModel("truck");
        truckModel.pose(0, 0, truckTurn.leftTravel(), truckTurn.rightTravel(), truckTurn.steerRad(), 0, 0);
        var body = truckModel.root().getChild("body");
        float rightYRot = body.getChild("right_wheel_1").yRot;
        float leftYRot = body.getChild("left_wheel_1").yRot;
        assertTrue(rightYRot > leftYRot && leftYRot > 0.05F,
                "Ackermann inner right wheel must turn sharper than outer left wheel: right=" + rightYRot + " left=" + leftYRot);
        assertEquals(0F, body.getChild("left_wheel_2").yRot, 1e-6);
        assertEquals(0F, body.getChild("right_wheel_3").yRot, 1e-6);

        // Reverse turning flips steering angle smoothly
        var revState = new VehicleDrivingAnimation.State();
        revState.step(truckProf, 0, new Vec3(0, 0, 10), 0F, 0F, 0F, true, 0F, 0.40, 0, 0);
        VehicleDrivingAnimation.FramePose revTurn = VehicleDrivingAnimation.FramePose.ZERO;
        for (int t = 1; t <= 10; t++) {
            float yaw = t * 2.5F;
            double rad = Math.toRadians(yaw);
            Vec3 pos = new Vec3(-Math.sin(rad) * 0.25 * t, 0, 10 - Math.cos(rad) * 0.25 * t);
            revTurn = revState.step(truckProf, t, pos, yaw, 0F, 0F, true, 0.6F, 0.40, 0, 0);
        }
        assertTrue(revTurn.steerRad() < -0.05, "reversing must invert steering sign: " + revTurn.steerRad());
    }

    @Test void sprocketsFollowOneLinkPerToothUnderLoadInEitherDirection() {
        for (String chassis : new String[]{"tank","apc"}) {
            int teeth = chassis.equals("tank") ? 12 : 11;
            var model = new MilitaryVehicleModel(chassis);
            double pitch = model.treadPitch()/16;
            var body = model.root().getChild("body");
            var left = body.getChild("track_left").getChild("track_left_wheel_1");
            var right = body.getChild("track_right").getChild("track_right_wheel_1");
            var road = body.getChild("track_left").getChild("track_left_wheel_2");
            double baseline = left.y;
            for(int j=0;j<teeth;j++)assertNotNull(left.getChild("track_left_wheel_1_tooth_"+j));
            for (double links:new double[]{1,-1,teeth,teeth*10_000+.25,-teeth*10_000-.25}) {
                double travel=links*pitch;
                model.pose(0,0,travel,-travel,0,1,.05);
                double angle=2*Math.PI*links/teeth;
                assertEquals(Math.sin(angle),Math.sin(left.xRot),1e-5);
                assertEquals(Math.cos(angle),Math.cos(left.xRot),1e-5);
                assertEquals(-left.xRot,right.xRot,1e-5);
                assertEquals(baseline,left.y,1e-5,"drive must stay at the centre of the track arc");
                assertEquals(Math.sin(travel/model.wheelRadius()),Math.sin(road.xRot),1e-5);
            }
        }
    }

    @Test void fullBeltOrbitMaintainsPitchAndGroundContactInBothDirections() {
        for (String chassis : new String[]{"tank","apc"}) {
            var model = new MilitaryVehicleModel(chassis);
            int count = chassis.equals("tank") ? 52 : 46;
            double pitch = model.treadPitch();
            double length = count * pitch;
            assertEquals(VehicleDrivingAnimation.Profile.forChassis(chassis).treadPitch(), pitch, 1e-5);
            assertTrue(pitch > 4);
            var body = model.root().getChild("body");
            var left = body.getChild("track_left");
            var right = body.getChild("track_right");
            var first = left.getChild("track_left_tread_0");
            var next = left.getChild("track_left_tread_1");
            var other = right.getChild("track_right_tread_0");
            double z0 = first.z;
            double y0 = first.y;
            double z1 = next.z;
            double halfSpan = z0;
            double radius = body.getChild("track_left").y + y0;
            assertEquals(1.5, radius, 1e-4, "ground face is exactly 1.5 model units below the shoe centre");
            assertEquals(pitch, z0 - z1, 1e-4);
            model.pose(0,0,pitch/16,-pitch/16,0,0,0);
            assertEquals(z1,first.z,1e-4);
            assertTrue(other.z > z0);
            assertTrue(other.y > y0);
            model.pose(0,0,0);
            assertEquals(y0,first.y,1e-5);
            assertEquals(z0,first.z,1e-5);
            for (int step=-count*5; step<=count*5; step++) {
                double distance = pitch * step / 5;
                model.pose(0,0,distance/16,-distance/16,0,0,0);
                for (int i=0; i<count; i++) {
                    var a=left.getChild("track_left_tread_"+i);
                    var b=left.getChild("track_left_tread_"+((i+1)%count));
                    double chord=Math.hypot(a.y-b.y,a.z-b.z);
                    assertTrue(chord<=pitch+.001 && chord>=pitch*.98,"gap in "+chassis+" belt at "+i);
                    double r=(length-4*halfSpan)/(2*Math.PI);
                    double z=Math.signum(a.z)*Math.max(0,Math.abs(a.z)-halfSpan);
                    assertEquals(r,Math.hypot(a.y-y0-r,z),1e-4);
                    assertEquals(z,-Math.sin(a.xRot)*r,1e-4);
                    assertEquals(a.y-y0-r,-Math.cos(a.xRot)*r,1e-4);
                }
            }
            assertEquals(z0,first.z,1e-4);
            assertEquals(y0,first.y,1e-4);
            assertEquals(z0,other.z,1e-4);
            model.pose(0,0,length/32);
            assertEquals(-z0,first.z,1e-4);
            assertEquals(Math.PI,first.xRot,1e-5);
            model.pose(0,0,100_000.0);
            double previous=first.z;
            model.pose(0,0,100_000.01);
            assertTrue(Math.abs(first.z-previous)<=.161);
        }
    }
    @Test void groundContactLockHoldsDuringSteeredSpinAndSuspensionPitchRoll() {
        var model = new MilitaryVehicleModel("truck");
        model.pose(0, 0, 1.2, 1.1, 0.38, 0, 0);
        var body = model.root().getChild("body");
        var wheel = body.getChild("left_wheel_1");
        var before = new PoseStack();
        body.translateAndRotate(before);
        wheel.translateAndRotate(before);
        var mBefore = new Matrix4f(before.last().pose());

        model.feedback(VehicleDrivingAnimation.combine(
                new VehicleFeedbackMotion.Pose(1.5, -1.0, -0.03, 0, 0),
                new VehicleDrivingAnimation.FramePose(1.2, 1.1, 0.38, -2.5, 3.0, -0.04, 0, 0, 0, 0, 0, 0, 0, 0.8, 0.3)));

        var after = new PoseStack();
        body.translateAndRotate(after);
        wheel.translateAndRotate(after);
        for (var pt : new Vector3f[]{new Vector3f(), new Vector3f(1, 0.5F, -0.5F)}) {
            assertTrue(mBefore.transformPosition(new Vector3f(pt)).distance(after.last().pose().transformPosition(new Vector3f(pt))) < 1e-5,
                    "steered spinning front wheel must remain grounded when body rocks");
        }
    }

    @Test void suspensionHandlesAccelSquatBrakeDiveCornerRollAndStepDropSafely() {
        var state = new VehicleDrivingAnimation.State();
        var prof = VehicleDrivingAnimation.Profile.forChassis("truck");
        double maxSpeed = 0.40;

        // Establish rest
        state.step(prof, 0, Vec3.ZERO, 0F, 0F, 0F, true, 0F, maxSpeed, 0, 0);

        // Hard acceleration forward (+Z) -> nose lifts up (negative X pitch)
        VehicleDrivingAnimation.FramePose accelPose = VehicleDrivingAnimation.FramePose.ZERO;
        double z = 0;
        for (int t = 1; t <= 4; t++) {
            z += maxSpeed * (t / 4.0);
            accelPose = state.step(prof, t, new Vec3(0, 0, z), 0F, 0F, 0F, true, 1.0F, maxSpeed, 0, 0);
        }
        assertTrue(accelPose.pitchDeg() < -0.2, "acceleration should produce nose-up squat pitch (<0): " + accelPose.pitchDeg());

        // Cruise & brake abruptly -> nose dives down (positive X pitch)
        for (int t = 5; t <= 20; t++) {
            z += maxSpeed;
            state.step(prof, t, new Vec3(0, 0, z), 0F, 0F, 0F, true, 1.0F, maxSpeed, 0, 0);
        }
        VehicleDrivingAnimation.FramePose brakePose = VehicleDrivingAnimation.FramePose.ZERO;
        for (int t = 21; t <= 25; t++) {
            brakePose = state.step(prof, t, new Vec3(0, 0, z), 0F, 0F, 0F, true, 0.0F, maxSpeed, 0, 0);
        }
        assertTrue(brakePose.pitchDeg() > 0.3, "braking should produce nose-dive pitch (>0): " + brakePose.pitchDeg());

        // Cornering at speed (+yaw toward +X) -> outward centrifugal roll (>0 zRot pushing roof toward -X)
        var turnState = new VehicleDrivingAnimation.State();
        turnState.step(prof, 0, Vec3.ZERO, 0F, 0F, 0F, true, 0F, maxSpeed, 0, 0);
        VehicleDrivingAnimation.FramePose rollPose = VehicleDrivingAnimation.FramePose.ZERO;
        for (int t = 1; t <= 16; t++) {
            float yaw = t * 2.8F;
            double r = Math.toRadians(yaw);
            Vec3 p = new Vec3(Math.sin(r) * 0.38 * t, 0, Math.cos(r) * 0.38 * t);
            rollPose = turnState.step(prof, t, p, yaw, 0F, 0F, true, 0.9F, maxSpeed, 0, 0);
        }
        assertTrue(rollPose.rollDeg() > 0.3, "high-speed turn should roll outward (>0): " + rollPose.rollDeg());

        // Step climb (+1 block) and drop (-1 block) smoothing & compression
        var stepPose = state.step(prof, 26, new Vec3(0, 1.0, z), 0F, 0F, 0F, true, 0.5F, maxSpeed, 0, 0);
        assertTrue(stepPose.visualYOffset() < -0.3 && stepPose.visualYOffset() >= -1.0,
                "1-block climb should ease visualYOffset from below: " + stepPose.visualYOffset());
        for (int t = 27; t <= 42; t++) {
            state.step(prof, t, new Vec3(0, 1.0, z), 0F, 0F, 0F, true, 0F, maxSpeed, 0, 0);
        }
        var dropPose = state.step(prof, 43, new Vec3(0, 0.0, z), 0F, 0F, 0F, true, 0.3F, maxSpeed, 0, 0);
        assertTrue(dropPose.visualYOffset() > 0.3 && state.consumeDropBurst() > 0.5,
                "1-block drop must cushion Y and emit drop burst");

        // NaN & extreme-value safety
        var nanSafe = state.step(prof, Double.NaN, new Vec3(0, Double.NaN, 0), Float.NaN, Float.NaN, Float.NaN, true, Float.NaN, -5, Double.NaN, Double.POSITIVE_INFINITY);
        assertTrue(Double.isFinite(nanSafe.pitchDeg()) && Double.isFinite(nanSafe.rollDeg()) && Double.isFinite(nanSafe.heaveBlocks()));
    }

    @Test void driverSteeringAndInertialSwayStayFiniteAndInsideCab() {
        var player = new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot(), false);
        VehicleSeatPose.apply(player, true, 15F, -5F, 0F, 0.42F, -3.5F, 4.0F);
        assertTrue(Float.isFinite(player.body.zRot) && Math.abs(player.body.zRot) <= 0.05F + 1e-6);
        assertTrue(Float.isFinite(player.body.xRot) && Math.abs(player.body.xRot) <= 0.04F + 1e-6);
        assertTrue(player.rightArm.xRot > player.leftArm.xRot, "positive steering pushes right/left arms asymmetrically");
    }
}
