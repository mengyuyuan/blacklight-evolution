package com.codex.blacklight.client.renderer;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import static java.lang.Float.intBitsToFloat;

/** Converts complete NEW_ENTITY quads to the extended entity layout in one pass.
 * Only used after checking the actual shader serializer, stride and destination.
 * The output lives in a bounded little-endian buffer, including the unaligned UV. */
final class ShaderVertexPage {
    private ShaderVertexPage() {}

    static void encode(int[] vertices,int count,ByteBuffer destination,int stride,int entityBlock,int item){
        encode(vertices,count,destination,stride,entityBlock,item,null);
    }

    static void encode(int[] vertices,int count,ByteBuffer destination,int stride,int entityBlock,int item,QuadUv[] uvData){
        if(!destination.isDirect()||destination.isReadOnly()||stride!=54&&stride!=56||count<0||(count&3)!=0
                ||uvData!=null&&count/4>uvData.length||count>vertices.length/9||count>destination.capacity()/stride)throw new IllegalArgumentException("Invalid vertex page");
        long base=MemoryUtil.memAddress0(destination);
        long ids=(long)entityBlock<<32;
        for(int i=0,end=count*9,out=0;i<end;i+=36,out+=stride*4){
            var basis=uvData==null?null:uvData[i/36];
            int tangent=basis==null?tangent(vertices,i,stride==54)
                    :tangent(vertices,i,stride==54,basis.du,basis.dv,basis.eu,basis.ev,basis.scale);
            long uv=basis==null?(midpoint(vertices,i+4)&0xffffffffL | (long)midpoint(vertices,i+5)<<32):basis.midpoint;
            long d=base+out;
            emit(d,vertices,i,ids,item,uv,tangent);
            emit(d+stride,vertices,i+9,ids,item,uv,tangent);
            emit(d+2L*stride,vertices,i+18,ids,item,uv,tangent);
            emit(d+3L*stride,vertices,i+27,ids,item,uv,tangent);
        }
        java.lang.ref.Reference.reachabilityFence(destination);
    }

    private static void emit(long d,int[] vertices,int p,long ids,int item,long uv,int tangent){
        MemoryUtil.memPutLong(d,pair(vertices,p));
        MemoryUtil.memPutLong(d+8,pair(vertices,p+2));
        MemoryUtil.memPutLong(d+16,pair(vertices,p+4));
        MemoryUtil.memPutLong(d+24,pair(vertices,p+6));
        MemoryUtil.memPutLong(d+32,ids|(vertices[p+8]&0xffffffffL));
        MemoryUtil.memPutShort(d+40,(short)item);
        MemoryUtil.memPutLong(d+42,uv);
        MemoryUtil.memPutInt(d+50,tangent);
    }

    private static long pair(int[] data,int offset){
        return (data[offset]&0xffffffffL)|(long)data[offset+1]<<32;
    }

    private static int midpoint(int[] data,int i){
        float sum=0f+intBitsToFloat(data[i])+intBitsToFloat(data[i+9])+intBitsToFloat(data[i+18])+intBitsToFloat(data[i+27]);
        return Float.floatToRawIntBits(sum*.25f);
    }

    private static float inverseLength(float x,float y,float z){
        float squared=x*x+y*y+z*z;
        return squared==0?1f:(float)(1.0/Math.sqrt(squared));
    }

    /** Solve the texture basis on the first triangle. Vertex normals are retained
     * per corner. The sign uses the tangent cross normal convention of the writer. */
    static int tangent(int[] v,int i,boolean zeroSentinel){
        float u=intBitsToFloat(v[i+4]),w=intBitsToFloat(v[i+5]);
        float du=intBitsToFloat(v[i+13])-u,dv=intBitsToFloat(v[i+14])-w;
        float eu=intBitsToFloat(v[i+22])-u,ev=intBitsToFloat(v[i+23])-w;
        float area=du*ev-eu*dv;
        float scale=area==0?1f:1f/area;
        return tangent(v,i,zeroSentinel,du,dv,eu,ev,scale);
    }

    private static int tangent(int[] v,int i,boolean zeroSentinel,float du,float dv,float eu,float ev,float scale){
        float x=intBitsToFloat(v[i]),y=intBitsToFloat(v[i+1]),z=intBitsToFloat(v[i+2]);
        float ax=intBitsToFloat(v[i+9])-x,ay=intBitsToFloat(v[i+10])-y,az=intBitsToFloat(v[i+11])-z;
        float bx=intBitsToFloat(v[i+18])-x,by=intBitsToFloat(v[i+19])-y,bz=intBitsToFloat(v[i+20])-z;
        float tx=(ev*ax-dv*bx)*scale,ty=(ev*ay-dv*by)*scale,tz=(ev*az-dv*bz)*scale;
        float inv=inverseLength(tx,ty,tz);
        tx*=inv;ty*=inv;tz*=inv;
        if(zeroSentinel&&tx==0&&ty==0&&tz==0)return -1;
        float sx=(du*bx-eu*ax)*scale,sy=(du*by-eu*ay)*scale,sz=(du*bz-eu*az)*scale;
        float second=inverseLength(sx,sy,sz);
        int normal=v[i+8];
        float nx=(byte)normal*(1f/127),ny=(byte)(normal>>8)*(1f/127),nz=(byte)(normal>>16)*(1f/127);
        float orientation=sx*second*(ty*nz-tz*ny)+sy*second*(tz*nx-tx*nz)+sz*second*(tx*ny-ty*nx);
        return ((int)(tx*127)&255)|(((int)(ty*127)&255)<<8)|(((int)(tz*127)&255)<<16)
                |((orientation<0?-127:127)<<24);
    }
}
