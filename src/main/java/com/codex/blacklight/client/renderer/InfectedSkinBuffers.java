package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import java.util.*;

/** Retain species pixels beneath authored block anatomy; no random surface spikes. */
final class InfectedSkinBuffers implements MultiBufferSource {
    private static final Map<RenderType, Boolean> PASSTHROUGH = new IdentityHashMap<>();
    private final MultiBufferSource delegate;
    InfectedSkinBuffers(MultiBufferSource delegate){this.delegate=delegate;}
    static void prepare(net.minecraft.resources.ResourceLocation texture){
        isPassthrough(RenderType.entityCutoutNoCull(texture));
    }
    static void reload(){PASSTHROUGH.clear();}
    private static boolean isPassthrough(RenderType type) {
        Boolean cached = PASSTHROUGH.get(type);
        if (cached != null) return cached;
        boolean res = type.isOutline();
        if (!res) {
            String name = type.toString().toLowerCase(Locale.ROOT);
            res = name.contains("eyes") || name.contains("glint") || name.contains("shadow") || name.contains("infected_morphology");
        }
        if (PASSTHROUGH.size() < 512) PASSTHROUGH.put(type, res);
        return res;
    }
    @Override public VertexConsumer getBuffer(RenderType type){
        if(isPassthrough(type))return delegate.getBuffer(type);
        // Asking for another render type can flush BufferSource's current builder.
        // Never cache a consumer that may have been ended by a copied model layer.
        var mapped=InfectedMorphology.skinType(type);
        boolean shared=mapped==type&&(type==RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE)
                ||type==RenderType.entityCutoutNoCull(LineageRenderer.TILES)
                ||type==RenderType.entityCutoutNoCull(AnatomicalTissue.MATERIAL)
                ||type==RenderType.entityCutoutNoCull(SurfaceTissue.MATERIAL));
        var out=shared?BattleFrames.solid(delegate,type):delegate.getBuffer(mapped);
        var glow=InfectedMorphology.glowSink(type);
        float darken=InfectedMorphology.apexDarken();
        return glow==null&&darken<=.001F?out:new Skin(out,glow,darken,null);
    }
    /** For checking the world pass only. All vertices still go through the skin and glow layer. */
    static VertexConsumer underlying(VertexConsumer consumer){
        return consumer instanceof Skin skin?skin.out:consumer;
    }
    static VertexConsumer glow(VertexConsumer consumer){
        return consumer instanceof Skin skin?skin.glow:null;
    }
    /** All skin paths round to exactly the same colour, including the packed shader path. */
    static int packColor(VertexConsumer consumer,int color){
        int shaded=consumer instanceof Skin skin?shade(color,skin.darken):color;
        return CrowdStream.abgr(shaded);
    }
    static int shade(int color,float darken){
        if(!(darken>.001F))return color;
        int r=Math.clamp(Math.round((color>>>16&255)*(1F-darken*.64F)),0,255);
        int g=Math.clamp(Math.round((color>>>8&255)*(1F-darken*.74F)),0,255);
        int b=Math.clamp(Math.round((color&255)*(1F-darken*.70F)),0,255);
        return color&0xff000000|r<<16|g<<8|b;
    }
    // Preserve the part's animated geometry and the separate live glow stream.
    // A modded cube, custom colour, fracture capture or unrecognized destination
    // goes through the original part renderer with its own vertex consumer.
    static boolean batchPart(ModelPart part,com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                             VertexConsumer consumer,int light,int overlay,int color) {
        if (!(consumer instanceof Skin skin) || color != -1 || part.getClass()!=ModelPart.class
                || AdaptiveRagdoll.hasActiveFrame() || !ShaderQuads.supportedPass()) return false;
        var cubes=((com.codex.blacklight.mixin.client.ModelPartChildrenAccessor)(Object)part).blacklight$cubes();
        if (cubes.isEmpty()) return false;
        for (var cube:cubes) if (cube.getClass()!=ModelPart.Cube.class) return false;
        try (var page=ShaderQuads.begin(skin.out)) {
            if (page==null) return false;
            var sink=new Skin(skin.out,skin.glow,skin.darken,page);
            for (var cube:cubes) cube.compile(pose,sink,light,overlay,color);
            return true;
        }
    }

    record Skin(VertexConsumer out,VertexConsumer glow,float darken,ShaderQuads page) implements VertexConsumer,ConsumeAnatomy.Consumer {
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
            int darkColor=shade(color,darken);
            if(page!=null)page.vertex(x,y,z,darkColor,u,v,overlay,light,nx,ny,nz);
            else out.addVertex(x,y,z,darkColor,u,v,overlay,light,nx,ny,nz);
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
