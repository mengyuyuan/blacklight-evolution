package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/** Small lit cuboids and tapered prisms; no billboard item sprites or new texture sheets. */
public final class GunplayGeometry {
    private static void vertex(PoseStack p,VertexConsumer out,Vec3 v,Vec3 n,int color,int light){out.vertex(p.last().pose(),(float)v.x,(float)v.y,(float)v.z).color(color).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.last().normal(),(float)n.x,(float)n.y,(float)n.z).endVertex();}
    private static final double[] COS=new double[5],SIN=new double[5];
    private static final int[][] SIDES={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}};
    static {
        for(int i=0;i<=4;i++){
            double angle=i*Math.PI/2+Math.PI/4;
            COS[i]=Math.cos(angle);
            SIN[i]=Math.sin(angle);
        }
    }
    private static void endpoint(PoseStack p,VertexConsumer out,Vec3 origin,double x,double y,double z,
                                 float nx,float ny,float nz,int color,int light){
        out.vertex(p.last().pose(),(float)(origin.x+x),(float)(origin.y+y),(float)(origin.z+z))
                .color(color).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(p.last().normal(),nx,ny,nz).endVertex();
    }
    public static void rod(PoseStack pose,VertexConsumer out,Vec3 from,Vec3 to,double r0,double r1,int color,int light){
        Vec3 axis=to.subtract(from).normalize(),u=axis.cross(new Vec3(0,1,0));
        if(u.lengthSqr()<.01)u=new Vec3(1,0,0);
        u=u.normalize();
        var v=axis.cross(u);
        // Share the edge with the next face. Keep the original angular samples
        // and the normal of each flat side, even on a tapered muzzle flash.
        double x=u.x*COS[0]+v.x*SIN[0],y=u.y*COS[0]+v.y*SIN[0],z=u.z*COS[0]+v.z*SIN[0];
        for(int i=1;i<=4;i++){
            double a=u.x*COS[i]+v.x*SIN[i],b=u.y*COS[i]+v.y*SIN[i],c=u.z*COS[i]+v.z*SIN[i];
            double fx=x+a,fy=y+b,fz=z+c;
            double len=Math.sqrt(fx*fx+fy*fy+fz*fz);
            float nx=len<1e-4?0:(float)(fx/len),ny=len<1e-4?0:(float)(fy/len),nz=len<1e-4?0:(float)(fz/len);
            endpoint(pose,out,from,x*r0,y*r0,z*r0,nx,ny,nz,color,light);
            endpoint(pose,out,to,x*r1,y*r1,z*r1,nx,ny,nz,color,light);
            endpoint(pose,out,to,a*r1,b*r1,c*r1,nx,ny,nz,color,light);
            endpoint(pose,out,from,a*r0,b*r0,c*r0,nx,ny,nz,color,light);
            x=a;y=b;z=c;
        }
    }
    public static void box(PoseStack p,VertexConsumer out,Vec3 c,double x,double y,double z,int color,int light){
        var v=new Vec3[]{c.add(-x/2,-y/2,-z/2),c.add(x/2,-y/2,-z/2),c.add(x/2,y/2,-z/2),c.add(-x/2,y/2,-z/2),c.add(-x/2,-y/2,z/2),c.add(x/2,-y/2,z/2),c.add(x/2,y/2,z/2),c.add(-x/2,y/2,z/2)};
        for(var f:SIDES){var n=v[f[1]].subtract(v[f[0]]).cross(v[f[2]].subtract(v[f[0]])).normalize();for(int i:f)vertex(p,out,v[i],n,color,light);}
    }
    public static int alpha(int rgb,double opacity){return (com.codex.blacklight.forge.WingMath.clamp((int)(opacity*255),0,255)<<24)|(rgb&0xffffff);}
    private GunplayGeometry(){}
}
