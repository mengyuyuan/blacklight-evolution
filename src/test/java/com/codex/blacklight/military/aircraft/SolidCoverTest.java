package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.combat.HydraContact;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SolidCoverTest {
    @Test void oneQueryRemembersCellsButANewQuerySeesTheOpening(){
        var eye=new Vec3(.5,3.5,.5);
        var center=new BlockPos(0,3,6);
        var target=new AABB(.1,3.1,10,.9,3.9,12);
        int[] calls={0};
        var proof=new SolidCover(eye,center,Axis.Z,(x,y,z)->{
            calls[0]++;
            return x==0&&y==3&&z==6;
        });
        assertTrue(proof.hides(target));
        assertTrue(proof.hides(target));
        assertEquals(1,calls[0]);
        assertFalse(new SolidCover(eye,center,Axis.Z,(x,y,z)->false).hides(target));
        assertFalse(proof.hides(target.move(0,0,-5)));
        assertFalse(proof.hides(target.move(0,0,-20)));
        assertFalse(proof.hides(target.move(100,0,0)));
        assertFalse(new SolidCover(eye,new BlockPos(0,3,0),Axis.Z,(x,y,z)->true).hides(target));
    }

    @Test void aHoleOnAnyRayAlwaysKeepsThePanelInTheExactSearch(){
        var random=new Random(47853);
        for(Axis axis:Axis.values())for(int sign:new int[]{1,-1})for(int run=0;run<100;run++){
            var eye=new Vec3(-12+random.nextDouble(),-15+random.nextDouble(),2+random.nextDouble());
            double travel=sign*(10+random.nextDouble()*10);
            var center=eye.add(axis==Axis.X?travel:random.nextDouble()*6-3,
                    axis==Axis.Y?travel:random.nextDouble()*6-3,axis==Axis.Z?travel:random.nextDouble()*6-3);
            var panel=new AABB(center,center).inflate(1.6,1.2,1.35);
            var point=center.add(random.nextDouble()*3-1.5,random.nextDouble()*2-1,random.nextDouble()*2-1);
            var blocker=BlockPos.containing(eye.lerp(center,.43));
            double distance=axis.choose(blocker.getX(),blocker.getY(),blocker.getZ())+.5-axis.choose(eye.x,eye.y,eye.z);
            var ray=point.subtract(eye);
            var gap=BlockPos.containing(eye.lerp(point,distance/axis.choose(ray.x,ray.y,ray.z)));
            var entire=new SolidCover(eye,blocker,axis,(x,y,z)->true);
            var broken=new SolidCover(eye,blocker,axis,(x,y,z)->x!=gap.getX()||y!=gap.getY()||z!=gap.getZ());
            assertTrue(entire.hides(panel));
            assertFalse(broken.hides(panel));
        }
    }

    @Test void closestSurfaceKeepsTheExactLimitAndLastPanelOnTies(){
        var right=new Vec3(1,0,0);
        var up=new Vec3(0,1,0);
        var front=new Vec3(0,0,1);
        var half=new Vec3(.5,.5,.5);
        var panels=List.of(HydraContact.oriented(right.scale(-2),half,right,up,front),
                HydraContact.oriented(right.scale(2),half,right,up,front));
        assertEquals(new Vec3(1.5,0,0),HelicopterSkinContact.nearestWithin(panels,Vec3.ZERO,2.25));
        assertNull(HelicopterSkinContact.nearestWithin(panels,Vec3.ZERO,Math.nextDown(2.25)));
        assertNull(HelicopterSkinContact.nearestWithin(List.of(),Vec3.ZERO,1000));
    }

    @Test void nearestMatchesExhaustiveAffineHullAtChangingBearings(){
        var random=new Random(7419);
        var boxes=new ArrayList<HydraContact.Box>();
        for(int i=0;i<45;i++){
            float yaw=random.nextFloat()*6.28f;
            boxes.add(HydraContact.affine(new Vec3(random.nextDouble()*5,random.nextDouble(),random.nextDouble()*7),
                    new Vec3(.25,.35,.63),new Vec3(1,0,0).yRot(yaw),new Vec3(.12,1,0),new Vec3(0,0,1).yRot(yaw)));
        }
        for(int i=0;i<120;i++){
            var from=new Vec3(random.nextDouble()*25-10,random.nextDouble()*6-3,random.nextDouble()*25-10);
            Vec3 expected=null;
            double limit=i%2==0?128:25,best=limit;
            for(var panel:boxes){
                var point=panel.nearest(from);
                double distance=from.distanceToSqr(point);
                if(distance<=best){expected=point;best=distance;}
            }
            assertEquals(expected,HelicopterSkinContact.nearestWithin(boxes,from,limit));
        }
    }

    @Test void broadPhaseKeepsEveryOriginalRotatedCorner(){
        var at=new Vec3(-25.1,138,8.4);
        for(int i=-1440;i<=1440;i++){
            float yaw=i*.25f;
            double s=Math.sin(Math.toRadians(yaw)),c=Math.cos(Math.toRadians(yaw));
            double minX=Double.POSITIVE_INFINITY,minZ=minX,maxX=Double.NEGATIVE_INFINITY,maxZ=maxX;
            for(double x:new double[]{-3.1,3.1})for(double z:new double[]{-6.4,4.9}){
                minX=Math.min(minX,x*c+z*s);maxX=Math.max(maxX,x*c+z*s);
                minZ=Math.min(minZ,z*c-x*s);maxZ=Math.max(maxZ,z*c-x*s);
            }
            assertEquals(new AABB(at.x+minX,at.y,at.z+minZ,at.x+maxX,at.y+3.75,at.z+maxZ),
                    HelicopterMovementClearance.envelope(at,yaw,false));
            assertEquals(new AABB(at.x-7,at.y+2.3,at.z-7,at.x+7,at.y+5.8,at.z+7),
                    HelicopterMovementClearance.envelope(at,yaw,true));
        }
    }
}
