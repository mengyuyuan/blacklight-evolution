package com.codex.blacklight.combat;

import java.util.Random;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SweepBoundsTest {
    @Test void sweepCanCrossTheBodyEvenWhenBothEndsAreOutside() {
        var envelope=WeaponCutContact.SweepBounds.of(new AABB(-1,-1,-1,1,1,1),1);
        Vec3 a=new Vec3(-4,0,0), b=new Vec3(4,0,0), origin=Vec3.ZERO;
        assertFalse(envelope.outside(a,a,a,origin,b,b,b,origin));
        assertTrue(envelope.outside(a,a,a,origin,a,a,a,origin));
        assertFalse(envelope.outside(a,a,a,origin,a,a,a,new Vec3(-5,0,0)));
    }

    @Test void rotatedAndTranslatedHitsStayInsideTheBroadPhase() {
        var random=new Random(436734);
        var box=new AABB(-.31,.12,-.92,.53,1.17,.81).inflate(.025);
        for (int i=0;i<4000;i++) {
            double scale=.15+random.nextDouble()*8;
            var envelope=WeaponCutContact.SweepBounds.of(box,scale);
            var from=new Vec3(i%2==0?-28_000_000:12,75,13);
            var to=from.add(3.5,-.8,5);
            var t=random.nextDouble();
            var surface=new Vec3(box.maxX,box.minY,box.minZ).scale(scale).yRot(random.nextFloat()*6.3F);
            var step=new Vec3(7*random.nextDouble()-3.5,2*random.nextDouble(),-6);
            var a=from.add(surface).add(step.scale(-t));
            var b=to.add(surface).add(step.scale(1-t));
            assertFalse(envelope.outside(a,a,a,from,b,b,b,to));
        }
    }
}
