package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.TissueSkeleton;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Scratch space owned by one rig. No global pose or buffer survives a draw. */
final class TissueBoxMesh {
    private static final int[][] FACES={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};
    private static final int[] NX={1,0,0},NY={0,1,0},NZ={0,0,1};
    // Tile/width/offset completely specify either UV axis. Both bounds use the
    // original order of float operations, including the .02 texel bleed guard.
    private static final float[] UV=atlas();
    private static float[] atlas(){
        float[] uv=new float[2*16*8*2+2];
        for(int tile=0;tile<2;tile++)for(int n=1;n<=16;n++)for(int off=0;off<8;off++){
            int i=tile*256+(n-1)*16+off*2;
            float start=tile*16+off%(17-n);
            uv[i]=(start+.02F)/32F;
            uv[i+1]=(start+(n-.02F))/32F;
        }
        uv[512]=uv[513]=.016F;
        return uv;
    }
    private final Matrix3f basis=new Matrix3f();
    private final Vector3f center=new Vector3f();
    private final Matrix3f axes=new Matrix3f();
    private final Quaternionf rotation=new Quaternionf();
    private final Vector3f normal=new Vector3f();
    private final Vector3f[] corners=new Vector3f[8];

    boolean cull,trimShadow,sunlight;
    // Keep long digits, spines and tendrils even when their cross section is tiny.
    // Use a rotation-independent upper bound for the longest world-space edge.
    static boolean tiny(float maxScale2,float dx,float dy,float dz){
        float longest=Math.max(dx,Math.max(dy,dz));
        return maxScale2>0&&dx>0&&dy>0&&dz>0&&maxScale2*longest*longest<.12F*.12F;
    }
    private static float sizeBound(Matrix4f m){
        float x=m.m00()*m.m00()+m.m01()*m.m01()+m.m02()*m.m02();
        float y=m.m10()*m.m10()+m.m11()*m.m11()+m.m12()*m.m12();
        float z=m.m20()*m.m20()+m.m21()*m.m21()+m.m22()*m.m22();
        return x+y+z;
    }

    TissueBoxMesh(){
        for(int i=0;i<8;i++)corners[i]=new Vector3f();
    }

    void draw(PoseStack.Pose parent,VertexConsumer out,int overlay,int light,int alpha,
              float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb){
        if(trimShadow&&tiny(sizeBound(parent.pose()),dx,dy,dz))return;
        parent.pose().transformPosition(x,y,z,center);
        basis.set(parent.pose());
        boolean rotated=pitch!=0||yaw!=0||roll!=0;
        if(rotated){
            rotation.rotationYXZ(yaw,pitch,roll);
            axes.rotation(rotation);
            basis.mul(axes);
        }
        // The eight positions share one center and three half-edges. Reusing those
        // products avoids applying the same rigid transform to eight sign variants.
        float rx=.5F*dx,ry=.5F*dy,rz=.5F*dz;
        float xx=basis.m00()*rx,xy=basis.m01()*rx,xz=basis.m02()*rx;
        float yx=basis.m10()*ry,yy=basis.m11()*ry,yz=basis.m12()*ry;
        float zx=basis.m20()*rz,zy=basis.m21()*rz,zz=basis.m22()*rz;
        edge(0,center.x-zx-yx,center.y-zy-yy,center.z-zz-yz,xx,xy,xz);
        edge(2,center.x-zx+yx,center.y-zy+yy,center.z-zz+yz,xx,xy,xz);
        edge(4,center.x+zx-yx,center.y+zy-yy,center.z+zz-yz,xx,xy,xz);
        edge(6,center.x+zx+yx,center.y+zy+yy,center.z+zz+yz,xx,xy,xz);
        float red=(rgb>>16&255)/255F,green=(rgb>>8&255)/255F,blue=(rgb&255)/255F,opacity=alpha/255F;
        boolean eye=rgb==0xff3528||rgb==0x75fff3;
        int lit=eye?LightTexture.FULL_BRIGHT:light;
        int tile=rgb==TissueSkeleton.BONE?3:rgb==TissueSkeleton.RED||rgb==0x701c31?2:
                rgb==TissueSkeleton.PLATE||rgb==0x77606a?1:0;
        int sx=texels(dx),sy=texels(dy),sz=texels(dz);
        int column=(tile&1)<<8,row=(tile>>1)<<8,offset=rgb/17;
        var stream=ShaderQuads.sink(out);
        int tint=stream!=null?CrowdStream.rgba(red,green,blue,opacity):0;
        for(int face=0;face<6;face++){
            // The two faces of each axis have exactly opposite normals, including
            // after a mirrored pose. Transform the axis only once for the pair.
            if((face&1)==0){
                int axis=face>>1;
                normal.set(-NX[axis],-NY[axis],-NZ[axis]);
                if(rotated)axes.transform(normal);
                parent.normal().transform(normal);
            }else normal.negate();
            // Only a closed opaque box in an orthographic light pass. The
            // camera-space dot product below would give the wrong silhouette.
            if(sunlight&&normal.z<-.0001F&&dx>0&&dy>0&&dz>0)continue;
            if(cull&&dx>0&&dy>0&&dz>0){
                var corner=corners[FACES[face][0]];
                if(CrowdDetail.backFacing(normal.x,normal.y,normal.z,corner.x,corner.y,corner.z))continue;
            }
            int w=face<2?sz:sx,h=face==2||face==3?sz:sy;
            int ui=eye?512:column+(w-1)*16+((rgb+face*5)&7)*2;
            int vi=eye?512:row+(h-1)*16+((offset+face*3)&7)*2;
            int ux=face<2?4:1,vyMask=face==2||face==3?4:2;
            float uMin=UV[ui],uMax=UV[ui+1],vMin=UV[vi],vMax=UV[vi+1];
            if(stream!=null){
                int[] indices=FACES[face];
                // Model Y/Z grows toward vMin. Preserve the original winding and atlas orientation.
                boolean uFirst=(indices[1]&ux)!=0;
                stream.quad(corners[indices[0]],corners[indices[1]],corners[indices[2]],corners[indices[3]],
                        tint,overlay,lit,CrowdStream.packNormal(normal.x,normal.y,normal.z),
                        uMin,vMax,uFirst?uMax:uMin,uFirst?vMax:vMin,uMax,vMin,uFirst?uMin:uMax,uFirst?vMin:vMax);
                continue;
            }
            for(int i:FACES[face]){
                var p=corners[i];
                float u=(i&ux)!=0?uMax:uMin,v=(i&vyMask)!=0?vMin:vMax;
                out.vertex(p.x,p.y,p.z,red,green,blue,opacity,u,v,overlay,lit,normal.x,normal.y,normal.z);
            }
        }
    }
    private void edge(int i,float x,float y,float z,float dx,float dy,float dz){
        corners[i].set(x-dx,y-dy,z-dz);
        corners[i+1].set(x+dx,y+dy,z+dz);
    }
    private static int texels(float n){return Math.min(16,Math.max(1,(int)(n*2.42F+.5F)));}
}
