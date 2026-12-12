package com.codex.blacklight.infection;

/** Bone proportions in the original host's local space. Changes are continuous
 * at both moults. No extra life stages are awarded for a renderer tick. */
public record TissueForm(float early,float late,float hunt,float armor,float colony,float water,float gut,
                         float width,float height,float length,float pitch,float lift,float headDrop,
                         float headReach,float foreLength,float hindLength) {
    public static TissueForm of(long age,float chase,float plate,float root,float fin,float stomach){
        age=Math.max(0L,age);
        float a=TissueAnatomy.smooth((age-12000)/12000F);
        float b=TissueAnatomy.smooth((age-24000)/12000F);
        float gain=a*.66F+b*.34F;
        float sum=limit(chase)+limit(plate)+limit(root)+limit(fin)+limit(stomach);
        float share=gain/Math.max(1,sum);
        float h=share*limit(chase),p=share*limit(plate),r=share*limit(root);
        float w=share*limit(fin),g=share*limit(stomach);
        return new TissueForm(a,b,h,p,r,w,g,
                1+.055F*a+.19F*p+.08F*g-.16F*h-.085F*w,
                1+.07F*a+.16F*p+.075F*r-.21F*h-.18F*w+.14F*g,
                1+.055F*a+.23F*h+.22F*w-.07F*p-.045F*g,
                .045F*a+.21F*h+.085F*w-.19F*p-.135F*r+.04F*g,
                -.028F*a+.092F*h-.16F*p-.13F*r+.11F*w+.048F*g,
                .075F*a+.34F*h-.10F*p+.17F*r+.115F*w+.20F*g,
                .025F*a+.147F*h+.08F*w+.03F*r+.03F*p,
                1+.075F*a+.10F*b+.16F*r+.145F*p-.15F*w-.05F*g,
                1+.035F*a+.22F*h-.11F*w-.08F*g);
    }
    private static float limit(float x){return Float.isFinite(x)?Math.min(1,Math.max(0,x)):0;}
}
