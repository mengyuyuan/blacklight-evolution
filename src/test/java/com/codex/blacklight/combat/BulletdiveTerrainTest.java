package com.codex.blacklight.combat;

import java.time.Duration;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BulletdiveTerrainTest {
    private record StoneCrater(int width,int depth,int removed) {}
    // Exercise the streamed ordering with real stone hardness, including the
    // remaining energy check. The theoretical radius alone misses narrow pits.
    private static StoneCrater stone(BulletdiveTerrain.Plan plan) {return crater(plan,1.5F);}
    private static StoneCrater crater(BulletdiveTerrain.Plan plan,float hardness) {
        var wave=new BulletdiveTerrain.WaveCursor(plan,0,0,plan.depth(),(x,z)->true);
        int width=0,depth=0,removed=0;
        double cost=BulletdiveTerrain.hardnessCost(hardness),remaining=plan.energy();
        while(!wave.exhausted()&&remaining>=cost) {
            var hit=wave.step();
            if(hit==null||!BulletdiveTerrain.canBreak(plan,hit.column().distanceSquared(),hit.layer(),hardness,6,false))continue;
            if(hit.layer()==0 && hit.column().z()==0)width++;
            if(hit.column().distanceSquared()==0)depth++;
            remaining-=cost;removed++;wave.advance(hit);
        }
        return new StoneCrater(width,depth,removed);
    }
    @Test void greaterDropsNeverTradeStoneDepthForWidthOrViceVersa(){
        for(float hardness:new float[]{.5F,1.5F,3F}){
            StoneCrater last=new StoneCrater(0,0,0);
            for(int h=7;h<=96;h++){
                var now=crater(BulletdiveTerrain.plan(h),hardness);
                assertTrue(now.width()>=last.width()&&now.depth()>=last.depth()&&now.removed()>=last.removed(),
                        "regression at height "+h+" hardness "+hardness+" "+last+" to "+now);
                last=now;
            }
            for(int h:new int[]{120,160,255,320,512,640,1024,2048}){
                var plan=BulletdiveTerrain.plan(h);
                var now=crater(plan,hardness);
                assertEquals(plan.depth(),now.depth(),"centre ran out of energy at "+h);
                assertEquals(2*plan.radius()-1,now.width(),"rim did not open at "+h);
                assertTrue(now.removed()>last.removed() && now.depth()>last.depth() && now.width()>last.width());
                last=now;
            }
        }
        assertEquals(20,stone(BulletdiveTerrain.plan(640)).depth());
        assertTrue(stone(BulletdiveTerrain.plan(330)).removed()>stone(BulletdiveTerrain.plan(320)).removed());
    }
    @Test void highStoneImpactsSpendEnergyAcrossBothAxesWithoutLosingTheirCentre() {
        for(int h:new int[]{80,160,320,640,1024}) {
            var narrow=BulletdiveTerrain.plan(h,1);
            var broad=BulletdiveTerrain.plan(h);
            assertEquals(narrow.radius(),broad.radius(),"combat reach must not change");
            assertEquals(narrow.depth(),broad.depth());
            assertEquals(BulletdiveTerrain.localStrength(narrow,9,2),BulletdiveTerrain.localStrength(broad,9,2));
            var old=stone(narrow);var current=stone(broad);
            assertTrue(current.width()>=old.width()*2.5,"narrow impact at "+h+" "+current);
            assertTrue(current.depth()>=old.depth(),"lost centre depth at "+h+" "+current);
            assertTrue(current.width()<2*broad.radius());
            assertTrue(current.removed()<=broad.budget());
        }
        assertEquals(new StoneCrater(9,12,456),stone(BulletdiveTerrain.plan(320,1)));
    }
    @Test void serverSpreadOnlyRampsUpAfterShortDropsAndRespectsPhysicalLimits() {
        assertEquals(BulletdiveTerrain.plan(12,1),BulletdiveTerrain.plan(12,4));
        assertEquals(0,BulletdiveTerrain.plan(6,4).budget());
        var low=BulletdiveTerrain.plan(32,1);var high=BulletdiveTerrain.plan(32,4);
        assertTrue(high.energy()>low.energy()&&high.energy()<low.energy()*16);
        assertEquals(8*(320-6),BulletdiveTerrain.plan(320,1).energy());
        assertEquals(64,com.codex.blacklight.config.GameplayBalanceConfig.BULLETDIVE_DEBRIS_LIMIT.getDefault());
        assertTrue(Double.isFinite(BulletdiveTerrain.plan(Double.MAX_VALUE,4).energy()));
    }
    @Test void spreadCannotCrossAGapOrPassThroughProtectedGround() {
        var plan=BulletdiveTerrain.plan(640,4);
        var wave=new BulletdiveTerrain.WaveCursor(plan,0,0,3,(x,z)->x==0&&z==0);
        int visited=0;
        while(!wave.exhausted()) {
            var cell=wave.step();if(cell==null)continue;
            var c=cell.column();
            assertTrue(c.x()>=0&&c.x()<16&&c.z()>=0&&c.z()<16);
            assertTrue(cell.layer()<3);
            visited++;
            if(c.x()==2){assertEquals(0,cell.layer());continue;}
            wave.advance(cell);
        }
        assertTrue(visited>500);
    }
    @Test void lootPressureStopsFurtherDestructionAcrossOwnersAndResumesAfterCleanup(){
        var load=new BulletdiveTerrain.LoadBudget(767,0,0);
        assertTrue(load.available());
        load.spawnedItems(1);
        assertFalse(load.available(),"the next owner's attack must share this exhausted dimension budget");
        assertFalse(new BulletdiveTerrain.LoadBudget(11173,2,704).available(),"66k-height incident load must not create more loot");
        assertTrue(new BulletdiveTerrain.LoadBudget(600,0,0).available(),"a fresh sample resumes after pickup/despawn");
        assertFalse(new BulletdiveTerrain.LoadBudget(0,128,0).available());
        assertFalse(new BulletdiveTerrain.LoadBudget(0,0,512).available());
    }
    @Test void delayedVanillaWorkReducesTheFollowingDestructionSlice(){
        assertEquals(8_000_000,BulletdiveTerrain.availableNanos(10_000_000));
        assertEquals(2_000_000,BulletdiveTerrain.availableNanos(38_000_000));
        assertEquals(0,BulletdiveTerrain.availableNanos(200_000_000_000L));
        assertEquals(0,BulletdiveTerrain.availableNanos(-1));
    }
    @Test void actualHeightContinuesGrowingBeyondFormerPowerCaps() {
        var prior=BulletdiveTerrain.plan(0);
        for(int height=1;height<=20_000;height++) {
            var plan=BulletdiveTerrain.plan(height);
            assertTrue(plan.radius()>=prior.radius());assertTrue(plan.depth()>=prior.depth());
            assertTrue(plan.energy()>=prior.energy());assertTrue(plan.budget()>=prior.budget());
            assertEquals(height,plan.height());prior=plan;
        }
        var oldEdge=BulletdiveTerrain.plan(512);var higher=BulletdiveTerrain.plan(4096);
        var veryHigh=BulletdiveTerrain.plan(1_000_000);
        assertTrue(oldEdge.radius()>12);
        assertTrue(higher.depth()>10&&higher.budget()>4096);
        assertTrue(veryHigh.radius()>higher.radius()&&veryHigh.depth()>higher.depth());
        assertTrue(veryHigh.energy()>higher.energy()&&veryHigh.budget()>higher.budget());
        assertEquals(1_000_000,veryHigh.height());
        assertEquals(709,veryHigh.radius());
        assertEquals(751,veryHigh.depth());
        assertEquals(751,BulletdiveTerrain.columnDepth(veryHigh,0));
        assertTrue(BulletdiveTerrain.columnDepth(veryHigh,708L*708)>0);
        assertEquals(0,BulletdiveTerrain.columnDepth(veryHigh,709L*709));
        assertEquals((long)Math.floor(veryHigh.energy()),veryHigh.budget());
        assertEquals(0,BulletdiveTerrain.plan(6).budget());
        assertEquals(0,BulletdiveTerrain.plan(Double.NaN).budget());
        assertEquals(0,BulletdiveTerrain.plan(Double.POSITIVE_INFINITY).budget());
        assertEquals(0,BulletdiveTerrain.plan(-50).budget());
    }
    @Test void bowlGetsShallowerOutwardAndNeverExtendsOutsideItsCircle() {
        var plan=BulletdiveTerrain.plan(120);int prior=plan.depth();
        for(long distance=0;distance<=(long)plan.radius()*plan.radius();distance++) {
            int depth=BulletdiveTerrain.columnDepth(plan,distance);
            assertTrue(depth<=prior&&depth>=0);prior=depth;
        }
        assertEquals(plan.depth(),BulletdiveTerrain.columnDepth(plan,0));
        assertEquals(0,BulletdiveTerrain.columnDepth(plan,(long)plan.radius()*plan.radius()));
    }
    @Test void hardnessLimitsStrengthButContainersAndMineableBlastResistantBlocksQualify() {
        var low=BulletdiveTerrain.plan(12);var high=BulletdiveTerrain.plan(80);
        assertTrue(BulletdiveTerrain.canBreak(low,0,0,.5F,2,false));
        assertFalse(BulletdiveTerrain.canBreak(low,0,0,5,6,false));
        assertTrue(BulletdiveTerrain.canBreak(high,0,0,5,6,false));
        assertFalse(BulletdiveTerrain.canBreak(high,0,0,-1,0,false));
        assertTrue(BulletdiveTerrain.canBreak(high,0,0,.1F,1200,false));
        assertTrue(BulletdiveTerrain.canBreak(high,0,0,2.5F,12.5F,true));
        assertFalse(BulletdiveTerrain.canBreak(high,0,0,50,1200,false));
        assertTrue(BulletdiveTerrain.canBreak(BulletdiveTerrain.plan(500),0,0,50,1200,false));
        assertFalse(BulletdiveTerrain.canBreak(high,0,0,Float.NaN,1,false));
        assertFalse(BulletdiveTerrain.canBreak(high,0,0,.1F,Float.NaN,false));
        assertTrue(BulletdiveTerrain.hardnessCost(5)>BulletdiveTerrain.hardnessCost(.5F));
        assertTrue(Double.isFinite(BulletdiveTerrain.hardnessCost(Float.MAX_VALUE)));
        assertFalse(BulletdiveTerrain.canBreak(high,0,0,1000,6,false));
        assertTrue(BulletdiveTerrain.canBreak(BulletdiveTerrain.plan(1_000_000),0,0,1000,6,false));
    }
    @Test void dropProducingBreaksHaveASeparateGlobalSliceLimitAndResumeNextTick() {
        var clock=new AtomicLong();int remaining=BulletdiveTerrain.MAX_BREAKS_PER_TICK+3,total=0,ticks=0;
        while(remaining>0){
            var budget=new BulletdiveTerrain.TickBudget(BulletdiveTerrain.MAX_WORK_PER_TICK,
                    BulletdiveTerrain.MAX_BREAKS_PER_TICK,3_000_000,clock::get);
            int thisTick=0;
            while(remaining>0&&budget.tryCandidate()){
                // Each operation represents one indivisible vanilla destroyBlock
                // call with loot; no silent remainder-removal branch is needed.
                budget.recordBreak();thisTick++;total++;remaining--;
            }
            assertTrue(thisTick<=BulletdiveTerrain.MAX_BREAKS_PER_TICK);ticks++;
        }
        assertEquals(BulletdiveTerrain.MAX_BREAKS_PER_TICK+3,total);assertEquals(2,ticks);
    }
    @Test void impactFrontOpensNeighboursBeforeFinishingTheCentralShaftAndRespectsBlockedColumns(){
        var plan=BulletdiveTerrain.plan(80);
        var wave=new BulletdiveTerrain.WaveCursor(plan,0,0,plan.depth(),(x,z)->x>=-1&&x<=0&&z>=-1&&z<=0);
        var cells=new HashSet<String>();double previous=-1;boolean neighbour=false,deep=false;
        int steps=0;
        while(!wave.exhausted()){
            assertTrue(++steps<4000);
            var cell=wave.step();if(cell==null)continue;
            assertTrue(cell.distance()>=previous);previous=cell.distance();
            int x=cell.column().x(),z=cell.column().z();
            assertTrue(cells.add(x+","+z+","+cell.layer()));
            if(cell.layer()==0&&x*x+z*z==1)neighbour=true;
            if(x==0&&z==0&&cell.layer()==plan.depth()-1){assertTrue(neighbour);deep=true;}
            // Rejecting a protected surface never exposes the cells below it.
            if(x==1&&z==0){assertEquals(0,cell.layer());continue;}
            wave.advance(cell);
        }
        assertTrue(deep);assertFalse(cells.contains("1,0,1"));
    }
    @Test void nonBreakingCandidatesCannotRunPastTheCandidateOrTimeBudget() {
        var clock=new AtomicLong(10);
        var candidates=new BulletdiveTerrain.TickBudget(192,8,3_000_000,clock::get);
        int visited=0;while(candidates.tryCandidate())visited++;
        assertEquals(192,visited);
        var deadline=new BulletdiveTerrain.TickBudget(192,8,3_000_000,clock::get);
        assertTrue(deadline.tryCandidate());deadline.recordBreak();
        // A vanilla loot/protection callback may overrun; finish that atomic
        // break, then stop before starting any additional block or chunk probe.
        clock.addAndGet(3_000_001);
        assertFalse(deadline.tryCandidate());
    }
    @Test void nanotimeWrapDoesNotTurnTheWorkSliceIntoAnUnlimitedLoop() {
        var clock=new AtomicLong(Long.MAX_VALUE-10);
        var budget=new BulletdiveTerrain.TickBudget(192,8,30,clock::get);
        clock.set(Long.MIN_VALUE+10);
        assertTrue(budget.tryCandidate());
        clock.set(Long.MIN_VALUE+20);
        assertFalse(budget.tryCandidate());
    }
    @Test void repeatedSessionsCannotAccumulateActiveJobsOrRemoveTheirReplacement() {
        var tasks=new BulletdiveTerrain.OwnerTasks<Integer>();
        var first=UUID.randomUUID();var second=UUID.randomUUID();
        var canceled=new AtomicInteger();
        tasks.install(first,0,old->fail("empty owner canceled a task"));
        tasks.install(second,-1,old->fail("other owner canceled a task"));
        for(int session=1;session<=10_000;session++){
            int expectedPrevious=session-1;
            tasks.install(first,session,old->{
                assertEquals(expectedPrevious,old);
                // The old task's finish() callback runs during installation.
                tasks.complete(first,old);canceled.incrementAndGet();
            });
            assertEquals(2,tasks.size());assertEquals(session,tasks.current(first));
            assertEquals(-1,tasks.current(second));
        }
        assertEquals(10_000,canceled.get());
        tasks.complete(first,10_000);assertEquals(1,tasks.size());
        tasks.clear();assertTrue(tasks.snapshot().isEmpty());
    }
    @Test void loadedColumnStreamIsUniqueCircularAndNearToFarAcrossChunkBoundaries() {
        var plan=BulletdiveTerrain.plan(80);
        var cursor=new BulletdiveTerrain.ColumnCursor(plan,0,0,(x,z)->x>=-1&&x<=0&&z>=-1&&z<=0);
        var positions=new HashSet<String>();long prior=-1;int steps=0;
        while(!cursor.exhausted()){
            assertTrue(++steps<250,"cursor did not terminate over four loaded chunks");
            var column=cursor.step();if(column==null)continue;
            assertEquals((long)column.x()*column.x()+(long)column.z()*column.z(),column.distanceSquared());
            assertTrue(column.distanceSquared()>=prior,"stream escaped radial order");
            assertTrue(column.distanceSquared()<(long)plan.radius()*plan.radius());
            assertTrue(BulletdiveTerrain.columnDepth(plan,column.distanceSquared())>0);
            assertTrue(positions.add(column.x()+","+column.z()),"duplicate column");
            prior=column.distanceSquared();
        }
        assertTrue(positions.contains("0,0"));assertEquals(193,positions.size());
    }
    @Test void enormousFallScansOnlyItsLoadedConnectedEnvironment() {
        assertTimeoutPreemptively(Duration.ofSeconds(2),()->{
            var plan=BulletdiveTerrain.plan(1_000_000_000_000D);
            assertTrue(plan.radius()>700_000&&plan.depth()>9_000&&plan.budget()>Integer.MAX_VALUE);
            var calls=new AtomicInteger();
            var cursor=new BulletdiveTerrain.ColumnCursor(plan,8,8,(x,z)->{
                calls.incrementAndGet();return x==0&&z==0||x==1&&z==0||x==0&&z==1||x==100&&z==100;
            });
            long prior=-1;int columns=0,steps=0;
            while(!cursor.exhausted()){
                assertTrue(++steps<800,"stream traversed the huge theoretical radius or jumped an unloaded gap");
                var column=cursor.step();if(column==null)continue;
                assertTrue(column.distanceSquared()>=prior);prior=column.distanceSquared();columns++;
            }
            assertEquals(3*256,columns);
            assertEquals(10,calls.get());assertEquals(10,cursor.trackedChunks());
        });
    }
    @Test void distanceAndBowlArithmeticRemainValidBeyondIntSquaredRange() {
        var plan=BulletdiveTerrain.plan(1e15);
        long squared=(long)plan.radius()*plan.radius();assertTrue(squared>Integer.MAX_VALUE);
        assertEquals(plan.depth(),BulletdiveTerrain.columnDepth(plan,0));
        assertTrue(BulletdiveTerrain.columnDepth(plan,squared/2)>0);
        assertEquals(0,BulletdiveTerrain.columnDepth(plan,squared));
        assertEquals(0,BulletdiveTerrain.columnDepth(plan,-1));
        var largest=BulletdiveTerrain.plan(Double.MAX_VALUE);
        assertEquals(Double.MAX_VALUE,largest.height());assertTrue(Double.isFinite(largest.energy()));
        assertTrue(BulletdiveTerrain.columnDepth(largest,(long)Integer.MAX_VALUE*Integer.MAX_VALUE/2)>0);
    }
    @Test void largeWorldCoordinatesPreserveSmallLocalOffsets() {
        int x=29_000_001,z=-29_000_001;
        var cursor=new BulletdiveTerrain.ColumnCursor(BulletdiveTerrain.plan(1e12),x,z,
                (chunkX,chunkZ)->chunkX==(x>>4)&&chunkZ==(z>>4));
        int columns=0,steps=0;
        while(!cursor.exhausted()){
            assertTrue(++steps<270);var column=cursor.step();if(column==null)continue;
            assertTrue(Math.abs(column.x())<=15&&Math.abs(column.z())<=15);
            assertEquals((long)column.x()*column.x()+(long)column.z()*column.z(),column.distanceSquared());columns++;
        }
        assertEquals(256,columns);
    }
}
