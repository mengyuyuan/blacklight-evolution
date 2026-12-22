package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.military.vehicle.VehicleDrivingAnimation.FramePose;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleRoadTest {
    @Test void rollingEnvelopeRotatesWithTheVehicleAndTracksHaveBroaderShoulders(){
        for(int i=-9;i<=9;i++){
            double x=.08*i,z=.22;
            double a=VehicleRoad.edgeDrop(x,z,1,0,false);
            assertEquals(a,VehicleRoad.edgeDrop(z,-x,0,1,false),1e-10);
            assertEquals(a,VehicleRoad.edgeDrop(-x,z,1,0,false),1e-10);
            assertTrue(a>=0);
        }
        assertTrue(VehicleRoad.edgeDrop(.26,0,1,0,true)<VehicleRoad.edgeDrop(.26,0,1,0,false));
        assertTrue(VehicleRoad.edgeDrop(.28,0,1,0,false)>VehicleRoad.edgeDrop(0,.28,1,0,false));
        assertEquals(0,VehicleRoad.edgeDrop(0,0,1,0,true));
    }
    @Test void cabinOffsetMatchesTheActualNestedModelTransformsAtAnyOrientation(){
        var p=new FramePose(0,0,0,2.86,-2.37,-.072,8.2,4.7,-.54,0,0,0,0,0,0);
        var body=new VehicleFeedbackMotion.Pose(p.pitchDeg(),p.rollDeg(),p.heaveBlocks(),0,0);
        for(int yaw:new int[]{-180,-105,0,60,90,175}){
            var delta=new Vec3(-1.12,2.42,2.76);
            var stack=new PoseStack();
            stack.translate(0,p.visualYOffset(),0);
            stack.mulPose(Axis.YP.rotationDegrees(yaw));
            stack.mulPose(Axis.XP.rotationDegrees((float)p.terrainPitchDeg()));
            stack.mulPose(Axis.ZP.rotationDegrees((float)p.terrainRollDeg()));
            stack.translate(0,body.heave(),0);
            stack.mulPose(Axis.ZP.rotationDegrees((float)body.roll()));
            stack.mulPose(Axis.XP.rotationDegrees((float)body.pitch()));
            stack.mulPose(Axis.YP.rotationDegrees(-yaw));
            var expected=stack.last().pose().transformPosition(delta.toVector3f());
            var actual=VehicleRide.point(delta,yaw,p,body);
            assertEquals(expected.x,actual.x,.00035);
            assertEquals(expected.y,actual.y,.00035);
            assertEquals(expected.z,actual.z,.00035);
        }
    }
    @Test void terrainTiltMovesTheMuzzleWithTheRecoilFrame(){
        for(var id:new String[]{"apc","tank"}){
            var model=new MilitaryVehicleModel(id);
            model.pose(49,-5,0);
            model.feedback(new VehicleFeedbackMotion.Pose(2,-2,-.05,.2,0));
            Vec3 local=model.anchorWorld("muzzle_primary",Vec3.ZERO,0);
            Vec3 origin=new Vec3(-47,103,71);
            Vec3 actual=model.anchorWorld("muzzle_primary",origin,-63,11,-8);
            var matrix=new org.joml.Matrix4f().rotateY((float)Math.toRadians(-63))
                    .rotateX((float)Math.toRadians(11)).rotateZ((float)Math.toRadians(-8));
            Vector3f delta=matrix.transformPosition(local.toVector3f());
            assertTrue(actual.distanceTo(origin.add(delta.x,delta.y,delta.z))<.0001);
        }
    }
    @Test void oneValveReleasePerBrakeAndOneKnockPerCompression(){
        var gate=new VehicleLoadAudio.Gate();
        assertFalse(gate.brake(1,.39));
        assertTrue(gate.brake(2,.63));
        for(int i=3;i<=32;i++)assertFalse(gate.brake(i,.9));
        assertFalse(gate.brake(33,0));
        assertTrue(gate.brake(34,.58));
        assertFalse(gate.brake(35,.09));
        assertFalse(gate.brake(36,.78));
        assertFalse(gate.strut(2,-.009,0));
        assertTrue(gate.strut(3,-.07,0));
        assertFalse(gate.strut(5,-.12,.5));
        assertFalse(gate.strut(12,-.07,0));
        assertFalse(gate.strut(16,.01,0));
        assertTrue(gate.strut(17,-.08,0));
        assertTrue(gate.strut(29,.06,.74));
    }
    @Test void rotorWakeFadesWithHeightAndTheSquareOfRpm(){
        assertEquals(.25,VehicleSurfaceEffects.wash(.5,0),1e-9);
        assertEquals(.5,VehicleSurfaceEffects.wash(1,2.9),1e-9);
        assertEquals(0,VehicleSurfaceEffects.wash(1,6));
        assertEquals(0,VehicleSurfaceEffects.wash(0,0));
        assertEquals(1,VehicleSurfaceEffects.wash(1.5,-.4));
    }
}
