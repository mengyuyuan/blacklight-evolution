package com.codex.blacklight.infection;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvolutionNumbersTest {
    static final EvolutionTraits TEN = new EvolutionTraits(10,10,10,10,10,10,10,10,10,10,10,10);
    private static final double EPS = 1e-7;

    @Test void everyTenPointsUseTheSameUnits() {
        var gain = new EvolutionGain(0,0,0,0,0,TEN);
        assertEquals(20,gain.totalHealth(),EPS);
        assertEquals(2,gain.totalAttack(),EPS);
        assertEquals(1,gain.totalArmor(),EPS);
        assertEquals(.5,gain.totalRegen(),EPS);
        assertEquals(.03,TEN.speedBonus(),EPS);
        assertEquals(.05,TEN.burstBonus(),EPS);
        assertEquals(.05,TEN.resistanceBonus(),EPS);
        assertEquals(.05,TEN.metabolismBonus(),EPS);
        assertEquals(2,TEN.perceptionBonus(),EPS);
        assertEquals(.03,TEN.reflexBonus(),EPS);
        assertEquals(.05,TEN.adaptationBonus(),EPS);
        assertEquals(.05,TEN.potentialBonus(),EPS);
    }

    @Test void tenThousandEqualMealsAndNoSecondConversionOfTraits() {
        var donor = new EvolutionGain(100,10,5,4,2,TEN);
        var gain = EvolutionStats.inherit(donor);
        assertEquals(5,gain.health(),EPS);
        assertEquals(.3,gain.attack(),EPS);
        assertEquals(.1,gain.armor(),EPS);
        assertEquals(.08,gain.toughness(),EPS);
        assertEquals(.06,gain.regen(),EPS);
        assertEquals(TEN.scale(.03),gain.traits());
        assertEquals(5.6,gain.totalHealth(),EPS);
        assertEquals(.36,gain.totalAttack(),EPS);
        var total = EvolutionGain.EMPTY;
        for (int i = 1; i <= 10000; i++) {
            total = total.plus(gain);
            if (i==1 || i==10 || i==100 || i==1000 || i==10000) {
                assertEquals(5*i,total.health(),EPS);
                assertEquals(.3*i,total.attack(),EPS);
                assertEquals(5.6*i,total.totalHealth(),EPS);
                total = EvolutionGain.read(total.write());
            }
        }
        assertEquals(50000,total.health(),EPS);
        assertEquals(3000,total.attack(),EPS);
    }

    @Test void competingHostsReceiveOneQuarterOfLifeAndKeepTheNormalOtherRates() {
        var donor = new EvolutionGain(100,10,5,4,2,TEN);
        var normal = EvolutionStats.inherit(donor);
        var captured = EvolutionStats.inherit(donor,true);
        assertEquals(5,normal.health(),EPS);
        assertEquals(25,captured.health(),EPS);
        assertEquals(150,captured.scale(6).health(),EPS);
        assertEquals(normal.plus(new EvolutionGain(20,0,0,0,0,EvolutionTraits.EMPTY)),captured);
    }

    @Test void naturalGrowthDoesNotBillTheSameVolumeTwice() {
        for(long age:new long[]{48000,216000,504000,1440000,14400000}) {
            double ordinary=Math.pow(TissueEvolution.desiredScale(age),3);
            var natural=EvolutionStats.of(age,-1,ordinary,EvolutionGain.EMPTY,TissueInheritance.EMPTY,null,0);
            assertEquals(1,natural.cost(),EPS);
            var heavier=EvolutionStats.of(age,-1,ordinary*2,EvolutionGain.EMPTY,TissueInheritance.EMPTY,null,0);
            assertEquals(1.8,heavier.cost(),EPS);
        }
        assertEquals(8,EvolutionTuning.mass(10000,2),EPS);
    }

    @Test void stageBoundariesAndEternalCyclesOnlyAffectStartingValues() {
        long[] ages = {0,6000,12000,24000,48000,144000,480000,1440000,2879999,2880000,4320000};
        double[] hp = {1,1.15,1.30,1.6,2,3,5,9,9,9.5,10};
        double[] attack = {1,1.1,1.2,1.35,1.5,2,3,5,5,5.25,5.5};
        var meal = new EvolutionGain(5,.3,0,0,0,EvolutionTraits.EMPTY);
        for (int i=0;i<ages.length;i++) {
            var stats = EvolutionStats.of(ages[i],-1,1,meal,TissueInheritance.EMPTY,null,0);
            assertEquals(Math.min(7,i),stats.stage());
            if(i>0 && i<=7) assertEquals(i-1,EvolutionTuning.stage(ages[i]-1));
            assertEquals(hp[i],stats.healthFactor(),EPS);
            assertEquals(attack[i],stats.attackFactor(),EPS);
            assertEquals(5,stats.health(),EPS);
            assertEquals(.3,stats.attack(),EPS);
        }
        assertTrue(Double.isFinite(EvolutionTuning.ageBonus(Long.MAX_VALUE,true)));
    }

    @Test void branchesTradeOffSpeedPowerAndUpkeep() {
        double[][] expected = {{1,1,1,1,2,1,1},{.8,.9,1.45,1.35,0,.9,1.2},{1.6,1.4,.75,.8,8,1.2,1.6}};
        for(int i=0;i<3;i++) {
            var s=EvolutionStats.of(0,i,1,EvolutionGain.EMPTY,TissueInheritance.EMPTY,null,0);
            assertArrayEquals(expected[i],new double[]{s.healthFactor(),s.attackFactor(),s.speed(),s.cadence(),s.armor(),s.healing(),s.cost()},EPS);
            assertEquals(Math.round(100/s.cadence()),s.recover(100));
        }
        assertEquals(0,EvolutionStats.EMPTY.armor(),EPS);
    }

    @Test void fittedVolumeControlsStrengthPoiseAndNutrition() {
        double[] sizes={.5,1,2,5,10};
        double[] strength={.7,1,1.5,2.5,4};
        double[] food={.6,1,1.8,4,8};
        var genes = new TissueInheritance(Map.of(TissueCore.MUSCLE,
                new TissueInheritance.Organ(100,0,0,0,0,0)),1,1,false,null,1);
        for(int i=0;i<sizes.length;i++) {
            var s=EvolutionStats.of(12000,-1,sizes[i],EvolutionGain.EMPTY,genes,null,0);
            assertEquals(10*strength[i],s.traits().strength(),EPS);
            assertEquals(sizes[i],s.resistance(),EPS);
            assertEquals(20/sizes[i],s.stagger(20),EPS);
            assertEquals(food[i],s.cost(),EPS);
        }
        assertEquals(1.25,EvolutionTuning.mass(1.5,0),EPS);
    }

    @Test void everyOrganContributesOnlyAfterIntegration() {
        var roles = new HashSet<Integer>();
        for (var core : TissueCore.values()) {
            roles.add(EvolutionStats.role(core));
            var active = new TissueInheritance(Map.of(core,new TissueInheritance.Organ(
                    100,0,0,0,0,0,-1,OrganQuality.MUTATED)),1,1,false,null,1);
            var s = EvolutionStats.of(72000,-1,1,EvolutionGain.EMPTY,active,null,0);
            assertNotEquals(EvolutionTraits.EMPTY,s.traits());
            assertTrue(s.mutated());
            var pending = new TissueInheritance(Map.of(core,new TissueInheritance.Organ(
                    0,100,1,1,0,0,-1,OrganQuality.MUTATED)),1,1,false,null,1);
            var waiting = EvolutionStats.of(72000,-1,1,EvolutionGain.EMPTY,pending,null,0);
            assertEquals(EvolutionTraits.EMPTY,waiting.traits());
            assertFalse(waiting.mutated());
        }
        assertEquals(12,roles.size());
    }

    @Test void legacyCorruptAndVeryLargeData() {
        var old = new CompoundTag();
        assertEquals(EvolutionGain.EMPTY,EvolutionGain.read(old));
        old.putDouble("health",Double.NaN);
        old.putDouble("regen",Double.POSITIVE_INFINITY);
        old.putDouble("armor",-1);
        old.putDouble("attack",5e16);
        var gain=EvolutionGain.read(old);
        assertEquals(0,gain.health());
        assertEquals(0,gain.armor());
        assertEquals(0,gain.regen());
        assertEquals(1.5e15,EvolutionStats.inherit(gain).attack(),1);
        assertEquals(gain,EvolutionGain.read(gain.write()));
        var view=new EvolutionView(7,6,TEN,2e8,7,5_000_000L);
        assertEquals(view,EvolutionView.read(view.write()));
        assertNull(EvolutionView.read(new CompoundTag()));
    }
}
