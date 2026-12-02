package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.GreeneTendrilPod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import java.util.*;

public final class GreeneTendrilPodRenderer extends EntityRenderer<GreeneTendrilPod> {
    private record NearbyBlocks(long tick,List<AABB> boxes){}
    private final Map<GreeneTendrilPod,NearbyBlocks> obstacles=new WeakHashMap<>();
    public GreeneTendrilPodRenderer(EntityRendererProvider.Context context){super(context);}
    @Override public ResourceLocation getTextureLocation(GreeneTendrilPod pod){return ConsumedMobVisuals.WHITE;}
    private static Vec3 vec(BlackTendrilMesh.P p){return new Vec3(p.x(),p.y(),p.z());}
    static BlackTendrilMesh.Surface surface(PoseStack pose,VertexConsumer out,int light){
        int readLight=LightTexture.pack(Math.max(9,LightTexture.block(light)),LightTexture.sky(light));
        var last=pose.last();
        var pm=last.pose();
        var nm=last.normal();
        float m00=pm.m00(),m10=pm.m10(),m20=pm.m20(),m30=pm.m30();
        float m01=pm.m01(),m11=pm.m11(),m21=pm.m21(),m31=pm.m31();
        float m02=pm.m02(),m12=pm.m12(),m22=pm.m22(),m32=pm.m32();
        float n00=nm.m00(),n10=nm.m10(),n20=nm.m20();
        float n01=nm.m01(),n11=nm.m11(),n21=nm.m21();
        float n02=nm.m02(),n12=nm.m12(),n22=nm.m22();
        int overlay=net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        return (p,q,r,s,color)->{
            float ax=(float)p.x(),ay=(float)p.y(),az=(float)p.z();
            float bx=(float)q.x(),by=(float)q.y(),bz=(float)q.z();
            float cx=(float)r.x(),cy=(float)r.y(),cz=(float)r.z();
            float dx=(float)s.x(),dy=(float)s.y(),dz=(float)s.z();
            float e1x=bx-ax,e1y=by-ay,e1z=bz-az;
            float e2x=dx-ax,e2y=dy-ay,e2z=dz-az;
            float nx=e1y*e2z-e1z*e2y,ny=e1z*e2x-e1x*e2z,nz=e1x*e2y-e1y*e2x;
            float lenSq=nx*nx+ny*ny+nz*nz;
            if(lenSq>1e-12F){float inv=(float)(1.0/Math.sqrt(lenSq));nx*=inv;ny*=inv;nz*=inv;}else{nx=0F;ny=1F;nz=0F;}
            float tnx=Math.fma(n00,nx,Math.fma(n10,ny,n20*nz));
            float tny=Math.fma(n01,nx,Math.fma(n11,ny,n21*nz));
            float tnz=Math.fma(n02,nx,Math.fma(n12,ny,n22*nz));
            float rc=((color>>>16)&255)/255F,gc=((color>>>8)&255)/255F,bc=(color&255)/255F,ac=((color>>>24)&255)/255F;
            out.vertex(Math.fma(m00,ax,Math.fma(m10,ay,Math.fma(m20,az,m30))),Math.fma(m01,ax,Math.fma(m11,ay,Math.fma(m21,az,m31))),Math.fma(m02,ax,Math.fma(m12,ay,Math.fma(m22,az,m32))),rc,gc,bc,ac,.5F,.5F,overlay,readLight,tnx,tny,tnz);
            out.vertex(Math.fma(m00,bx,Math.fma(m10,by,Math.fma(m20,bz,m30))),Math.fma(m01,bx,Math.fma(m11,by,Math.fma(m21,bz,m31))),Math.fma(m02,bx,Math.fma(m12,by,Math.fma(m22,bz,m32))),rc,gc,bc,ac,.5F,.5F,overlay,readLight,tnx,tny,tnz);
            out.vertex(Math.fma(m00,cx,Math.fma(m10,cy,Math.fma(m20,cz,m30))),Math.fma(m01,cx,Math.fma(m11,cy,Math.fma(m21,cz,m31))),Math.fma(m02,cx,Math.fma(m12,cy,Math.fma(m22,cz,m32))),rc,gc,bc,ac,.5F,.5F,overlay,readLight,tnx,tny,tnz);
            out.vertex(Math.fma(m00,dx,Math.fma(m10,dy,Math.fma(m20,dz,m30))),Math.fma(m01,dx,Math.fma(m11,dy,Math.fma(m21,dz,m31))),Math.fma(m02,dx,Math.fma(m12,dy,Math.fma(m22,dz,m32))),rc,gc,bc,ac,.5F,.5F,overlay,readLight,tnx,tny,tnz);
        };
    }
    @Override public void render(GreeneTendrilPod pod,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        long tick=pod.level().getGameTime();
        var terrain=obstacles.get(pod);
        if(terrain==null || terrain.tick()!=tick){
            var around=pod.getBoundingBox().inflate(GreeneTendrilPod.RADIUS+.25,2,GreeneTendrilPod.RADIUS+.25);
            var boxes=new ArrayList<AABB>();
            for(var shape:pod.level().getBlockCollisions(pod,around))
                for(var box:shape.toAabbs())if(box.maxY>pod.getY()+.015)boxes.add(box.move(-pod.getX(),-pod.getY(),-pod.getZ()));
            terrain=new NearbyBlocks(tick,boxes);obstacles.put(pod,terrain);
        }
        var boxes=terrain.boxes();
        BlackTendrilMesh.draw(surface(pose,out,light),(a,b)->{
            if(boxes.isEmpty())return null;
            var from=vec(a);var to=vec(b);Vec3 hit=null;
            for(var box:boxes){
                if(box.contains(from))return a;
                var contact=box.clip(from,to);
                if(contact.isPresent()){hit=contact.get();to=hit;}
            }
            return hit==null?null:new BlackTendrilMesh.P(hit.x,hit.y,hit.z);
        },pod.age(partial),Math.floorMod(pod.getUUID().hashCode(),8192)*.001,GreeneTendrilPod.WINDUP,GreeneTendrilPod.RADIUS);
    }
    @Override public boolean shouldRender(GreeneTendrilPod pod,net.minecraft.client.renderer.culling.Frustum f,double x,double y,double z){
        return pod.shouldRender(x,y,z)&&f.isVisible(pod.getBoundingBox().inflate(GreeneTendrilPod.RADIUS));
    }
}
