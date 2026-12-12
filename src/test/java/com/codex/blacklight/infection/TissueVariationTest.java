package com.codex.blacklight.infection;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueVariationTest {
    private record V(double x,double y,double z) {
        double dot(V v){return x*v.x+y*v.y+z*v.z;}
        V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
    }
    /** Same Y-X-Z composition as the renderer, including the secondary
     * transform of the jaw, teeth and eyes in the head's own local frame. */
    private record Basis(V x,V y,V z) {
        static Basis at(double pitch,double yaw,double roll){
            double c=Math.cos(pitch),s=Math.sin(pitch),u=Math.cos(yaw),v=Math.sin(yaw);
            double l=Math.cos(roll),m=Math.sin(roll);
            return new Basis(new V(u*l+v*s*m,c*m,u*s*m-v*l),new V(v*s*l-u*m,c*l,u*s*l+v*m),
                    new V(v*c,-s,u*c));
        }
        V transform(V p){
            return new V(x.x*p.x+y.x*p.y+z.x*p.z,x.y*p.x+y.y*p.y+z.y*p.z,x.z*p.x+y.z*p.y+z.z*p.z);
        }
        Basis child(Basis b){return new Basis(transform(b.x),transform(b.y),transform(b.z));}
    }
    private static final V UP=new V(0,1,0);
    private record Box(double x,double y,double z,double w,double h,double d,Basis basis,int color){
        double radius(V axis){
            return .5*(Math.abs(axis.dot(basis.x))*w+Math.abs(axis.dot(basis.y))*h+Math.abs(axis.dot(basis.z))*d);
        }
        double bottom(){return y-radius(UP);}
        boolean gap(Box b,V axis){
            double dist=Math.abs((x-b.x)*axis.x+(y-b.y)*axis.y+(z-b.z)*axis.z);
            return dist>radius(axis)+b.radius(axis)+.001;
        }
        boolean crosses(Box b,V a){
            return gap(b,a.cross(b.basis.x)) || gap(b,a.cross(b.basis.y)) || gap(b,a.cross(b.basis.z));
        }
        boolean touches(Box b) {
            return !(gap(b,basis.x)||gap(b,basis.y)||gap(b,basis.z)
                    ||gap(b,b.basis.x)||gap(b,b.basis.y)||gap(b,b.basis.z)
                    ||crosses(b,basis.x)||crosses(b,basis.y)||crosses(b,basis.z));
        }
    }

    private static final class Model implements TissueSkeleton.Rig {
        final List<Box> cells=new ArrayList<>();
        final TissueLineage f;
        final String id;final int branch;
        int head=-1,heads;
        Model(String id,int branch,int side,float stage) {
            this.id=id;this.branch=branch;
            f=new TissueLineage(TissueLineage.family(id),side,stage,stage,stage,stage,stage,stage,stage,
                    stage,stage,stage,stage,stage,TissueLineage.Style.DRIVE);
        }
        @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int rgb){
            cells.add(new Box(x,y,z,w,h,d,Basis.at(p,q,r),rgb));
        }
        @Override public void head(float x,float y,float z,float p,float q,float r,float size,float open){
            head=cells.size();heads++;
            Basis skull=Basis.at(p,q,r);
            TissueVariation.skull((a,b,c,w,h,d,rx,ry,rz,rgb)->{
                V t=skull.transform(new V(a,b,c));
                cells.add(new Box(x+t.x*size,y+t.y*size,z+t.z*size,w*size,h*size,d*size,
                        skull.child(Basis.at(rx,ry,rz)),rgb));
            },f,id,branch,.46F*f.stretch()+.34F*f.load()+.2F*f.old(),open);
        }
        BitSet connected() {
            int count=cells.size();
            var seen=new BitSet(count);
            seen.set(0);
            int[] order=new int[count];
            for(int from=0,to=1;from<to;from++) {
                var cell=cells.get(order[from]);
                for(int j=seen.nextClearBit(0);j<count;j=seen.nextClearBit(j+1)) if(cell.touches(cells.get(j))){
                    seen.set(j);order[to++]=j;
                }
            }
            return seen;
        }
    }

    @Test void cladeIsStableAcrossReloadsAndEachSpeciesCanTakeEveryPath(){
        for(String id:List.of("minecraft:chicken","minecraft:spider","minecraft:dolphin","minecraft:horse","minecraft:skeleton")){
            int[] seen=new int[3];
            for(int i=0;i<600;i++){
                var uuid=new UUID(72758,i);
                int k=TissueVariation.select(id,uuid);
                assertEquals(k,TissueVariation.select(id,UUID.fromString(uuid.toString())));
                seen[k]++;
            }
            for(int n:seen)assertTrue(n>130&&n<270);
        }
    }
    @Test void oldLineagesSplitWithoutLostContactOrBrokenJoints(){
        for(String name:"chicken wolf rabbit cat fox ocelot cow mooshroom goat hoglin zoglin pig zombie zombie_villager husk drowned".split(" ")){
            String id="minecraft:"+name;
            for(int k=1;k<=2;k++)for(int frame=0;frame<24;frame++){
                float stage=(frame%4)/3F,pace=frame%3*.5F;
                var m=new Model(id,k,frame%2==0?1:-1,stage);
                new TissueVariation(m,id,k,m.f,frame*3.45F,frame*.733F,pace,pace,frame/4%3*.5F,frame%3==0?1:0)
                    .draw((frame%5-2)*.42F,frame%2==0?.47F:-.42F);
                String msg=id+" "+k+" @"+frame;
                assertTrue(m.cells.size()>50&&m.cells.size()<265,msg+" count "+m.cells.size());
                var seen=m.connected();
                assertEquals(m.cells.size(),seen.cardinality(),msg+" disconnected "+seen.nextClearBit(0));
                double sole=Double.POSITIVE_INFINITY;
                for(var c:m.cells){
                    assertTrue(Double.isFinite(c.bottom()+c.x+c.z)&&Math.min(c.w,Math.min(c.h,c.d))>0,msg);
                    sole=Math.min(sole,c.bottom());
                }
                assertEquals(0,sole,.005,msg+" floor");
            }
        }
    }
}
