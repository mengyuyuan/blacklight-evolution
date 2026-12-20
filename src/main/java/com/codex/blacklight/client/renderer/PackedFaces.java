package com.codex.blacklight.client.renderer;

import org.joml.Vector3f;

/** A NEW_ENTITY vertex in the native little-endian model layout. */
interface PackedFaces {
    void packed(float x,float y,float z,int tint,float u,float v,int overlay,int light,int normal);
    default void quad(Vector3f a,Vector3f b,Vector3f c,Vector3f d,int color,int overlay,int light,int normal,
                      float u0,float v0,float u1,float v1,float u2,float v2,float u3,float v3) {
        packed(a.x,a.y,a.z,color,u0,v0,overlay,light,normal);
        packed(b.x,b.y,b.z,color,u1,v1,overlay,light,normal);
        packed(c.x,c.y,c.z,color,u2,v2,overlay,light,normal);
        packed(d.x,d.y,d.z,color,u3,v3,overlay,light,normal);
    }
}
