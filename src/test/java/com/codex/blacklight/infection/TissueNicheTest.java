package com.codex.blacklight.infection;

import net.minecraft.nbt.CompoundTag;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueCore.*;
import static com.codex.blacklight.infection.TissueNiche.Path.*;

class TissueNicheTest {
    private static final TissueInheritance EMPTY=TissueInheritance.EMPTY;
    private static CompoundTag ready(TissueNiche.Path p){
        var n=new CompoundTag();TissueNiche.record(n,p,100);return n;
    }
    private static TissueNiche.Result step(CompoundTag n,TissueInheritance genes,long age,int food){
        return TissueNiche.develop(n,genes,MUSCLE,19,age,food,true);
    }
    private static TissueInheritance integrate(TissueInheritance g){
        return g.digest(3600,true,19,12000,TissueInheritance.Rules.DEFAULT,MUSCLE);
    }
    @Test void earnedSpecializationsUseRealOrgansWithoutDonorCredit(){
        for(var p:TissueNiche.Path.values()){
            var n=ready(p);var r=step(n,EMPTY,12000,6);var g=r.genes();
            assertEquals(p.first,r.bud());assertEquals(2,r.reserve());
            assertEquals(0,g.meals());assertEquals(0,g.acquiredOrgans());assertEquals(0,g.points());
            assertTrue(g.sources().isEmpty());assertFalse(g.qualified());assertNull(g.lastOperation());
            assertFalse(g.organ(p.first).mature());assertEquals(0,g.organ(p.first).integrated());
            assertEquals(0,g.organ(p.first).weapons());
            assertEquals(0,TissueGraftLayout.growth(g.organ(p.first),0));
            var integrated=integrate(g);var o=integrated.organ(p.first);
            assertTrue(o.mature());assertEquals(55,o.integrated());assertEquals(0,o.pending());
            assertTrue(integrated.scaleFactor()>1);
            assertTrue(integrated.appearance(TissueEvolution.sample(19,12000),MUSCLE).active());
        }
    }
    @Test void requiresMaturityAndLeavesAReserve(){
        var n=ready(FORAGE);
        assertEquals(TissueNiche.Phase.IMMATURE,TissueNiche.status(step(n,EMPTY,11999,100).display()).phase());
        for(int food=0;food<6;food++){
            var r=step(n,EMPTY,12000,food);
            assertSame(EMPTY,r.genes());assertEquals(food,r.reserve());
            assertEquals(TissueNiche.Phase.HUNGRY,TissueNiche.status(r.display()).phase());
        }
        assertEquals(GIZZARD,step(n,EMPTY,12000,6).bud());
    }
    @Test void evidenceSurvivesReloadAndStaysBounded(){
        var n=new CompoundTag();
        for(int i=0;i<4;i++)TissueNiche.record(n,FORAGE,20);
        n.putString("Other","x");n=TissueNiche.read(n);assertFalse(n.contains("Other"));
        assertEquals(80,TissueNiche.status(step(n,EMPTY,12000,100).display()).percent());
        TissueNiche.record(n,FORAGE,Integer.MAX_VALUE);
        var r=step(n,EMPTY,12000,100);
        var restored=TissueNiche.read(n);var g=TissueInheritanceCodec.read(TissueInheritanceCodec.write(r.genes()));
        assertEquals(g.organ(GIZZARD),r.genes().organ(GIZZARD));
        assertEquals(r.display(),step(restored,g,12000,96).display());
        assertEquals(TissueNiche.Phase.ACTIVE,TissueNiche.status(step(restored,integrate(g),12000,96).display()).phase());
    }
    @Test void oneBudPerGenerationWithNoDuplicateOrRemoval(){
        var n=ready(WATER);var first=step(n,EMPTY,12000,99);var g=integrate(first.genes());
        TissueNiche.record(n,WATER,100);
        var held=step(TissueNiche.read(n),g,23999,95);assertSame(g,held.genes());assertEquals(95,held.reserve());
        var second=step(n,g,24000,95);assertEquals(GILL_RAKER,second.bud());
        assertEquals(g.organ(GILL_LAMELLA),second.genes().organ(GILL_LAMELLA));
        TissueNiche.record(n,WATER,100);
        var both=integrate(second.genes());
        assertSame(both,step(n,both,24000,91).genes());
        int age=24000;
        for(var organ:new TissueCore[]{CAUDAL_PROPULSOR,LATERAL_LINE,ELECTRORECEPTOR,ELECTRIC_ORGAN}){
            var next=step(n,both,age+=24000,91);
            assertEquals(organ,next.bud());assertEquals(87,next.reserve());
            assertTrue(next.genes().organs().entrySet().containsAll(both.organs().entrySet()));
            both=integrate(next.genes());
            TissueNiche.record(n,WATER,100);
            assertSame(both,step(n,both,age,91).genes());
        }
        assertSame(both,step(n,both,Long.MAX_VALUE,91).genes());
    }
    @Test void aerialPredatorsSkipTerrestrialLeapAndExistingOrgans(){
        assertEquals(TONGUE,TissueNiche.develop(ready(HUNT),EMPTY,MUSCLE,1,12000,10,false).bud());
        assertEquals(CHELA,TissueNiche.develop(ready(HUNT),EMPTY,TONGUE,1,12000,10,false).bud());
        assertEquals(TONGUE,TissueNiche.develop(ready(HUNT),EMPTY,TENDON,1,12000,10,true).bud());
        assertEquals(FERMENT,TissueNiche.develop(ready(FORAGE),EMPTY,GIZZARD,1,12000,10,true).bud());
        assertNull(TissueNiche.develop(ready(FORAGE),EMPTY,null,1,12000,10,true).bud());
    }
    @Test void dominanceIsDeterministicAndDoesNotPreemptAnActualMeal(){
        var id=UUID.randomUUID();
        var g=EMPTY.inherit(id,EMPTY,19,72000,88,72000,TissueInheritance.Rules.DEFAULT,1,MUSCLE,JAW,"minecraft:pig");
        var n=ready(COLONY);TissueNiche.record(n,HUNT,100);
        var wait=step(n,g,72000,50);assertSame(g,wait.genes());assertEquals(50,wait.reserve());
        assertEquals(TissueNiche.Phase.INTEGRATING,TissueNiche.status(wait.display()).phase());
        var done=integrate(g);var a=step(TissueNiche.read(n),done,72000,50);var b=step(n,done,72000,50);
        assertNotNull(a.bud());assertEquals(a.bud(),b.bud());assertEquals(done.meals(),b.genes().meals());
        assertEquals(done.acquiredOrgans(),b.genes().acquiredOrgans());assertEquals(done.points(),b.genes().points());
        assertEquals(done.sources(),b.genes().sources());assertEquals(id,b.genes().lastOperation());
    }
    @Test void displayIsCompactAndRejectsUnknownIds(){
        assertNull(TissueNiche.status(0));assertNull(TissueNiche.status(-1));
        for(var path:TissueNiche.Path.values())for(var phase:TissueNiche.Phase.values()){
            var s=new TissueNiche.Status(path,path.first,phase,99);assertEquals(s,TissueNiche.status(s.pack()));
        }
    }
    @Test void earnedFramesDifferentiateOnTheSameBody(){
        var shield=step(ready(GUARD),EMPTY,12000,20).genes();
        var base=TissueBodyPlan.resolve(1,MUSCLE,19,12000,EMPTY);
        assertEquals(base,TissueBodyPlan.resolve(1,MUSCLE,19,12000,shield));
        var armor=TissueBodyPlan.resolve(1,MUSCLE,19,12000,integrate(shield));
        var chase=TissueBodyPlan.resolve(1,MUSCLE,19,12000,integrate(step(ready(HUNT),EMPTY,12000,20).genes()));
        var fins=TissueBodyPlan.resolve(1,MUSCLE,19,12000,integrate(step(ready(WATER),EMPTY,12000,20).genes()));
        assertTrue(armor.width()>chase.width()+.045F);
        assertTrue(chase.height()>fins.height()+.035F);
        assertTrue(fins.depth()>armor.depth()+.035F);
    }
}
