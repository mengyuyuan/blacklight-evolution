package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.infection.TissueGrowth;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Bounded fixed-slot dynamic texture pool (prevents RenderType memoization growth and mid-frame GL deletion). */
public final class InfectedWoundTextures {
    public static final int LEVELS=8;
    private static final int POOL_SIZE=256;
    private static final int[][] CHITIN={{24,18,30},{44,34,54},{84,68,98}};
    private static final int[][] FLESH_WET={{50,20,28},{74,28,36},{98,40,46}};
    private static final int[][] FLESH_DRY={{92,14,24},{128,22,32},{170,38,44}};
    public record Skin(ResourceLocation texture,ResourceLocation glow){}
    private record Key(ResourceLocation texture,String species,List<AuthoredInfectionParts.Wound> wounds,int level,int variant) {}
    private static final class Slot {
        final int index;
        final ResourceLocation baseId,glowId;
        DynamicTexture baseTex,glowTex;
        boolean hasGlow;
        long lastUsedFrame;
        Slot(int index){
            this.index=index;
            this.baseId=ResourceLocation.fromNamespaceAndPath("blacklight","dynamic/infected_wound_"+index);
            this.glowId=ResourceLocation.fromNamespaceAndPath("blacklight","dynamic/infected_glow_"+index);
        }
        Skin skin(){return new Skin(baseId,hasGlow?glowId:null);}
    }
    private static final Map<Key,Slot> CACHE=new LinkedHashMap<>(POOL_SIZE,.75F,true);
    private static final Deque<Slot> FREE=new ArrayDeque<>(POOL_SIZE);
    private static long frameSeq=1;
    static{for(int i=0;i<POOL_SIZE;i++)FREE.addLast(new Slot(i));}
    private InfectedWoundTextures(){}
    public static void beginFrame(){frameSeq++;}
    public static ResourceLocation get(ResourceLocation source,String species,List<AuthoredInfectionParts.Wound> wounds){
        return blight(source,species,wounds,0,0).texture();
    }
    public static int level(long age){
        float coverage=.45F*TissueGrowth.progress(age)+.55F*TissueGrowth.overgrowth(age)*.5F;
        return Math.max(0,Math.min(LEVELS,Math.round(coverage*LEVELS)));
    }
    public static Skin blight(ResourceLocation source,String species,List<AuthoredInfectionParts.Wound> wounds,int level,int variant){
        level=Math.max(0,Math.min(LEVELS+3,level));variant&=3;
        if(wounds.isEmpty()&&level==0)return new Skin(source,null);
        Key key=new Key(source,species,List.copyOf(wounds),level,variant);
        Slot existing=CACHE.get(key);
        if(existing!=null){existing.lastUsedFrame=frameSeq;return existing.skin();}
        var mc=Minecraft.getInstance();var resource=mc.getResourceManager().getResource(source);
        if(resource.isEmpty())return new Skin(source,null);
        try(var stream=resource.get().open();var original=NativeImage.read(stream)){
            int width=original.getWidth(),height=original.getHeight();
            NativeImage image=new NativeImage(width,height,false);
            NativeImage glow=new NativeImage(width,height,true);
            boolean ownsImage=true,ownsGlow=true;
            try{
                image.copyFrom(original);
                boolean glowing=paint(original,image,glow,species,wounds,level,variant);
                Slot slot=null;
                if(!FREE.isEmpty()){
                    slot=FREE.removeFirst();
                }else{
                    var it=CACHE.entrySet().iterator();
                    while(it.hasNext()){
                        var candidate=it.next();
                        if(candidate.getValue().lastUsedFrame!=frameSeq){
                            slot=candidate.getValue();
                            it.remove();
                            break;
                        }
                    }
                    if(slot==null)return new Skin(source,null);
                }
                try{
                    var tm=mc.getTextureManager();
                    if(slot.baseTex!=null&&slot.baseTex.getPixels()!=null
                            &&slot.baseTex.getPixels().getWidth()==width&&slot.baseTex.getPixels().getHeight()==height){
                        slot.baseTex.getPixels().copyFrom(image);
                        slot.baseTex.upload();
                    }else{
                        slot.baseTex=new DynamicTexture(image);
                        ownsImage=false;
                        tm.register(slot.baseId,slot.baseTex);
                    }
                    slot.hasGlow=glowing;
                    if(glowing){
                        if(slot.glowTex!=null&&slot.glowTex.getPixels()!=null
                                &&slot.glowTex.getPixels().getWidth()==width&&slot.glowTex.getPixels().getHeight()==height){
                            slot.glowTex.getPixels().copyFrom(glow);
                            slot.glowTex.upload();
                        }else{
                            slot.glowTex=new DynamicTexture(glow);
                            ownsGlow=false;
                            tm.register(slot.glowId,slot.glowTex);
                        }
                    }
                    slot.lastUsedFrame=frameSeq;
                    CACHE.put(key,slot);
                    return slot.skin();
                }catch(Throwable t){
                    releaseSlot(slot);
                    FREE.addLast(slot);
                    throw t;
                }
            }finally{
                if(ownsGlow)glow.close();
                if(ownsImage)image.close();
            }
        }catch(Exception e){BlacklightNeoMod.LOGGER.warn("Cannot prepare native wound texture {} for {}",source,species,e);return new Skin(source,null);}
    }
    private static void releaseSlot(Slot slot){
        var tm=Minecraft.getInstance().getTextureManager();
        if(slot.baseTex!=null){tm.release(slot.baseId);slot.baseTex=null;}
        if(slot.glowTex!=null){tm.release(slot.glowId);slot.glowTex=null;}
        slot.hasGlow=false;
    }
    public static void reload(){
        var slots=new java.util.ArrayList<>(CACHE.values());
        CACHE.clear();
        for(var slot:slots){try{releaseSlot(slot);}finally{FREE.addLast(slot);}}
    }

    static boolean paint(NativeImage original,NativeImage image,NativeImage glow,String species,
            List<AuthoredInfectionParts.Wound> wounds,int level,int variant){
        int width=original.getWidth(),height=original.getHeight();
        int cell=Math.max(1,width/64),gw=(width+cell-1)/cell,gh=(height+cell-1)/cell;
        int seed=species.hashCode()*31+variant*0x2f1b;
        int[] distance=woundDistance(wounds,gw,gh);
        float coverage=level/(float)LEVELS*.62F;
        boolean wet=species.endsWith(":drowned")||species.contains("fish")||species.contains("squid");
        double lumSum=0;int lumCount=0;
        for(int y=0;y<height;y+=cell)for(int x=0;x<width;x+=cell){int p=original.getPixelRGBA(x,y);if(p>>>24!=0){lumSum+=lum(p);lumCount++;}}
        float mean=lumCount==0?.5F:(float)(lumSum/lumCount);
        boolean glowing=false;
        float[] plate=new float[3];
        int[][] flesh=wet?FLESH_WET:FLESH_DRY;
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            int rgba=original.getPixelRGBA(x,y),alpha=rgba>>>24;if(alpha==0)continue;
            int gx=x/cell,gy=y/cell,d=distance[gy*gw+gx];
            int r=rgba&255,g=rgba>>8&255,b=rgba>>16&255;
            if(d<=2&&!wounds.isEmpty()){
                int noise=Math.floorMod(gx*31+gy*17+species.hashCode(),7);float weight=d<=1?.72F:.35F;
                int br=wet?53+noise:74+noise*2,bg=wet?33+noise:17+noise,bb=wet?31+noise:20+noise;
                r=mix(r,br,weight);g=mix(g,bg,weight);b=mix(b,bb,weight);
            }
            if(level>0){
                float n=fbm(gx,gy,seed);
                float boost=d>=99?0:Math.max(0,1-d/(3+14*coverage))*.42F;
                float t=coverage+boost+(.5F-n)*.9F;
                float shade=clamp(1+(lum(rgba)-mean)*.8F,.72F,1.22F);
                int hash=hash(gx,gy,seed^0x51ed);
                if(t>.70F){
                    voronoi(gx,gy,seed,4.2F,plate);
                    if(plate[1]-plate[0]<.7F){
                        boolean hot=t>.88F&&coverage>.3F&&value(gx/3.5F,gy/3.5F,seed^0x1d2)>.62F;
                        r=hot?70:10;g=hot?8:7;b=hot?14:10;
                        if(hot){float k=clamp((t-.86F)*2.5F,.25F,.6F);glow.setPixelRGBA(x,y,255<<24|rgb(220*k,26*k,34*k));glowing=true;}
                    }else{
                        int tone=plate[0]<1.1F?2:plate[0]<2.3F?1:0;if((hash&7)==0)tone=Math.max(0,tone-1);
                        if(plate[2]<0&&plate[0]>.6F&&tone<2)tone++;
                        r=Math.round(CHITIN[tone][0]*shade);g=Math.round(CHITIN[tone][1]*shade);b=Math.round(CHITIN[tone][2]*shade);
                    }
                }else if(t>.50F){
                    float f=fbm(gx*2+17,gy*2+5,seed^0x3a7);
                    int tone=f<.36F?0:f<.62F?1:2;if((hash&3)==0)tone=(tone+1)%3;
                    r=Math.round(flesh[tone][0]*shade);g=Math.round(flesh[tone][1]*shade);b=Math.round(flesh[tone][2]*shade);
                    if(t>.66F&&coverage>.4F&&(hash&63)==0){glow.setPixelRGBA(x,y,255<<24|rgb(110,12,16));glowing=true;}
                }else if(t>.43F){
                    r=mix(r,72,.55F);g=mix(g,38,.55F);b=mix(b,50,.55F);
                }else{
                    float v=value(gx/3.0F,gy/3.0F,seed^0x77);float ridge=1-Math.abs(2*v-1);
                    if(ridge>.92F&&t>.20F){r=mix(r,62,.8F);g=mix(g,12,.8F);b=mix(b,20,.8F);}
                }
            }
            image.setPixelRGBA(x,y,alpha<<24|clampByte(b)<<16|clampByte(g)<<8|clampByte(r));
        }
        return glowing;
    }
    private static int[] woundDistance(List<AuthoredInfectionParts.Wound> wounds,int gw,int gh){
        int[] distances=new int[gw*gh];Arrays.fill(distances,99);
        if(wounds.isEmpty())return distances;
        for(var wound:wounds){
            int x0=clamp((int)Math.floor((wound.u()-wound.width()*.5)*gw),0,gw-1),x1=clamp((int)Math.ceil((wound.u()+wound.width()*.5)*gw),0,gw);
            int y0=clamp((int)Math.floor((wound.v()-wound.height()*.5)*gh),0,gh-1),y1=clamp((int)Math.ceil((wound.v()+wound.height()*.5)*gh),0,gh);
            for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)distances[y*gw+x]=0;
        }
        for(int y=0;y<gh;y++)for(int x=0;x<gw;x++){int at=y*gw+x;if(x>0)distances[at]=Math.min(distances[at],distances[at-1]+1);if(y>0)distances[at]=Math.min(distances[at],distances[at-gw]+1);}
        for(int y=gh-1;y>=0;y--)for(int x=gw-1;x>=0;x--){int at=y*gw+x;if(x+1<gw)distances[at]=Math.min(distances[at],distances[at+1]+1);if(y+1<gh)distances[at]=Math.min(distances[at],distances[at+gw]+1);}
        return distances;
    }
    private static void voronoi(int x,int y,int seed,float size,float[] out){
        float px=x/size,py=y/size;int cx=(int)Math.floor(px),cy=(int)Math.floor(py);
        float d1=99,d2=99,dy=0;
        for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){
            int h=hash(cx+i,cy+j,seed^0x9e37);
            float fx=cx+i+.15F+.7F*((h&255)/255F),fy=cy+j+.15F+.7F*((h>>>8&255)/255F);
            float d=(float)Math.hypot(fx-px,fy-py)*size;
            if(d<d1){d2=d1;d1=d;dy=(py-fy)*size;}else if(d<d2)d2=d;
        }
        out[0]=d1;out[1]=d2;out[2]=dy;
    }
    private static float fbm(int x,int y,int seed){return value(x/7.0F,y/7.0F,seed)*.68F+value(x/2.5F,y/2.5F,seed^0x5bd1)*.32F;}
    private static float value(float x,float y,int seed){
        int x0=(int)Math.floor(x),y0=(int)Math.floor(y);float fx=x-x0,fy=y-y0;fx=fx*fx*(3-2*fx);fy=fy*fy*(3-2*fy);
        float a=unit(x0,y0,seed),b=unit(x0+1,y0,seed),c=unit(x0,y0+1,seed),d=unit(x0+1,y0+1,seed);
        return (a+(b-a)*fx)+((c+(d-c)*fx)-(a+(b-a)*fx))*fy;
    }
    private static float unit(int x,int y,int seed){return (hash(x,y,seed)>>>8)/16777216F;}
    private static int hash(int x,int y,int seed){int h=x*0x27d4eb2d^y*0x165667b1^seed*0x2545f491;h^=h>>>15;h*=0x85ebca6b;h^=h>>>13;h*=0xc2b2ae35;return h^(h>>>16);}
    private static float lum(int abgr){return ((abgr&255)*.299F+(abgr>>8&255)*.587F+(abgr>>16&255)*.114F)/255F;}
    private static int mix(int a,int b,float w){return Math.round(a*(1-w)+b*w);}
    private static int rgb(float r,float g,float b){return clampByte(Math.round(b))<<16|clampByte(Math.round(g))<<8|clampByte(Math.round(r));}
    private static int clampByte(int v){return v<0?0:v>255?255:v;}
    private static int clamp(int v,int lo,int hi){return v<lo?lo:v>hi?hi:v;}
    private static float clamp(float v,float lo,float hi){return v<lo?lo:v>hi?hi:v;}
}
