package com.codex.blacklight.infection;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackApproachTest {
    private final UUID a=new UUID(1,1),b=new UUID(1,2),c=new UUID(1,3),d=new UUID(1,4);
    @Test void oneLeaderAndTwoDistinctSidesNoQueue(){
        var p=new PackApproach();
        assertEquals(0,p.join(a,1,1));
        assertEquals(-1,p.join(b,1,-1));
        assertEquals(1,p.join(c,1,-1));
        assertEquals(-1,p.join(b,2,1));
        assertEquals(0,p.join(d,3,1));
        p.leave(c);
        assertEquals(1,p.join(d,4,-1));
    }
    @Test void staleLeasesDoNotForceASoloFlank(){
        var p=new PackApproach();
        p.join(a,10,1);
        assertEquals(1,p.join(b,21,1));
        assertEquals(0,p.join(c,22,1));
        assertEquals(0,p.join(d,1,-1));
    }
    @Test void noRetreatOnLowHealthAloneOrUnaffordableRepeat(){
        assertTrue(PackApproach.hurt(32,100,30,true,100,100));
        assertFalse(PackApproach.hurt(32,100,31,true,100,100));
        assertFalse(PackApproach.hurt(32,100,4,false,100,100));
        assertFalse(PackApproach.hurt(33,100,4,true,100,100));
        assertFalse(PackApproach.hurt(10,100,4,true,99,100));
        assertFalse(PackApproach.hurt(0,100,4,true,100,100));
    }
    @Test void flankHasForwardProgressAndOppositeSides(){
        var a=new Vec3(0,1,0);var b=new Vec3(0,1,10);
        var left=PackApproach.point(a,b,-1,false);
        var right=PackApproach.point(a,b,1,false);
        assertTrue(left.x*right.x<0);
        assertEquals(left.z,right.z);
        assertTrue(left.z>0&&left.z<b.z);
        assertTrue(PackApproach.point(a,b,1,true).distanceTo(b)>10);
    }
    @Test void noDegenerateSteering(){
        var a=Vec3.ZERO;
        for(var b:new Vec3[]{a,a.add(0,3,5),a.add(1,0,0),a.add(0,0,19),a.add(Double.NaN,0,0)})
            assertNull(PackApproach.point(a,b,1,false));
        assertNull(PackApproach.point(a,a,1,true));
    }
}
