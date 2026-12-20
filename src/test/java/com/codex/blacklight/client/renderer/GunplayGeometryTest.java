package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GunplayGeometryTest {
    private record Vertex(Vector3f xyz,int normal){}
    private final ArrayList<Vertex> actual=new ArrayList<>();
    private final GunplayGeometry.PackedShape mesh=new GunplayGeometry.PackedShape((x,y,z,tint,u,v,overlay,light,n)->{
        assertEquals(.5F,u);assertEquals(.5F,v);assertEquals(OverlayTexture.NO_OVERLAY,overlay);
        assertEquals(0xb000b0,light);assertEquals(0x4791d642,tint);
        actual.add(new Vertex(new Vector3f(x,y,z),n));
    });
    private static PoseStack pose(){
        var p=new PoseStack();
        p.translate(.35,-1.7,3.9);
        p.mulPose(new Quaternionf().rotationXYZ(.1F,.68F,-.4F));
        p.scale(-1.8F,.7F,1.44F);
        return p;
    }
    private void vertex(PoseStack.Pose p,Vec3 v,Vec3 n,int index){
        var xyz=p.pose().transformPosition((float)v.x,(float)v.y,(float)v.z,new Vector3f());
        var norm=p.normal().transform((float)n.x,(float)n.y,(float)n.z,new Vector3f());
        assertEquals(new Vertex(xyz,CrowdStream.packNormal(norm.x,norm.y,norm.z)),actual.get(index),"vertex "+index);
    }

    @Test void sparksAndDebrisMatchSixFacesOfOriginalBoxes(){
        var p=pose().last();
        var c=new Vec3(4,-3.1,2.5);
        for(double dx:new double[]{.075,.001,-.2,0}){
            actual.clear();
            double dy=.019,dz=.04;
            mesh.box(p,c,dx,dy,dz,0x4742d691,0xb000b0);
            double x=dx/2,y=dy/2,z=dz/2;
            Vec3[] v={c.add(-x,-y,-z),c.add(x,-y,-z),c.add(x,y,-z),c.add(-x,y,-z),
                      c.add(-x,-y,z),c.add(x,-y,z),c.add(x,y,z),c.add(-x,y,z)};
            assertEquals(24,actual.size());
            int index=0;
            for(int[] f:new int[][]{{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}}){
                var n=v[f[1]].subtract(v[f[0]]).cross(v[f[2]].subtract(v[f[0]])).normalize();
                for(int i:f)vertex(p,v[i],n,index++);
            }
        }
    }

    @Test void taperedTracersKeepEveryCornerAndFaceNormal(){
        var p=pose();
        var start=new Vec3(1.2,-1,3.4);
        for(var end:new Vec3[]{start.add(0,4,0),start.add(.01,-1,.03),start.add(5,-3,9),start}){
            actual.clear();
            double r0=.023,r1=.006;
            GunplayGeometry.drawRod(p,null,mesh,start,end,r0,r1,0x4742d691,0xb000b0);
            assertEquals(16,actual.size());
            var axis=end.subtract(start).normalize();
            var u=axis.cross(new Vec3(0,1,0));
            u=u.lengthSqr()<.01?new Vec3(1,0,0):u.normalize();
            var v=axis.cross(u);
            Vec3 prev=null;
            for(int i=0;i<=4;i++){
                double a=i*Math.PI/2+Math.PI/4;
                var next=u.scale(Math.cos(a)).add(v.scale(Math.sin(a)));
                if(prev!=null){
                    var n=prev.add(next).normalize();
                    int j=(i-1)*4;
                    vertex(p.last(),start.add(prev.scale(r0)),n,j);
                    vertex(p.last(),end.add(prev.scale(r1)),n,j+1);
                    vertex(p.last(),end.add(next.scale(r1)),n,j+2);
                    vertex(p.last(),start.add(next.scale(r0)),n,j+3);
                }
                prev=next;
            }
        }
    }
}
