package com.codex.blacklight.infection;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueCore.*;
import static com.codex.blacklight.infection.TissueLineage.Style.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueLineageTest {
    private static final long SEED=173L, AGE=144000L;
    private static final long MATURE=TissueGrowth.MATURITY_TICKS, ANCIENT=TissueGrowth.ANCIENT_TICKS;
    private static final TissueInheritance EMPTY=TissueInheritance.EMPTY;
    private static final TissueInheritance.Rules RULES=TissueInheritance.Rules.DEFAULT;
    private static final long WORK=(long)TissueInheritance.DIGEST_WORK;

    private static TissueLineage shape(String host,long age,TissueInheritance genes){
        return TissueLineage.derive("minecraft:"+host,SEED,age,MUSCLE,genes);
    }
    private static TissueInheritance receive(TissueInheritance genes,int i,String donor,int plan,TissueCore core){
        return genes.inherit(new UUID(52,1+i),EMPTY,SEED,AGE,1933L+i,72000L,RULES,plan,MUSCLE,core,"minecraft:"+donor);
    }
    private static TissueInheritance digest(TissueInheritance genes,long ticks){
        return genes.digest(ticks,true,SEED,AGE,RULES,MUSCLE);
    }
    private static TissueLineage from(String donor,int plan){
        return shape("husk",AGE,digest(receive(EMPTY,0,donor,plan,MUSCLE),WORK));
    }

    @Test void growthGatesKeepYoungAndUnsupportedHostsOnTheirOriginalRig(){
        assertNull(shape("pig",ANCIENT-1,EMPTY));
        assertNull(TissueLineage.derive("othermod:pig",SEED,Long.MAX_VALUE,MUSCLE,EMPTY));
        assertNull(shape("spider",Long.MAX_VALUE,EMPTY));
        var pig=shape("pig",ANCIENT,EMPTY);
        assertEquals(TissueCranium.HOG,pig.kind());
        assertEquals(TissueCranium.BULL,shape("mooshroom",ANCIENT,EMPTY).kind());
        assertEquals(TissueCranium.HUMAN,shape("husk",ANCIENT,EMPTY).kind());
        assertEquals(TissueCranium.HUNTER,shape("wolf",ANCIENT,EMPTY).kind());
        var bird=shape("chicken",ANCIENT,EMPTY);
        assertEquals(TissueCranium.BIRD,bird.kind());
        assertEquals(0F,bird.load());
        assertEquals(0F,bird.brace());
        var old=shape("chicken",Long.MAX_VALUE,EMPTY);
        assertTrue(old.stretch()>bird.stretch()&&old.old()>bird.old()&&old.brace()>bird.brace());
        assertEquals(bird.side(),old.side());
        assertTrue(Math.abs(old.side())==1);
    }

    @Test void firstDonorRequiresAFullBodyAndOrganIntegrationForAnEarlyChange(){
        assertSame(EMPTY,EMPTY.inherit(new UUID(7,9),EMPTY,SEED,AGE,42,MATURE-1,RULES,1,MUSCLE,TENDON,"minecraft:rabbit"));
        var pending=receive(EMPTY,0,"rabbit",1,TENDON);
        assertTrue(pending.organ(TENDON).pending()>0);
        assertEquals(shape("husk",AGE,EMPTY),shape("husk",AGE,pending));
        var partial=digest(pending,WORK/2);
        assertEquals(0F,shape("husk",AGE,partial).load());
        assertNull(shape("husk",ANCIENT-1,digest(pending,WORK-1)));
        var mature=digest(partial,WORK-WORK/2);
        assertTrue(mature.organ(TENDON).mature()&&mature.organ(TENDON).pending()==0);
        assertNull(shape("husk",MATURE-1,mature));
        var formed=shape("husk",MATURE,mature);
        assertNotNull(formed);
        assertTrue(formed.load()>0&&formed.spring()>shape("husk",AGE,partial).spring());
        assertEquals(BOUND,formed.style());
        assertEquals(formed,shape("husk",MATURE,digest(pending,WORK)));
    }

    @Test void donorIdentityAndBodyPlanMatterEvenWithIdenticalMuscle(){
        var fox=from("fox",1);
        var cow=from("cow",1);
        var wolf=from("wolf",1);
        var spider=from("spider",2);
        var zombie=from("zombie",0);
        assertEquals(fox.load(),cow.load());
        assertTrue(fox.spring()>cow.spring()&&fox.spring()>wolf.spring());
        assertTrue(cow.shell()>fox.shell()&&cow.bulk()>wolf.bulk());
        assertTrue(wolf.jaw()>cow.jaw());
        assertTrue(spider.radial()>0&&spider.grip()>fox.grip());
        assertTrue(zombie.upright()>0&&zombie.grip()>wolf.grip());
        assertEquals(0F,from("husk",0).upright(),"An identical host is not an extra upright donor");
        assertTrue(fox.brace()>from("husk",0).brace());
    }

    // Mirror the prepared 6- and 16-meal review subjects. Donor portions and
    // individual organs come through the real inheritance and digestion paths.
    private static TissueInheritance sample(int meals){
        var organs=Map.of(VASCULAR,new TissueInheritance.Organ(55,0,0,0,0,17000L+VASCULAR.ordinal()),
                HEART,new TissueInheritance.Organ(55,0,0,0,0,17000L+HEART.ordinal()));
        var value=new TissueInheritance(organs,0,0,false,null,1,0);
        String[] donors={"rabbit","fox","pig","wolf"};
        TissueCore[] cores={TENDON,GRASP,OSTEODERM,JAW};
        for(int i=0;i<meals;i++){
            int k=i%(meals>=16?4:2);
            value=digest(receive(value,i,donors[k],1,cores[k]),WORK);
        }
        return value;
    }

    @Test void sixMealsAndSixteenMealsHaveDifferentMassAndSupportAtTheSameAge(){
        var six=sample(6);
        var sixteen=sample(16);
        assertEquals(6,six.meals());
        assertEquals(16,sixteen.meals());
        assertEquals(2,six.sources().size());
        assertEquals(4,sixteen.sources().size());
        assertTrue(six.qualified()&&sixteen.qualified());
        assertNull(shape("husk",36000,sample(0)));
        var mixed=shape("husk",AGE,six);
        var apex=shape("husk",AGE,sixteen);
        assertEquals(mixed.stretch(),apex.stretch());
        assertEquals(mixed.heart(),apex.heart());
        assertTrue(mixed.heart()>0&&mixed.grip()>0&&mixed.spring()>0);
        assertTrue(apex.shell()>mixed.shell()&&apex.jaw()>mixed.jaw());
        assertTrue(apex.bulk()>mixed.bulk()&&apex.load()>mixed.load());
        assertTrue(mixed.brace()>shape("husk",AGE,EMPTY).brace()&&apex.brace()>=mixed.brace());
        assertEquals(1F,apex.load(),.00001F);
        assertEquals(BOUND,mixed.style());
        assertEquals(ANCHOR,apex.style());
        assertEquals(DRIVE,shape("pig",AGE,sixteen).style());
        assertEquals(DRIVE,shape("cow",AGE,sixteen).style());
    }

    @Test void pursuitBrakesAtContactAndPreservesDistinctApproaches(){
        var drive=shape("cow",AGE,EMPTY);
        var bound=shape("wolf",AGE,EMPTY);
        var spring=shape("wolf",AGE,sample(6));
        var anchor=shape("husk",AGE,sample(16));
        var stalk=shape("husk",AGE,EMPTY);
        assertEquals(STALK,stalk.style());
        assertEquals(DRIVE,drive.style());
        assertEquals(BOUND,bound.style());
        assertEquals(ANCHOR,anchor.style());
        assertTrue(drive.pursuit(6)>1&&bound.pursuit(6)>1);
        assertTrue(spring.pursuit(6)>bound.pursuit(6));
        assertTrue(anchor.pursuit(6)<1&&anchor.pursuit(6)>anchor.pursuit(0));
        assertTrue(stalk.pursuit(6)<1&&stalk.pursuit(1.7)>1);
        for(var shape:new TissueLineage[]{drive,bound,spring,anchor,stalk}){
            assertTrue(shape.pursuit(0)<1);
            assertEquals(shape.pursuit(0),shape.pursuit(-1),.00001);
            assertEquals(shape.pursuit(6),shape.pursuit(500),.00001);
            for(int i=0;i<=160;i++){
                double factor=shape.pursuit(i*.05);
                assertTrue(factor>=.83&&factor<=1.18,"unsafe pursuit multiplier "+factor);
            }
        }
    }
}
