package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.network.VehicleBoardingPayload;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.military.vehicle.BoardingAccess.Offer.GRIP;
import static com.codex.blacklight.military.vehicle.BoardingAccess.Offer.NONE;
import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;
import static org.junit.jupiter.api.Assertions.*;

class BoardingAccessTest {
    private static final UUID ACTOR=new UUID(4,2),DRIVER=new UUID(4,3),HOST=new UUID(4,4);
    private static List<VehicleBoarding> cases(){
        return List.of(air(ACTOR,DRIVER,new Vec3(-3,0,2.1),100),air(ACTOR,DRIVER,new Vec3(.2,0,5.9),100),
                ground(ACTOR,DRIVER,"tank",new Vec3(-3,0,.4),Vec3.ZERO,0,100),
                ground(ACTOR,DRIVER,"apc",new Vec3(.31,0,-5),Vec3.ZERO,0,100),
                ground(ACTOR,DRIVER,"truck",new Vec3(-2.4,0,2),Vec3.ZERO,0,100));
    }
    @Test void emptySeatsUseTheNormalEntryAndPlayerSeatsStayProtected(){
        assertEquals(BoardingAccess.Offer.DRIVER,BoardingAccess.classify(ACTOR,null,false,true,false));
        assertEquals(BoardingAccess.Offer.DRIVER,BoardingAccess.classify(ACTOR,ACTOR,false,true,false));
        assertEquals(GRIP,BoardingAccess.classify(ACTOR,null,false,false,true));
        for(boolean empty:new boolean[]{true,false}){
            assertEquals(NONE,BoardingAccess.classify(ACTOR,DRIVER,false,empty,!empty));
            assertEquals(NONE,BoardingAccess.classify(ACTOR,null,true,empty,!empty));
        }
        assertEquals(NONE,BoardingAccess.classify(ACTOR,null,false,false,false));
    }
    @Test void attachmentNeverAdvancesIntoAHijackByItself(){
        for(var raw:cases()){
            var b=raw.awaitTakeover();
            long stable=b.began()+b.catchAt(),expiry=stable+GRIP_TIMEOUT;
            assertEquals(b,read(b.write()));
            assertSame(b,b.takeover(stable-1));
            assertTrue(b.canTakeover(stable));
            assertTrue(b.canTakeover(expiry-1));
            assertTrue(b.gripExpired(expiry));
            assertSame(b,b.takeover(expiry));
            for(long now=b.began();now<=expiry+50;now++){
                assertTrue(b.awaitingTakeover());
                assertTrue(b.tick(now)<=b.catchAt());
                assertEquals(0,b.open(b.time(now,.9f)));
                assertSame(b,b.hold(now,true));
                assertSame(b,b.hold(now,false));
                assertSame(b,b.press(now));
                if(now>=stable)assertEquals(Stage.HANG,b.stage(b.tick(now)));
            }
        }
    }
    @Test void confirmationUsesTheOriginalEpochAndSubtractsOnlyActualTimeOnTheRail(){
        for(var raw:cases())for(int wait:new int[]{0,1,28,GRIP_TIMEOUT-1}){
            if(raw.tank())continue; // A resisted hatch is covered by HatchPryTest.
            var b=raw.awaitTakeover();
            long now=b.began()+b.catchAt()+wait;
            var next=b.takeover(now);
            assertFalse(next.awaitingTakeover());
            assertEquals(b.began(),next.began());
            assertEquals(b.tick(now),next.tick(now));
            assertEquals(BoardingPath.actor(b,b.tick(now)),BoardingPath.actor(next,next.tick(now)));
            assertSame(next,next.takeover(now+1));
            assertFalse(next.holdAvailable(now));
            assertEquals(b.complete()-1,next.tick(b.began()+b.complete()+wait-1));
            assertEquals(b.complete(),next.tick(b.began()+b.complete()+wait));
        }
    }
    @Test void aJumpAfterALongWaitKeepsTheCrewAndDoorInPlace(){
        var b=cases().get(1).awaitTakeover();
        long now=b.began()+b.catchAt()+85;
        var jump=b.leap(now);
        assertTrue(jump.departing());
        assertEquals(b.catchAt(),jump.tick(now));
        assertFalse(jump.awaitingTakeover());
        for(long t=now;t<=now+jump.leapLength();t++){
            assertEquals(0,jump.open(jump.tick(t)));
            assertEquals(jump.seat(),BoardingPath.driver(jump,jump.seat(),jump.tick(t)));
        }
    }
    @Test void grabAndConfirmAreSeparateCommands(){
        assertEquals(VehicleBoardingPayload.Command.MOUNT,VehicleBoardingPayload.mount(HOST).command());
        var confirm=VehicleBoardingPayload.takeover(HOST,72);
        assertEquals(VehicleBoardingPayload.Command.TAKEOVER,confirm.command());
        assertEquals(72,confirm.started());
    }
}
