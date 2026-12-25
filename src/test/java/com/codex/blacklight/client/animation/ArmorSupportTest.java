package com.codex.blacklight.client.animation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArmorSupportTest {
    @Test void visualDipTracksThePlateThenFadesOut(){
        assertEquals(0,StrikeResponse.supportGap(0,.5F,0));
        assertEquals(.5F,StrikeResponse.supportGap(2,.5F,0));
        assertEquals(.25F,StrikeResponse.supportGap(12,.5F,0),.001F);
        assertEquals(0,StrikeResponse.supportGap(16,.5F,0));
        assertEquals(0,StrikeResponse.supportGap(2,-.5F,0));
        assertEquals(0,StrikeResponse.supportGap(2,.5F,2.25F));
        assertEquals(0,StrikeResponse.supportGap(2,1.26F,.5F));
        assertEquals(0,StrikeResponse.supportGap(2,Float.NaN,.5F));
        assertTrue(StrikeResponse.supportGap(2,.95F,.5F)<=.74F);
    }
}
