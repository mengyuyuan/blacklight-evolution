package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.vehicle.VehicleCamera.View;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.codex.blacklight.military.vehicle.VehicleControlAuthority;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoardingTransitionTest {
    private static final UUID A=new UUID(7,2),D=new UUID(7,3);
    private static View boom(float yaw,double distance){
        return new View(Vec3.ZERO,Vec3.ZERO,Vec3.directionFromRotation(0,yaw).scale(-distance),yaw,0,false);
    }

    @Test void orbitNeverCutsAcrossTheCabinOrSwitchesSidesAtTheYawSeam(){
        var transition=new BoardingTransition();
        var left=boom(0,6);
        var a=transition.blend(left,boom(179.96f,12),.5f,true,null);
        var b=transition.blend(left,boom(-179.96f,12),.5f,true,null);
        assertEquals(9,a.position().horizontalDistance(),.002);
        assertEquals(9,b.position().horizontalDistance(),.002);
        assertTrue(a.position().distanceTo(b.position())<.02);
        assertTrue(Math.abs(b.yaw()-a.yaw())<.1);
    }
    @Test void theEntranceAndSeatAreExactAndTheFirstPersonLensPassesThroughTheDoor(){
        var transition=new BoardingTransition();
        var a=boom(179,4);
        var position=new Vec3(-.65,2.3,3.2);
        var b=new View(position,position,position,-179,0,false);
        var door=new Vec3(1.42,1.98,2.224);
        assertSame(a,transition.blend(a,b,0,false,door));
        var halfway=transition.blend(a,b,.6f,false,door);
        assertTrue(halfway.position().distanceTo(door)<1e-5);
        assertTrue(Math.abs(halfway.yaw()-180)<1);
        assertSame(b,transition.blend(a,b,1,false,door));
    }
    @Test void theCameraStaysOnTheEffortAndLetsGoBeforeTheLeaseChanges(){
        var air=VehicleBoarding.air(A,D,new Vec3(2,0,2),70);
        var tank=VehicleBoarding.ground(A,D,"tank",new Vec3(3,0,2),Vec3.ZERO,0,70);
        for(var b:java.util.List.of(tank,air)){
            assertEquals(0,BoardingTransition.intoShot(b,0));
            assertEquals(1,BoardingTransition.intoShot(b,b.approach()));
            for(boolean first:new boolean[]{true,false}){
                assertEquals(0,BoardingTransition.toSeat(b,b.entryStart(),first));
                assertEquals(1,BoardingTransition.toSeat(b,b.complete()-.5f,first));
                float prior=0;
                for(float t=b.entryStart();t<=b.complete();t+=.125f){
                    float v=BoardingTransition.toSeat(b,t,first);
                    assertTrue(v>=prior&&v-prior<.04f);prior=v;
                }
            }
        }
        var leap=air.leap(71);
        assertEquals(0,BoardingTransition.toSeat(leap,leap.leapAt(),true));
        assertEquals(1,BoardingTransition.toSeat(leap,leap.leapAt()+leap.leapLength(),true));
    }
    @Test void helicopterClicksAreConsumedOnceAndNeverSurviveAChangedSeat(){
        var taps=new HelicopterControls.Edges();
        taps.tap(A,true,false);
        taps.tap(A,false,true);
        assertEquals(VehicleControlAuthority.PRIMARY_FIRE|VehicleControlAuthority.SECONDARY_FIRE,taps.take(A));
        assertEquals(0,taps.take(A));
        taps.tap(A,false,true);
        assertEquals(0,taps.take(D));
        taps.tap(null,true,true);
        assertEquals(0,taps.take(A));
    }
}
