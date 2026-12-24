package com.codex.blacklight.military.aircraft;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AirframeSightTest {
    @Test void blockedAirframeHasFixedBudgetAndNoStaleSight(){
        var sites=AirframeSight.posed(new Vec3(1,7,40),35,16,.15f,.13f);
        assertTrue(sites.size()>=10&&sites.size()<=16);
        var n=new AtomicInteger();
        var eye=new Vec3(0,1.62,0);
        assertEquals(sites.get(0),AirframeSight.firstVisible(sites,eye,80,p->n.incrementAndGet()>0));
        assertEquals(1,n.get());
        n.set(0);
        assertNull(AirframeSight.firstVisible(sites,eye,80,p->{n.incrementAndGet();return false;}));
        assertEquals(sites.size(),n.get());
        var last=sites.get(sites.size()-1);
        assertEquals(last,AirframeSight.firstVisible(sites,eye,80,last::equals));
        assertNull(AirframeSight.firstVisible(sites,eye,80,p->false));
        assertEquals(sites.get(0),AirframeSight.firstVisible(sites,eye,80,p->true));
    }

    @Test void twoViewersAndRangeBoundariesAreIndependent(){
        var sites=AirframeSight.posed(new Vec3(0,20,50),0,0,0,0);
        for(double r:new double[]{1,20,-1,Double.NaN,Double.POSITIVE_INFINITY})
            assertNull(AirframeSight.firstVisible(sites,Vec3.ZERO,r,p->{throw new AssertionError("range issued a ray");}));
        var left=AirframeSight.firstVisible(sites,Vec3.ZERO,100,p->p.x<-.7);
        var right=AirframeSight.firstVisible(sites,Vec3.ZERO,100,p->p.x>.7);
        assertNotNull(left);assertNotNull(right);assertNotEquals(left,right);
        assertEquals(left,AirframeSight.firstVisible(sites,Vec3.ZERO,left.length(),left::equals));
        assertNull(AirframeSight.firstVisible(sites,Vec3.ZERO,left.length()-.01,left::equals));
    }

    @Test void stableCabinAndPylonsRotateWithTheSameRigidTransformAsTheModel(){
        var local=AirframeSight.posed(Vec3.ZERO,0,0,0,0);
        var center=local.get(0);
        assertTrue(Math.abs(center.x)<.2&&center.y>.6&&center.y<3.1&&Math.abs(center.z)<1.2,center.toString());
        var offset=new Vec3(27300013,187,-28300016);
        var turned=AirframeSight.posed(offset,90,0,0,0);
        var tilted=AirframeSight.posed(offset,-54,22,.11f,-.125f);
        for(int i=0;i<local.size();i++){
            var p=local.get(i);
            assertEquals(0,offset.add(p.z,p.y,-p.x).distanceTo(turned.get(i)),.00001);
            assertEquals(center.distanceTo(p),tilted.get(0).distanceTo(tilted.get(i)),.00001);
        }
    }
}
