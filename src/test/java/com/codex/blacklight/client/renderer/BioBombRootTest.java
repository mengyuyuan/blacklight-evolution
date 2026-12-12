package com.codex.blacklight.client.renderer;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BioBombRootTest {
    private static final Vec3 X=new Vec3(1,0,0), Y=new Vec3(0,1,0), Z=new Vec3(0,0,1);

    @Test void newBranchesOnlyBeginOnAnAlreadyGrownParent() {
        for (Vec3 n:List.of(X,Y,Z,X.scale(-1),Y.scale(-1),Z.scale(-1))) {
            for (int seed=0;seed<32;seed++) {
                var calls=new AtomicInteger();
                var roots=BioBombWallMesh.plan(n,seed,.76,p->{ calls.incrementAndGet(); return true; });
                assertTrue(calls.get()<=32);
                assertTrue(roots.length>=4);
                assertTrue(roots[0].path().length>roots[1].path().length);
                for (int j=0;j<roots.length;j++) {
                    var r=roots[j];
                    assertNull(r.reveal(r.at(),Vec3.ZERO,n,.13));
                    for (var p:r.path()) assertEquals(0,p.dot(n),1.e-9);
                    if (j<2) continue;
                    assertTrue(r.path()[0].lengthSqr()>.001);
                    boolean reached=false;
                    for(int k=0;k<j;k++) {
                        var stem=roots[k];
                        for (int m=1;m<stem.path().length;m++)
                            if (stem.path()[m].equals(r.path()[0]) && stem.arrival(m)<r.at()) reached=true;
                    }
                    assertTrue(reached,"a side root appeared before its junction");
                }
            }
        }
    }

    @Test void aCrackStopsGrowthEvenWithSolidSurfaceBeyondIt() {
        var noSupport=BioBombWallMesh.plan(X,2,1,p->false);
        assertEquals(0,noSupport.length);
        var roots=BioBombWallMesh.plan(X,2,1,p->p.length()<.42 || p.length()>.86);
        assertTrue(roots.length>0);
        for (var root:roots)
            for (var p:root.path()) assertTrue(p.length()<.42);
    }

    @Test void openingAndRecoilRevealSubsegmentsOfTheSameSupportedPath() {
        Vec3 point=new Vec3(-6.25,1.2,.875);
        var stem=BioBombWallMesh.plan(X,23,1,p->true)[0];
        double t=stem.arrival(3)+.25*stem.step();
        var partial=stem.reveal(t,point,X,.14);
        assertEquals(5,partial.length);
        var expected=point.add(stem.path()[3].lerp(stem.path()[4],.25));
        assertTrue(expected.distanceToSqr(partial[4])<1.e-12);
        var full=stem.reveal(1,point,X,.14);
        assertEquals(stem.path().length,full.length);
        assertArrayEquals(partial,stem.reveal(t,point,X,.14));
        for (var p:full) assertTrue(p.subtract(point).dot(X)>=0);
    }

    @Test void spindleJoinsTheShaftAtBothEndsAndNeverCrossesTheContactPlane() {
        for (Vec3 n:List.of(X,Y,Z,Y.scale(-1))) {
            Vec3 tangent=n.cross(new Vec3(.35,.72,.48)).normalize();
            for(int seed=0;seed<20;seed++) {
                var shaft=BioBombWallMesh.strand(n.scale(.12).add(tangent.scale(3)),Vec3.ZERO,n,seed,20,.2,12);
                int offset=2+(seed&3);
                var spindle=BioBombWallMesh.spindle(shaft,offset,n,seed,.32);
                assertEquals(shaft[offset],spindle[0]);
                assertEquals(shaft[offset+6],spindle[6]);
                for (var p:spindle) assertTrue(p.dot(n)>-1.e-8);
            }
        }
    }
}
