package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import java.util.*;

/** Retain species pixels beneath authored block anatomy; no random surface spikes. */
final class InfectedSkinBuffers implements MultiBufferSource {
    private final MultiBufferSource delegate;
    InfectedSkinBuffers(MultiBufferSource delegate){this.delegate=delegate;}
    @Override public VertexConsumer getBuffer(RenderType type){
        String name=type.toString().toLowerCase(Locale.ROOT);
        if(type.isOutline()||name.contains("eyes")||name.contains("glint")||name.contains("shadow")||name.contains("infected_morphology"))return delegate.getBuffer(type);
        // Asking for another render type can flush BufferSource's current builder.
        // Never cache a consumer that may have been ended by a copied model layer.
        var out=delegate.getBuffer(InfectedMorphology.skinType(type));
        var glow=InfectedMorphology.glowSink(type);
        float darken=InfectedMorphology.apexDarken();
        return glow==null&&darken<=.001F?out:new Skin(out,glow,darken);
    }
    private record Skin(VertexConsumer out,VertexConsumer glow,float darken) implements VertexConsumer,ConsumeAnatomy.Consumer {
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
            int darkColor=color;
            if(darken>.001F){
                int a=(color>>>24)&0xFF;
                int r=Math.max(0,Math.min(255,Math.round(((color>>>16)&0xFF)*(1F-darken*.64F))));
                int g=Math.max(0,Math.min(255,Math.round(((color>>>8)&0xFF)*(1F-darken*.74F))));
                int b=Math.max(0,Math.min(255,Math.round((color&0xFF)*(1F-darken*.70F))));
                darkColor=(a<<24)|(r<<16)|(g<<8)|b;
            }
            out.addVertex(x,y,z,darkColor,u,v,overlay,light,nx,ny,nz);
            if(glow!=null)glow.addVertex(x,y,z,color,u,v,overlay,light,nx,ny,nz);
        }
        @Override public VertexConsumer addVertex(float x,float y,float z){out.addVertex(x,y,z);if(glow!=null)glow.addVertex(x,y,z);return this;}
        // Decay is local geometry, not an opaque dark-red coat over every species.
        // Keep sheep colours, cow spots, fish variants and village clothing readable.
        @Override public VertexConsumer setColor(int r,int g,int b,int a){
            int dr=darken>.001F?Math.max(0,Math.min(255,Math.round(r*(1F-darken*.64F)))):r;
            int dg=darken>.001F?Math.max(0,Math.min(255,Math.round(g*(1F-darken*.74F)))):g;
            int db=darken>.001F?Math.max(0,Math.min(255,Math.round(b*(1F-darken*.70F)))):b;
            out.setColor(dr,dg,db,a);if(glow!=null)glow.setColor(r,g,b,a);return this;
        }
        @Override public VertexConsumer setUv(float u,float v){out.setUv(u,v);if(glow!=null)glow.setUv(u,v);return this;}
        @Override public VertexConsumer setUv1(int u,int v){out.setUv1(u,v);return this;}
        @Override public VertexConsumer setUv2(int u,int v){out.setUv2(u,v);return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){out.setNormal(x,y,z);if(glow!=null)glow.setNormal(x,y,z);return this;}
        @Override public void anatomy(int id){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(id);}
        @Override public void anatomy(float[] weights){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(weights);}
        @Override public void anatomy(ModelPart p){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(p);}
    }
}
