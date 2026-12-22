package com.codex.blacklight.client.renderer;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkyViewFrameTest {
    @Test void latePassUsesTheSameSolarDirectionAndLensAfterBothStacksHaveChanged() {
        var frame = new SkyViewFrame();
        var world = new Matrix4f().rotationXYZ(-0.33F, 1.57F, 0.015F).setTranslation(7, -8, 9);
        var lens = new Matrix4f().setPerspective(1.24F, 16F / 9F, 0.05F, 600F);
        var sun = new Vector4f(0.946F, 0.324F, 0, 0);
        var expected = new Vector4f(sun).mul(world).mul(lens);
        frame.capture(world, lens);
        assertEquals(7F, world.m30());
        world.identity();
        lens.identity();
        assertTrue(frame.take());
        assertEquals(expected, new Vector4f(sun).mul(frame.view).mul(frame.projection));
        assertEquals(new Vector4f(0,0,0,1), new Vector4f(0,0,0,1).mul(frame.view));
        assertFalse(frame.take());
    }

    @Test void noViewLeaksIntoANewFrameAndTheEntityPassCanReplaceTheEarlySnapshot() {
        var frame = new SkyViewFrame();
        assertFalse(frame.take());
        frame.capture(new Matrix4f(),new Matrix4f());
        frame.reset();
        assertFalse(frame.take());
        frame.capture(new Matrix4f(),new Matrix4f());
        var late = new Matrix4f().rotationY(1.3F);
        frame.capture(late,new Matrix4f().scaling(2F));
        assertTrue(frame.take());
        assertEquals(late,frame.view);
        assertEquals(2F,frame.projection.m00());
    }
}
