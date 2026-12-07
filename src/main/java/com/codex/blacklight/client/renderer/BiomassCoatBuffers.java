package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;

/** Black liquid coats the real posed creature mesh, then reshapes it beneath that coating. */
public final class BiomassCoatBuffers implements MultiBufferSource {
    private final MultiBufferSource target;
    private final Matrix4f frame,inverse;
    private final float coverage,morph;
    private final BiomassSurfaceBounds surface=new BiomassSurfaceBounds();
    private final double time;
    private final Map<RenderType,Collector> streams=new LinkedHashMap<>();
    public BiomassCoatBuffers(LivingEntity mob,PoseStack stack,MultiBufferSource target,float coverage,float morph,double time){
        this.target=target;this.coverage=coverage;this.morph=morph;this.time=time;
        frame=new Matrix4f(stack.last().pose());inverse=new Matrix4f(frame).invert();
    }
    private QuillHostAbsorption quill;
    private LivingEntity quillHost;
    private boolean physicalQuill;
    public BiomassCoatBuffers(LivingEntity mob,PoseStack stack,MultiBufferSource target,com.codex.blacklight.entity.QuillOrgan organ,float partial){
        this(mob,stack,target,0,0,organ.age()+partial);
        quillHost=mob;
        quill=new QuillHostAbsorption(mob,organ,partial);
    }
    public VertexConsumer getBuffer(RenderType type){
        // Names, leash lines and debug geometry are not part of the creature's skin.
        if(type.mode()!=VertexFormat.Mode.QUADS||type.format()!=DefaultVertexFormat.NEW_ENTITY)return target.getBuffer(type);
        return streams.computeIfAbsent(type,Collector::new);
    }
    public void finish(){
        physicalQuill=quillHost!=null && AdaptiveRagdoll.drawingQuillBody(quillHost);
        // Collect every body layer before calculating a front: a head/arm may be in a different stream.
        for(var c:streams.values()){
            c.flush();
            for(var v:c.vertices)surface.include(v.p.x,v.p.y,v.p.z);
        }
        int light=0;
        for(var c:streams.values())if(!c.vertices.isEmpty()){light=c.vertices.get(0).light;break;}
        if(morph>=.9999F)for(var c:streams.values())c.vertices.clear();
        else {
            // Keep each material contiguous; alternating skin/coat per polygon flushes the GPU buffer.
            for(var c:streams.values())c.finish(false);
            for(var c:streams.values())c.finish(true);
        }
        if(quill==null)envelope(light);
    }
    /** Fills gaps between disconnected limbs as they fuse, so species share one closed handoff surface. */
    private final Vector3f scratchCenter=new Vector3f(),scratchPoint=new Vector3f(),scratchNormal=new Vector3f();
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
    private void envelope(int light){
        if(surface.empty()||morph<=.4F)return;
        float size=BiomassSurfaceBounds.ease((morph-.4F)/.6F);
        var out=target.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        for(int ring=0;ring<12;ring++)for(int slice=0;slice<16;slice++){
            boolean vein=(ring*3+slice)%17==0;
            int r=vein?66:24,g=vein?24:29,b=vein?29:31;
            for(int corner=0;corner<4;corner++){
                double latitude=Math.PI*(ring+(corner>=2?1:0))/12;
                double longitude=Math.PI*2*(slice+(corner==1||corner==2?1:0))/16;
                float x=(float)(Math.sin(latitude)*Math.cos(longitude));
                float y=(float)Math.cos(latitude),z=(float)(Math.sin(latitude)*Math.sin(longitude));
                var p=frame.transformPosition(scratchPoint.set(.30F*x*size,.675F+.675F*y*size,.30F*z*size));
                var normal=frame.transformDirection(scratchNormal.set(x/.30F,y/.675F,z/.30F)).normalize();
                out.vertex(p.x,p.y,p.z).color(r,g,b,255).uv(.5F,.5F).overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).uv2(light).normal(normal.x,normal.y,normal.z).endVertex();
            }
        }
    }
    private record V(Vector3f p,int r,int g,int b,int a,float u,float v,int overlay,int light,float nx,float ny,float nz){}
    private final Vector3f[] quadPos={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private final int[][] quadRgba=new int[4][4];
    private final float[][] quadUv=new float[4][2];
    private void subQuad(VertexConsumer out,RenderType type,V a,V b,V c,V d,float u0,float v0,float u1,float v1,boolean coatedPass){
        mixCorner(a,b,c,d,u0,v0,quadPos[0],quadRgba[0],quadUv[0]);
        mixCorner(a,b,c,d,u1,v0,quadPos[1],quadRgba[1],quadUv[1]);
        mixCorner(a,b,c,d,u1,v1,quadPos[2],quadRgba[2],quadUv[2]);
        mixCorner(a,b,c,d,u0,v1,quadPos[3],quadRgba[3],quadUv[3]);
        var center=scratchCenter.set(quadPos[0]).add(quadPos[1]).add(quadPos[2]).add(quadPos[3]).mul(.25F);
        float noise=(float)(Math.sin(center.x*19+time*.18)*Math.sin(center.z*17+time*.13)*.09);
        boolean coated=quill!=null?quill.exposed(center):coverage>=.999F||coverage>0&&surface.heightFraction(center.y)+noise<coverage*1.2F-.05F;
        if(coated!=coatedPass)return;
        for(int j=0;j<4;j++){
            V corner=j==0?a:j==1?b:j==2?c:d;
            var p=scratchPoint.set(quadPos[j]);
            if(quill!=null && !physicalQuill)quill.pull(p);else if(morph>0){surface.reshape(p,morph);}
            frame.transformPosition(p);
            int r=quadRgba[j][0],g=quadRgba[j][1],blue=quadRgba[j][2],alpha=quadRgba[j][3];
            if(coated&&quill!=null){
                int tissue=quill.color(center);r=(tissue>>16)&255;g=(tissue>>8)&255;blue=tissue&255;
            }else if(coated){boolean vein=Math.floorMod((int)Math.floor(center.x*12)+(int)Math.floor(center.y*9)+(int)Math.floor(center.z*12),13)==0;r=vein?82:24;g=vein?27:29;blue=vein?32:31;}
            out.vertex(p.x,p.y,p.z).color(r,g,blue,alpha).uv(coated?.5F:quadUv[j][0],coated?.5F:quadUv[j][1]).overlayCoords(corner.overlay).uv2(corner.light).normal(corner.nx,corner.ny,corner.nz).endVertex();
        }
    }
    private final class Collector implements VertexConsumer {
        final RenderType type;final List<V> vertices=new ArrayList<>();Vector3f p;int r=255,g=255,b=255,a=255,overlay,light;float u,v,nx,ny=1,nz;
        Collector(RenderType type){this.type=type;}
        void flush(){if(p!=null){vertices.add(new V(p,r,g,b,a,u,v,overlay,light,nx,ny,nz));p=null;}}
        void finish(boolean coatedPass){
            if(vertices.size()<4){if(coatedPass)vertices.clear();return;}
            var out=target.getBuffer(coatedPass?RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE):type);
            for(int q=0;q+3<vertices.size();q+=4){V a=vertices.get(q),b=vertices.get(q+1),c=vertices.get(q+2),d=vertices.get(q+3);
            int grid=vertices.size()<=256?4:vertices.size()<=1024?2:1;
            for(int x=0;x<grid;x++)for(int y=0;y<grid;y++){float u=x/(float)grid,v=y/(float)grid,un=(x+1)/(float)grid,vn=(y+1)/(float)grid;subQuad(out,type,a,b,c,d,u,v,un,vn,coatedPass);}}
            if(coatedPass)vertices.clear();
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
