package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleReticleTest {
    private static final ReticleOrder.View VIEW=new ReticleOrder.View(Vec3.ZERO,new Vec3(0,0,1),
            new Vec3(1,0,0),new Vec3(0,1,0),.70020754,16d/9);
    @Test void symmetricSlackIsForHullsOnly(){
        for(int side:new int[]{-1,1}){
            var p=new Vec3(side*40*Math.tan(Math.toRadians(12)),0,40);
            assertNotNull(VIEW.hull(p,-1,false,71));
            assertNull(VIEW.project(p,-1,false,false,14,-1));
            assertNull(VIEW.hull(new Vec3(side*17,0,40),-1,false,71));
            assertNull(VIEW.hull(new Vec3(0,0,-2),-1,false,71));
            var zoom=new ReticleOrder.View(Vec3.ZERO,VIEW.forward(),VIEW.right(),VIEW.up(),.15,16d/9);
            assertNull(zoom.hull(p,-1,false,71));
        }
    }
    @Test void precisionStillBeatsSoftVehicleAcquisition(){
        var order=ReticleOrder.order(null,false);
        var pilot=VIEW.project(new Vec3(0,0,11),10,false,false,10,-1);
        var hull=VIEW.hull(new Vec3(.1,0,4),-1,false,7);
        var surface=VIEW.hull(new Vec3(0,0,6),6,false,7);
        assertTrue(order.compare(pilot,hull)<0);
        assertTrue(order.compare(surface,pilot)<0);
        assertTrue(order.compare(surface,hull)<0);
    }
    @Test void coneCullingCannotDropAnEligibleBox(){
        var rnd=new java.util.Random(857);
        for(boolean cycle:new boolean[]{false,true})for(int i=0;i<12000;i++){
            var c=new Vec3(rnd.nextDouble()*120-60,rnd.nextDouble()*60-30,rnd.nextDouble()*120-4);
            var d=new Vec3(rnd.nextDouble()*4-2,rnd.nextDouble()*4-2,rnd.nextDouble()*4-2);
            var point=c.add(d);
            if(VIEW.project(point,-1,cycle,false,i,-1)!=null||VIEW.hull(point,-1,cycle,i)!=null)
                assertTrue(VIEW.nearCone(c,d.length(),cycle));
        }
        assertFalse(VIEW.nearCone(new Vec3(1,0,-5),1,false));
        assertTrue(VIEW.nearCone(new Vec3(0,0,-.1),2,false));
    }
}
