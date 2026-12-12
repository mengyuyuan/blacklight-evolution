package com.codex.blacklight.client.audio;
import com.codex.blacklight.power.PowerForm;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AudioDynamicsTest {
    @Test void walkIsQuietAndDiveIsBounded(){
        assertEquals(0,AudioDynamics.wind(.3,.5));
        assertEquals(1,AudioDynamics.wind(.2,12));
        assertEquals(0,AudioDynamics.wind(Double.NaN,2));
        assertTrue(AudioDynamics.wind(1,.2)<AudioDynamics.wind(1.3,.2));
        float x=1;
        for(int i=0;i<25;i++)x=AudioDynamics.follow(x,0);
        assertTrue(x>0&&x<.012);
    }
    @Test void openAirIsDryAndReflectionsNeverDominate(){
        assertEquals(0,AudioDynamics.reflected(0,3));
        assertTrue(AudioDynamics.reflected(4,2)<.4);
        assertTrue(AudioDynamics.reflected(2,1)>AudioDynamics.reflected(2,7));
        assertTrue(AudioDynamics.pitch(PowerForm.CLAWS)>AudioDynamics.pitch(PowerForm.HAMMERFISTS));
    }
}
