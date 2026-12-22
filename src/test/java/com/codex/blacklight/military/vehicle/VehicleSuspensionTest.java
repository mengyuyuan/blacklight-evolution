package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.FramePose;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.Profile;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.State;
import java.util.Arrays;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleSuspensionTest {
    private static final VehicleSuspension.Layout TRUCK=new VehicleSuspension.Layout(false,1.2,2.48,-1.45,-2.71);
    private static FramePose pose(State state,VehicleSuspension s,double t,double y,double z){
        return state.step(Profile.forChassis("truck"),t,new Vec3(0,y,z),0,0,0,false,0,.28,0,0,s);
    }
    @Test void aFlatSupportCancelsVanillaHullStepsWithoutFalseBounceOrBrake(){
        var s=new VehicleSuspension(TRUCK);
        var state=new State();
        double[] ground={101,101,101,101,101,101};
        for(int i=0;i<120;i++){
            double y=i>=35&&i<58?102:101;
            s.fit(ground,ground,1,y);
            var p=pose(state,s,i/3.,y,.09*i);
            assertEquals(101,p.visualYOffset()+y,1e-8);
            assertTrue(Math.abs(p.heaveBlocks())<.003);
            assertEquals(0,p.rollDeg(),1e-8);
            assertSame(p,pose(state,s,i/3.,y,.09*i),"shadow draw");
            assertEquals(0,state.consumeDropBurst());
            assertEquals(0,state.brakeLoad(),.0001);
        }
    }
    @Test void pitchRollAndCommonOffsetReconstructAPlanarRoadAtAllSixWheels(){
        var s=new VehicleSuspension(TRUCK);
        var heights=new double[6];
        for(int side=0;side<2;side++)for(int i=0;i<3;i++)
            heights[side*3+i]=73.5+.118*TRUCK.station(i)+(side==0?-.16:.16);
        s.fit(heights,heights,.5,74);
        assertEquals(73.5,s.origin(),1e-9);
        assertTrue(s.pitch()<0&&s.roll()>0);
        assertFalse(s.active());
        double a=Math.toRadians(s.pitch()),b=Math.toRadians(s.roll());
        for(int i=0;i<6;i++){
            double h=s.origin()-Math.sin(a)*TRUCK.station(i%3)+(i<3?-1:1)*TRUCK.halfTrack()*Math.sin(b)*Math.cos(a);
            assertEquals(heights[i],h,1e-8);
        }
    }
    @Test void tandemIsIndependentMirroredAndBounded(){
        var s=new VehicleSuspension(TRUCK);
        double[] one={0,.5,0,0,0,0};
        s.fit(one,one,1,.5);
        assertTrue(s.active());
        double compression=s.travel(false,1);
        assertTrue(compression>.12&&compression<=.245);
        assertTrue(s.travel(false,2)<0&&s.travel(true,1)<0);
        double roll=s.roll();
        double[] other={0,0,0,0,.5,0};
        s.fit(one,other,1,.5);
        assertEquals(compression,s.travel(true,1),1e-8);
        assertEquals(-roll,s.roll(),1e-8);
        other[1]=Double.NaN;
        s.fit(one,other,1,.5);
        assertFalse(s.active());
        assertEquals(.5,s.origin());
        assertThrows(IllegalArgumentException.class,()->s.fit(new double[2],one,0,.5));
        assertThrows(IllegalArgumentException.class,()->new VehicleSuspension.Layout(true,1,0,-1));
        assertThrows(IllegalArgumentException.class,()->new VehicleSuspension.Layout(false,1,0,0));
    }
    @Test void halfSlabBetweenStationsTensionsTheChainAndClearsOnReuse(){
        for(String id:new String[]{"tank","apc"}){
            var model=new MilitaryVehicleModel(id);
            var l=model.runningGear();
            var s=new VehicleSuspension(l);
            var road=new double[2*l.beltSamples()];
            var ground=new double[2*l.size()];
            int mid=4*(l.size()/2-1)+2;
            road[mid]=.5;
            for(int j=1;j<=3;j++)road[mid+j]=road[mid-j]=.5-.125*j;
            for(int i=0;i<l.size();i++)ground[i]=road[4*i];
            s.fit(ground,ground,1,.5,road,road);
            assertTrue(s.hasContour());
            assertTrue(s.lower(false,mid)>.15);
            assertTrue(s.lower(false,mid)>s.lower(true,mid)+.12);
            for(int i=0;i<l.size();i++){
                assertEquals(s.travel(false,i),s.lower(false,i*4),1e-9);
                assertEquals(s.travel(true,i),s.lower(true,i*4),1e-9);
            }
            for(int i=1;i<l.beltSamples();i++)
                assertTrue(Math.abs(s.lower(false,i)-s.lower(false,i-1))<=.124);
            var track=model.root().getChild("body").getChild("track_left");
            int count=id.equals("tank")?52:46;
            model.pose(0,0,0);
            float defaultY=track.getChild("track_left_tread_0").y;
            boolean tilted=false;
            for(int step=-15;step<=15;step++){
                model.pose(0,0,step*.037,step*.037,0,.53,.18,s);
                for(int i=0;i<count;i++){
                    var a=track.getChild("track_left_tread_"+i);
                    var b=track.getChild("track_left_tread_"+((i+1)%count));
                    double gap=Math.hypot(a.y-b.y,a.z-b.z)/model.treadPitch();
                    assertTrue(gap>.96&&gap<1.16,"chain chord "+gap);
                    assertTrue(Float.isFinite(a.xRot)&&a.zScale>=1&&a.zScale<1.27);
                    tilted|=a.zScale>1.01;
                }
            }
            assertTrue(tilted);
            Arrays.fill(ground,0);
            Arrays.fill(road,0);
            s.fit(ground,ground,1,0,road,road);
            assertFalse(s.hasContour());
            model.pose(0,0,0);
            assertEquals(defaultY,track.getChild("track_left_tread_0").y,1e-5);
            for(int i=0;i<count;i++)assertEquals(1,track.getChild("track_left_tread_"+i).zScale);
        }
    }

    @Test void coalescedPacketsAreNotBrakingAndARealStopDivesThenRecovers(){
        for(int fps:new int[]{20,60,120,144}){
            var state=new State();
            var s=new VehicleSuspension(TRUCK);
            double maxBrake=0,maxDive=0,back=0,tilt=0;
            double[] z=new double[92];
            for(int i=1;i<z.length;i++){
                double factor=i==19||i==24?0:i==20||i==25?2:i<=32?1:i<36?(36-i)/4.:i>62?-1:0;
                z[i]=z[i-1]+.28*factor;
            }
            for(int n=0;n<=fps*4;n++){
                double t=20.*n/fps;
                int i=(int)t;
                state.observe(i,new Vec3(0,0,z[i]),0);
                double at=z[i]+(z[i+1]-z[i])*(t-i);
                var p=pose(state,s,t,0,at);
                if(t>=16&&t<33){
                    assertEquals(0,state.brakeLoad(),1e-5);
                    assertEquals(1,p.speedFraction(),.003);
                    tilt=Math.max(tilt,Math.abs(p.pitchDeg()));
                }
                if(t>33&&t<45){
                    maxBrake=Math.max(maxBrake,state.brakeLoad());
                    maxDive=Math.max(maxDive,p.pitchDeg());
                }
                if(t>55&&t<=62)assertEquals(0,p.pitchDeg(),.06);
                if(t>=67)back=Math.min(back,state.sideSpeed(Profile.forChassis("truck"),true));
            }
            assertTrue(tilt<.14,"steady pitch "+fps+" "+tilt);
            assertTrue(maxBrake>.55&&maxDive>2.4,"load "+fps+" "+maxBrake+" "+maxDive);
            assertTrue(back<-.24);
        }
    }
    @Test void syncedVelocityWinsOverLateLocationsAndKeepsTheDirectionOfReverse(){
        var state=new State();
        var profile=Profile.forChassis("truck");
        var ground=new VehicleSuspension(TRUCK);
        for(int tick=0;tick<95;tick++){
            // An extreme packet cadence, with three position packets bunched together.
            var pos=new Vec3(.28*3*(tick/3),0,0);
            var velocity=new Vec3(tick<48?.28:tick<66?0:-.16,0,0);
            state.observe(tick,pos,90,velocity);
            for(int n=0;n<4;n++){
                var p=state.step(profile,tick+n*.25,pos,90,0,0,false,0,.28,0,0,ground);
                if(tick>17&&tick<48){
                    assertEquals(0,state.brakeLoad(),.0001);
                    assertEquals(1,p.speedFraction(),.002);
                    assertTrue(Math.abs(p.pitchDeg())<.1);
                }
            }
            if(tick==49)assertTrue(state.brakeLoad()>.5);
            if(tick>=76)assertEquals(-.16,state.sideSpeed(profile,false),.001);
        }
    }

    @Test void oneImpactAfterDescentAndNeverAnotherOnShadowPassOrTeleport(){
        var state=new State();
        var s=new VehicleSuspension(TRUCK);
        int events=0;
        for(int i=0;i<60;i++){
            double y=Math.max(0,1-Math.max(i-3,0)*.115);
            s.flat(y);
            pose(state,s,i*.5,y,0);
            if(state.consumeDropBurst()>.3){
                assertTrue(i>=12);
                events++;
            }
            pose(state,s,i*.5,y,0);
            assertEquals(0,state.consumeDropBurst());
        }
        assertEquals(1,events);
        s.flat(80);
        pose(state,s,31,80,40);
        assertEquals(0,state.consumeDropBurst());
        assertEquals(0,state.brakeLoad());
    }
    @Test void turretRecoilTransfersAfterBreechAndReturnsWithoutForcingTheOtherAxis(){
        var first=VehicleFeedbackMotion.sample("tank_ap",.22,-1,90,-1,0,Vec3.ZERO);
        var full=VehicleFeedbackMotion.sample("tank_ap",2,-1,90,-1,0,Vec3.ZERO);
        var aft=VehicleFeedbackMotion.sample("tank_ap",2,-1,180,-1,0,Vec3.ZERO);
        var rebound=VehicleFeedbackMotion.sample("tank_ap",8,-1,90,-1,0,Vec3.ZERO);
        assertTrue(first.primaryRecoil()>0);
        assertEquals(0,first.roll(),1e-7);
        assertTrue(full.roll()>1&&full.heave()<-.02);
        assertEquals(0,full.pitch(),1e-7);
        assertEquals(full.roll(),aft.pitch(),1e-6);
        assertTrue(rebound.roll()<0&&rebound.primaryRecoil()<.09);
        assertEquals(0,VehicleFeedbackMotion.gunLoad(18));
    }
}
