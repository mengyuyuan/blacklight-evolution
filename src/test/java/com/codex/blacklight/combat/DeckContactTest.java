package com.codex.blacklight.combat;

import com.codex.blacklight.military.vehicle.VehicleDeformation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeckContactTest {
    @Test void highLockAvoidsTheRimWhileLowSideApproachesAreNotPulledUp(){
        Vec3 top=new Vec3(3,3.4,5);
        assertNull(AirDescent.roofAim(new Vec3(3,2.9,0),top));
        assertEquals(new Vec3(3.16,3.4,5),AirDescent.roofAim(new Vec3(3.16,7,5),top));
        for(Vec3 feet:List.of(new Vec3(3,23,-12),new Vec3(15,9,11),new Vec3(1,3.4,8))){
            var point=AirDescent.roofAim(feet,top);
            assertEquals(3.4,point.y);
            assertEquals(.32,top.distanceTo(point),1.e-7);
            assertTrue(top.subtract(feet).dot(point.subtract(feet))>0);
        }
    }

    @Test void angleOfAttackBreaksTiesOnRotatedArmorCorners(){
        var up=new Vec3(0,1,0);
        for(float angle:new float[]{0,.003F,.37F,1.62F,3.7F}){
            var right=new Vec3(1,0,0).yRot(angle);
            var front=new Vec3(0,0,1).yRot(angle);
            var center=new Vec3(5,117.7,-76);
            var plate=HydraContact.oriented(center,new Vec3(2,1.7,4),right,up,front);
            var corner=center.add(right.scale(2)).add(up.scale(1.7)).subtract(front.scale(4));
            assertTrue(HullImpact.normal(List.of(plate),corner,corner.add(0,1.6,0)).dot(up)>.999);
            assertTrue(HullImpact.normal(List.of(plate),corner,corner.subtract(front)).dot(front)<-.999);
            assertTrue(HullImpact.normal(List.of(plate),corner,corner.add(right)).dot(right)>.999);
            var side=corner.add(0,-.04,0).add(front.scale(.12));
            assertTrue(HullImpact.normal(List.of(plate),side,side.add(0,1.6,0)).dot(right)>.999);
        }
    }

    @Test void longDiagonalMaintainsAltitudeForTheLastStrikeWithoutHanging(){
        for(double gap:new double[]{4,11,16,26}){
            Vec3 delta=new Vec3(0,-12,gap);
            double speed=.12;
            int elapsed=0;
            while(!AirDescent.inReach(delta)){
                assertTrue(elapsed++<50);
                double dy=AirDescent.roofStep(delta,speed);
                assertTrue(dy<-.09 && dy>=-speed);
                var d=CombatMotion.chase(delta,.6,speed).add(0,dy,0);
                delta=delta.subtract(AirComboControl.limit(d,speed));
                speed=Math.min(1.28,speed+.11);
            }
            assertTrue(delta.y<-1.8);
        }
    }

    @Test void targetOverlapsTheRenderedUpperArmorOnEachNativeChassis(){
        for(String id:List.of("tank","apc","truck")){
            double height=id.equals("tank")?3.4:id.equals("apc")?3.3:3.7;
            Vec3 roof=new Vec3(0,height,0);
            for(int i=0;i<8;i++){
                Vec3 feet=new Vec3(0,13,-6).yRot((float)(i*Math.PI/4));
                Vec3 q=AirDescent.roofAim(feet,roof);
                var hit=VehicleDeformation.contact(id,q,new Vec3(0,-1,0),0,0,32,320);
                assertNotNull(hit,id);
                var point=VehicleDeformation.toBody(id,hit.bone(),hit.point(),0,0);
                assertTrue(point.distanceTo(q)<.81,id+" "+point);
                assertTrue(hit.inward().y<-.60);
            }
        }
    }
}
