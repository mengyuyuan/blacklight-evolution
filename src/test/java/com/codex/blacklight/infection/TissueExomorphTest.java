package com.codex.blacklight.infection;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueTopology.Role.*;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueExomorphTest {
    private static final TissueLineage SHAPE=new TissueLineage(1,1,.65F,.21F,.49F,.52F,.61F,.38F,
            .38F,.74F,.45F,.1F,.27F,.6F,TissueLineage.Style.DRIVE);
    private static final Node BODY=new Node("body",-1,0,5.5F,1,14,15,28);
    private static final Node FACE=new Node("head",0,0,4.2F,-17,10,10,8);
    private static final List<Node> BEAR=List.of(BODY,FACE,
            new Node("left_arm",0,4.5F,15,-6.5F,6,18,7),new Node("right_arm",0,-4.5F,15,-6.5F,6,18,7),
            new Node("left_leg",0,3.8F,18.5F,11,6,11,8),new Node("right_leg",0,-3.8F,18.5F,11,6,11,8));
    private record Part(float x,float y,float z,float w,float h,float d,float p,float q,float r,int rgb){}
    private static TissueAdaptation rig(Plan plan,String id,boolean metadata,int variant,float hit,long age) {
        var growth=new TissueAdaptation(plan.mode(),SHAPE,age,0,5,hit,.5F,true,false,variant,id);
        growth.structure(plan,metadata);
        return growth;
    }
    private static List<Part> cells(TissueAdaptation rig,Joint j,Node local,Node root) {
        var parts=new ArrayList<Part>();
        rig.anchor(local,root);
        rig.draw((x,y,z,w,h,d,p,q,r,c)->{
            assertTrue(Float.isFinite(x+y+z+w+h+d+p+q+r));
            assertTrue(Math.min(w,Math.min(h,d))>0);
            parts.add(new Part(x,y,z,w,h,d,p,q,r,c));
        },j,local.w(),local.h(),local.d());
        return parts;
    }
    @Test void frontSupportsBecomePawsWithoutTakingOverCitadelOrChangingTheSole() {
        var plan=analyze(BEAR,"ground");
        assertEquals(QUADRUPED,plan.mode());
        var rig=rig(plan,"alexsmobs:grizzly_bear",true,0,0,72_000);
        int front=0,hind=0,total=0;
        for(var j:plan.joints()){
            var n=BEAR.get(j.index());
            assertEquals(new TissueAdaptation.Shift(1,1,1,0,0,0),rig.pose(j,n.w(),n.h(),n.d(),false));
            var cells=cells(rig,j,n,BODY);
            total+=cells.size();
            if(j.role()==LEG){
                if(n.z()<BODY.z())front+=cells.size();else hind+=cells.size();
                for(var b:cells)if(b.p==0&&b.r==0)assertTrue(b.y-b.h*.5F>=-n.h()*.5F);
            }
        }
        assertTrue(front>hind&&hind>0);
        assertTrue(total>36&&total<=128);
    }
    @Test void branchAndBiteChangeTheSameJointWithoutCoveringTheOriginalEyes() {
        var plan=analyze(BEAR,"ground");
        var j=plan.joints().stream().filter(i->i.role()==HEAD).findFirst().orElseThrow();
        String species="mod:forest_hound";
        var idle=cells(rig(plan,species,true,0,0,144000),j,FACE,BODY);
        assertFalse(idle.isEmpty());
        assertEquals(idle,cells(rig(plan,species,true,0,0,144000),j,FACE,BODY));
        assertNotEquals(idle,cells(rig(plan,species,true,0,1,144000),j,FACE,BODY));
        assertTrue(idle.stream().noneMatch(b->b.z>FACE.d()*.5F&&b.y>0&&Math.abs(b.x)<FACE.w()*.3F));
        var body=plan.joints().get(0);
        assertNotEquals(cells(rig(plan,species,false,1,0,144000),body,BODY,BODY),
                cells(rig(plan,species,false,2,0,144000),body,BODY,BODY));
    }
    @Test void metadataClawsAboveHeadAreNotHandsAndFlatWingsStayBound(){
        Node trunk=new Node("torso",-1,0,-15,0,9,19,7);
        var j=new Joint(1,ARM,1,0);
        var plan=new Plan(UPRIGHT,List.of(new Joint(0,TRUNK,0,0),j),2,0,0,0);
        var growth=rig(plan,"sculkhorde:sculk_vindicator",true,0,1,72000);
        assertTrue(cells(growth,j,new Node("claw_ne",0,2,-30.5F,-2,4,7,4),trunk).isEmpty());
        assertFalse(cells(growth,j,new Node("LeftArm",0,-6,-18,0,4,12,4),trunk).isEmpty());
        var griefer=rig(plan,"spore:griefer",false,0,1,73000);
        assertFalse(cells(griefer,j,new Node("LeftArm",0,7,-3,-2.75F,3,8,4),
                new Node("body",-1,0,8,1,10,6,6)).isEmpty());
        var wing=new Joint(1,WING,1,0);
        var wings=new Plan(WINGED,List.of(new Joint(0,TRUNK,0,0),wing),0,2,0,0);
        var fly=rig(wings,"mod:fly",true,0,1,144000);
        assertFalse(cells(fly,wing,new Node("wing",0,5,0,0,10,0,6),BODY).isEmpty());
    }
    @Test void unresolvedGeometryUnrelatedSpeciesAndInvalidBindingsStayOffThisPath(){
        assertFalse(TissueExomorph.accepts("minecraft:bee",WINGED));
        assertFalse(TissueExomorph.accepts("addon:unknown",PRESERVE));
        assertFalse(TissueExomorph.accepts("",SEGMENTED));
        var plan=analyze(BEAR,"ground");
        var growth=rig(plan,"addon:unknown",true,1,0,144000);
        var joint=plan.joints().get(0);
        assertTrue(cells(growth,joint,new Node("body",-1,0,0,0,300,4,4),BODY).isEmpty());
        assertTrue(cells(growth,new Joint(3,TRUNK,0,0),BODY,BODY).isEmpty());
    }
    @Test void nativeMoltTravelsFromTorsoToPawsAndSettlesWithoutChangingTheForeignPose(){
        var plan=analyze(BEAR,"ground");
        var trunk=plan.joints().get(0);
        var paw=plan.joints().stream().filter(i->i.role()==LEG).findFirst().orElseThrow();
        var local=BEAR.get(paw.index());
        var rig=rig(plan,"alexsmobs:grizzly_bear",true,0,0,72000);
        var state=new TissueAdaptationState(0,TissueAdaptationState.Trait.NONE,
                TissueAdaptationState.Habitat.NONE,false,false,501,"",3);
        var base=cells(rig,trunk,BODY,BODY);
        var foot=cells(rig,paw,local,BODY);
        rig.externalMolt(state,.18F);
        assertNotEquals(base,cells(rig,trunk,BODY,BODY));
        assertEquals(foot,cells(rig,paw,local,BODY));
        rig.externalMolt(state,.51F);
        var mid=cells(rig,trunk,BODY,BODY);
        assertTrue(mid.size()>base.size());
        assertEquals(mid,cells(rig,trunk,BODY,BODY));
        assertNotEquals(foot,cells(rig,paw,local,BODY));
        assertEquals(new TissueAdaptation.Shift(1,1,1,0,0,0),rig.pose(trunk,14,15,28,false));
        rig.externalMolt(state,1);
        assertEquals(base,cells(rig,trunk,BODY,BODY));
        rig.externalMolt(state,Float.NaN);
        assertEquals(base,cells(rig,trunk,BODY,BODY));
    }
    @Test void knownForeignSpeciesRequireExactIdsAndUseOnlyContactCapableOrgans(){
        var ids=List.of("spore:knight","spore:griefer","sculkhorde:sculk_ravager","sculkhorde:sculk_vindicator",
                "alexsmobs:grizzly_bear","alexsmobs:gorilla","iceandfire:hippogryph",
                "born_in_chaos_v1:decaying_zombie","born_in_chaos_v1:dread_hound","born_in_chaos_v1:corpse_fly",
                "mutantmonsters:mutant_creeper","mutantmonsters:mutant_zombie");
        assertEquals(12,ids.stream().map(TissueNativePattern::of).distinct().count());
        for(String id:ids){
            var core=TissueNativePattern.of(id).preferred();
            assertNotNull(core,id);
            assertTrue(TissueOrganCycle.cycle(core).cost()>0);
            assertTrue(TissueOrganCycle.range(core,.4)||TissueOrganCycle.range(core,4));
            assertNull(TissueNativePattern.of("unrelated:"+id.substring(id.indexOf(':')+1)).preferred());
        }
    }
}
