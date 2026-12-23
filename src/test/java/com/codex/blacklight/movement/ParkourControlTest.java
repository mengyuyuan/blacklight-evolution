package com.codex.blacklight.movement;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParkourControlTest {
    @Test void releaseOnlyRemovesMomentumAndNeverTouchesHeight() {
        var b=new SprintBrake();
        var drive=new Vec3(0,0,1.2);
        var old=new Vec3(.1,-.08,.9);
        for(int i=0;i<3;i++){
            var next=b.step(80+i,old,i==0?drive:Vec3.ZERO,true);
            assertEquals(old.y,next.y,0);
            assertTrue(next.horizontalDistance()<old.horizontalDistance());
            assertTrue(next.dot(old)>0);
            old=next;
        }
        assertTrue(old.horizontalDistance()<.056);
        assertSame(old,b.step(83,old,Vec3.ZERO,true));
        assertSame(old,b.step(86,old,drive,false));
        assertSame(old,b.step(87,old,Vec3.ZERO,true));
    }
    @Test void insideCornerSwitchesTangentAndDebounces() {
        var wall=new WallTraversal();
        var in=new WallTraversal.Input(1,1,true,false,false);
        var first=new WallTraversal.Surface(true,true,false,0,-1,-1);
        var second=new WallTraversal.Surface(true,true,false,1,0,0);
        var f=wall.tick(in,first,10,.74,.46,1);
        assertTrue(f.handled() && f.x()<0);
        assertTrue(wall.canTurn(in));
        var next=wall.tick(in,second,10.2,.7,.46,1);
        assertEquals(WallTraversal.Mode.RUN,next.mode());
        assertTrue(next.z()<0 && next.y()>0 && Math.abs(next.x())<.1);
        assertFalse(wall.canTurn(in));
        wall.reset();
        assertFalse(wall.canTurn(in));
    }
    @Test void retainedSpeedNeedsConsecutiveAlignedObstaclesAndHasCeiling() {
        assertEquals(.44, WallTraversal.linkedSpeed(.44,.81,.55), .001);
        assertEquals(.73, WallTraversal.linkedSpeed(.44,.73,1), .001);
        assertEquals(.82, WallTraversal.linkedSpeed(.8,.89,1), .001);
        assertEquals(.78, WallTraversal.linkedSpeed(.78,.69,1), .001);
        assertEquals(.44, WallTraversal.linkedSpeed(.44,.74,Double.NaN), .001);
        double speed = .79;
        for (int rail = 0; rail < 30; rail++) speed = WallTraversal.linkedSpeed(.3, speed, 1.00000001);
        assertEquals(.79, speed, .000001);
    }
}
