package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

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
        var cache=ShaderQuads.sink(out) instanceof ShaderQuads page?page.rounds:null;
        drawRod(pose,out,cache,from,to,r0,r1,color,light);
    }
    static void drawRod(PoseStack pose,VertexConsumer out,PackedShape cache,Vec3 from,Vec3 to,double r0,double r1,int color,int light){
        Vec3 axis=to.subtract(from).normalize(),u=axis.cross(new Vec3(0,1,0));
        if(u.lengthSqr()<.01)u=new Vec3(1,0,0);
        u=u.normalize();
        var v=axis.cross(u);
        // Share the edge with the next face. Keep the original angular samples
        // and the normal of each flat side, even on a tapered muzzle flash.
        double x=u.x*COS[0]+v.x*SIN[0],y=u.y*COS[0]+v.y*SIN[0],z=u.z*COS[0]+v.z*SIN[0];
        int tint=cache==null?0:CrowdStream.abgr(color);
        if(cache!=null)cache.edge(pose.last(),0,from,to,x,y,z,r0,r1);
        for(int i=1;i<=4;i++){
            double a=u.x*COS[i]+v.x*SIN[i],b=u.y*COS[i]+v.y*SIN[i],c=u.z*COS[i]+v.z*SIN[i];
            double fx=x+a,fy=y+b,fz=z+c;
            double len=Math.sqrt(fx*fx+fy*fy+fz*fz);
            float nx=len<1e-4?0:(float)(fx/len),ny=len<1e-4?0:(float)(fy/len),nz=len<1e-4?0:(float)(fz/len);
            if(cache!=null){
                int next=(i&1)*2,prev=2-next;
                cache.edge(pose.last(),next,from,to,a,b,c,r0,r1);
                cache.face(pose.last(),prev,prev+1,next+1,next,nx,ny,nz,tint,light);
            }else{
                endpoint(pose,out,from,x*r0,y*r0,z*r0,nx,ny,nz,color,light);
                endpoint(pose,out,to,x*r1,y*r1,z*r1,nx,ny,nz,color,light);
                endpoint(pose,out,to,a*r1,b*r1,c*r1,nx,ny,nz,color,light);
                endpoint(pose,out,from,a*r0,b*r0,c*r0,nx,ny,nz,color,light);
            }
            x=a;y=b;z=c;
        }
    }
    public static void box(PoseStack p,VertexConsumer out,Vec3 c,double x,double y,double z,int color,int light){
        if(ShaderQuads.sink(out) instanceof ShaderQuads page){
            page.rounds.box(p.last(),c,x,y,z,color,light);
            return;
        }
        var v=new Vec3[]{c.add(-x/2,-y/2,-z/2),c.add(x/2,-y/2,-z/2),c.add(x/2,y/2,-z/2),c.add(-x/2,y/2,-z/2),c.add(-x/2,-y/2,z/2),c.add(x/2,-y/2,z/2),c.add(x/2,y/2,z/2),c.add(-x/2,y/2,z/2)};
        for(var f:SIDES){var n=v[f[1]].subtract(v[f[0]]).cross(v[f[2]].subtract(v[f[0]])).normalize();for(int i:f)vertex(p,out,v[i],n,color,light);}
    }
    /** Owned by the active shader page. Share adjacent edge positions, while
     * retaining the original winding, face normals and angular samples. */
    static final class PackedShape {
        private final PackedFaces out;
        private final Vector3f[] points=new Vector3f[8];
        private final Vector3f normal=new Vector3f();

        PackedShape(PackedFaces out){
            this.out=out;
            for(int i=0;i<points.length;i++)points[i]=new Vector3f();
        }

        private void edge(PoseStack.Pose pose,int i,Vec3 a,Vec3 b,double x,double y,double z,double r0,double r1){
            pose.pose().transformPosition((float)(a.x+x*r0),(float)(a.y+y*r0),(float)(a.z+z*r0),points[i]);
            pose.pose().transformPosition((float)(b.x+x*r1),(float)(b.y+y*r1),(float)(b.z+z*r1),points[i+1]);
        }

        private void face(PoseStack.Pose pose,int a,int b,int c,int d,float nx,float ny,float nz,int tint,int light){
            pose.normal().transform(nx,ny,nz,normal);
            out.quad(points[a],points[b],points[c],points[d],tint,OverlayTexture.NO_OVERLAY,light,
                    CrowdStream.packNormal(normal.x,normal.y,normal.z),.5F,.5F,.5F,.5F,.5F,.5F,.5F,.5F);
        }

        private static float direction(double area){
            // Same degenerate-face cutoff as Vec3.normalize, including tiny sparks.
            return Math.abs(area)<1e-4?0:Math.copySign(1F,(float)area);
        }

        void box(PoseStack.Pose pose,Vec3 c,double x,double y,double z,int color,int light){
            double x0=c.x-x/2,x1=c.x+x/2,y0=c.y-y/2,y1=c.y+y/2,z0=c.z-z/2,z1=c.z+z/2;
            for(int i=0;i<8;i++){
                int k=i&3;
                pose.pose().transformPosition((float)(k==1||k==2?x1:x0),(float)(k<2?y0:y1),
                        (float)(i<4?z0:z1),points[i]);
            }
            int tint=CrowdStream.abgr(color);
            float nx=direction((y1-y0)*(z1-z0)),ny=direction((x1-x0)*(z1-z0)),nz=direction((x1-x0)*(y1-y0));
            for(int i=0;i<SIDES.length;i++){
                int[] f=SIDES[i];
                face(pose,f[0],f[1],f[2],f[3],i==2?-nx:i==3?nx:0,i==4?ny:i==5?-ny:0,
                        i==0?-nz:i==1?nz:0,tint,light);
            }
        }
    }
    public static int alpha(int rgb,double opacity){return (com.codex.blacklight.forge.WingMath.clamp((int)(opacity*255),0,255)<<24)|(rgb&0xffffff);}
    private GunplayGeometry(){}
}
