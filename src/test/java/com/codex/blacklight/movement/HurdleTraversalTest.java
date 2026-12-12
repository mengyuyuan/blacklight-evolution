package com.codex.blacklight.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HurdleTraversalTest {
    private static final WallTraversal.Input RUN = new WallTraversal.Input(1,0,true,false,false);
    private static final WallTraversal.Surface OPEN = new WallTraversal.Surface(false,false,false,0,0,0);
    private static WallTraversal.Surface lip(double top) {
        return new WallTraversal.Surface(true,true,false,0,-1,-1,true,true,top,0,true);
    }

    @Test void validatedWallOrFenceCrossesThenReleasesGravityEvenWithoutCenterSupport() {
        for (double top:new double[]{1,1.5}) {
            var motor=new WallTraversal();
            double y=0,distance=0;
            for (int tick=0;tick<12;tick++) {
                var frame=motor.tick(RUN,tick==0?lip(top):OPEN,y,.65,.36,1);
                if (!frame.handled()) break;
                assertEquals(WallTraversal.Mode.PARKOUR,frame.mode());
                assertTrue(frame.y()<=.50 && frame.z()<=.82);
                y+=frame.y();
                if (y>=top) distance+=frame.z();
            }
            assertFalse(motor.attached());
            assertFalse(motor.finishedOnTop());
            assertTrue(y>top && y<top+.12);
            assertTrue(distance>=1.85 && distance<2.55);
        }
    }

    @Test void insufficientLandingSupportOrBlockedCeilingNeverForcesTraversal() {
        assertTrue(TerrainTraversal.validHurdle(1.5,.5,.5));
        assertTrue(TerrainTraversal.validHurdle(1,-.5,-.5));
        assertFalse(TerrainTraversal.validHurdle(1.5,-.62,-.62));
        assertFalse(TerrainTraversal.validHurdle(1.5,0,-.5));
        assertFalse(TerrainTraversal.validHurdle(.5,0,0));
        assertFalse(TerrainTraversal.validHurdle(2,0,0));
        var wall=new WallTraversal();
        wall.tick(RUN,lip(1.5),0,.5,.36,1);
        assertFalse(wall.tick(RUN,new WallTraversal.Surface(true,true,true,0,-1,-1),.5,.5,.36,1).handled());
        assertFalse(wall.attached());
    }

    @Test void releaseAndDetachImmediatelyStopTheAutomaticDrive() {
        for (var input:new WallTraversal.Input[]{
                new WallTraversal.Input(0,0,false,false,false),
                new WallTraversal.Input(1,0,true,false,true)}) {
            var wall=new WallTraversal();
            wall.tick(RUN,lip(1.5),0,.5,.36,1);
            var frame=wall.tick(input,OPEN,.5,.5,.36,1);
            assertFalse(wall.attached());
            assertTrue(frame.z()<=0);
        }
    }
}
