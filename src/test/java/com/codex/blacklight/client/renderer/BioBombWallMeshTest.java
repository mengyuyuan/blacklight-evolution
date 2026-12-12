package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.BioBombAnchor;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BioBombWallMeshTest {
    @Test void anchoredSpanKeepsBothEndpointsAndStaysInFrontOfEveryFace() {
        for (var n : List.of(new Vec3(1,0,0),new Vec3(-1,0,0),new Vec3(0,0,1),
                new Vec3(0,0,-1),new Vec3(0,1,0),new Vec3(0,-1,0))) {
            var end=new Vec3(-3.1,.5,1);
            var tangent=n.cross(new Vec3(.7,.2,.8)).normalize();
            for (double depth : new double[]{.18,1,8}) {
                Vec3 start=end.add(n.scale(depth)).add(tangent.scale(3.8));
                for (int frame=0;frame<88;frame++) {
                    var arc=BioBombWallMesh.strand(start,end,n,frame*.37,frame,frame>=56?1:0,12);
                    assertEquals(start,arc[0]);
                    assertEquals(end,arc[12]);
                    for (var v : arc) assertTrue(v.subtract(end).dot(n)>-1.e-7);
                }
            }
        }
    }

    @Test void releaseIsStaggeredAndLeavesTimeForTheLastRootToDissolve() {
        for (int id=0;id<72;id++) {
            assertEquals(0,BioBombWallMesh.release(9,id));
            assertEquals(1,BioBombWallMesh.release(BioBombAnchor.RESIDUE_TICKS-2,id));
            double last=0;
            for (int i=0;i<32;i++) {
                double t=BioBombWallMesh.release(i,id);
                assertTrue(t>=last && t<=1);
                last=t;
            }
        }
        assertTrue(BioBombWallMesh.release(15,0)>BioBombWallMesh.release(15,5));
    }

    @Test void twoPropsFollowSixteenTargetsAndLateJoinDoesNotReplayTheBlast() {
        var links=new BioBombWeb.Links();
        int[] ids=IntStream.range(123,141).toArray();
        String text=IntStream.of(ids).mapToObj(Integer::toString).collect(Collectors.joining(":"));
        links.read(";!A:11/2/1/0/0;@123456:"+text,Collections.nCopies(19,Vec3.ZERO));
        assertArrayEquals(ids,links.ids);
        links.read(";!R:11/2/1/0/0;@123456",List.of(Vec3.ZERO));
        assertEquals(0,links.ids.length);
        assertEquals(76.25,links.age(123532,1,56,.25F));
    }
}
