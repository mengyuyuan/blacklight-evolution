package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.network.VehicleBoardingPayload;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.military.vehicle.VehicleBoarding.*;
import static org.junit.jupiter.api.Assertions.*;

class VehicleBoardingTest {
    private static final UUID ACTOR=new UUID(9,1),DRIVER=new UUID(9,2);
    private static VehicleBoarding body(String type,double x,double y,double z,float yaw){
        return ground(ACTOR,DRIVER,type,new Vec3(x,y,z),new Vec3(-.41,.32,2),yaw,100);
    }
    private static VehicleBoarding airAt(double x,double y,double z){
        return air(ACTOR,DRIVER,new Vec3(x,y,z),100);
    }
    static List<VehicleBoarding> cases(){
        return List.of(body("tank",-3,0,0,0),body("tank",3,0,.8,0),
                body("tank",.3,0,5,0),body("tank",-1.5,0,4.7,0),
                body("tank",1.4,0,-5,0),body("tank",-1,3,-1,0),
                body("tank",3,0,0,90),body("apc",-2.5,0,-.5,0),
                body("apc",1,0,-4,43),body("apc",-1.33,0,4.7,12),
                body("truck",2.1,0,2,0),body("truck",-1,.2,-4.3,0),
                body("truck",1,0,4.6,0),body("truck",1,3.4,0,0),
                airAt(-3,0,2.1),airAt(3,0,2.1),airAt(1.2,3,.8),
                airAt(3.7,0,0),airAt(-1.3,1,-5),airAt(1.3,1,-5),airAt(.44,.2,4.2));
    }
    @Test void holdPromptExpiresEvenWhileJumpIsStillPossible(){
        for (var b:cases()) {
            long at=b.began()+b.holdAt();
            assertFalse(b.holdAvailable(b.began()-1));
            assertEquals(b.air(),b.holdAvailable(at));
            assertFalse(b.holdAvailable(at+1));
            if (!b.air()) continue;
            assertTrue(b.canLeap(b.tick(at+1)));
            var held=b.hold(at,true);
            assertTrue(held.holdAvailable(at+b.holdLimit()-1));
            assertFalse(held.holdAvailable(at+b.holdLimit()));
            assertFalse(held.hold(at+1,false).holdAvailable(at+1));
            assertFalse(held.leap(at).holdAvailable(at));
        }
    }
    @Test void oneGripMayPauseOnceAndLostReleaseExpiresWithoutAddingProgress(){
        for(var b:cases()){
            if(!b.air()){
                assertSame(b,b.hold(101,true));assertSame(b,b.leap(101));continue;
            }
            var hanging=b.hold(101,true);
            long contact=100+b.holdAt();
            assertEquals(41,b.holdLimit());
            assertSame(hanging,hanging.hold(102,true));
            for(int t=0;t<b.holdLimit();t++){
                assertEquals(b.holdAt(),hanging.tick(contact+t));
                assertEquals(Stage.HANG,hanging.stage(hanging.time(contact+t,.5f)));
                assertSame(hanging,hanging.press(contact+t));
            }
            assertEquals(b.complete(),hanging.tick(100+b.holdLimit()+b.complete()));
            assertEquals(hanging,read(hanging.write()));
            var released=hanging.hold(contact+18,false);
            assertEquals(b.holdAt(),released.tick(contact+18));
            assertEquals(b.holdAt()+1,released.tick(contact+19));
            assertEquals(b.complete(),released.tick(118+b.complete()));
            assertSame(released,released.hold(contact+19,true));
            var first=released.press(118+b.approach());
            var second=first.press(118+b.impact()+2);
            assertTrue(first.early()>=0&&second.late()>=0);
            assertEquals(b.complete(),second.tick(118+b.complete()));
        }
    }
    @Test void jumpsLeaveTheActiveSurfaceWithoutMovingThePilotOrOpeningTheDoor(){
        var routes=java.util.EnumSet.noneOf(Route.class);
        for(var b:cases())if(b.air()){
            routes.add(b.route());
            var hang=b.hold(101,true);
            long now=100+b.holdAt()+9;
            var jumping=hang.leap(now);
            assertEquals(jumping,read(jumping.write()));
            assertTrue(jumping.departing());
            assertSame(jumping,jumping.leap(now));
            assertSame(jumping,jumping.press(now+2));
            assertSame(b,b.leap(100+b.approach()));
            Vec3 prev=BoardingPath.actor(b,b.holdAt());
            for(int t=0;t<=jumping.leapLength();t++){
                int tick=jumping.tick(now+t);
                var at=BoardingPath.actor(jumping,tick);
                assertEquals(Stage.LEAP,jumping.stage(tick));
                assertEquals(0,jumping.open(tick));
                assertEquals(b.seat(),BoardingPath.driver(jumping,b.seat(),tick));
                assertTrue(prev.distanceTo(at)<1.25,()->"step "+jumping.route()+" at "+tick);
                assertTrue(Float.isFinite(BoardingPath.yaw(jumping,tick,true)));
                prev=at;
            }
            assertTrue(Math.max(Math.abs(prev.x),Math.abs(prev.z))>7.5);
        }
        assertEquals(5,routes.size());
    }
    @Test void selectionUsesTheContactSurfaceAndActualTurretBearing(){
        assertEquals(Route.FLANK,body("tank",3,0,0,0).route());
        assertEquals(Route.UNDER_GUN,body("tank",3,0,0,90).route());
        assertEquals(Route.BOW,body("tank",0,0,4.7,90).route());
        assertEquals(Route.STERN,body("apc",1,0,-4.5,0).route());
        assertEquals(Route.CAB,body("truck",-2.1,0,1.72,0).route());
        assertEquals(Route.TOP,body("tank",0,3.4,.52,0).route());
        var port=body("tank",3,0,0,90).port();
        assertEquals(-.437,port.x,.001);
        assertEquals(-.594,port.z,.001);
        assertEquals(EnumSet.allOf(Route.class),EnumSet.copyOf(cases().stream().map(VehicleBoarding::route).toList()));
    }
    @Test void everyFlightGripHasItsOwnApproachButAlwaysEndsInPilotSeat(){
        assertEquals(Route.TAIL,airAt(-.44,.4,-5).route());
        assertEquals(Route.ROOF,airAt(.46,3.05,.33).route());
        assertEquals(Route.NOSE,airAt(.6,.4,4.3).route());
        assertEquals(Route.WING,airAt(3.4,.2,0).route());
        assertEquals(Route.COCKPIT,airAt(-3.1,0,2.1).route());
        assertEquals(33,airAt(-3.1,0,2.1).extract());
        assertEquals(43,airAt(-3.1,0,2.1).complete());
        assertTrue(airAt(3.1,0,2.1).complete()>airAt(-3.1,0,2.1).complete());
        assertTrue(airAt(.5,1,-5.3).approach()>airAt(.8,.3,4.02).approach());
    }
    @Test void insideTheTankAndOutsideTheCockpitHaveDifferentOrders(){
        for(var b:cases()){
            if(!b.absorbs()){
                assertEquals(Stage.THROW,b.stage(b.release()));
                assertEquals(0,b.tissue(b.release()));
                continue;
            }
            if(b.tank()){
                assertEquals(Stage.PRY,b.stage(b.firstPull()));
                assertEquals(Stage.BREAK,b.stage(b.impact()));
                assertTrue(b.open(b.impact())<.10 && b.open(b.stop())>1 && b.open(b.stop()+1.6f)<1);
                assertEquals(Stage.ENTER,b.stage(b.wrench()));
                assertEquals(Stage.ABSORB,b.stage(b.release()));
                assertEquals(1,b.enter(b.extract()));
                assertEquals(0,b.open(b.extract()));
                assertTrue(b.entryEnd()<b.extract() && b.extract()<b.complete());
                for(float t=0;t<=b.complete();t+=.125f){
                    assertEquals(b.seat(),BoardingPath.driver(b,b.seat(),t));
                    assertEquals(0,BoardingPath.yaw(b,t,false));
                    assertEquals(0,b.draw(t));
                    assertEquals(0,b.tissue(t));
                    assertNotEquals(Stage.SEIZE,b.stage(t));
                }
                assertEquals(0,b.seat().distanceTo(BoardingPath.actor(b,b.extract())),.0001);
                continue;
            }
            assertEquals(Stage.SEIZE,b.stage(b.wrench()));
            assertEquals(Stage.ABSORB,b.stage(b.release()));
            assertEquals(Stage.ENTER,b.stage(b.extract()));
            assertEquals(0,b.enter(b.extract()));
            assertEquals(1,b.draw(b.extract()));
            assertEquals(0,b.tissue(b.complete()));
            float old=0;
            for(float t=b.wrench();t<b.extract();t+=.125f){
                var feet=BoardingPath.driver(b,b.seat(),t);
                assertTrue(feet.y<b.port().y-.5);
                assertTrue(feet.subtract(b.port()).horizontalDistance()<(b.air()?.49:.22));
                assertTrue(b.draw(t)>=old);
                assertEquals(0,b.enter(t));
                old=b.draw(t);
            }
        }
    }
    @Test void rotatedTankCarriesHingeGripAndDriverWithIt(){
        for(float a=-180;a<=180;a+=15)for(int side:new int[]{-1,1}){
            var base=body("tank",3*side,0,.8,0);
            var turned=body("tank",3*side,0,.8,a);
            for(int k=-4;k<=base.complete()-base.impact();k++){
                int t=base.impact()+k,u=turned.impact()+k;
                float radians=(float)Math.toRadians(a);
                assertTrue(BoardingPath.catchBar(base,t).yRot(radians).distanceTo(BoardingPath.catchBar(turned,u))<.001);
                // Past the turret ring the target is the fixed hull seat, not a point on the turret.
                var root=BoardingPath.actor(base,t).yRot(radians);
                float inside=ease(TankHatch.descent(base,t),.735f,1);
                var fixedSeat=turned.seat().subtract(base.seat().yRot(radians)).scale(inside);
                assertTrue(root.add(fixedSeat).distanceTo(BoardingPath.actor(turned,u))<.001);
                assertEquals(turned.seat(),BoardingPath.driver(turned,turned.seat(),u));
            }
        }
    }
    @Test void everyAbsorptionHasDistinctContactBeatsAtFullSpeed(){
        assertEquals(55,body("tank",-3,0,0,0).complete());
        assertEquals(56,body("tank", 3,0,0,0).complete());
        assertEquals(43,airAt(-3,0,2).complete());
        assertEquals(45,airAt( 3,0,2).complete());
        assertEquals(61,airAt(-1.3,1,-5).complete());
        assertEquals(63,airAt( 1.3,1,-5).complete());
        for(var original:cases())if(original.absorbs()){
            assertEquals(3,original.stop()-original.impact());
            assertTrue(original.complete()<=66,original::toString);
            assertTrue(original.open(original.impact())<.10);
            assertTrue(original.open(original.stop())>=1);
            assertEquals(original.tank()?0:1,original.open(original.release()),.002);
            for(boolean boost:new boolean[]{false,true}){
                var b=original;
                var seen=EnumSet.noneOf(Stage.class);
                int paid=-1,closed=-1;
                for(int t=0;t<=original.complete();t++){
                    long now=original.began()+t;
                    if(boost)b=b.press(now);
                    int p=b.tick(now);
                    seen.add(b.stage(p));
                    if(p>=b.extract()&&paid<0)paid=t;
                    if(p==b.complete()){closed=t;break;}
                }
                assertTrue(seen.containsAll(EnumSet.of(Stage.CATCH,Stage.CROSS,
                    b.tank()?Stage.PRY:Stage.SEIZE,Stage.BREAK,Stage.ABSORB,Stage.ENTER)),b::toString);
                assertEquals(b.tank()?3:10,closed-paid,"last protected ticks before taking control");
                assertEquals(b.complete(),closed);
            }
        }
    }
    @Test void latestAcceptedStrikesStillLeaveTheSeatLockedUntilEntry(){
        for(var original:cases())if(original.absorbs()){
            long press=original.began()+(original.tank()?original.firstPull():original.impact()-2);
            var first=original.press(press);
            assertNotSame(original,first);
            long pull=original.began()+(original.tank()?original.impact()-2:original.wrench()+1);
            var b=first.press(pull);
            assertNotSame(first,b);
            assertSame(b,b.press(pull+1));
            long drain=b.began()+b.extract();
            assertEquals(Stage.ABSORB,b.stage(b.tick(drain-1)));
            assertEquals(b.tank()?Stage.ABSORB:Stage.ENTER,b.stage(b.tick(drain)));
            assertEquals(b.tank()?1:0,b.enter(b.tick(drain)),.02);
            long handoff=drain+(b.tank()?3:10);
            assertEquals(b.complete()-1,b.tick(handoff-1));
            assertEquals(b.complete(),b.tick(handoff));
            assertEquals(0,b.open(b.tick(handoff)));
        }
    }
    @Test void eachEffortLoadsAnExistingContactAtNormalSpeed(){
        for(var b:cases())if(b.tank()){
            assertEquals(7,b.secondPull()-b.firstPull());
            assertEquals(9,b.impact()-b.secondPull());
            var pressed=b.press(b.began()+b.approach()).press(b.began()+b.secondPull()-2);
            assertTrue(pressed.open(b.firstPull())>b.open(b.firstPull()));
            assertTrue(pressed.open(b.secondPull())>b.open(b.secondPull()));
            assertTrue(pressed.open(b.impact()+1)<.4f,"the panel first has to overcome resistance");
            assertTrue(pressed.open(b.impact()+2)>.64f,"the free lid gains angular velocity");
            for(int t=0;t<b.complete();t++){
                assertEquals(b.stage(t),pressed.stage(pressed.time(b.began()+t,0)));
                if(t<b.impact())assertTrue(pressed.open(t)<.10f);
            }
            assertTrue(b.entryStart()>b.stop()+1);
            assertEquals(0,b.open(b.complete()));
        }
    }

    @Test void twoResistedPullsBeforeTheHingeLetsGoThenCloseOnceBelowTheRim(){
        for(var b:cases())if(b.tank()){
            assertTrue(b.open(b.firstPull())>.04f);
            assertTrue(b.open(b.secondPull())>b.open(b.firstPull()));
            for(int t:new int[]{b.firstPull(),b.secondPull()}){
                assertTrue(b.open(t+2.55f)<.015f);
                assertTrue(BoardingPath.actor(b,t).y>BoardingPath.actor(b,t-2).y+.063);
            }
            for(float t=0;t<b.impact();t+=.125f)assertTrue(b.open(t)<.10);
            for(float t=b.wrench();t<b.release();t+=.125f){
                if(b.open(t)<.75f)assertTrue(BoardingPath.actor(b,t).y+1.70<b.port().y);
            }
            assertTrue(b.open(b.stop())>1&&b.open(b.stop()+1.2f)<.99);
            assertEquals(0,b.open(b.release()),.001);
        }
    }
    @Test void tankEntryIsFeetFirstAndAllTurningIsBelowTheRoofBeforeTheLidCloses(){
        for(var b:cases())if(b.tank()){
            var prev=BoardingPath.actor(b,b.stop()+.5f);
            for(float t=b.stop()+.625f;t<=b.entryStart()+8;t+=.125f){
                var at=BoardingPath.actor(b,t);
                assertTrue(at.y<=prev.y+.0001,"the rider rose off the roof");
                assertTrue(prev.y-at.y<.065,"too fast through the ring");
                if(at.y<b.port().y-.76)assertTrue(at.subtract(b.port()).horizontalDistance()<.067);
                prev=at;
            }
            assertTrue(prev.y+1.8<b.port().y);
        }
    }
    @Test void thrownDriversClearThePlayerAndKeepMovingToTheExit(){
        for(var b:cases())if(!b.absorbs()){
            var last=BoardingPath.driver(b,b.seat(),b.release());
            for(float t=b.wrench();t<=b.extract();t+=.125f){
                var at=BoardingPath.driver(b,b.seat(),t);
                assertTrue(at.distanceTo(BoardingPath.actor(b,t))>.67,"body overlap "+b.route()+" t="+t);
                if(t>b.release())assertTrue((at.x-last.x)*b.side()>.002,"throw stalled "+b.route()+" t="+t);
                last=at;
            }
            assertEquals(b.cab()?2.75:2.95,Math.abs(last.x),.0001);
            assertEquals(b.cab()?.48:1.06,last.y,.0001);
            assertEquals(b.port().z+.66,last.z,.0001);
            assertTrue(b.open(b.extract())>.99,"door closed on the passenger");
        }
    }
    @Test void pairedPathsAreContinuousAndHaveExactEndpoints(){
        for(var b:cases()){
            assertEquals(0,b.start().distanceTo(BoardingPath.actor(b,0)),1e-6,b::toString);
            assertEquals(0,b.seat().distanceTo(BoardingPath.actor(b,b.complete())),1e-6,b::toString);
            assertEquals(0,b.seat().distanceTo(BoardingPath.driver(b,b.seat(),0)),1e-6,b::toString);
            var prev=b.start();var last=b.seat();
            for(int q=1;q<=b.complete()*32;q++){
                float t=q/32f;
                var next=BoardingPath.actor(b,t);var driver=BoardingPath.driver(b,b.seat(),t);
                assertTrue(next.distanceTo(prev)<.17,b.route()+" actor discontinuity at "+t);
                assertTrue(driver.distanceTo(last)<.17,b.route()+" driver discontinuity at "+t);
                assertTrue(Float.isFinite(BoardingPath.yaw(b,t,true)));
                assertTrue(b.open(t)>=0&&b.open(t)<=1.08f);
                prev=next;last=driver;
            }
            assertEquals(0,b.open(b.approach()));
            assertTrue(b.open(b.wrench())>.95f);
            assertEquals(0,b.open(b.complete()));
            assertTrue(b.approach()<b.impact()&&b.impact()<b.wrench()&&b.wrench()<b.release()&&b.release()<b.extract());
        }
    }
    @Test void twoAcceptedStrokesChangeEffortWithoutSkippingAnyTickOrFrame(){
        for(var original:cases()){
            var b=original;
            assertSame(b,b.press(99));
            assertSame(b,b.press(900));
            int accepted=0,previous=0,done=-1;
            for(int n=0;n<=original.complete();n++){
                long now=100+n;
                var next=b.press(now);
                assertEquals(b.tick(now),next.tick(now),"No time discontinuity on a press");
                if(next!=b)accepted++;
                b=next;
                assertSame(b,b.press(now));
                int t=b.tick(now);
                assertEquals(n,t,b::toString);
                if(n>0)assertEquals(1,t-previous);
                for(float part:new float[]{.125f,.5f,.82f})
                    assertEquals(Math.min(b.complete(),n+part),b.time(now,part),1E-5);
                previous=t;
                if(t>=b.complete()){done=n;break;}
            }
            assertEquals(2,accepted);
            assertEquals(original.complete(),done,b::toString);
            assertEquals(1,b.firstEffort(done));
            assertEquals(1,b.secondEffort(done));
            assertEquals(b,VehicleBoarding.read(b.write()));
        }
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(VehicleBoardingPayload.Command.class)
    void commandIsOneButtonOneMountAndOneEpochWithoutCoordinatesOrAuthority(VehicleBoardingPayload.Command button){
        boolean pull=button==VehicleBoardingPayload.Command.PULL;
        var payload=new VehicleBoardingPayload(new UUID(121,655),Long.MAX_VALUE-2,button,pull?71:0);
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{
            VehicleBoardingPayload.STREAM_CODEC.encode(buf,payload);
            assertEquals(pull?26:25,buf.readableBytes());
            assertEquals(payload,VehicleBoardingPayload.STREAM_CODEC.decode(buf));
            assertEquals(0,buf.readableBytes());
            assertFalse(payload.handle(null));
        }finally{buf.release();}
    }
}
