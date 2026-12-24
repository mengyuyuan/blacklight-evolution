package com.codex.blacklight.client.model;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.server.packs.resources.ResourceManager;
import java.io.IOException;
import java.util.Arrays;
import java.util.function.IntBinaryOperator;

/** An eyes pass uses additive RGB. Only discard faces that sample all-black texels.
 * Rebuild once per resource reload; use the full pass for unknown or animated packs. */
final class WingGlow {
    static final WingGlow FULL = new WingGlow();
    static volatile WingGlow active = FULL;
    private final int side;
    private final int[] sum;

    private WingGlow(){side=0;sum=null;}

    WingGlow(int side, IntBinaryOperator rgb) {
        this.side=side;
        int stride=side+1;
        sum=new int[stride*stride];
        for(int y=0;y<side;y++) {
            int lit=0;
            for(int x=0;x<side;x++) {
                if((rgb.applyAsInt(x,y)&0xFFFFFF)!=0)lit++;
                sum[(y+1)*stride+x+1]=sum[y*stride+x+1]+lit;
            }
        }
    }

    static void reload(ResourceManager manager) {
        active=FULL;
        var name=SovereignWingModel.GLOW_TEX;
        if(manager.getResource(name.withSuffix(".mcmeta")).isPresent())return;
        try(var in=manager.open(name);var image=NativeImage.read(in)){
            int size=image.getWidth();
            if(size==image.getHeight()&&size>=16&&size<=1024)
                active=new WingGlow(size,image::getPixelRGBA);
        } catch(IOException|RuntimeException unavailable) {
            active=FULL;
        }
    }

    private boolean visible(int[] corners,int at) {
        float x0=1,y0=1,x1=0,y1=0;
        for(int v=at;v<at+16;v+=4){
            float u=Float.intBitsToFloat(corners[v+2]),w=Float.intBitsToFloat(corners[v+3]);
            x0=Math.min(x0,u);x1=Math.max(x1,u);
            y0=Math.min(y0,w);y1=Math.max(y1,w);
        }
        // Include bilinear neighbours. Keep anything that might wrap around an atlas edge.
        if(!(x0*side>=1&&y0*side>=1&&x1*side<=side-1&&y1*side<=side-1))return true;
        int l=(int)(x0*side)-1,r=(int)Math.ceil(x1*side)+1;
        int t=(int)(y0*side)-1,b=(int)Math.ceil(y1*side)+1;
        int stride=side+1;
        return sum[b*stride+r]-sum[b*stride+l]-sum[t*stride+r]+sum[t*stride+l]!=0;
    }

    int[] select(int[] corners) {
        if(sum==null)return corners;
        int[] keep=new int[corners.length];
        int copied=0;
        for(int at=0;at<corners.length;at+=16)if(visible(corners,at)){
            System.arraycopy(corners,at,keep,copied,16);
            copied+=16;
        }
        return copied==corners.length?corners:Arrays.copyOf(keep,copied);
    }
}
