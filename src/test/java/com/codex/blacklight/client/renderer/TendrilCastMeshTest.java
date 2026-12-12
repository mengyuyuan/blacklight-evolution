package com.codex.blacklight.client.renderer;

import java.util.Arrays;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TendrilCastMeshTest {
    private static final Vec3 X=new Vec3(1,0,0), Y=new Vec3(0,1,0), Z=new Vec3(0,0,1);

    @Test void releaseFollowsTheFrozenAttackClockWithoutOvershootingOrFrameHistory(){
        assertEquals(0,TendrilCastMesh.reach(5,6,11),1.e-9);
        assertTrue(TendrilCastMesh.reach(6,6,11)>.90);
        assertEquals(1,TendrilCastMesh.reach(7,6,11),1.e-9);
        double frozen=TendrilCastMesh.reach(13.75,6,11);
        assertTrue(frozen>0 && frozen<1);
        for(int i=0;i<250;i++)assertEquals(frozen,TendrilCastMesh.reach(13.75,6,11));
        assertEquals(0,TendrilCastMesh.reach(15.4,6,11),1.e-9);
    }

    @Test void anOlderWebCannotHijackANewCastEvenForALateObserver(){
        long start=1L<<38;
        assertTrue(TendrilCastMesh.current(start+7,start,1,9.2,6,11));
        assertFalse(TendrilCastMesh.current(start-1,start,0,9.2,6,11));
        assertFalse(TendrilCastMesh.current(start+12,start,0,8.1,6,11));
        assertFalse(TendrilCastMesh.current(start+7,start,3,15.4,6,11));
        assertFalse(TendrilCastMesh.current(Long.MIN_VALUE,start,18,8.7,6,11));
        assertFalse(TendrilCastMesh.current(Long.MIN_VALUE,start,0,8.7,6,11));
    }

    @Test void heldContactStaysOnTheSameWebAcrossAnAnimationClockShift(){
        var link=new TendrilCastMesh.Binding(8,106,3,100);
        assertTrue(link.sameCast(8,106,3,107));
        assertFalse(link.sameCast(8,106,3,120));
        assertFalse(link.sameCast(8,119,3,100));
        assertFalse(link.sameCast(9,106,3,100));
        assertFalse(link.sameCast(8,106,4,100));
    }

    @Test void socketAndContactStayPinnedInAllFourShapes(){
        Vec3 end=Z.scale(7);
        for(var style:TendrilCastMesh.Style.values()){
            Vec3[] arm=TendrilCastMesh.spine(style,Y,end,X,Y,1,.6,1,14);
            assertEquals(Vec3.ZERO,arm[0]);
            assertEquals(end,arm[14]);
            assertTrue(Arrays.stream(arm).allMatch(p->Double.isFinite(p.lengthSqr())));
            assertTrue(Arrays.stream(arm).anyMatch(p->Math.hypot(p.x,p.y)>.23));
            assertArrayEquals(arm,TendrilCastMesh.spine(style,Y,end,X,Y,1,.6,1,14));
        }
    }

    @Test void pairedCrossTearTradesSidesAndTheAirCastArchesAboveIt(){
        Vec3 end=Z.scale(8);
        Vec3[] a=TendrilCastMesh.spine(TendrilCastMesh.Style.CROSS,Z,end,X,Y,1,0,1,12);
        Vec3[] b=TendrilCastMesh.spine(TendrilCastMesh.Style.CROSS,Z,end,X,Y,-1,0,1,12);
        assertTrue(a[1].x>0 && a[7].x<0);
        assertTrue(b[1].x<0 && b[7].x>0);
        Vec3[] dive=TendrilCastMesh.spine(TendrilCastMesh.Style.AIR,Z,end,X,Y,1,0,1,12);
        assertTrue(dive[6].y>a[6].y+.2);
    }

    @Test void tangentFrameSurvivesStraightDownAndSidewaysCasts(){
        for(Vec3 axis:new Vec3[]{Y.scale(-1),X,X.scale(-1),Z}){
            var side=TendrilCastMesh.side(axis,X);
            assertEquals(1,side.length(),1.e-8);
            assertEquals(0,side.dot(axis),1.e-8);
        }
    }

    @Test void branchesCloseOnlyOnConfirmedContactAndRespectObstruction(){
        Vec3 tip=Z.scale(2);
        Vec3[] free=TendrilCastMesh.fork(Vec3.ZERO,tip,Z,X,.7,false);
        Vec3[] curled=TendrilCastMesh.fork(Vec3.ZERO,tip,Z,X,.7,true);
        assertEquals(Vec3.ZERO,free[0]);
        assertTrue(curled[5].x<free[5].x*.5);
        assertTrue(Arrays.stream(curled).allMatch(p->p.z<=tip.z));
        assertTrue(TendrilCastMesh.clear(free,(a,b)->b));
        assertFalse(TendrilCastMesh.clear(free,(a,b)->b.x>.49?a:b));
    }
}
