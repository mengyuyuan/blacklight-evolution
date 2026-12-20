package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.AuthoredInfectionParts.TriangleWriter;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TriangleWriterTest {
    @Test void nestedDrawKeepsOuterStateAndDiscardsOversizeStorage() {
        var outer = TriangleWriter.acquire();
        try (outer) {
            outer.ensureCapacity(12_000);
            try (var inner = TriangleWriter.acquire()) {
                assertNotSame(outer, inner);
                inner.ensureCapacity(50);
            }
            try (var other = TriangleWriter.acquire()) {
                assertNotSame(outer, other);
            }
        }
        try (var reused = TriangleWriter.acquire()) {
            assertSame(outer, reused);
            reused.ensureCapacity(TriangleWriter.MAX_RETAINED + 3);
        }
        try (var small = TriangleWriter.acquire()) {
            assertNotSame(outer, small);
        }
    }
}
