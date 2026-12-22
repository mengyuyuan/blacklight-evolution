package com.codex.blacklight.military.vehicle;

import static org.junit.jupiter.api.Assertions.*;
import com.codex.blacklight.client.vehicle.VehicleCamera;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class VehicleGunneryTest {
    private static final Vec3 ZERO=Vec3.ZERO;
    private static Vec3 point(VehicleDefinition.Vec3 p){return new Vec3(p.x(),p.y(),p.z());}

    @Test void primaryAndOffsetSecondaryConvergeFromAllBearings(){
        var catalog=VehicleCatalog.loadDefault();
        var pos=new VehicleDefinition.Vec3(-56.77,65.25,37.24);
        for(String chassis:new String[]{"tank","apc"})for(boolean aux:new boolean[]{false,true}){
            var d=catalog.require(chassis);
            String slot=aux?"secondary":"primary";
            for(float hull:new float[]{0,74,-179})for(float turret:new float[]{-177,-45,0,64,178})
            for(float elevation:new float[]{-23,-4,0,12})for(double distance:new double[]{3.8,18,70}){
                var b=point(d.mountWorld("breech_"+slot,pos,hull,turret,elevation));
                var m=point(d.mountWorld("muzzle_"+slot,pos,hull,turret,elevation));
                var target=m.add(m.subtract(b).normalize().scale(distance));
                var result=VehicleAim.solve(d,point(pos),hull,target,aux);
                assertEquals(0,Mth.wrapDegrees(result.yaw()+hull+turret),.008,chassis+" "+slot);
                assertEquals(elevation,result.pitch(),.008);
                assertFalse(result.atLimit());
                var actual=point(d.mountWorld("muzzle_"+slot,pos,hull,-result.yaw()-hull,result.pitch()));
                assertTrue(actual.distanceTo(m)<.002);
            }
        }
    }
    @Test void bothViewsFollowElevationAndKeepTheSkyAccessible(){
        for(String name:new String[]{"apc","tank"}){
            var d=VehicleCatalog.loadDefault().require(name);
            for(String seat:new String[]{"driver","gunner"})for(boolean first:new boolean[]{true,false})
            for(float pitch:new float[]{-19,0,8,17})for(float yaw:new float[]{-179,-44,0,114}){
                var sight=VehicleCamera.sight(d,seat,ZERO,71,-159,15,yaw,pitch,first);
                assertEquals(yaw,sight.yaw(),.0001);
                assertEquals(pitch,sight.pitch(),.0001);
                assertTrue(sight.position().y>d.height());
                var other=VehicleCamera.sight(d,seat,ZERO,71,27,-23,yaw,pitch,first);
                assertEquals(sight.position(),other.position());
                if(!first)assertTrue(sight.position().subtract(sight.pivot()).length()>d.length()*.65);
            }
        }
    }
    @Test void shortestArcIsBoundedAndNeverOvershoots(){
        float yaw=175,pitch=0;
        for(int i=0;i<12;i++){
            var a=VehicleAim.traverse(true,yaw,pitch,-95,75);
            assertTrue(a.yaw()>=yaw&&a.yaw()-yaw<=7.5001&&Math.abs(a.pitch()-pitch)<=3.80001);
            yaw=Mth.wrapDegrees(a.yaw());pitch=a.pitch();
        }
        assertEquals(-95,yaw,.001);
        assertEquals(15,pitch);
        for(int i=0;i<10;i++){
            var a=VehicleAim.traverse(false,yaw,pitch,175,-88);yaw=Mth.wrapDegrees(a.yaw());pitch=a.pitch();
        }
        assertEquals(175,yaw,.001);
        assertEquals(-25,pitch);
        var fine=VehicleAim.traverse(true,0,0,-.017,.023);
        assertEquals(-.017,fine.yaw(),.0001);assertEquals(.023,fine.pitch(),.0001);
    }
    @Test void fastTapWaitsForTheBoreAndCanOnlyFireOnce(){
        var t=new VehicleAim.Trigger();
        var point=new VehicleAim.Bearing(30,0);
        assertFalse(t.fire(1,true,true,point,0,0));
        assertFalse(t.fire(2,false,true,point,7.5f,0));
        assertFalse(t.fire(3,false,true,point,15,0));
        assertTrue(t.fire(4,false,true,point,22.5f,0));
        assertFalse(t.fire(5,false,true,point,30,0));
        assertTrue(t.fire(6,true,true,new VehicleAim.Bearing(179,2),-179,0));
    }
    @Test void staleClicksNeverFireAfterSwingReloadRetargetOrSeatChange(){
        var t=new VehicleAim.Trigger();
        var point=new VehicleAim.Bearing(-159,2);
        assertFalse(t.fire(0,true,true,point,0,0));
        assertFalse(t.fire(9,false,true,point,-159,2));
        assertFalse(t.fire(10,true,false,point,-159,2));
        assertFalse(t.fire(11,false,true,point,-159,2));
        assertFalse(t.fire(12,true,true,point,0,0));
        assertFalse(t.fire(13,false,true,new VehicleAim.Bearing(-142,2),-142,2));
        assertFalse(t.fire(14,true,true,point,0,0));
        t.clear();
        assertFalse(t.fire(15,false,true,point,-159,2));
    }
    @Test void zoomDoublesFocalLengthWithoutMutatingOptions(){
        for(double original:new double[]{41,70,90,110}){
            assertEquals(original,VehicleCamera.zoomFov(original,1),.0001);
            double zoomed=VehicleCamera.zoomFov(original,2);
            assertEquals(2,Math.tan(Math.toRadians(original*.5))/Math.tan(Math.toRadians(zoomed*.5)),1e-4);
        }
    }
    @Test void pressureDecaysAndCutsOffWithoutCameraDrift(){
        for(var type:VehicleDestruction.Chassis.values()){
            var near=VehicleDestruction.pressure(type,1,1);
            assertTrue(near>0&&near<1.4);
            assertTrue(VehicleDestruction.pressure(type,1,6)<near);
            assertEquals(0,VehicleDestruction.pressure(type,1,45),.000001);
            assertEquals(0,VehicleDestruction.pressure(type,-1,0));
            assertEquals(0,VehicleDestruction.pressure(type,10,0));
        }
    }
    @Test void apAndHeHaveDifferentCompressionAndSettle(){
        var he=VehicleFeedbackMotion.sample("tank_he",.65,-1,0,-1,0,ZERO);
        var ap=VehicleFeedbackMotion.sample("tank_ap",.65,-1,0,-1,0,ZERO);
        var ac=VehicleFeedbackMotion.sample("autocannon",.65,-1,0,-1,0,ZERO);
        assertTrue(ap.primaryRecoil()>he.primaryRecoil()&&he.primaryRecoil()>ac.primaryRecoil()*3);
        assertEquals(0,VehicleFeedbackMotion.sample("tank_ap",18,-1,0,-1,0,ZERO).primaryRecoil());
    }
}
