package com.codex.blacklight.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MultiplayerPayloadCodecTest {
    @Test
    void weaponAnimationPayloadPreservesEntityIdAndLegacyDefaults() {
        var packet = new WeaponAnimationPayload(42, 7, true, 0.35F);
        var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            WeaponAnimationPayload.STREAM_CODEC.encode(bytes, packet);
            assertEquals(packet, WeaponAnimationPayload.STREAM_CODEC.decode(bytes));
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
        assertEquals(-1, new WeaponAnimationPayload(3).entityId());
        assertEquals(-1, new WeaponAnimationPayload(3, true, 0.5F).entityId());
    }

    @Test
    void clawAnimationPayloadPreservesEntityIdAndLegacyDefault() {
        var packet = new ClawAnimationPayload(99, ClawAnimationPayload.Animation.DASHING_SLICE);
        var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            ClawAnimationPayload.STREAM_CODEC.encode(bytes, packet);
            assertEquals(packet, ClawAnimationPayload.STREAM_CODEC.decode(bytes));
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
        assertEquals(-1, new ClawAnimationPayload(ClawAnimationPayload.Animation.AUTO_1).entityId());
    }

    @Test
    void pvpStrugglePayloadRoundTripsCleanly() {
        var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            PvpStrugglePayload.STREAM_CODEC.encode(bytes, PvpStrugglePayload.INSTANCE);
            assertEquals(PvpStrugglePayload.INSTANCE, PvpStrugglePayload.STREAM_CODEC.decode(bytes));
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
    }
}
