package com.codex.blacklight.infection;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueRebody.Pattern;
import static com.codex.blacklight.infection.TissueTopology.Mode;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueRebodyTest {
    private record Variant(Mode mode,String id,Pattern pattern) {
        Variant(Mode mode,String id){this(mode,"minecraft:"+id,TissueRebody.choose(mode,"minecraft:"+id));}
    }
    private static final List<Variant> FORMS=List.of(
            new Variant(QUADRUPED,"horse"),new Variant(QUADRUPED,"camel"),new Variant(QUADRUPED,"sheep"),
            new Variant(QUADRUPED,"fixture:boar",TissueRebody.choose(QUADRUPED,"fixture:boar")),new Variant(QUADRUPED,"panda"),new Variant(QUADRUPED,"armadillo"),
            new Variant(QUADRUPED,"turtle"),new Variant(QUADRUPED,"frog"),new Variant(QUADRUPED,"axolotl"),
            new Variant(MANY_LEGGED,"sniffer"),new Variant(UPRIGHT,"fixture:stalker",TissueRebody.choose(UPRIGHT,"fixture:stalker")),new Variant(UPRIGHT,"skeleton"),
            new Variant(UPRIGHT,"enderman"),new Variant(UPRIGHT,"villager"),new Variant(UPRIGHT,"piglin"),
            new Variant(QUADRUPED,"creeper"),new Variant(UPRIGHT,"strider"),new Variant(MANY_LEGGED,"spider"),
            new Variant(LIMBLESS,"fixture:crawler",TissueRebody.choose(LIMBLESS,"fixture:crawler")));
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
        final Variant form;
        int head=-1,heads;
        Model(Variant form,int side,float stage) {
            this.form=form;
            f=new TissueLineage(form.pattern.skull,side,stage,stage,stage,stage,stage,stage,stage,
                    stage,stage,stage,stage,stage,TissueLineage.Style.DRIVE);
        }
        @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int rgb){
            cells.add(new Box(x,y,z,w,h,d,Basis.at(p,q,r),rgb));
        }
        @Override public void head(float x,float y,float z,float p,float q,float r,float size,float open){
            head=cells.size();heads++;
            Basis skull=Basis.at(p,q,r);
            TissueRebody.skull((a,b,c,w,h,d,rx,ry,rz,rgb)->{
                V t=skull.transform(new V(a,b,c));
                cells.add(new Box(x+t.x*size,y+t.y*size,z+t.z*size,w*size,h*size,d*size,
                        skull.child(Basis.at(rx,ry,rz)),rgb));
            },form.pattern,f,.46F*f.stretch()+.34F*f.load()+.2F*f.old(),open);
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
    private static Model sample(Variant v,int frame,float stage,float hit,float stagger,float pitch) {
        int side=(frame&1)==0?1:-1;
        var model=new Model(v,side,stage);
        float pace=frame%3*.5F;
        new TissueRebody(model,v.pattern,v.mode,v.id,model.f,frame*2.81F,frame*.53F,pace,pace,hit,stagger)
                .draw((frame%5-2)*.42F,pitch);
        return model;
    }

    @Test void supportedAnatomiesIncludeBothTwoAndFourLeggedVessels() {
        var expected=EnumSet.allOf(Pattern.class);
        expected.removeAll(EnumSet.of(Pattern.GEL,Pattern.HINGE,Pattern.ORBIT,Pattern.INSTAR));
        var found=EnumSet.noneOf(Pattern.class);
        for(var v:FORMS)found.add(v.pattern);
        assertEquals(expected,found);
        assertNull(TissueRebody.choose(PRESERVE,"fixture:unknown"));
        var two=sample(new Variant(UPRIGHT,"strider"),0,1,0,0,0);
        var four=sample(new Variant(QUADRUPED,"creeper"),0,1,0,0,0);
        assertEquals(Pattern.FUSE,two.form.pattern);
        assertEquals(Pattern.FUSE,four.form.pattern);
        long first=two.cells.stream().filter(c->Math.abs(c.bottom())<.001).count();
        long second=four.cells.stream().filter(c->Math.abs(c.bottom())<.001).count();
        assertTrue(first>0 && second>first);
    }

    @Test void singleArticulatedSkullAndFiniteLimbsAcrossSizes() {
        for(var v:FORMS) for(int frame=0;frame<9;frame++){
            var m=sample(v,frame,(frame%4)/3F,.5F,0,.2F);
            assertEquals(1,m.heads,v.id);
            assertTrue(m.head>0 && m.cells.size()>m.head && m.cells.size()<=256,v.id);
            assertTrue(m.cells.subList(m.head,m.cells.size()).stream().filter(c->c.color==0xff3528).count()>=2,v.id);
            for(var b:m.cells){
                assertTrue(Math.min(b.w,Math.min(b.h,b.d))>0 && Double.isFinite(b.x+b.y+b.z+b.w+b.h+b.d+b.bottom()),v.id);
                assertTrue(Math.max(Math.abs(b.x),Math.max(Math.abs(b.z),b.y))<3*v.pattern.height,v.id);
            }
        }
    }

    @Test void nativeGroundRemainsUnderTheFeetWhenTurningWalkingOrStriking() {
        for(var v:FORMS) for(int i=0;i<48;i++){
            var m=sample(v,i,(i%4)/3F,i%4==0?.5F:1,i<16?0:1,i%4==0?-.42F:.47F);
            double sole=Double.POSITIVE_INFINITY;
            for(int j=0;j<m.cells.size();j++){
                double low=m.cells.get(j).bottom();
                if(j<m.head)sole=Math.min(sole,low);
                assertTrue(low>=-.005,v.id+" frame "+i+" box "+j+" below floor "+low);
            }
            assertEquals(0,sole,.005,v.id+" hovering at "+i);
        }
    }

    @Test void shouldersHipsAndDigitsConnectThroughoutTheStride() {
        // Reachability through actual rotated volumes, including the world-space
        // head transform. Axis-aligned bounds alone would bridge a loose claw.
        for(var v:FORMS) for(int i=0;i<20;i++){
            var m=sample(v,i,(i%4)/3F,(i/4%3)*.5F,i%3==1?1:0,i%3==2?.47F:-.42F);
            var seen=m.connected();
            assertEquals(m.cells.size(),seen.cardinality(),
                    ()->v.id+" first detached box "+seen.nextClearBit(0));
        }
    }
}
