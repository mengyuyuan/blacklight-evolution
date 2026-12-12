package com.codex.blacklight.infection;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueAdaptationState.*;
import static com.codex.blacklight.infection.TissueRemodeling.*;

class TissueRemodelingTest {
    private final String id="minecraft:wolf";
    private final UUID uuid=new UUID(224,193);
    private final TissueAdaptationState initial=baseline(id,uuid);
    private final CompoundTag memory=new CompoundTag();
    private TissueAdaptationState decide(TissueAdaptationState previous,TissueInheritance genes,long age,long clock,Habitat habitat){
        return learn(previous,memory,genes,id,uuid,age,clock,habitat,false);
    }
    private TissueInheritance dietOf(String name,TissueCore core,int count){
        var genes=TissueInheritance.EMPTY;
        for(int i=0;i<count;i++){
            genes=genes.inherit(new UUID(75,i),TissueInheritance.EMPTY,8,54000,44,84000,TissueInheritance.Rules.DEFAULT,
                    1,TissueCore.MUSCLE,core,"minecraft:"+name).digest(3600,true,8,54000,TissueInheritance.Rules.DEFAULT,TissueCore.MUSCLE);
        }
        return genes;
    }
    @Test void firstMoltOnlyAtMaturityThenNoRestart(){
        assertSame(initial,decide(initial,TissueInheritance.EMPTY,11999,1000,Habitat.NONE));
        var a=decide(initial,TissueInheritance.EMPTY,12000,1020,Habitat.NONE);
        assertTrue(a.active());assertEquals(initial.branch(),a.branch());assertEquals(0F,a.progress(1020,0));
        assertEquals(.5F,a.progress(1052,0));assertEquals(1F,a.progress(1084,0));
        assertSame(a,decide(a,TissueInheritance.EMPTY,14000,1100,Habitat.NONE));
        var tag=new CompoundTag();tag.put(KEY,a.write());assertEquals(a,read(tag,id,uuid));
        assertEquals(1F,a.progress(1000,0));assertSame(a,decide(a,TissueInheritance.EMPTY,14000,1550,Habitat.NONE));
        assertEquals(2,decide(a,TissueInheritance.EMPTY,24000,1700,Habitat.NONE).stage());
    }
    @Test void dominantIntegratedDonorChangesActionAndSilhouette(){
        var rush=decide(initial,dietOf("rabbit",TissueCore.MUSCLE,1),50000,100,Habitat.NONE);
        assertEquals(Trait.RUSH,rush.trait());assertEquals(1,rush.branch());assertEquals(TissueCore.TENDON,rush.specialty(true));
        var crush=decide(rush,dietOf("cow",TissueCore.CARAPACE,2),51000,220,Habitat.NONE);
        assertEquals(Trait.CRUSH,crush.trait());assertEquals(2,crush.branch());assertTrue(crush.expression(TissueCore.CLUB,true)>0);
        var grasp=decide(crush,dietOf("squid",TissueCore.GRASP,3),52000,440,Habitat.NONE);
        assertEquals(Trait.GRIP,grasp.trait());assertEquals(0,grasp.branch());assertEquals(TissueCore.TONGUE,grasp.specialty(true));
        var toxic=decide(grasp,dietOf("spider",TissueCore.JAW,4),53000,660,Habitat.NONE);
        assertEquals(Trait.VENOM,toxic.trait());assertEquals(TissueCore.CNIDOCYTE,toxic.specialty(false));
    }
    @Test void unfinishedDigestionAndTiedDonorsAreStable(){
        var gene=TissueInheritance.EMPTY.inherit(new UUID(1,2),TissueInheritance.EMPTY,21,51000,4,54000,
                TissueInheritance.Rules.DEFAULT,1,TissueCore.MUSCLE,TissueCore.CARAPACE,"minecraft:cow");
        var intermediate=decide(initial,gene,51000,100,Habitat.NONE);
        assertEquals(Trait.NONE,intermediate.trait());
        var resolved=decide(intermediate,gene.digest(3600,true,21,51000,TissueInheritance.Rules.DEFAULT,TissueCore.MUSCLE),55000,180,Habitat.NONE);
        assertEquals(Trait.CRUSH,resolved.trait());
        var table=new LinkedHashMap<String,TissueInheritance.BodySource>();
        for(var key:new String[]{"minecraft:fox","minecraft:cow","minecraft:rabbit"})table.put(key,new TissueInheritance.BodySource(1,1,0,key.endsWith("cow")?2:1));
        assertEquals(Trait.CRUSH,diet(table,Trait.CRUSH).trait());
        assertEquals("minecraft:fox",diet(table,Trait.RUSH).donor());
        assertEquals(Trait.RUSH,diet(table,Trait.NONE).trait());
    }
    @Test void fortyFiveLoadedSamplesExcludeDriveByCrossings(){
        var body=initial;
        long t=100;
        for(var zone:List.of(Habitat.WATER,Habitat.CAVE,Habitat.FROST,Habitat.NETHER)){
            Habitat prior=body.habitat();
            for(int i=0;i<44;i++)body=decide(body,TissueInheritance.EMPTY,25000,t+=20,zone);
            assertEquals(prior,body.habitat());
            body=decide(body,TissueInheritance.EMPTY,25000,t+=20,zone);
            assertEquals(zone,body.habitat());
            TissueCore core=switch(zone){case WATER->TissueCore.GILL_LAMELLA;case CAVE->TissueCore.TONGUE;
                case FROST->TissueCore.NACRE;case NETHER->TissueCore.EXTRAORAL;default->throw new AssertionError();};
            assertTrue(body.expression(core,true)>0);
        }
    }
    @Test void distinctReceiptsAndQuietDecay(){
        for(int n=0;n<20;n++)shot(memory,100);
        assertEquals(1,memory.getInt("Shots"));
        for(int i=0;i<60;i++)sample(memory,Habitat.NONE,Habitat.NONE);
        assertEquals(0,memory.getInt("Shots"));
        for(int i=0;i<3;i++)shot(memory,1400+20*i);
        var body=decide(initial,TissueInheritance.EMPTY,48000,1500,Habitat.NONE);
        assertFalse(body.armored());
        shot(memory,1510);
        assertSame(body,decide(body,TissueInheritance.EMPTY,48000,1520,Habitat.NONE));
        body=decide(body,TissueInheritance.EMPTY,48000,1600,Habitat.NONE);
        assertTrue(body.armored());assertEquals(2,body.branch());
        assertTrue(body.expression(TissueCore.NACRE,true)>0&&body.expression(TissueCore.OSTEODERM,true)>0);
        assertEquals(0,TissueInheritance.EMPTY.acquiredOrgans());
    }
    @Test void rareAdultsKeepTheSameSkeletonAndSkill(){
        int rareCount=0;
        for(int i=1;i<=65536;i++)if(rare(new UUID(52,i)))rareCount++;
        assertTrue(rareCount>850&&rareCount<1200,"rare frequency "+rareCount);
        UUID seed=new UUID(42,1);
        for(int i=2;i<4096&&!rare(seed);i++)seed=new UUID(42,i);
        var base=baseline(id,seed);
        assertFalse(learn(base,memory,TissueInheritance.EMPTY,id,seed,47999,300,Habitat.NONE,false).elite());
        var form=learn(base,memory,TissueInheritance.EMPTY,id,seed,48000,400,Habitat.NONE,false);
        assertTrue(form.elite());assertTrue(form.expression(TissueCore.CHELA,true)>1);
        var data=new CompoundTag();data.put(KEY,form.write());
        assertEquals(form,read(data,id,seed));
        data.getCompound(KEY).putInt("Habitat",99);assertEquals(base,read(data,id,seed));
    }
    @Test void oldSavesAndBusyActionsKeepThePriorBranch(){
        assertEquals(TissueVariation.select(id,uuid),read(new CompoundTag(),id,uuid).branch());
        var g=dietOf("squid",TissueCore.JAW,2);
        assertSame(initial,learn(initial,memory,g,id,uuid,80000,1000,Habitat.CAVE,true));
        assertEquals(0,decide(initial,g,80000,1020,Habitat.CAVE).branch());
    }
}
