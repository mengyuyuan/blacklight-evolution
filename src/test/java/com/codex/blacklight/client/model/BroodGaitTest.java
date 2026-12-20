package com.codex.blacklight.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class BroodGaitTest {
    private static Vector3f xyz(JsonArray point) {
        return new Vector3f(-point.get(0).getAsFloat(), point.get(1).getAsFloat(), point.get(2).getAsFloat());
    }

    private static Quaternionf rotation(Vector3f xyz) {
        return new Quaternionf().rotationZYX(xyz.z, xyz.y, xyz.x);
    }

    @Test void rotatingBothSegmentsOfTheActualAssetReachesTheGroundThroughTorsoMotion() throws Exception {
        var bones = new HashMap<String, JsonObject>();
        try (var in = getClass().getResourceAsStream("/assets/blacklight/geo/blacklight_broodmother_mc.geo.json")) {
            assertNotNull(in);
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var entry : root.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")) {
                var bone = entry.getAsJsonObject();
                bones.put(bone.get("name").getAsString(), bone);
            }
        }
        var solver = new BroodLeg.Solver();
        var pivot = xyz(bones.get("torso").getAsJsonArray("pivot"));
        for (var leg : BroodLeg.LEGS) {
            var hip = xyz(bones.get(leg.leg).getAsJsonArray("pivot"));
            var knee = xyz(bones.get(leg.shin).getAsJsonArray("pivot"));
            var cubes = bones.get(leg.shin).getAsJsonArray("cubes");
            var tip = cubes.get(cubes.size() - 1).getAsJsonObject();
            var base = xyz(tip.getAsJsonArray("pivot"));
            var angles = xyz(tip.getAsJsonArray("rotation")).mul(Mth.DEG_TO_RAD);
            angles.y *= -1;
            var end = new Vector3f(0, xyz(tip.getAsJsonArray("origin")).y
                    + xyz(tip.getAsJsonArray("size")).y - base.y, 0).rotate(rotation(angles)).add(base);
            assertEquals(leg.x, end.x, .003);
            assertEquals(leg.z, end.z, .003);
            for (int i = 0; i < 120; i++) {
                float t = i*.05236f;
                var torso = new Quaternionf().rotationZYX(.12f*Mth.sin(t), .1f*Mth.cos(t), .23f*Mth.sin(t));
                var offset = new Vector3f(1.2f*Mth.sin(t), -3*Mth.cos(t), 2*Mth.cos(t));
                var target = new Vector3f(leg.x - 3*Mth.cos(t), -.14f + 5*Math.max(0, Mth.sin(t)), leg.z + 8*Mth.cos(t));
                for (float pole : new float[]{0, leg.clearGrip(Mth.sin(t), Mth.cos(t), 1)}) {
                    solver.solve(leg, target, new Quaternionf(torso).conjugate(), offset, pole);
                    var lower = new Vector3f(end).sub(knee).rotate(rotation(solver.shinAngles));
                    var upper = new Vector3f(knee).sub(hip).rotate(rotation(solver.thighAngles));
                    assertEquals(leg.thighLength, upper.length(), .001);
                    assertEquals(leg.shinLength, lower.length(), .003);
                    var actual = lower.rotate(rotation(solver.thighAngles)).add(upper).add(hip)
                            .sub(pivot).rotate(torso).add(pivot).add(offset);
                    assertTrue(target.distance(actual) < .009, () -> leg.leg + " " + target + " vs " + actual);
                }
            }
        }
    }

    private static Vector3f foot(BroodGait gait, int i, float p, double x, double z, float yaw) {
        float cos = Mth.cos(yaw*Mth.DEG_TO_RAD), sin = Mth.sin(yaw*Mth.DEG_TO_RAD);
        var v = new Vector3f();
        gait.target(i, p, x, 63, z, cos, sin, v);
        return new Vector3f((-cos*v.x + sin*v.z)/16, (v.y + .14f)/16, (-sin*v.x - cos*v.z)/16);
    }

    @Test void sideGrabBendsOnlyTheNearMiddleKneeAndMirrorsAcrossTheBody() {
        var legs = BroodLeg.LEGS;
        assertEquals(-.85F, legs[2].clearGrip(1, 0, 1), .0001F);
        assertEquals(.85F, legs[3].clearGrip(-1, 0, 1), .0001F);
        for (int i = 0; i < legs.length; i++) {
            if (i != 2) assertEquals(0F, legs[i].clearGrip(1, 0, 1));
            if (i != 3) assertEquals(0F, legs[i].clearGrip(-1, 0, 1));
        }
    }

    @Test void fixedTripodsDoNotSkateOnStraightReverseAndTurningPathsEvenAtTheWorldBorder() {
        var gait = new BroodGait();
        double x = 28999888, z = -27888222;
        float yaw = 169;
        int[] lifted = new int[6];
        int[] probes = {0};
        for (int n = 0; n < 140; n++) {
            double dx = n > 32 && n < 65 ? .18 : 0;
            double dz = n >= 1 && n < 33 ? .25 : n >= 65 && n < 103 ? -.22 : 0;
            float turn = n > 35 && n < 74 ? 4.75f : 0;
            gait.tick(n, x+dx, 63, z+dz, Mth.wrapDegrees(yaw+turn), 1, true,
                    (a,b,c) -> { probes[0]++; return 63; });
            for (int j = 0; j < 4; j++) {
                gait.tick(n, 0, 0, 0, 0, 1, false, (a,b,c) -> fail("Repeated render advanced gait"));
                float p = .25f*j;
                int planted = 0;
                for (int i = 0; i < 6; i++) {
                    var old = foot(gait, i, 0, x, z, yaw);
                    var at = foot(gait, i, p, x+dx*p, z+dz*p, yaw+turn*p);
                    var end = foot(gait, i, 1, x+dx, z+dz, yaw+turn);
                    assertTrue(at.isFinite());
                    if (old.y == 0 && end.y == 0) {
                        planted++;
                        assertEquals(old.x, at.x + dx*p, .00045);
                        assertEquals(old.z, at.z + dz*p, .00045);
                    } else lifted[i]++;
                    if (n >= 125) assertEquals(0, at.y, 1e-5);
                }
                assertTrue(planted >= 3);
            }
            x += dx;
            z += dz;
            yaw += turn;
        }
        for (int frames : lifted) assertTrue(frames > 60);
        assertTrue(probes[0] < 180, "Only probe new footholds");
    }

    @Test void stepsFlightTouchdownAndTeleportRebaseTheFootprints() {
        var gait = new BroodGait();
        gait.tick(1, 0, 63, 0, 0, 1, true, (x,y,z) -> x > 0 ? 63.5 : 63);
        assertEquals(.5f, foot(gait, 1, 1, 0, 0, 0).y, .0001f);
        assertEquals(0, foot(gait, 0, 1, 0, 0, 0).y, .0001f);
        for (int i = 2; i <= 5; i++) gait.tick(i, 0, 64, 0, 0, 1, false, null);
        assertEquals(1, gait.air(1), .001);
        gait.tick(6, 0, 63, 0, 0, 1, true, null);
        assertTrue(gait.landing(1) > .8);
        gait.tick(7, 0, 63, 0, 0, 1, true, null);
        for (int i = 0; i < 6; i++) assertEquals(0, foot(gait, i, 1, 0, 0, 0).y, .001);
        for (int n : new int[]{8, 28, 2}) {
            gait.tick(n, n*100, 63, 0, 180, 1, true, null);
            for (int i = 0; i < 6; i++) {
                var f = foot(gait, i, .3f, n*100, 0, 180);
                assertEquals(BroodLeg.LEGS[i].x/16, f.x, .001);
                assertEquals(BroodLeg.LEGS[i].z/16, f.z, .001);
            }
        }
    }

    @Test void acceleratingSidewaysMidTurnKeepsThreeFeetWithinReach() {
        var gait = new BroodGait();
        var solver = new BroodLeg.Solver();
        var tip = new Vector3f();
        double lastX = 0, lastZ = 22;
        float lastYaw = 0;
        for (int n = 24; n <= 127; n++) {
            double x = -Math.max(0, Math.min(26, n-75))*.195;
            double z = 22 + Math.max(0, Math.min(34, n-34))*.219 - Math.max(0, Math.min(23, n-105))*.16;
            float yaw = 90f*Math.max(0, Math.min(25, n-68))/25f - 90f*Math.max(0, Math.min(19, n-104))/19f;
            gait.tick(n, x, 101, z, yaw, 1, true, null);
            for (int frame = 0; frame < 5; frame++) {
                float p = frame/5f;
                float angle = Mth.lerp(p, lastYaw, yaw)*Mth.DEG_TO_RAD;
                int supports = 0;
                for (int i = 0; i < 6; i++) {
                    gait.target(i, p, Mth.lerp(p, lastX, x), 101, Mth.lerp(p, lastZ, z),
                            Mth.cos(angle), Mth.sin(angle), tip);
                    if (tip.y > .001f) continue;
                    var leg = BroodLeg.LEGS[i];
                    solver.solve(leg, tip, new Quaternionf(), new Vector3f());
                    assertTrue(solver.thighAngles.isFinite());
                    assertTrue(solver.shinAngles.isFinite());
                    float side = i%2 == 0 ? 1 : -1;
                    var hip = i < 2 ? new Vector3f(side*7.8f, 14.5f, -10)
                            : i < 4 ? new Vector3f(side*9, 14.5f, -2.5f) : new Vector3f(side*8.4f, 14.2f, 5.5f);
                    if (tip.distance(hip) < leg.thighLength + leg.shinLength) supports++;
                }
                assertTrue(supports >= 3, "Out of reach at tick " + n + " partial " + p);
            }
            lastX = x;
            lastZ = z;
            lastYaw = yaw;
        }
    }

    @Test void skippingRenderFramesDoesNotSlowDownTheStepClock() {
        var full = new BroodGait();
        var sparse = new BroodGait();
        for (int tick = 0; tick <= 45; tick++) {
            full.tick(tick, 0, 63, tick*.17, 0, 1, true, null);
            if (tick % 3 == 0) {
                sparse.tick(tick, 0, 63, tick*.17, 0, 1, true, null);
                for (int i = 0; i < 6; i++) {
                    var a = foot(full, i, .5f, 0, tick*.17, 0);
                    var b = foot(sparse, i, .5f, 0, tick*.17, 0);
                    assertEquals(0, a.distance(b), .0001);
                }
            }
        }
    }
}
