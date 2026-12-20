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
    private static final int[][] CHITIN={{18,17,24},{30,28,38},{46,43,56}};
    private static final int[][] FLESH_WET={{32,12,18},{46,16,24},{64,22,30}};
    private static final int[][] FLESH_DRY={{26,11,17},{38,15,22},{52,19,27}};
    public record Skin(ResourceLocation texture,ResourceLocation glow){}
    private record Key(ResourceLocation texture,String species,List<AuthoredInfectionParts.Wound> wounds,int level,int variant) {}
    private static final class Slot {
        final int index;
        final ResourceLocation baseId,glowId;
        DynamicTexture baseTex,glowTex;
        boolean hasGlow;
        private final Skin plain,emissive;
        int epoch;
        long lastUsedFrame;
        Slot(int index){
            this.index=index;
            this.baseId=ResourceLocation.fromNamespaceAndPath("blacklight","dynamic/infected_wound_"+index);
            this.glowId=ResourceLocation.fromNamespaceAndPath("blacklight","dynamic/infected_glow_"+index);
            plain=new Skin(baseId,null);
            emissive=new Skin(baseId,glowId);
        }
        Skin skin(){return hasGlow?emissive:plain;}
    }
    // Immutable source pixels only. Several species stages and wound variants
    // frequently need the same PNG on their first frame. Render-thread owned,
    // at most 24 * 16,384 RGBA pixels (1.5 MiB), separate from live GL slots.
    private static final Map<ResourceLocation,NativeImage> ORIGINALS=new LinkedHashMap<>(24,.75F,true);
    static boolean keepSource(int width,int height){
        return width>0&&height>0&&(long)width*height<=16384L;
    }
    private static NativeImage sourcePixels(Minecraft mc,ResourceLocation texture) throws java.io.IOException {
        var cached=ORIGINALS.get(texture);
        if(cached!=null)return cached;
        var resource=mc.getResourceManager().getResource(texture);
        if(resource.isEmpty())return null;
        NativeImage image;
        try(var in=resource.get().open()){image=NativeImage.read(in);}
        if(keepSource(image.getWidth(),image.getHeight())){
            if(ORIGINALS.size()>=24){
                var entries=ORIGINALS.values().iterator();
                var old=entries.next();
                entries.remove();
                old.close();
            }
            ORIGINALS.put(texture,image);
        }
        return image;
    }
    private static final Map<Key,Slot> CACHE=new LinkedHashMap<>(POOL_SIZE,.75F,true);
    private static final Deque<Slot> FREE=new ArrayDeque<>(POOL_SIZE);
    private static final Map<ResourceLocation,Slot> BY_ID=new HashMap<>(POOL_SIZE*2);
    private static final ThreadLocal<Map<ResourceLocation,Integer>> CAPTURE_REFS=new ThreadLocal<>();
    private static long frameSeq=1;
    static{for(int i=0;i<POOL_SIZE;i++){var slot=new Slot(i);FREE.addLast(slot);BY_ID.put(slot.baseId,slot);BY_ID.put(slot.glowId,slot);}}
    private InfectedWoundTextures(){}
    public static void beginFrame(){frameSeq++;}
    static Map<ResourceLocation,Integer> beginCapture(Map<ResourceLocation,Integer> sink){var prev=CAPTURE_REFS.get();CAPTURE_REFS.set(sink);return prev;}
    static void endCapture(Map<ResourceLocation,Integer> prev){if(prev==null)CAPTURE_REFS.remove();else CAPTURE_REFS.set(prev);}
    static boolean touch(ResourceLocation id,int expectedEpoch){
        if(id==null)return true;
        Slot slot=BY_ID.get(id);
        if(slot==null)return true;
        if(slot.baseTex==null||slot.epoch!=expectedEpoch)return false;
        slot.lastUsedFrame=frameSeq;
        return true;
    }
    private static void recordCapture(Slot slot){
        var refs=CAPTURE_REFS.get();
        if(refs==null)return;
        refs.put(slot.baseId,slot.epoch);
        if(slot.hasGlow)refs.put(slot.glowId,slot.epoch);
    }
    public static ResourceLocation get(ResourceLocation source,String species,List<AuthoredInfectionParts.Wound> wounds){
        return blight(source,species,wounds,0,0).texture();
    }
    // All small infections start on the first atlas tier. Avoid warming large resource packs.
    static void prepare(ResourceLocation texture,String species){
        try{
            var source=sourcePixels(Minecraft.getInstance(),texture);
            if(source==null)return;
            if(ORIGINALS.get(texture)!=source){source.close();return;}
            if((long)source.getWidth()*source.getHeight()>4096)return;
            String id="minecraft:"+species;
            var wounds=AuthoredInfectionParts.preparedWounds(id);
            int early=level(TissueGrowth.MATURITY_TICKS);
            int mature=level((TissueGrowth.MATURITY_TICKS+TissueGrowth.HYPERTROPHY_TICKS)/2);
            for(int variant=0;variant<4;variant++){
                blight(texture,id,List.of(),1,variant);
                blight(texture,id,List.of(),early,variant);
                // A host can enter either the distant atlas or the raised-edge
                // renderer first. Both share the same original pixels.
                blight(texture,id,List.of(),mature,variant);
                blight(texture,id,wounds,mature,variant);
                // Full evolution uses a distinct key even at the same age. A newly
                // infected host may already have a wound before its skin darkens.
                blight(texture,id,wounds,LEVELS+1,variant);
                if(!wounds.isEmpty())blight(texture,id,wounds,0,variant);
            }
        }catch(java.io.IOException|RuntimeException unavailable){
            BlacklightNeoMod.LOGGER.debug("Cannot prepare wound source {}",texture,unavailable);
        }
    }
    public static int level(long age){
        float coverage=.45F*TissueGrowth.progress(age)+.55F*TissueGrowth.overgrowth(age)*.5F;
        return Math.max(0,Math.min(LEVELS,Math.round(coverage*LEVELS)));
    }
    public static Skin blight(ResourceLocation source,String species,List<AuthoredInfectionParts.Wound> wounds,int level,int variant){
        if(source==null)return new Skin(null,null);
        level=Math.max(0,Math.min(LEVELS+3,level));variant&=3;
        if(wounds.isEmpty()&&level==0)return new Skin(source,null);
        Key key=new Key(source,species,List.copyOf(wounds),level,variant);
        Slot existing=CACHE.get(key);
        if(existing!=null){existing.lastUsedFrame=frameSeq;recordCapture(existing);return existing.skin();}
        var mc=Minecraft.getInstance();
        NativeImage original;
        try{original=sourcePixels(mc,source);}
        catch(Exception error){
            BlacklightNeoMod.LOGGER.warn("Cannot read infection source {}",source,error);
            return new Skin(source,null);
        }
        if(original==null)return new Skin(source,null);
        try(var owned=ORIGINALS.get(source)==original?null:original){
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
                    slot.epoch++;
                    var tm=mc.getTextureManager();
                    if(slot.baseTex!=null&&slot.baseTex.getPixels()!=null
                            &&slot.baseTex.getPixels().getWidth()==width&&slot.baseTex.getPixels().getHeight()==height){
                        slot.baseTex.getPixels().copyFrom(image);
                        slot.baseTex.upload();
                    }else{
                        if(slot.baseTex!=null){var oldBase=slot.baseTex;slot.baseTex=null;tm.release(slot.baseId);oldBase.close();}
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
                            if(slot.glowTex!=null){var oldGlow=slot.glowTex;slot.glowTex=null;tm.release(slot.glowId);oldGlow.close();}
                            slot.glowTex=new DynamicTexture(glow);
                            ownsGlow=false;
                            tm.register(slot.glowId,slot.glowTex);
                        }
                    }else if(slot.glowTex!=null){
                        var oldGlow=slot.glowTex;slot.glowTex=null;tm.release(slot.glowId);oldGlow.close();
                    }
                    slot.lastUsedFrame=frameSeq;
                    CACHE.put(key,slot);
                    recordCapture(slot);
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
        if(slot.baseTex!=null){var tex=slot.baseTex;slot.baseTex=null;tm.release(slot.baseId);tex.close();}
        if(slot.glowTex!=null){var tex=slot.glowTex;slot.glowTex=null;tm.release(slot.glowId);tex.close();}
        slot.hasGlow=false;
        slot.epoch++;
    }
    public static void reload(){
        ORIGINALS.values().forEach(NativeImage::close);
        ORIGINALS.clear();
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
        for(int y=0;y<height;y++){
            int gy=y/cell,lastGx=-1,fGx=-1,vGx=-1,d=99,hash=0;
            float t=0,fCell=0,ridgeCell=0;
            boolean hotCell=false;
            for(int x=0;x<width;x++){
                int rgba=original.getPixelRGBA(x,y),alpha=rgba>>>24;if(alpha==0)continue;
                int gx=x/cell;
                if(gx!=lastGx){
                    lastGx=gx;d=distance[gy*gw+gx];
                    if(level>0){
                        float n=fbm(gx,gy,seed);
                        float boost=d>=99?0:Math.max(0,1-d/(3+14*coverage))*.42F;
                        t=coverage+boost+(.5F-n)*.9F;
                        hash=hash(gx,gy,seed^0x51ed);
                    }
                }
                int r=rgba&255,g=rgba>>8&255,b=rgba>>16&255;
                if(d<=2&&!wounds.isEmpty()){
                    int noise=Math.floorMod(gx*31+gy*17+species.hashCode(),7);float weight=d<=1?.72F:.35F;
                    int br=wet?53+noise:74+noise*2,bg=wet?33+noise:17+noise,bb=wet?31+noise:20+noise;
                    r=mix(r,br,weight);g=mix(g,bg,weight);b=mix(b,bb,weight);
                }
                if(level>0){
                    float shade=clamp(1+(lum(rgba)-mean)*1.10F,.66F,1.38F);
                    int maxC=Math.max(r,Math.max(g,b)),minC=Math.min(r,Math.min(g,b));
                    float sat=maxC==0?0:(maxC-minC)/(float)maxC;
                    boolean vividAccent=sat>.38F&&lum(rgba)>.38F;
                    if(vividAccent){
                        float ab=.18F;
                        r=mix(r,Math.round(32*shade),ab);
                        g=mix(g,Math.round(28*shade),ab);
                        b=mix(b,Math.round(40*shade),ab);
                    }else if(t>.64F){
                        voronoi(x,y,seed,4.6F*cell,plate);
                        hotCell=t>.88F&&coverage>.32F&&value(x/(3.2F*cell),y/(3.2F*cell),seed^0x1d2)>.84F;
                        if(plate[1]-plate[0]<.24F){
                            r=hotCell?115:10;g=hotCell?14:9;b=hotCell?22:14;
                            if(hotCell){float k=clamp((t-.86F)*2.2F,.25F,.70F);glow.setPixelRGBA(x,y,255<<24|rgb(155*k,16*k,28*k));glowing=true;}
                        }else{
                            int tone=plate[0]<1.1F*cell?2:plate[0]<2.3F*cell?1:0;if((hash&7)==0)tone=Math.max(0,tone-1);
                            if(plate[2]<0&&plate[0]>.6F*cell&&tone<2)tone++;
                            r=Math.round(CHITIN[tone][0]*shade);g=Math.round(CHITIN[tone][1]*shade);b=Math.round(CHITIN[tone][2]*shade);
                        }
                    }else if(t>.54F){
                        if(fGx!=gx){fCell=fbm(gx*2+17,gy*2+5,seed^0x3a7);fGx=gx;}
                        int tone=fCell<.36F?0:fCell<.62F?1:2;if((hash&3)==0)tone=(tone+1)%3;
                        r=Math.round(flesh[tone][0]*shade);g=Math.round(flesh[tone][1]*shade);b=Math.round(flesh[tone][2]*shade);
                    }else{
                        float blend=clamp(.28F+.30F*(coverage/.62F),.26F,.52F);
                        int gray=Math.round(lum(rgba)*255F);
                        r=mix(Math.round(r*.68F+gray*.32F),Math.round(26*shade),blend);
                        g=mix(Math.round(g*.68F+gray*.32F),Math.round(24*shade),blend);
                        b=mix(Math.round(b*.72F+gray*.28F),Math.round(35*shade),blend);
                        float v=value(x/(3.4F*cell),y/(3.4F*cell),seed^0x77);float ridge=1-Math.abs(2*v-1);
                        if(ridge>.975F&&t>.18F){
                            r=mix(r,96,.72F);g=mix(g,12,.72F);b=mix(b,20,.72F);
                            if(ridge>.988F&&coverage>.34F){glow.setPixelRGBA(x,y,255<<24|rgb(135,14,24));glowing=true;}
                        }
                    }
                }
                image.setPixelRGBA(x,y,alpha<<24|clampByte(b)<<16|clampByte(g)<<8|clampByte(r));
            }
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
