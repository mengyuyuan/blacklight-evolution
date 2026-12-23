package com.codex.blacklight.client.renderer;

import java.util.ArrayList;
import java.util.List;

public final class TestShaderPages {
    public final List<int[]> received=new ArrayList<>();
    void accept(Object writer,org.lwjgl.system.MemoryStack stack,long address,int count){
        int[] words=new int[count*9];
        org.lwjgl.system.MemoryUtil.memIntBuffer(address,words.length).get(words);
        received.add(words);
    }
    public ShaderQuads batch() throws ReflectiveOperationException {
        var type=java.lang.invoke.MethodType.methodType(void.class,Object.class,org.lwjgl.system.MemoryStack.class,long.class,int.class);
        var sink=java.lang.invoke.MethodHandles.lookup().findVirtual(TestShaderPages.class,"accept",type).bindTo(this);
        var ctor=ShaderQuads.class.getDeclaredConstructor(java.lang.invoke.MethodHandle.class,java.lang.invoke.MethodHandle.class);
        ctor.setAccessible(true);
        return ctor.newInstance(null,sink);
    }
}
