package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;
import java.util.Arrays;

/** A wreck's articulated pose is frozen at breakup. Store only that local surface,
 * including UV seams. The physical pose, tint, fade and light still change every draw. */
final class WreckSurface {
    private final int[] corners;
    private final float[] points, directions;
    private final float[] xyz;
    private final int[] packed;
    private final Vector3f scratch = new Vector3f();

    private WreckSurface(Capture c) {
        int count=c.count;
        corners=Arrays.copyOf(c.corners,count*4);
        points=Arrays.copyOf(c.points,c.used);
        directions=Arrays.copyOf(c.normals,count/4*3);
        xyz=new float[points.length];
        packed=new int[count/4];
    }

    static WreckSurface bake(ModelPart mesh) {
        var capture=new Capture();
        try {
            mesh.render(new PoseStack(),capture,0,0,1,1,1,1);
        } catch (UnsupportedOperationException custom) {
            capture.count=0;
        }
        if ((capture.count&3)!=0 || capture.unsupported) capture.count=0;
        return new WreckSurface(capture);
    }

    int vertices() { return corners.length / 4; }

    boolean draw(PoseStack.Pose pose, VertexConsumer out, ShaderQuads page, int light, int overlay, float r,float g,float b,float a) {
        if (corners.length==0) return false;
        for (int i=0; i<points.length; i+=3) {
            pose.pose().transformPosition(points[i],points[i+1],points[i+2],scratch);
            xyz[i]=scratch.x;
            xyz[i+1]=scratch.y;
            xyz[i+2]=scratch.z;
        }
        for (int face=0, at=0; face<packed.length; face++, at+=3) {
            scratch.set(directions[at],directions[at+1],directions[at+2]);
            pose.normal().transform(scratch);
            if (page!=null) {
                packed[face]=CrowdStream.packNormal(scratch.x,scratch.y,scratch.z);
                continue;
            }
            for (int i=face*16, end=i+16; i<end; i+=4) {
                int p=corners[i];
                out.vertex(xyz[p],xyz[p+1],xyz[p+2],r,g,b,a,
                        Float.intBitsToFloat(corners[i+2]), Float.intBitsToFloat(corners[i+3]),
                        overlay,light,scratch.x,scratch.y,scratch.z);
            }
        }
        if (page!=null) page.skin(xyz,packed,corners,((int)(a*255)<<24)|((int)(r*255)<<16)|((int)(g*255)<<8)|(int)(b*255),overlay,light);
        return true;
    }

    private static final class Capture extends com.codex.blacklight.forge.ForgeVertexConsumer {
        private int count, used;
        private boolean unsupported;
        private float[] points=new float[192];
        private float[] normals=new float[192];
        private int[] corners=new int[1024];

        @Override public void addVertex(float x,float y,float z,int color,float u,float v,
                                        int overlay,int light,float nx,float ny,float nz) {
            if (unsupported) return;
            int face=count/4;
            int n=face*3;
            if ((count&3)==0) {
                if (n==normals.length) normals=Arrays.copyOf(normals,n*2);
                normals[n]=nx;
                normals[n+1]=ny;
                normals[n+2]=nz;
            } else if (normals[n]!=nx || normals[n+1]!=ny || normals[n+2]!=nz) {
                unsupported=true;
                return;
            }
            // A cube has eight distinct positions. Limit the search to its local neighbourhood.
            int p=used;
            for (int i=used-3; i>=0 && i>=used-24; i-=3) {
                if (points[i]==x && points[i+1]==y && points[i+2]==z) {
                    p=i;
                    break;
                }
            }
            if (p==used) {
                if (used==points.length) points=Arrays.copyOf(points,used*2);
                points[used++]=x;
                points[used++]=y;
                points[used++]=z;
            }
            int i=count*4;
            if (i==corners.length) corners=Arrays.copyOf(corners,i*2);
            corners[i]=p;
            corners[i+1]=face;
            corners[i+2]=Float.floatToRawIntBits(u);
            corners[i+3]=Float.floatToRawIntBits(v);
            count++;
        }
        @Override public VertexConsumer addVertex(float x,float y,float z){throw new UnsupportedOperationException();}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){return this;}
        @Override public VertexConsumer setUv(float u,float v){return this;}
        @Override public VertexConsumer setUv1(int u,int v){return this;}
        @Override public VertexConsumer setUv2(int u,int v){return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){return this;}
    }
}
