package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.AdaptiveRagdoll.Vertex;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A cut preserves the order of the skin, wound walls and emissive layers.
 * Request the shader's material once for a contiguous run. Never retain the
 * writer beyond that run, including across an intervening material. */
final class RagdollSurface {
    private RagdollSurface() {}

    static int end(List<Vertex> vertices,int start) {
        var type=vertices.get(start).type;
        int at=start+1;
        while (at<vertices.size() && vertices.get(at).type==type) at++;
        return at;
    }

    static ShaderQuads begin(net.minecraft.client.renderer.RenderType type,VertexConsumer out,int count) {
        // A detached body also renders at AFTER_ENTITIES, when the world-only
        // batch has closed. Its own buffer still accepts complete model quads.
        // Never bypass a custom vertex consumer or the private crowd stream.
        if (!(out instanceof com.mojang.blaze3d.vertex.BufferBuilder) || (count&3)!=0 || type.format()!=DefaultVertexFormat.NEW_ENTITY
                || type.mode()!=VertexFormat.Mode.QUADS || out instanceof CrowdStream) return null;
        return ShaderQuads.beginModel(out);
    }

    static void original(List<Vertex> skin,MultiBufferSource buffers) {
        for(int i=0;i<skin.size();) {
            int stop=end(skin,i);
            var out=buffers.getBuffer(skin.get(i).type);
            for(;i<stop;i++) {
                var v=skin.get(i);
                v.emit(out,v.p,v.n,v.color,v.overlay,v.light);
            }
        }
    }

    static void live(List<Vertex> skin,MultiBufferSource buffers,Matrix4f matrix,Matrix3f normals,Vec3 origin) {
        var point=new Vector3f();
        var normal=new Vector3f();
        for(int i=0;i<skin.size();) {
            int stop=end(skin,i);
            var first=skin.get(i);
            var out=buffers.getBuffer(first.type);
            try(var batch=begin(first.type,out,stop-i)) {
                for(;i<stop;i++) {
                    var v=skin.get(i);
                    point.set((float)(v.p.x-origin.x),(float)(v.p.y-origin.y),(float)(v.p.z-origin.z));
                    matrix.transformPosition(point);
                    normals.transform(normal.set((float)v.n.x,(float)v.n.y,(float)v.n.z));
                    unit(normal);
                    emit(v.u,v.v,out,batch,point,normal,v.color,v.overlay,v.light);
                }
            }
        }
    }

    // Match the double-precision Vec3.normalize threshold and division for
    // freshly projected wound walls. Tiny or collapsed normals remain zero.
    static void unit(Vector3f n) {
        double x=n.x,y=n.y,z=n.z;
        double length=Math.sqrt(x*x+y*y+z*z);
        if (length<1e-4) n.zero();
        else n.set((float)(x/length),(float)(y/length),(float)(z/length));
    }

    static void rigid(List<Vertex> skin,MultiBufferSource buffers,Matrix4f matrix,Matrix3f normals,
                      Vector3f point,Vector3f normal,float flow,int hurtV,int light) {
        for(int i=0;i<skin.size();) {
            int stop=end(skin,i);
            var first=skin.get(i);
            var out=buffers.getBuffer(first.type);
            try(var batch=begin(first.type,out,stop-i)) {
                drawRigid(skin,i,stop,out,batch,matrix,normals,point,normal,flow,hurtV,light);
            }
            i=stop;
        }
    }

    static void drawRigid(List<Vertex> skin,int start,int stop,VertexConsumer out,ShaderQuads batch,
                          Matrix4f matrix,Matrix3f normals,Vector3f point,Vector3f normal,float flow,int hurtV,int light) {
        // Flat faces reuse normals and tint. Cut edges can vary per corner, even inside a single quad.
        Vec3 previous=null;
        int packed=0,color=0,lastColor=0;
        for(int i=start;i<stop;i++) {
            var v=skin.get(i);
            matrix.transformPosition(point.set((float)v.p.x,(float)v.p.y,(float)v.p.z));
            if(!v.n.equals(previous)) {
                previous=v.n;
                normals.transform(normal.set((float)v.n.x,(float)v.n.y,(float)v.n.z)).normalize();
                if(batch!=null)packed=CrowdStream.packNormal(normal.x,normal.y,normal.z);
            }
            if(i==start||v.color!=lastColor) {
                color=lastColor=v.color;
                if(flow>0) {
                    int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
                    color=(color&0xff000000)|((int)(r*(1-flow*.45F))<<16)
                            |((int)(g*(1-flow*.85F))<<8)|(int)(b*(1-flow*.8F));
                }
                if(batch!=null)color=CrowdStream.abgr(color);
            }
            int overlay=OverlayTexture.pack(v.overlay&0xffff,hurtV);
            if(batch!=null)batch.packed(point.x,point.y,point.z,color,v.u,v.v,overlay,light,packed);
            else emit(v.u,v.v,out,null,point,normal,color,overlay,light);
        }
    }

    static void emit(float u,float v,VertexConsumer out,ShaderQuads batch,Vector3f p,Vector3f n,
                             int color,int overlay,int light) {
        if(batch!=null)batch.vertex(p.x,p.y,p.z,color,u,v,overlay,light,n.x,n.y,n.z);
        else out.addVertex(p.x,p.y,p.z).setColor(color).setUv(u,v)
                .setOverlay(overlay).setLight(light).setNormal(n.x,n.y,n.z);
    }
}
