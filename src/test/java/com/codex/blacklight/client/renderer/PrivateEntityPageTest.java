package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PrivateEntityPageTest {
    @Test void onlyUnsortedEntityQuadsUseTheNativePage() {
        assertEquals(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN, CrowdStream.accepts(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY));
        assertFalse(CrowdStream.accepts(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.NEW_ENTITY));
        assertFalse(CrowdStream.accepts(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK));
    }

    @Test void appendsSurviveRelocationAndReserveExactlyTheUsedBytes() {
        int[] words = new int[1024 * 9];
        try (var bytes = new ByteBufferBuilder(32)) {
            int total = 0;
            for (int vertices : new int[]{4, 1024, 508, 1024, 8}) {
                for (int i=0; i<vertices*9; i++) words[i] = (total+i)*1234567;
                CrowdStream.append(bytes,words,vertices*9);
                total += vertices*9;
            }
            try (var result = bytes.build()) {
                assertNotNull(result);
                var data = result.byteBuffer().order(ByteOrder.nativeOrder()).asIntBuffer();
                assertEquals(total, data.remaining());
                for (int i=0; i<total; i++) assertEquals(i*1234567,data.get());
            }
            for (int n : new int[]{0, -9, 1, 8, 10, words.length+9})
                assertThrows(IllegalArgumentException.class, () -> CrowdStream.append(bytes,words,n));
            assertNull(bytes.build());
        }
    }
}
