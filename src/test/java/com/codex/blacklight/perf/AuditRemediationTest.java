package com.codex.blacklight.perf;

import com.codex.blacklight.movement.LocomotionDirection;
import com.codex.blacklight.movement.LocomotionPhase;
import com.codex.blacklight.movement.LocomotionVisualState;
import com.codex.blacklight.power.CombatScale;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AuditRemediationTest {

    @Test
    void combatScaleModifierRejectsNullAndNonFiniteAmounts() {
        assertFalse(CombatScale.modifier(null, null, 1.0, null));
        assertFalse(CombatScale.modifier(null, null, Double.NaN, null));
        assertFalse(CombatScale.modifier(null, null, Double.POSITIVE_INFINITY, null));
        assertFalse(CombatScale.modifier(null, null, Double.NEGATIVE_INFINITY, null));
    }

    @Test
    void locomotionVisualStateDoesNotAllocateOnMiss() throws Exception {
        LocomotionVisualState.clear();
        Field snapshotsField = LocomotionVisualState.class.getDeclaredField("SNAPSHOTS");
        snapshotsField.setAccessible(true);
        Map<?, ?> snapshots = (Map<?, ?>) snapshotsField.get(null);
        for (int i = 900_000; i < 900_100; i++) {
            var snap = LocomotionVisualState.get(i);
            assertEquals(LocomotionPhase.IDLE, snap.phase());
        }
        assertTrue(snapshots.isEmpty(), "Missing entities must not populate SNAPSHOTS");
        LocomotionVisualState.set(42, LocomotionDirection.FRONT, LocomotionPhase.RUN, true, 0.5);
        assertEquals(LocomotionPhase.RUN, LocomotionVisualState.get(42).phase());
        LocomotionVisualState.remove(42);
        assertEquals(LocomotionPhase.IDLE, LocomotionVisualState.get(42).phase());
        assertTrue(snapshots.isEmpty());
    }

    @Test
    void regressionGuardsPresentInSources() throws Exception {
        String attachments = Files.readString(Path.of("src/main/java/com/codex/blacklight/registry/ModAttachments.java"));
        assertTrue(attachments.contains("GrowthProgress.EMPTY).serialize(com.codex.blacklight.state.GrowthProgress.CODEC).copyOnDeath().sync(com.codex.blacklight.state.GrowthProgress.STREAM_CODEC)"));
        assertTrue(attachments.contains(".syncOwner(com.codex.blacklight.power.SkillSettings.STREAM_CODEC)"));

        String lithiumCtx = Files.readString(Path.of("src/main/java/com/codex/blacklight/mixin/OptionalLithiumCollisionContextMixin.java"));
        assertFalse(lithiumCtx.contains("val$entity"));
        assertFalse(lithiumCtx.contains("val$box"));

        String deployment = Files.readString(Path.of("src/main/java/com/codex/blacklight/military/aircraft/HelicopterDeployment.java"));
        assertTrue(deployment.contains("BlacklightAmbientSoldier"));
        assertTrue(deployment.contains("MilitaryHomeSystem.MODE_TAG"));
        assertFalse(deployment.contains("BlacklightCampaignField"));

        String home = Files.readString(Path.of("src/main/java/com/codex/blacklight/city/MilitaryHomeSystem.java"));
        assertTrue(home.contains("BlacklightAmbientSoldier"));

        String devastatorPost = Files.readString(Path.of("src/main/java/com/codex/blacklight/client/camera/ClientDevastatorPostEffect.java"));
        assertTrue(devastatorPost.contains("GL_DRAW_FRAMEBUFFER_BINDING"));
        assertTrue(devastatorPost.contains("new org.joml.Matrix4f(entityView)"));
        assertTrue(devastatorPost.contains("new org.joml.Matrix4f(entityProjection)"));

        String combatScale = Files.readString(Path.of("src/main/java/com/codex/blacklight/power/CombatScale.java"));
        assertTrue(combatScale.contains("Double.isFinite"));
        assertTrue(combatScale.contains("Float.isFinite"));
    }
}
