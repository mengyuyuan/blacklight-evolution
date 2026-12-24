package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.military.vehicle.VehicleControlAuthority;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CabinInputTest {
    @Test void onlyThePilotMaySendLiftIntentAndOpposingKeysHover(){
        for(boolean up:new boolean[]{true,false})
            for(boolean down:new boolean[]{true,false}){
                assertEquals(0,HelicopterControls.lift(false,up,down));
                int expected=up==down?0:up?VehicleControlAuthority.ASCEND:VehicleControlAuthority.DESCEND;
                assertEquals(expected,HelicopterControls.lift(true,up,down));
            }
    }
}
