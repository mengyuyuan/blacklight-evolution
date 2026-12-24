package com.codex.blacklight.combat;

import com.codex.blacklight.movement.WingFlightState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BulletdiveInputTest {
    final WeaponButtons idle = new WeaponButtons(false,false,false,false);
    final WeaponButtons use = new WeaponButtons(false,true,false,false);

    @Test void wingFlightWinsEvenWithStaleGlideGrace() {
        for(int phase : new int[]{WingFlightState.TAKEOFF, WingFlightState.HOVER, WingFlightState.CRUISE, WingFlightState.BOOST}) {
            var wing = new WingFlightState(phase,0);
            assertTrue(wing.flying());
            assertFalse(use.startsBulletdive(idle,false,false,wing.flying()));
            assertFalse(use.startsBulletdive(idle,false,true,wing.flying()));
        }
    }
    @Test void glideRequiresFreshPressAndNoChord() {
        assertFalse(use.startsBulletdive(use,false,true,false));
        assertFalse(use.startsBulletdive(idle,false,false,false));
        assertFalse(use.startsBulletdive(idle,true,true,false));
        assertTrue(use.startsBulletdive(idle,false,true,false));
        assertTrue(new WeaponButtons(false,true,false,true).startsBulletdive(idle,false,true,false));
        assertFalse(new WeaponButtons(true,true,false,false).startsBulletdive(idle,false,true,false));
        assertFalse(new WeaponButtons(false,true,true,false).startsBulletdive(idle,false,true,false));
    }
}
