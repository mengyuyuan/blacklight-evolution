package com.codex.blacklight.client.renderer;

/** A NEW_ENTITY vertex in the native little-endian model layout. */
interface PackedFaces {
    void packed(float x,float y,float z,int tint,float u,float v,int overlay,int light,int normal);
}
