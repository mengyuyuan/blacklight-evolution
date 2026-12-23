package com.codex.blacklight.combat;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BossHitWindowTest {
    private final UUID boss = new UUID(1, 2);

    @Test void rejectedContactAndLaterTracksNeverRetryWithinOneCast() {
        var hits = new BossHitWindow();
        assertTrue(hits.claim(boss));
        for (int i = 1; i < 12; i++) assertFalse(hits.claim(boss));
        assertTrue(hits.claim(new UUID(1, 3)));
        assertTrue(new BossHitWindow().claim(boss));
    }

    @Test void separateSwingsAndAuthoredSweeperPulsesCanHitAgain() {
        var hits = new BossHitWindow();
        assertTrue(hits.claim(boss, 0));
        assertFalse(hits.claim(boss, 0));
        assertTrue(hits.claim(boss, 1));
        assertFalse(hits.claim(boss, 0));
        assertFalse(hits.claim(boss));
        hits.nextSwing();
        assertTrue(hits.claim(boss));
    }

    @Test void thirdPartyBossesAreOptionalAndUseTheirRegisteredNames() throws Exception {
        try (var data = getClass().getResourceAsStream("/data/blacklight/tags/entity_types/player_skill_bosses.json")) {
            assertNotNull(data);
            var entries = JsonParser.parseReader(new InputStreamReader(data, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values");
            var ids = new HashSet<String>();
            for (var entry : entries) {
                assertFalse(entry.getAsJsonObject().get("required").getAsBoolean());
                ids.add(entry.getAsJsonObject().get("id").getAsString());
            }
            assertEquals(Set.of("goety:apostle", "botania:doppleganger"), ids);
        }
    }
}
