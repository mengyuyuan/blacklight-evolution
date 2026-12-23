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

    @Test void fencePostsAtEitherShoulderAreSampledInAllFourDirections() {
        var box=new net.minecraft.world.phys.AABB(-.30,2,-.30,.30,3.8,.30);
        for(int sign:new int[]{-1,1}) for(boolean alongX:new boolean[]{true,false}) {
            var dir=new net.minecraft.world.phys.Vec3(alongX?sign:0,0,alongX?0:sign);
            var foot=TerrainTraversal.lipSensor(box,dir,.30);
            assertEquals(3.68,foot.minY,1e-8);
            assertEquals(.04,foot.getYsize(),1e-8);
            for(double offset:new double[]{-.29,.29}){
                double x=alongX?sign*.35:offset, z=alongX?offset:sign*.35;
                assertTrue(foot.contains(x,3.70,z));
                assertFalse(foot.contains(x+dir.x*.18,3.70,z+dir.z*.18));
                assertFalse(foot.contains(alongX?x:.31,3.70,alongX?.31:z));
            }
        }
    }

    @Test void raisedPathsAreValidWithSupportAcrossTheLanding() {
        assertTrue(TerrainTraversal.validHurdle(1.5,1,1));
        assertFalse(TerrainTraversal.validHurdle(1.5,1,0));
        assertFalse(TerrainTraversal.validHurdle(1.5,1.25,1.25));
        assertFalse(TerrainTraversal.validHurdle(1.5,1.5,1.5));
        assertFalse(TerrainTraversal.validHurdle(1.5,-1,-1));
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
