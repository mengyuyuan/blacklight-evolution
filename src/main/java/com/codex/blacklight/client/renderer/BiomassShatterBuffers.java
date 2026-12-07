package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;

/** Breaks the actual posed player skin into solid chunks, then melts those chunks into liquid. */
public final class BiomassShatterBuffers implements MultiBufferSource {
    private final MultiBufferSource target;
    private final Matrix4f frame,inverse;
    private final float coverage,morph,height,width;
    private final double time;
    private final Map<RenderType,Collector> streams=new LinkedHashMap<>();
    private record Cell(int x,int y,int z) {}
    private final Set<Cell> cells=new HashSet<>();
    public BiomassShatterBuffers(LivingEntity mob,PoseStack stack,MultiBufferSource target,float coverage,float morph,double time){
        this.target=target;this.coverage=coverage;this.morph=morph;this.time=time;
        height=mob instanceof net.minecraft.world.entity.player.Player?1.8F:Math.max(.1F,mob.getBbHeight());width=Math.max(.1F,mob.getBbWidth());
        frame=new Matrix4f(stack.last().pose());inverse=new Matrix4f(frame).invert();
    }
    public VertexConsumer getBuffer(RenderType type){return streams.computeIfAbsent(type,Collector::new);}
    public void finish(){for(var c:streams.values())c.finish();}
    private static final int[][] SIGNS={{-1,-1,-1},{1,-1,-1},{1,1,-1},{-1,1,-1},{-1,-1,1},{1,-1,1},{1,1,1},{-1,1,1}};
    private static final int[][] FACES={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{3,7,6,2},{0,1,5,4}};
    private final Vector3f scratchCenter=new Vector3f(),scratchNormal=new Vector3f(),scratchEdge=new Vector3f(),scratchPos=new Vector3f();
    private final org.joml.Quaternionf scratchRot=new org.joml.Quaternionf();
    private final Vector3f[] scratchPoints={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private final Vector3f[] subPos={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private final int[][] subRgba=new int[4][4];
    private final float[][] subUv=new float[4][2];
    private record V(Vector3f p,int r,int g,int b,int a,float u,float v,int overlay,int light,float nx,float ny,float nz){}
    private static void mixCorner(V a,V b,V c,V d,float u,float v,Vector3f outPos,int[] outRgba,float[] outUv){
        float topX=a.p.x+(b.p.x-a.p.x)*u,topY=a.p.y+(b.p.y-a.p.y)*u,topZ=a.p.z+(b.p.z-a.p.z)*u;
        float botX=d.p.x+(c.p.x-d.p.x)*u,botY=d.p.y+(c.p.y-d.p.y)*u,botZ=d.p.z+(c.p.z-d.p.z)*u;
        outPos.set(topX+(botX-topX)*v,topY+(botY-topY)*v,topZ+(botZ-topZ)*v);
        float topR=a.r+(b.r-a.r)*u,botR=d.r+(c.r-d.r)*u;outRgba[0]=(int)(topR+(botR-topR)*v);
        float topG=a.g+(b.g-a.g)*u,botG=d.g+(c.g-d.g)*u;outRgba[1]=(int)(topG+(botG-topG)*v);
        float topB=a.b+(b.b-a.b)*u,botB=d.b+(c.b-d.b)*u;outRgba[2]=(int)(topB+(botB-topB)*v);
        float topA=a.a+(b.a-a.a)*u,botA=d.a+(c.a-d.a)*u;outRgba[3]=(int)(topA+(botA-topA)*v);
        float topU=a.u+(b.u-a.u)*u,botU=d.u+(c.u-d.u)*u;outUv[0]=topU+(botU-topU)*v;
        float topV=a.v+(b.v-a.v)*u,botV=d.v+(c.v-d.v)*u;outUv[1]=topV+(botV-topV)*v;
    }
    private void subQuad(VertexConsumer out,boolean coated,V a,V b,V c,V d,float u0,float v0,float u1,float v1){
        if(cells.size()>=512)return;
        mixCorner(a,b,c,d,u0,v0,subPos[0],subRgba[0],subUv[0]);
        mixCorner(a,b,c,d,u1,v0,subPos[1],subRgba[1],subUv[1]);
        mixCorner(a,b,c,d,u1,v1,subPos[2],subRgba[2],subUv[2]);
        mixCorner(a,b,c,d,u0,v1,subPos[3],subRgba[3],subUv[3]);
        var center=scratchCenter.set(subPos[0]).add(subPos[1]).add(subPos[2]).add(subPos[3]).mul(.25F);
        int cellX=Math.round(center.x*6),cellY=Math.round(center.y*6),cellZ=Math.round(center.z*6);
        if(!cells.add(new Cell(cellX,cellY,cellZ))||cells.size()>512)return;
        center.set(cellX/6F,cellY/6F,cellZ/6F);
        double seed=cellX*17+cellY*31+cellZ*47;
        float t=coverage,burst=Math.min(1,Math.max(0,(t-.10F)/.40F)),melt=Math.min(1,Math.max(0,(t-.48F)/.52F));
        double angle=seed*2.39996,radial=.16+.40*(.5+.5*Math.sin(seed));
        float cx=(float)(center.x+Math.cos(angle)*radial*burst)*(1-melt*.65F);
        float cz=(float)(center.z+Math.sin(angle)*radial*burst)*(1-melt*.65F);
        float cy=Math.max(.025F,center.y+(float)(Math.sin(burst*Math.PI)*.24)-melt*(center.y+.1F));
        float shrink=Math.max(0,1-Math.max(0,(t-.75F)/.25F));
        scratchRot.rotationXYZ((float)Math.sin(seed)*burst*1.6F,(float)Math.cos(seed)*burst*2,(float)Math.sin(seed+2)*burst);
        float radius=.079F*shrink;
        for(int i=0;i<8;i++){
            var q=scratchPoints[i].set(SIGNS[i][0]*radius,SIGNS[i][1]*radius,SIGNS[i][2]*radius).rotate(scratchRot);q.y*=1-melt*.92F;
            q.add(cx,cy,cz);q.y=Math.max(.01F,q.y);
        }
        for(var face:FACES){
            scratchNormal.set(scratchPoints[face[1]]).sub(scratchPoints[face[0]]).cross(scratchEdge.set(scratchPoints[face[2]]).sub(scratchPoints[face[0]]));
            if(scratchNormal.lengthSquared()<1e-12F)continue;
            frame.transformDirection(scratchNormal).normalize();
            for(int j=0;j<4;j++){
                V corner=j==0?a:j==1?b:j==2?c:d;
                var p=frame.transformPosition(scratchPos.set(scratchPoints[face[j]]));
                int r=coated?32:subRgba[j][0],g=coated?26:subRgba[j][1],blue=coated?33:subRgba[j][2],alpha=subRgba[j][3];
                out.vertex(p.x,p.y,p.z).color(r,g,blue,alpha).uv(coated?.5F:subUv[j][0],coated?.5F:subUv[j][1]).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(corner.light).normal(scratchNormal.x,scratchNormal.y,scratchNormal.z).endVertex();
            }
        }
    }

    private final class Collector implements VertexConsumer {
        final RenderType type;final List<V> vertices=new ArrayList<>();Vector3f p;int r=255,g=255,b=255,a=255,overlay,light;float u,v,nx,ny=1,nz;
        Collector(RenderType type){this.type=type;}
        void flush(){if(p!=null){vertices.add(new V(p,r,g,b,a,u,v,overlay,light,nx,ny,nz));p=null;}}
        void finish(){flush();if(vertices.size()<4){vertices.clear();return;}
            boolean coated=coverage>.48F;
            var out=target.getBuffer(coated?RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE):type);
            for(int q=0;q+3<vertices.size();q+=4){V a=vertices.get(q),b=vertices.get(q+1),c=vertices.get(q+2),d=vertices.get(q+3);
            for(int x=0;x<2;x++)for(int y=0;y<2;y++){float u=x/2F,v=y/2F,un=(x+1)/2F,vn=(y+1)/2F;subQuad(out,coated,a,b,c,d,u,v,un,vn);}}
            vertices.clear();
        }
        public VertexConsumer vertex(double x,double y,double z){flush();p=inverse.transformPosition(new Vector3f((float)x,(float)y,(float)z));return this;}
        public VertexConsumer color(int r,int g,int b,int a){this.r=r;this.g=g;this.b=b;this.a=a;return this;}
        public VertexConsumer uv(float u,float v){this.u=u;this.v=v;return this;}
        public VertexConsumer overlayCoords(int u,int v){overlay=u|(v<<16);return this;}
        public VertexConsumer uv2(int u,int v){light=u|(v<<16);return this;}
        public void endVertex(){flush();}
        public void defaultColor(int r,int g,int b,int a){color(r,g,b,a);}
        public void unsetDefaultColor(){}
        public VertexConsumer normal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
    }
}
