package com.codex.blacklight.client.model;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BendPointTest {
    @Test void wristBlendsFromFixedElbowToMovingTalons() {
        var wrist = new Matrix4f().translate(.12F, -.32F, .4F).rotateZ(.72F).rotateX(-.24F);
        var start = new Vector3f(.18F, .45F, -.1F);
        var tip = wrist.transformPosition(new Vector3f(start));
        for (float weight : new float[]{0F, .125F, .5F, .9F, 1F}) {
            var out = new Vector3f(start);
            ClawArmModel.bendPoint(out, wrist, weight);
            assertTrue(out.equals(new Vector3f(start).lerp(tip, weight), 1e-6F));
        }
    }
}
