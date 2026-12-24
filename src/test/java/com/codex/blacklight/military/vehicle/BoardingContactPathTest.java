package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.military.aircraft.HelicopterArmament;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoardingContactPathTest {
    private static final UUID ACTOR=new UUID(20,2),DRIVER=new UUID(20,3);
    private static VehicleBoarding air(Vec3 start){
        return VehicleBoarding.air(ACTOR,DRIVER,start,100,start.x>0);
    }
    private static VehicleBoarding ground(Vec3 start){
        return VehicleBoarding.ground(ACTOR,DRIVER,"tank",start,new Vec3(-.41,.32,2),0,100);
    }

    @Test void theNoseCatchIsCentredOnARealFixedRailOnEachSide() throws Exception {
        try(var in=getClass().getResourceAsStream("/assets/blacklight/military/helicopter-model.json")){
            assertNotNull(in);
            var data=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            int seen=0;
            for(var child:data.getAsJsonArray("parts")){
                var part=child.getAsJsonObject();
                String name=part.get("name").getAsString();
                if(!name.startsWith("nose_handhold_"))continue;
                int side=Integer.parseInt(name.substring("nose_handhold_".length()));
                var b=air(new Vec3(side*.28,0,5.96));
                var pivot=part.getAsJsonObject("rotation").getAsJsonArray("origin");
                var rail=new Vec3(pivot.get(0).getAsDouble(),pivot.get(1).getAsDouble(),pivot.get(2).getAsDouble());
                assertEquals("body",part.get("parent").getAsString());
                assertEquals(0,b.grip().distanceTo(rail),1e-5);
                assertEquals(b.holdAt(),b.catchAt());seen++;
            }
            assertEquals(2,seen);
        }
    }
    @Test void frontalApproachesAndEarlyJumpsClearTheWholeBarrelSweep(){
        for(int side:new int[]{-1,1})for(double x:new double[]{.01,.23,.8,1.35}){
            var b=air(new Vec3(side*x,.13,5.85));
            var jump=b.leap(101);
            for(var move:java.util.List.of(b,jump)){
                float end=move.departing()?move.leapAt()+move.leapLength():move.approach();
                for(float t=0;t<=end;t+=.0625f){
                    var point=BoardingPath.actor(move,t);
                    double radial=point.subtract(HelicopterArmament.GUN).horizontalDistance();
                    assertTrue(radial>HelicopterArmament.BARREL_LENGTH+.52,"rider overlaps the gun at "+t);
                }
            }
        }
    }
    @Test void bothPilotsAreAbsorbedAtTheWindowThenTheHipsClearTheClosingDoor(){
        for(int side:new int[]{-1,1}){
            var b=air(new Vec3(side*3,0,2.1));
            var outside=BoardingPath.actor(b,b.extract());
            var entering=BoardingPath.actor(b,b.extract()+3.5f);
            var inside=BoardingPath.actor(b,b.complete()-3.83f);
            assertTrue(side*outside.x>1.75);
            assertTrue(side*entering.x>b.port().x*side);
            assertTrue(Math.abs(inside.x)<.90);
            assertTrue(inside.z<2.18);
            assertEquals(0,BoardingPath.actor(b,b.complete()).distanceTo(b.controlSeat()),1e-6);
        }
    }
    @Test void theBodyStaysOutsideTheArmourOnTheCatch(){
        for(Vec3 p:java.util.List.of(new Vec3(-3,0,.8),new Vec3(.6,0,5.2),new Vec3(1.4,0,-4.9))){
            var b=ground(p).awaitTakeover();
            int rail=GroundRail.at(b);
            var catchPoint=BoardingPath.actor(b,rail);
            assertTrue(catchPoint.subtract(GroundRail.point(b)).horizontalDistance()>.59);
            assertTrue(Math.abs(catchPoint.x)>2.3||Math.abs(catchPoint.z)>4.3);
            assertTrue(rail<b.catchAt());
            assertFalse(b.canTakeover(b.began()+rail));
            var lid=BoardingPath.actor(b,b.catchAt());
            assertTrue(lid.subtract(b.port()).horizontalDistance()<1.0);
            assertTrue(lid.y>2.8);
            assertTrue(b.canTakeover(b.began()+b.catchAt()));
        }
    }
    @Test void aLatePullStillDrivesTheHingeAndSuspensionWithoutSkippingTheInsideAbsorb(){
        var b=ground(new Vec3(3,0,.8));
        var first=b.press(b.began()+b.approach());
        var both=first.press(b.began()+b.impact()-2);
        assertTrue(both.late()>b.secondPull());
        assertEquals(b.complete(),both.complete());
        assertTrue(both.open(b.stop())>first.open(b.stop()));
        assertTrue(both.open(b.stop())<=1.08);
        var atRest=new VehicleFeedbackMotion.Pose(0,0,0,0,0);
        assertNotEquals(VehicleFeedbackMotion.boarding(atRest,first,b.stop()+1),
                        VehicleFeedbackMotion.boarding(atRest,both,b.stop()+1));
        assertEquals(0,both.open(b.extract()));
        assertEquals(VehicleBoarding.Stage.ABSORB,both.stage(b.extract()));
        assertEquals(b.seat(),BoardingPath.driver(both,b.seat(),b.extract()));
    }
}
