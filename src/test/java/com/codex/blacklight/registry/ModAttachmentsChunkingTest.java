package com.codex.blacklight.registry;

import com.codex.blacklight.network.AttachmentSyncPayload;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ModAttachmentsChunkingTest {

    @Test
    void syncAllChunkingSplitsLargePayloadsUnderLimit() {
        Map<String, byte[]> fields = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            fields.put("field_" + i, new byte[8_000]);
        }
        var chunks = ModAttachments.chunkFields(fields, 32_768);
        assertTrue(chunks.size() >= 3, "80KB of fields must split into multiple chunks");
        Map<String, byte[]> reassembled = new LinkedHashMap<>();
        for (var chunk : chunks) {
            int approxBytes = 0;
            for (var entry : chunk.entrySet()) {
                approxBytes += 8 + entry.getKey().length() * 3 + entry.getValue().length;
                assertNull(reassembled.put(entry.getKey(), entry.getValue()));
            }
            assertTrue(approxBytes <= 32_768, "Each chunk must remain within 32KB budget");
        }
        assertEquals(fields.keySet(), reassembled.keySet());
    }

    @Test
    void attachmentSyncDecoderRejectsUnknownKey() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(7);
            buf.writeUUID(UUID.randomUUID());
            buf.writeResourceLocation(new ResourceLocation("minecraft", "overworld"));
            buf.writeVarInt(1);
            buf.writeUtf("unknown_nonexistent_attachment");
            buf.writeByteArray(new byte[]{1, 2, 3});
            assertThrows(DecoderException.class, () -> AttachmentSyncPayload.STREAM_CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    @Test
    void growthIsBroadcastAndSkillSettingsAreOwnerOnly() {
        assertFalse(ModAttachments.GROWTH.get().ownerOnly());
        assertTrue(ModAttachments.SKILL_SETTINGS.get().ownerOnly());
    }
}
