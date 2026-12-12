package com.codex.blacklight.infection;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.codex.blacklight.infection.TissueAdaptationState.Habitat;
import com.codex.blacklight.infection.TissueAdaptationState.Trait;

class TissueMoltTest {
    private record V(double x,double y,double z) {
        double dot(V v){return x*v.x+y*v.y+z*v.z;}
        V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
    }
    // The renderer composes the rotations in Y-X-Z order.
    private record Basis(V x,V y,V z) {
        static Basis at(double pitch,double yaw,double roll){
            double c=Math.cos(pitch),s=Math.sin(pitch),u=Math.cos(yaw),v=Math.sin(yaw);
            double l=Math.cos(roll),m=Math.sin(roll);
            return new Basis(new V(u*l+v*s*m,c*m,u*s*m-v*l),new V(v*s*l-u*m,c*l,u*s*l+v*m),
                    new V(v*c,-s,u*c));
        }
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
        @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int color){
            assertTrue(Float.isFinite(x+y+z+w+h+d+p+q+r)&&Math.min(w,Math.min(h,d))>0);
            cells.add(new Box(x,y,z,w,h,d,Basis.at(p,q,r),color));
        }
        @Override public void head(float x,float y,float z,float p,float q,float r,float size,float open){}
        void connected(){
            var pending=new ArrayList<>(cells);
            var linked=new ArrayList<Box>();
            linked.add(pending.remove(0));
            for(int i=0;i<linked.size();i++){
                var adjacent=linked.get(i);
                for(int k=pending.size()-1;k>=0;k--){
                    if(adjacent.touches(pending.get(k)))linked.add(pending.remove(k));
                }
            }
            assertTrue(pending.isEmpty(),()->"Detached dorsal bones "+pending);
        }
    }
    private static TissueMolt sample(int branch,Trait trait,Habitat habitat,int stage,boolean elite,float at,float time,float hit){
        var state=new TissueAdaptationState(branch,trait,habitat,true,elite,100,"",stage);
        return new TissueMolt(state,1,at,time,time*.6662F,1,hit);
    }
    private static Model draw(TissueMolt molt,boolean external){
        var model=new Model();
        model.box(0,6,0,8,8,10,0,0,0,0);
        molt.mount(model,0,6,0,8,8,10,external);
        return model;
    }
    @Test void groundedParentsStayFixedWhileTheSpineCompressesThenReleases(){
        var shift=new TissueAdaptation.Shift(1,1,1,0,0,0);
        var spine=new TissueTopology.Joint(0,TissueTopology.Role.TRUNK,0,0);
        var leg=new TissueTopology.Joint(1,TissueTopology.Role.LEG,1,0);
        var early=sample(0,Trait.NONE,Habitat.NONE,1,false,.31F,0,0);
        var late=sample(0,Trait.NONE,Habitat.NONE,1,false,.74F,0,0);
        assertTrue(early.heightScale()<.91F&&early.fold()>.6F&&late.heightScale()>1.06F);
        assertSame(shift,early.pose(spine,shift,true));
        assertSame(shift,early.pose(leg,shift,false));
        assertTrue(early.pose(spine,shift,false).sy()<1);
        assertTrue(late.pose(spine,shift,false).sy()>1);
        for(float t:new float[]{0,1}){
            var endpoint=sample(1,Trait.GRIP,Habitat.CAVE,1,false,t,0,0);
            assertEquals(1,endpoint.heightScale(),1e-6F);
            assertSame(shift,endpoint.pose(spine,shift,false));
        }
    }
    @Test void foldingJointsStayConnectedAndWithinBudget(){
        for(int branch=0;branch<3;branch++)for(var habitat:Habitat.values())for(var trait:Trait.values()){
            for(int i=0;i<=8;i++){
                float at=i*.125F;
                var v=sample(branch,trait,habitat,3,true,at,i*6,i%2);
                var mesh=draw(v,false);
                assertTrue(mesh.cells.size()>10&&mesh.cells.size()<=35);
                assertTrue(mesh.cells.stream().allMatch(b->b.bottom()>=0));
                mesh.connected();
            }
        }
    }
    @Test void firstMoltEmergesInOrderAndDoesNotReplaceExternalAnatomy(){
        var start=sample(1,Trait.RUSH,Habitat.NETHER,1,false,0,0,0);
        var tear=sample(1,Trait.RUSH,Habitat.NETHER,1,false,.27F,0,0);
        var grown=sample(1,Trait.RUSH,Habitat.NETHER,1,false,1,0,0);
        assertEquals(1,draw(start,false).cells.size());
        assertTrue(draw(tear,false).cells.size()>1);
        assertTrue(draw(grown,false).cells.size()>draw(tear,false).cells.size());
        assertEquals(1,draw(grown,true).cells.size());
        assertEquals(1,draw(sample(2,Trait.CRUSH,Habitat.WATER,0,false,1,0,0),false).cells.size());
        var normal=sample(1,Trait.RUSH,Habitat.NETHER,3,false,1,0,0);
        var elite=sample(1,Trait.RUSH,Habitat.NETHER,3,true,1,0,0);
        assertTrue(draw(elite,false).cells.size()>draw(normal,false).cells.size());
        var rear=draw(elite,true);
        rear.connected();
        assertTrue(rear.cells.size()>15&&rear.cells.stream().allMatch(b->b.z<=0));
        assertNotEquals(rear.cells,draw(sample(1,Trait.RUSH,Habitat.NETHER,3,true,1,9,1),true).cells);
    }
    @Test void habitatChangesTheActualLeversAndAnimatedTrunkCarriesBothShoulders(){
        Set<List<Box>> forms=new HashSet<>();
        for(var habitat:Habitat.values()){
            var v=sample(2,Trait.GRIP,habitat,3,true,1,7,0);
            var model=new Model();
            var body=v.body(model,18);
            body.box(4,12,2,9,8,8,0,0,0,0);
            body.finish();
            model.connected();
            forms.add(model.cells.stream().map(b->new Box(b.x,b.y,b.z,b.w,b.h,b.d,b.basis,0)).toList());
        }
        assertEquals(Habitat.values().length,forms.size());
    }
}
