package com.codex.blacklight.client;

import com.codex.blacklight.military.vehicle.VehicleBoarding;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoardingInputTest {
    private final UUID vehicle=new UUID(4,1),actor=new UUID(4,2),driver=new UUID(4,3);
    private final VehicleBoarding air=VehicleBoarding.air(actor,driver,new Vec3(-3,0,2.1),100).awaitTakeover();
    private final VehicleBoarding tank=VehicleBoarding.ground(actor,driver,"tank",new Vec3(-3,0,.4),Vec3.ZERO,0,100).awaitTakeover();
    private final BoardingInput keys=new BoardingInput();

    private BoardingInput.Sample sample(VehicleBoarding b,int tick,boolean use,boolean jump){
        return keys.sample(b,vehicle,b.began()+tick,false,use,jump,0,0,true);
    }
    @Test void hostileUseStaysInPersonalCombatUntilMounted(){
        assertFalse(BoardingInput.ordinaryUse(true,true,false));
        assertTrue(BoardingInput.ordinaryUse(false,true,false));
        assertTrue(BoardingInput.ordinaryUse(true,false,false));
        assertTrue(BoardingInput.ordinaryUse(true,true,true));
    }
    @Test void theOutsideHeavyAttackCannotConfirmEitherKindOfGrab(){
        for(var b:java.util.List.of(air,tank)){
            keys.reset();
            for(int t=0;t<=b.approach();t++){
                var next=sample(b,t,true,true);
                assertFalse(next.takeover());
                assertFalse(next.leap());
            }
            assertFalse(sample(b,b.approach()+1,false,false).takeover());
            assertTrue(sample(b,b.approach()+2,true,false).takeover());
            assertFalse(sample(b,b.approach()+3,true,false).takeover());
        }
    }
    @Test void anEarlyPressCannotBeBufferedAcrossTheStableGrip(){
        sample(air,0,false,false);
        keys.useEdge(air,vehicle,air.began()+air.catchAt()-1,true);
        assertFalse(sample(air,air.catchAt(),true,false).takeover());
        assertFalse(sample(air,air.catchAt()+1,true,false).takeover());
        keys.useEdge(air,vehicle,air.began()+air.catchAt()+1,false);
        keys.useEdge(air,vehicle,air.began()+air.catchAt()+1,true);
        assertTrue(sample(air,air.catchAt()+1,true,false).takeover());
    }
    @Test void shortClickSurvivesTheNextTickOnlyOnTheSameGrip(){
        sample(tank,0,false,false);
        long now=tank.began()+tank.catchAt();
        keys.useEdge(tank,vehicle,now,true);
        keys.useEdge(tank,vehicle,now,false);
        assertTrue(sample(tank,tank.catchAt()+1,false,false).takeover());
        assertFalse(sample(tank,tank.catchAt()+2,false,false).takeover());
        keys.useEdge(tank,vehicle,now+2,true);
        assertFalse(keys.sample(tank,new UUID(5,9),now+2,false,false,false,0,0,true).takeover());
        keys.useEdge(tank,vehicle,now+2,true);
        assertFalse(keys.sample(tank,vehicle,now+2,true,true,false,0,0,true).takeover());
        assertFalse(sample(tank,tank.catchAt()+3,true,false).takeover());
    }
    @Test void heldUseIsOneTugAndEvenAShortClickRequiresRelease(){
        var b=tank;
        int at=b.catchAt();
        sample(b,0,false,false);
        keys.useEdge(b,vehicle,b.began()+at,true);
        assertTrue(sample(b,at,true,false).takeover());
        b=b.takeover(b.began()+at);
        for(int t=1;t<=26;t++){
            keys.useEdge(b,vehicle,b.began()+at+t,true);
            assertFalse(sample(b,at+t,true,false).takeover());
            assertTrue(b.awaitingTakeover());
        }
        for(int click=0;click<4;click++){
            int t=at+28+click*3;
            keys.useEdge(b,vehicle,b.began()+t,false);
            keys.useEdge(b,vehicle,b.began()+t,true);
            keys.useEdge(b,vehicle,b.began()+t,false);
            assertTrue(sample(b,t,false,false).takeover());
            b=b.takeover(b.began()+t);
            assertFalse(sample(b,t+1,false,false).takeover());
            assertTrue(b.awaitingTakeover());
        }
        assertEquals(5,b.pulls());
    }
    @Test void threeFastEdgesBetweenFramesSurviveTheTripToAStableHatch(){
        int at=tank.catchAt();
        sample(tank,0,false,false);
        for(int i=0;i<3;i++){
            keys.useEdge(tank,vehicle,tank.began()+at,true);
            keys.useEdge(tank,vehicle,tank.began()+at,false);
        }
        for(int i=0;i<3;i++)assertEquals(i+1,sample(tank,at+i,false,false).pullId());
        assertEquals(0,sample(tank,at+3,false,false).pullId());
        keys.useEdge(tank,vehicle,tank.began()+at+4,true);
        keys.useEdge(tank,vehicle,tank.began()+at+4,false);
        assertEquals(0,sample(tank,at+4,false,true).pullId());
        assertEquals(0,sample(tank,at+5,false,false).pullId());
    }
    @Test void aNewEdgeSurvivesTheTickOfThePreviousAcknowledgement(){
        int at=tank.catchAt()+3;long now=tank.began()+at;
        sample(tank,0,false,false);
        var b=tank.takeover(now);
        assertTrue(b.gripReady(now));assertFalse(b.canTakeover(now));
        keys.useEdge(b,vehicle,now,true);
        keys.useEdge(b,vehicle,now,false);
        assertTrue(sample(b,at,false,false).takeover());
        assertFalse(sample(b,at+1,false,false).takeover());
    }
    @Test void jumpingHasPriorityOverConfirmationOnBothVehicles(){
        for(var b:java.util.List.of(air,tank)){
            keys.reset();
            sample(b,0,false,false);
            var jump=sample(b,b.catchAt(),true,true);
            assertTrue(jump.leap());
            assertFalse(jump.takeover());
            assertFalse(sample(b,b.catchAt()+1,true,true).leap());
        }
    }
    @Test void cameraNeutralIsEstablishedAtMostOnceAfterConfirmationAndOnlyIfLeftAlone(){
        var b=air.takeover(air.began()+air.catchAt());
        assertFalse(sample(air,air.entryStart()+1,false,false).faceControls());
        assertTrue(sample(b,b.entryStart(),false,false).faceControls());
        assertFalse(sample(b,b.entryStart()+1,false,false).faceControls());
        keys.reset();
        sample(air,0,false,false);
        keys.sample(air,vehicle,102,false,false,false,1,0,true);
        assertFalse(sample(b,b.entryStart(),false,false).faceControls());
        keys.reset();
        keys.sample(air,vehicle,100,false,false,false,0,0,false);
        assertFalse(sample(b,b.entryStart(),false,false).faceControls());
    }
}
