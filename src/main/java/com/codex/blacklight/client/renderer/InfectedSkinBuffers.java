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
    /** Same tint as Skin.vertex, packed once for an entire piece. */
    static int packColor(VertexConsumer consumer,float r,float g,float b,float a){
        if(consumer instanceof Skin skin&&skin.darken>.001F){
            r*=1F-skin.darken*.64F;
            g*=1F-skin.darken*.74F;
            b*=1F-skin.darken*.70F;
        }
        return CrowdStream.rgba(r,g,b,a);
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
            for (var cube:cubes) cube.compile(pose,sink,light,overlay,1,1,1,1);
            return true;
        }
    }

    record Skin(VertexConsumer out,VertexConsumer glow,float darken,ShaderQuads page) implements VertexConsumer,ConsumeAnatomy.Consumer {
        @Override public void vertex(float x,float y,float z,float r,float g,float b,float a,float u,float v,int overlay,int light,float nx,float ny,float nz){
            float dr=darken>.001F?r*(1F-darken*.64F):r,dg=darken>.001F?g*(1F-darken*.74F):g,db=darken>.001F?b*(1F-darken*.70F):b;
            if(page!=null)page.packed(x,y,z,CrowdStream.rgba(dr,dg,db,a),u,v,overlay,light,CrowdStream.packNormal(nx,ny,nz));
            else out.vertex(x,y,z,dr,dg,db,a,u,v,overlay,light,nx,ny,nz);
            if(glow!=null)glow.vertex(x,y,z,r,g,b,a,u,v,overlay,light,nx,ny,nz);
        }
        public void endVertex(){if(out!=null)out.endVertex();if(glow!=null)glow.endVertex();}
        public void defaultColor(int r,int g,int b,int a){if(out!=null)out.defaultColor(r,g,b,a);}
        public void unsetDefaultColor(){if(out!=null)out.unsetDefaultColor();}
        @Override public VertexConsumer vertex(double x,double y,double z){out.vertex(x,y,z);if(glow!=null)glow.vertex(x,y,z);return this;}
        // Decay is local geometry, not an opaque dark-red coat over every species.
        // Keep sheep colours, cow spots, fish variants and village clothing readable.
        @Override public VertexConsumer color(int r,int g,int b,int a){
            int dr=darken>.001F?Math.max(0,Math.min(255,Math.round(r*(1F-darken*.64F)))):r;
            int dg=darken>.001F?Math.max(0,Math.min(255,Math.round(g*(1F-darken*.74F)))):g;
            int db=darken>.001F?Math.max(0,Math.min(255,Math.round(b*(1F-darken*.70F)))):b;
            out.color(dr,dg,db,a);if(glow!=null)glow.color(r,g,b,a);return this;
        }
        @Override public VertexConsumer uv(float u,float v){out.uv(u,v);if(glow!=null)glow.uv(u,v);return this;}
        @Override public VertexConsumer overlayCoords(int u,int v){out.overlayCoords(u,v);return this;}
        @Override public VertexConsumer uv2(int u,int v){out.uv2(u,v);return this;}
        @Override public VertexConsumer normal(float x,float y,float z){out.normal(x,y,z);if(glow!=null)glow.normal(x,y,z);return this;}
        @Override public void anatomy(int id){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(id);}
        @Override public void anatomy(float[] weights){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(weights);}
        @Override public void anatomy(ModelPart p){if(out instanceof ConsumeAnatomy.Consumer c)c.anatomy(p);}
    }
}
