package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueCraniumTest {
    private record Part(float x,float y,float z,float dx,float dy,float dz,
                        float pitch,float yaw,float roll,int color){}
    private static List<Part> parts(int kind,int side,float stage,float open){
        var list=new ArrayList<Part>();
        TissueCranium.draw((x,y,z,dx,dy,dz,p,q,r,c)->list.add(new Part(x,y,z,dx,dy,dz,p,q,r,c)),
                kind,side,stage,open,0x15151d,0x3e2b34,0x594254,0x942530,0xe3c597);
        return list;
    }

    @Test void mirrorAllProfilesWithinBudget(){
        for(int kind=0;kind<=4;kind++)for(int i=0;i<=4;i++){
            var right=parts(kind,1,i*.25F,1-i*.25F);
            var left=parts(kind,-1,i*.25F,1-i*.25F);
            assertEquals(right.size(),left.size());
            assertTrue(right.size()<42&&right.size()>0);
            assertEquals(2L,right.stream().filter(p->p.color==0xff3528&&p.z>2).count());
            assertEquals(2L,right.stream().filter(p->p.color==0xff3528&&Math.abs(p.x)>2).count());
            for(int j=0;j<right.size();j++){
                var p=right.get(j);var q=left.get(j);
                assertTrue(p.dx>0&&p.dy>0&&p.dz>0);
                assertTrue(Float.isFinite(p.x+p.y+p.z+p.dx+p.dy+p.dz+p.pitch+p.yaw+p.roll));
                assertEquals(p.color,q.color);
                assertArrayEquals(new float[]{p.x,p.y,p.z,p.dx,p.dy,p.dz,p.pitch,p.yaw,p.roll},
                        new float[]{-q.x,q.y,q.z,q.dx,q.dy,q.dz,q.pitch,-q.yaw,-q.roll},.00001F);
            }
        }
    }

    @Test void lowerJawRotatesAsOneAndEyesStayFixed(){
        for(int kind=0;kind<=4;kind++){
            var rest=parts(kind,1,1,0);
            var attack=parts(kind,1,1,1);
            assertNotEquals(rest,parts(kind,1,0,0));
            int moving=0;
            for(int i=0;i<rest.size();i++){
                var p=rest.get(i);var q=attack.get(i);
                if(p.color==0xff3528)assertEquals(p,q);
                if(p.equals(q))continue;
                moving++;
                assertEquals(p.x,q.x,.0001F);
                assertEquals(Math.hypot(p.y+1.04,p.z-.73),Math.hypot(q.y+1.04,q.z-.73),.0001);
                assertTrue(q.pitch>p.pitch);
            }
            assertTrue(moving>=3);
            assertEquals(parts(kind,1,0,0),parts(kind,1,Float.NaN,Float.NEGATIVE_INFINITY));
            assertEquals(attack,parts(kind,1,1.2F,1.3F));
        }
    }
}
