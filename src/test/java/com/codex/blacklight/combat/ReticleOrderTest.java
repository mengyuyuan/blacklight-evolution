package com.codex.blacklight.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import net.minecraft.world.phys.Vec3;
import static org.junit.jupiter.api.Assertions.*;

class ReticleOrderTest {
    private static final ReticleOrder.View VIEW=new ReticleOrder.View(Vec3.ZERO,new Vec3(0,0,1),
            new Vec3(-1,0,0),new Vec3(0,1,0),.7,16d/9);

    private static ReticleOrder.Rank candidate(double x,double z,double direct,int id){
        return VIEW.project(new Vec3(-x*z,0,z),direct,true,false,id,-1);
    }

    @Test void directRayUsesClosestSkinAheadOfTheOldProximityBonus(){
        var nearest=candidate(.03,22,21.8,6);
        var farther=candidate(0,28,26,2);
        var beside=candidate(.10,4,-1,1);
        var entries=new ArrayList<>(List.of(nearest,farther,beside));
        var random=new Random(4710);
        for(int i=0;i<32;i++){
            Collections.shuffle(entries,random);
            entries.sort(ReticleOrder.order(null,false));
            assertEquals(List.of(nearest,farther,beside),entries);
        }
    }

    @Test void emptyCrosshairDoesNotGrabThePeripheryOrBehindThePlayer(){
        assertNull(VIEW.project(new Vec3(6,0,10),-1,false,false,12,-1));
        assertNull(VIEW.project(new Vec3(0,0,-2),-1,false,false,13,-1));
        assertNull(VIEW.project(new Vec3(0,0,0),-1,false,false,14,-1));
        assertNull(VIEW.project(new Vec3(Double.NaN,0,5),-1,false,false,15,-1));
        assertNotNull(VIEW.project(new Vec3(.4,0,2),-1,false,false,16,-1));
        assertNull(VIEW.project(new Vec3(4,0,20),-1,false,false,17,-1));
        assertNotNull(VIEW.project(new Vec3(4,0,20),-1,true,false,17,-1));
    }

    @Test void cameraCoordinatesAndScopeZoomDecideTheCone(){
        var origin=new Vec3(30,4,-12);
        var scope=new ReticleOrder.View(origin,new Vec3(1,0,0),new Vec3(0,0,1),new Vec3(0,1,0),.2,1.78);
        assertNotNull(scope.project(origin.add(35,0,0),-1,false,false,2,-1));
        assertNull(scope.project(origin.add(35,0,3),-1,false,false,3,-1));
        assertNotNull(VIEW.project(new Vec3(3,0,35),-1,false,false,3,-1));
    }

    @Test void switchingTraversesTheEntireGroupAndHonorsDeliberateReaim(){
        var left=candidate(-.18,15,-1,5);
        var middle=candidate(0,15,14,1);
        var right=candidate(.22,15,-1,4);
        var group=List.of(left,middle,right);
        var current=middle;
        for(var expected:List.of(right,left,middle)){
            var options=new ArrayList<>(group);
            options.remove(current);
            current=Collections.min(options,ReticleOrder.order(current,false));
            assertEquals(expected,current);
        }
        assertEquals(middle,Collections.min(List.of(middle,left),ReticleOrder.order(right,true)));
    }

    @Test void softSelectionFavorsIntentAndHasStableTies(){
        var closePeripheral=VIEW.project(new Vec3(.49,0,3),-1,false,false,1,-1);
        var distantCentral=VIEW.project(new Vec3(.9,0,50),-1,false,false,8,-1);
        var passive=VIEW.project(new Vec3(.23,0,10),-1,false,true,3,-1);
        var same=VIEW.project(new Vec3(.9,0,50),-1,false,false,7,-1);
        var order=ReticleOrder.order(null,false);
        assertTrue(order.compare(distantCentral,closePeripheral)<0);
        assertTrue(order.compare(distantCentral,passive)<0);
        assertTrue(order.compare(same,distantCentral)<0);
    }
}
