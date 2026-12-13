package com.codex.blacklight.infection;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.OrganQuality.*;
import static com.codex.blacklight.infection.TissueCore.*;

class OrganQualityTest {
    private static final long AGE=72_000;
    private static final TissueInheritance.Rules RULES=TissueInheritance.Rules.DEFAULT;
    private static final TissueInheritance EMPTY=TissueInheritance.EMPTY;

    private static long seed(TissueCore core,OrganQuality wanted){
        for(long n=0;n<100_000;n++)if(forSeed(n,core)==wanted)return n;
        throw new AssertionError(core+" never rolled "+wanted);
    }
    private static TissueInheritance transfer(TissueInheritance self,TissueCore own,long selfSeed,
            TissueInheritance donor,TissueCore foreign,long donorSeed,int operation){
        return self.inherit(new UUID(321,operation),donor,selfSeed,AGE,donorSeed,AGE,RULES,1,own,foreign,"minecraft:goat");
    }
    private static TissueInheritance restored(TissueInheritance g){
        return TissueInheritanceCodec.read(TissueInheritanceCodec.write(g));
    }

    @Test void sevenGradesUseExactBoundariesAndSeparateLegacyHarvestRanks(){
        int[] count=new int[7];
        for(int i=0;i<10_000;i++)count[OrganQuality.select(i/10_000D).ordinal()]++;
        assertArrayEquals(new int[]{1500,5500,2000,700,250,45,5},count);
        double[] expected={.6,1,1.3,1.7,2.2,3.5,5};
        for(int i=0;i<7;i++){
            assertEquals(expected[i],fromIndex(i).multiplier());
            assertFalse(fromIndex(i).label().isBlank());
        }
        assertEquals(COMMON,fromIndex(-1));
        assertEquals(COMMON,fromIndex(7));
        assertEquals(0,TissueCore.quality(71_999));
        assertEquals(3,TissueCore.quality(816_000));
    }

    @Test void allCatalogueOrgansReceiveDeterministicNativeAndTransmissibleGrades(){
        assertEquals(72,TissueOrganCatalog.ALL.size());
        for(var entry:TissueOrganCatalog.ALL){
            var core=entry.runtime();
            assertNotNull(core);
            var own=core==MUSCLE?CARAPACE:MUSCLE;
            for(var grade:OrganQuality.values()){
                long seed=seed(core,grade);
                assertSame(grade,EMPTY.quality(core,core,seed));
                assertEquals(0,EMPTY.power(core,core,seed,11_999));
                assertEquals(grade.multiplier(),EMPTY.power(core,core,seed,AGE),1e-9);
                var pending=transfer(EMPTY,own,18,EMPTY,core,seed,1);
                assertEquals(35,pending.organ(core).pending(),1e-9);
                assertEquals(0,pending.power(core,own,18,AGE));
                var half=pending.digest(1800,true,18,AGE,RULES,own);
                assertEquals(0,half.power(core,own,18,AGE));
                var result=half.digest(1800,true,18,AGE,RULES,own);
                assertSame(grade,result.quality(core,own,18));
                assertEquals(.35*grade.multiplier(),result.power(core,own,18,AGE),1e-9);
            }
        }
    }

    @Test void ecologicalBudsUseTheSameSeedWithoutMintingMeals(){
        for(var grade:OrganQuality.values()){
            long seed=seed(GIZZARD,grade);
            var memory=new net.minecraft.nbt.CompoundTag();
            TissueNiche.record(memory,TissueNiche.Path.FORAGE,100);
            var bud=TissueNiche.develop(memory,EMPTY,MUSCLE,seed,12_000,8,true);
            assertEquals(GIZZARD,bud.bud());
            var young=restored(bud.genes());
            assertSame(grade,young.organ(GIZZARD).quality());
            assertEquals(0,young.power(GIZZARD,MUSCLE,seed,12_000));
            var integrated=young.digest(3600,true,seed,15_600,RULES,MUSCLE);
            assertEquals(.55*grade.multiplier(),integrated.power(GIZZARD,MUSCLE,seed,15_600),1e-9);
            assertEquals(0,integrated.meals());
            assertEquals(0,integrated.acquiredOrgans());
            assertTrue(integrated.sources().isEmpty());
        }
    }

    @Test void sameCoreUpgradesOnlyAfterFullIntegrationAndNeverDowngrades(){
        long self=seed(BLADE,DAMAGED);
        long top=seed(BLADE,MUTATED);
        var inProgress=transfer(EMPTY,BLADE,self,EMPTY,BLADE,top,1);
        assertEquals(.6,inProgress.power(BLADE,BLADE,self,AGE),1e-9);
        var last=restored(inProgress.digest(3599,true,self,AGE,RULES,BLADE));
        assertSame(DAMAGED,last.quality(BLADE,BLADE,self));
        assertSame(MUTATED,last.organ(BLADE).pendingQuality());
        var full=last.digest(1,true,self,AGE,RULES,BLADE);
        assertSame(MUTATED,full.quality(BLADE,BLADE,self));
        assertEquals(1.35*5,full.power(BLADE,BLADE,self,AGE),1e-8);
        var lower=transfer(full,BLADE,self,EMPTY,BLADE,self,2);
        assertEquals(35,lower.organ(BLADE).pending(),1e-9);
        var repeated=restored(lower.digest(3600,true,self,AGE,RULES,BLADE));
        assertEquals(1.7*5,repeated.power(BLADE,BLADE,self,AGE),1e-8);
        var cultivated=repeated.cultivate(24000,BLADE,AGE,RULES);
        assertSame(MUTATED,cultivated.organ(BLADE).quality());
        assertTrue(cultivated.power(BLADE,BLADE,self,AGE)>repeated.power(BLADE,BLADE,self,AGE));
        assertEquals(2,cultivated.meals());
        assertEquals(2,cultivated.acquiredOrgans());
        assertFalse(cultivated.qualified());
    }

    @Test void secondaryDonorTransmitsBestGradeOnceWithoutMultiplyingTheInventory(){
        long old=seed(VENOM_GLAND,ANCIENT);
        var first=transfer(EMPTY,JAW,7,EMPTY,VENOM_GLAND,old,1).digest(3600,true,7,AGE,RULES,JAW);
        var second=restored(transfer(EMPTY,MUSCLE,36,first,JAW,7,2));
        assertEquals(1,second.meals());
        assertEquals(2,second.acquiredOrgans());
        assertEquals(35*.35,second.organ(VENOM_GLAND).pending(),1e-10);
        assertSame(ANCIENT,second.sources().get("minecraft:goat").genes().get(VENOM_GLAND).quality());
        var digested=second.digest(3600,true,36,AGE,RULES,MUSCLE);
        assertSame(ANCIENT,digested.quality(VENOM_GLAND,MUSCLE,36));
        assertEquals(.35*.35*3.5,digested.power(VENOM_GLAND,MUSCLE,36,AGE),1e-9);
    }

    @Test void inheritedGradeSurvivesUnknownSlotsAndOldSavesKeepNeutralContributions(){
        var old=new TissueInheritance.Organ(120,0,0,0,0,999,2);
        var foreign=new TissueInheritance.Organ(35,15,72,0,0,8281,1,PERFECT,ANCIENT);
        var g=new TissueInheritance(Map.of(BLADE,old),1,120,false,null,7,1,Map.of("future:tail",foreign));
        var loaded=restored(g);
        assertEquals(g.dormant(),loaded.dormant());
        assertEquals(g.organs(),loaded.organs());
        var nbt=TissueInheritanceCodec.write(g);
        var slot=nbt.getCompound("Organs").getCompound(BLADE.key());
        slot.putByte("Quality",(byte)100);
        assertSame(COMMON,TissueInheritanceCodec.read(nbt).organ(BLADE).quality());
        slot.remove("Quality");
        for(int schema=1;schema<=5;schema++){
            nbt.putInt("Schema",schema);
            var legacy=TissueInheritanceCodec.read(nbt);
            assertSame(COMMON,legacy.organ(BLADE).quality());
            assertEquals(1.2,legacy.power(BLADE,CARAPACE,8,AGE),1e-9);
            assertEquals(1,legacy.meals());
            assertFalse(legacy.qualified());
        }
    }

    @Test void independentLinearGainAndDamageRetainSafePhysicalDisplacement(){
        for(double current:new double[]{0,100,1e9,Double.MAX_VALUE})
            assertEquals(140,TissueInheritance.fusionGain(current,400,.35),1e-8);
        assertEquals(0,TissueInheritance.fusionGain(0,Double.NaN,1));
        assertEquals(0,TissueInheritance.fusionGain(0,100,Double.POSITIVE_INFINITY));
        assertEquals(0,TissueOrganCycle.boundedPower(Double.NaN));
        assertEquals(15,TissueOrganCycle.boundedPower(15));
        assertEquals(TissueOrganCycle.knockback(HORN,8),TissueOrganCycle.knockback(HORN,50));
        assertTrue(TissueOrganCycle.launchSpeed(TENDON,Double.MAX_VALUE)<1);
        var gene=new TissueInheritance.Organ(1000,0,0,0,0,16,0,PERFECT);
        var g=new TissueInheritance(Map.of(MUSCLE,gene),1,1000,false,null,1,1);
        assertEquals(22,g.power(MUSCLE,BLADE,15,AGE),1e-9);
        assertEquals(22*.08,g.combat().damage(),1e-9);
    }

    @Test void tuningUsesWeightRatiosPublishesCopiesAndFallsBackForInvalidInput(){
        double[] chances={0,0,0,0,0,0,8},multipliers={.6,1,1.3,1.7,2.2,3.5,9};
        try{
            OrganQuality.configure(chances,multipliers);
            chances[0]=100;
            multipliers[6]=1;
            assertSame(MUTATED,OrganQuality.select(0));
            assertSame(MUTATED,OrganQuality.select(.9999999));
            assertEquals(9,MUTATED.multiplier());
            OrganQuality.configure(new double[7],new double[7]);
            assertSame(DAMAGED,OrganQuality.select(0));
            assertEquals(5,MUTATED.multiplier());
        }finally{OrganQuality.configure(null,null);}
    }
}
