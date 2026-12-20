package com.codex.blacklight.client.renderer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.renderer.MultiBufferSource;

/** Identity check only. Never redirect drawing into the buffer under an Iris wrapper. */
final class IrisSceneBuffer {
    private static final String WRAPPER="net.irisshaders.iris.layer.BufferSourceWrapper";
    private static final MethodHandle ORIGINAL=resolve();

    private IrisSceneBuffer(){}

    private static MethodHandle resolve(){
        try{
            Class<?> type=Class.forName(WRAPPER,false,IrisSceneBuffer.class.getClassLoader());
            return MethodHandles.publicLookup()
                    .findVirtual(type,"getOriginal",MethodType.methodType(MultiBufferSource.class))
                    .asType(MethodType.methodType(MultiBufferSource.class,MultiBufferSource.class));
        }catch(ReflectiveOperationException|LinkageError|SecurityException absent){
            return null;
        }
    }

    static boolean wraps(MultiBufferSource source,MultiBufferSource scene){
        if(ORIGINAL==null||scene==null)return false;
        try{
            for(int depth=0;depth<4&&source!=null;depth++){
                if(!WRAPPER.equals(source.getClass().getName()))return false;
                source=(MultiBufferSource)ORIGINAL.invokeExact(source);
                if(source==scene)return true;
            }
        }catch(LinkageError unavailable){
            return false;
        }catch(Throwable failure){
            if(failure instanceof Error error)throw error;
            // An unsupported wrapper must retain the original high-detail rendering.
        }
        return false;
    }
}
