package com.codex.blacklight.combat;

import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.network.PhysicalFeedbackPayload.Effect;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatFeelPolishTest {
    @Test
    void feedbackPayloadPreservesOrdinalsAndClassifiesDirections() {
        assertEquals(0, Effect.JUMP_LAUNCH.ordinal());
        assertEquals(19, Effect.BOSS_STRIKE.ordinal());
        assertTrue(Effect.CLAW_RETURN.ordinal() > Effect.BOSS_STRIKE.ordinal());

        assertTrue(new PhysicalFeedbackPayload(Effect.HAMMER_SLAM, 1.0F).effect().combatImpact());
        assertFalse(new PhysicalFeedbackPayload(Effect.SPRINT_START, 1.0F).effect().combatImpact());
        assertFalse(new PhysicalFeedbackPayload(Effect.HEAVY_LANDING, 1.0F).effect().combatImpact());

        assertEquals(1, Effect.BLADE_CUT.lateralSign());
        assertEquals(-1, Effect.BLADE_RETURN.lateralSign());
        assertEquals(-1, Effect.CLAW_RETURN.lateralSign());
        assertEquals(1, Effect.WHIP_SNAP.lateralSign());
        assertEquals(-1, Effect.WHIP_RETURN_SNAP.lateralSign());
        assertEquals(0, Effect.HAMMER_SLAM.lateralSign());
        assertEquals(0, Effect.UPPERCUT_LAUNCH.lateralSign());
        assertEquals(26, Effect.WHIP_RETURN_SNAP.ordinal());
        assertTrue(Effect.CHARGE_SURGE.ordinal() > Effect.WHIP_RETURN_SNAP.ordinal());
        assertFalse(Effect.CHARGE_SURGE.combatImpact());
        assertTrue(Effect.SHIELD_PARRY.combatImpact());
        assertTrue(Effect.SHIELD_BRACE.combatImpact());
        assertTrue(Effect.SPINE_SHOT_LEFT.combatImpact());
        assertTrue(Effect.SPINE_SHOT_RIGHT.combatImpact());
        assertTrue(Effect.SPINE_VOLLEY.combatImpact());
        assertEquals(-1, Effect.SPINE_SHOT_LEFT.lateralSign());
        assertEquals(1, Effect.SPINE_SHOT_RIGHT.lateralSign());
        assertEquals(0, Effect.SPINE_VOLLEY.lateralSign());
        assertEquals(0, Effect.SHIELD_PARRY.lateralSign());
        assertEquals(0, Effect.SHIELD_BRACE.lateralSign());
        assertEquals(0, Effect.CHARGE_SURGE.lateralSign());

        assertEquals(1.75F, new PhysicalFeedbackPayload(Effect.HAMMER_SLAM, 2.5F).intensity(), 1e-6F);
        assertEquals(0.0F, new PhysicalFeedbackPayload(Effect.HAMMER_SLAM, Float.NaN).intensity(), 1e-6F);
    }

    @Test
    void weaponChargeTendrilsMatchWeaponHandedness() {
        assertTrue(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(PowerForm.BLADE, false));
        assertFalse(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(PowerForm.BLADE, true));
        assertTrue(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(PowerForm.WHIPFIST, false));
        assertFalse(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(PowerForm.WHIPFIST, true));
        for (var dual : new PowerForm[]{PowerForm.CLAWS, PowerForm.HAMMERFISTS, PowerForm.MUSCLE_MASS}) {
            assertTrue(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(dual, false), dual.name());
            assertTrue(com.codex.blacklight.client.animation.WeaponMorphTiming.arm(dual, true), dual.name());
        }
    }

    @Test
    void weaponImpactEmitsDistinctFeedbackPerWeaponAndMove() {
        assertEquals(Effect.CLAW_HIT,
                WeaponImpact.feedbackPayload(PowerForm.CLAWS, WeaponMove.CLAW_AUTO1, ImpactTier.LIGHT, false, false).effect());
        assertEquals(Effect.CLAW_RETURN,
                WeaponImpact.feedbackPayload(PowerForm.CLAWS, WeaponMove.CLAW_AUTO2, ImpactTier.MEDIUM, false, false).effect());
        assertEquals(Effect.CLAW_HEAVY,
                WeaponImpact.feedbackPayload(PowerForm.CLAWS, WeaponMove.CLAW_AUTO3, ImpactTier.FINISHER, false, false).effect());

        assertEquals(Effect.BLADE_CUT,
                WeaponImpact.feedbackPayload(PowerForm.BLADE, WeaponMove.BLADE_CUT, ImpactTier.LIGHT, false, false).effect());
        assertEquals(Effect.BLADE_RETURN,
                WeaponImpact.feedbackPayload(PowerForm.BLADE, WeaponMove.BLADE_RETURN, ImpactTier.MEDIUM, false, false).effect());
        assertEquals(Effect.BLADE_HEAVY,
                WeaponImpact.feedbackPayload(PowerForm.BLADE, WeaponMove.BLADE_CLEAVE, ImpactTier.HEAVY, false, true).effect());

        assertEquals(Effect.HAMMER_IMPACT,
                WeaponImpact.feedbackPayload(PowerForm.HAMMERFISTS, WeaponMove.HAMMER_JAB, ImpactTier.MEDIUM, false, false).effect());
        assertEquals(Effect.HAMMER_SLAM,
                WeaponImpact.feedbackPayload(PowerForm.HAMMERFISTS, WeaponMove.HAMMER_QUAKE, ImpactTier.FINISHER, true, true).effect());

        assertEquals(Effect.WHIP_SNAP,
                WeaponImpact.feedbackPayload(PowerForm.WHIPFIST, WeaponMove.WHIP_LASH, ImpactTier.LIGHT, false, false).effect());
        assertEquals(Effect.WHIP_RETURN_SNAP,
                WeaponImpact.feedbackPayload(PowerForm.WHIPFIST, WeaponMove.WHIP_RETURN, ImpactTier.MEDIUM, false, false).effect());

        assertEquals(Effect.MUSCLE_IMPACT,
                WeaponImpact.feedbackPayload(PowerForm.MUSCLE_MASS, WeaponMove.MUSCLE_JAB, ImpactTier.LIGHT, false, false).effect());
        assertEquals(Effect.UPPERCUT_LAUNCH,
                WeaponImpact.feedbackPayload(PowerForm.MUSCLE_MASS, WeaponMove.MUSCLE_UPPERCUT, ImpactTier.HEAVY, false, false).effect());
        assertEquals(Effect.CLAW_RETURN,
                WeaponImpact.feedbackPayload(PowerForm.NONE, WeaponMove.COMBO_BACKHAND, ImpactTier.MEDIUM, false, false).effect());
        assertEquals(Effect.HAMMER_SLAM,
                WeaponImpact.feedbackPayload(PowerForm.NONE, WeaponMove.COMBO_GROUND_POUND, ImpactTier.FINISHER, true, false).effect());
    }

    @Test
    void groundedComboLinksDropArtificialVanillaHurtCooldownWait() {
        for (var move : new WeaponMove[]{
                WeaponMove.CLAW_AUTO1, WeaponMove.CLAW_AUTO2,
                WeaponMove.BLADE_CUT, WeaponMove.BLADE_RETURN,
                WeaponMove.MUSCLE_JAB, WeaponMove.HAMMER_JAB
        }) {
            int link = move.comboLinkTick();
            var next = move.nextAttack();
            assertNotNull(next);
            assertTrue(link >= move.end && link <= move.duration, move.id + " link out of range: " + link);
            assertTrue(link + next.start > move.end, move.id + " overlaps next contact");
        }
        assertTrue(WeaponMove.CLAW_AUTO1.comboLinkTick() <= WeaponMove.CLAW_AUTO1.end + 3,
                "CLAW_AUTO1 should link promptly without waiting for 10-tick vanilla invulnerability");
        assertTrue(WeaponMove.CLAW_AUTO1.comboBufferTick() < WeaponMove.CLAW_AUTO1.start);
    }
}
