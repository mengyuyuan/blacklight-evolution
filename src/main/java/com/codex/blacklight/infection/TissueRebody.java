package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueCranium.*;
import static com.codex.blacklight.infection.TissueTopology.Mode;

/** A complete post-molt body in the same contact space as TissueSkeleton.
 * Appendages are constructed from the hip and thorax anchors, never attached
 * to an already rendered host. Height and track are in local model pixels. */
public final class TissueRebody {
    public enum Pattern {
        COURSER(17,10,HUNTER), CAMELID(18,10,HUNTER), RAM(13,11,BULL), BRUTE(14,13,HOG),
        BEAR(14,13,HUNTER), BURROWER(10,13,HUNTER), SHELLBACK(9,14,HUNTER),
        LEAPER(10,13,HUNTER), NEWT(9,11,HUNTER), BROOD(14,15,HOG),
        STALKER(17,9,HUMAN), REVENANT(19,10,HUMAN), LONGARM(22,10,HUMAN),
        SEER(17,10,HUMAN), TUSK(16,12,HOG), FUSE(16,10,HUMAN), WEB(10,18,HUNTER),
        RIME(15,11,HUMAN), GEL(15,14,HUNTER), HINGE(15,14,HUNTER), ORBIT(16,14,HUNTER),
        INSTAR(9.5F,12,HUNTER);
        public final float height,track;
        public final int skull;
        Pattern(float height,float track,int skull){this.height=height;this.track=track;this.skull=skull;}
        public float lateral(float width,float height){
            float aspect=(width/Math.max(.05F,height))*this.height/track;
            return Math.max(.72F,Math.min(1.32F,.49F+.51F*aspect));
        }
    }
    private static final int MUSCLE=0x701c31,BLOOD=0x491322,SCAR=0xab7967,EYE=0xff3528,PIT=0x120e17,ASH=0x877787;
    private static final float PI=3.14159265F;
    public static Pattern choose(Mode mode,String id){
        return switch(mode){
            case UPRIGHT -> switch(id){
                case "minecraft:enderman" -> Pattern.LONGARM;
                case "minecraft:skeleton","minecraft:bogged","minecraft:stray","minecraft:wither_skeleton" -> Pattern.REVENANT;
                case "minecraft:evoker","minecraft:villager","minecraft:vindicator","minecraft:wandering_trader","minecraft:witch","minecraft:pillager","minecraft:illusioner" -> Pattern.SEER;
                case "minecraft:piglin","minecraft:piglin_brute","minecraft:zombified_piglin" -> Pattern.TUSK;
                case "minecraft:strider" -> Pattern.FUSE;
                default -> Pattern.STALKER;
            };
            case QUADRUPED -> switch(id){
                case "minecraft:creeper" -> Pattern.FUSE;
                case "minecraft:horse","minecraft:mule","minecraft:donkey","minecraft:zombie_horse","minecraft:skeleton_horse" -> Pattern.COURSER;
                case "minecraft:camel","minecraft:llama","minecraft:trader_llama" -> Pattern.CAMELID;
                case "minecraft:armadillo" -> Pattern.BURROWER;
                case "minecraft:turtle" -> Pattern.SHELLBACK;
                case "minecraft:sheep" -> Pattern.RAM;
                case "minecraft:panda","minecraft:polar_bear" -> Pattern.BEAR;
                case "minecraft:axolotl" -> Pattern.NEWT;
                case "minecraft:frog" -> Pattern.LEAPER;
                default -> Pattern.BRUTE;
            };
            case MANY_LEGGED -> id.equals("minecraft:sniffer")?Pattern.BROOD:Pattern.WEB;
            case LIMBLESS -> Pattern.RIME;
            case ELASTIC -> Pattern.GEL;
            case SHELLED -> Pattern.HINGE;
            case ORBITAL -> Pattern.ORBIT;
            case SEGMENTED -> Pattern.INSTAR;
            default -> null;
        };
    }
    private final TissueSkeleton.Rig out;
    private MorphPosture.Motion movement=MorphPosture.Motion.REST;
    public TissueRebody moving(MorphPosture.Motion motion){movement=motion;return this;}
    private final TissueLineage f;
    private final Pattern type;
    private final Mode mode;
    private final String id;
    private final float age,lung,hit,phase,speed,plant,time,bob,weight,reach,side;
    private float hx,hy,hz,cx,cy,cz;
    public TissueRebody(TissueSkeleton.Rig out,Pattern type,Mode mode,String id,TissueLineage f,
                         float time,float phase,float speed,float plant,float hit,float stagger){
        this.out=out;this.type=type;this.mode=mode;this.id=id;this.f=f;
        this.time=time;this.phase=phase;this.speed=speed;this.plant=plant;this.hit=hit;side=f.side();
        age=Math.min(1,.12F+.56F*f.stretch()+.49F*f.load()+.21F*f.old());
        lung=sin(time*.126F+side)*(.5F+.5F*f.heart());
        weight=.46F*f.shell()+.35F*f.bulk()+.19F*age;
        reach=.44F*f.spring()+.32F*f.grip()+.24F*age;
        bob=(.5F-.5F*cos(phase*2-.5F))*.54F*speed-1.02F*stagger;
    }
    private static float sin(float a){return (float)Math.sin(a);}
    private static float cos(float a){return (float)Math.cos(a);}
    private void box(int c,float x,float y,float z,float w,float h,float d,float pitch,float yaw,float roll){
        out.box(x,y,z,w,h,d,pitch,yaw,roll,c);
    }
    private void ray(int color,float x,float y,float z,float a,float b,float c,float w,float h){
        float u=a-x,v=b-y,q=c-z,flat=(float)Math.sqrt(u*u+q*q);
        box(color,(x+a)*.5F,(y+b)*.5F,(z+c)*.5F,w,h,(float)Math.sqrt(flat*flat+v*v)+.32F,
                -(float)Math.atan2(v,flat),(float)Math.atan2(u,q),0);
    }
    public void draw(float yaw,float pitch,int branch){
        if(type==Pattern.NEWT||type==Pattern.BURROWER){lowWalker(yaw,pitch,branch);return;}
        if(branch==0){draw(yaw,pitch);return;}
        switch(type){
            case GEL,HINGE,ORBIT,INSTAR,WEB,FUSE -> oddVariant(yaw,pitch,branch);
            case STALKER,REVENANT,LONGARM,SEER,TUSK,RIME -> uprightVariant(yaw,pitch,branch);
            default -> beastVariant(yaw,pitch,branch);
        }
    }
    public static void skull(TissueStride.Cell o,Pattern type,TissueLineage f,float stage,float open,int branch,String id){
        if(type==Pattern.NEWT||type==Pattern.BURROWER){lowSkull(o,type==Pattern.NEWT,open,branch);return;}
        if(branch==0){skull(o,type,f,stage,open);return;}
        switch(type){
            case GEL,HINGE,ORBIT,INSTAR,WEB -> skull(o,type,f,stage,open);
            case FUSE -> splitCrown(o,open,branch,id);
            case STALKER,REVENANT,LONGARM,SEER,TUSK,RIME -> uprightSkull(o,type,f,stage,open,branch,id);
            default -> beastSkull(o,type,f,stage,open,branch);
        }
    }
    public void draw(float yaw,float pitch){
        if(type==Pattern.NEWT||type==Pattern.BURROWER){lowWalker(yaw,pitch,0);return;}
        switch(type){
            case GEL,HINGE,ORBIT,INSTAR -> TissueAberrants.draw(out,mode,id,f,time,phase,speed,hit,yaw,pitch,plant,movement);
            case WEB -> spider(yaw,pitch);
            case FUSE -> vessel(yaw,pitch);
            case STALKER,REVENANT,LONGARM,SEER,TUSK,RIME -> upright(yaw,pitch);
            default -> beast(yaw,pitch);
        }
    }
    // The red flexor is a single continuous core between the two girdles.
    // Individual rib ends sweep around it. The middle third remains narrow.
    private void torso(float low,float high,float depth,int ribs,boolean vertical){
        float r=cy-hy,d=cz-hz,bend=-(float)Math.atan2(r,d);
        float length=(float)Math.sqrt(r*r+d*d);
        box(HIDE,hx,hy,hz,low*2,depth*.81F,3.87F,bend*.37F,0,-.08F*side);
        ray(MUSCLE,hx,hy,hz,cx,cy,cz,low*1.79F,depth*.64F);
        ray(DARK,hx,hy-.45F,hz,cx,cy-.49F,cz,low*1.74F,depth*.61F);
        box(HIDE,cx,cy,cz,high*1.83F,depth,4.35F+weight,bend*.47F,0,side*.065F);
        float up=d/length,back=-r/length;
        for(int j=0;j<ribs;j++){
            float t=(j+.54F)/ribs;
            float x=hx+(cx-hx)*t,y=hy+r*t,z=hz+d*t;
            float girth=low*(1-.23F*sin(t*PI))+(high-low)*t*t;
            float layer=depth*(.30F+.16F*t);
            float step=length/ribs;
            box(j%2==0?PLATE:HIDE,x,y+up*layer,z+back*layer,1.23F*girth,1.32F+weight*.5F,step*1.27F,bend+.23F,0,.04F*side);
            box(j==0?SCAR:MUSCLE,x+.14F*side,y+up*(layer+.78F),z+back*(layer+.78F),.7F,.48F,step*1.12F,bend+.18F,0,.06F*side);
            for(int s=-1;s<=1;s+=2){
                float flare=s==side?.4F*weight:0;
                float px=x+s*(girth*.84F+flare);
                ray(j==ribs-1?HIDE:PLATE,x+s*.48F*girth,y+layer*up,z+layer*back,
                        px,y+.12F*up+.18F*r/ribs,z+.12F*back+.18F*d/ribs,step*.73F,.88F+weight*.25F);
                ray(j==1?SCAR:HIDE,px,y+.16F*up,z+.16F*back,
                        x+s*.69F*girth,y-.73F*layer*up+.22F*r/ribs,z-.73F*layer*back+.22F*d/ribs,
                        .81F+.26F*t,.69F+.22F*t);
            }
        }
        for(int s=-1;s<=1;s+=2){
            float dir=s==side?1:.47F;
            float crest=vertical?1.24F:1.02F;
            float arch=age*dir*crest;
            float root=cx+s*high*.71F;
            ray(DARK,root,cy-.7F,cz+1,cx+s*high,cy+1.28F,cz-.36F,1.84F,2.43F);
            ray(MUSCLE,root,cy,cz,cx+s*(high+.27F),cy+2.16F+arch,cz-2.12F,1.85F,1.52F);
            ray(PLATE,cx+s*(high+.2F),cy+1.58F+arch,cz-1.15F,cx+s*(high+.48F),cy+2.4F+1.82F*arch,cz-3.2F-arch,1.19F,1.25F);
            ray(s==side?SCAR:HIDE,cx+s*(high+.51F),cy+2.39F+1.82F*arch,cz-3.14F-arch,
                    cx+s*(high+.72F),cy+2.72F+2.12F*arch,cz-4.48F-1.29F*arch,.68F,.74F);
        }
        float beat=.8F+.10F*lung+.14F*hit;
        box(PIT,cx,cy-1.23F,cz+1.87F,high*1.06F,depth*.55F,1.64F,.13F,0,0);
        box(MUSCLE,cx,cy-1.21F,cz+2.5F,high*.66F,depth*.49F,1.17F,.22F,0,.07F*side);
        box(RED,cx,cy-1.16F,cz+3F,.66F*beat,1.52F*beat,.48F,.26F,0,-.12F*side);
    }
    private void neck(float y,float z,float rad,float yaw,float pitch,float tilt,float size){
        float x=cx+yaw*1.35F+side*.22F;
        float midY=cy+(y-cy)*.59F+rad*.64F,midZ=cz+(z-cz)*.46F;
        float midX=(cx+x)*.5F;
        ray(DARK,cx,cy,cz,midX,midY,midZ,3.14F*rad,3.26F*rad);
        ray(HIDE,midX,midY,midZ,x,y,z,2.86F*rad,2.95F*rad);
        for(int s=-1;s<=1;s+=2){
            ray(MUSCLE,cx+s*1.48F*rad,cy-.71F,cz,midX+s*1.42F*rad,midY-.54F,midZ,.64F*rad,1.28F*rad);
            ray(s==side?SCAR:PLATE,midX+s*1.22F*rad,midY,midZ,x+s*1.18F*rad,y-.52F,z,.56F*rad,1.42F*rad);
        }
        ray(PLATE,cx,cy+1.32F*rad,cz-.41F,midX,midY+1.39F*rad,midZ,2.42F*rad,1.25F*rad);
        out.head(x,Math.max(size*(3.6F+1.5F*Math.max(0,pitch)+1.1F*hit),y),z,pitch+tilt+.02F*lung+.14F*hit,yaw,
                side*(-.045F+.09F*hit)+.035F*lung,size,.08F+.74F*hit+.05F*speed+.043F*lung);
    }
    private void leg(int s,boolean fore,boolean claw,float x,float y,float z,float footX,float footZ,float mass,float bend,float offset){
        TissueStride.leg(out,s,fore,claw,x,Math.max(3.8F,y),z,footX,footZ,phase+(s>0?0:PI)+offset,plant,mass,bend,DARK,HIDE,PLATE,RED,BONE);
    }
    // Broad swimming keel versus a compact, banded shell. Both keep the
    // four articulated foot contacts rather than scaling a standing hound.
    private void lowWalker(float yaw,float pitch,int branch){
        boolean water=type==Pattern.NEWT,fast=branch==1,heavy=branch==2;
        float trunk=water?(fast?2.06F:heavy?2.92F:2.48F):(fast?2.72F:heavy?3.93F:3.35F);
        float span=water?(fast?5.4F:heavy?3.84F:4.68F):(fast?3.95F:heavy?3.42F:3.1F);
        float base=(water?2.21F:3.42F)+.23F*bob+.079F*lung+.15F*weight;
        float wave=sin(time*.16F)*.24F+speed*sin(phase)*.52F;
        float front=span+.46F*hit;
        for(int n=0;n<=5;n++){
            float t=n*.2F,bulge=sin(PI*t);
            float x=wave*(t-.5F),y=base+.20F*bulge,z=-span+t*(front+span);
            float width=(.87F+.16F*bulge)*trunk;
            box(HIDE,x,y,z,width*2,water?2.54F:3.68F,span*.65F,0,0,0);
            if(water){
                box(n%2==0?0x994054:0x713146,x,y+.84F,z,width*1.82F,.98F,.55F*span,.02F,0,.071F*lung);
                box(MUSCLE,x,y+1.23F,z,.92F,.52F,.5F*span,.03F,0,0);
            }else{
                float arch=(heavy?3.82F:fast?2.11F:3.03F)*(.48F+.52F*bulge);
                float angle=.43F*(t-.5F);
                box(n%2==0?0x744451:0x855055,x,y+1.08F+arch*.5F,z,1.95F*width,arch+1.12F,.52F*span,angle,0,0);
                box(n%2==0?0xb77862:0x9e644f,x,y+1.57F+arch,z,1.83F*width,.67F,.44F*span,angle,0,0);
            }
            for(int s=-1;s<=1;s+=2){
                if(!water)box(n%2==0?0x995d51:0x865053,x+s*width,y+1.39F,z,.98F,3.34F,.49F*span,
                        .11F,0,-.37F*s);
                box(n%2==1?RED:PLATE,x+s*.95F*width,y+.21F,z,.45F,.83F,.44F*span,.14F,0,.19F*s);
            }
        }
        float sc=water?.61F:.79F;
        var axis=out.strideAxis();
        // The limb geometry is miniature. Its foot still travels in the body's physical frame.
        var step=new TissueFootfall.Axis(axis.x()/sc,axis.z()/sc);
        TissueStride.Cell limb=new TissueStride.Cell(){
            @Override public TissueFootfall.Axis strideAxis(){return step;}
            @Override public void box(float a,float b,float c,float w,float h,float d,float p,float q,float r,int rgb){
                out.box(a*sc,b*sc,c*sc,w*sc,h*sc,d*sc,p,q,r,rgb);
            }
        };
        for(int s=-1;s<=1;s+=2)for(int i=0;i<2;i++){
            boolean fore=i==0;
            float root=(fore?.5F:-.5F)*wave+s*.71F*trunk;
            float z=fore?front:-span;
            float px=root+s*(water?2.52F:1.45F);
            float shift=phase+((fore==(s>0))?PI:0);
            TissueStride.leg(limb,s,fore,true,root/sc,(base+.08F)/sc,z/sc,px/sc,(z+(fore?.69F:-.52F))/sc,shift,
                    plant,.82F,fore?-1.12F:1.28F,DARK,HIDE,PLATE,MUSCLE,water?0xda7989:BONE);
        }
        float x=-wave*.5F,y=base+.15F,z=-span;
        int count=water?8:4;
        for(int i=0;i<count;i++){
            float t=i/(float)count;
            float xx=x+sin(time*.17F-.54F*i)*(.24F+t*.84F)+wave*.35F;
            float yy=y+(water?.13F*sin(time*.12F-i*.36F):-.34F);
            float zz=z-(water?1.59F:1.13F);
            float breadth=(water?2.54F:1.68F)*(1-.74F*t);
            ray(i%2==0?HIDE:PLATE,x,y,z,xx,yy,zz,breadth,breadth*.77F);
            if(water){
                float top=1.33F-.48F*t;
                ray(0xb74b65,x,y+.55F,z,xx,yy+top*.46F,zz,.49F,top*1.41F);
                ray(0xf08292,x,y+top,z,xx,yy+top,zz,.39F,.34F);
            }
            x=xx;y=yy;z=zz;
        }
        float size=water?(heavy?1.16F:1.01F):(fast?.96F:.92F);
        float tilt=pitch*.45F+.061F*hit;
        float ny=Math.max(water?2.72F:3.36F,base+(water?.56F:.21F));
        float nz=front+(water?2.66F:2.02F)+.49F*hit;
        float nx=.5F*wave+yaw*1.05F;
        ray(HIDE,.5F*wave,base,front,nx,ny,nz,trunk*1.27F,water?2.05F:2.59F);
        out.head(nx,ny,nz,tilt,yaw*.8F,.026F*lung,size,.03F+.72F*hit+.021F*lung);
    }

    private static void lowSkull(TissueStride.Cell o,boolean aquatic,float open,int branch){
        boolean fast=branch==1,heavy=branch==2;
        if(aquatic){
            float w=fast?2.84F:heavy?3.52F:3.23F;
            o.box(0,.04F,0,w*2,2.06F,4.02F,.04F,0,0,0x87394e);
            o.box(0,.53F,.28F,w*1.91F,1.33F,3.81F,.03F,0,0,0xc46673);
            o.box(0,-.04F,1.81F,1.91F*w,.83F,1.04F,0,0,0,PIT);
            o.box(0,.23F,2.22F,1.94F*w,.47F,.83F,0,0,0,0xdc8588);
            o.box(0,-.66F-.39F*open,1.54F,1.91F*w,.61F,2.17F,.27F*open,0,0,0xc36e7b);
            o.box(0,-.32F-.42F*open,1.86F,w*1.76F,.13F,1.19F,.21F*open,0,0,RED);
            for(int s=-1;s<=1;s+=2){
                o.box(.79F*w*s,.68F,1.71F,1.09F,.94F,1.04F,.04F,0,0,DARK);
                o.box(.80F*w*s,.69F,2.225F,.57F,.51F,.16F,0,0,0,EYE);
                for(int i=0;i<3;i++){
                    float tipX=s*(w+(i==0?.99F:i==1?2.34F:1.93F)+.36F*open);
                    float tipY=i==0?2.16F:i==1?1.13F:.03F,tipZ=-.88F-i*.71F;
                    TissueMolt.link(o,s*(w-.51F),.30F,-.83F,tipX,tipY,tipZ,.49F,.57F,0xd73859);
                    TissueMolt.link(o,tipX,tipY,tipZ,tipX+s*.68F,tipY+.46F,tipZ-.29F,.34F,.74F,0xf5899a);
                }
            }
        }else{
            float w=fast?1.67F:heavy?2.07F:1.89F;
            o.box(0,0,-.14F,2*w,3.29F,3.37F,0,0,0,0x8f5450);
            o.box(0,1.36F,-.24F,2.06F*w,1.08F,3.93F,.17F,0,0,0xa96b5b);
            o.box(0,-.41F,1.82F,1.31F*w,1.33F,1.73F,.11F,0,0,0xd18a72);
            o.box(0,-.55F,2.68F,w,.83F,.62F,0,0,0,DARK);
            o.box(0,-1.17F-.27F*open,1.63F,w*1.29F,.49F,1.91F,.26F*open,0,0,MUSCLE);
            for(int s=-1;s<=1;s+=2){
                o.box(s*.83F*w,.39F,1.26F,.77F,.79F,.89F,.05F,0,0,PIT);
                o.box(s*.84F*w,.44F,1.69F,.57F,.31F,.15F,0,0,0,EYE);
                o.box(s*.82F*w,1.97F,-.49F,.83F,1.63F,.61F,.15F,0,-.31F*s,HIDE);
                o.box(s*.82F*w,2.02F,-.14F,.47F,1.08F,.28F,.14F,0,-.31F*s,0xd27669);
            }
        }
    }

    private void beast(float yaw,float pitch){
        boolean tall=type==Pattern.COURSER||type==Pattern.CAMELID;
        boolean low=type==Pattern.LEAPER||type==Pattern.NEWT||type==Pattern.SHELLBACK||type==Pattern.BURROWER;
        boolean broad=type==Pattern.BEAR||type==Pattern.BRUTE||type==Pattern.BROOD;
        boolean hoof=tall||type==Pattern.RAM||type==Pattern.BRUTE;
        float front=tall?2.86F:low?3.21F:broad?4.02F:3.27F;
        float waist=(tall?.92F:low?.95F:.76F)*front;
        float stride=tall?1.27F:low?.87F:1;
        float rise=tall?9.85F:low?4.61F:broad?7.46F:6.72F;
        hy=rise+bob-.41F*weight;hz=-3.91F*stride-.74F*reach;
        cx=side*.23F;cz=3.18F*stride+.59F*reach+.87F*hit;
        cy=hy+(low?.31F:broad?2F:1.29F)+.89F*weight+.16F*lung-.88F*hit;
        float chest=front+.53F*weight;
        torso(waist,chest,tall?5.0F:low?3.55F:broad?6.24F:5.09F,tall?6:5,false);
        float faceScale=tall?1.01F:low?.84F:broad?1.18F:1.04F;
        for(int s=-1;s<=1;s+=2){
            float bias=s==side?.16F*age:0;
            float hip=waist-.17F,shoulder=chest-.20F;
            float mass=low?.89F:broad?1.28F:tall?.99F:1.07F;
            float flex=type==Pattern.LEAPER?2.77F:1.29F+.48F*reach;
            box(HIDE,s*hip,hy-.56F,hz,1.98F*mass,3.18F*mass,3.11F*mass,-.31F,0,s*.17F);
            box(PLATE,s*(hip+.62F*mass),hy-.38F,hz+.09F,.85F*mass,2.27F*mass,2.68F*mass,-.46F,0,.19F*s);
            ray(MUSCLE,cx+s*shoulder,cy-.96F,cz+.29F,cx+s*shoulder,cy+1.74F,cz-1.03F,1.63F+bias,2.57F);
            leg(s,false,!hoof,s*hip,hy,hz,s*(hip+(low?1.49F:.43F)),hz-(low?1.22F:.94F),mass,flex,0);
            leg(s,true,!hoof,cx+s*shoulder,cy,cz,cx+s*(shoulder+(low?1.62F:.84F)+bias),cz+1.39F+.46F*reach+.68F*bias-.8F*hit,
                    mass+.09F*weight+bias,-1.46F-.68F*f.grip(),PI);
            if(type==Pattern.BROOD)leg(s,true,false,s*waist,hy+.19F,0,s*(waist+.8F),.35F,1.16F,-1.09F,PI*.5F);
        }
        float lift=tall?(type==Pattern.CAMELID?4.35F:2.61F):low?.24F:broad?-.93F:-.23F;
        float len=tall?4.06F:low?3.04F:3.69F;
        float ny=cy+lift-.51F*hit+.11F*lung;
        float nz=cz+len+.75F*f.jaw()+.59F*hit;
        if(tall){
            for(int j=0;j<5;j++){
                float t=j*.20F;
                float a=cy+2.12F+t*lift+.55F*sin(t*PI),z=cz-.41F+t*(nz-cz);
                float r=1.84F-.16F*j;
                box(j%2==0?HIDE:BLOOD,.21F*side,a,z,1.83F,r,2.4F,-.51F,-.04F*side,0);
                box(j==4?SCAR:PLATE,.28F*side,a+.7F,z-.76F,1.11F,r*.78F,1.97F,.21F,-.10F*side,0);
            }
            if(type==Pattern.CAMELID)box(HIDE,0,hy+2.26F,hz+2.18F,4.51F,3.59F,5.3F,-.26F,0,-.15F*side);
        }else if(type==Pattern.RAM||type==Pattern.BEAR){
            for(int s=-1;s<=1;s+=2)for(int j=0;j<4;j++){
                float x=cx+s*(2.17F+1.19F*sin(j*.78F)),y=cy+2.03F-j*1.09F;
                float z=cz+1.92F-.37F*j;
                box(j==1?SCAR:j%2==0?PLATE:HIDE,x,y,z,1.83F,2.78F,3.09F,.23F,-s*.23F,-s*(.39F-.27F*j));
            }
        }else if(type==Pattern.SHELLBACK||type==Pattern.BURROWER){
            for(int i=-2;i<=2;i++){
                float w=5.37F-Math.abs(i)*.81F;
                float y=hy+1.18F+1.47F*cos(i*.78F);
                box(HIDE,0,y,i*2.03F,w*1.86F,1.61F,2.62F,i*.24F,0,0);
                for(int s=-1;s<=1;s+=2)
                    box((i+s)%2==0?PLATE:ASH,s*w*.58F,y+.36F,i*2.04F,w,1.12F,2.26F,i*.24F,0,-s*.34F);
                box(MUSCLE,.14F*side,y+1.18F,i*2.04F,.64F,.68F,1.77F,i*.24F,0,0);
            }
        }
        neck(ny,nz,broad?1.37F:low?.89F:1.03F,yaw,pitch,tall?.14F:0,faceScale+.07F*f.jaw());
        if(type==Pattern.LEAPER||type==Pattern.BEAR)return;
        float curve=sin(time*.091F)*.33F+.19F*sin(phase)*speed;
        float x=0,y=hy+.65F,z=hz-1;
        int pieces=type==Pattern.NEWT?7:tall?5:3;
        for(int j=0;j<pieces;j++){
            float taper=(pieces-j)/(float)pieces;
            float u=x+curve*(1.47F-taper),v=y+(tall?-.76F:.19F+.26F*sin(.12F*time+j*.72F)),a=z-(tall?.98F:1.53F);
            ray(j==pieces-1?SCAR:HIDE,x,y,z,u,v,a,1.48F*taper+.51F,1.11F*taper+.48F);
            ray(tall?BLOOD:MUSCLE,x+.14F*side,y+.61F*taper,z,u,v+.66F*taper,a,.56F,.65F*taper+.27F);
            x=u;y=v;z=a;
        }
    }
    private void upright(float yaw,float pitch){
        boolean tall=type==Pattern.LONGARM;
        boolean narrow=tall||type==Pattern.REVENANT;
        boolean priest=type==Pattern.SEER,heavy=type==Pattern.TUSK;
        hy=(tall?11.2F:narrow?9.43F:7.66F)+bob-.43F*weight;
        hz=-2.27F-1.38F*age;
        cy=hy+(tall?5.12F:priest?3.51F:4.12F)-.64F*age-.81F*hit+.19F*lung;
        cz=1.21F+2.15F*reach+hit*1.36F;
        cx=.66F*side+.32F*sin(phase)*speed;
        float shoulder=narrow?2.55F:heavy?3.87F:3.16F;
        float pelvis=narrow?1.80F:2.36F;
        torso(pelvis,shoulder,narrow?3.27F:heavy?5.47F:4.13F,5,true);
        for(int s=-1;s<=1;s+=2){
            float m=s==side?1:.24F;
            float fore=shoulder+.16F+age*.34F;
            float raised=(1-m)*(2.91F+age)+1.74F*hit;
            float py=cy+.7F*m-.5F*(1-m);
            float px=cx+s*fore;
            float x=s*(fore+1.64F+m*1.14F+1.02F*reach);
            float z=cz+1.31F+.75F*age+hit*(m>.8F?-1.34F:3.13F);
            float roll=sin(phase+(s<0?0:PI))*.58F*speed;
            leg(s,false,true,s*(pelvis-.18F),hy,hz,s*(pelvis+.58F),hz+.21F+(s==side?-.9F:.87F),
                    narrow?.85F:1.12F,1.66F+.68F*reach,0);
            float radius=(narrow?.81F:1.16F)+m*.27F+.12F*weight;
            ray(MUSCLE,cx,cy,cz,px,py,cz-.28F,2.66F*radius,2.98F*radius);
            ray(HIDE,px,py+.74F,cz-1.04F,px+.34F*s,py-1.38F,cz+.76F,2.66F*radius,2.43F*radius);
            if(narrow){
                for(int j=0;j<3;j++){
                    float y=cy-1.78F+j*.89F;
                    ray(j==2?BONE:SCAR,cx+1.13F*s,y,cz-2.47F,cx+2.62F*s,y+.35F,cz-.62F,.52F,.52F);
                    ray(j==2?BONE:SCAR,cx+2.62F*s,y+.35F,cz-.62F,cx+1.16F*s,y-.41F,cz+1.97F,.39F,.54F);
                }
            }
            if(m>.9F){
                leg(s,true,true,px,py,cz-.31F,x,z,radius,-2.13F-f.grip()*.69F,PI);
            }else{
                float lift=Math.max(.63F,raised+roll+.24F*lung);
                TissueStride.Cell hand=(a,b,c,w,h,d,rx,ry,rz,col)->out.box(a,b+lift,c,w,h,d,rx,ry,rz,col);
                TissueStride.hand(hand,s,px,py-lift,cz,x-.87F*s,z+.78F+1.14F*roll,phase,.18F*plant,
                        radius,-1.96F-.83F*f.grip(),DARK,HIDE,PLATE,RED,BONE,1.27F-.83F*hit);
            }
            if(priest||heavy){
                float extension=priest?3.48F:2.56F;
                for(int j=0;j<3;j++)ray(j==2?MUSCLE:HIDE,s*(pelvis-.65F+j*.58F),hy,hz,
                        s*(pelvis+.30F+j*.51F),hy-extension+.55F*j,hz-2.66F-.55F*j+roll,.92F,1.13F);
            }
        }
        neck(cy+1.69F-.26F*hit,cz+2.36F+.71F*hit,narrow?.87F:1.13F,yaw,pitch,.07F,(narrow?.96F:1.03F)+f.jaw()*.11F);
    }
    private void spider(float yaw,float pitch){
        var axis=out.strideAxis();
        float tuck=movement.lift(),brace=movement.crouch();
        float y=Math.max(2.47F,4.32F+bob-.84F*hit+.15F*lung-.72F*brace+.38F*tuck),z=2.23F+1.3F*hit;
        yaw-=.22F*movement.turn();
        float radius=3.44F+.78F*weight;
        box(DARK,0,y,z,6.97F,4.04F,6.41F,.12F,0,0);
        ray(MUSCLE,0,y,z,0,y+1.27F,-4.07F,4.52F,3.69F);
        for(int j=0;j<5;j++){
            float p=j*.25F,m=.65F+.47F*sin(p*PI);
            float belly=y+1.17F+1.66F*p+.16F*lung,a=-1.08F-1.64F*j;
            box(j==4?MUSCLE:HIDE,0,belly,a,2*radius*m,4.66F*m,2.48F,.14F,0,0);
            for(int s=-1;s<=1;s+=2){
                box(j%2==0?PLATE:DARK,s*radius*.61F*m,belly+1.58F*m,a,3.94F*m,1.8F*m,2.48F,.19F,-.13F*s,-.4F*s);
                box(MUSCLE,s*radius*.88F*m,belly+.45F*m,a,.89F,1.08F*m,2.3F,.19F,-.08F*s,-.38F*s);
            }
            box(j==0?SCAR:RED,.23F*side,belly+2.35F*m,a,.73F,.86F,1.93F,.20F,0,0);
        }
        for(int s=-1;s<=1;s+=2){
            for(int j=0;j<4;j++){
                float offset=phase+PI*((s>0?1:0)+j);
                var step=TissueStride.step(offset,plant);
                float swing=step.lift();
                float drift=step.travel();
                float spread=1.61F*sin(j*PI/3);
                float hz=z+1.4F-1.31F*j,x=s*2.87F;
                float kx=s*(6.87F+spread+.62F*reach-.94F*tuck)+axis.x()*drift*.48F-.41F*movement.turn();
                float kz=hz+(1.47F-j)*2.13F+axis.z()*drift*.37F;
                float ky=y+2.32F+1.07F*reach+1.62F*swing+(s==side&&j==0?1.06F*age:0);
                float fx=s*(8.13F+spread+reach-1.68F*tuck+.48F*brace)+axis.x()*drift;
                float fy=.61F+swing*1.42F+tuck*1.92F;
                float fz=(1.43F-j)*4.37F+axis.z()*drift;
                float m=j==0&&s==side?1.38F:1;
                ray(MUSCLE,x,y,hz,kx,ky,kz,1.27F*m,1.17F*m);
                ray(PLATE,x,y+.61F,hz,kx,ky+.42F,kz,1.49F*m,1.02F*m);
                box(DARK,kx,ky,kz,1.65F*m,1.81F*m,1.9F*m,.34F,s*.2F,0);
                ray(PLATE,kx-s*.23F,ky+.37F,kz+.18F,kx+s*.63F,ky+1.25F+.76F*(m-1),kz-.81F,.94F*m,.77F*m);
                box(j==0?SCAR:MUSCLE,kx+.78F*s*m,ky+.14F,kz,.54F,.89F*m,1.12F*m,.41F,0,s*.26F);
                ray(HIDE,kx,ky,kz,fx,fy+.57F,fz,1.04F*m,1.18F*m);
                ray(RED,kx+.46F*s*m,ky,kz,fx+.41F*s*m,fy+2,fz,.37F,.42F);
                ray(SCAR,fx,fy+.98F,fz,fx-.28F*s,fy-.11F,fz+.19F,.62F,.57F);
                box(DARK,fx-.21F*s,fy-.31F,fz+.15F,.71F,.60F,.85F,0,0,0);
            }
        }
        float tilt=.12F+pitch*.62F,size=1.15F+.06F*f.jaw();
        float level=Math.max(y+.06F*lung,size*(3.09F+3.08F*Math.max(0,tilt)));
        ray(HIDE,0,y,z,1.14F*yaw,level,z+3.03F,3.62F,3.21F);
        out.head(1.14F*yaw,level,z+3.03F,tilt,yaw,.043F*side,size,hit);
    }
    private void vessel(float yaw,float pitch){
        boolean two=id.equals("minecraft:strider");
        hy=4.89F+bob;hz=-1.05F;cy=hy+5.05F+.31F*lung-.86F*hit;cz=1.84F+.83F*hit;
        float pulse=1+.068F*lung+.13F*hit;
        ray(DARK,0,hy,hz,0,cy,cz,4.51F,4.26F);
        ray(BLOOD,0,hy+.47F,hz+.19F,0,cy,cz-.61F,4.52F*pulse,3.82F*pulse);
        ray(MUSCLE,0,hy+.33F,hz+1.89F,0,cy-.12F,cz+1.7F,2.33F*pulse,2.32F*pulse);
        ray(RED,0,hy+.52F,hz+2.71F,0,cy,cz+2.46F,.74F*pulse,.95F*pulse);
        for(int s=-1;s<=1;s+=2){
            for(int i=0;i<5;i++){
                float t=i*.25F,r=(2.34F+1.31F*sin(t*PI))*pulse;
                float y=hy+1.31F*i,z=hz+(cz-hz)*t;
                box(i%2==0?PLATE:HIDE,s*r*.66F,y,z-1,1.18F*r,1.65F,5.22F,-.24F,.25F*s,-s*.11F);
                ray(i%2==0?PLATE:HIDE,s*r,y,z+.48F,s*(.64F+.63F*hit),y+.41F,z+2.77F,1.42F,1.12F);
                box(i==3?SCAR:ASH,s*(.79F+.57F*hit),y+.33F,z+2.81F,.53F,.61F,.86F,.21F,-.34F*s,.26F*s);
                ray(i==0?SCAR:RED,s*.9F,y,z+2.77F,s*.91F,y+.64F,z+2.52F,.24F,.29F);
            }
            box(HIDE,s*2.11F,hy,hz,3.29F,2.96F,4.31F,.33F,0,-.39F*s);
            leg(s,false,true,s*2,hy,hz-1,s*3.69F,two?-.32F:-3.51F,1.17F,1.79F,0);
            if(!two)leg(s,true,true,s*2.37F,hy+.61F,hz+1.51F,s*4.11F,3.74F,1.08F,-1.7F,PI);
        }
        box(PIT,0,cy-1.89F,cz+1.84F,1.66F*pulse,2.37F,.87F,-.49F,0,.08F*lung);
        neck(cy+2.22F,cz+1.31F,1.17F,yaw,pitch,.03F,1.28F);
    }
    // Keep host-specific landmarks on the same moving cranium as the maw.
    public static void skull(TissueStride.Cell o,Pattern type,TissueLineage f,float stage,float open){
        if(type==Pattern.NEWT||type==Pattern.BURROWER){lowSkull(o,type==Pattern.NEWT,open,0);return;}
        float bias=f.side();
        if(type==Pattern.WEB||type==Pattern.FUSE){
            boolean web=type==Pattern.WEB;
            o.box(0,0,-.12F,web?5.55F:4.8F,3.91F,4.2F,.11F,0,0,HIDE);
            o.box(0,.25F,1.65F,web?5.16F:4.01F,3.2F,1.58F,0,0,0,PIT);
            o.box(0,1.72F,.12F,web?5.31F:4.65F,1.16F,4.34F,.16F,0,0,PLATE);
            for(int s=-1;s<=1;s+=2){
                o.box(1.15F*s,.77F,2.46F,web?.64F:1.33F,web?.65F:.48F,.28F,0,0,web?0:.19F*s,EYE);
                if(!web){
                    o.box(s*1.44F,1.39F,2.12F,2.04F,.87F,1.31F,-.17F,-.26F*s,.31F*s,PLATE);
                    o.box(s*2.13F,.81F,1.27F,.71F,1.58F,2.17F,-.37F,-.12F*s,.21F*s,HIDE);
                    o.box(s*.72F,-.76F,2.79F,.42F,.98F,.52F,-.17F,0,-.04F*s,BONE);
                }
                if(web){
                    o.box(1.99F*s,.36F,2.37F,.55F,.53F,.38F,0,0,0,EYE);
                    o.box(.48F*s,1.26F,2.31F,.41F,.40F,.44F,0,0,0,EYE);
                    o.box(s*2.52F,.55F,1.42F,.42F,.48F,1.05F,.21F,0,0,EYE);
                }
                o.box(s*1.72F,-.66F,2.4F,1.26F,1.68F,1.99F,.25F,-s*.16F,.14F*s,HIDE);
                o.box(s*(1.44F+.41F*open),-1.47F,2.97F,.92F,1.65F,1.05F,-.42F,s*.17F,-.22F*s,SCAR);
                o.box(s*(1.09F+.61F*open),-2.17F,3.34F,.47F,1.08F,.62F,-.27F,0,-.59F*s,BONE);
                o.box(s*2.14F,-.49F,.33F,1.4F,1.64F,3.2F,.25F,.16F*s,s*.17F,PLATE);
            }
            o.box(0,-.83F,2.38F,1.53F,.68F+open,.55F,0,0,0,MUSCLE);
            o.box(0,-1.87F-open*.35F,1.88F,2.12F,.71F,2.7F,.31F*open,0,0,DARK);
            return;
        }
        if(type==Pattern.RAM){
            // A narrow jaw, a ragged neck ruff and horns winding behind the
            // ears make a ram identifiable even after the wool layer is gone.
            o.box(0,0,0,4.63F,4.16F,4.14F,.05F,0,0,HIDE);
            o.box(0,.47F,1.43F,4.9F,2.20F,1.91F,.18F,0,0,PIT);
            o.box(0,-.29F,2.47F,2.57F,2.21F,2.76F,.36F,0,0,PLATE);
            o.box(0,-.83F,3.83F,2.44F,1.33F,.96F,.19F,0,0,DARK);
            o.box(0,-1.48F,2.36F,2.69F,.71F,2.71F,.17F,0,0,MUSCLE);
            o.box(0,-1.94F-.31F*open,2.35F,2.62F,.88F,3.09F,.09F+.28F*open,0,0,HIDE);
            for(int s=-1;s<=1;s+=2){
                o.box(s*.62F,-.78F,4.30F,.39F,.34F,.16F,.12F,0,.32F*s,PIT);
                o.box(1.64F*s,.52F,2.39F,1.36F,.33F,.29F,.08F,0,s*.17F,EYE);
                o.box(s*2.43F,.58F,1.78F,.32F,.38F,1.16F,.02F,0,0,EYE);
                o.box(s*1.43F,1.29F,1.79F,2.43F,.96F,1.61F,.08F,.18F*s,.23F*s,ASH);
                o.box(s*1.69F,-.67F,1.52F,.95F,1.75F,1.9F,-.25F,-s*.07F,.27F*s,PLATE);
                o.box(s*1.19F,-1.4F,3.31F,.39F,.81F,.54F,-.17F,0,-s*.13F,BONE);
                float travel=s==bias?1:.80F;
                for(int i=0;i<(s==bias?9:7);i++){
                    float t=i*.64F-.5F;
                    float r=travel*(2.35F-.15F*i);
                    float girth=1.41F-.102F*i;
                    o.box(s*(2.27F+.21F*i),.68F+r*cos(t),-.55F-r*sin(t),girth,girth,
                            r*.69F+.41F,-t,s*.12F,0,i<2?SCAR:i==4?0xc49978:BONE);
                }
                for(int i=0;i<3;i++)
                    o.box(s*(1.61F+i*.38F),1.22F-i*1.01F,-2.02F-i*.23F,1.86F,2.09F,2.12F,.37F,s*.18F,-.43F*s,i==0?ASH:PLATE);
            }
            return;
        }
        TissueCranium.draw(o,type.skull,f.side(),stage,open,DARK,HIDE,PLATE,RED,BONE);
        if(type==Pattern.SEER){
            o.box(0,.05F,2.86F,1.19F,2.43F,1.27F,-.44F,0,0,SCAR);
            o.box(0,-1.06F,3.42F,1.07F,.81F,1.05F,-.42F,0,0,HIDE);
            o.box(0,1.57F,.19F,4.74F,1.42F,4.37F,.02F,0,0,HIDE);
        }
        for(int s=-1;s<=1;s+=2){
            if(type==Pattern.COURSER||type==Pattern.CAMELID){
                o.box(s*1.27F,2.31F,-1.21F,.91F,2.24F,1.04F,-.31F,.1F*s,-.19F*s,HIDE);
                o.box(s*1.4F,2.69F,-.85F,.51F,1.36F,.46F,-.31F,.1F*s,-.19F*s,MUSCLE);
                o.box(s*.87F,-.22F,3.21F,1.66F,1.38F,2.84F,.17F,0,0,HIDE);
                o.box(s*.91F,-.26F,4.63F,.64F,.41F,.23F,0,0,.18F*s,PIT);
            }else if(type==Pattern.NEWT){
                for(int j=0;j<3;j++){
                    o.box(s*(2.43F+.43F*j),1.61F-j*1.02F,-.86F-j*.44F,2.36F,.63F,.82F,.27F,.5F*s,(.68F-.43F*j)*s,MUSCLE);
                    o.box(s*(3.28F+.43F*j),2.06F-j*1.48F,-1.37F-j*.44F,1.12F,.47F,.52F,.27F,.5F*s,(.68F-.43F*j)*s,SCAR);
                }
            }else if(type==Pattern.REVENANT||type==Pattern.LONGARM){
                o.box(s*1.84F,.79F,-.23F,1.31F,2.14F,3.39F,.29F,0,s*.16F,s==bias?BONE:SCAR);
                o.box(s*1.47F,1.93F,-.54F,1.56F,.86F,2.8F,.26F,.14F*s,.23F*s,s==bias?BONE:PLATE);
            }else if(type==Pattern.BEAR)o.box(s*1.78F,1.81F,-.91F,1.58F,1.49F,1.02F,0,0,-.19F*s,PLATE);
        }
    }

    // The runner carries its spring in the pelvis and reaches forward from a
    // narrow, suspended waist. The other form walks into a broad load on one
    // shoulder. Foot anchors remain independent of the rocking rib cage.
    private void beastVariant(float yaw,float pitch,int branch){
        boolean run=branch==1;
        boolean longNeck=type==Pattern.COURSER||type==Pattern.CAMELID;
        boolean low=type==Pattern.LEAPER||type==Pattern.NEWT||type==Pattern.BURROWER||type==Pattern.SHELLBACK;
        boolean broad=type==Pattern.BEAR||type==Pattern.BRUTE||type==Pattern.BROOD;
        boolean hoof=longNeck||type==Pattern.RAM||type==Pattern.BRUTE;
        boolean frog=type==Pattern.LEAPER, newt=type==Pattern.NEWT;
        float radius=switch(type){
            case COURSER,CAMELID -> 2.59F;
            case BEAR,BROOD -> 3.86F;
            case SHELLBACK -> 4.06F;
            case NEWT -> 2.47F;
            case LEAPER -> 2.97F;
            case BRUTE -> 3.49F;
            default -> 3.12F;
        };
        float span=switch(type){
            case CAMELID,COURSER -> 9.8F;
            case LEAPER -> 5.04F;
            case BROOD -> 10.47F;
            case NEWT -> 8.88F;
            case RAM -> 7.05F;
            default -> 7.85F;
        };
        span*=run?1.10F+.11F*reach:.89F+.04F*age;
        float sway=sin(phase-.36F)*speed,beat=cos(phase*2-.64F)*speed;
        float height=longNeck?9.52F:low?4.79F:broad?7.32F:6.96F;
        float hip=radius*(frog?1.18F:run?.92F:.79F);
        float chest=radius*(run?.90F:1.13F)+(run?.14F:.50F)*weight;
        float depth=low?3.23F:longNeck?4.14F:broad?5.56F:4.54F;
        float trail=type==Pattern.BEAR?1.35F:type==Pattern.BROOD?.88F:frog?-.55F:0;
        hx=(newt?-.72F:-.25F)*sway;
        hz=-.54F*span;
        hy=Math.max(4.08F,height+(run?low?.51F:1.07F:low?-.46F:-1.14F)+bob-.27F*weight+.23F*hit);
        cx=(run?.25F:.52F)*side+(newt?.63F:run?.26F:.44F)*sway;
        cz=.46F*span+hit*(run?1.30F:.69F);
        cy=Math.max(4.24F,height+trail+(run?low?-.20F:-.62F:low?1.09F:2.04F)
                +.72F*bob+.23F*lung-(run?.83F:1.27F)*hit+(run?.20F:-.11F)*beat);
        if(run)bvSpring(hip,chest,depth,sway);
        else bvMantle(hip,chest,depth,sway);
        for(int s=-1;s<=1;s+=2){
            float heavy=s==side?1:.33F;
            float hipX=hx+s*(hip-.24F),shoulderX=cx+s*(chest-.23F);
            float rearMass=(low?.87F:longNeck?.93F:broad?1.16F:1.01F)+(frog?.27F:run?.13F:0);
            float frontMass=(low?.87F:broad?1.16F:.99F)+(run?.045F:.18F)+heavy*(.07F+.12F*weight);
            float planted=cy+.18F*s*sway-(run?.13F:.37F)*heavy;
            float step=type==Pattern.CAMELID?.53F:run?PI:1.57F;
            float width=low?1.39F:run?.49F:.83F;
            float rearZ=hz-(frog?1.88F:run?1.59F:.38F);
            float frontZ=.46F*span+(run?2.52F:1.11F)+heavy*(.46F+.54F*reach);
            box(HIDE,hipX,hy-.38F,hz,2.28F*rearMass,3.32F*rearMass,3.12F*rearMass,-.34F,0,s*.19F);
            ray(run?MUSCLE:PLATE,hipX+s*.69F,hy-1.57F,hz+.87F,hipX+s*.64F,hy+1.16F,hz-1.53F,
                    1.36F*rearMass,1.43F*rearMass);
            ray(DARK,shoulderX,planted-.85F,cz+.63F,shoulderX,cy+1.33F,cz-1.04F,
                    2.11F*frontMass,2.44F*frontMass);
            leg(s,false,!hoof&&!broad,hipX,hy,hz,s*(hip+width),rearZ,rearMass,
                    frog?2.90F:run?2.12F+.57F*reach:1.22F,0);
            leg(s,true,!longNeck||run,shoulderX,planted,cz,s*(chest+width+(run?.21F:heavy*.94F)),
                    frontZ,frontMass,run?-2.1F-.63F*f.grip():-1.25F-.34F*weight,step);
            if(type==Pattern.BROOD){
                float mid=(hy+cy)*.5F;
                ray(HIDE,0,mid,0,s*hip,mid-.31F,0,2.78F,2.51F);
                leg(s,true,false,s*hip,mid-.31F,0,s*(hip+1.2F),.38F,1.20F,-.92F,run?1.46F:PI);
            }
        }
        float lift=type==Pattern.CAMELID?5.19F:longNeck?3.31F:frog?.47F:low?.18F:type==Pattern.BEAR?-.88F:.49F;
        float size=(low?.83F:longNeck?1:broad?1.13F:1.02F)+.054F*f.jaw()+(run?0:.06F);
        float ny=Math.max(size*(3.67F+1.54F*Math.max(0,pitch)+1.12F*hit),
                cy+lift+(run?.47F:low?-.7F:-1.38F)-.52F*hit+.13F*lung);
        float nz=cz+(longNeck?4.61F:low?3.04F:3.58F)+(run?1.06F:.21F)+.76F*hit;
        bvLandmarks(run,hip,chest,ny,nz);
        neck(ny,nz,(low?.82F:broad?1.15F:.98F)*(run?1:1.22F),yaw,pitch,longNeck?.115F:0,size);
        if(!frog&&type!=Pattern.BEAR&&type!=Pattern.BROOD)bvTail(run,longNeck,newt);
    }

    // Bowed spine and exposed longitudinal flexors. The shoulder winds back
    // on the planted side and the lower attachment follows the front joint.
    private void bvSpring(float hip,float chest,float d,float sway){
        float rise=.62F+.36F*reach+.21F*speed;
        float x=hx,y=hy,z=hz;
        box(HIDE,hx,hy,hz,hip*2.02F,d*.81F,4.07F,.12F,0,.12F*sway);
        box(DARK,cx,cy,cz,chest*1.96F,.88F*d,4.31F,.12F,0,-.11F*sway);
        for(int i=1;i<=5;i++){
            float t=.2F*i,arc=sin(PI*t);
            float u=hx+(cx-hx)*t+.24F*sway*arc,v=hy+(cy-hy)*t+rise*arc,q=hz+(cz-hz)*t;
            float w=(hip+(chest-hip)*t)*(1-.34F*arc);
            ray(MUSCLE,x,y,z,u,v,q,1.70F*w,.65F*d);
            ray(i==1?SCAR:HIDE,x,y+.30F*d,z,u,v+.30F*d,q,1.38F*w,1.40F);
            for(int s=-1;s<=1;s+=2){
                float shoulder=u+s*w;
                ray(i==3?BLOOD:PLATE,u+s*.41F*w,v+.31F*d,q,shoulder,v-.61F,q-.61F,1.22F,.96F);
                ray(i==4?SCAR:RED,x+.73F*s*w,y-.57F,z,shoulder,v-.66F,q,.65F,.62F);
            }
            x=u;y=v;z=q;
        }
        for(int s=-1;s<=1;s+=2){
            float height=(s==side?1.87F:1.17F)+.78F*age;
            float x0=cx+s*(chest+.11F),top=cy+height+.21F*s*sway;
            ray(HIDE,x0,cy-.61F,cz+1.05F,x0+.49F*s,top,cz-2.67F,1.93F,2.14F);
            ray(s==side?SCAR:PLATE,x0+.52F*s,cy+.23F,cz+.32F,x0+.79F*s,top+.45F,cz-2.85F,1.28F,1.61F);
            ray(MUSCLE,x0,cy-.69F,cz+1.21F,cx+s*.58F,cy-.27F*d,cz+2.23F,1.15F,1.37F);
        }
    }

    // The shoulder mantle is built around a thick, shortened sternum.
    // The two articulated folds spread apart as the chest contracts.
    private void bvMantle(float hip,float chest,float d,float sway){
        float slope=-(float)Math.atan2(cy-hy,cz-hz);
        box(HIDE,hx,hy,hz,2.08F*hip,d*.95F,4.76F,-.08F,0,-.12F*sway);
        ray(BLOOD,hx,hy,hz,cx,cy,cz,1.94F*hip,.88F*d);
        box(DARK,cx,cy,cz,1.9F*chest,1.06F*d,5.18F,slope*.42F,0,.08F*side);
        for(int i=0;i<4;i++){
            float t=(i+.46F)*.25F,w=hip+(chest-hip)*t;
            float x=hx+(cx-hx)*t,y=hy+(cy-hy)*t,z=hz+(cz-hz)*t;
            box(i==1?HIDE:PLATE,x,y+.32F*d,z-.33F,1.69F*w,1.94F+.84F*weight,3.33F,slope+.36F,0,-.08F*sway);
            for(int s=-1;s<=1;s+=2)
                box(i==2?MUSCLE:HIDE,x+s*.78F*w,y+.39F,z,.89F*w,.79F*d,3.14F,slope+.28F,-.13F*s,-.48F*s);
        }
        for(int s=-1;s<=1;s+=2){
            float heavy=s==side?1:.35F;
            float crest=heavy*(1.24F+1.31F*weight);
            float crown=cy+.26F*d+crest-.33F*s*sway;
            float x=cx+s*(chest+.19F+heavy*.37F);
            ray(MUSCLE,x,cy-.77F,cz+1.52F,x,crown,cz-1.29F,2.23F,2.82F);
            ray(HIDE,x+s*.57F,cy-.37F,cz+1.91F,x+s*.71F,crown+.12F,cz-1.32F,1.97F+heavy*.49F,2.74F);
            ray(PLATE,x+s*.52F,crown-.76F,cz-1.04F,x-s*1.43F,crown-.27F,cz-2.71F,2.42F,1.96F);
            ray(s==side?ASH:PLATE,x+s*.78F,cy+.37F,cz+2.10F,x+s*.91F,crown+.49F,cz-1.02F,1.45F,1.47F);
            float split=.54F+.34F*hit+.14F*lung;
            ray(HIDE,x,cy-.49F,cz+1.33F,cx+s*split,cy-1.51F,cz+2.72F,1.68F,1.82F);
            ray(RED,cx+s*.82F*chest,cy-.62F,cz+2.18F,cx+s*split,cy-1.55F,cz+3.33F,.71F,.64F);
        }
        box(PIT,cx,cy-1,cz+2.71F,2.74F,2.42F,1.24F,.26F,0,.12F*side);
        box(MUSCLE,cx,cy-1,cz+3.18F,1.19F+.33F*hit,1.86F+.17F*lung,.58F,.19F,0,0);
    }

    private void bvLandmarks(boolean run,float hip,float chest,float ny,float nz){
        float mid=(hy+cy)*.5F;
        switch(type){
            case COURSER,CAMELID -> {
                for(int i=0;i<4;i++){
                    float t=(i+.44F)/4;
                    float y=cy+(ny-cy)*t+1.81F+.39F*sin(PI*t);
                    float z=cz+(nz-cz)*t-.84F;
                    box(i%2==0?PLATE:MUSCLE,cx,y,z,1.66F,2.68F,2.14F,-.57F,0,.09F*side);
                    box(i%2==0?ASH:HIDE,cx,y+.75F,z-.71F,1.22F,1.68F,2.38F,.06F,0,.14F*side);
                }
                if(type==Pattern.CAMELID){
                    for(int i=0;i<2;i++){
                        float t=i*.38F+.18F;
                        float y=hy+(cy-hy)*t+2.53F,z=hz+(cz-hz)*t;
                        box(HIDE,0,y,z,5.26F,4.31F-i*.78F,4.25F,-.14F,0,.14F*side);
                        box(PLATE,0,y+1.47F,z-.52F,3.71F,2.49F-i*.41F,3.18F,.23F,0,.11F*side);
                    }
                }
            }
            case SHELLBACK,BURROWER -> {
                boolean roof=type==Pattern.SHELLBACK;
                for(int j=0;j<5;j++){
                    float t=(j+.5F)*.2F,m=sin(t*PI);
                    float w=(roof?4.07F:2.83F)+(roof?1.51F:1.09F)*m;
                    float y=hy+(cy-hy)*t+1.17F+m*(roof?.91F:1.71F);
                    float z=hz+(cz-hz)*t;
                    box(j%2==0?HIDE:DARK,0,y,z,1.93F*w,2.36F,3.24F,.56F*(t-.52F),0,0);
                    for(int s=-1;s<=1;s+=2)
                        box(j==2?ASH:PLATE,s*w*.66F,y+.55F,z,1.03F*w,1.41F,2.64F,
                                .56F*(t-.49F),0,-s*(roof?.24F:.62F));
                }
            }
            case RAM,BEAR -> {
                boolean fleece=type==Pattern.RAM;
                for(int s=-1;s<=1;s+=2)for(int i=0;i<3;i++){
                    float x=cx+s*(.57F*chest+.88F*sin(i*.89F));
                    box(fleece&&i!=1?ASH:HIDE,x,cy+1.67F-i*1.12F,cz+1.66F-.51F*i,
                            2.92F,3.21F,3.19F,.32F,-.22F*s,-s*(.42F-.23F*i));
                }
                if(!fleece)box(PLATE,cx,cy+2.02F,cz-1,5.71F,3.85F,5.08F,.38F,0,.13F*side);
            }
            case BROOD -> {
                for(int i=0;i<3;i++){
                    float t=i*.29F+.2F;
                    box(i==0?SCAR:PLATE,0,hy+(cy-hy)*t+2.32F,hz+(cz-hz)*t,
                            6.94F,2.77F,4.91F,.19F,0,-.14F*side);
                }
            }
            case LEAPER -> {
                for(int s=-1;s<=1;s+=2){
                    float x=hx+s*(hip+.27F);
                    ray(PLATE,x,hy+.41F,hz-1.17F,x+s*.53F,hy-1.01F,hz+2.44F,2.51F,2.42F);
                    box(MUSCLE,cx+s*.84F,cy-.91F,cz+1.51F,2.27F,1.96F+.31F*lung,2.74F,.14F,0,.19F*s);
                }
            }
            case NEWT -> ray(SCAR,hx,hy+1.54F,hz,cx,cy+1.43F,cz,.92F,2.43F);
            case BRUTE -> {
                for(int s=-1;s<=1;s+=2)
                    ray(run?SCAR:DARK,cx+s*1.29F,cy+1.94F,cz+.66F,s*1.08F,mid+2.18F,hz+.54F,1.76F,2.62F);
            }
            default -> { }
        }
    }

    private void bvTail(boolean run,boolean longNeck,boolean newt){
        int length=newt?6:longNeck?5:run?4:3;
        float x=hx,y=hy+.17F,z=hz-.94F;
        for(int i=0;i<length;i++){
            float taper=1-i/(float)length;
            float swing=sin(time*.122F-.67F*i)+.56F*speed*sin(phase-.63F*i);
            float a=x+swing*(newt?1.03F:.59F);
            float b=y+(longNeck?-.99F:newt?.09F:run?.38F:.01F)+.18F*sin(time*.17F-.54F*i);
            float c=z-(newt?1.57F:longNeck?.89F:run?1.34F:1.16F);
            float h=.72F+(newt?2.32F:1.16F)*taper;
            ray(longNeck?DARK:HIDE,x,y,z,a,b,c,.57F+taper*(newt?.88F:1.41F),h);
            ray(newt?SCAR:MUSCLE,x,y+.39F*h,z,a,b+.40F*h,c,.46F,.51F+.41F*taper);
            x=a;y=b;z=c;
        }
    }
    public static void beastSkull(TissueStride.Cell o,Pattern type,TissueLineage f,float stage,float open,int branch){
        if(type==Pattern.NEWT||type==Pattern.BURROWER){lowSkull(o,type==Pattern.NEWT,open,branch);return;}
        if(branch==0){skull(o,type,f,stage,open);return;}
        boolean run=branch==1,horse=type==Pattern.COURSER,camel=type==Pattern.CAMELID;
        boolean bear=type==Pattern.BEAR,turtle=type==Pattern.SHELLBACK,ram=type==Pattern.RAM;
        boolean frog=type==Pattern.LEAPER,newt=type==Pattern.NEWT,brood=type==Pattern.BROOD;
        boolean flat=frog||newt,burrow=type==Pattern.BURROWER;
        int chalk=0xd3cbd0,slate=0x65787b,crest=run?MUSCLE:PLATE;
        float w=(bear?2.78F:flat||brood?2.89F:horse?1.59F:camel?1.87F:burrow?1.75F:2.23F)+(run?0:.29F);
        float h=flat?1.13F:turtle?1.44F:horse?2.09F:1.78F;
        float gape=Math.min(1,open);
        o.box(0,0,-.23F,2*w,2*h,4.12F,0,0,0,bear?ASH:HIDE);
        o.box(0,h*.74F,-.47F,w*1.71F,run?.99F:1.53F,4.11F,.07F,0,0,run?PLATE:turtle?slate:ASH);
        if(horse||camel){
            // Long nasal bridge, flared muzzle and the mane flowing down the neck.
            float nose=horse?(run?5.03F:4.23F):3.43F;
            o.box(0,.26F,nose*.51F,horse?2.31F:2.62F,2.41F,nose,.37F,0,0,run?HIDE:PLATE);
            o.box(0,1.33F,nose*.48F,run?.53F:1.45F,.57F,nose+.19F,.38F,0,0,run?RED:chalk);
            o.box(0,-1.51F-.26F*gape,nose*.57F,2.31F,1.12F,nose,.18F+.14F*gape,0,0,DARK);
            if(horse)for(int i=0;i<4;i++){
                float y=1.86F-i*(run?.74F:.56F),z=-1.12F-i*1.14F;
                o.box(0,y,z,run?1.17F:2.08F,run?3.36F:2.62F,2.09F,-.38F,0,0,i%2==0?crest:DARK);
                o.box(0,y+(run?1.47F:1.19F),z-.64F,run?.85F:1.61F,.72F,1.77F,-.41F,0,0,run?RED:ASH);
            }
            for(int s=-1;s<=1;s+=2){
                o.box(s*.78F,-.68F,nose,camel?1.69F:1.52F,camel?2.22F:1.68F,1.79F,.13F,s*.11F,0,camel?ASH:PLATE);
                o.box(s*.94F,-.61F,nose+.78F,.66F,.85F,.51F,.2F,s*.3F,0,PIT);
                o.box(s*(w-.37F),h+.66F,-.28F,.82F,camel?1.65F:2.45F,1.03F,-.24F,0,-s*(camel?.74F:.31F),DARK);
                o.box(s*(w-.29F),h+.75F,.12F,.46F,camel?.85F:1.47F,.44F,-.24F,0,-s*(camel?.74F:.31F),MUSCLE);
                if(camel) o.box(s*w,-.13F,-.36F,run?.79F:1.32F,run?3.48F:2.65F,2.63F,-.38F,0,.28F*s,crest);
            }
        }else if(flat){
            float lip=run?2.81F:3.37F;
            o.box(0,.11F,1.78F,w*2,.97F,2.08F,0,0,0,newt?MUSCLE:PLATE);
            o.box(0,-.51F,1.67F,w*1.93F,.48F+gape,2.09F,0,0,0,PIT);
            o.box(0,-.88F-.33F*gape,1.38F,w*1.98F,.73F,lip,.13F*gape,0,0,run?ASH:slate);
            if(frog) o.box(0,-1.07F,.07F,run?3.46F:4.8F,1.15F+gape*.52F,3.39F,0,0,0,MUSCLE);
        }else if(turtle||burrow){
            if(turtle){
                o.box(0,.36F,1.85F,run?3.07F:4.08F,1.64F,2.02F,.21F,0,0,slate);
                o.box(0,.04F,2.98F,run?2.19F:3.18F,1.13F,1.44F,.38F,0,0,chalk);
                o.box(0,-.57F,3.42F,run?1.02F:2.01F,1.42F,.89F,-.26F,0,0,ASH);
                o.box(0,-1-.25F*gape,1.75F,2.63F,.81F,2.81F,.19F*gape,0,0,PLATE);
            }else{
                for(int i=0;i<3;i++)o.box(0,.25F-i*.37F,1.71F+i*.98F,2.92F-i*.72F,2.1F-i*.39F,1.64F,.31F,0,0,i==2?PIT:i==1?ASH:PLATE);
            }
        }else{
            float snout=bear?2.01F:ram?2.69F:brood?3.08F:3.32F;
            float bite=bear?3.49F:ram?2.48F:brood?5.36F:3.62F;
            o.box(0,-.16F,snout*.69F,bite,2.08F,snout+.44F,ram?.26F:.09F,0,0,bear?chalk:run?PLATE:HIDE);
            o.box(0,-1.26F-.26F*gape,snout*.64F,bite*.89F,.97F,snout+.41F,.13F+.22F*gape,0,0,DARK);
            o.box(0,ram?-.42F:.15F,snout*1.19F+.2F,bite*(bear?.57F:ram?.78F:1),bear?1.08F:1.52F,.94F,.08F,0,0,bear||ram?PIT:brood?0xbb4653:MUSCLE);
            if(ram)o.box(0,1.22F,1.68F,run?1.11F:2.87F,1.38F,3.54F,.56F,0,0,run?ASH:chalk);
            if(!ram&&!bear)for(int s=-1;s<=1;s+=2)o.box(s*bite*.23F,.26F,snout*1.19F+.68F,.68F,.98F,.38F,0,0,0,PIT);
        }
        for(int s=-1;s<=1;s+=2){
            float ex=w-(horse||camel||ram?.2F:.63F),ey=frog?1.54F:newt?.6F:.62F;
            float ez=flat?2.03F:1.76F;
            o.box(s*ex,ey,ez-.29F,bear?1.93F:1.48F,bear||frog?1.89F:1.11F,1.51F,0,.17F*s,s*.21F,PIT);
            o.box(s*(ex+.1F),ey,ez+.46F,frog?.84F:1.14F,frog?.94F:.5F,.43F,0,s*.23F,s*.14F,EYE);
            o.box(s*ex,ey+(frog?.96F:.62F),ez-1,run?1.27F:1.78F,run?.59F:1.03F,3.26F,run?.1F:.06F,.09F*s,s*.19F,run?HIDE:PLATE);
            if(ram){
                float length=s==f.side()?1:.66F;
                if(run){
                    bvHorn(o,s*1.37F,1.41F,.18F,s*2.91F,2.96F,-.93F,1.21F,PLATE);
                    bvHorn(o,s*2.91F,2.96F,-.93F,s*3.93F,3.36F,-3.27F,.99F,ASH);
                    bvHorn(o,s*3.93F,3.36F,-3.27F,s*4.28F,3.36F+length,-3.27F-2.44F*length,.66F,chalk);
                }else{
                    bvHorn(o,s*1.29F,1.37F,-.49F,s*3.55F,1.99F,-.47F,1.57F,PLATE);
                    bvHorn(o,s*3.55F,1.99F,-.47F,s*3.89F,1.13F,2.04F,1.38F,ASH);
                    bvHorn(o,s*3.89F,1.13F,2.04F,s*3.07F,-.85F,3.07F,1.27F,PLATE);
                    bvHorn(o,s*3.07F,-.85F,3.07F,s*(3.07F-length*1.99F),-.38F,4.03F,.95F,chalk);
                }
            }else if(bear){
                o.box(s*(w-.4F),1.94F,-.46F,1.74F,1.69F,1.24F,0,0,s*.29F,DARK);
                o.box(s*(w-.4F),1.92F,-.43F,1.61F,1.55F,1.39F,0,0,-s*.4F,PIT);
                o.box(s*(w-.39F),1.95F,.11F,.91F,.92F,.59F,0,0,s*.24F,PLATE);
                o.box(s*w,-.37F,-.38F,run?1.15F:2.13F,2.62F,3.48F,.22F,-s*.21F,s*.3F,run?PLATE:chalk);
                o.box(s*1.41F,-.94F,2.31F,.57F,run?2.28F:1.63F,.74F,.08F,0,-s*.16F,BONE);
            }else if(newt){
                for(int i=-1;i<=1;i++){
                    float a=run?1.83F:1.42F,b=run?1.45F:1.16F;
                    bvHorn(o,s*(w-.19F),i*.49F,-.52F,s*(w+a),i*b,-1.51F,run?.63F:1.07F,MUSCLE);
                    bvHorn(o,s*(w+a),i*b,-1.51F,s*(w+a+.88F),i*b+.39F,-2.62F,run?.48F:.86F,RED);
                }
            }else if(burrow){
                o.box(s*w,1.56F,-.19F,1.39F,run?2.68F:1.96F,1.16F,-.28F,0,-s*.44F,DARK);
                o.box(s*w,.07F,-.68F,run?.72F:1.61F,3.32F,2.71F,.31F,0,s*.19F,ASH);
            }else if(frog||turtle){
                o.box(s*w,.04F,-.72F,run?.73F:1.58F,1.89F,run?3.46F:4.57F,.25F,-s*.26F,-s*.14F,turtle?slate:MUSCLE);
            }else if(brood||type==Pattern.BRUTE){
                float a=brood?2.76F:2.14F;
                bvHorn(o,s*(a-.75F),-.74F,1.54F,s*(a+.56F),-.86F,3.12F,1.26F,MUSCLE);
                bvHorn(o,s*(a+.56F),-.86F,3.12F,s*(a+(run?1.49F:.57F)),run?.62F:1.97F,run?4.42F:3.71F,.88F,brood?ASH:BONE);
                o.box(s*w,.65F,-.49F,brood?1.76F:1.13F,run?2.28F:3.59F,3.36F,.49F,0,-s*.34F,brood?0x585b51:crest);
            }
        }
    }

    private static void bvHorn(TissueStride.Cell o,float x,float y,float z,float a,float b,float c,float w,int color){
        float u=a-x,v=b-y,q=c-z,flat=(float)Math.sqrt(u*u+q*q);
        o.box((x+a)*.5F,(y+b)*.5F,(z+c)*.5F,w,w,(float)Math.sqrt(flat*flat+v*v)+.24F,
                -(float)Math.atan2(v,flat),(float)Math.atan2(u,q),0,color);
    }
    // Upright lineages share two weight transfers. A high girdle frees both
    // hands; a low, forward girdle walks on the opposite palm and heel.
    private void uprightVariant(float yaw,float pitch,int branch){
        boolean low=branch==2;
        boolean longarm=type==Pattern.LONGARM,bones=type==Pattern.REVENANT;
        boolean tusk=type==Pattern.TUSK,seer=type==Pattern.SEER,ice=type==Pattern.RIME;
        boolean giant=id.equals("minecraft:iron_golem")||id.equals("minecraft:warden");
        boolean brute=giant||id.equals("minecraft:piglin_brute");
        boolean thin=longarm||bones;
        int rim=uprightRim();
        float span=longarm?2.18F:bones?2.52F:giant?4.52F:tusk?3.72F:seer?3.07F:ice?3.42F:2.98F;
        if(seer||bones)span+=switch(id){
            case "minecraft:wither_skeleton","minecraft:vindicator" -> .83F;
            case "minecraft:pillager","minecraft:bogged" -> .51F;
            case "minecraft:illusioner","minecraft:witch" -> -.35F;
            default -> 0;
        };
        float pelvis=(thin?1.64F:brute?2.98F:tusk||ice?2.62F:2.11F)+.19F*weight;
        float shoulder=span+(low?1.05F:.14F)+weight*.32F;
        float sway=sin(phase-.30F)*speed,twist=cos(phase-.34F)*speed;
        float rise=longarm?3.34F:bones?1.52F:tusk?-.62F:ice?-1.16F:0;
        rise+=switch(id){
            case "minecraft:wither_skeleton","minecraft:illusioner" -> .96F;
            case "minecraft:bogged","minecraft:pillager" -> -.62F;
            default -> 0;
        };
        hx=sway*(low?.20F:.42F);
        hz=low?-3.31F-1.03F*reach:-.92F-.48F*weight;
        hy=(low?6.04F+.58F*rise:8.36F+rise)+(low?.67F:1)*bob-.42F*weight-.39F*hit;
        cx=-.25F*sway+(low?.13F:.34F)*side+.28F*side*hit;
        cy=hy+(low?2.39F+.81F*weight:5.55F+.32F*rise)+(seer?.48F:0)+.16F*lung
                -.74F*hit+.18F*speed*sin(2*phase-.84F);
        cz=(low?2.36F+1.54F*age:.61F+.64F*age)+(low?1.38F:1.18F)*hit;
        float depth=(thin?2.72F:giant?5.32F:tusk?4.74F:4.03F)+(low?.94F:.04F)+.35F*weight;
        // The pelvis, spine and sternum meet on a single curved centre line.
        box(HIDE,hx,hy,hz,2*pelvis,2.46F+.6F*weight,depth*.78F,.12F,.11F*twist,-.10F*sway);
        ray(MUSCLE,hx,hy,hz,cx,cy,cz,pelvis*1.52F,depth*.64F);
        ray(DARK,hx,hy+.38F,hz-.59F,cx,cy+.49F,cz-.74F,pelvis*1.59F,depth*.65F);
        float tilt=low?-.31F:-.14F;
        box(low?HIDE:DARK,cx,cy,cz,1.83F*shoulder,low?depth:4.25F,low?5.57F:depth,tilt,-.11F*twist,.06F*sway);
        if(low){
            // One continuous mantle steps down the spine into the lumbar hinge.
            ray(PLATE,hx,hy+1.03F,hz,cx,cy+.56F*depth,cz-.85F,pelvis*1.72F,1.56F+weight);
            ray(rim,hx,hy+1.81F,hz,cx,cy+.56F*depth+.84F,cz-.85F,.93F,1.01F);
            box(BLOOD,cx,cy-.31F*depth,cz+2.09F,shoulder*1.19F,1.87F,1.92F,tilt,0,0);
        }else{
            // A vertical fissure stays visible between the paired rib leaves.
            box(MUSCLE,cx,cy-.79F,cz+.43F*depth,shoulder*.98F,3.57F,1.16F,-.18F,0,0);
            box(RED,cx,cy-.73F,cz+.57F*depth,.52F+.08F*lung,2.67F,1.04F,-.18F,0,0);
        }
        for(int s=-1;s<=1;s+=2){
            float lead=s==side?1:0;
            float px=cx+s*shoulder,py=cy+.34F+lead*.42F-s*.34F*sway;
            float pz=cz-s*twist*.46F-.42F;
            float m=(thin?.83F:brute?1.36F:tusk?1.23F:1)+weight*.12F;
            leg(s,false,!tusk,hx+s*(pelvis-.29F),hy,hz,s*(pelvis+(low?.96F:.19F)),
                    hz+(low?-.62F:.89F)+(.5F-lead)*.78F,m,(low?2.15F:1.31F)+.33F*reach,0);
            ray(HIDE,cx,cy,cz,px,py,pz,2.7F*m,2.45F*m);
            if(low){
                float shell=1.92F+.65F*m+.43F*lead;
                ray(PLATE,cx+s*shoulder*.46F,cy+.31F*depth,cz-2.35F,
                        px,py+.5F,pz+.69F,shell,shell);
                box(rim,px+s*.61F,py+.81F,pz+.18F,shell*.78F,1.48F,shell*1.37F,
                        .23F,.24F*s,-.21F*s);
                // Palm targets stay in sole space even during an attack lunge.
                float spread=shoulder+1.24F+.62F*lead+.57F*f.grip();
                leg(s,true,true,px,py,pz,s*spread,3.38F+1.41F*age+(lead-.5F)*1.42F,
                        m+.19F+.11F*lead,-2.32F-.54F*f.grip(),PI);
            }else{
                float width=(brute?3.31F:thin?1.88F:2.44F)+.42F*lead;
                box(PLATE,px,py,pz,width,2.42F*m,3.15F*m,.14F,-.13F*s,-.15F*s);
                box(rim,px+.14F*s,py+.96F*m,pz-.22F,width+.18F,1.05F,2.96F*m,.05F,0,-.18F*s);
                uprightSwing(s,px,py,pz,m,lead,rim);
            }
            if(bones||seer)uprightScapula(s,px,py,pz,rim);
            if(bones){
                // Open windows in the costal arch, with the ends tied to the same spine.
                for(int j=0;j<3;j++){
                    float u=.32F+j*.21F,x=hx+(cx-hx)*u,y=hy+(cy-hy)*u,z=hz+(cz-hz)*u;
                    float dx=s*(pelvis+.62F+u*.53F),dy=low?1.88F:.41F,dz=low?-.37F:-1.72F;
                    ray(rim,x,y+dy,z+dz,x+dx,y,z,.67F,.71F);
                    ray(rim,x+dx,y,z,x+dx*.49F,y-dy,z-dz,.63F,.56F);
                }
            }else if(seer){
                // Two heavy coat lobes trail the supporting hip without enclosing the feet.
                ray(HIDE,cx+s*shoulder*.61F,cy,cz-1.11F,hx+s*pelvis,hy,hz-1.08F,2.23F,2.07F);
                ray(rim,hx+s*pelvis,hy,hz-1.06F,hx+s*(pelvis+.56F),hy-2.62F,
                        hz-3.16F+.52F*s*twist,2.57F,1.15F);
            }else if(tusk||giant){
                box(lead>0?rim:PLATE,px,py-.45F,pz+1.42F*m,2.18F*m,2.06F*m,1.02F,.18F,-.18F*s,-.17F*s);
                box(MUSCLE,px,py-.58F,pz+1.42F*m+.49F,.79F,1.51F,.33F,.18F,-.18F*s,-.17F*s);
            }else if(longarm){
                ray(rim,px,py-.14F,pz+.64F,cx+s*.56F,cy-1.43F,cz+depth*.48F,.61F,.54F);
            }else{
                box(ice?rim:PLATE,cx+s*.47F*shoulder,cy-.37F,cz+.46F*depth,
                        .71F*shoulder,2.98F,1.37F,-.18F,.11F*s,-.22F*s);
            }
        }
        float scale=(longarm?.89F:tusk||seer?1.06F:ice?1.14F:.98F)+.068F*f.jaw();
        neck(cy+(low?1.05F:seer?3.5F:2.94F)-.29F*hit,cz+(low?3.64F:1.47F)+.65F*hit,
                thin?.76F:brute?1.27F:1.00F,yaw,pitch,low?.02F:.06F,scale);
    }

    private int uprightRim(){
        return switch(id){
            case "minecraft:bogged" -> 0x98bf55;
            case "minecraft:stray" -> 0x9addeb;
            case "minecraft:wither_skeleton" -> 0x746781;
            case "minecraft:enderman" -> 0xa565c8;
            case "minecraft:witch" -> 0xbe74cc;
            case "minecraft:vindicator" -> 0x8fb0b2;
            case "minecraft:pillager" -> 0xc7594a;
            case "minecraft:wandering_trader" -> 0x537fde;
            case "minecraft:illusioner" -> 0x58ccd6;
            case "minecraft:piglin_brute","minecraft:evoker" -> 0xeab65b;
            case "minecraft:piglin" -> 0xda8b6c;
            case "minecraft:zombified_piglin" -> 0x89a268;
            case "minecraft:warden" -> 0x47b6b2;
            default -> type==Pattern.RIME?0xb8d9df:type==Pattern.STALKER?SCAR:BONE;
        };
    }

    // Two rigid arm links swing opposite the same-side foot. The hand
    // curls under the wrist on recovery and reaches out with the strike.
    private void uprightSwing(int s,float x,float y,float z,float m,float lead,int rim){
        boolean tall=type==Pattern.LONGARM,seer=type==Pattern.SEER;
        float swing=-s*cos(phase-.36F)*speed;
        float punch=hit*(.32F+.68F*lead);
        float upper=tall?6.76F:seer?3.8F:type==Pattern.TUSK||type==Pattern.RIME?3.6F:4.56F;
        float lower=(tall?6.31F:seer?3.54F:4.03F)+.39F*reach;
        float a=-.18F+.32F*swing+.85F*punch+.04F*lung;
        float b=(seer?1.37F:tall?.24F:.62F)+.20F*lead+.23F*swing+.77F*punch;
        float ex=x+s*(.77F+.28F*lead),ey=y-upper*cos(a),ez=z+upper*sin(a);
        float wx=ex+s*(seer?-1.52F:.26F),wy=ey-lower*cos(b),wz=ez+lower*sin(b);
        float thick=m*(1+.15F*lead);
        ray(HIDE,x,y,z,ex,ey,ez,1.57F*m,1.64F*m);
        box(DARK,ex,ey,ez,1.76F*thick,1.73F*thick,1.78F*thick,.17F,0,0);
        ray(MUSCLE,ex,ey,ez,wx,wy,wz,1.64F*thick,1.51F*thick);
        ray(PLATE,ex+s*.63F*thick,ey,ez,wx+s*.48F*thick,wy,wz,1.19F*thick,1.74F*thick);
        box(rim,ex+s*1.04F*thick,ey,ez,.61F*thick,1.28F*thick,1.47F*thick,.16F,0,0);
        float curl=.14F+.49F*b+.42F*punch;
        box(DARK,wx,wy,wz,2.18F*thick,1.78F*thick,1.58F*thick,-curl,0,0);
        for(int digit=-1;digit<=1;digit+=2){
            float length=(digit==1?2.05F:1.58F)*thick;
            float dx=wx+digit*s*.55F*thick;
            ray(HIDE,dx,wy,wz,dx,wy-length*cos(curl),wz+length*sin(curl),.89F*thick,.96F*thick);
            box(digit==1?rim:SCAR,dx,wy-length*cos(curl),wz+length*sin(curl),
                    .73F*thick,.84F*thick,.87F*thick,-curl+.29F,0,0);
        }
    }
    // Growth starts inside the scapula, so it follows the loaded arm.
    private void uprightScapula(int s,float x,float y,float z,int rim){
        float lift=.13F*lung-.21F*hit;
        switch(id){
            case "minecraft:witch" -> {
                float swell=(s==side?3.22F:2.35F)+lift;
                box(0x74417f,x,y+.95F,z-1.38F,swell,swell+.61F,swell,-.34F,.16F*s,0);
                box(rim,x+s*swell*.35F,y+1.5F,z-1.44F,swell*.46F,swell*.71F,swell*.69F,-.34F,0,-.29F*s);
            }
            case "minecraft:wandering_trader" -> {
                ray(rim,x-.69F*s,y+.43F,z-.48F,x+1.02F*s,y-1.69F,z-4.1F,2.26F,2.87F);
                box(0xd9934e,x+.62F*s,y-.5F,z-3.31F,1.86F,2.21F,2.52F,-.54F,-.17F*s,.22F*s);
            }
            case "minecraft:evoker","minecraft:illusioner" -> {
                boolean fan=id.equals("minecraft:evoker");
                float a=x+s*(fan?1.28F:2.43F),b=y+(fan?3.84F:1.17F)+lift;
                ray(HIDE,x-.83F*s,y,z,a,b,z-3.27F,1.88F,2.47F);
                ray(rim,x,y+.64F,z+.04F,a+.18F*s,b+.5F,z-3.32F,1.28F,1.04F);
                box(PIT,a,b,z-3.05F,1.48F,1.29F,1.48F,.16F,0,0);
                box(fan?EYE:rim,a,b,z-2.31F,.73F,.66F,.36F,.16F,0,0);
            }
            case "minecraft:pillager" -> {
                ray(MUSCLE,x-.6F*s,y,z,x+1.96F*s,y+.41F,z-1.57F,2.79F,2.39F);
                box(rim,x+1.74F*s,y+.55F,z-.86F,2.17F,1.64F,1.37F,.24F,.44F*s,0);
            }
            case "minecraft:vindicator" -> {
                if(s==side){
                    ray(rim,x-.89F*s,y-.4F,z,x+1.93F*s,y+2.31F,z-1.14F,2.33F,2.17F);
                    ray(BONE,x+.48F*s,y,z+.72F,x+2.22F*s,y+2.53F,z-.52F,1.17F,.97F);
                }
            }
            case "minecraft:bogged" -> {
                box(0x516834,x,y+.94F,z-.92F,3.21F,2.56F,3.63F,.25F,0,.15F*s);
                box(rim,x+.48F*s,y+1.88F+lift,z-1.35F,3.31F,.98F,3.37F,.27F,0,.09F*s);
            }
            case "minecraft:stray" -> {
                ray(rim,x-.39F*s,y+.52F,z-.12F,x+1.24F*s,y-2.82F,z-3.27F,1.14F,2.34F);
                ray(0x56889c,x-.52F*s,y+.27F,z-.12F,x+.45F*s,y-3.68F,z-2.29F,1.41F,1.93F);
            }
            case "minecraft:wither_skeleton" -> {
                ray(PIT,x-.66F*s,y-.85F,z,x+.76F*s,y+2.53F,z-1.09F,2.67F,2.93F);
                box(rim,x+.42F*s,y+1.4F,z+.39F,1.98F,2.2F,.58F,-.18F,0,-.39F*s);
                box(RED,x+.48F*s,y+1.47F,z+.69F,.58F,1.48F,.31F,-.18F,0,-.39F*s);
            }
        }
    }
    // Head-local landmarks stay attached during yaw, pitch and bite.
    public static void uprightSkull(TissueStride.Cell o,Pattern type,TissueLineage f,float stage,float open,int branch,String id){
        boolean low=branch==2;
        if(type==Pattern.TUSK){
            TissueCranium.draw(o,HOG,f.side(),stage,open,DARK,HIDE,PLATE,RED,BONE);
            for(int s=-1;s<=1;s+=2){
                o.box(s*2.45F,1.29F,-.9F,2.46F,1.41F,1.11F,.13F,.22F*s,-.37F*s,SCAR);
                if(low)o.box(s*1.31F,1.74F,.76F,2.54F,1.33F,3.31F,.21F,0,s*.21F,PLATE);
            }
            return;
        }
        boolean tall=type==Pattern.LONGARM,bone=type==Pattern.REVENANT;
        boolean seer=type==Pattern.SEER,ice=type==Pattern.RIME;
        int cap=ice?0xc2d6de:tall?0x3e3056:seer?0x8f695c:bone?BONE:PLATE;
        cap=switch(id){
            case "minecraft:wither_skeleton" -> 0x403748;
            case "minecraft:stray" -> 0xadcfdf;
            case "minecraft:bogged" -> 0x99a864;
            case "minecraft:evoker" -> 0xaf9672;
            case "minecraft:illusioner" -> 0x556783;
            case "minecraft:witch" -> 0x7c4f7e;
            case "minecraft:vindicator" -> 0x637e81;
            case "minecraft:pillager" -> 0x826460;
            default -> cap;
        };
        float w=tall?2.31F:seer?2.06F:2.18F;
        if(id.equals("minecraft:pillager")||id.equals("minecraft:wither_skeleton"))w+=.34F;
        float jaw=Math.max(0,Math.min(1,open)),lip=-1.51F-(tall?1.51F:.79F)*jaw;
        float front=low?2.83F:2.24F;
        o.box(0,.12F,-.36F,2*w,3.92F,3.88F,0,0,0,tall?PIT:HIDE);
        o.box(0,.14F,1.21F,2*w+.05F,2.91F,1.92F,0,0,0,PIT);
        o.box(0,1.73F,-.03F,2*w+.36F,seer?2.04F:1.12F,4.52F,low?.16F:.03F,0,0,cap);
        o.box(0,-.77F-(tall?.38F*jaw:0),1.78F,3.46F,1.66F+jaw,1.53F,.11F*jaw,0,0,BLOOD);
        o.box(0,lip,1.38F,3.89F,.93F,2.26F+front-2.07F,.38F*jaw,0,0,tall?DARK:cap);
        o.box(0,lip+(tall?.32F:.43F),tall?front-.21F:front,3.58F,tall?.65F:.29F,.78F,.23F*jaw,0,0,MUSCLE);
        for(int s=-1;s<=1;s+=2){
            o.box(w*s,.42F,1.33F,.38F,1.24F,2.01F,.07F,0,0,PIT);
            o.box(s*(w-.96F),.42F,2.24F,tall?1.68F:1.21F,bone?.59F:.37F,.29F,0,0,
                    tall?0:.10F*s,tall?0xe884ff:EYE);
            o.box(s*(w+.19F),.43F,1.67F,.16F,.34F,1.20F,.07F,0,0,tall?0xe884ff:EYE);
            o.box(s*(w-.79F),1.08F,1.77F,2.25F,.68F,1.71F,.09F,0,seer||tall?0:.17F*s,seer?DARK:cap);
            o.box(s*(w-.25F),-.69F,.95F,.85F,1.57F,2.19F,-.14F,.06F*s,.11F*s,cap);
            o.box(s*1.22F,-.37F,front-.43F,1.75F,.66F,1.55F,-.09F,0,0,tall?DARK:cap);
            if(!tall){
                o.box(s*1.44F,-.83F,front+.17F,.47F,.73F,.54F,.05F,0,-.13F*s,BONE);
                o.box(s*.81F,lip+.58F,front+.13F,.56F,.65F,.53F,.27F*jaw,0,.06F*s,BONE);
            }
            if(low)o.box(s*(w+.04F),1.29F,-.56F,.94F,2.06F,3.77F,.36F,-.12F*s,-.16F*s,cap);
        }
        if(seer||bone)uprightCrest(o,id,w,jaw,cap,f.side());
        if(seer){
            o.box(0,.24F,2.67F,1.12F,2.38F,1.33F,-.27F,0,0,SCAR);
            o.box(0,-.73F,3.12F,1.17F,.92F,1.24F,-.13F,0,0,PLATE);
        }else if(ice){
            o.box(0,-.04F,2.95F,1.14F,1.01F,2.29F,-.13F,0,0,0xd27536);
        }else if(bone){
            o.box(0,.01F,2.31F,.78F,.87F,.56F,.18F,0,0,PIT);
        }else if(!tall){
            o.box(f.side()*.95F,1.85F,.36F,1.32F,1.41F,3.98F,.14F,0,.14F*f.side(),BONE);
        }
    }
    private static void uprightCrest(TissueStride.Cell o,String id,float w,float jaw,int cap,int bias){
        switch(id){
            case "minecraft:evoker" -> {
                // A vertical third eye in a broad, pale frontal lobe.
                o.box(0,2.31F,.56F,2.83F,2.68F,3.84F,.24F,0,0,0xe5b351);
                o.box(0,2.36F,2.39F,1.62F,1.81F,.78F,.24F,0,0,PIT);
                o.box(0,2.34F,2.79F,.64F,1.32F,.24F,.24F,0,0,EYE);
            }
            case "minecraft:witch" -> {
                o.box(-.61F*bias,2.49F,-1.51F,3.42F,3.23F,3.96F,.53F,.2F*bias,.14F*bias,cap);
                o.box(-.95F*bias,3.41F,-2.47F,2.95F,2.33F,2.56F,.53F,0,0,0xbc69a3);
                o.box(.41F*bias,-.87F,3.51F,.83F,.88F,.96F,0,0,0,0x91b548);
            }
            case "minecraft:bogged" -> {
                o.box(.41F*bias,1.91F,-.48F,3.32F,1.41F,3.72F,.14F,0,-.18F*bias,0x506832);
                o.box(-1.23F*bias,2.3F,-.86F,1.39F,2.11F,3.47F,.65F,0,.21F*bias,0x839450);
                o.box(1.91F*bias,1.71F,-.95F,2.32F,.83F,3.27F,.19F,0,-.32F*bias,0xb3ce64);
            }
            case "minecraft:vindicator" -> {
                o.box(bias*1.47F,1.49F,1.89F,1.11F,3.69F,1.73F,.34F,0,-.29F*bias,0xb7d3c8);
                o.box(bias*1.02F,.91F,2.64F,.44F,2.18F,.45F,.34F,0,-.29F*bias,MUSCLE);
            }
        }
        for(int s=-1;s<=1;s+=2)switch(id){
            case "minecraft:illusioner" -> {
                o.box(s*2.06F,1.84F,.21F,1.47F,2.83F,2.91F,.34F,0,-.35F*s,0x466595);
                o.box(s*2.22F,2.11F,1.96F,1.04F,1.19F,1.31F,.32F,0,-.35F*s,PIT);
                o.box(s*2.22F,2.02F,2.58F,.68F,.63F,.42F,.32F,0,-.35F*s,0x65edff);
            }
            case "minecraft:pillager" -> {
                o.box(s*w,-.59F,1.49F,1.68F,2.06F,2.47F,.19F,.31F*s,.22F*s,0x974337);
                o.box(s*(w+.44F),-.77F-jaw*.59F,2.53F,.76F,1.8F,.94F,-.23F,.14F*s,.19F*s,BONE);
            }
            case "minecraft:wandering_trader" -> {
                o.box(s*2.44F,.58F,-.37F,1.48F,3.11F,3.69F,.41F,-.31F*s,-.23F*s,0x527adc);
                o.box(s*2.61F,.42F,1.13F,.83F,1.69F,1.43F,.41F,-.31F*s,-.23F*s,0xdfa057);
            }
            case "minecraft:stray" -> {
                o.box(s*2.12F,-.23F,-.44F,1.01F,4.83F,2.44F,.34F,.11F*s,.23F*s,0x6897ad);
                o.box(s*2.34F,-1.66F,.48F,.67F,2.66F,1.46F,.19F,0,.28F*s,0xc2edf3);
            }
            case "minecraft:wither_skeleton" -> {
                o.box(s*2.16F,1.64F,-.63F,1.79F,2.54F,3.72F,.54F,-.24F*s,-.24F*s,PIT);
                o.box(s*1.64F,1.47F,1.92F,1.62F,1.42F,1.43F,.21F,0,.24F*s,0x64536f);
            }
        }
    }
    // Common face local frame. Native eye layouts remain readable between
    // the two hinge plates, even on the smallest crawling forms.
    private float ovX,ovY,ovZ,ovC,ovS,ovYaw,ovK;
    private void ovCell(int c,float x,float y,float z,float w,float h,float d,float p,float a,float r){
        box(c,ovX+ovK*(x*ovC+z*ovS),ovY+ovK*y,ovZ+ovK*(z*ovC-x*ovS),w*ovK,h*ovK,d*ovK,p,ovYaw+a,r);
    }
    private void ovFace(float x,float y,float z,float size,float yaw,float pitch,boolean fast){
        ovX=x;ovY=y-.63F*pitch;ovZ=z;ovK=size;ovYaw=.64F*yaw;ovC=cos(ovYaw);ovS=sin(ovYaw);
        float open=.46F*hit+.10F*lung;
        ovCell(HIDE,0,0,0,5.14F,3.61F,3.93F,.14F*pitch,0,.04F*side);
        ovCell(PIT,0,.34F,1.91F,4.62F,2.37F,1.32F,.06F,0,0);
        ovCell(RED,0,-.83F,2.24F,2.98F,.59F+.51F*open,.88F,.22F,0,0);
        ovCell(DARK,0,-1.41F-open,1.31F,3.71F,.83F,2.8F,.1F+open*.32F,0,0);
        for(int s=-1;s<=1;s+=2){
            float major=s==side?1:.42F;
            ovCell(EYE,s*1.18F,.57F,2.56F,fast?1.56F:1.04F,fast?.34F:.68F,.45F,0,0,.18F*s);
            ovCell(PLATE,s*1.21F,1.32F,1.31F,2.83F,1.19F,2.67F,.12F,-.11F*s,.25F*s);
            ovCell(fast?DARK:ASH,s*1.54F,1.67F,-.34F,2.46F,.89F+.69F*major,3.18F,.29F,-.14F*s,.13F*s);
            ovCell(MUSCLE,s*2.15F,-.47F,1.58F,1.43F,2.04F,2.64F,.37F,.09F*s,.24F*s);
            ovCell(HIDE,s*(2.07F+.33F*open),-1.12F-open*.56F,2.13F,1.09F,1.32F,2.29F,-.27F,.23F*s,.33F*s);
            ovCell(BONE,s*1.91F,-.96F-open*.34F,2.98F,.53F,1.01F+.45F*major,.73F,.18F,.11F*s,-.36F*s);
            ovCell(SCAR,s*.72F,-.50F,2.57F,.74F,.73F,.52F,.11F,0,.18F*s);
        }
    }
    private void oddVariant(float yaw,float pitch,int branch){
        boolean fast=branch==1;
        switch(type){
            case WEB,INSTAR -> ovScuttle(yaw,pitch,fast);
            case GEL,FUSE -> ovReservoir(yaw,pitch,fast);
            case HINGE -> ovTrap(yaw,pitch,fast);
            case ORBIT -> ovStorm(yaw,pitch,fast);
            default -> { }
        }
    }

    // Travelling arch. The long form propels itself on narrow backward hooks.
    // The burrowing form pushes from a low coxa to a broad outside knee.
    private void ovScuttle(float yaw,float pitch,boolean fast){
        boolean web=type==Pattern.WEB,mite="minecraft:endermite".equals(id);
        var axis=out.strideAxis();
        float tuck=movement.lift(),brace=movement.crouch();
        yaw-=.22F*movement.turn();
        int n=web?6:mite?6:7;
        float front=web?3.08F:mite?3.85F:4.76F;
        float stride=web?1.91F:mite?1.69F:1.99F;
        float h=web?(fast?5.17F:3.82F):fast?4.17F:3.18F;
        float px=0,py=0,pz=0;
        for(int i=0;i<n;i++){
            float t=i/(float)(n-1),wave=sin(phase-.85F*i),arch=sin(t*PI);
            float x=(web?.37F:.97F)*speed*wave+.22F*sin(.16F*time-i*.67F)
                    +movement.turn()*(t-.37F)*(web?1.2F:2.35F);
            float y=h+.48F*bob+.14F*lung+arch*(web?1.73F:fast?.41F:1.13F)
                    +(web?1.03F*t:-.45F*t)-.61F*hit*(1-t)-.62F*brace*(1-t)+tuck*arch*.6F;
            float z=front-stride*i+.94F*hit*(1-t);
            float w=(web?3.42F+.93F*arch:mite?3.28F:2.87F)+(fast?-.47F:.58F)+.41F*weight;
            w*=web?1-.26F*t*t:1+.13F*arch-.53F*t*t;
            float cap=(web?1.64F:1.12F)+arch*(fast?.43F:1.01F);
            if(i==0){cx=x;cy=y;cz=z;}
            else ray(BLOOD,px,py,pz,x,y,z,1.47F*w,2.37F);
            box(HIDE,x,y,z,w*1.86F,2.68F,2.84F,.09F,.17F*wave*speed,0);
            box(fast?DARK:PLATE,x,y+1.16F,z-.29F,w*2.13F,cap,2.77F,-.28F,0,.09F*side);
            box(mite?ASH:fast?RED:MUSCLE,x+.24F*side,y+1.31F+.42F*cap,z-.43F,
                    w*(fast?.51F:1.15F),1.11F+arch*.79F,2.11F,-.46F,0,.17F*side);
            for(int s=-1;s<=1;s+=2){
                float big=s==side?1:.36F;
                box(i%2==0?PLATE:DARK,x+s*.89F*w,y+.41F,z,1.61F+.48F*big,2.63F,2.39F,
                        -.41F,-.12F*s,.28F*s);
                box(fast?SCAR:RED,x+s*(.89F*w+.59F),y+.37F,z+.56F,.72F,1.41F,1.27F,
                        -.27F,-.14F*s,.19F*s);
                if(web&&i>3)continue;
                float stroke=phase-i*(web?PI:2.53F)+(s<0?PI:0);
                var step=TissueStride.step(stroke,plant);
                float lift=step.lift(),sweep=step.travel();
                float anchor=web?2.64F:w*.76F;
                float kneeY=y+(web?(fast?2.67F:1.28F):fast?1.35F:.26F)+lift+big*.38F;
                float kneeX=x+s*(web?7.4F+.82F*arch:w+1.28F+big*.37F)+axis.x()*sweep*.48F-s*.73F*tuck;
                float kneeZ=(web?4.79F-i*3.02F:z+1.12F)+axis.z()*sweep*.47F;
                float footX=s*(web?(fast?8.34F:9.96F)+arch:w+(fast?1.31F:2.12F))
                        +axis.x()*sweep+s*(.49F*brace-tuck*(web?1.61F:.93F));
                float footY=.65F+lift*(web?1.53F:.91F)+tuck*(web?1.95F:1.06F);
                float footZ=(web?6.32F-i*4.35F:front-stride*i-.69F)+axis.z()*sweep;
                float mass=web?(i==0?1.47F:1.17F):fast?.81F:1;
                ray(MUSCLE,x+s*anchor,y,z,kneeX,kneeY,kneeZ,1.39F*mass,1.17F*mass);
                box(HIDE,kneeX,kneeY,kneeZ,1.63F*mass,1.39F*mass,1.74F*mass,.31F,.12F*s,.19F*s);
                ray(PLATE,kneeX,kneeY,kneeZ,footX,footY+.46F,footZ,.95F*mass,1.06F*mass);
                ray(fast?SCAR:DARK,footX,footY+1.05F,footZ,footX-.14F*s,footY,footZ+.36F,.69F,.74F);
                box(DARK,footX-.14F*s,footY-.31F,footZ+.44F,.85F,.68F,1.22F,0,-s*.34F,0);
                if(web)ray(fast?ASH:PLATE,x+s*anchor,y+.41F,z,kneeX,kneeY+.49F,kneeZ,1.41F*mass,.86F*mass);
            }
            px=x;py=y;pz=z;
        }
        for(int s=-1;s<=1;s+=2){
            float hinge=cx+s*(web?4.63F:3.27F);
            ray(PLATE,cx+s*1.51F,cy,cz,hinge,cy-.26F,cz+2.13F,1.77F,1.58F);
            ray(DARK,hinge,cy-.26F,cz+2.13F,hinge+s*.43F,cy+.55F,cz+3.51F+hit,1.18F,1.41F);
            ray(BONE,hinge+s*.43F,cy+.55F,cz+3.51F+hit,cx+s*(1.75F+.93F*hit),
                    cy+.31F,cz+4.76F+hit,.67F,.74F);
            float hook=py+(fast?1.84F:.47F);
            ray(HIDE,px+s*.59F,py,pz,px+s*1.47F,hook,pz-1.54F,1.23F,1.12F);
            ray(mite?SCAR:PLATE,px+s*1.47F,hook,pz-1.54F,px+s*1.91F,hook+.59F,pz-2.61F,.66F,.68F);
        }
        if(web){
            float tilt=.10F+.51F*pitch;
            out.head(cx+.78F*yaw,Math.max(cy,3.51F+3.34F*Math.max(0,tilt)),cz+1.97F,
                    tilt,yaw,.07F*side,1.03F,hit);
        }else ovFace(cx,Math.max(3,cy+.51F),cz+1.29F,.89F,yaw,pitch,fast);
    }

    // A suspended pulse chamber carried by four roots or a spreading foot.
    private void ovReservoir(float yaw,float pitch,boolean fast){
        boolean gel=type==Pattern.GEL,hot="minecraft:magma_cube".equals(id),two="minecraft:strider".equals(id);
        float pulse=1+.046F*lung+.13F*hit;
        float sway=sin(phase)*speed;
        float lower=gel?2.04F:two?6.25F+bob:4.59F+.72F*bob;
        float upper=(gel?fast?10.22F:8.37F:fast?11.64F:9.21F)+.23F*lung-.57F*hit+.31F*sway;
        float width=gel?fast?4.33F:5.35F:fast?2.44F:3.86F;
        if(gel){
            box(DARK,0,1,0,width*2,2,8.52F,0,0,0);
            for(int i=0;i<8;i++){
                float a=i*PI*.25F+.12F,r=5.03F+.47F*sin(phase+.78F*i)+.27F*lung;
                float x=sin(a)*r,z=cos(a)*r,h=1.28F+.46F*sin(.18F*time+.87F*i);
                box(HIDE,x,h*.5F,z,3.38F,h,3.23F,0,a,0);
                ray(hot?RED:MUSCLE,.51F*x,3.25F,.51F*z,x,h*.73F,z,1.93F,1.31F);
                ray(PLATE,.42F*x,4.17F,.42F*z,x,h,z,1.44F,.89F);
            }
        }else for(int s=-1;s<=1;s+=2){
            float x=s*(two?2.52F:2.13F);
            box(HIDE,x,lower,0,3.11F,3.22F,two?3.93F:5.39F,0,0,-.24F*s);
            leg(s,false,true,x,lower,two?.23F:-1.82F,s*(two?3.23F:3.78F),two?.33F:-3.56F,
                    fast?1.04F:1.31F,two?2.24F:1.55F,0);
            if(!two)leg(s,true,true,x,lower+.26F,1.68F,s*(fast?3.31F:4.43F),3.85F,1.21F,-1.71F,fast?PI:1.61F);
        }
        cx=(fast?.29F:.69F)*side+.34F*sway;cy=upper;cz=1.18F+1.52F*hit;
        ray(BLOOD,0,lower,0,cx,cy,cz,1.61F*width,gel?6.83F:4.78F);
        for(int i=0;i<6;i++){
            float t=i*.2F,m=sin(PI*t),x=cx*t,y=lower+(upper-lower)*t,z=t*cz;
            float w=width*(.89F+.19F*m)*pulse;
            box(i%2==1?DARK:HIDE,x,y,z,w*2.01F,hot?1.23F:2.31F,gel?7.96F:4.96F,.09F,0,-.07F*side);
            for(int s=-1;s<=1;s+=2){
                float edge=x+s*w,face=z+(gel?3.44F:2.19F);
                box(i==3?PLATE:HIDE,edge,y+.13F,z-.55F,1.93F,hot?1.36F:2.25F,gel?6.04F:4.57F,
                        -.13F,-s*.26F,-s*.21F);
                ray(hot&&i%2==0?EYE:RED,edge,y+.41F,face-.87F,x+s*.46F*w,y+.36F,face+.17F,.73F,.68F);
                ray(PLATE,edge,y,face-.81F,x+s*.31F*w,y-.29F,face+.43F,1.03F,.89F);
            }
        }
        for(int s=-1;s<=1;s+=2){
            float major=s==side?1:.41F;
            float x=cx+s*width,y=upper+(fast?2.76F:4.44F)*major+.42F*age,z=cz-(fast?3.77F:2.62F);
            ray(MUSCLE,x,upper-1,cz,x+s*.52F,y,z,2.1F,2.18F);
            ray(PLATE,x+s*.47F,upper-.14F,cz,x+s*.93F,y+.44F,z,1.74F,1.67F);
            if(!fast){
                box(HIDE,x-s*.58F,y-1.43F,z,3.88F,4.58F,4.62F,.36F,0,-.3F*s);
                box(SCAR,x,y-.57F,z-.78F,3.49F,3.28F,3.92F,.33F,0,-.31F*s);
            }
            if(gel){
                float tip=s*(6.31F+major),root=upper-2.14F;
                ray(HIDE,x,root,cz,tip,root-.67F,cz+2.27F,2.31F,2.57F);
                ray(PLATE,tip,root-.67F,cz+2.27F,tip-s*.31F,root-1.57F,cz+4.92F+hit,1.23F,1.61F);
                ray(BONE,tip-s*.31F,root-1.57F,cz+4.92F+hit,tip-s*1.51F,root-.77F,cz+5.81F+hit,.91F,.94F);
            }
            if(two)for(int k=0;k<3;k++){
                float offset=sin(.16F*time+k);
                ray(k==1?RED:HIDE,x,upper,cz-k,x+2.06F*s,upper-2.17F-.62F*k+offset,cz-k-2.37F,.78F,.96F);
            }
        }
        if(gel)gelMouth(fast,hot,width,upper-(fast?1.26F:1.33F),cz+4.13F,yaw,pitch);
        else neck(upper+(fast?1.79F:.51F),cz+2.21F,1.22F,yaw,pitch,.08F,fast?1.08F:1.24F);
    }
    // The first shell parts vertically around the throat, the second carries
    // its two halves above and below a telescoping feeding tube.
    private void ovTrap(float yaw,float pitch,boolean fast){
        float open=.36F+.17F*lung+1.39F*hit;
        box(DARK,0,1.32F,-.26F,10.86F,2.64F,10.91F,0,0,0);
        box(HIDE,0,6.78F,-3.14F,9.65F,10.13F,5.21F,-.12F,0,.07F*side);
        box(MUSCLE,0,6.78F,-.77F,7.87F,8.52F,5.53F,0,0,0);
        float center=7.02F+.22F*lung-.62F*hit;
        for(int s=-1;s<=1;s+=2){
            float major=s==side?1:.48F;
            for(int i=0;i<5;i++){
                float t=i*.25F,bow=sin(t*PI),z=-4.68F+2.28F*i;
                float x=s*(4.07F+bow*1.11F+t*open);
                box(i%2==0?HIDE:PLATE,x,6.58F,z,3.16F,fast?9.51F:6.74F,3.34F,
                        .11F,.08F*s,-s*(.14F+.04F*open));
                box(PLATE,x+.41F*s,3.02F,z,3.42F,3.37F,2.94F,.18F,.04F*s,-.24F*s);
                ray(MUSCLE,x,3.42F,z,x+.76F*s,8.62F,z-.44F,.96F,1.59F);
                float y=(fast?10.88F:10.34F+open*t)+bow*(1.23F+.74F*major);
                float lid=fast?s*(2.47F+.73F*open*t):s*2.31F;
                box(DARK,lid,y,z,5.26F,3.31F,3.33F,-.17F,0,-s*.21F);
                box(i==2?ASH:PLATE,lid+s*.49F,y+1.22F,z-.46F,4.67F,2.22F,3.15F,
                        .32F-.08F*i,0,-s*.26F);
                if(fast){
                    float ay=3.55F+1.57F*i;
                    float ax=s*(3.73F+open-.43F*bow);
                    ray(HIDE,s*(5.17F+open),ay,4.11F,ax,ay+.22F,6.07F,2.29F,1.92F);
                    ray(BONE,ax,ay+.22F,6.07F,ax-1.01F*s,ay+.09F,6.42F,1.13F,.87F);
                }else{
                    float ax=s*(.58F+i*1.04F);
                    box(i%2==0?PLATE:HIDE,ax,3.01F,5.09F,1.71F,2.73F,3.71F,-.25F,0,.19F*s);
                    box(BONE,ax,4.82F+.27F*bow,5.98F,.78F,1.78F,.83F,-.4F,0,.11F*s);
                    box(BONE,ax,8.85F+open,5.39F,.68F,2.19F,.86F,.32F,0,.17F*s);
                }
            }
            ray(RED,s*2.41F,6.6F,.46F,s*1.66F,center-.84F,4.57F+open,1.6F,1.71F);
        }
        ovFace(.4F*side,center,3.64F+open*1.42F,1.03F,yaw,pitch,fast);
    }
    private void ovStorm(float yaw,float pitch,boolean fast){
        boolean wind="minecraft:breeze".equals(id);
        float hover=.42F*lung+.26F*speed*sin(phase);
        float x=.56F*sin(time*.121F)+.19F*side,y=(fast?11.65F:10.27F)+hover-.77F*hit;
        box(MUSCLE,0,.47F,0,1.73F,.94F,1.77F,0,0,0);
        for(int i=0;i<7;i++){
            float t=i/6F,w=2.41F+t*(fast?2.12F:4.12F),a=time*.14F+.73F*i;
            float cy=1.57F+(y-1.57F)*t;
            box(i%2==0?DARK:HIDE,x*t,cy,0,w,2.23F,.83F*w,0,a,0);
            for(int s=-1;s<=1;s+=2)
                box(wind?ASH:RED,x*t+s*.44F*w*sin(a),cy,.44F*s*w*cos(a),.76F*w,.91F,1.21F,.14F,a,.34F);
        }
        box(MUSCLE,x,y-.49F,0,5.87F,5.37F,4.73F,.12F,0,-.07F*side);
        for(int s=-1;s<=1;s+=2){
            float major=s==side?1:.46F;
            for(int j=0;j<3;j++){
                float u=x+s*(1.34F+j),crest=y+2.09F+major*(1.12F+age)-.78F*j;
                ray(HIDE,x+s*1.69F,y-.64F,0,u,crest,-2.31F,2.23F,2.52F);
                ray(j==0?ASH:PLATE,u,y+.11F,.71F,u+s*.46F,crest,-1.64F,1.39F,1.27F);
            }
        }
        for(int i=0;i<10;i++){
            float dir=i<5?1:-1;
            float a=i*2*PI/5+dir*(time*(fast?.126F:.068F)+phase*.28F);
            float c=cos(a),s=sin(a),span=(fast?4.71F:5.61F)+.48F*hit+.25F*sin(i+time*.21F);
            float u=x+span*s,z=span*c,v=y-(dir>0?1.1F:4.77F)-(dir>0?3.31F:1.2F)*c;
            ray(MUSCLE,x+1.33F*s,v+.76F,c,u,v,z,1.24F,1.03F);
            box(PLATE,u,v,z,1.87F,1.65F,1.71F,.23F,a,.26F);
            float extent=wind?2.13F:1.36F,tilt=fast?2.23F:1.04F;
            float dx=wind?c*extent:s*extent,dz=wind?-s*extent:c*extent;
            // Lowest vanes fold upward around the column.
            float uy=dir<0?Math.max(1.65F,v-tilt):v+tilt;
            ray(DARK,u-dx*.69F,v-.62F*tilt,z-dz*.69F,u+dx,uy,z+dz,wind?1.46F:1.97F,fast?1.24F:2.11F);
            ray(wind?ASH:RED,u+.51F*s,v,z+.51F*c,u+dx+.52F*s,uy,z+dz+.52F*c,.98F,1.52F);
            box(wind?SCAR:EYE,u+dx,uy,z+dz,1.32F,.76F,1.43F,.22F,a,.28F*dir);
        }
        ovFace(x,y,2.39F+.86F*hit,1.17F,yaw,pitch,fast);
    }
    // Different mouth planes belong to the body rather than an attached mask.
    // Gel forms contract about a vertical slit or two horizontally spreading lips.
    private void gelMouth(boolean fast,boolean hot,float width,float y,float z,float yaw,float pitch){
        int lining=hot?0xf48235:0x9ac78b;
        int flesh=hot?0x8f3727:0x344b45;
        float open=.32F+.67F*hit+.12F*lung;
        float x=cx+.51F*yaw;
        if(fast){
            box(PIT,x,y,z,4.32F,7.23F,2.14F,.06F*pitch,0,0);
            for(int s=-1;s<=1;s+=2){
                float r=x+s*(1.61F+.69F*open);
                ray(HIDE,cx+s*width,y-2.45F,z-3.71F,r,y-1.91F,z+.46F,2.87F,2.29F);
                ray(flesh,r,y-2.76F,z+.76F,r+s*.39F,y+2.84F,z+.79F,2.04F,2.3F);
                ray(lining,r-.54F*s,y-2.51F,z+1.66F,r-.32F*s,y+2.54F,z+1.83F,.43F,.54F);
                for(int i=-1;i<=1;i++)ray(BONE,r-.39F*s,y+1.66F*i,z+1.42F,
                    r-1.22F*s,y+1.66F*i+.33F*s,z+1.84F,.51F,.45F);
            }
            box(DARK,x,y+3.06F,z-.35F,3.38F,2.08F,2.92F,.11F,0,0);
            box(lining,x,y+3.19F,z+1.06F,2.23F,1.32F,.5F,0,0,0);
            box(PIT,x,y+3.19F,z+1.37F,.68F,1.21F,.24F,0,0,0);
        }else{
            box(PIT,x,y,z,9.55F,4.02F,1.78F,0,0,0);
            for(int s=-1;s<=1;s+=2){
                float lip=y+s*(1.45F+.67F*open);
                box(flesh,x,lip,z,9.86F,1.85F,3.87F,.14F*s,0,0);
                for(int i=-2;i<=2;i++){
                    float u=x+1.76F*i+.24F*s;
                    box(lining,u,lip-.32F*s,z+1.77F,1.48F,.82F,1.1F,.09F*s,0,0);
                    ray(BONE,u,lip-.36F*s,z+1.65F,u+.16F*s,lip-1.31F*s,z+1.94F,.64F,.58F);
                }
                box(DARK,x+3.48F*s,y+2.76F,z-.72F,2.71F,2.31F,3.14F,.14F,0,-.15F*s);
                box(EYE,x+3.51F*s,y+2.72F,z+.87F,1.35F,.6F,.35F,.06F,0,.18F*s);
            }
        }
    }
    private static void splitCrown(TissueStride.Cell o,float open,int branch,String id){
        boolean reed=branch==1;
        boolean ember=id.equals("minecraft:strider");
        int edge=ember?0xeb764e:0x88a975;
        float w=reed?2.08F:3.13F;
        o.box(0,0,-.71F,w*2,4.39F,3.19F,0,0,0,HIDE);
        o.box(0,-.16F,1.05F,w*1.73F,4.07F,2.43F,0,0,0,PIT);
        for(int s=-1;s<=1;s+=2){
            float x=s*w;
            o.box(x*.58F,1.45F,.44F,1.18F*w,1.88F,3.52F,.16F,-s*.13F,.08F*s,PLATE);
            o.box(x*.56F,.72F,2.21F,w*.68F,.76F,.46F,0,0,.08F*s,edge);
            o.box(x*.58F,.77F,2.42F,.44F,.59F,.15F,0,0,0,EYE);
            o.box(x*.92F,-.39F,1.38F,w*.49F,2.61F,2.71F,.09F,-s*.11F,s*.26F,HIDE);
            o.box(s*(.71F+open*.26F),-1.09F,2.29F,.62F,1.57F,.39F,.04F,0,-s*.1F,MUSCLE);
            if(reed){
                o.box(s*1.63F,2.57F,-.57F,1.18F,2.64F,1.84F,-.55F,0,-.21F*s,edge);
                o.box(s*1.83F,3.85F,-1.72F,.71F,1.53F,1.05F,-.78F,0,-.16F*s,PLATE);
            }else{
                o.box(x*.79F,-1.27F,2.46F,1.42F,1.85F,2.16F,-.18F,-s*.19F,-s*.11F,edge);
                o.box(x*.67F,-1.45F,3.59F,.73F,1.08F,1.46F,-.28F,-s*.32F,0,BONE);
            }
        }
        o.box(0,-2.18F-.24F*open,1.41F,w*1.6F,.94F,2.76F,.16F+.17F*open,0,0,HIDE);
    }
}
