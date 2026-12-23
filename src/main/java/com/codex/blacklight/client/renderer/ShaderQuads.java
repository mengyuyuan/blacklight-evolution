package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ShaderPackCompat;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Emit complete model quads through the optional Embeddium API. Its Oculus
 * serializer owns the tangent, midpoint UV, entity IDs and actual target stride.
 * A scope is shorter than a material/actor change, including in the shadow map. */
public final class ShaderQuads implements AutoCloseable,PackedFaces {
    private static final int WORDS=9,COUNT=1024;
    private static final boolean DISABLED=Boolean.getBoolean("blacklight.disableShaderQuads");
    private static ShaderQuads active;
    private final int[] page=new int[COUNT*WORDS];
    private final IntBuffer data=ByteBuffer.allocateDirect(COUNT*WORDS*4).order(ByteOrder.nativeOrder()).asIntBuffer();
    private final MethodHandle lookup,push;
    private VertexConsumer target;
    private Object writer;
    private int used;
    final ImpactSpray.PackedRing sprayRing = new ImpactSpray.PackedRing();
    final GunplayGeometry.PackedShape rounds = new GunplayGeometry.PackedShape(this);
    private boolean unsupported;
    private int blockSize = COUNT;

    private ShaderQuads(MethodHandle lookup,MethodHandle push){this.lookup=lookup;this.push=push;}
    private static final class OptionalApi {
        static final ShaderQuads INSTANCE=find();
        static ShaderQuads find(){
            if(ByteOrder.nativeOrder()!=ByteOrder.LITTLE_ENDIAN||DefaultVertexFormat.NEW_ENTITY.getVertexSize()!=36)return null;
            try{
                String root="net.caffeinemc.mods.sodium.api.vertex.";
                var api=Class.forName(root+"buffer.VertexBufferWriter");
                var format=Class.forName(root+"format.VertexFormatDescription");
                var model=Class.forName(root+"format.common.ModelVertex").getField("FORMAT").get(null);
                if(!Integer.valueOf(36).equals(format.getMethod("stride").invoke(model)))return null;
                var access=MethodHandles.publicLookup();
                var lookup=access.findStatic(api,"tryOf",MethodType.methodType(api,VertexConsumer.class))
                        .asType(MethodType.methodType(Object.class,VertexConsumer.class));
                var push=access.findVirtual(api,"push",MethodType.methodType(void.class,MemoryStack.class,long.class,int.class,format));
                push=MethodHandles.insertArguments(push,4,model)
                        .asType(MethodType.methodType(void.class,Object.class,MemoryStack.class,long.class,int.class));
                return new ShaderQuads(lookup,push);
            }catch(ReflectiveOperationException|LinkageError|RuntimeException unavailable){return null;}
        }
    }

    static boolean prepare(){return !DISABLED&&OptionalApi.INSTANCE!=null;}
    /** Resolve (never instantiate) the optional sorters used for interleaved
     * cutout, translucent and eye layers. No pipeline state or draw order changes. */
    static void prepareSorting(){
        for(String name:new String[]{
                "net.caffeinemc.mods.sodium.api.vertex.format.common.ParticleVertex",
                "net.irisshaders.iris.pipeline.programs.ShaderAccess",
                "de.odysseus.ithaka.digraph.MapDigraph",
                "de.odysseus.ithaka.digraph.util.fas.AbstractFeedbackArcSetProvider",
                "de.odysseus.ithaka.digraph.util.fas.SimpleFeedbackArcSetProvider",
                "me.jellysquid.mods.sodium.client.util.sorting.MergeSort",
                "me.jellysquid.mods.sodium.client.util.sorting.InsertionSort",
                "me.jellysquid.mods.sodium.client.render.immediate.model.EntityRenderer",
                "net.caffeinemc.mods.sodium.api.vertex.attributes.common.NormalAttribute",
                "net.caffeinemc.mods.sodium.api.vertex.attributes.common.OverlayAttribute",
                "it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap$KeySet",
                "it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap$KeyIterator",
                "it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap",
                "it.unimi.dsi.fastutil.objects.Object2IntAVLTreeMap",
                // The bundled FastUtil targets Java 8. Nest discovery alone omits
                // the inner classes needed for the first translucent render graph.
                "it.unimi.dsi.fastutil.objects.Object2IntAVLTreeMap$Entry",
                "it.unimi.dsi.fastutil.objects.Object2IntAVLTreeMap$KeyIterator",
                "it.unimi.dsi.fastutil.objects.Object2IntAVLTreeMap$KeySet",
                "it.unimi.dsi.fastutil.objects.AbstractObject2IntSortedMap$KeySet",
                "it.unimi.dsi.fastutil.objects.AbstractObject2IntSortedMap"}){
            try{Class.forName(name,false,ShaderQuads.class.getClassLoader()).getNestMembers();}
            catch(ClassNotFoundException|LinkageError|SecurityException ignored){}
        }
    }
    public static boolean supportedPass(){
        return !DISABLED&&(BattleFrames.shaderView()||ShaderPackCompat.shadowPass());
    }
    public static boolean writing(VertexConsumer out){
        return active!=null&&active.target==out;
    }
    // A flat sheet can be interleaved with closed boxes in the same part.
    public static void beforeVanilla(VertexConsumer out){
        if(writing(out))active.flush();
    }
    public static ShaderQuads begin(VertexConsumer out){
        return begin(out,false);
    }

    /** Only the NEW_ENTITY quads of ImpactSprayMaterial or GunplayVisuals, after the
     * entity pass. Close before requesting the next material or ending a batch. */
    static ShaderQuads beginSpray(VertexConsumer out){
        return begin(out,true);
    }

    /** Only for entity materials using NEW_ENTITY. Does not depend on the combat crowd budget. */
    public static ShaderQuads beginModel(VertexConsumer out) {
        return begin(out,false,true);
    }
    private static ShaderQuads begin(VertexConsumer out,boolean spray){
        return begin(out,spray,false);
    }
    private static ShaderQuads begin(VertexConsumer out,boolean spray,boolean model){
        if(DISABLED || active!=null || out==null || !model && !(out instanceof BufferBuilder) || out instanceof BufferBuilder builder && !builder.building()
                ||!model && (spray ? !ShaderPackCompat.active() : !BattleFrames.shaderView()&&!ShaderPackCompat.shadowPass()))return null;
        var batch=OptionalApi.INSTANCE;
        if(batch==null||batch.unsupported)return null;
        try{batch.writer=(Object)batch.lookup.invokeExact(out);}
        catch(Throwable error){
            if(error instanceof VirtualMachineError fatal)throw fatal;
            batch.unsupported=true;
            return null;
        }
        if(batch.writer==null)return null;
        batch.bindTarget(out);
        active=batch;
        return batch;
    }
    public void vertex(float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz){
        int abgr=color&0xff00ff00|(color&0xff)<<16|(color>>>16&0xff);
        packed(x,y,z,abgr,u,v,overlay,light,CrowdStream.packNormal(nx,ny,nz));
    }
    static PackedFaces sink(VertexConsumer out){
        if(out instanceof CrowdStream stream)return stream;
        return active!=null&&active.target==out?active:null;
    }
    @Override public void packed(float x,float y,float z,int rgba,float u,float v,int overlay,int light,int normal){
        if(used==COUNT)flush();
        put(used++*WORDS,x,y,z,rgba,u,v,overlay,light,normal);
    }
    @Override public void quad(org.joml.Vector3f a,org.joml.Vector3f b,org.joml.Vector3f c,org.joml.Vector3f d,
                               int color,int overlay,int light,int normal,
                               float u0,float v0,float u1,float v1,float u2,float v2,float u3,float v3){
        // Reserve four complete vertices at once. Partial quads still use the checked path.
        if(used>COUNT-4){
            if((used&3)!=0){
                PackedFaces.super.quad(a,b,c,d,color,overlay,light,normal,u0,v0,u1,v1,u2,v2,u3,v3);
                return;
            }
            flush();
        }
        int i=used*WORDS;
        used+=4;
        put(i,        a.x,a.y,a.z,color,u0,v0,overlay,light,normal);
        put(i+WORDS,  b.x,b.y,b.z,color,u1,v1,overlay,light,normal);
        put(i+WORDS*2,c.x,c.y,c.z,color,u2,v2,overlay,light,normal);
        put(i+WORDS*3,d.x,d.y,d.z,color,u3,v3,overlay,light,normal);
    }
    /** Emit the exact closing corner of a triangular model face without recomputing light, UV or normal. */
    public void closeTriangle() {
        if ((used & 3)!=3) throw new IllegalStateException("Expected three triangle vertices");
        System.arraycopy(page,(used-1)*WORDS,page,used*WORDS,WORDS);
        used++;
    }
    /** A flat-shaded triangle is one complete quad, including its duplicated final corner. */
    public void triangle(float[] xyz, int[] at, int index, int color, float[][] uv, int overlay, int light,
                         float nx, float ny, float nz) {
        if (used==COUNT) flush();
        int offset = used * WORDS;
        int normal = CrowdStream.packNormal(nx,ny,nz);
        int abgr = CrowdStream.abgr(color);
        for (int i=0; i<3; i++) {
            int p = at[index+i];
            put(offset,xyz[p],xyz[p+1],xyz[p+2],abgr,uv[i][0],uv[i][1],overlay,light,normal);
            offset += WORDS;
        }
        System.arraycopy(page,offset-WORDS,page,offset,WORDS);
        used+=4;
    }
    private void put(int i,float x,float y,float z,int rgba,float u,float v,int overlay,int light,int normal){
        page[i]=Float.floatToRawIntBits(x);
        page[i+1]=Float.floatToRawIntBits(y);
        page[i+2]=Float.floatToRawIntBits(z);
        page[i+3]=rgba;
        page[i+4]=Float.floatToRawIntBits(u);
        page[i+5]=Float.floatToRawIntBits(v);
        page[i+6]=overlay;
        page[i+7]=light;
        page[i+8]=normal;
    }
    private void bindTarget(VertexConsumer out) {
        target = out;
        // Only composite consumers need a bounded scratch frame for each delegated push.
        blockSize = out instanceof BufferBuilder ? COUNT : 128;
    }

    private void flush(){
        int n=used;used=0;
        if(n==0)return;
        if((n&3)!=0)throw new IllegalStateException("Incomplete model quad");
        data.clear().put(page,0,n*WORDS).flip();
        // Outline and glint writers may duplicate the input onto LWJGL's stack for each delegate.
        int block = blockSize;
        long base = MemoryUtil.memAddress(data);
        for (int at=0; at<n; at+=block) try(var stack=MemoryStack.stackPush()){
            push.invokeExact(writer,stack,base+(long)at*WORDS*4,Math.min(n-at,block));
        }catch(RuntimeException|Error error){throw error;}
        catch(Throwable error){throw new IllegalStateException("Could not submit model quads",error);}
    }
    @Override public void close(){
        try{flush();}finally{target=null;writer=null;blockSize=COUNT;active=null;}
    }
}
