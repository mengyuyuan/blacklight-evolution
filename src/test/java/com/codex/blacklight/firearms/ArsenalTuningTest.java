package com.codex.blacklight.firearms;

import com.codex.blacklight.military.vehicle.VehicleWeaponDefinition;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArsenalTuningTest {
    @Test void actualHandAndMountProfilesHaveSeparateReachAndOutput() {
        var all=java.util.stream.Stream.concat(WeaponCatalog.ALL.stream(),
                VehicleWeaponDefinition.ALL.stream().map(VehicleWeaponDefinition::weapon)).toList();
        assertArrayEquals(new double[]{160,128,192,96,192,224,160,80,192,192,224,256,160,256,256,256},
                all.stream().mapToDouble(WeaponDefinition::range).toArray());
        assertArrayEquals(new double[]{9,7,11,24,42,52,48,0,17,42,56,82,9,60,12,30},
                all.stream().mapToDouble(WeaponDefinition::damage).toArray());
        for(int id=0;id<all.size();id++)assertEquals(id,GunplayEffects.weapon(all.get(id)));
    }

    @Test void everyLauncherCanReachItsRangeBeforeExpiryEvenWithNativeAirDrag() {
        Vec3 start=new Vec3(2,30,2);
        for(var w:WeaponCatalog.ALL) {
            if(w.kind()==WeaponDefinition.Kind.BULLET)continue;
            Vec3 target=start.add(w.range()*.6,0,w.range()*.8);
            for(var motion:new Vec3[]{Vec3.ZERO,new Vec3(-.067,.012,-.08)}){
                boolean arc=OrdnanceTuning.curved(w.kind());
                float speed=OrdnanceTuning.speed(w.kind());
                assertTrue(speed>0&&speed<3.9,w.id());
                var shot=FirearmBallistics.solve(start,target,motion,speed,arc);
                assertNotNull(shot,w.id());
                assertTrue(shot.ticks()<100,w.id());
                Vec3 at=start,velocity=OrdnanceTuning.launch(start,target,motion,w.kind()).scale(speed);
                for(int t=0;t<shot.ticks();t++){
                    at=at.add(velocity.scale(Math.min(1,shot.ticks()-t)));
                    velocity=velocity.scale(.99).add(0,arc?-.03:0,0);
                }
                assertTrue(at.distanceTo(target.add(motion.scale(shot.ticks())))<.025,w.id());
            }
        }
    }

    @Test void sphereCapStopsAtTheExactBoundaryIncludingDiagonalAndTurnedShots(){
        Vec3 offset=new Vec3(80,0,59),step=new Vec3(.4,0,3.8);
        double fraction=OrdnanceTuning.remaining(offset,step,100);
        assertTrue(fraction>0&&fraction<1);
        assertEquals(100,offset.add(step.scale(fraction)).length(),1e-9);
        assertEquals(0,OrdnanceTuning.remaining(new Vec3(100,0,0),step,100));
        assertEquals(1,OrdnanceTuning.remaining(offset,step.scale(-1),100));
        assertEquals(0,OrdnanceTuning.remaining(Vec3.ZERO,new Vec3(Double.NaN,1,0),100));
        assertEquals(0,OrdnanceTuning.remaining(Vec3.ZERO,step,Double.POSITIVE_INFINITY));
    }

    @Test void exactJointCountsOnlyOnEntryAndTheLastShortenedSegmentExpires(){
        var box=new net.minecraft.world.phys.AABB(-.75,-.75,221.25,.75,.75,222.75);
        var entry=new Vec3(0,0,221.25);
        assertTrue(OrdnanceTuning.entersAtStart(box,entry,entry.add(0,0,3.75)));
        assertFalse(OrdnanceTuning.entersAtStart(box,entry,entry.add(0,0,-3.75)));
        assertFalse(OrdnanceTuning.entersAtStart(box,entry,entry.add(1,0,0)));
        assertFalse(OrdnanceTuning.entersAtStart(box,entry.add(0,0,.01),entry.add(0,0,3.75)));
        assertFalse(OrdnanceTuning.entersAtStart(box,entry.add(1,0,0),entry.add(1,0,3.75)));
        var far=new Vec3(12_558_541.5,64,8_355_484.5);
        assertTrue(OrdnanceTuning.reachedLimit(far,far.add(0,0,256),256));
        assertFalse(OrdnanceTuning.reachedLimit(far,far.add(0,0,255.999),256));
    }

    @Test void heatAndPressureCrossEveryOuterDistanceExactlyOnce(){
        assertEquals(5,ThermobaricWave.front(0));
        assertEquals(15,ThermobaricWave.front(10));
        assertEquals(15,ThermobaricWave.front(11));
        assertTrue(ThermobaricWave.heat(6)>ThermobaricWave.heat(14));
        assertEquals(0,ThermobaricWave.heat(16));
        for(int i=0;i<=320;i++){
            double distance=i/20D;
            int hits=0;
            for(int t=1;t<=12;t++)if(ThermobaricWave.crosses(distance,t-1,t))hits++;
            assertEquals(distance>5&&distance<=15?1:0,hits);
        }
    }
}
