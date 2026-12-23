package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleDentMeshTest {
    private static final int LIGHT=0xf000b0, OVERLAY=0xa0001;
    private static final Dent PANEL=new Dent("body",Vec3.ZERO,new Vec3(0,0,1),.6,.11);
    private record V(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz) {}
    private static class Capture {
        final List<V> vertices=new ArrayList<>();
        float x,y,z,u,v,nx,ny,nz;
        int color,overlay,light;
        final VertexConsumer target=(VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{
            switch (method.getName()) {
                case "vertex" -> { x=((Number)args[0]).floatValue(); y=((Number)args[1]).floatValue(); z=((Number)args[2]).floatValue(); }
                case "color" -> color=(int)args[0];
                case "uv" -> { u=(float)args[0]; v=(float)args[1]; }
                case "overlayCoords" -> overlay=(int)args[0];
                case "uv2" -> light=(int)args[0];
                case "normal" -> { nx=(float)args[0]; ny=(float)args[1]; nz=(float)args[2]; }
                case "endVertex" -> vertices.add(new V(x,y,z,color,u,v,overlay,light,nx,ny,nz));
            }
            return method.getReturnType()==void.class ? null : proxy;
        });
    }

    private static List<V> face(HullImpact kind, boolean chained, Matrix4f base, float depth, float half) {
        return face(kind,chained,base,depth,half,null);
    }

    private static List<V> face(HullImpact kind, boolean chained, Matrix4f base, float depth, float half,
                                com.codex.blacklight.client.renderer.ShaderQuads batch) {
        var out=new Capture();
        var dent=new PlateImpact(kind,33,1.3F).press(PANEL);
        var pose=new com.mojang.blaze3d.vertex.PoseStack();
        pose.last().pose().set(base);
        var mesh=batch==null ? new VehicleDentMesh(out.target,base,List.of(dent),false,null)
                : new VehicleDentMesh(out.target,pose,List.of(dent),batch);
        var normal=base.transformDirection(0,0,-1,new Vector3f()).normalize();
        for(int i=0; i<4; i++) {
            float u=i==1 || i==2 ? 1:0, v=i>=2 ? 1:0;
            int color=((0xb0+i)<<24) | (0xcc-i*4)<<16 | (0xb0-i)<<8 | 0x88;
            var p=base.transformPosition((2*u-1)*half,(2*v-1)*half,depth,new Vector3f());
            if (chained) {
                mesh.addVertex(p.x,p.y,p.z);
                mesh.setColor((color>>>16)&255,(color>>>8)&255,color&255,color>>>24);
                mesh.setUv(u,v);
                mesh.setUv1(OVERLAY&65535,OVERLAY>>>16);
                mesh.setUv2(LIGHT&65535,LIGHT>>>16);
                mesh.setNormal(normal.x,normal.y,normal.z);
                mesh.endVertex();
            } else {
                mesh.addVertex(p.x,p.y,p.z,color,u,v,OVERLAY,LIGHT,normal.x,normal.y,normal.z);
            }
        }
        return out.vertices;
    }

    @Test void undamagedBoxesKeepTheSameShaderVerticesAsFaceByFaceDeformation() throws Exception {
        var pages=new com.codex.blacklight.client.renderer.TestShaderPages();
        var slow=new com.codex.blacklight.client.renderer.TestShaderPages();
        var pose=new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(-8.2,3.7,-17.1);
        pose.mulPose(new Quaternionf().rotateXYZ(.26F,-.14F,.6F));
        try(var page=pages.batch();var reference=slow.batch()) {
            var fast=new VehicleDentMesh(null,pose,List.of(PANEL),page);
            var control=new VehicleDentMesh(null,pose,List.of(PANEL),reference);
            var far=new Vector3f[8];
            java.util.Arrays.setAll(far,i->pose.last().pose().transformPosition(8+i%2,(i>>1)%2,i>>2,new Vector3f()));
            assertSame(page,fast.undamagedBox(far));
            far[0].set(pose.last().pose().transformPosition(new Vector3f()));
            assertNull(fast.undamagedBox(far));
            // Hide the receiver behind the public interface to force the scalar path.
            var scalar=(VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                    new Class<?>[]{VertexConsumer.class},(proxy,method,args)->method.invoke(control,args));
            for(int i=0;i<80;i++){
                var cube=new net.minecraft.client.model.geom.ModelPart.Cube(0,0,i%4==0?-1:16+i,-2,-1,4,4,2,
                        0,0,0,i%3==0,64,64,java.util.EnumSet.allOf(net.minecraft.core.Direction.class));
                var box=com.codex.blacklight.client.renderer.CrowdDetail.Box.bake(cube);
                float green=i%7==0?.43F:1;
                box.draw(pose.last(),fast,LIGHT,OVERLAY,1,green,1,1,false);
                box.draw(pose.last(),scalar,LIGHT,OVERLAY,1,green,1,1,false);
            }
        }
        assertTrue(pages.received.size()>1);
        assertEquals(slow.received.size(),pages.received.size());
        for(int i=0;i<pages.received.size();i++)assertArrayEquals(slow.received.get(i),pages.received.get(i));
    }

    @Test void aDamagedHullKeepsPositionsNormalsUvsLightAndTintAcrossPages() throws Exception {
        var expected=new com.codex.blacklight.client.renderer.TestShaderPages();
        var actual=new com.codex.blacklight.client.renderer.TestShaderPages();
        var transform=new Matrix4f().translate(1,3,-7).rotateXYZ(.3F,.5F,-.6F);
        try (var nativeDraw=expected.batch(); var batch=actual.batch()) {
            for (float depth : new float[]{4,0}) for (var tool : HullImpact.values()) {
                var vertices=face(tool,false,transform,depth,1.2F);
                for (var v : vertices)
                    nativeDraw.vertex(v.x,v.y,v.z,v.color,v.u,v.v,v.overlay,v.light,v.nx,v.ny,v.nz);
                assertTrue(face(tool,true,transform,depth,1.2F,batch).isEmpty());
            }
        }
        assertTrue(expected.received.size()>1);
        assertEquals(expected.received.size(),actual.received.size());
        for (int i=0; i<expected.received.size(); i++)
            assertArrayEquals(expected.received.get(i),actual.received.get(i));
    }

    @Test void realFaceBucklesWithRaisedRimAndLightFollowsTheBentNormals() {
        var vertices=face(HullImpact.HAMMER,false,new Matrix4f(),0,2);
        assertTrue(vertices.size()>100);
        assertTrue(vertices.stream().anyMatch(v->v.z>.32F));
        assertTrue(vertices.stream().anyMatch(v->v.z<-.04F));
        assertTrue(vertices.stream().anyMatch(v->Math.abs(v.nx)>.2));
        for(var v:vertices) {
            assertTrue(v.nz<=0);
            assertEquals(1,v.nx*v.nx+v.ny*v.ny+v.nz*v.nz,.0002);
            assertEquals(v.x*.25+.5,v.u,1e-5);
            assertEquals(v.y*.25+.5,v.v,1e-5);
            assertEquals(OVERLAY,v.overlay);
            assertEquals(LIGHT,v.light);
            assertTrue((v.color>>>24)>=0xb0 && (v.color>>>24)<=0xb3);
        }
    }

    @Test void packedAndChainedStreamsMatchAtEveryVertex() {
        var base=new Matrix4f().translate(2,3,1).rotateY(.5F);
        for(var tool:List.of(HullImpact.BLADE,HullImpact.CLAWS,HullImpact.HAMMER,HullImpact.TENDRILS)) {
            var a=face(tool,false,base,0,1.2F);
            var b=face(tool,true,base,0,1.2F);
            assertEquals(a.size(),b.size());
            for(int i=0;i<a.size();i++) assertEquals(a.get(i),b.get(i));
        }
    }

    @Test void intactSidePreservesEachCornerAndMovingTheHullCarriesTheImprint() {
        var plain=face(HullImpact.BLADE,true,new Matrix4f(),4,5);
        assertEquals(4,plain.size());
        for(int i=0;i<4;i++) {
            var v=plain.get(i);
            assertEquals(0xb0+i,v.color>>>24);
            assertEquals(4,v.z);
            assertEquals(-1,v.nz);
        }
        var base=new Matrix4f().translation(4,2,-6).rotate(new Quaternionf().rotationXYZ(.26F,1.12F,-.38F));
        var bent=face(HullImpact.HAMMER,false,base,0,8);
        var inv=new Matrix4f(base).invert();
        double depth=0;
        for(var v:bent) {
            var p=inv.transformPosition(new Vector3f(v.x,v.y,v.z));
            if (Math.abs(p.x)>1.5 || Math.abs(p.y)>1.5) assertEquals(0,p.z,.00001);
            depth=Math.max(depth,p.z);
        }
        assertEquals(.3541,depth,.009);
        assertTrue(bent.size()<10000);
    }

    @Test void largeFacesHaveInteriorKnotsAndDistantVehiclesSpendLess() {
        var near=face(HullImpact.CLAWS,false,new Matrix4f(),0,48);
        var far=face(HullImpact.CLAWS,false,new Matrix4f().translate(0,0,34),0,48);
        assertTrue(near.size()<=4*80*80 && near.size()>far.size());
        assertTrue(near.stream().anyMatch(v->v.z>.15));
        assertTrue(far.stream().anyMatch(v->v.z>34.06));
    }

    @Test void torqueChangesSignAcrossTheCentreAndScalesWithInertia() {
        var impulse=new Vec3(0,0,1);
        var left=HullKinetics.torque(new Vec3(-1,1,-3),impulse,2,1);
        var right=HullKinetics.torque(new Vec3(1,1,-3),impulse,2,1);
        assertEquals(-left.y,right.y,1e-6);
        assertTrue(left.y>0 && left.x>0);
        assertEquals(Vec3.ZERO.lengthSqr(),HullKinetics.torque(new Vec3(0,0,-3),impulse,2,1).lengthSqr());
        assertTrue(left.length()>HullKinetics.torque(new Vec3(-1,1,-3),impulse,4,2).length());
    }
}
