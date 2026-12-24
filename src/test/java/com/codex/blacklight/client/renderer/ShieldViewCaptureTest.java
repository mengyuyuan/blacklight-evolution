package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.BlockShieldModel;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldViewCaptureTest {
    @Test void lazyMeasurementKeepsTheDrawMatricesAndResetsBetweenHands(){
        var capture=new BlacklightPlayerRenderer.ViewCapture();
        assertNull(capture.read());
        var shield=new BlockShieldModel();
        var frame=new Matrix4f().translation(.25F,-.1F,-2.5F);
        var hand=shield.itemFrame();
        var lens=new Matrix4f().perspective(1.2F,1.6F,.05F,500);
        var expected=shield.projectedItem(new Matrix4f(frame).mul(hand),lens);
        capture.shield(shield,frame,hand,lens,88.75);
        frame.identity();hand.identity();lens.identity();
        var first=capture.read();
        assertSame(first,capture.read());
        assertEquals(88.75,first.gameTime());
        assertEquals(expected.nearestDepth(),first.result().nearestDepth());
        assertEquals(expected.maximumProjectedX(),first.result().maximumProjectedX());
        assertEquals(expected.maximumProjectedY(),first.result().maximumProjectedY());
        capture.arm(expected,89);
        assertSame(expected,capture.read().result());
        assertEquals("native arm",capture.read().route());
        capture.shield(shield,frame,hand,lens,90);
        assertNotSame(first,capture.read());
        assertEquals("native shield item",capture.read().route());
    }
}
