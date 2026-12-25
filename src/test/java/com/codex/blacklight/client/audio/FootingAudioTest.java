package com.codex.blacklight.client.audio;

import com.codex.blacklight.combat.ContactResponse;
import com.codex.blacklight.network.CombatImpactPayload;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FootingAudioTest {
    private static String pick(String key) {
        return AudioDynamics.groundVoice(false, false, ContactResponse.material(key));
    }

    @Test void onlyActualRockUsesTheShaleLayer() {
        assertEquals("consume.body_land_wood",pick("block.wood.hit"));
        assertEquals("consume.body_land_wood",pick("block.cherry_wood.hit"));
        assertEquals("consume.body_land_metal",pick("block.metal.hit"));
        assertEquals("consume.body_land_metal",pick("block.copper.hit"));
        assertEquals("feel.shale",pick("block.deepslate_tiles.hit"));
        assertEquals("feel.loam",pick("block.grass.hit"));
        assertEquals("feel.crystal",pick("block.glass.hit"));
        assertEquals("",pick("block.other.hit"));
        assertEquals("",pick("block.wool.hit"));
        assertEquals("feel.spray",AudioDynamics.groundVoice(true,true,ContactResponse.Surface.STONE));
    }

    @Test void onlyTheDirectedDiveHasAlreadyPlayedItsPreCraterSurface() {
        var floor = new CombatImpactPayload(1,2,3,4,true);
        assertFalse(floor.diveWave());
        assertTrue(floor.movementImpulse());
        assertFalse(CombatImpactPayload.weaponDecal(1,2,3,4).diveWave());
        assertTrue(CombatImpactPayload.dive(1,2,3,4,8).diveWave());
        assertTrue(CombatImpactPayload.dive(1,2,3,4,1_000_000).diveWave());
        assertFalse(new CombatImpactPayload(1,2,3,4,true,true,.9F,1,0).diveWave());
    }
}
