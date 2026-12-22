package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PumpTruckMotionTest {
    @Test void connectingRodsStayPinnedAndTheTwoRamsRemainOutOfPhase(){
        for(int frame=0;frame<47*8;frame++){
            double t=frame/8.0;
            double angle=PumpTruckModel.phase(t);
            double x=PumpTruckModel.sliderX(angle);
            double dx=PumpTruckModel.FLYWHEEL_X+Math.cos(angle)*PumpTruckModel.PIN_RADIUS-x;
            double dy=Math.sin(angle)*PumpTruckModel.PIN_RADIUS;
            assertEquals(PumpTruckModel.ROD_LENGTH,Math.hypot(dx,dy),1e-8);
            assertEquals(x,PumpTruckModel.sliderX(PumpTruckModel.phase(t+47)),1e-8);
            assertTrue(x>.165&&x<.4);
        }
        assertEquals(2*PumpTruckModel.PIN_RADIUS,PumpTruckModel.sliderX(0)-PumpTruckModel.sliderX(Math.PI),1e-7);
    }
}
