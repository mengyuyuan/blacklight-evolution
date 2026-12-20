package com.codex.blacklight.client.renderer;

/** NEW_ENTITY colours use ARGB at the 1.21 native bulk vertex API and ABGR
 * in the little-endian shader writer. Keep conversions out of the per-corner loop. */
final class CrowdStream {
    private CrowdStream(){}
    static int argb(float r,float g,float b,float a){
        return ((int)(a*255)<<24)|(((int)(r*255)&255)<<16)|(((int)(g*255)&255)<<8)|((int)(b*255)&255);
    }
    static int abgr(int argb){
        return (argb & 0xff00ff00) | ((argb & 255)<<16) | ((argb>>>16)&255);
    }
    static int rgba(float r,float g,float b,float a){
        return ((int)(r*255)&255)|(((int)(g*255)&255)<<8)|(((int)(b*255)&255)<<16)|((int)(a*255)<<24);
    }
    static int packNormal(float nx,float ny,float nz){
        return normal(nx)|(normal(ny)<<8)|(normal(nz)<<16);
    }
    private static int normal(float v){return (int)(Math.clamp(v,-1F,1F)*127F)&255;}
}
