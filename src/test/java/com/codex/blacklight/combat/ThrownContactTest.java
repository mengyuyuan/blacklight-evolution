package com.codex.blacklight.combat;

import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ThrownContactTest {
    private static final Vec3 HALF = new Vec3(.4,.8,.4), FACE = new Vec3(0,0,-1);
    private static ProjectileSphereContact.Hit sweep(double x, double start, double end) {
        var a = new Vec3(x,1,start);
        var b = new Vec3(x,1,end);
        var rear = ExternalHull.axisBox(new AABB(-1,0,6,1,2,8));
        var front = ExternalHull.axisBox(new AABB(-1,0,0,1,2,3));
        return ThrownContact.sweep(List.of(rear,front),new AABB(a,b).inflate(.4,.8,.4),a,b,HALF);
    }

    @Test void markLivesOnThePlateAndTheBodyStaysInFront() {
        var h = sweep(0,-7,11);
        assertNotNull(h);
        assertEquals(-.4,h.center().z,1e-7);
        assertEquals(0,h.point().z,1e-7);
        assertEquals(1,h.normal().dot(FACE),1e-7);
    }
    @Test void aWideCarriedObjectUsesTheWitnessAtItsEdge() {
        var hit = sweep(1.3,-9,12);
        assertNotNull(hit);
        assertTrue(hit.point().x<=1.00001 && hit.point().x>=.89999);
        assertNull(sweep(1.401,-9,12));
    }
    @Test void aTouchingBodyCanLeaveWithoutHittingTheSameHull() {
        assertNull(sweep(0,-.4,-4));
        assertNotNull(sweep(0,-.4,3));
    }
    @Test void aWallWinsTiesAndARealEarlierLivingTargetWins() {
        assertFalse(ThrownContact.wins(2,5,2));
        assertFalse(ThrownContact.wins(2,1.5,3));
        assertTrue(ThrownContact.wins(2,2,4));
        assertTrue(ThrownContact.wins(2,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY));
        assertFalse(ThrownContact.wins(Double.NaN,3,4));
    }
    @Test void aThrownBodyReboundsFromSteelButKeepsSomeSkid() {
        var v = ThrownContact.rebound(new Vec3(1,-.3,3),FACE);
        assertTrue(v.z<0 && v.x>0 && v.y<0);
        assertTrue(v.length()<.65);
        assertTrue(ThrownContact.rebound(new Vec3(61,0,12),FACE).length()<.75);
    }
    @Test void pressDependsOnNormalSpeedAndMaterial() {
        var normal = new Vec3(0,0,3);
        var brush = new Vec3(3,0,.12);
        var panel = new Dent("body",Vec3.ZERO,FACE,.45,.09);
        var body = HullImpact.THROWN_BODY;
        var block = HullImpact.THROWN_BLOCK;
        var soft = new PlateImpact(body,4,body.force(14,.7F,normal,FACE)).press(panel);
        var hard = new PlateImpact(block,2,block.force(14,.7F,normal,FACE)).press(panel);
        assertTrue(soft.depth()<hard.depth() && soft.radius()>hard.radius());
        assertTrue(block.force(14,.7F,brush,FACE)<block.force(14,.7F,normal,FACE));
        assertTrue(block.force(14,.1F,normal,FACE)<block.force(14,1F,normal,FACE));
    }
}
