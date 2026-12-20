package com.codex.blacklight.movement;

import org.junit.jupiter.api.Test;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.combat.WeaponVisual;
import static com.codex.blacklight.movement.WingFlightState.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WingLandingPhaseTest {
    @Test void onlyUnassistedAirSwingsKeepLift(){
        for(var move:WeaponMove.values()){
            boolean keep=switch(move){
                case AIR_AUTO1,AIR_AUTO2,AIR_AUTO3,AIR_AUTO4,WHIP_AIR,WHIP_AIR_CHARGED,TENDRIL_AIR_WEB -> true;
                default -> false;
            };
            assertEquals(keep,WingFlightSystem.holdsAltitude(new WeaponVisual(move.ordinal(),0,0)),move.name());
            assertEquals(false,WingFlightSystem.holdsAltitude(new WeaponVisual(move.ordinal(),0,0,false,0,12)));
            assertEquals(false,WingFlightSystem.holdsAltitude(new WeaponVisual(move.ordinal(),0,0,false,0,-1,.5F)));
        }
        assertEquals(false,WingFlightSystem.holdsAltitude(WeaponVisual.EMPTY));
    }

    @Test void changingFlightModesJustBeforeContactNeverRestartsGroundProtection(){
        for(int phase:new int[]{HOVER,CRUISE,BOOST}){
            var state=new WingFlightState(phase,100);
            assertEquals(LAND,WingFlightSystem.airbornePhase(state,100,true,false,false,false));
            assertEquals(LAND,WingFlightSystem.airbornePhase(state,101,true,true,true,true));
        }
    }

    @Test void takeoffRetainsItsPlantedWindupAndAirborneControls(){
        var takeoff=new WingFlightState(TAKEOFF,70);
        assertEquals(TAKEOFF,WingFlightSystem.airbornePhase(takeoff,70+WINDUP_TICKS,true,true,false,true));
        assertEquals(TAKEOFF,WingFlightSystem.airbornePhase(takeoff,70+TAKEOFF_TICKS-1,false,false,false,false));
        int end=70+TAKEOFF_TICKS;
        assertEquals(LAND,WingFlightSystem.airbornePhase(takeoff,end,true,true,false,true));
        assertEquals(BOOST,WingFlightSystem.airbornePhase(takeoff,end,false,true,false,true));
        assertEquals(CRUISE,WingFlightSystem.airbornePhase(takeoff,end,false,false,true,true));
        assertEquals(CRUISE,WingFlightSystem.airbornePhase(takeoff,end,false,true,false,false));
        assertEquals(HOVER,WingFlightSystem.airbornePhase(takeoff,end,false,false,false,true));
    }
}
