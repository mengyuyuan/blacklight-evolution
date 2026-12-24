package com.codex.blacklight.animation;

import com.codex.blacklight.client.model.SovereignWingModel;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class WingRenderFrameTest {
    private static Object field(SovereignWingModel model, String name) throws ReflectiveOperationException {
        var field = SovereignWingModel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(model);
    }

    @Test void sharedRenderPassPreservesPositionsNormalsAndRefreshesForEveryActor() throws Exception {
        var model = new SovereignWingModel();
        int points = ((Object[]) field(model, "points")).length;
        int normals = ((Object[]) field(model, "directions")).length;
        assertTrue(points > 0 && normals > 0);
        float[] previous = null;
        var expected = new Vector3f();
        for (int side = 0; side < 2; side++) {
            for (int tick : new int[]{4, 13, 14, 32, 39, 49}) {
                int age = tick <= 32 ? tick : tick - 32;
                float deploy = WingMorphTimeline.progress(tick <= 32, age);
                float air = WingMorphTimeline.unfurl(tick <= 32, age);
                model.prepare(SovereignWingMotion.sample(23 + tick, 1, air, 0, 0, 0, 0, 0, 0),
                        new Vector3f(0, 0, 1), deploy, air, side);
                model.prepareRender(new PoseStack());
                float[] local = ((float[]) field(model, "viewPrepared")).clone();
                assertEquals(6 * Math.max(points, normals), local.length);
                assertFalse(Arrays.equals(previous, local), "Pose did not refresh at tick " + tick);
                previous = local;

                var stack = new PoseStack();
                stack.translate(7, -3, 12);
                stack.mulPose(new Quaternionf().rotationXYZ(.2F, -.7F, .4F));
                stack.scale(.8F, 1.3F, -1.1F);
                model.prepareRender(stack);
                var view = (float[]) field(model, "viewPrepared");
                // Positions and normal directions use independent, deduplicated indices.
                for (int i = 0; i < points * 6; i += 6) {
                    expected.set(local[i], local[i + 1], local[i + 2]);
                    stack.last().pose().transformPosition(expected);
                    assertVector(view, i, expected);
                }
                for (int i = 3; i < normals * 6; i += 6) {
                    expected.set(local[i], local[i + 1], local[i + 2]);
                    assertEquals(1F, expected.length(), .0001F);
                    stack.last().transformNormal(expected, expected);
                    assertVector(view, i, expected);
                }
                model.prepareRender(new PoseStack());
                assertArrayEquals(local, (float[]) field(model, "viewPrepared"), .00001F);
            }
        }
    }

    private static void assertVector(float[] actual, int i, Vector3f expected) {
        assertTrue(expected.isFinite());
        assertEquals(expected.x, actual[i], .00001F);
        assertEquals(expected.y, actual[i + 1], .00001F);
        assertEquals(expected.z, actual[i + 2], .00001F);
    }
}
