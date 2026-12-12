package com.codex.blacklight.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumeAimTest {
    @Test void offsetsTrackTheTorsoWithoutPointingAtTheFloorOrPastTheToss() {
        double height = 1.8;
        double low = SourceActionCamera.aimHeight(-.6, height);
        double center = SourceActionCamera.aimHeight(0, height);
        double high = SourceActionCamera.aimHeight(.4, height);
        double toss = SourceActionCamera.aimHeight(3, height);
        assertTrue(low > .6 && low < center);
        assertEquals(height * .64, center, 1e-8);
        assertTrue(high > center && high < height);
        assertTrue(toss > height && toss < height * 1.3);
    }

    @Test void nonConsumeOffsetsAreUnchangedAndScaledRigsStayProportional() {
        for (double y : new double[]{-2,-.6,0,.4,1,3}) {
            assertEquals(y, SourceActionCamera.aimHeight(y, 0));
            double h = SourceActionCamera.aimHeight(y, 1.8);
            assertEquals(h/2, SourceActionCamera.aimHeight(y/2, .9), 1e-7);
        }
    }
}
