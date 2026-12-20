package com.codex.blacklight.client.renderer.layer;

import com.codex.blacklight.client.animation.BiomassSurface;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** An opaque, bevelled core between the two moving skin fronts. The shoulder and
 * forearm overlap just inside the elbow. All coordinates are joint-local. */
final class LimbWeave {
    private static final float[] X={-.72F,.72F,1,1,.72F,-.72F,-1,-1};
    private static final float[] Z={-1,-1,-.72F,.72F,1,1,.72F,-.72F};
    private static final float[] V={0,.13F,.34F,.54F,.59F,.78F,.94F,1};
    private static final float[] R={.91F,1,1.03F,.99F,.96F,1,.91F,.77F};
    private LimbWeave(){}

    static void segment(VertexConsumer out, PoseStack.Pose pose,int light,boolean forearm,
                        float weight,float time,float flow,boolean left,boolean simple) {
        float start=forearm?-.041F:-.016F, length=forearm?.471F:.408F;
        float radius=weight*(forearm?.144F:.14F);
        float y0=start,r0=radius*R[0];
        cap(out,pose,light,y0,r0,-1);
        for(int j=1;j<V.length;j++){
            if(simple&&j!=2&&j!=5&&j!=7)continue;
            float y1=start+length*V[j];
            float axial=forearm?.46F+.54F*V[j]:.46F*V[j];
            float swell=flow*BiomassSurface.pressure(time,axial,left?.4F:0);
            float r1=radius*(R[j]+.06F*swell);
            for(int i=0;i<8;i++){
                int k=(i+1)&7;
                float nx=X[i]+X[k],nz=Z[i]+Z[k];
                float inv=1F/(float)Math.sqrt(nx*nx+nz*nz);
                nx*=inv;nz*=inv;
                boolean seam=(i==(left?5:1)||i==7)&&j>1&&j<7;
                int rgb=seam?(swell>.4F?0xff982d34:0xff661b24):
                        (i&1)!=0?0xff373039:j==4?0xff17151c:0xff27212a;
                point(out,pose,light,i,y0,r0,rgb,nx,0,nz);
                point(out,pose,light,i,y1,r1,rgb,nx,0,nz);
                point(out,pose,light,k,y1,r1,rgb,nx,0,nz);
                point(out,pose,light,k,y0,r0,rgb,nx,0,nz);
            }
            y0=y1;r0=r1;
        }
        cap(out,pose,light,y0,r0,1);
    }
    private static void cap(VertexConsumer out,PoseStack.Pose pose,int light,float y,float r,float dy){
        for(int i=0;i<4;i++){
            int a=dy>0?7-2*i:2*i,b=dy>0?-1:1;
            point(out,pose,light,a,y,r,0xff201c25,0,dy,0);
            point(out,pose,light,a+b,y,r,0xff201c25,0,dy,0);
            point(out,pose,light,(a+2*b)&7,y,r,0xff201c25,0,dy,0);
            point(out,pose,light,a,y,0,0xff201c25,0,dy,0);
        }
    }
    private static void point(VertexConsumer out,PoseStack.Pose pose,int light,int i,float y,
                              float r,int rgb,float nx,float ny,float nz){
        out.vertex(pose.pose(),X[i]*r,y,Z[i]*r).color(rgb).uv(.5F,.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),nx,ny,nz).endVertex();
    }
}
