package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.model.VehicleWreck;
import com.codex.blacklight.client.model.VehicleWreckRig;
import com.codex.blacklight.client.vehicle.VehicleBreakup.Piece;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.codex.blacklight.military.vehicle.VehicleWreckImpulse;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import static com.codex.blacklight.client.vehicle.VehicleBreakup.Piece.*;
import static org.junit.jupiter.api.Assertions.*;

class VehicleWreckTest {
    private static final List<AABB> BLOCK=List.of(new AABB(0,0,0,1,1,1));
    private static final VehicleWreckPhysics.Terrain FLOOR=(x,y,z)->y<0?BLOCK:List.of();
    private static VehicleBreakup profile(Chassis type,int side){
        boolean heli=type==Chassis.HELICOPTER;
        var motion=new VehicleWreckImpulse(new Vec3(.035,heli?-.65:0,.167),side,.41,heli?-24*side:0,.72,heli?VehicleWreckImpulse.helicopterVariation(841,8):841);
        return new VehicleBreakup(type,motion);
    }
    @Test void impactQuantizationIsBoundedAndOlderReceiptsStaySafe(){
        var random=new Random(47893);
        for(int i=0;i<5000;i++){
            var v=new Vec3(random.nextDouble()*2-1,random.nextDouble()*2-1,random.nextDouble()*2-1);
            var hit=new VehicleWreckImpulse(v,v.x,v.z,38*v.y,Math.abs(v.y),i);
            var d=VehicleWreckImpulse.decode(hit.encode());
            assertEquals(hit.variation(),d.variation());
            assertEquals(hit.sideHit(),d.sideHit(),.034);
            assertEquals(hit.lengthHit(),d.lengthHit(),.034);
            assertEquals(hit.bank(),d.bank(),.751);
            assertEquals(hit.strength(),d.strength(),.034);
            assertTrue(d.travel().distanceTo(v)<.0174);
            assertEquals(hit.encode(),d.encode());
        }
        assertEquals(Vec3.ZERO,VehicleWreckImpulse.decode(37).travel());
        assertEquals(0,VehicleWreckImpulse.decode(-1).sideHit());
        assertEquals(-1,VehicleWreckImpulse.ground(Vec3.ZERO,Vec3.ZERO,new Vec3(.84,0,0),1,0).side());
        var bad=new VehicleWreckImpulse(new Vec3(99,Double.NaN,-12),Double.NaN,4,999,Double.NaN,-1);
        assertTrue(bad.travel().length()<1.8&&bad.bank()<=46.5&&Double.isFinite(bad.severity()));
    }
    private record AircraftParts(int fixed,int missile){
        int total(int remaining){return fixed+remaining*missile;}
    }

    // Count source cubes independently of VehicleWreckRig, including the nose
    // handholds. A stale total must not hide a duplicated or missing attachment.
    private static AircraftParts aircraftParts(){
        var names=new java.util.HashSet<String>();
        var stores=new java.util.HashMap<String,Integer>();
        try(var stream=java.util.Objects.requireNonNull(VehicleWreckTest.class.getResourceAsStream(
                "/assets/blacklight/military/helicopter-model.json"));
            var reader=new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)){
            var parts=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("parts");
            for(var entry:parts){
                var part=entry.getAsJsonObject();
                assertTrue(names.add(part.get("name").getAsString()));
                var bone=part.get("parent").getAsString();
                if(bone.startsWith("hellfire_"))stores.merge(bone,1,Integer::sum);
            }
        }catch(java.io.IOException e){throw new AssertionError(e);}
        for(int side:new int[]{-1,1})for(var part:List.of("handhold","inner_bracket","outer_bracket"))
            assertTrue(names.contains("nose_"+part+"_"+side));
        assertEquals(8,stores.size());
        assertEquals(1,stores.values().stream().distinct().count());
        int missile=stores.values().iterator().next();
        return new AircraftParts(names.size()-8*missile,missile);
    }

    @Test void eachAuthoredCubeIsAssignedOnceAndChassisSeparateAtTheCorrectJoints(){
        for(var type:Chassis.values())for(int s:new int[]{-1,1}){
            var rig=new VehicleWreckRig(profile(type,s),63,5,1.3f);
            int cubes=rig.assemblies().stream().mapToInt(VehicleWreckRig.Assembly::cubes).sum();
            var ids=rig.assemblies().stream().map(VehicleWreckRig.Assembly::id).collect(Collectors.toSet());
            assertTrue(ids.contains(HULL));
            assertTrue(ids.size()<=10);
            assertEquals(switch(type){case TANK -> 737;case APC -> 655;case TRUCK -> 331;
                case HELICOPTER -> aircraftParts().total(8);case UAV -> 260;},cubes,type::name);
            assertTrue(rig.assemblies().stream().allMatch(a->a.shape().pointCount()<=98&&a.shape().pointCount()>=4));
            switch(type){
                case TANK -> {assertTrue(ids.containsAll(List.of(TURRET,TRACK_BACK,TRACK_FRONT,TRACK_MIDDLE,WHEEL,SKIRT,SKIRT_FRONT,SKIRT_REAR)));assertFalse(ids.contains(RAMP));}
                case APC -> {assertTrue(ids.containsAll(List.of(ARMOUR_FRONT,ARMOUR_MIDDLE,ARMOUR_REAR,RAMP)));assertFalse(ids.contains(TURRET));}
                case TRUCK -> assertTrue(ids.containsAll(List.of(WHEEL,TARP,BONNET,DOOR)));
                case HELICOPTER -> assertTrue(ids.containsAll(List.of(HUB,BLADE_0,BLADE_1,BLADE_2,BLADE_3,TAIL,POD,DOOR)));
                case UAV -> assertTrue(ids.containsAll(List.of(ROTOR,SENSOR)));
            }
        }
    }
    @Test void identicalMeshPosesReuseGeometryButNeverMoveAnotherWreck(){
        var cache=new VehicleWreckRig.Cache();
        var b=profile(Chassis.TANK,1);
        var a=new VehicleWreck(b,Vec3.ZERO,51,34,5,0,cache);
        var second=new VehicleWreck(b,new Vec3(-2,5,3),-57,34,5,0,cache);
        var start=second.hull().position();
        assertSame(a.hull().shape(),second.hull().shape());
        assertNotSame(a.hull(),second.hull());
        for(int i=0;i<45;i++)a.advance(FLOOR,false);
        assertEquals(start,second.hull().position());
        assertEquals(0,second.age());
        var shared=cache.get(b,34,5,0);
        assertNotSame(shared,cache.get(b,34,8,0));
        assertNotSame(shared,cache.get(b,35,5,0));
        assertNotSame(shared,cache.get(profile(Chassis.TANK,-1),34,5,0));
        var rear=new VehicleBreakup(Chassis.TANK,new VehicleWreckImpulse(Vec3.ZERO,1,-1,0,1,3));
        assertNotSame(shared,cache.get(rear,34,5,0));
        assertSame(shared,cache.get(b,34,5,0));
        for(int angle=41;angle<=48;angle++)cache.get(b,angle,5,0);
        assertNotSame(shared,cache.get(b,34,5,0),"old poses must be evicted");
        var current=cache.get(b,34,5,0);
        cache.clear();
        assertNotSame(current,cache.get(b,34,5,0));
    }

    @Test void bankDoesNotTurnADiveIntoASidewaysLaunch(){
        for(int roll:new int[]{-35,35})for(int yaw:new int[]{0,30,90,177}){
            var fall=new VehicleBreakup(Chassis.HELICOPTER,new VehicleWreckImpulse(
                    new Vec3(.2,-.8,.34),1,0,roll,0,11));
            var rig=new VehicleWreck(fall,Vec3.ZERO,yaw,0,0,0);
            var expected=new Vec3(.2*.87,-.8,.34*.87).yRot((float)Math.toRadians(yaw));
            // A small chassis-local heave is independent of descent velocity.
            assertTrue(rig.hull().velocity().distanceTo(expected)<.022);
        }
    }

    @Test void fastDroneCarriesItsRotorAndSensorIntoTheBreakup(){
        var hit=new VehicleWreckImpulse(new Vec3(0,-.36,.95),-1,.2,0,.5,44);
        var rig=new VehicleWreck(new VehicleBreakup(Chassis.UAV,hit),new Vec3(0,20,0),90,0,0,0);
        rig.advance(FLOOR,false);
        for(var component:rig.components()){
            assertTrue(component.body().free());
            assertTrue(component.body().velocity().x>.37,component.id()::name);
        }
    }

    @Test void aCrashDoesNotPutFiredMissilesBackOnTheRacks(){
        var expected=aircraftParts();
        int previous=0,perMissile=0;
        for(int ammo=0;ammo<=8;ammo++){
            var hit=new VehicleWreckImpulse(Vec3.ZERO,-1,0,0,.6,VehicleWreckImpulse.helicopterVariation(91,ammo));
            var decoded=VehicleWreckImpulse.decode(hit.encode());
            assertEquals(ammo,decoded.remainingMissiles());
            var rig=new VehicleWreckRig(new VehicleBreakup(Chassis.HELICOPTER,decoded),0,0,0);
            int count=rig.assemblies().stream().mapToInt(VehicleWreckRig.Assembly::cubes).sum();
            assertEquals(expected.total(ammo),count);
            if(ammo==1)perMissile=count-previous;
            if(ammo>0){assertTrue(perMissile>0);assertEquals(previous+perMissile,count);}
            previous=count;
        }
        assertEquals(expected.total(8),previous);
        assertEquals(8,VehicleWreckImpulse.decode(0x137affL).remainingMissiles());
    }

    private static VehicleWreckPhysics body(Vec3 origin,Vec3 speed,Vec3 spin,VehicleBreakup.Material kind){
        var shape=new VehicleWreckShape.Builder();
        shape.box(new Vec3(-.27,0,-.36),new Vec3(.27,.5,.36));
        var launch=new VehicleBreakup.Launch(0,speed,spin,kind,null);
        return new VehicleWreckPhysics(shape.build(),launch,origin,new Quaternionf());
    }
    @Test void cameraHidesOnlyIntersectingDebrisAndKeepsThePhysics(){
        var m=body(new Vec3(0,1,0),Vec3.ZERO,Vec3.ZERO,VehicleBreakup.Material.PLATE);
        Vec3 center=m.position(),eye=center.add(0,0,-3),head=center.add(0,0,1);
        assertEquals(1,m.visibility(eye,eye,.5f));
        assertEquals(0,m.visibility(center,center,.5f));
        assertEquals(0,m.visibility(eye,head,.5f));
        assertEquals(1,m.visibility(eye,center.add(0,0,-1.2),.5f));
        float side=m.visibility(eye.add(.7,0,0),head.add(.7,0,0),.5f);
        assertTrue(side>0&&side<1);
        assertEquals(1,m.visibility(eye.add(2,0,0),head.add(2,0,0),.5f));
        assertEquals(center,m.position());
        assertEquals(Vec3.ZERO,m.velocity());
    }
    @Test void cameraCanSeeThroughGapsInRotatedParts(){
        var shape=new VehicleWreckShape.Builder();
        shape.box(new Vec3(-3,-.3,-.5),new Vec3(-1,.3,.5));
        shape.box(new Vec3(1,-.3,-.5),new Vec3(3,.3,.5));
        var launch=new VehicleBreakup.Launch(0,Vec3.ZERO,Vec3.ZERO,VehicleBreakup.Material.PLATE,null);
        var m=new VehicleWreckPhysics(shape.build(),launch,new Vec3(20000,90,-24000),new Quaternionf().rotationY(1.2f));
        assertEquals(1,m.visibility(m.point(new Vec3(0,0,-4)),m.point(new Vec3(0,0,1)),.3f));
        assertEquals(0,m.visibility(m.point(new Vec3(-2,0,-4)),m.point(new Vec3(-2,0,1)),.3f));
        assertEquals(1,m.visibility(m.point(new Vec3(1,0,-4)),m.point(new Vec3(5,0,0)),.3f));
        assertEquals(0,m.visibility(m.point(new Vec3(-4,-2,-2)),m.point(new Vec3(0,2,2)),.3f));
    }
    @Test void strongImpulseCannotCrossWallAndLandsOnSlabs(){
        var slab=List.of(new AABB(0,0,0,1,.5,1));
        VehicleWreckPhysics.Terrain terrain=(x,y,z)->x==2?BLOCK:y==0?slab:FLOOR.at(x,y,z);
        var m=body(new Vec3(0,1,0),new Vec3(.88,.04,.16),new Vec3(.1,.27,.19),VehicleBreakup.Material.PLATE);
        boolean bounced=false;
        for(int i=1;i<=155;i++){
            var hit=m.tick(terrain,m,i,false);
            if(hit!=null&&hit.normal().x<0)bounced=true;
            assertTrue(m.position().x<2,"crossed wall at "+i+" "+m.position());
            assertTrue(m.position().y>=.49);
        }
        assertTrue(bounced&&m.sleeping());
        assertTrue(m.position().y<.91);
        for(int i=156;i<=210;i++)m.tick(FLOOR,m,i,false);
        assertTrue(m.sleeping()&&m.position().y<.41,"wake when support disappears");
    }
    @Test void wetFragmentsLoseEnergyAndRubberReboundsHigher(){
        var same=new Vec3(.3,.16,.04);
        var dry=body(new Vec3(0,2,0),same,Vec3.ZERO,VehicleBreakup.Material.RUBBER);
        var wet=body(new Vec3(0,2,0),same,Vec3.ZERO,VehicleBreakup.Material.RUBBER);
        var heavy=body(new Vec3(0,2,0),same,Vec3.ZERO,VehicleBreakup.Material.CAST);
        double tire=0,steel=0;
        for(int tick=1;tick<=50;tick++){
            dry.tick(FLOOR,dry,tick,false);
            heavy.tick(FLOOR,heavy,tick,false);
            wet.tick(FLOOR,wet,tick,true);
            if(tick>9){
                tire=Math.max(tire,dry.velocity().y);
                steel=Math.max(steel,heavy.velocity().y);
            }
        }
        assertTrue(dry.position().x>wet.position().x*2);
        assertTrue(tire>steel,"rubber="+tire+", steel="+steel);
    }

    private static double bottom(VehicleWreck.Component c){
        var b=c.body();var rot=b.orientation(1);var center=b.shape().center;
        double[] min={Double.POSITIVE_INFINITY};
        c.mesh().visit(new PoseStack(),(pose,path,index,cube)->{
            for(int i=0;i<8;i++){
                var point=new Vector3f((i&1)==0?cube.minX:cube.maxX,(i&2)==0?cube.minY:cube.maxY,(i&4)==0?cube.minZ:cube.maxZ);
                pose.pose().transformPosition(point.mul(.0625f));
                point.sub((float)center.x,(float)center.y,(float)center.z);
                min[0]=Math.min(min[0],b.position().y+rot.transform(point).y);
            }
        });
        return min[0];
    }
    @Test void offAxisHitsAndDifferentRotorPhasesAlsoComeToRestOnTheRoad(){
        var failures=new java.util.ArrayList<String>();
        var random=new Random(786612L);
        for(var type:Chassis.values())for(int index=0;index<10;index++){
            boolean heli=type==Chassis.HELICOPTER;
            double side=index%2==0?-1:1;
            var travel=new Vec3(heli?-.079:0,heli?-.72:0,(index-4)*.085);
            int seed=heli?VehicleWreckImpulse.helicopterVariation(random.nextLong(),index%9):random.nextInt();
            var hit=new VehicleWreckImpulse(travel,side,(index-4)*.2,heli?-32*side:0,.95,seed);
            var wreck=new VehicleWreck(new VehicleBreakup(type,hit),new Vec3(2,type==Chassis.UAV?4:0,8),
                    index*37,117-23*index,6-index,random.nextFloat()*6.28f);
            for(int t=1;t<=180;t++)wreck.advance(FLOOR,false);
            for(var c:wreck.components()){
                if(c.body().launch().pinned())continue;
                double y=bottom(c);
                if(!c.body().sleeping()||y<-.012||y>.035)
                    failures.add(type+" "+index+" "+c.id()+" bottom="+y+" speed="+c.body().velocity().length());
            }
        }
        assertEquals(List.of(),failures);
    }

    @Test void productionMeshesFallSpinAndSettleOnTheirOwnSupportRatherThanTheChassisOrigin(){
        var failures=new java.util.ArrayList<String>();
        for(var type:Chassis.values())for(int s:new int[]{-1,1}){
            var profile=profile(type,s);
            var wreck=new VehicleWreck(profile,new Vec3(16000004.1,type==Chassis.UAV?8:0,-51264.4),31,42,-4,1.35f);
            int strikes=0;
            for(int tick=1;tick<=155;tick++){
                if(wreck.advance(FLOOR,false)!=null)strikes++;
                for(var c:wreck.components()){
                    var b=c.body();
                    assertTrue(b.orientation(.3f).isFinite()&&Double.isFinite(b.position().lengthSqr()));
                    assertTrue(b.position().distanceTo(b.position(0))<2.6,()->"unexpected teleport "+type+c.id());
                    assertEquals(tick>=b.launch().tick(),b.free());
                }
            }
            if(strikes<1)failures.add("no contact "+type);
            for(var c:wreck.components()){
                var b=c.body();
                double low=bottom(c);
                if(!b.launch().pinned()&&(!b.sleeping()||low<-.012||low>.035))
                    failures.add(type+" "+s+" "+c.id()+" y="+low+" sleep="+b.sleeping());
            }
        }
        assertEquals(List.of(),failures);
    }
}
