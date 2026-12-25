package com.codex.blacklight.client.renderer;

import static java.lang.Float.floatToRawIntBits;
import static java.lang.Float.intBitsToFloat;

/** Immutable authored UVs. Neither entity IDs nor normals, angles or deformed positions belong here. */
public final class QuadUv {
    final float du,dv,eu,ev,scale;
    final long midpoint;

    QuadUv(float u0,float v0,float u1,float v1,float u2,float v2,float u3,float v3) {
        du=u1-u0;
        dv=v1-v0;
        eu=u2-u0;
        ev=v2-v0;
        float area=du*ev-eu*dv;
        scale=area==0?1f:1f/area;
        int u=floatToRawIntBits((0f+u0+u1+u2+u3)*.25f);
        int v=floatToRawIntBits((0f+v0+v1+v2+v3)*.25f);
        midpoint=(u&0xffffffffL)|((long)v<<32);
    }

    static QuadUv face(float[] u,float[] v) {
        return new QuadUv(u[0],v[0],u[1],v[1],u[2],v[2],u[3],v[3]);
    }

    /** A four-word skin corner carries raw UV bits at offsets 2 and 3. */
    public static QuadUv[] skin(int[] corners) {
        if ((corners.length & 15)!=0) return null;
        var result=new QuadUv[corners.length/16];
        for(int i=0;i<result.length;i++){
            int a=i*16+2;
            result[i]=new QuadUv(intBitsToFloat(corners[a]),intBitsToFloat(corners[a+1]),
                    intBitsToFloat(corners[a+4]),intBitsToFloat(corners[a+5]),
                    intBitsToFloat(corners[a+8]),intBitsToFloat(corners[a+9]),
                    intBitsToFloat(corners[a+12]),intBitsToFloat(corners[a+13]));
        }
        return result;
    }
}
