package com.codex.blacklight.disguise;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerDisguiseIdentityTest {
    @Test
    void playerIdentityExposesUuidNameNameTagAndCompactsCleanly() {
        UUID uuid = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        CompoundTag app = new CompoundTag();
        app.putString("BlacklightPlayerUuid", uuid.toString());
        app.putString("BlacklightPlayerName", "Mercer");
        app.putBoolean("BlacklightReplaceName", true);
        app.putString("HandItems", "x".repeat(2000));

        DisguiseIdentity id = new DisguiseIdentity(DisguiseIdentity.PLAYER_TYPE, "human", app, MorphProfile.EMPTY);
        assertTrue(id.isPlayerDisguise());
        assertTrue(id.valid());
        assertEquals(uuid, id.disguisedPlayerUuid());
        assertEquals("Mercer", id.disguisedPlayerName());
        assertTrue(id.replacesNameTag());
        assertEquals("Mercer", id.displayName().getString());

        DisguiseIdentity compact = id.compact();
        assertTrue(compact.valid());
        assertEquals(uuid, compact.disguisedPlayerUuid());
        assertEquals("Mercer", compact.disguisedPlayerName());
        assertTrue(compact.replacesNameTag());
        assertFalse(compact.appearance().contains("HandItems"));
    }

    @Test
    void malformedOrNullPlayerCaptureFailsClosed() {
        assertSame(DisguiseIdentity.EMPTY, DisguiseIdentity.capturePlayer(null, true));

        CompoundTag bad = new CompoundTag();
        bad.putString("BlacklightPlayerUuid", "not-a-uuid");
        bad.putString("BlacklightPlayerName", "Bad");
        DisguiseIdentity invalid = new DisguiseIdentity(DisguiseIdentity.PLAYER_TYPE, "human", bad, MorphProfile.EMPTY);
        assertTrue(invalid.isPlayerDisguise());
        assertNull(invalid.disguisedPlayerUuid());
        assertFalse(invalid.valid());
    }
}
