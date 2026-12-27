package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.SovereignWingMotion;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class WingSurfacesTest {
    @Test void offThreadBakeIsReusedAndOptionalAppearanceNeverBlocksDrawing() {
        var cache = new WingSurfaces();
        var rig = CompletableFuture.supplyAsync(() -> cache.prepare(null, null)).join();
        cache.apply(rig, null, null);
        assertInstanceOf(SovereignWingModel.class, rig);
        assertSame(rig, cache.prepare(null, null));
        assertSame(rig, cache.get(false));

        var queue = new ArrayDeque<Runnable>();
        var materials = new ArrayDeque<CompletableFuture<Void>>();
        var ids = new java.util.HashSet<net.minecraft.resources.ResourceLocation>();
        cache.requestPrecision(queue::add, Runnable::run, id -> {
            assertNotNull(id);
            assertTrue(ids.add(id));
            var loading = new CompletableFuture<Void>();
            materials.add(loading);
            return loading;
        });
        cache.requestPrecision(queue::add, Runnable::run, id -> fail("duplicate request"));
        assertEquals(1, queue.size());
        assertSame(rig, cache.get(true));
        CompletableFuture.runAsync(queue.remove()).join();
        for (int i = 0; i < 5; i++) {
            assertSame(rig, cache.get(true));
            assertEquals(1, materials.size());
            materials.remove().complete(null);
        }
        assertEquals(5, ids.size());
        assertTrue(materials.isEmpty());
        var detailed = cache.get(true);
        assertInstanceOf(PrecisionWingModel.class, detailed);
        assertSame(detailed, cache.get(true));
        assertSame(rig, cache.get(false));

        // Drawing a second player (including shadows) must not leave their pose behind.
        for (var surface : new WingSurface[]{rig, detailed}) {
            var axis = new Vector3f(0, 0, 1);
            var up = SovereignWingMotion.sample(.2, 1, 1, .8F, 1, .5F, .3F, .3F, 0);
            var fold = SovereignWingMotion.sample(.7, .5F, 0, 0, 0, 0, 0, 0, 0);
            surface.prepare(up, axis, 1, 1, 0);
            var first = new Vector3f(surface.tip("left", 1));
            surface.prepare(fold, axis, .5F, 0, 1);
            assertTrue(first.distance(surface.tip("left", 1)) > .01F);
            surface.prepare(up, axis, 1, 1, 0);
            assertTrue(first.distance(surface.tip("left", 1)) < .0001F);
        }
    }
}
