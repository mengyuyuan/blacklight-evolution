package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferVertexConsumer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** Private NEW_ENTITY quad stream. One bounds check per complete vertex and one
 * Forge bulk upload per page. Partial vertices fall through to the standard builder. */
final class CrowdStream extends BufferBuilder implements PackedFaces {
    private static final int WORDS=9;
    private final int[] page=new int[2048*WORDS];
    private final ByteBuffer bytes=ByteBuffer.allocate(page.length*4).order(ByteOrder.LITTLE_ENDIAN);
    private final IntBuffer words=bytes.asIntBuffer();
    private int cursor;
    CrowdStream(){super(65536);}

    @Override public void vertex(float x,float y,float z,float r,float g,float b,float a,float u,float v,
                                 int overlay,int light,float nx,float ny,float nz){
        packed(x,y,z,rgba(r,g,b,a),u,v,overlay,light,packNormal(nx,ny,nz));
    }
    static int abgr(int argb){
        return (argb & 0xff00ff00) | ((argb & 255)<<16) | ((argb>>>16)&255);
    }
    static int rgba(float r,float g,float b,float a){
        return ((int)(r*255)&255)|(((int)(g*255)&255)<<8)|(((int)(b*255)&255)<<16)|((int)(a*255)<<24);
    }
    static int packNormal(float nx,float ny,float nz){
        return (BufferVertexConsumer.normalIntValue(nx)&255)
                |((BufferVertexConsumer.normalIntValue(ny)&255)<<8)
                |((BufferVertexConsumer.normalIntValue(nz)&255)<<16);
    }
    // A rigid face has one normal and one tint shared by all four vertices.
    @Override public void packed(float x,float y,float z,int tint,float u,float v,int overlay,int light,int normal){
        if(cursor==page.length)submit();
        int i=cursor;
        page[i]=Float.floatToRawIntBits(x);
        page[i+1]=Float.floatToRawIntBits(y);
        page[i+2]=Float.floatToRawIntBits(z);
        page[i+3]=tint;
        page[i+4]=Float.floatToRawIntBits(u);
        page[i+5]=Float.floatToRawIntBits(v);
        page[i+6]=overlay;
        page[i+7]=light;
        page[i+8]=normal;
        cursor=i+WORDS;
    }
    @Override public void putFloat(int offset,float value){
        if(cursor!=0)submit();
        super.putFloat(offset,value);
    }
    void submit(){
        if(cursor==0)return;
        words.clear().put(page,0,cursor);
        bytes.clear().limit(cursor*4);
        super.putBulkData(bytes);
        cursor=0;
    }
    void abandon(){cursor=0;}
}
