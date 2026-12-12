package com.codex.blacklight.infection;

/** Single weight-bearing chicken leg. All coordinates are normalized against
 * the actual leg cube's half extents. The original ankle is at the rear of
 * the cutout, the sole at -1 and the native hip pivot at +1. */
public final class TissueAvianFoot {
    private TissueAvianFoot(){}
    @FunctionalInterface public interface Cell {
        void emit(float x,float y,float z,float dx,float dy,float dz,int tint);
    }
    public static void emit(float growth,float late,Cell cell){
        float a=TissueAnatomy.smooth(growth);
        float b=TissueAnatomy.smooth(late);
        int skin=mix(0xba813f,0x49313d,a);
        int scale=mix(0xd59a48,0x302634,a);
        int joint=mix(0x9c6434,0x251f2c,a);
        int tip=mix(0xe2b772,0xd1af86,a);
        float r=.55F+.15F*a+.085F*b;
        // Broad thigh, rearward hock, tapered shank. Overlap at every bend.
        cell.emit(0,.79F,-.29F,.94F+.19F*b,.92F,.95F+.16F*b,joint);
        cell.emit(0,.37F,-.60F,r+.13F,.56F,r+.12F,skin);
        cell.emit(0,.11F,-.84F,r+.09F,.32F,r+.19F,joint);
        cell.emit(0,-.25F,-.63F,r*.85F,.67F,r*.85F,skin);
        cell.emit(0,-.50F,-.40F,r*.92F,.40F,r*.94F,scale);
        cell.emit(.34F*r,-.19F,-.45F,.16F*r,.43F,.21F,mix(0x936339,0x882436,a));
        cell.emit(0,-.71F,-.34F,r+.12F,.32F,r+.18F,joint);
        cell.emit(0,-.845F,-.21F,1.18F+.10F*b,.31F,.91F,scale);
        // A single backward spur and three narrow, staggered toes. There
        // is air between the toe tips and no rectangular sheet under them.
        cell.emit(0,-.82F,-.89F,.31F,.19F,.69F,joint);
        for(int digit=-1;digit<=1;digit++){
            float x=.52F*digit;
            float reach=(digit==0?1.09F:.75F)+.16F*b;
            float width=digit==0?.39F:.32F;
            cell.emit(x*.86F,-.83F,.16F,width+.04F,.34F,.57F,joint);
            cell.emit(x,-.87F,(.31F+reach)*.5F,width,.26F,reach-.24F,skin);
            cell.emit(x,-.915F,reach+.08F,width*.74F,.17F,.29F,tip);
        }
    }
    private static int mix(int c,int d,float amount){
        int v=0;
        for(int shift=0;shift<24;shift+=8){
            int start=(c>>>shift)&255;
            v|=Math.round(start+(((d>>>shift)&255)-start)*amount)<<shift;
        }
        return v;
    }
}
