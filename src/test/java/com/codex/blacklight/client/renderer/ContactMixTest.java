package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;

import static com.codex.blacklight.client.renderer.ContactMix.Priority.*;
import static org.junit.jupiter.api.Assertions.*;

class ContactMixTest {
    private final ContactMix mix = new ContactMix();

    @Test void suppressesOnlyLocalDuplicatesAcrossTheTickBoundary() {
        mix.begin(95000000);
        assertEquals(1, mix.gain("stone", 0,0,0,NEAR));
        assertEquals(0, mix.gain("stone", 0,0,1,NEAR));
        assertEquals(1, mix.gain("flesh", 0,0,1,NEAR));
        assertEquals(1, mix.gain("stone", 0,0,4,NEAR));
        mix.begin(95000001);
        assertEquals(0, mix.gain("stone", 0,0,0,NEAR));
        mix.begin(95000002);
        assertEquals(1, mix.gain("stone", 0,0,0,NEAR));
        mix.begin(1);
        assertEquals(1, mix.gain("stone", 0,0,0,NEAR));
        mix.clear();
        mix.begin(1);
        assertEquals(1, mix.gain("stone", 0,0,0,NEAR));
    }

    @Test void aCrowdCannotConsumeTheLocalOrBreakCueReserve() {
        mix.begin(10);
        int played = 0;
        for (int i = 0; i < 128; i++) {
            mix.begin(10);
            if (mix.gain("a", i*3,0,0,DISTANT) > 0) played++;
        }
        assertEquals(5, played);
        float local = mix.gain("a", 0,0,0,NEAR);
        assertTrue(local > 0 && local < 1);
        for (int i = 0; i < 128; i++) mix.gain(i, 0,0,0,NEAR);
        for (int i = 0; i < 4; i++) assertTrue(mix.gain(i, 0,0,0,ACCENT) > 0);
        assertEquals(0, mix.gain("overflow", 0,0,0,ACCENT));
    }

    @Test void mergesCoincidentWavesButKeepsNearbyHeavyImpacts() {
        mix.begin(10);
        assertTrue(mix.wave(0,0,0,DISTANT));
        assertFalse(mix.wave(0,.2,.5,DISTANT));
        assertTrue(mix.wave(0,2,0,DISTANT));
        assertFalse(mix.wave(0,4,0,DISTANT));
        assertTrue(mix.wave(0,0,0,ACCENT));
        assertFalse(mix.wave(.1,0,.1,ACCENT));
        mix.begin(11);
        assertTrue(mix.wave(0,0,0,ACCENT));
    }

    @Test void particlesRespectSettingDistanceAndReservations() {
        assertEquals(0, ContactMix.stride(1,0));
        assertEquals(0, ContactMix.stride(37*37,2));
        assertEquals(2, ContactMix.stride(1,1));
        assertEquals(4, ContactMix.stride(30*30,2));
        mix.begin(100);
        assertEquals(32, mix.take(1000,2,DISTANT));
        assertEquals(88, mix.take(1000,2,NEAR));
        assertEquals(36, mix.take(1000,2,ACCENT));
        assertEquals(0, mix.take(1,2,ACCENT));
        mix.begin(101);
        assertEquals(0, mix.take(10,0,NEAR));
        assertFalse(mix.fragment(2,DISTANT));
        for (int i=0; i<6; i++) assertTrue(mix.fragment(1,NEAR));
        assertFalse(mix.fragment(1,NEAR));
        assertTrue(mix.fragment(1,ACCENT));
    }
}
