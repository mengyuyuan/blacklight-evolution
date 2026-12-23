package com.codex.blacklight.client.renderer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupportClipTest {
    @Test void uncutFaceIsReusedAndOutsideFaceIsEmpty() {
        var face = List.of(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0));
        assertSame(face,RagdollTerrainSupport.clip(face,0,0,true));
        assertTrue(RagdollTerrainSupport.clip(face,0,2,true).isEmpty());
    }

    @Test void matchesAllEdgesIncludingContactsOnThePlane() {
        Random rng = new Random(160);
        for (int n=0;n<768;n++) {
            var face = new ArrayList<Vec3>();
            for (int i=0;i<4;i++) face.add(new Vec3(rng.nextInt(5)-2,rng.nextInt(5)-2,rng.nextInt(5)-2));
            for (int axis=0;axis<3;axis++) for (int sign : new int[]{1,-1}) {
                var expected=new ArrayList<Vec3>();
                double plane=(n&1)==0?0:.35;
                for (int i=0;i<4;i++) {
                    var a=face.get((i+3)%4);
                    var b=face.get(i);
                    double da=sign*(coord(a,axis)-plane), db=sign*(coord(b,axis)-plane);
                    if ((da<0)!=(db<0)) expected.add(a.lerp(b,da/(da-db)));
                    if (db>=0) expected.add(b);
                }
                var actual=RagdollTerrainSupport.clip(face,axis,plane,sign>0);
                assertEquals(expected.size(),actual.size());
                for(int i=0;i<actual.size();i++) assertEquals(0,actual.get(i).distanceToSqr(expected.get(i)),1e-15);
            }
        }
    }
    private static double coord(Vec3 p,int axis){return axis==0?p.x:axis==1?p.y:p.z;}
}
