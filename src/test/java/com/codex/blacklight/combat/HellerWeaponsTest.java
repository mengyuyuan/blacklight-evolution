package com.codex.blacklight.combat;

import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.animation.WeaponMotionClock;
import com.codex.blacklight.client.animation.WeaponMorphTiming;
import com.codex.blacklight.power.CombatSkill;
import com.codex.blacklight.power.HellerWeaponRules;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.PowerWheel;
import com.codex.blacklight.state.BlacklightState;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HellerWeaponsTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void tendrilsFormAndCombatSkillsIntegrateWithWheelAndMask() {
        assertEquals("tendrils", PowerForm.TENDRILS.id());
        assertEquals(1 << 13, PowerForm.TENDRILS.bit());
        assertTrue(WeaponMorphTiming.weapon(PowerForm.TENDRILS));
        assertTrue(WeaponMorphTiming.arm(PowerForm.TENDRILS, false));
        assertTrue(WeaponMorphTiming.arm(PowerForm.TENDRILS, true));
        assertTrue(WeaponMove.supports(PowerForm.TENDRILS));

        boolean inWheel = false;
        for (int i = 0; i < PowerWheel.size(false); i++) {
            if (PowerWheel.form(false, i) == PowerForm.TENDRILS) inWheel = true;
        }
        assertTrue(inWheel);

        assertEquals(WeaponMove.TENDRIL_SLASH_1, WeaponMove.choose(PowerForm.TENDRILS, WeaponMove.Input.ATTACK, false, false, false));
        assertEquals(WeaponMove.TENDRIL_SLASH_2, WeaponMove.TENDRIL_SLASH_1.nextAttack());
        assertEquals(WeaponMove.TENDRIL_CROSS_TEAR, WeaponMove.TENDRIL_SLASH_2.nextAttack());
        assertNull(WeaponMove.TENDRIL_CROSS_TEAR.nextAttack());
        assertEquals(WeaponMove.TENDRIL_BLACK_HOLE, WeaponMove.choose(PowerForm.TENDRILS, WeaponMove.Input.SPECIAL, false, false, false));
        assertEquals(WeaponMove.TENDRIL_BLACK_HOLE, WeaponMove.TENDRIL_SLASH_1.nextSpecial());
        assertEquals(WeaponMove.TENDRIL_BLACK_HOLE, WeaponMove.TENDRIL_SLASH_2.nextSpecial());
        assertEquals(WeaponMove.TENDRIL_BLACK_HOLE, WeaponMove.TENDRIL_CROSS_TEAR.nextSpecial());
        assertEquals(WeaponMove.TENDRIL_CROSS_TEAR, WeaponMove.choose(PowerForm.TENDRILS, WeaponMove.Input.ATTACK, false, true, false));
        assertEquals(WeaponMove.AIR_AUTO1, WeaponMove.choose(PowerForm.TENDRILS, WeaponMove.Input.ATTACK, true, false, false));
        assertEquals(WeaponMove.TENDRIL_AIR_WEB, WeaponMove.choose(PowerForm.TENDRILS, WeaponMove.Input.SPECIAL, true, false, false));

        assertEquals(PowerForm.TENDRILS, CombatSkill.BIO_BOMB.powerRequires());
        assertEquals(PowerForm.SHIELD, CombatSkill.HELLER_SHIELD_PARRY.powerRequires());
        assertEquals(CombatSkill.validMask(), CombatSkill.validMask() | CombatSkill.BIO_BOMB.bit() | CombatSkill.HELLER_SHIELD_PARRY.bit());

        var state = new BlacklightState();
        state.infect();
        state.addEvolutionPoints(5000);
        assertTrue(state.buy(PowerForm.TENDRILS));
        assertTrue(state.buy(PowerForm.SHIELD));
        state.setPrototypeMode(true);
        assertTrue(HellerWeaponRules.canUseBioBomb(state));
        assertEquals(HellerWeaponRules.BIO_BOMB_COOLDOWN_TICKS, HellerWeaponRules.bioBombCooldownTicks(state));
        assertEquals(1.0F, HellerWeaponRules.bioBombDamageMultiplier(state));
        assertTrue(state.buyCombatSkill(CombatSkill.BIO_BOMB));
        assertTrue(state.buyCombatSkill(CombatSkill.HELLER_SHIELD_PARRY));
        assertTrue(state.hasCombatSkill(CombatSkill.BIO_BOMB));
        assertTrue(state.hasCombatSkill(CombatSkill.HELLER_SHIELD_PARRY));
        assertTrue(HellerWeaponRules.bioBombCooldownTicks(state) < HellerWeaponRules.BIO_BOMB_COOLDOWN_TICKS);
        assertTrue(HellerWeaponRules.bioBombDamageMultiplier(state) > 1.0F);
    }

    @Test
    void hellerWeaponRulesMathIsDeterministicAndBounded() {
        assertTrue(HellerWeaponRules.isPerfectParryWindow(100, 100));
        assertTrue(HellerWeaponRules.isPerfectParryWindow(104, 100));
        assertTrue(HellerWeaponRules.isPerfectParryWindow(107, 100));
        assertFalse(HellerWeaponRules.isPerfectParryWindow(108, 100));
        assertFalse(HellerWeaponRules.isPerfectParryWindow(109, 100));
        assertFalse(HellerWeaponRules.isPerfectParryWindow(99, 100));

        var pull = HellerWeaponRules.computePullVelocity(4.0, 1.0, 0.0, 7.0, 0.34);
        assertTrue(pull.x > 0.0 && Double.isFinite(pull.x));
        assertTrue(pull.length() <= 0.35);
        assertEquals(0.0, HellerWeaponRules.computePullVelocity(0.1, 0.0, 0.0, 7.0, 0.34).length());
        assertEquals(0.0, HellerWeaponRules.computePullVelocity(12.0, 0.0, 0.0, 7.0, 0.34).length());

        assertEquals(10, HellerWeaponRules.bioBombPulseInterval(5, 50));
        assertEquals(6, HellerWeaponRules.bioBombPulseInterval(25, 50));
        assertEquals(3, HellerWeaponRules.bioBombPulseInterval(42, 50));

        assertEquals(35, HellerWeaponRules.BIO_BOMB_FUSE_TICKS);
        assertEquals(70, HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS);
        assertEquals(10, HellerWeaponRules.BIO_BOMB_CONVULSE_TICKS);
        assertTrue(HellerWeaponRules.BIO_BOMB_RADIUS >= 11.5);
        assertTrue(HellerWeaponRules.BIO_BOMB_DETONATION_DAMAGE > HellerWeaponRules.BIO_BOMB_INITIAL_DAMAGE);
        assertEquals(0, HellerWeaponRules.bioBombHostStage(0L));
        long armed = HellerWeaponRules.packBioBombHost(12345L, 35, HellerWeaponRules.BIO_BOMB_STAGE_ARMED);
        assertEquals(HellerWeaponRules.BIO_BOMB_STAGE_ARMED, HellerWeaponRules.bioBombHostStage(armed));
        assertEquals(35, HellerWeaponRules.bioBombHostFuse(armed));
        assertEquals(12345L, HellerWeaponRules.bioBombHostStart(armed));
        long convulse = HellerWeaponRules.packBioBombHost(987654L, 10, HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE);
        assertEquals(HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE, HellerWeaponRules.bioBombHostStage(convulse));
        assertEquals(10, HellerWeaponRules.bioBombHostFuse(convulse));
        assertEquals(987654L, HellerWeaponRules.bioBombHostStart(convulse));

        assertTrue(HellerWeaponRules.SNARE_RADIUS < HellerWeaponRules.CROSS_TEAR_RADIUS);
        assertTrue(HellerWeaponRules.CROSS_TEAR_RADIUS < HellerWeaponRules.BLACK_HOLE_RADIUS);
        assertTrue(HellerWeaponRules.BLACK_HOLE_CAST_RANGE >= 10.0);
        assertEquals(ImpactTier.MEDIUM, ImpactTier.of(WeaponMove.TENDRIL_SLASH_1));
        assertEquals(ImpactTier.HEAVY, ImpactTier.of(WeaponMove.TENDRIL_SLASH_2));
        assertEquals(ImpactTier.FINISHER, ImpactTier.of(WeaponMove.TENDRIL_CROSS_TEAR));
        assertEquals(ImpactTier.FINISHER, ImpactTier.of(WeaponMove.TENDRIL_BLACK_HOLE));
        assertEquals(ImpactTier.FINISHER, ImpactTier.of(WeaponMove.TENDRIL_AIR_WEB));
    }

    @Test
    void authoredHellerModelsAndEmblemExistWithValidGeometry() throws Exception {
        Path assets = Path.of("src/main/resources/assets/blacklight");
        var tendrils = JsonParser.parseString(Files.readString(assets.resolve("models/form_tendrils.json"))).getAsJsonObject();
        var joints = tendrils.getAsJsonObject("joints");
        for (String joint : List.of("Arm_R", "Hand_R", "Arm_L", "Hand_L")) {
            assertTrue(joints.has(joint), joint);
            assertTrue(joints.getAsJsonArray(joint).size() > 100, joint);
        }
        assertTrue(tendrils.has("anchors"));

        var shield = JsonParser.parseString(Files.readString(assets.resolve("models/shield_heller_spiked.json"))).getAsJsonObject();
        assertTrue(shield.getAsJsonArray("right").size() == 3);
        assertTrue(shield.getAsJsonArray("up").size() == 3);
        assertTrue(shield.getAsJsonArray("front").size() == 3);
        assertTrue(shield.getAsJsonArray("faces").size() == 6);
        assertTrue(shield.getAsJsonArray("parts").size() >= 15);

        assertTrue(Files.isRegularFile(assets.resolve("textures/gui/emblem_tendrils.png")));
        Path authoredDir = assets.resolve("authored_motions");
        for (String id : List.of("tendril_slash_1", "tendril_slash_2", "tendril_cross_tear",
                "tendril_black_hole", "tendril_air_web", "basic_idle_tendril")) {
            Path clipPath = authoredDir.resolve(id + ".json");
            assertTrue(Files.isRegularFile(clipPath), id + " must exist as authored Prototype 2 MATRIX clip");
            var clipJson = JsonParser.parseString(Files.readString(clipPath)).getAsJsonObject();
            assertEquals("MATRIX", clipJson.get("format").getAsString(), id);
            var tracks = clipJson.getAsJsonArray("animation");
            assertEquals(21, tracks.size(), id);
            assertEquals("Root", tracks.get(0).getAsJsonObject().get("name").getAsString(), id);
            assertEquals("Coord", tracks.get(20).getAsJsonObject().get("name").getAsString(), id);
            assertEquals("Prototype 2", clipJson.getAsJsonObject("source").get("game").getAsString(), id);
            assertFalse(Files.exists(assets.resolve("native_animations/biped/combat/" + id + ".json")),
                    id + " must not keep obsolete ATTRIBUTES fallback");
            assertTrue(MotionLibrary.clip(id).duration() > 0.0F, id);
            assertNotNull(MotionLibrary.pose(id, 0.2F, false), id);
        }
        for (WeaponMove m : List.of(WeaponMove.TENDRIL_SLASH_1, WeaponMove.TENDRIL_SLASH_2,
                WeaponMove.TENDRIL_CROSS_TEAR, WeaponMove.TENDRIL_BLACK_HOLE, WeaponMove.TENDRIL_AIR_WEB)) {
            assertEquals(PowerForm.TENDRILS, m.form);
            var local = LocalWeaponMotion.find(m.id);
            assertTrue(local.isPresent(), m.id + " must resolve to authored 21-bone MATRIX profile");
            assertEquals(21, local.orElseThrow().animation().getAsJsonArray("animation").size(), m.id);
            var clip = MotionLibrary.clip(m.id);
            if (!m.aerial()) {
                var step = com.codex.blacklight.animation.NativeRootMotion.clipStep(clip, 0.0F, clip.duration(), 0.0F);
                assertTrue(step.z > 0.5, m.id + " must advance forward along Coord Z-up +Y: " + step);
            }
            var clawRef = MotionResources.read("claw_auto1.json", 8 * 1024 * 1024);
            if (clawRef.isPresent()) {
                assertNotEquals(clawRef.orElseThrow().getAsJsonArray("animation"),
                        local.orElseThrow().animation().getAsJsonArray("animation"),
                        m.id + " must not alias Claws");
            }
            var sample = WeaponMotionClock.sample(new WeaponVisual(m.ordinal(), 0L, 0F, false, 0F, -1), 5.0);
            assertNotNull(sample, m.id);
            assertEquals(m.id, sample.key(), m.id);
        }
    }

    @Test
    void mobThrowClearsGroundInThirdPersonAndRespectsSteepDownwardAim() {
        double[] normalPitches = {0.0, 15.0, 25.0, 30.0};
        for (double pitch : normalPitches) {
            var look = net.minecraft.world.phys.Vec3.directionFromRotation((float) pitch, 0.0F);
            for (float charge : new float[]{0.0F, 1.0F}) {
                double speed = 1.55 * (1.0 + 0.6 * charge);
                var v = ConsumeSystem.freeThrowVelocity(look, net.minecraft.world.phys.Vec3.ZERO, speed, charge, true);
                assertTrue(v.y > 0.18, "pitch=" + pitch + " charge=" + charge + " must loft above ground, vy=" + v.y);

                double x = 0.0;
                double z = 0.0;
                double y = 0.45;
                var cur = v;
                int airborneTicks = 0;
                while (y > 0.0 && airborneTicks < 80) {
                    x += cur.x;
                    z += cur.z;
                    y += cur.y;
                    cur = cur.add(0.0, -0.08, 0.0).scale(0.98);
                    if (y > 0.0) airborneTicks++;
                }
                double horiz = Math.hypot(x, z);
                assertTrue(airborneTicks >= 7, "pitch=" + pitch + " charge=" + charge + " landed too early: ticks=" + airborneTicks);
                assertTrue(horiz >= 10.0, "pitch=" + pitch + " charge=" + charge + " horizontal distance too short: " + horiz);
            }
        }

        for (double steepPitch : new double[]{55.0, 75.0}) {
            var look = net.minecraft.world.phys.Vec3.directionFromRotation((float) steepPitch, 0.0F);
            var v = ConsumeSystem.freeThrowVelocity(look, net.minecraft.world.phys.Vec3.ZERO, 1.55, 0.0F, true);
            assertTrue(v.y < -0.25, "steep grounded pitch=" + steepPitch + " must aim downward, vy=" + v.y);
        }

        var aerialLook = net.minecraft.world.phys.Vec3.directionFromRotation(30.0F, 0.0F);
        var aerialV = ConsumeSystem.freeThrowVelocity(aerialLook, net.minecraft.world.phys.Vec3.ZERO, 1.55, 0.0F, false);
        assertTrue(aerialV.y < -0.25, "airborne downward throw must aim downward, vy=" + aerialV.y);

        var floor = new net.minecraft.world.phys.AABB(0.0, -1.0, 0.0, 1.0, 0.0, 1.0);
        var half = new net.minecraft.world.phys.Vec3(0.3, 0.975, 0.3);
        var centerAtRelease = new net.minecraft.world.phys.Vec3(0.5, 0.975, 0.5);
        assertTrue(BlockThrowCollision.isExitingFloorGraze(floor, centerAtRelease, new net.minecraft.world.phys.Vec3(1.5, 1.2, 0.5), half));
        assertFalse(BlockThrowCollision.isExitingFloorGraze(floor, centerAtRelease, new net.minecraft.world.phys.Vec3(1.5, 0.7, 0.5), half));
        var wall = new net.minecraft.world.phys.AABB(1.0, 0.0, 0.0, 2.0, 2.0, 1.0);
        assertFalse(BlockThrowCollision.isExitingFloorGraze(wall, centerAtRelease, new net.minecraft.world.phys.Vec3(1.5, 1.2, 0.5), half));
    }

    @Test
    void prototype1GrabThrowAndChargeClipsAreValidAndWhipOverhead() throws Exception {
        Path authoredDir = Path.of("src/main/resources/assets/blacklight/authored_motions");
        for (String id : List.of(GrabThrowMotion.CHARGE_KEY, GrabThrowMotion.RELEASE_KEY)) {
            Path clipPath = authoredDir.resolve(id + ".json");
            assertTrue(Files.isRegularFile(clipPath), id + " must exist");
            var clipJson = JsonParser.parseString(Files.readString(clipPath)).getAsJsonObject();
            assertEquals("MATRIX", clipJson.get("format").getAsString(), id);
            var tracks = clipJson.getAsJsonArray("animation");
            assertEquals(21, tracks.size(), id);
            assertEquals("Root", tracks.get(0).getAsJsonObject().get("name").getAsString(), id);
            assertEquals("Coord", tracks.get(20).getAsJsonObject().get("name").getAsString(), id);
            assertEquals("Prototype 1", clipJson.getAsJsonObject("source").get("game").getAsString(), id);
            float expectedMinDur = id.equals(GrabThrowMotion.RELEASE_KEY) ? 0.65F : 1.0F;
            assertTrue(MotionLibrary.clip(id).duration() >= expectedMinDur, id);
        }

        assertEquals(GrabThrowMotion.RELEASE_KEY, MotionLibrary.resolve(com.codex.blacklight.animation.PlayerAction.GRAB_THROW));
        assertEquals(15, GrabThrowMotion.RELEASE_DURATION_TICKS);

        var sk = com.codex.blacklight.animation.BlacklightSkeleton.get();
        var bind = sk.getPoseMatrices(new com.codex.blacklight.animation.BlacklightPose());
        var bindInv = new org.joml.Matrix4f[bind.length];
        for (int i = 0; i < bind.length; i++) bindInv[i] = new org.joml.Matrix4f(bind[i]).invert();
        int headId = sk.searchJointByName("Head").getId();
        int chestId = sk.searchJointByName("Chest").getId();
        int legRId = sk.searchJointByName("Leg_R").getId();
        int legLId = sk.searchJointByName("Leg_L").getId();
        var camUp = new org.joml.Vector3f(0.0F, (float) Math.cos(Math.toRadians(35.0)), (float) -Math.sin(Math.toRadians(35.0)));

        for (String id : List.of(GrabThrowMotion.CHARGE_KEY, GrabThrowMotion.RELEASE_KEY)) {
            float dur = MotionLibrary.duration(id);
            for (float t = 0.0F; t <= dur + 0.001F; t += 0.05F) {
                var pose = MotionLibrary.pose(id, Math.min(t, dur), false);
                var m = sk.getPoseMatrices(pose);
                var ht = new org.joml.Matrix4f(m[headId]).mul(bindInv[headId]).transformPosition(new org.joml.Vector3f(0, 2.001F, 0));
                var hb = new org.joml.Matrix4f(m[headId]).mul(bindInv[headId]).transformPosition(new org.joml.Vector3f(0, 1.501F, 0));
                var hc = new org.joml.Matrix4f(m[headId]).mul(bindInv[headId]).transformPosition(new org.joml.Vector3f(0, 1.75F, 0));
                var chestUp = new org.joml.Matrix4f(m[chestId]).mul(bindInv[chestId]).transformDirection(new org.joml.Vector3f(0, 1.0F, 0));
                var fr = new org.joml.Matrix4f(m[legRId]).mul(bindInv[legRId]).transformPosition(new org.joml.Vector3f(0.125F, 0.001F, 0));
                var fl = new org.joml.Matrix4f(m[legLId]).mul(bindInv[legLId]).transformPosition(new org.joml.Vector3f(-0.125F, 0.001F, 0));
                assertTrue(ht.y >= 1.35F, id + " t=" + t + " headTop too low: " + ht.y);
                assertTrue(ht.y > hb.y + 0.25F, id + " t=" + t + " head inverted: ht=" + ht.y + " hb=" + hb.y);
                assertTrue(ht.y > Math.max(fr.y, fl.y) + 0.65F, id + " t=" + t + " foot near head: ht=" + ht.y + " fr=" + fr.y + " fl=" + fl.y);
                assertTrue(chestUp.y >= 0.65F, id + " t=" + t + " chest tilted too far: " + chestUp.y);
                assertTrue(hc.dot(camUp) > fr.dot(camUp) && hc.dot(camUp) > fl.dot(camUp),
                        id + " t=" + t + " inverted in chase cam projection");
            }
        }

        float prev = -1.0F;
        for (int tick = 0; tick <= ConsumeSystem.THROW_CHARGE_TICKS; tick += 3) {
            float sec = GrabThrowMotion.chargeSeconds(0L, tick, 0.0F);
            assertTrue(sec >= prev && sec <= GrabThrowMotion.CHARGE_MAX_SECONDS + 0.01F,
                    "tick=" + tick + " sec=" + sec);
            prev = sec;
        }
        float heldLate = GrabThrowMotion.chargeSeconds(0L, 120L, 0.0F);
        assertTrue(heldLate >= GrabThrowMotion.CHARGE_MAX_SECONDS - 0.08F && heldLate <= GrabThrowMotion.CHARGE_MAX_SECONDS + 0.01F);

        var coiledPalm = GrabThrowMotion.palmWorld(net.minecraft.world.phys.Vec3.ZERO, 0.0F, GrabThrowMotion.CHARGE_KEY, 1.15F);
        var releasePalm = GrabThrowMotion.palmWorld(net.minecraft.world.phys.Vec3.ZERO, 0.0F, GrabThrowMotion.RELEASE_KEY, GrabThrowMotion.RELEASE_TICK / 20.0F);
        assertTrue(coiledPalm.y < 1.15, "Coiled charge palm should drop behind/near hip: " + coiledPalm);
        assertTrue(releasePalm.y > 1.30, "Release palm should whip overhead at tick 5: " + releasePalm);
    }

    @Test
    void bioBombGroundedHeightAndHoldFuseRules() {
        assertEquals(6.92, HellerWeaponRules.groundedBioBombY(10.0, 0.9, 6.0, true), 1.0E-4);
        assertEquals(20.75, HellerWeaponRules.groundedBioBombY(20.0, 0.9, 6.0, true), 1.0E-4);
        assertEquals(10.75, HellerWeaponRules.groundedBioBombY(10.0, 0.9, 6.0, false), 1.0E-4);
        assertTrue(HellerWeaponRules.BIO_BOMB_HELD_MAX_TICKS > HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS);
    }
}
