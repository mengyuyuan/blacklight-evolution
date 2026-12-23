package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.AdaptiveRagdoll.Vertex;
import java.util.ArrayList;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagdollSurfaceTest {
    @Test void liveDistanceMatchesNativeBoundsEvenForRepeatedCorners() {
        var random=new Random(730941);
        var skin=new ArrayList<Vertex>();
        for(int n=0;n<512;n++) {
            for(int i=0;i<4;i++){
                var v=i==3 && n%2==0 ? skin.get(skin.size()-1).p :
                        new Vec3(random.nextDouble(),random.nextDouble(),random.nextDouble());
                skin.add(new Vertex(this,null,v,Vec3.ZERO,0,0,-1,0,0));
            }
            var point=new Vec3(random.nextDouble()*3-1,random.nextDouble()*3-1,random.nextDouble()*3-1);
            var old=AdaptiveRagdoll.bounds(skin.subList(n*4,n*4+4)).distanceToSqr(point);
            assertEquals(old,CombatSurfaceWounds.faceDistance(skin,n*4,point),1e-14);
        }
    }

    @Test void liveNormalUsesTheSameCutoffAsTheOriginalMesh() {
        for(float a:new float[]{0,1e-8F,1e-5F,1e-4F,.2F,.93F,1,15}) {
            var n=new Vector3f(a,-a*.15F,a*.5F);
            var expected=new Vec3(n.x,n.y,n.z).normalize().toVector3f();
            RagdollSurface.unit(n);
            assertEquals(expected,n);
        }
    }

    @Test void packedRigidCornersMatchScalarOutputThroughChangesInTintNormalAndPage() throws Exception {
        var random=new Random(74123);
        var vertices=new ArrayList<Vertex>();
        var matrix=new org.joml.Matrix4f().rotateXYZ(.52F,1.7F,.02F).scale(.4F,1.4F,.82F);
        var normals=new org.joml.Matrix3f(matrix).invert().transpose();
        Vec3 n=Vec3.ZERO;
        int color=0;
        for(int i=0;i<16384;i++){
            if(i%8==2||i%8==5||i%8==6)n=new Vec3(random.nextFloat(),random.nextFloat(),random.nextFloat());
            if(i%5==1)color=random.nextInt();
            vertices.add(new Vertex(this,null,new Vec3(random.nextDouble(),random.nextDouble(),random.nextDouble()),
                    n,random.nextFloat(),random.nextFloat(),color,random.nextInt(),random.nextInt()));
        }
        for(float flow:new float[]{0,.42F,1}){
            var expected=new TestShaderPages();
            var actual=new TestShaderPages();
            try(var batch=expected.batch()){
                for(var v:vertices){
                    var point=matrix.transformPosition(v.p.toVector3f());
                    var normal=normals.transform(v.n.toVector3f()).normalize();
                    int rgb=v.color;
                    if(flow>0) {
                        int r=(rgb>>>16)&255,g=(rgb>>>8)&255,b=rgb&255;
                        rgb=(rgb&0xff000000)|((int)(r*(1-flow*.45F))<<16)
                                |((int)(g*(1-flow*.85F))<<8)|(int)(b*(1-flow*.8F));
                    }
                    batch.vertex(point.x,point.y,point.z,rgb,v.u,v.v,(v.overlay&0xffff)|(6<<16),770,normal.x,normal.y,normal.z);
                }
            }
            try(var batch=actual.batch()){
                RagdollSurface.drawRigid(vertices,0,vertices.size(),null,batch,matrix,normals,
                        new Vector3f(),new Vector3f(),flow,6,770);
            }
            assertFalse(expected.received.isEmpty());
            assertEquals(expected.received.size(),actual.received.size());
            for(int i=0;i<expected.received.size();i++)assertArrayEquals(expected.received.get(i),actual.received.get(i));
        }
    }
}
