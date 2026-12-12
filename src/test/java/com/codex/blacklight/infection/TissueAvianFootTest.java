package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueAvianFootTest {
    private static final float EPS=.00001F;

    private record Box(float x,float y,float z,float dx,float dy,float dz) {
        float bottom(){return y-dy*.5F;}
        float top(){return y+dy*.5F;}
        float front(){return z+dz*.5F;}
        boolean touches(Box b){
            return Math.abs(x-b.x)<=(dx+b.dx)*.5F+EPS
                    &&Math.abs(y-b.y)<=(dy+b.dy)*.5F+EPS
                    &&Math.abs(z-b.z)<=(dz+b.dz)*.5F+EPS;
        }
    }

    private static List<Box> foot(float growth,float late) {
        var boxes=new ArrayList<Box>();
        TissueAvianFoot.emit(growth,late,(x,y,z,dx,dy,dz,tint)->boxes.add(new Box(x,y,z,dx,dy,dz)));
        return boxes;
    }

    @Test void everyGrowthStageIsOneConnectedFootWithinTheCellBudget() {
        for(int g=0;g<=10;g++)for(int l=0;l<=10;l++) {
            var boxes=foot(g/10F,l/10F);
            String stage="growth="+g/10F+" late="+l/10F;
            assertTrue(!boxes.isEmpty()&&boxes.size()<=20,stage+" cells="+boxes.size());
            float highest=Float.NEGATIVE_INFINITY;
            for(var b:boxes) {
                assertTrue(Float.isFinite(b.x)&&Float.isFinite(b.y)&&Float.isFinite(b.z)
                        &&Float.isFinite(b.dx)&&Float.isFinite(b.dy)&&Float.isFinite(b.dz)
                        &&b.dx>0&&b.dy>0&&b.dz>0,stage+" invalid cell "+b);
                assertTrue(b.bottom()>=-1F-EPS,stage+" underground "+b);
                highest=Math.max(highest,b.top());
            }
            assertTrue(highest>=1F-EPS,stage+" detached from leg socket");
            var reached=new ArrayList<Box>();
            reached.add(boxes.remove(0));
            for(int i=0;i<reached.size();i++) {
                var current=reached.get(i);
                for(int j=boxes.size()-1;j>=0;j--)
                    if(current.touches(boxes.get(j)))reached.add(boxes.remove(j));
            }
            assertTrue(boxes.isEmpty(),stage+" disconnected cells "+boxes);
        }
    }

    @Test void threeSeparateForwardTipsReachTheFloorThroughoutGrowth() {
        for(int g=0;g<=10;g++)for(int l=0;l<=10;l++) {
            var boxes=foot(g/10F,l/10F);
            String stage="growth="+g/10F+" late="+l/10F;
            boxes.sort(Comparator.comparingDouble(Box::front).reversed());
            assertFalse(boxes.isEmpty(),stage);
            assertEquals(-1F,boxes.get(0).bottom(),EPS,stage+" floating leading tip");
            // Inspect the foremost cell of each lateral toe, so a flat sole
            // and several grounded segments on one toe cannot count as three.
            var tips=new ArrayList<Box>();
            for(var b:boxes) {
                if(b.z<=.4F||Math.abs(b.bottom()+1F)>EPS)continue;
                if(boxes.stream().anyMatch(other->other.front()>b.front()+EPS
                        &&Math.abs(other.x-b.x)<other.dx*.5F-EPS))continue;
                if(tips.stream().noneMatch(t->Math.abs(t.x-b.x)<=(t.dx+b.dx)*.5F+EPS))
                    tips.add(b);
            }
            assertTrue(tips.size()>=3,stage+" forward ground contacts "+tips);
        }
    }
}
