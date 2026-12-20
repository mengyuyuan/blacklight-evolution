package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PursuitNavigationTest {
    @Test void flatShortcutNeverExpandsRangeOrAccuracy(){
        var start=new net.minecraft.core.BlockPos(4,70,-1);
        assertTrue(FlatGroundPathFinder.eligible(start,start.east(9),10,0,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(9),9,0,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(9).south(9),12,0,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(9),24,2,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(9),24,0,10));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(9).above(),24,0,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.east(21),42,0,50));
        assertFalse(FlatGroundPathFinder.eligible(start,start,12,0,40));
        assertFalse(FlatGroundPathFinder.eligible(start,start.north(3),Float.NaN,0,40));
    }

    @Test void anyBlockedShoulderOrIntermediateObstacleRejectsTheWholeShortcut(){
        var start=new net.minecraft.core.BlockPos(-9,70,3);
        var end=start.west(6).south(6);
        for(var blocked:java.util.List.of(start,start.south(),start.west(),start.west(3).south(3),
                start.west(3).south(4),start.west(4).south(3),end)){
            assertNull(FlatGroundPathFinder.trace(start,end,0,p->!blocked.equals(p)),blocked.toString());
        }
        var open=FlatGroundPathFinder.trace(start,end,0,p->true);
        assertTrue(open.canReach());
        assertEquals(7,open.getNodeCount());
        assertEquals(end,open.getEndNode().asBlockPos());
    }

    @Test void everyOctantUsesAdjacentCellsAndIndependentCursors(){
        var origin=new net.minecraft.core.BlockPos(15,66,-16);
        for(int x=-9;x<=9;x++)for(int z=-9;z<=9;z++){
            var target=origin.offset(x,0,z);
            int steps=Math.max(Math.abs(x),Math.abs(z));
            if(steps<2)continue;
            var path=FlatGroundPathFinder.trace(origin,target,0,p->true);
            var second=FlatGroundPathFinder.trace(origin,target,0,p->true);
            assertEquals(origin,path.getNextNodePos());
            assertEquals(steps+1,path.getNodeCount());
            assertEquals(target,path.getEndNode().asBlockPos());
            for(int k=1;k<=steps;k++){
                var a=path.getNodePos(k-1);var b=path.getNodePos(k);
                assertEquals(1,Math.max(Math.abs(a.getX()-b.getX()),Math.abs(a.getZ()-b.getZ())));
                assertEquals(origin.getY(),b.getY());
                assertEquals(net.minecraft.world.level.pathfinder.BlockPathTypes.WALKABLE,path.getNode(k).type);
            }
            path.advance();
            assertEquals(0,second.getNextNodeIndex());
            assertNotSame(path.getNode(0),second.getNode(0));
        }
    }

    @Test void adjacentArrivalStillTargetsTheRequestedBlock(){
        var start=new net.minecraft.core.BlockPos(1,62,7);
        var end=start.east(6);
        var path=FlatGroundPathFinder.trace(start,end,1,p->true);
        assertEquals(end,path.getTarget());
        assertEquals(end.west(),path.getEndNode().asBlockPos());
        assertEquals(6,path.getNodeCount());
    }

    @Test void aSmallCorrectionCannotExtendAnOldRouteForever(){
        assertTrue(PursuitNavigation.useful(0,8,100,0,0,0));
        assertTrue(PursuitNavigation.useful(19,4,37,1,0,-1));
        assertFalse(PursuitNavigation.useful(20,8,100,0,0,0));
        assertFalse(PursuitNavigation.useful(-1,8,100,0,0,0));
    }

    @Test void copiedSuffixHasPrivateProgressAndNodes(){
        var a=new net.minecraft.core.BlockPos(5,30,1);
        var b=a.east();var c=b.east();
        var points=java.util.List.of(a,b,c);
        var one=PursuitRoutes.copy(points,0,c);
        var two=PursuitRoutes.copy(points,1,c);
        one.advance();one.advance();
        assertEquals(0,two.getNextNodeIndex());
        assertEquals(b,two.getNextNodePos());
        assertEquals(c,two.getTarget());
        assertNotSame(one.getNode(1),two.getNode(0));
        assertTrue(two.canReach());
    }
    @Test void sharedHintsAreShortLived(){
        assertFalse(PursuitRoutes.fresh(-1));
        assertTrue(PursuitRoutes.fresh(0));
        assertTrue(PursuitRoutes.fresh(6));
        assertFalse(PursuitRoutes.fresh(7));
    }
    @Test void closeContactOrShortRouteReplans(){
        assertFalse(PursuitNavigation.useful(5,3,144,0,0,0));
        assertFalse(PursuitNavigation.useful(5,8,36,0,0,0));
        assertFalse(PursuitNavigation.useful(5,8,Double.NaN,0,0,0));
    }

    @Test void differentElevationOrDestinationBreaksReuse(){
        for(int sign:new int[]{-1,1}){
            assertFalse(PursuitNavigation.useful(5,8,100,0,sign,0));
            assertFalse(PursuitNavigation.useful(5,8,100,2*sign,0,0));
            assertFalse(PursuitNavigation.useful(5,8,100,0,0,2*sign));
        }
    }
}
