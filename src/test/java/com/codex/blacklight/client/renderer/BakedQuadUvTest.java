package com.codex.blacklight.client.renderer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BakedQuadUvTest {
    @Test void dynamicAndBakedFacesInterleaveInBothEntityFormats() {
        var rng=new Random(1601);
        int n=1024;
        int[] data=new int[n*9], corners=new int[n*4];
        for(int i=0;i<n;i++){
            int at=i*9;
            for(int j=0;j<3;j++) data[at+j]=Float.floatToRawIntBits(rng.nextFloat()*30-15);
            data[at+3]=rng.nextInt();
            for(int j=0;j<2;j++){
                float f=(i/4)%7==0?.25f:rng.nextFloat()*2-1;
                corners[i*4+2+j]=data[at+4+j]=Float.floatToRawIntBits(f);
            }
            for(int j=6;j<9;j++)data[at+j]=rng.nextInt();
        }
        var uv=QuadUv.skin(corners);
        assertNotNull(uv);
        for(int i=1;i<uv.length;i+=3)uv[i]=null;
        for(int stride:new int[]{54,56}) {
            var a=ByteBuffer.allocateDirect(n*stride).order(ByteOrder.nativeOrder());
            var b=ByteBuffer.allocateDirect(n*stride).order(ByteOrder.nativeOrder());
            ShaderVertexPage.encode(data,n,a,stride,678,54);
            ShaderVertexPage.encode(data,n,b,stride,678,54,uv);
            assertEquals(-1,a.mismatch(b));
            // Simulate new pose, handedness and item IDs on a following draw.
            for(int i=0;i<data.length;i+=9){ data[i]^=0x80000000; data[i+8]=rng.nextInt(); }
            ShaderVertexPage.encode(data,n,a,stride,4267,113);
            ShaderVertexPage.encode(data,n,b,stride,4267,113,uv);
            assertEquals(-1,a.mismatch(b));
        }
        assertNull(QuadUv.skin(new int[12]));
    }
}
