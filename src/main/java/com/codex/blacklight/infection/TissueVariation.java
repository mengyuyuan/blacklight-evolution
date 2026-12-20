package com.codex.blacklight.infection;

import java.util.UUID;
import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueCranium.*;

/** UUID lineage provides the founding shape. The learned branch is shared with the
 * server and changes only on a committed remodeling cycle. */
public final class TissueVariation {
    public static int select(String species,UUID uuid) {
        long seed=uuid.getMostSignificantBits()^Long.rotateLeft(uuid.getLeastSignificantBits(),23);
        return (int)(3*TissueGrowth.sample(seed+0x9e3779b97f4a7c15L*species.hashCode(),171));
    }
    private static final int MEAT=0x8c203a, PIT=0x130e17, TAWNY=0xaf7260, VEIN=0x521728;
    private static final float PI=3.14159265F;
    private final TissueSkeleton.Rig out;
    private final TissueLineage f;
    private final String id;
    private final boolean high,bird,bull,hog,man,fox,hare,cat;
    private final float phase,plant,strike,clock,pace,age,breath,sway,roll,bob,drive;
    private final int bias,crest;
    private float pelvis,back,throat,front,width,shoulder,span;

    public TissueVariation(TissueSkeleton.Rig out,String id,int variant,TissueLineage f,float clock,float phase,
                           float pace,float plant,float strike,float stagger) {
        this.out=out;this.id=id;this.f=f;this.phase=phase;this.plant=plant;this.strike=strike;
        this.clock=clock;this.pace=pace;bias=f.side();high=variant==1;
        bird=f.kind()==BIRD;bull=f.kind()==BULL;hog=f.kind()==HOG;man=f.kind()==HUMAN;
        fox=id.equals("minecraft:fox");hare=id.equals("minecraft:rabbit");cat=id.equals("minecraft:cat")||id.equals("minecraft:ocelot");
        age=Math.min(1,.16F+.48F*f.stretch()+.51F*f.load()+.22F*f.old());
        breath=sin(clock*.127F+bias)*(.55F+.45F*f.heart());
        sway=sin(phase)*pace;roll=.16F*breath+.36F*sway;
        bob=(1-cos(phase*2-.56F))*(hare?.42F:.24F)*pace-1.05F*stagger;
        drive=strike*(.8F+.42F*f.jaw()+.18F*age);
        crest=switch(id){
            case "minecraft:drowned" -> 0x5b827f;
            case "minecraft:husk","minecraft:fox","minecraft:ocelot" -> 0xc78151;
            case "minecraft:mooshroom","minecraft:chicken","minecraft:zoglin" -> 0xb22a38;
            case "minecraft:goat","minecraft:rabbit","minecraft:cat" -> 0xc8aea1;
            default -> TAWNY;
        };
    }
    private static float sin(float x){return (float)Math.sin(x);}
    private static float cos(float x){return (float)Math.cos(x);}
    private void lump(int color,float x,float y,float z,float w,float h,float d,float pitch){
        out.box(x,y,z,w,h,d,pitch,0,0,color);
    }
    private void line(int color,float x,float y,float z,float a,float b,float c,float w,float h){
        float u=a-x,v=b-y,q=c-z,flat=(float)Math.sqrt(u*u+q*q);
        out.box(.5F*(x+a),.5F*(b+y),.5F*(c+z),w,h,.26F+(float)Math.sqrt(flat*flat+v*v),
            -(float)Math.atan2(v,flat),(float)Math.atan2(u,q),0,color);
    }
    // Each body uses its own placement of the two girdles, with the weight
    // bearing side led by a slightly different phase when the animal turns.
    public void draw(float yaw,float pitch){
        boolean biped=high&&(bird||man||hare);
        boolean extra=!high&&(man||f.kind()==HUNTER)||high&&hog;
        pelvis=Math.max(4.35F,(high?(man?9.2F:bull?8.45F:hog?5.8F:bird?8.6F:hare?8.15F:7.58F)
                :(bird?5.87F:bull?6.35F:hog?5.12F:man?7.5F:5.08F))+bob+.3F*f.spring());
        back=biped?-.95F:extra?-4.54F:-3.56F;
        throat=Math.max(4.67F,(high?(man?13.36F:bull?10.21F:hog?5.6F:bird?10.55F:hare?9.83F:6.7F)
                :(bird?6.07F:bull?8.02F:hog?8.76F:man?7.13F:5.16F))+.15F*breath+bob-.68F*strike+.54F*f.bulk());
        front=(biped?1.85F:extra?4.6F:3.17F)+drive;
        width=(bull?3.4F:hog?3F:hare?2.68F:man?2.33F:2.45F)+f.bulk()*.28F;
        shoulder=(high?(bull?3.58F:hog?3.13F:man?3.08F:2.39F):(hog||bull?4.82F:man?3.48F:bird?3.08F:2.72F))+.4F*f.shell();
        span=front-back;
        spine(biped,extra);
        for(int s=-1;s<=1;s+=2){
            float m=(bull||hog?1.16F:hare?1.1F:1)+.08F*f.bulk();
            float shift=(s==1?0:PI);
            float x=s*width*.82F;
            line(HIDE,0,pelvis,back,x,pelvis+.17F,back,2.21F*m,2.68F*m);
            TissueStride.leg(out,s,false,!bull&&!hog,x,pelvis,back,s*(width+.32F),biped?.43F:back-.83F,phase+shift,
                    plant,m,biped||hare?2.75F:1.84F,DARK,HIDE,PLATE,RED,BONE);
            if(extra){
                float y=.52F*pelvis+.48F*throat;
                line(MEAT,0,y,0,s*width,y,.2F,1.6F,1.83F);
                TissueStride.leg(out,s,true,true,s*width,y,.2F,s*(width+1.94F),0,phase+shift+2.09F,plant,.82F,-2.21F,DARK,VEIN,HIDE,RED,crest);
            }
            if(bird)wing(s,shift);
            else if(biped)hook(s,shift);
            else {
                float px=roll+s*shoulder,py=throat+(s==bias?.37F:0);
                float mass=(high?(bull?1.1F:.87F):hog||bull?1.41F:1.03F)+(s==bias?.11F:0);
                line(MEAT,roll,throat,front,px,py,front,2.86F*mass,2.7F*mass);
                line(HIDE,px*.67F,py+1.03F,front-1,px,py-.44F,front+.71F,2.54F*mass,2.28F*mass);
                TissueStride.leg(out,s,true,!bull,px,py,front,s*(shoulder+(high?.42F:1.27F)),front-drive+(high?.61F:1.42F),
                        phase+shift+(extra?4.19F:PI),plant,mass,-2.27F,DARK,HIDE,PLATE,RED,BONE);
            }
        }
        if(!man)tail();
        face(yaw,pitch);
    }
    private void spine(boolean biped,boolean extra){
        float depth=bull||hog?5.1F:bird?3.73F:man?4.18F:3.6F;
        float rise=throat-pelvis;
        float a=-(float)Math.atan2(rise,span);
        float length=(float)Math.sqrt(span*span+rise*rise);
        lump(DARK,0,pelvis,back,1.96F*width,depth*.79F,3.73F,a*.37F);
        line(VEIN,0,pelvis,back,roll,throat,front,width*1.32F,depth*.63F);
        int n=extra?6:biped?3:4;
        for(int i=0;i<n;i++){
            float t=(i+.53F)/n;
            float x=t*roll+(extra?.47F*sin(phase-i*.9F)*pace:0),z=back+span*t;
            float hump=sin(t*PI)*(extra?.26F:bull||hog?1.32F:.83F);
            float y=pelvis+rise*t+hump;
            float r=(width*(1-t)+shoulder*t)*(1-(biped?.34F:.22F)*sin(PI*t));
            float d=length/n;
            out.box(x,y,z,r*1.91F,depth*(extra?.86F:.73F),d+.45F,a,0,.11F*roll,i%2==0?HIDE:DARK);
            if(extra){
                out.box(x,y+depth*.33F,z-.16F,r*1.5F,1.12F,d+.47F,a+.17F,0,roll*.14F,i%3==0?crest:PLATE);
                for(int s=-1;s<=1;s+=2)
                    line(s==bias?MEAT:VEIN,x+s*r*.88F,y+.56F,z-.55F,x+s*r,y-.88F,z+.36F,.58F,.85F);
            }else{
                for(int s=-1;s<=1;s+=2){
                    float sy=span/length,sz=-rise/length;
                    line(i==n-1?crest:PLATE,x+s*r*.38F,y+1.67F*sy,z+1.67F*sz,x+s*r,y-.34F*sy,z-.34F*sz,.74F,d*.72F);
                }
            }
        }
        lump(HIDE,roll,throat,front,1.8F*shoulder,depth,3.76F,.43F*a);
        lump(VEIN,roll,throat-.62F,front+1.61F,1.39F*shoulder,depth*.66F,1.32F,.12F);
        if(!high&&(hog||bull)){
            // A broad, rising spinal arch replaces the narrow rib cage.
            for(int i=0;i<4;i++){
                float t=i/4F;
                float y=throat+.43F+sin(t*PI)*1.41F+.77F*age;
                lump(i==2?crest:HIDE,roll*.6F,y,front-1.52F*i,(1.47F-.42F*t)*shoulder,3.83F-t,2.51F,-.26F+.5F*t);
            }
        }
    }
    private void wing(int s,float shift){
        float x=roll+s*shoulder,beat=sin(clock*.19F+shift*.14F)*(.32F+.39F*pace);
        float y=throat+.22F,z=front-.22F;
        float unfold=out.wingSpread();
        float ex=x+s*((high?1.74F:3.35F)+1.2F*unfold),ey=y+(high?.57F:1.34F)+beat+.61F*unfold,ez=z-(high?2.33F:.42F);
        float wx=ex+s*(high?.38F:1.17F),wy=ey-(high?1.4F:2.67F),wz=ez+(high?2.15F:2.34F)+drive;
        wx+=s*unfold*2.3F;wy+=unfold*(high?1.63F:2.26F);wz-=unfold*1.65F;
        line(MEAT,roll,throat,front,ex,ey,ez,1.77F,1.89F);
        line(HIDE,ex,ey,ez,wx,wy,wz,1.68F,1.51F);
        for(int i=0;i<(high?3:6);i++){
            float u=i/(high?2F:5F);
            float x0=ex+(wx-ex)*u,y0=ey+(wy-ey)*u,z0=ez+(wz-ez)*u;
            float dx=x0+s*(high?.74F:2.08F-u),dy=y0-(high?1.36F:1.42F)+u*beat,dz=z0-(high?3.71F:5.73F)-u;
            dx+=s*unfold*(1.33F+2.3F*u);dy+=unfold*(1.12F+.53F*u);dz+=unfold*(.6F+u);
            line(i==0?crest:i%2==0?HIDE:PLATE,x0,y0,z0,dx,dy,dz,1.32F,1.15F);
            line(i%2==0?VEIN:DARK,dx,dy,dz,dx-s*.2F,dy+.21F,dz-1.24F-.77F*u,.89F,.72F);
        }
        if(!high){
            float lift=unfold*3.13F;
            TissueStride.Cell arm=lift==0?out:(ax,ay,az,w,h,d,rx,ry,rz,rgb)->out.box(ax,ay+lift,az,w,h,d,rx,ry,rz,rgb);
            TissueStride.hand(arm,s,wx,Math.max(4.1F,wy-lift),wz,s*(7.13F+unfold*2.3F),4.95F-unfold*2,
                    phase+shift+PI,plant*(1-unfold),.88F,-1.3F,DARK,HIDE,PLATE,MEAT,BONE,0);
        }
    }
    private void hook(int s,float shift){
        float m=s==bias?1:.76F,a=sin(phase+shift)*pace,grasp=drive*m;
        float x=roll+s*shoulder,y=throat,z=front-.28F;
        float ex=x+s*(man?1.72F:1.28F),ey=y-(man?3.8F:1.87F)*m,ez=z-1.62F+a;
        float wx=ex-s*.57F,wy=ey+(man?-1.56F:.43F)+1.78F*grasp,wz=ez+3.26F+2.41F*grasp;
        line(HIDE,roll,throat,front,x,y,z,2.24F,2.61F);
        line(MEAT,x,y,z,ex,ey,ez,1.83F*m,2.07F*m);
        line(HIDE,ex,ey,ez,wx,wy,wz,1.57F*m,1.75F*m);
        for(int i=-1;i<=1;i++){
            float tip=wx+i*.79F;
            line(PLATE,wx,wy,wz,tip,wy+.57F,wz+1.56F,.72F,.96F);
            line(BONE,tip,wy+.57F,wz+1.56F,tip-i*.2F,wy-.74F-.49F*strike,wz+2.03F,.45F,.52F);
        }
    }
private void tail(){
        float x=0,y=pelvis,z=back;
        int links=hare?2:bull||hog?4:bird?5:cat||fox?8:6;
        for(int i=0;i<links;i++){
            float t=(float)i/links;
            float u=x+(.33F+.47F*t)*sin(.103F*clock+phase*.18F-.64F*i)*(.57F+.43F*pace);
            float v=y+(hare?.77F:bird?(high?.16F:.59F):cat?.7F:hog||bull?-.44F:.44F*cos(.78F*i-.16F*clock))+.08F*breath;
            float q=z-(bird?1.36F:1.12F);
            float radius=(1.91F-1.09F*t)*(fox?1.3F+.55F*sin(PI*t):cat?.63F:bull?.51F:1);
            line(i==links-1?crest:i%2==0?HIDE:PLATE,x,y,z,u,v,q,radius,radius);
            if(bird)for(int s=-1;s<=1;s+=2)
                line(i%2==0?MEAT:DARK,x,y,z,u+s*(1.38F+.66F*t),v+.72F,q-1.31F,1.04F,.93F);
            x=u;y=v;z=q;
        }
    }
    private void face(float yaw,float pitch){
        float scale=(bull?(high?1.04F:1.33F):hog?1.13F:bird?.91F:hare?.89F:1)+.09F*f.jaw();
        float y=throat+(high?(man?2.62F:bull?1.73F:bird?2.36F:hog?.16F:.24F)
                :(man?1.12F:hog||bull?-1.44F:.21F))+.11F*breath-.46F*drive;
        y=Math.max(y,scale*(3.75F+1.61F*Math.max(0,pitch)+1.33F*strike));
        float z=front+(man?2.55F:bird?3.32F:high?4.31F:3.53F)+.98F*drive;
        float x=yaw*1.22F+bias*(man&&high?1.67F:.29F);
        float h=high&&man?1.19F:high&&bird?1.03F:bull||hog?1.86F:1.26F;
        float m=(throat+y)*.5F+(high?.88F:.45F);
        line(MEAT,roll,throat,front,x*.51F,m,z-1.8F,h*2.45F,h*2.73F);
        line(HIDE,x*.51F,m,z-1.8F,x,y,z,h*2.1F,h*2.18F);
        for(int s=-1;s<=1;s+=2)line(s==bias?crest:PLATE,roll+s*h,throat+.52F,front,
                x+s*.9F*h,y+.5F,z-.31F,.69F,.91F);
        if(man&&high){
            // The blind second jaw watches the flank while the leading head strikes.
            float ax=-bias*(2.61F+.31F*breath),ay=throat+1.19F+.38F*breath,az=front+1.27F;
            line(VEIN,roll,throat,front,ax,ay,az,2.05F,2.21F);
            out.head(ax,ay,az,-.18F+.08F*breath,-.68F*bias-.25F*yaw,.39F*bias,.73F,.24F+.15F*breath);
        }
        out.head(x,y,z,pitch+.04F*breath+.16F*strike,yaw,roll*.14F,scale,.09F+.73F*strike+.043F*breath);
    }
    private static void rooster(TissueStride.Cell o,float open,boolean high){
        int comb=0xdb2d35,beak=0xefa343;
        float lift=high?.29F:0;
        o.box(0,.16F,-.18F,3.93F,4.51F,3.84F,0,0,0,0x8a7474);
        o.box(0,.26F,1.42F,3.92F,3.79F,1.09F,0,0,0,0xd5bda6);
        o.box(0,.89F,-.81F,4.12F,2.58F,2.77F,.09F,0,0,HIDE);
        for(int s=-1;s<=1;s+=2){
            o.box(s*1.58F,.88F,1.64F,1.03F,1.01F,1.17F,.04F,0,0,PIT);
            o.box(s*1.67F,.89F,2.22F,.59F,.46F,.19F,0,0,0,0xff3528);
            o.box(s*2.01F,-.09F,.29F,.47F,1.54F,2.47F,.23F,0,0,0xb79981);
        }
        o.box(0,-.02F,2.69F,3.95F,1.08F,2.33F,.03F,0,0,beak);
        o.box(0,-.12F,3.94F,3.53F,.81F,.58F,.19F,0,0,0xfbc35b);
        o.box(0,-.66F-.29F*open,2.59F,3.44F,.27F,1.84F,.28F*open,0,0,PIT);
        o.box(0,-1.01F-.42F*open,2.53F,3.58F,.58F,2.31F,.39F*open,0,0,0xd17932);
        o.box(0,-1.87F,.78F,1.76F,1.66F,1.83F,.26F,0,0,comb);
        o.box(0,-2.69F,1.04F,1.52F,1.03F,1.34F,.19F,0,0,0x9a2532);
        for(int n=0;n<3;n++)o.box(0,2.42F+lift+.21F*n,1.23F-1.39F*n,
                1.09F,1.43F+.22F*n+lift,1.27F,.36F,0,0,n==2?0xb41e33:comb);
    }

    public static void skull(TissueStride.Cell o,TissueLineage f,String id,int variant,float stage,float open){
        int k=f.kind();
        boolean high=variant==1;
        if(k==BIRD){rooster(o,open,high);return;}
        if(k==HUNTER){
            boolean rabbit=id.equals("minecraft:rabbit"),fox=id.equals("minecraft:fox");
            boolean cat=id.equals("minecraft:cat")||id.equals("minecraft:ocelot");
            int mark=rabbit?0xb99892:fox||id.endsWith("ocelot")?0xc67845:cat?0x796b80:0x8b8295;
            float w=rabbit?1.89F:cat?2.16F:high?1.98F:2.38F;
            float z=rabbit?2.26F:cat?2.54F:fox?3.86F:high?4.38F:3.11F;
            float snout=rabbit?1.34F:cat?1.71F:high?1.92F:2.58F;
            float lip=-1.19F-.48F*open;
            o.box(0,.12F,-.29F,2*w,3.59F,3.95F,.08F,0,0,HIDE);
            o.box(0,.12F,1.26F,w*1.92F,2.28F,1.39F,0,0,0,PIT);
            o.box(0,.02F,z*.5F,snout+.27F,1.65F,z,.14F,0,0,high?PLATE:HIDE);
            o.box(0,-.51F,z,snout,1.03F,.71F,.14F,0,0,rabbit?MEAT:DARK);
            o.box(0,lip+.15F,z*.47F,snout+.47F,.76F,z+.03F,.1F+.17F*open,0,0,VEIN);
            o.box(0,lip-.51F,z*.43F,snout+.52F,.72F,z+.26F,.08F+.17F*open,0,0,HIDE);
            if(rabbit)o.box(0,-1.04F,z+.21F,.75F,.87F,.28F,-.11F,0,0,BONE);
            for(int s=-1;s<=1;s+=2){
                float r=s*w;
                o.box(r*.62F,.48F,1.96F,w*.59F,cat?.65F:.42F,.36F,0,0,s*(high?.29F:.05F),0xff3528);
                if(cat)o.box(r*.62F,.48F,2.16F,.21F,.56F,.12F,0,0,0,PIT);
                o.box(r*.74F,1.12F,1.47F,w*.87F,.86F,1.86F,.13F,.06F*s,s*.26F,mark);
                o.box(r*.88F,-.39F,.39F,1.51F,1.92F,2.61F,.54F,s*.34F,s*.2F,HIDE);
                if(high||rabbit){
                    o.box(r*.81F,-.81F,1.14F,.77F,1.13F,2.25F,-.18F,-s*.36F,.09F*s,fox?BONE:PLATE);
                }else{
                    float end=w+1.03F+open;
                    o.box(s*(w+.12F),-.46F,1.69F,1.22F,1.64F,3.28F,.36F,.35F*s,.12F*s,PLATE);
                    o.box(s*(end-.45F),-1.36F,3.26F,1.06F,1.14F,2.31F,.16F,-.49F*s,-.17F*s,MEAT);
                    o.box(s*(end-1.12F),-1.01F,4.11F,.47F,1.41F,.73F,-.4F,0,.25F*s,BONE);
                }
                if(!rabbit)o.box(s*snout*.53F,-1.09F,z-.43F,.43F,cat?1.58F:1.12F,.49F,.09F,0,.14F*s,BONE);
            }
        }else TissueCranium.draw(o,k,f.side(),stage,open,DARK,HIDE,PLATE,RED,BONE);
        for(int s=-1;s<=1;s+=2){
            boolean lead=s==f.side();
            float t=lead?1:.82F;
            if(k==BULL){
                // Horns grow out of the temples, following head roll.
                boolean goat=id.equals("minecraft:goat");
                if(high){
                    for(int j=0;j<4;j++){
                        float a=goat?.58F:.43F+.27F*j;
                        o.box(s*(2.06F+(goat?.47F:.76F)*j*t),1.67F+.78F*j*t,-.63F-(goat?1.06F:.48F)*j,
                                1.31F-.18F*j,1.85F-.11F*j,1.89F-.16F*j,a,(goat?-.36F:.18F)*s,-s*.57F,j<1?TAWNY:BONE);
                        if(!goat&&j==2)o.box(s*3.39F,4.14F,-.95F,.65F,2.26F,.82F,.13F,0,-s*.11F,BONE);
                    }
                }else{
                    o.box(2.51F*s,.33F,.21F,1.64F,2.17F,3.13F,-.13F,-s*.28F,0,PLATE);
                    o.box(2.86F*s,.13F,2.18F,1.05F,1.32F,3.56F,.29F,-.11F*s,0,TAWNY);
                    o.box(2.57F*s,.01F,4.14F,.68F,1.15F,1.74F,-.54F,-.24F*s,0,BONE);
                }
            }else if(k==HUNTER){
                boolean rabbit=id.equals("minecraft:rabbit"),cat=id.equals("minecraft:cat")||id.equals("minecraft:ocelot");
                float ear=rabbit?4.25F:cat?1.74F:2.65F;
                float rot=high?-.24F:-1.06F;
                float y=1.41F+cos(rot)*ear*.42F,z=-1.11F+sin(rot)*ear*.42F;
                o.box(s*1.77F,y,z,1.21F,ear,1.21F,rot,0,-.16F*s,HIDE);
                o.box(s*1.77F,y-sin(rot)*.56F,z+cos(rot)*.56F,.68F,ear*.81F,.26F,rot,0,-.16F*s,MEAT);

            }else if(k==HOG){
                float r=high?.65F:1;
                o.box(s*2.06F,-.92F,2.41F,1.44F*r,1.36F,2.72F,.19F,.24F*s,0,TAWNY);
                o.box(s*2.59F,-.31F,3.73F,.86F*r,2.37F*r,1.16F,-.35F,.16F*s,-s*.21F,BONE);
                if(!high)o.box(s*2.94F,.94F,3.11F,.6F,1.57F,.76F,-.56F,0,-s*.14F,BONE);
            }else if(k==HUMAN){
                if(s==1&&id.endsWith("villager"))o.box(0,-.16F,2.73F,1.27F,2.37F,1.36F,-.19F,0,0,TAWNY);
                else if(id.endsWith("drowned"))o.box(s*2.12F,.46F,-.81F,.61F,1.89F,3.35F,.48F,-s*.32F,0,0x56898a);
                if(!high)o.box(s*1.88F,-.64F,1.83F,1.1F,1.13F,3.66F,.44F*open,-s*(.09F+.14F*open),0,PLATE);
            }
        }
    }
}
