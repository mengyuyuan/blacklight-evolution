package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueTopology.Mode;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueAberrantsTest {
    private record Variant(Mode mode,String id) {}
    private static final List<Variant> TYPES=List.of(
            new Variant(ELASTIC,"minecraft:slime"),new Variant(ELASTIC,"minecraft:magma_cube"),
            new Variant(SHELLED,"minecraft:shulker"),new Variant(ORBITAL,"minecraft:blaze"),
            new Variant(ORBITAL,"minecraft:breeze"),new Variant(SEGMENTED,"minecraft:silverfish"),
            new Variant(SEGMENTED,"minecraft:endermite"));
    private record Box(float x,float y,float z,float w,float h,float d,float p,float a,float r,int color) {
        double[][] axes(){
            double c=Math.cos(p),s=Math.sin(p),u=Math.cos(a),v=Math.sin(a),l=Math.cos(r),m=Math.sin(r);
            return new double[][]{{u*l+v*s*m,c*m,u*s*m-v*l},{v*s*l-u*m,c*l,u*s*l+v*m},{v*c,-s,u*c}};
        }
        double radius(int axis){
            var basis=axes();
            return .5*(w*Math.abs(basis[0][axis])+h*Math.abs(basis[1][axis])+d*Math.abs(basis[2][axis]));
        }
    }
    private static List<Box> draw(Variant v,float clock,float pace,float hit,int side,float load) {
        List<Box> result=new ArrayList<>();
        var f=new TissueLineage(TissueCranium.HUNTER,side,load,load,load,load,load,load,load,
                load,load,load,load,load,TissueLineage.Style.BOUND);
        TissueAberrants.draw((x,y,z,w,h,d,p,a,r,c)->result.add(new Box(x,y,z,w,h,d,p,a,r,c)),
                v.mode,v.id,f,clock,clock*.56F,pace,hit,.8F*side,.4F*side);
        return result;
    }

    @Test void allFramesAreGroundedAndBoundedWithStableCellCounts() {
        for(var v:TYPES){
            int expected=draw(v,0,0,0,1,1).size();
            assertTrue(expected>=85 && expected<=216,()->v+" cell budget "+expected);
            double low=99,top=0,wide=0,longest=0;
            for(int i=0;i<48;i++) {
                var cells=draw(v,i*2.73F,i%3*.5F,(i%5)*.25F,i%2==0?1:-1,(i%4)/3F);
                assertEquals(expected,cells.size());
                assertEquals(cells.size(),new HashSet<>(cells).size());
                assertTrue(cells.stream().filter(b->b.color==0xff3528).count()>=2);
                double bottom=99;
                for(var b:cells){
                    assertTrue(Float.isFinite(b.x+b.y+b.z+b.w+b.h+b.d+b.p+b.a+b.r));
                    assertTrue(Math.min(b.w,Math.min(b.h,b.d))>.05);
                    bottom=Math.min(bottom,b.y-b.radius(1));
                    top=Math.max(top,b.y+b.radius(1));
                    wide=Math.max(wide,Math.abs(b.x)+b.radius(0));
                    longest=Math.max(longest,Math.abs(b.z)+b.radius(2));
                }
                low=Math.min(low,bottom);
                assertEquals(0,bottom,1e-4,v.id+" frame "+i);
            }
            assertTrue(top>=(v.mode==SEGMENTED?7:12) && top<=18.5,v.id+" height "+top);
            assertTrue(wide>=5 && wide<11,v.id+" half width "+wide);
            assertTrue(longest<13,v.id+" reach "+longest);
        }
    }

    @Test void motionAndInheritanceAffectGeometryWithoutChangingRepeatSamples() {
        for(var v:TYPES){
            var idle=draw(v,2,0,0,-1,1);
            assertEquals(idle,draw(v,2,0,0,-1,1));
            assertNotEquals(idle,draw(v,9,0,0,-1,1));
            assertNotEquals(idle,draw(v,2,0,1,-1,1));
            assertNotEquals(idle,draw(v,2,0,0,-1,0));
            if(v.mode!=SHELLED)assertNotEquals(idle,draw(v,2,1,0,-1,1));
        }
        assertTrue(draw(new Variant(PRESERVE,"fixture:unknown"),2,1,0,1,1).isEmpty());
        for(int v:new int[]{0,3,5}) assertNotEquals(draw(TYPES.get(v),2,1,0,1,1),draw(TYPES.get(v+1),2,1,0,1,1));
    }

    private static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    private static double[] cross(double[] a,double[] b){return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
    private static double size(double[] dir,double[][] axes,Box v) {
        return (Math.abs(dot(dir,axes[0]))*v.w+Math.abs(dot(dir,axes[1]))*v.h+Math.abs(dot(dir,axes[2]))*v.d)*.5;
    }
    private static double sep(double[] dir,double[][] a,double[][] b,Box v,Box w) {
        double x=dir[0]*(v.x-w.x)+dir[1]*(v.y-w.y)+dir[2]*(v.z-w.z);
        return Math.abs(x)-size(dir,a,v)-size(dir,b,w);
    }
    private static boolean miss(Box v,Box w,double[][] a,double[][] b){
        for(var dir:a)if(sep(dir,a,b,v,w)>.001)return true;
        for(var dir:b)if(sep(dir,a,b,v,w)>.001)return true;
        for(var i:a)for(var j:b)if(sep(cross(i,j),a,b,v,w)>.001)return true;
        return false;
    }
    /** Test all 15 separating axes for each pair. Even the outer rods should
     * connect by a visible path of cells to the central mass. */
    @Test void everyCellConnectsToTheBodyThroughRealOrientedBoxes() {
        for(var v:TYPES) for(int frame=0;frame<16;frame++) {
            var cells=draw(v,frame*2.3F,frame%3*.5F,(frame%5)*.25F,frame%2==0?1:-1,(frame%4)/3F);
            int n=cells.size();
            double[][][] axes=new double[n][][];
            for(int j=0;j<n;j++) axes[j]=cells.get(j).axes();
            int[] queue=new int[n];int start=0,end=1;
            boolean[] seen=new boolean[n];seen[0]=true;
            while(start<end) {
                int j=queue[start++];
                for(int q=0;q<n;q++) if(!seen[q]&&!miss(cells.get(j),cells.get(q),axes[j],axes[q])) {
                    seen[q]=true;queue[end++]=q;
                }
            }
            assertEquals(n,end,v.id+" disconnected at frame "+frame);
        }
    }
}
