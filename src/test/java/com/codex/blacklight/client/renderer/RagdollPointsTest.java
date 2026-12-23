package com.codex.blacklight.client.renderer;

import java.util.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RagdollPointsTest {
    @Test void projectedCoordinatesAreIdenticalAcrossExpansionAndRepeatedSettling() {
        var random = new Random(160);
        var center = new Vec3(.4, .28, -.4);
        var reference = new ArrayList<Vec3>();
        try (var skin = RagdollPoints.acquire()) {
            for (int i = 0; i < 2048; ++i) {
                var rotation = new Quaternionf().rotationZYX(random.nextFloat(), random.nextFloat(), random.nextFloat());
                var p = new Vec3(random.nextDouble(), random.nextDouble(), random.nextDouble());
                float scale = .015F + .75F * random.nextFloat();
                var at = new Vec3(24_000_000.25, 70.8, .25);
                var expected = at.add(new Vec3(rotation.transform(p.subtract(center).scale(scale).toVector3f())));
                reference.add(expected);
                skin.append(p, center, scale, rotation, at);
                assertEquals(expected.x, skin.xyz[3*i]);
                assertEquals(expected.y, skin.xyz[3*i+1]);
                assertEquals(expected.z, skin.xyz[3*i+2]);
            }
            var original = skin.xyz.clone();
            var blocks = List.of(new AABB(24_000_000, 69, 0, 24_000_001, 70.5, 1));
            var offset = RagdollTerrainSupport.settle(reference, blocks);
            assertEquals(offset, RagdollTerrainSupport.settle(skin, blocks));
            assertEquals(offset, RagdollTerrainSupport.settle(skin, blocks));
            assertArrayEquals(original, skin.xyz);
        }
        try (var fresh = RagdollPoints.acquire(); var nested = RagdollPoints.acquire()) {
            assertNotSame(fresh, nested);
            assertEquals(0, fresh.end);
            assertEquals(Double.POSITIVE_INFINITY, fresh.minX);
            assertEquals(Double.NEGATIVE_INFINITY, fresh.maxZ);
        }
    }

    @Test void largeSupportQueriesReuseEnoughSpaceWithoutSharingActiveBuffers(){
        double[] previous;
        try(var a=RagdollPoints.acquire(12000);var b=RagdollPoints.acquire(1600)){
            assertTrue(a.xyz.length>=36000);
            assertTrue(b.xyz.length>=4800);
            assertNotSame(a.xyz,b.xyz);
            previous=a.xyz;
        }
        try(var c=RagdollPoints.acquire(12500)){
            assertSame(previous,c.xyz);
            assertEquals(0,c.end);
            assertEquals(Double.POSITIVE_INFINITY,c.minX);
        }
    }
}
