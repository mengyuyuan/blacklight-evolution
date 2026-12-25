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

/** A scope ends before the material or actor changes, including in shadow maps.
 * Compatible shader entity buffers can accept prepacked complete quads. Wrappers
 * and unknown formats retain their own model serializer. */
public final class ShaderQuads implements AutoCloseable,PackedFaces {
    private static final int WORDS=9;
    static final int COUNT=1024;
    private static final boolean DISABLED=Boolean.getBoolean("blacklight.disableShaderQuads");
    private static ShaderQuads active;
    private final int[] page=new int[COUNT*WORDS];
    private final QuadUv[] authoredUv=new QuadUv[COUNT/4];
    private boolean hasAuthoredUv;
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
    /** Unwrapped native buffers can reuse baked corners even without a graphics mod.
     * Shader packs keep ownership of the vertex layout and all non-world passes. */
    public static boolean plain(VertexConsumer out) {
        return !DISABLED && out != null && (out instanceof CrowdStream || out.getClass() == BufferBuilder.class)
                && !ShaderPackCompat.active();
    }
    public static boolean supportedPass(){
        return !DISABLED&&(BattleFrames.shaderView()||ShaderPackCompat.shadowPass());
    }
    private final org.joml.Vector3f effectPoint = new org.joml.Vector3f();
    private final org.joml.Vector3f effectNormal = new org.joml.Vector3f();

    /** Full-bright ribbons and white-texture debris keep their per-corner alpha.
     * A foreign consumer still receives the original vertex layout and transform. */
    static void effect(VertexConsumer out,com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                       float x,float y,float z,int argb,int light,float nx,float ny,float nz){
        var page=active;
        int overlay=net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        if(page==null||page.target!=out){
            out.vertex(pose.pose(),x,y,z).color(argb).uv(.5F,.5F).overlayCoords(overlay)
                    .uv2(light).normal(pose.normal(),nx,ny,nz).endVertex();
            return;
        }
        var p=page.effectPoint;
        var n=page.effectNormal;
        pose.pose().transformPosition(x,y,z,p);
        pose.normal().transform(nx,ny,nz,n);
        page.vertex(p.x,p.y,p.z,argb,.5F,.5F,overlay,light,n.x,n.y,n.z);
    }

    public static boolean writing(VertexConsumer out){
        return active!=null&&active.target==out;
    }
    // A flat sheet can be interleaved with closed boxes in the same part.
    public static void beforeVanilla(VertexConsumer out){
        if(writing(out))active.flush();
    }
    public static ShaderQuads begin(VertexConsumer out){
        if (out instanceof CrowdStream) return null;
        return begin(out,false,plain(out));
    }

    /** Only the NEW_ENTITY quads of ImpactSprayMaterial or GunplayVisuals, after the
     * entity pass. Close before requesting the next material or ending a batch. */
    static ShaderQuads beginSpray(VertexConsumer out){
        return begin(out,true);
    }

    /** A complete entity quad list owns its buffer even after the living
     * entity phase has closed. Keep wrappers and other layouts on their
     * original writers. Only the caller knows the material boundaries. */
    static ShaderQuads beginEntity(net.minecraft.client.renderer.RenderType type,VertexConsumer out) {
        if (!(out instanceof BufferBuilder) || out instanceof CrowdStream
                || type.format()!=DefaultVertexFormat.NEW_ENTITY
                || type.mode()!=com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS) return null;
        return beginModel(out);
    }

    /** Only for entity materials using NEW_ENTITY. Does not depend on the combat crowd budget. */
    /** The vanilla outline pass returns a two-destination consumer. Its public writer
     * can accept a whole quad page. Never unwrap it, or bypass its per-target colour.
     * beginModel still requires the active renderer to advertise a compatible writer. */
    public static boolean vehicleConsumer(VertexConsumer out) {
        return out instanceof BufferBuilder || !DISABLED && out!=null
                && out.getClass().getNestHost()==com.mojang.blaze3d.vertex.VertexMultiConsumer.class;
    }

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
    // Store after quad() so a full page is flushed before tagging the new face.
    void authored(QuadUv uv){
        if ((used&3)!=0 || used==0) return;
        authoredUv[(used>>2)-1]=uv;
        hasAuthoredUv=true;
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
    /** Four words per corner: position offset, normal offset and the original UV bits. */
    public void skin(float[] xyz, int[] packedNormals, int[] corners, int color, int overlay, int light) {
        skin(xyz,packedNormals,corners,corners.length,color,overlay,light);
    }
    /** Only the selected prefix of the reusable hand buffer belongs to this draw. */
    public void skin(float[] xyz, int[] packedNormals, int[] corners, int length, int color, int overlay, int light) {
        skin(xyz,packedNormals,corners,length,color,overlay,light,null);
    }
    public void skin(float[] xyz,int[] packedNormals,int[] corners,int length,int color,int overlay,int light,QuadUv[] uv) {
        if ((used & 3) != 0 || length < 0 || length > corners.length || length % 16 != 0)
            throw new IllegalArgumentException("Incomplete skin quads");
        int tint = CrowdStream.abgr(color);
        int src = 0;
        while (src < length) {
            if (used == COUNT) flush();
            int count = Math.min(COUNT - used, (length - src) / 4);
            if(uv!=null){
                System.arraycopy(uv,src/16,authoredUv,used/4,count/4);
                hasAuthoredUv=true;
            }
            int dst = used * WORDS;
            for (int end = src + count*4; src < end; src += 4) {
                int p = corners[src];
                page[dst] = Float.floatToRawIntBits(xyz[p]);
                page[dst+1] = Float.floatToRawIntBits(xyz[p+1]);
                page[dst+2] = Float.floatToRawIntBits(xyz[p+2]);
                page[dst+3] = tint;
                page[dst+4] = corners[src+2];
                page[dst+5] = corners[src+3];
                page[dst+6] = overlay;
                page[dst+7] = light;
                page[dst+8] = packedNormals[corners[src+1]];
                dst += WORDS;
            }
            used += count;
        }
    }

    // One fixed eight-point ground imprint. Reuse the projected rim for both
    // adjacent triangles and the same light and normal for the entire surface.
    private final org.joml.Vector3f[] imprint = new org.joml.Vector3f[9];
    {
        for (int i=0; i<imprint.length; i++) imprint[i]=new org.joml.Vector3f();
    }
    void imprint(com.mojang.blaze3d.vertex.PoseStack.Pose pose, double x,double y,double z,
                 net.minecraft.world.phys.Vec3 normal, java.util.List<net.minecraft.world.phys.Vec3> rim,
                 float growth, int argb, int light, boolean simple, int step) {
        int tint=CrowdStream.abgr(argb);
        int overlay=net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        var n=pose.normal().transform((float)normal.x,(float)normal.y,(float)normal.z,faceNormal);
        int packed=CrowdStream.packNormal(n.x,n.y,n.z);
        var v=imprint;
        var matrix=pose.pose();
        for (int i=0; i<8; i+=step) {
            var offset=rim.get(i);
            matrix.transformPosition((float)(x+offset.x*growth),(float)(y+offset.y*growth),
                    (float)(z+offset.z*growth),v[i]);
        }
        if (simple) {
            quad(v[0],v[2],v[4],v[6],tint,overlay,light,packed,.5F,.5F,.5F,.5F,.5F,.5F,.5F,.5F);
            return;
        }
        matrix.transformPosition((float)x,(float)y,(float)z,v[8]);
        for (int i=0; i<8; i+=step*2)
            quad(v[8],v[i],v[i+step],v[(i+step*2)&7],tint,overlay,light,packed,.5F,.5F,.5F,.5F,.5F,.5F,.5F,.5F);
    }

    public static int normal(float nx, float ny, float nz) {
        return CrowdStream.packNormal(nx,ny,nz);
    }

    private final org.joml.Vector3f faceNormal = new org.joml.Vector3f();

    /**
     * Submit a flat, posed triangle list in page-sized runs. Each source record contains
     * three (position index, u bits, v bits) tuples followed by the prepacked tint.
     * Positions, normals, light and overlay are evaluated for the current draw.
     */
    public void surface(float[] xyz, int[] records, float[] normals, com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                        int overlay, int light) {
        submitSurface(xyz,records,normals,pose,null,overlay,light);
    }

    public void articulated(float[] xyz, int[] records, int[] perCorner, int overlay, int light) {
        submitSurface(xyz,records,null,null,perCorner,overlay,light);
    }

    private void submitSurface(float[] xyz, int[] records, float[] normals,
                               com.mojang.blaze3d.vertex.PoseStack.Pose pose, int[] perCorner,
                               int overlay, int light) {
        if ((used & 3) != 0 || records.length % 10 != 0
                || (perCorner==null ? normals.length : perCorner.length) != records.length/10*3)
            throw new IllegalArgumentException("Incomplete triangle mesh");
        var normal = faceNormal;
        int src=0, ni=0;
        while (src < records.length) {
            if (used == COUNT) flush();
            int count = Math.min((COUNT-used)/4, (records.length-src)/10);
            int dst = used * WORDS;
            for (int end = src + count*10; src < end; src += 10, ni += 3) {
                int a,b,c;
                if (perCorner==null) {
                    normal.set(normals[ni], normals[ni+1], normals[ni+2]);
                    pose.normal().transform(normal);
                    a=b=c= CrowdStream.packNormal(normal.x,normal.y,normal.z);
                } else {
                    a=perCorner[ni];
                    b=perCorner[ni+1];
                    c=perCorner[ni+2];
                }
                int tint = records[src+9];
                corner(page,dst,xyz,records,src,tint,overlay,light,a);
                corner(page,dst+WORDS,xyz,records,src+3,tint,overlay,light,b);
                corner(page,dst+2*WORDS,xyz,records,src+6,tint,overlay,light,c);
                System.arraycopy(page,dst+2*WORDS,page,dst+3*WORDS,WORDS);
                dst += 4*WORDS;
            }
            used += count*4;
        }
    }

    private static void corner(int[] sink, int dst, float[] xyz, int[] record, int at,
                               int tint, int overlay, int light, int normal) {
        int p=record[at];
        sink[dst] = Float.floatToRawIntBits(xyz[p]);
        sink[dst+1] = Float.floatToRawIntBits(xyz[p+1]);
        sink[dst+2] = Float.floatToRawIntBits(xyz[p+2]);
        sink[dst+3] = tint;
        sink[dst+4] = record[at+1];
        sink[dst+5] = record[at+2];
        sink[dst+6] = overlay;
        sink[dst+7] = light;
        sink[dst+8] = normal;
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
        try {
            submitPage(n);
        } finally {
            // A following material can mix dynamic triangles with rigid faces.
            if(hasAuthoredUv) {
                java.util.Arrays.fill(authoredUv,0,(n+3)/4,null);
                hasAuthoredUv=false;
            }
        }
    }
    private void submitPage(int n){
        if((n&3)!=0)throw new IllegalStateException("Incomplete model quad");
        if(target!=null&&writer==target&&target.getClass()==BufferBuilder.class&&ShaderPackCompat.active()
                &&ShaderEntitySink.submit(writer,page,n,hasAuthoredUv?authoredUv:null))return;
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
