package com.codex.blacklight.military.vehicle;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;
import static org.junit.jupiter.api.Assertions.*;

class HatchPryTest {
    private static final long EPOCH=28_800_004_500L;
    private static VehicleBoarding grip(Vec3 where,float turret){
        return ground(new UUID(1,3),new UUID(1,4),"tank",where,new Vec3(.3,.4,1.1),turret,EPOCH).awaitTakeover();
    }
    private static VehicleBoarding flank(){return grip(new Vec3(-3,.3,0),27);}
    private static VehicleBoarding tap(VehicleBoarding b,long now){
        int frame=b.tick(now);
        assertTrue(b.canTakeover(now));
        var next=b.takeover(now);
        assertEquals(b.began(),next.began());
        assertEquals(b.pulls()+1,next.pulls());
        assertEquals(frame,next.tick(now));
        assertSame(next,next.takeover(now));
        assertSame(next,next.takeover(now-1));
        assertSame(next,next.press(now+1));
        assertEquals(next,read(next.write()));
        return next;
    }
    @Test void onlyBothHandsAtTheHatchArmTheFirstPress(){
        var routes=EnumSet.noneOf(Route.class);
        for(var at:List.of(new Vec3(-3,0,.3),new Vec3(3,0,0),new Vec3(1.54,0,5),
                new Vec3(-1,0,-4.3),new Vec3(.1,0,5),new Vec3(0,3,.1))){
            var b=grip(at,0);
            routes.add(b.route());
            assertEquals(b.approach(),b.catchAt());
            for(long t=EPOCH;t<EPOCH+b.catchAt();t++){
                assertSame(b,b.takeover(t));assertFalse(b.canTakeover(t));
                assertSame(b,b.press(t));
            }
            long stable=EPOCH+b.catchAt();
            assertEquals(1,b.handPlant(b.tick(stable)),1e-5);
            assertEquals(0,b.open(b.time(stable+78,.95f)));
            assertEquals(Stage.HANG,b.stage(b.tick(stable+78)));
            assertEquals(0,b.pulls());
            assertTrue(tap(b,stable).awaitingTakeover());
        }
        assertEquals(EnumSet.of(Route.FLANK,Route.UNDER_GUN,Route.BOW,Route.STERN,Route.TOP),routes);
    }
    @Test void stoppingOnAnyAttemptKeepsTheLidAndDriverUntilTheLastInputExpires(){
        for(int taps=1;taps<=5;taps++){
            var b=flank();
            long start=EPOCH+b.catchAt()+4;
            for(int i=0;i<taps;i++)b=tap(b,start+3*i);
            long last=start+3*(taps-1);
            for(long t=last;t<=last+GRIP_TIMEOUT+50;t++){
                float f=b.time(t,.61f);
                assertTrue(b.awaitingTakeover());
                assertTrue(b.open(f)<.091f);
                assertEquals(0,b.enter(f));
                assertEquals(1,b.handPlant(f),1e-5);
                assertEquals(b.seat(),BoardingPath.driver(b,b.seat(),f));
                assertSame(b,b.press(t));
            }
            assertTrue(b.canTakeover(last+GRIP_TIMEOUT-1));
            assertTrue(b.gripExpired(last+GRIP_TIMEOUT));
            assertSame(b,b.takeover(last+GRIP_TIMEOUT));
            assertTrue(b.tick(last+GRIP_TIMEOUT)<=b.secondPull()+5);
            assertEquals(Stage.HANG,b.stage(b.tick(last+GRIP_TIMEOUT)));
        }
    }
    @Test void aBurstCanQueueEffortButNeverSpeedsTheLiftOrSkipsAContact(){
        for(int gap:new int[]{1,2,3,4,5,6,8})for(int wait:new int[]{0,1,54,99}){
            var b=flank();
            long first=EPOCH+b.catchAt()+wait;
            int last=b.catchAt(),presses=0;
            for(long now=first;now<=first+100;now++){
                if(presses<6&&now-first==gap*presses){
                    b=tap(b,now);
                    assertEquals(++presses<6,b.awaitingTakeover());
                }
                var frame=b.tick(now);
                assertTrue(frame>=last&&frame<=last+1);
                if(gap<=3)assertEquals(Math.min(b.complete(),b.catchAt()+(int)(now-first)),frame);
                if(frame==b.firstPull()||frame==b.secondPull())assertTrue(b.open(frame)>.055f);
                if(frame==b.stop())assertTrue(b.open(frame)>1);
                if(frame>=b.release()+2)assertEquals(0,b.open(frame),1e-6);
                last=frame;
            }
            assertEquals(b.complete(),last);assertEquals(6,b.pulls());
            assertTrue(b.early()>=0&&b.late()>=0);
            assertSame(b,b.awaitTakeover());assertSame(b,b.takeover(first+101));
        }
    }
    @Test void aPauseLosesPressureButTheNextWeakTugStillFlexesThePanel(){
        var b=flank();
        long t=EPOCH+b.catchAt();
        for(int i=0;i<5;i++)b=tap(b,t+3*i);
        int rest=b.tick(t+75);
        assertEquals(b.secondPull()+5,rest);
        b=tap(b,t+75);
        assertTrue(b.awaitingTakeover());
        assertEquals(6,b.pulls());
        assertEquals(b.tick(t+75),b.tick(t+77));
        assertTrue(b.open(b.time(t+76,.5f))>b.open(rest)+.02);
        assertEquals(b.open(rest),b.open(b.time(t+81,0)),1e-6);
        for(int i=1;i<=5;i++)b=tap(b,t+75+4*i);
        assertEquals(11,b.pulls());
        assertFalse(b.awaitingTakeover());
        assertEquals(rest,b.tick(t+95));
        assertEquals(rest+1,b.tick(t+96));
        assertEquals(b.complete(),b.tick(t+145));
    }
    @Test void slowIsolatedClicksCannotPermanentlyDisableTheCrew(){
        var b=flank();
        long t=EPOCH+b.catchAt();
        for(int i=0;i<10;i++)b=tap(b,t+20*i);
        assertTrue(b.awaitingTakeover());
        assertTrue(b.gripExpired(t+200));
        assertSame(b,b.takeover(t+200));
    }
    @Test void backloggedNetworkEdgesDoNotCollapseOrMoveTheLidTwicePerTick(){
        var q=new VehicleHijackSystem.PullQueue();
        var b=flank();
        long t=EPOCH+b.catchAt();
        assertFalse(q.offer(b,t-1,1));
        assertFalse(q.offer(b,t,0));
        for(int id=1;id<=6;id++){
            assertTrue(q.offer(b,t,id));
            assertFalse(q.offer(b,t,id));
        }
        assertFalse(q.offer(b,t,7));
        for(int i=0;i<6;i++){
            assertTrue(q.drain(b,t+i));
            b=tap(b,t+i);
            assertFalse(q.drain(b,t+i));
            assertEquals(b.catchAt()+i,b.tick(t+i));
            assertEquals(i<5,b.awaitingTakeover());
        }
        assertFalse(q.drain(b,t+6));
        assertFalse(q.offer(b,t+6,8));
    }
    @Test void onePacketOnlyAddsOnePressRegardlessOfItsSequenceNumber(){
        var q=new VehicleHijackSystem.PullQueue();
        var b=flank();
        long t=EPOCH+b.catchAt();
        assertTrue(q.offer(b,t,299));
        assertTrue(q.drain(b,t));
        b=tap(b,t);
        assertTrue(b.awaitingTakeover());
        assertFalse(q.offer(b,t+3,299));
        assertFalse(q.offer(b,t+3,15));
        assertFalse(q.drain(b,t+4));
        assertFalse(q.offer(b,t+GRIP_TIMEOUT,300));
        assertFalse(q.offer(air(b.actor(),b.driver(),b.start(),EPOCH).awaitTakeover(),t,301));
    }
    @Test void incompleteOrForeignHatchDataCannotTurnIntoAutomaticEntry(){
        var b=flank();
        var first=tap(b,EPOCH+b.catchAt());
        var tag=first.write();
        tag.putIntArray("Pry",new int[]{5,1,18,12});
        assertNull(read(tag));
        tag=first.write();tag.putString("Kind","APC");assertNull(read(tag));
        tag=first.write();tag.putInt("Pause",0);assertNull(read(tag));
    }
}
