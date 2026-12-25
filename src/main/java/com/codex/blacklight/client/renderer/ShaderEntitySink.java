package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Optional direct writer for the standard extended entity format. Do not touch
 * generic consumers, render targets or the ownership of BufferBuilder storage.
 * The registered serializer is authoritative for both layout and tangent rules.
 */
final class ShaderEntitySink {
    private static final String API="net.caffeinemc.mods.sodium.api.vertex.";
    private static final String IRIS="net.irisshaders.iris.";
    private static final String SERIALIZER=IRIS+"compat.sodium.impl.vertex_format.ModelToEntityVertexSerializer";
    private static final int STRIDE=56;
    private static final ShaderEntitySink INSTANCE=link();

    private final Object descriptor;
    private final MethodHandle currentFormat,push,entity,block,item;
    private final ByteBuffer output=ByteBuffer.allocateDirect(ShaderQuads.COUNT*STRIDE).order(ByteOrder.nativeOrder());
    private boolean failed;

    private ShaderEntitySink(Object descriptor,MethodHandle currentFormat,MethodHandle push,Object state)
            throws ReflectiveOperationException {
        this.descriptor=descriptor;
        this.currentFormat=currentFormat.asType(MethodType.methodType(Object.class,Object.class));
        this.push=MethodHandles.insertArguments(push,4,descriptor)
                .asType(MethodType.methodType(void.class,Object.class,MemoryStack.class,long.class,int.class));
        this.entity=idGetter(state,"getCurrentRenderedEntity");
        this.block=idGetter(state,"getCurrentRenderedBlockEntity");
        this.item=idGetter(state,"getCurrentRenderedItem");
    }

    private static MethodHandle idGetter(Object state,String name) throws ReflectiveOperationException {
        return MethodHandles.publicLookup().findVirtual(state.getClass(),name,MethodType.methodType(int.class)).bindTo(state);
    }

    private static ShaderEntitySink link(){
        try{
            String arch=System.getProperty("os.arch","");
            if(Boolean.getBoolean("blacklight.disableExtendedQuads")||ByteOrder.nativeOrder()!=ByteOrder.LITTLE_ENDIAN
                    ||!("amd64".equalsIgnoreCase(arch)||"x86_64".equalsIgnoreCase(arch)))return null;
            var iris=(VertexFormat)Class.forName(IRIS+"vertices.IrisVertexFormats").getField("ENTITY").get(null);
            if(iris==null||iris.getVertexSize()!=STRIDE)return null;
            var access=MethodHandles.publicLookup();
            var format=Class.forName(API+"format.VertexFormatDescription");
            var formats=Class.forName(API+"format.VertexFormatRegistry");
            var model=Class.forName(API+"format.common.ModelVertex").getField("FORMAT").get(null);
            var extended=formats.getMethod("get",VertexFormat.class).invoke(formats.getMethod("instance").invoke(null),iris);
            if(!Integer.valueOf(STRIDE).equals(format.getMethod("stride").invoke(extended)))return null;
            var current=access.findVirtual(BufferBuilder.class,"sodium$getFormatDescription",MethodType.methodType(format));
            var registry=Class.forName(API+"serializer.VertexSerializerRegistry");
            var serializer=registry.getMethod("get",format,format).invoke(registry.getMethod("instance").invoke(null),model,extended);
            if(serializer==null||!SERIALIZER.equals(serializer.getClass().getName()))return null;
            var reference=access.findVirtual(serializer.getClass(),"serialize",
                    MethodType.methodType(void.class,long.class,long.class,int.class)).bindTo(serializer);
            var writer=Class.forName(API+"buffer.VertexBufferWriter");
            var push=access.findVirtual(writer,"push",MethodType.methodType(void.class,MemoryStack.class,long.class,int.class,format));
            var state=Class.forName(IRIS+"uniforms.CapturedRenderingState").getField("INSTANCE").get(null);
            var sink=new ShaderEntitySink(extended,current,push,state);
            if(!sink.verify(reference))return null;
            com.mojang.logging.LogUtils.getLogger().debug("Verified extended shader entity vertices ({} bytes)",STRIDE);
            return sink;
        }catch(Throwable unavailable){
            if(unavailable instanceof Error error&&!(error instanceof LinkageError))throw error;
            com.mojang.logging.LogUtils.getLogger().debug("Using default model vertex serializer",unavailable);
            return null;
        }
    }

    private void encode(int[] vertices,int count) throws Throwable {
        encode(vertices,count,null);
    }

    private void encode(int[] vertices,int count,QuadUv[] uvData) throws Throwable {
        // IDs can change even when all geometry is identical, including between
        // a shadow pass, the main view, a disguise and an item drawn in the hand.
        int entityBlock=((int)entity.invokeExact()&65535)|((int)block.invokeExact()<<16);
        ShaderVertexPage.encode(vertices,count,output,STRIDE,entityBlock,(int)item.invokeExact(),uvData);
    }

    /** Ordinary, mirrored, skewed and collapsed samples. Ignore trailing alignment padding. */
    private boolean verify(MethodHandle reference) throws Throwable {
        int count=16;
        int[] vertices=new int[count*9];
        for(int i=0;i<count;i++){
            int at=i*9;
            float x=(i&3)==1||(i&3)==2?1f:0f;
            float y=(i&2)==0?0f:1f;
            vertices[at]=Float.floatToRawIntBits(x*2-.5f);
            vertices[at+1]=Float.floatToRawIntBits(y-.25f);
            vertices[at+2]=Float.floatToRawIntBits(x*.375f);
            vertices[at+3]=0xEA028AFF+i;
            vertices[at+4]=Float.floatToRawIntBits(i<4?x:i<8?1-x:i<12?x-y*.25f:.5f);
            vertices[at+5]=Float.floatToRawIntBits(i<8?y:i<12?y+x*.625f:.5f);
            vertices[at+6]=0x10009;
            vertices[at+7]=0xA00090;
            vertices[at+8]=0x007600D4+i;
        }
        try(var stack=MemoryStack.stackPush()){
            var source=stack.malloc(count*36);
            source.asIntBuffer().put(vertices);
            var expected=stack.malloc(count*STRIDE);
            reference.invokeExact(MemoryUtil.memAddress(source),MemoryUtil.memAddress(expected),count);
            encode(vertices,count);
            for(int i=0;i<count;i++)for(int j=0;j<54;j++){
                int at=i*STRIDE+j;
                if(output.get(at)!=expected.get(at))return false;
            }
        }
        return true;
    }

    static boolean submit(Object writer,int[] vertices,int count){
        return submit(writer,vertices,count,null);
    }
    static boolean submit(Object writer,int[] vertices,int count,QuadUv[] uvData){
        var sink=INSTANCE;
        if(sink==null||sink.failed)return false;
        try{
            if((Object)sink.currentFormat.invokeExact(writer)!=sink.descriptor)return false;
            sink.encode(vertices,count,uvData);
        }catch(Throwable failure){
            if(failure instanceof Error error&&!(error instanceof LinkageError))throw error;
            sink.failed=true;
            return false;
        }
        // Once a push has begun, never fall back and append the same geometry twice.
        try(var stack=MemoryStack.stackPush()){
            sink.push.invokeExact(writer,stack,MemoryUtil.memAddress(sink.output),count);
            return true;
        }catch(RuntimeException|Error error){throw error;}
        catch(Throwable error){throw new IllegalStateException("Could not submit extended entity vertices",error);}
    }
}
