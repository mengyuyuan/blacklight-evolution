package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static com.codex.blacklight.infection.TissueTopology.Role.*;

class TissueTopologyTest {
    private static Node core(){return new Node("torso",-1,0,0,0,8,8,10);}
    private static Node head(){return new Node("head",0,0,-5,-7,4,4,4);}
    private static Node link(String name,int parent,float x,float z){
        return new Node(name,parent,x,7,z,2,8,2);
    }
    private static Node plate(String name,int parent,float x){
        return new Node(name,parent,x,-2,0,7,1,3);
    }
    private static Plan expect(Mode mode,String family,Node... nodes){
        var plan=analyze(Arrays.asList(nodes),family);
        assertEquals(mode,plan.mode(),plan::label);
        assertEquals(mode!=PRESERVE,plan.active());
        if(plan.active()){
            assertEquals(TRUNK,plan.joints().get(0).role());
            assertEquals(1,plan.joints().stream().filter(j->j.role()==TRUNK).count());
            assertTrue(plan.joints().stream().allMatch(j->j.index()>=0&&j.index()<nodes.length&&j.role()!=SKIP));
            assertEquals(plan.joints().size(),plan.joints().stream().map(Joint::index).distinct().count());
        }else assertTrue(plan.joints().isEmpty());
        return plan;
    }
    private static List<Integer> indices(Plan plan,Role role){
        return plan.joints().stream().filter(j->j.role()==role).map(Joint::index).toList();
    }

    @Test void faceBeatsTheLargerPivotAndHiddenJuvenileLinksStayOut(){
        var rig=analyze(List.of(core(),new Node("head_parts",0,0,0,-4,5,12,7),new Node("head",1,0,-5,-7,4,4,4),
                link("left_leg",0,2,-3),link("right_leg",0,-2,-3),link("left_hind_leg",0,2,3),link("right_hind_leg",0,-2,3),
                link("left_baby_leg",0,2,2),link("right_baby_leg",0,-2,2)), "ground");
        assertEquals(QUADRUPED,rig.mode());assertEquals(4,rig.legs());
        assertEquals(List.of(2),rig.joints().stream().filter(j->j.role()==HEAD).map(Joint::index).toList());
    }
    @Test void frontArmsCanBearWeightWhenTheirSolesAgreeWithTheHindLegs(){
        var bear=expect(QUADRUPED,"ground",new Node("body",-1,0,5.5F,1,14,15,28),
                new Node("left_arm",0,4.5F,15,-6.5F,6,18,7),new Node("right_arm",0,-4.5F,15,-6.5F,6,18,7),
                new Node("left_leg",0,3.8F,18.5F,11,6,11,8),new Node("right_leg",0,-3.8F,18.5F,11,6,11,8));
        assertEquals(4,bear.legs());assertTrue(indices(bear,ARM).isEmpty());
        var low=new Node("body",-1,0,21.5F,.5F,7,3,9);
        var hindL=new Node("left_leg",0,4,22.5F,4,3,3,4);
        var hindR=new Node("right_leg",0,-4,22.5F,4,3,3,4);
        expect(QUADRUPED,"ground",low,new Node("left_arm",0,4,22.5F,-2,2,3,3),new Node("right_arm",0,-4,22.5F,-2,2,3,3),hindL,hindR);
        expect(UPRIGHT,"ground",low,new Node("left_arm",0,4,19.5F,-2,2,3,3),new Node("right_arm",0,-4,19.5F,-2,2,3,3),hindL,hindR);
    }
    @Test void pairedGroundLinksCountLegsRatherThanEveryLimb(){
        var left=link("leftThigh",0,3,0);
        var right=link("rightThigh",0,-3,0);
        var upright=expect(UPRIGHT,"ground",core(),head(),left,right,
                link("leftArm",0,6,0),link("rightArm",0,-6,0));
        assertEquals(2,upright.legs());
        assertEquals(List.of(4,5),indices(upright,ARM));
        assertEquals(new Joint(2,LEG,1,0),upright.joints().get(2));
        assertEquals(new Joint(3,LEG,-1,1),upright.joints().get(3));
        var many=expect(MANY_LEGGED,"ground",core(),left,right,
                link("leg_l",0,3,-3),link("leg_r",0,-3,-3),
                link("hindFootLeft",0,3,3),link("hindFootRight",0,-3,3));
        assertEquals(6,many.legs());
        expect(PRESERVE,"ground",core(),left,link("leftLeg2",0,3,3));
    }

    @Test void rearIsNotAnEarAndDecorativeEarsStayOut(){
        var plan=expect(QUADRUPED,"ground",core(),head(),
                link("left_leg_front",0,3,-4),link("right_leg_front",0,-3,-4),
                link("leftLegRear",0,3,4),link("right_leg_rear",0,-3,4),
                link("left_ear",1,3,-7),link("rightEar",1,-3,-7));
        assertEquals(4,plan.legs());
        assertEquals(List.of(2,3,4,5),indices(plan,LEG));
        assertEquals(6,plan.joints().size());
    }

    @Test void wingsFinsAndMantleTakeDifferentPaths(){
        var wings=expect(WINGED,"air",core(),plate("rightWing",0,-6),plate("leftWing",0,6),
                link("leftLeg",0,2,0),link("rightLeg",0,-2,0));
        assertEquals(2,wings.wings());
        assertEquals(2,wings.legs());
        var swimmer=expect(SWIMMER,"water",core(),plate("leftFin",0,4),plate("rightFin",0,-4),
                link("tail",0,0,7));
        assertEquals(2,swimmer.fins());
        assertEquals(List.of(3),indices(swimmer,TAIL));
        var mantle=expect(MANTLE,"water",core(),link("tentacle0",0,-2,-2),
                link("tentacle1",0,2,-2),link("tentacle2",0,-2,2),link("tentacle3",0,2,2));
        assertEquals(4,indices(mantle,TENTACLE).size());
        expect(PRESERVE,"air",core(),plate("leftWing",0,5),plate("leftWing2",0,7));
    }

    @Test void sectionsRemainIndependentlyArticulatedButTailLinksDoNot(){
        var chain=expect(SEGMENTED,"ground",core(),link("body0",0,0,-4),
                link("segment1",1,0,0),link("ring_2",2,0,4));
        assertEquals(3,chain.segments());
        assertEquals(List.of(1,2,3),indices(chain,SEGMENT));
        var limbless=expect(LIMBLESS,"ground",core(),head(),link("tail",0,0,6),link("tail2",2,0,10));
        assertEquals(List.of(2),indices(limbless,TAIL));
    }

    @Test void unnamedMirrorPairsUseGeometryAndHabitat(){
        var center=new Node("",-1,0,0,0,8,8,10);
        var legs=expect(QUADRUPED,"ground",center,link("a",0,3,-3),link("b",0,-3,-3),
                link("c",0,-3,3),link("d",0,3.1F,3));
        assertEquals(4,legs.legs());
        assertEquals(List.of(1,-1,-1,1),legs.joints().stream().filter(j->j.role()==LEG).map(Joint::side).toList());
        var a=plate("",0,7);var b=plate("",0,-7);
        assertEquals(2,expect(WINGED,"air",center,a,b).wings());
        assertEquals(2,expect(SWIMMER,"water",center,a,b).fins());
        expect(PRESERVE,"ground",center,a,b);
        expect(PRESERVE,"ground",core(),link("",0,3,-3),link("",0,-3,3));
        expect(PRESERVE,"ground",core(),link("",0,3,-3),new Node("",0,-3,7,-3,2,12,2));
    }

    @Test void headChildCannotCompleteAnUnrelatedMirrorPairInEitherOrder(){
        var belowBody=link("a",0,3,0);
        var belowHead=link("b",1,-3,0);
        // The geometry is deliberately identical. Both sides must pass the ancestry check.
        expect(LIMBLESS,"ground",core(),head(),belowBody,belowHead);
        expect(LIMBLESS,"ground",core(),head(),belowHead,belowBody);
    }

    @Test void heldAndDecorativeSubtreesNeverBecomeStructuralEvenWhenLarger(){
        var p=expect(UPRIGHT,"ground",core(),head(),link("leftLeg",0,3,0),link("rightLeg",0,-3,0),
                new Node("heldItem",0,0,0,0,0,0,0),
                new Node("torso",4,0,0,0,32,32,32),plate("wingLeft",5,8),plate("wingRight",5,-8),
                new Node("wool",0,0,0,0,12,12,12),link("legLeft",8,3,4),link("legRight",8,-3,4),
                new Node("armor",0,0,0,0,0,0,0),new Node("head",11,0,0,-7,25,25,25));
        assertEquals(List.of(0,1,2,3),p.joints().stream().map(Joint::index).toList());
        assertEquals(0,p.wings());
        assertEquals(2,p.legs());
    }

    @Test void proximalSolidsDriveEachChainExactlyOnceAcrossHelperPivots(){
        var p=expect(UPRIGHT,"ground",core(),head(),
                link("leftThigh",0,3,0),new Node("leftPivot",2,3,10,0,0,0,0),
                link("leftShin",3,3,0),link("leftPaw",4,3,0),
                new Node("rightLeg",0,-3,5,0,0,0,0),link("x",6,-3,0),link("rightCalf",7,-3,0),
                link("leftShoulder",0,6,0),link("leftArm",9,6,0),link("leftClaw",10,6,0));
        assertEquals(List.of(2,7),indices(p,LEG));
        assertEquals(List.of(9),indices(p,ARM));
        assertThrows(UnsupportedOperationException.class,()->p.joints().clear());
    }

    @Test void malformedOrUnsupportedInputPreservesTheWholeRig(){
        assertFalse(analyze(null,"ground").active());
        expect(PRESERVE,"ground");
        expect(PRESERVE,"ground",new Node("k",-1,0,0,0,7,7,7));
        expect(PRESERVE,"ground",new Node("body",-1,0,0,0,.1F,.1F,.1F),head());
        for(Node bad:Arrays.asList(null,new Node(null,0,0,0,0,1,1,1),link("a".repeat(513),0,1,0),
                link("x",2,2,0),link("x",8,2,0),link("x",-2,2,0),
                link("x",0,Float.NaN,0),link("x",0,Float.POSITIVE_INFINITY,0),
                link("x",0,8192,0),new Node("x",0,0,0,0,-1,1,1),new Node("x",0,0,0,0,1024,1,1)))
            expect(PRESERVE,"ground",core(),head(),bad);
        assertFalse(analyze(Collections.nCopies(385,core()),"water").active());
        var dense=new ArrayList<Node>();dense.add(core());
        for(int i=0;i<26;i++)dense.add(link("leg"+i,0,(i&1)==0?-3:3,i/2));
        assertFalse(analyze(dense,"ground").active());
    }
}
