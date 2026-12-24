package com.codex.blacklight.client.renderer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShaderVertexPageTest {
    private static int[] quad(boolean mirror){
        int[] page=new int[36];
        for(int i=0;i<4;i++){
            float x=i==1||i==2?1:0,y=(i&2)==0?0:1;
            int at=i*9;
            page[at]=Float.floatToRawIntBits(x);
            page[at+1]=Float.floatToRawIntBits(y);
            page[at+2]=Float.floatToRawIntBits(-14);
            page[at+3]=0x8f32b401+i;
            page[at+4]=Float.floatToRawIntBits(mirror?1-x:x);
            page[at+5]=Float.floatToRawIntBits(y*.75f);
            page[at+6]=0x000a0001+i;
            page[at+7]=0x00e000b0+i;
            page[at+8]=0x007f0000+i;
        }
        return page;
    }

    @Test void standardAndMirroredUvsKeepHandednessAndDegenerateTangentConvention(){
        assertEquals(0x8100007f,ShaderVertexPage.tangent(quad(false),0,true));
        assertEquals(0x7f000081,ShaderVertexPage.tangent(quad(true),0,true));
        assertEquals(-1,ShaderVertexPage.tangent(new int[36],0,true));
        assertEquals(0x7f000000,ShaderVertexPage.tangent(new int[36],0,false));
    }

    @Test void retainEveryVertexAndRefreshIdsWithoutWritingPastThePage(){
        if(ByteOrder.nativeOrder()!=ByteOrder.LITTLE_ENDIAN)return;
        var page=quad(false);
        for(int stride:new int[]{54,56}){
            var buffer=ByteBuffer.allocateDirect(4*stride+8).order(ByteOrder.LITTLE_ENDIAN);
            buffer.putLong(4*stride,0x1234567812345678L);
            for(int id:new int[]{0,0xb12df836,0x4d32ffff}){
                ShaderVertexPage.encode(page,4,buffer,stride,id,0xe384);
                for(int i=0;i<4;i++){
                    int at=i*stride;
                    for(int j=0;j<9;j++)assertEquals(page[i*9+j],buffer.getInt(at+j*4));
                    assertEquals(id,buffer.getInt(at+36));
                    assertEquals((short)0xe384,buffer.getShort(at+40));
                    assertEquals(.5f,buffer.getFloat(at+42));
                    assertEquals(.375f,buffer.getFloat(at+46));
                    assertEquals(0x8100007f,buffer.getInt(at+50));
                }
                assertEquals(0x1234567812345678L,buffer.getLong(4*stride));
            }
        }
    }

    @Test void rejectPartialTooSmallOrReadOnlyDestinationsBeforeNativeWrites(){
        var direct=ByteBuffer.allocateDirect(4*56);
        var p=quad(false);
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,3,direct,54,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,-4,direct,54,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,4,direct,52,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,4,ByteBuffer.allocate(300),54,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,4,direct.asReadOnlyBuffer(),54,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(p,4,ByteBuffer.allocateDirect(215),54,0,0));
        assertThrows(IllegalArgumentException.class,()->ShaderVertexPage.encode(new int[35],4,direct,56,0,0));
    }
}
