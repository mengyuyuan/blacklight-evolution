package com.codex.blacklight.infection;

import java.util.*;
import static com.codex.blacklight.infection.TissueCore.*;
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

    private static TissueInheritance genes(double work,TissueCore... cores){
        Map<TissueCore,TissueInheritance.Organ> entries=new EnumMap<>(TissueCore.class);
        for(var core:cores)entries.put(core,new TissueInheritance.Organ(61,0,0,work,0,2));
        return new TissueInheritance(entries,1,0,false,null,1,entries.size());
    }
    private static TissueMolt expressed(String id,int branch,float progress,float time,TissueCore action,int remaining,
                                         boolean elite,TissueCore... cores){
        var state=new TissueAdaptationState(branch,Trait.NONE,Habitat.NONE,false,elite,10,"",3);
        var profile=TissueMorphProfile.sample(id,TissueCore.MUSCLE,genes(0,cores),state,action,remaining);
        return new TissueMolt(state,1,progress,time,time*.38F,.81F,.45F,profile);
    }
    private static List<Box> geometry(Model model){
        return model.cells.stream().map(b->new Box(b.x,b.y,b.z,b.w,b.h,b.d,b.basis,0)).toList();
    }
    @Test void everyHostKeepsItsOwnGeometryAndContinuousArticulation(){
        int count=0,fluid=0;
        Set<List<Box>> distinct=new HashSet<>();
        for(var frame:TissueMorphProfile.Frame.values()){
            if(frame==TissueMorphProfile.Frame.OTHER)continue;
            String id="minecraft:"+frame.name().toLowerCase(Locale.ROOT);
            assertEquals(frame,TissueMorphProfile.Frame.of(id));
            var profile=TissueMorphProfile.sample(id,TissueCore.MUSCLE,TissueInheritance.EMPTY,
                    new TissueAdaptationState(0,Trait.NONE,Habitat.NONE,false,false,0,"",3),null);
            if(profile.fluid())fluid++;
            count++;
            for(int branch=0;branch<3;branch++){
                for(int n=0;n<=4;n++){
                    float t=.25F*n;
                    var current=draw(expressed(id,branch,t,n*4.1F,null,0,true),false);
                    assertTrue(current.cells.size()<=44,id);
                    assertTrue(current.cells.stream().allMatch(c->c.bottom()>=-.001),id);
                    current.connected();
                    if(n==4&&branch==0)assertTrue(distinct.add(geometry(current)),id);
                }
            }
        }
        assertEquals(82,count);assertEquals(17,fluid);
        assertEquals(TissueMorphProfile.Frame.OTHER,TissueMorphProfile.Frame.of("custom:chicken"));
    }
    @Test void activatedSpecialistsDoNotReadPendingOrUnrelatedGenes(){
        var base=new TissueAdaptationState(0,Trait.NONE,Habitat.NONE,false,false,10,"",3);
        int count=0;
        for(var core:TissueCore.values())if(core.specialized()){
            count++;
            var previous=TissueMorphProfile.sample("minecraft:cow",TissueCore.MUSCLE,genes(2200,core),base,null);
            var current=TissueMorphProfile.sample("minecraft:cow",TissueCore.MUSCLE,genes(0,core),base,core,9);
            assertFalse(previous.has(core));assertTrue(current.has(core));
            assertEquals(1,Long.bitCount(current.specialized()));
            assertTrue(current.has(TissueCore.MUSCLE));
            assertEquals(.45F,current.pulse(),.0001);
            var v=expressed("minecraft:cow",0,1,8.4F,core,9,false,core);
            var model=draw(v,false);
            model.connected();
            var socket=new Model();
            socket.box(0,0,0,5,5,5,0,0,0,0);
            v.facial(socket,5,5,5);v.sole(socket,5,5,5);socket.connected();
        }
        assertEquals(37,count);
    }
    @Test void independentSystemsChangeTheSameAnimalWithoutChangingItsBranch(){
        var sets=List.of(new TissueCore[]{PATAGIAL_WING,VESTIBULAR_ORGAN,TENDON},
                new TissueCore[]{ROLLING_SHIELD,QUILL_FIELD,OSTEODERM},
                new TissueCore[]{SILK_GLAND,SPINNERET,ADHESIVE_PAPILLA},
                new TissueCore[]{CAUDAL_PROPULSOR,ELECTRORECEPTOR,LATERAL_LINE});
        var geometry=new HashSet<List<Box>>();
        var poses=new HashSet<TissueAdaptation.Shift>();
        var raw=new TissueAdaptation.Shift(1,1,1,0,0,0);
        var joint=new TissueTopology.Joint(0,TissueTopology.Role.TRUNK,0,0);
        for(var set:sets){
            var v=expressed("minecraft:wolf",1,1,5.37F,null,0,false,set);
            var model=draw(v,false);model.connected();
            assertTrue(geometry.add(geometry(model)));
            assertTrue(poses.add(v.pose(joint,raw,false)));
            assertSame(raw,v.pose(joint,raw,true));
            var repeat=expressed("minecraft:wolf",1,1,5.37F,null,0,false,set);
            assertEquals(model.cells,draw(repeat,false).cells);
            for(int n=1;n<8;n++)draw(expressed("minecraft:wolf",1,n/8F,n*4,set[0],9,false,set),false).connected();
        }
        var quiet=draw(expressed("minecraft:cow",1,1,7,null,0,false,ADHESIVE_PAPILLA),false);
        var pulse=draw(expressed("minecraft:cow",1,1,7,ADHESIVE_PAPILLA,9,false,ADHESIVE_PAPILLA),false);
        assertNotEquals(geometry(quiet),geometry(pulse));
    }
    @Test void allThreeBranchesRebuildWingedSwimmingAndMantledHosts(){
        var body=new TissueTopology.Joint(0,TissueTopology.Role.TRUNK,0,0);
        var state=new TissueAdaptationState(0,Trait.NONE,Habitat.NONE,false,false,1,"",3);
        int n=0;
        for(var frame:TissueMorphProfile.Frame.values()){
            String id="minecraft:"+frame.name().toLowerCase(Locale.ROOT);
            var f=TissueMorphProfile.sample(id,TissueCore.MUSCLE,TissueInheritance.EMPTY,state,null);
            if(!f.fluid())continue;
            n++;
            var mode=switch(frame.build){
                case BELL,SQUID -> TissueTopology.Mode.MANTLE;
                case SHOAL,CETACEAN,LENS -> TissueTopology.Mode.SWIMMER;
                default -> TissueTopology.Mode.WINGED;
            };
            var profile=TissueLineage.expression(TissueCranium.HUNTER,id,2,144000,TissueCore.MUSCLE,TissueInheritance.EMPTY);
            var distinct=new HashSet<List<Box>>();
            for(int branch=0;branch<3;branch++){
                var growth=new TissueAdaptation(mode,profile,144000,1,5,.7F,.81F,false,true,branch,id);
                var shape=new Model();
                growth.draw(shape,body,8,7,9);
                assertTrue(shape.cells.size()>8&&shape.cells.size()<80,id);
                assertTrue(distinct.add(geometry(shape)),id);
            }
        }
        assertEquals(17,n);
    }

    @Test void broadSurfacesClearTheShouldersEvenFromTheFront(){
        // Project onto the horizontal axis of a shallow three-quarter shot.
        V camera=new V(.809,0,-.588);
        var combinations=List.of(new TissueCore[]{PATAGIAL_WING,VESTIBULAR_ORGAN,TENDON},
                new TissueCore[]{ROLLING_SHIELD,QUILL_FIELD,OSTEODERM},
                new TissueCore[]{SILK_GLAND,SPINNERET,ADHESIVE_PAPILLA},
                new TissueCore[]{CAUDAL_PROPULSOR,ELECTRORECEPTOR,LATERAL_LINE});
        for(String id:List.of("minecraft:allay","minecraft:armadillo","minecraft:axolotl")){
            for(var set:combinations)for(int i=0;i<8;i++){
                var model=new Model();
                model.box(0,6,0,8,8,10,0,0,0,0);
                var v=expressed(id,0,1,i*3,set[0],i*2,false,set);
                v.headSocket(true);
                v.mount(model,0,6,0,8,8,10,false);
                model.connected();
                double outer=model.cells.get(0).radius(camera);
                long exposed=model.cells.stream().filter(b->Math.abs(camera.x*b.x+camera.z*b.z)+b.radius(camera)>outer+1).count();
                assertTrue(exposed>=4,id+" "+set[0]+" "+i);
                assertTrue(model.cells.stream().allMatch(b->b.bottom()>-.01),id+" "+set[0]);
            }
        }
    }
    @Test void matureMultiOrganHostsKeepCompletePairsAndEliteBonesInTheTrunkBudget(){
        for(var frame:TissueMorphProfile.Frame.values()){
            String id="minecraft:"+frame.name().toLowerCase(Locale.ROOT);
            for(var trait:List.of(Trait.NONE,Trait.GRIP)){
                var state=new TissueAdaptationState(2,trait,Habitat.WATER,true,true,10,"",3);
                var profile=TissueMorphProfile.sample(id,TissueCore.MUSCLE,genes(0,TissueCore.values()),state,ROLLING_SHIELD,8);
                var molt=new TissueMolt(state,1,1,7,1,.8F,.9F,profile);
                var mesh=draw(molt,false);
                mesh.connected();
                assertTrue(mesh.cells.size()<=129,id+" "+mesh.cells.size());
            }
        }
    }
}
