package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueLineage.ramp;
import com.codex.blacklight.infection.TissueStride.Cell;

/** One render sample, with no mutable state shared by hosts or render passes.
 * Coordinates are model pixels, +Y up, +Z forward. */
public final class TissueMolt {
    private static final int BLOOD=0x701c31, EMBER=0xff3528, ICE=0x75fff3;
    private final TissueAdaptationState state;
    private final TissueMorphProfile profile;
    private final TissueSystems systems;
    private boolean headSocket;
    private final int side,accent,edge;
    private final float p,compress,open,extend,spasm,beat,gait,strike;

    public TissueMolt(TissueAdaptationState state,int side,float progress,float time,float phase,float pace,float hit){
        this(state,side,progress,time,phase,pace,hit,null);
    }
    public TissueMolt(TissueAdaptationState state,int side,float progress,float time,float phase,float pace,float hit,TissueMorphProfile profile){
        this.profile=profile;
        this.state=state;
        this.side=side<0?-1:1;
        p=state.active()?unit(progress):1;
        float peak=profile==null?.31F:profile.peak();
        float tempo=profile==null?1:profile.frame().tempo;
        compress=envelope(0,peak,peak+.28F);
        open=envelope(peak-.15F,peak+.18F,.89F);
        extend=envelope(peak+.09F,.74F,1);
        spasm=(.66F*sin(p*56*tempo)+.34F*sin(p*129))*envelope(.02F,peak+.03F,.76F);
        beat=sin(.145F*tempo*time+side);
        gait=sin(phase)*unit(pace);
        strike=unit(hit);
        systems=profile!=null&&profile.specialized()!=0?
                new TissueSystems(profile,this.side,time,p,state.stage(),beat,gait,strike,open):null;
        accent=switch(state.habitat()){
            case WATER -> 0x319ca9;
            case CAVE -> 0x81569b;
            case FROST -> 0x9bc6e5;
            case NETHER -> 0xe45929;
            default -> RED;
        };
        edge=switch(state.habitat()){
            case WATER -> ICE;
            case CAVE -> 0xf1bdf5;
            case FROST -> 0xe8fbff;
            case NETHER -> 0xffb44e;
            default -> BONE;
        };
    }
    private static float unit(float v){return Float.isFinite(v)?Math.max(0,Math.min(1,v)):0;}
    private static float sin(float a){return (float)Math.sin(a);}
    private float envelope(float a,float b,float c){return ramp((p-a)/(b-a))*ramp((c-p)/(c-b));}
    public float fold(){return Math.min(1,.76F*compress+(systems==null?0:systems.settle()));}
    public boolean specialized(){return systems!=null;}
    public void headSocket(boolean present){headSocket=present;}
    public void facial(Cell out,float w,float h,float d){
        if(systems!=null)systems.face(out,0,0,0,w,h,d);
    }
    public void sole(Cell out,float w,float h,float d){
        if(systems!=null)systems.pad(out,0,0,0,w,h,d);
    }
    public float heightScale(){return 1-.143F*compress+.081F*extend+.024F*spasm;}
    private float bend(){
        float bend=.26F*compress-.19F*extend+.086F*spasm;
        if(systems==null)return bend;
        return bend*(profile.has(TissueCore.VESTIBULAR_ORGAN)?.60F:1)+systems.headAngle();
    }

    /** A native parent of a weight-bearing limb must keep its original transform. */
    public TissueAdaptation.Shift pose(TissueTopology.Joint joint,TissueAdaptation.Shift raw,boolean grounded){
        if(grounded||profile==null&&(p<=0||p>=1))return raw;
        float sx=1,sy=1,pitch=0,yaw=0,roll=0;
        switch(joint.role()){
            case TRUNK -> {
                sx+=.083F*open;sy=heightScale();pitch=.46F*bend();roll=side*(.06F*compress+.04F*spasm);
            }
            case HEAD -> {pitch=bend();yaw=.095F*spasm;roll=side*.12F*open;}
            case ARM,WING,FIN -> {pitch=-.44F*bend();roll=joint.side()*(.19F*open+.075F*spasm);}
            case TENTACLE,TAIL -> {
                if(profile==null||!profile.fluid())return raw;
                yaw=.128F*beat*joint.side()+.13F*spasm;
                pitch=.16F*compress-.22F*extend+.07F*gait;
            }
            default -> {return raw;}
        }
        if(systems!=null){
            if(joint.role()==TissueTopology.Role.TRUNK){
                pitch+=.32F*systems.settle();
                sx+=.12F*systems.settle();sy-=.11F*systems.settle();
                if(profile.has(TissueCore.CAUDAL_PROPULSOR))yaw+=.088F*beat;
            }
            if(profile.has(TissueCore.VESTIBULAR_ORGAN)){yaw*=.38F;roll*=.34F;}
        }
        if(profile!=null&&profile.fluid()){
            var frame=profile.frame();
            float speed=frame.tempo,swim=.13F*gait+.081F*beat;
            switch(joint.role()){
                case TRUNK -> {
                    sx*=1+.39F*(frame.span-1);sy*=1+.42F*(frame.rise-1);
                    pitch+=.66F*swim+.092F*strike;
                    roll+=.063F*gait+.048F*spasm;
                }
                case HEAD -> {pitch-=.54F*swim;yaw+=.029F*beat*speed;}
                case WING -> {roll+=joint.side()*(.16F*beat*speed+.26F*extend-.31F*compress);}
                case FIN -> roll+=joint.side()*(.19F*beat+.31F*open+.17F*strike);
                default -> {}
            }
        }
        return new TissueAdaptation.Shift(raw.sx()*sx,raw.sy()*sy,raw.sz(),raw.pitch()+pitch,raw.yaw()+yaw,raw.roll()+roll);
    }

    /** The rebuilt bodies have neither a ModelPart nor common shoulder names.
     * Estimate the thorax from the animated central volumes before rendering the
     * appendages. A soft weighting avoids switching sockets on alternating steps. */
    public final class Body implements Rig {
        @Override public TissueFootfall.Axis strideAxis(){return rig.strideAxis();}
        private final Rig rig;
        private final float height;
        private float sum,cx,cy,cz,width,depth;
        private boolean anchored;
        private final boolean pads=systems!=null&&profile.has(TissueCore.SETAL_PAD);
        private final float[] toes=pads?new float[12]:null;
        // Special encounter bodies supply their true articulated breast socket.
        public void anchor(float x,float y,float z,float w,float h,float d){
            if(profile==null||anchored)return;
            anchored=true;
            mount(rig,x,y,z,w,h,d,false);
        }
        private Body(Rig rig,float height){this.rig=rig;this.height=Math.max(height,.1F);}
        @Override public void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float jaw){
            headSocket=true;
            if(profile!=null){
                var frame=profile.frame();
                pitch+=(.051F*beat-.031F*gait)*frame.tempo+.112F*(frame.rise-1);
                yaw+=.064F*gait*frame.span;
                roll+=side*(.049F*beat+.054F*strike);
                if(profile.has(TissueCore.VESTIBULAR_ORGAN)){roll*=.43F;pitch-=.068F*gait;}
            }
            rig.head(x,y,z,pitch+bend(),yaw+.091F*spasm,roll+side*.11F*open,size,unit(jaw+.47F*open));
        }
        @Override public void box(float x,float y,float z,float w,float h,float d,float rx,float ry,float rz,int rgb){
            rig.box(x,y,z,w,h,d,rx,ry,rz,rgb);
            if(pads&&Math.abs(x)>.02F*height&&y>0&&y<height*.115F&&Math.abs(y-h*.5F)<.023F*height
                    &&Math.abs(rx)+Math.abs(rz)<.23F){
                int n=x>0?6:0;
                if(w*d>toes[n+3]*toes[n+5]){
                    toes[n]=x;toes[n+1]=y;toes[n+2]=z;toes[n+3]=w;toes[n+4]=h;toes[n+5]=d;
                }
            }
            if(anchored)return;
            float u=6*x/height,v=5*(y/height-.59F),a=2.5F*z/height;
            float weight=1/(1+u*u+v*v+a*a);
            weight*=weight*w*h*d;
            sum+=weight;cx+=x*weight;cy+=y*weight;cz+=z*weight;
            width+=w*weight;depth+=d*weight;
        }
        public void finish(){
            if(pads)for(int n=0;n<12;n+=6)if(toes[n+3]>0)
                systems.pad(rig,toes[n],Math.max(toes[n+1],toes[n+4]*.5F),toes[n+2],toes[n+3],toes[n+4],toes[n+5]);
            if(anchored||sum<=0)return;
            float w=Math.min(.64F*height,Math.max(.37F*height,1.32F*width/sum));
            float d=Math.min(.62F*height,Math.max(.34F*height,1.24F*depth/sum));
            mount(rig,cx/sum,cy/sum,cz/sum,w,.44F*height,d,false);
        }
    }
    public Body body(Rig rig,float height){return new Body(rig,height);}

    /** Native hosts use their actual trunk socket. On other mods the extra
     * skeleton is dorsal only, leaving their own silhouette and forelimbs free. */
    public void mount(Cell out,float x,float y,float z,float w,float h,float d,boolean external){
        if(!state.active()||!Float.isFinite(x+y+z+w+h+d)||Math.min(w,Math.min(h,d))<=.075F)return;
        if(systems!=null){
            systems.trunk(out,x,y,z,w,h,d);
            if(!headSocket)systems.face(out,x,y+.045F*h,z+.235F*d,w*.93F,h*.77F,d*.81F);
        }
        if(!external&&profile!=null){
            new TissueGirdle(out,profile,state,side,p,open,spasm,beat,gait,strike).draw(x,y,z,w,h,d);
            return;
        }
        float u=Math.min(w,Math.min(1.08F*h,1.16F*d));
        for(int s=-1;s<=1;s+=2){
            boolean main=s==side;
            float at=p-(main?0:.055F);
            float previous=external?0:state.stage()==3?.82F:state.stage()==2?.62F:0;
            float size=external?1:state.stage()==1?.62F:state.stage()==2?.82F:1;
            // Re-fold the older segment into the shoulder. The new distal bones
            // do not arrive at full length on the first frame of a late molt.
            if(!external)previous*=state.elite()?.37F:.63F;
            float peel=previous+(size-previous)*ramp((at-.08F)/.28F);
            if(external&&!state.elite())peel*=open;
            if(peel<.022F)continue;
            float k=u*peel;
            float socketX=x+s*w*.29F,socketY=y+h*.27F,socketZ=z-d*.28F;
            float lift=.33F*open+.07F*spasm*s;
            float ax=socketX+s*k*(.17F+.22F*open),ay=socketY+k*(.13F+lift),az=socketZ-k*(.15F+.11F*open);
            link(out,x+s*.08F*w,y+.12F*h,z-.09F*d,ax,ay,az,.24F*k,.26F*k,HIDE);
            link(out,socketX,socketY,socketZ,ax,ay+.16F*k,az,.129F*k,.16F*k,open>.3F?EMBER:accent);
            link(out,ax,ay,az,ax+s*.084F*k,ay+(.17F+.17F*open)*k,az-.22F*k,.21F*k,.15F*k,PLATE);
            if(external&&!state.elite())continue;
            float reach=previous+(size-previous)*ramp((at-.31F)/.47F);
            if(reach<.024F)continue;
            float r=u*reach;
            if(state.branch()==1)r*=main?1.23F:.55F;
            if(!external){
                if(state.elite())r*=1.23F;
                else if(state.armored())r*=1.17F;
                else if(state.trait()==TissueAdaptationState.Trait.NONE&&state.habitat()==TissueAdaptationState.Habitat.NONE)r*=.48F;
                else if(state.trait()==TissueAdaptationState.Trait.CRUSH)r*=1.16F;
            }else if(state.elite())r*=1.12F;
            arm(out,s,ax,ay,az,r,external,ramp((at-.52F)/.33F));
        }
    }

    /** Shoulder, elbow and wrist share their endpoints. Opening the elbow also
     * carries the distal talon and independently flexing second elite digit. */
    private void arm(Cell o,int s,float ax,float ay,float az,float r,boolean external,float erupt){
        boolean heavy=state.branch()==2,runner=state.branch()==1;
        float swing=.102F*s*gait+.064F*beat+.12F*spasm;
        float thickness=r*(heavy?.245F:runner?.147F:.186F);
        float flare=external?0:state.elite()?.26F:state.armored()?.23F:switch(state.trait()){
            case CRUSH -> .18F;
            case GRIP -> .12F;
            case VENOM -> -.08F;
            default -> 0;
        };
        float rise=external?0:state.elite()?.24F:state.armored()?.17F:switch(state.habitat()){
            case FROST -> .15F;
            case WATER -> -.12F;
            default -> 0;
        };
        float ex=ax+s*r*((heavy?.34F:.274F)+swing*.40F+flare);
        float ey=ay+r*((heavy?.265F:runner?.56F:.40F)+swing-.22F*strike+.158F*extend+rise);
        float ez=az-r*((external?.39F:.27F)+.11F*beat-.12F*strike);
        float wx=ex+s*r*((runner?.096F:.19F)-.116F*strike);
        float wy=ey+r*((heavy?-.19F:.11F)-swing*1.36F-.23F*strike);
        float forward=external?-.31F:runner?.63F:.46F;
        if(!external)forward+=switch(state.trait()){
            case CRUSH -> .24F;
            case RUSH -> -.94F;
            case GRIP -> .33F;
            case VENOM -> -.19F;
            default -> state.armored()?.26F:0;
        };
        float wz=ez+r*(forward+(external?.16F:.34F)*strike+.077F*s*gait);
        link(o,ax,ay,az,ex,ey,ez,thickness,thickness,BLOOD);
        link(o,ax+s*.09F*r,ay,az,ex+s*.084F*r,ey,ez,.094F*r,.12F*r,accent);
        o.box(ex,ey,ez,thickness*(state.armored()?1.75F:1.4F),thickness*1.46F,thickness*1.52F,-.22F,s*.2F,swing,PLATE);
        link(o,ex,ey,ez,wx,wy,wz,thickness*.92F,thickness,HIDE);
        link(o,ex,ey+thickness*.45F,ez,wx,wy+thickness*.43F,wz,.12F*r,.109F*r,edge);
        if(state.armored()&&state.trait()!=TissueAdaptationState.Trait.GRIP)link(o,ax,ay+.098F*r,az,ex,ey+.18F*r,ez,.32F*r,.24F*r,0x83747b);
        float dir=external||state.trait()==TissueAdaptationState.Trait.RUSH?-1:1;
        switch(state.trait()){
            case GRIP -> {
                float gap=.16F+.039F*beat-.125F*strike;
                for(int i=-1;i<=1;i+=2){
                    float clampX=wx+i*gap*r;
                    link(o,wx,wy,wz,clampX,wy-.15F*r,wz+dir*.16F*r,.102F*r,.11F*r,accent);
                    link(o,clampX,wy-.15F*r,wz+dir*.16F*r,wx+i*gap*r*.54F,wy-.32F*r,wz+dir*.28F*r,.081F*r,.082F*r,BONE);
                }
            }
            case CRUSH -> {
                o.box(wx,wy,wz,.39F*r,.365F*r,.42F*r,.21F,s*.18F,swing,PLATE);
                o.box(wx,wy-.174F*r,wz+dir*.039F*r,.33F*r,.16F*r,.375F*r,.12F,0,0,edge);
            }
            case VENOM -> {
                o.box(wx,wy,wz,.22F*r,.235F*r,.233F*r,0,0,s*.34F,0x99bc46);
                link(o,wx,wy,wz,wx-s*.065F*r,wy-.39F*r,wz+.21F*r*dir,.065F*r,.092F*r,0xc3e677);
            }
            case RUSH -> {
                link(o,wx,wy,wz,wx,wy-.108F*r,wz+dir*.31F*r,.11F*r,.224F*r,accent);
                link(o,wx,wy-.108F*r,wz+dir*.31F*r,wx-s*.11F*r,wy-.32F*r,wz+dir*.50F*r,.052F*r,.107F*r,BONE);
            }
            default -> link(o,wx,wy,wz,wx-s*.054F*r,wy-.28F*r,wz+dir*.172F*r,.123F*r,.14F*r,BONE);
        }
        // The habitat changes the lever itself, not just its pigment.
        switch(state.habitat()){
            case WATER -> {
                link(o,ex,ey,ez,ex+s*.14F*r,ey+(.22F+swing)*r,ez-.49F*r,.085F*r,.31F*r,accent);
                link(o,ex,ey+.08F*r,ez,ex+s*.16F*r,ey+(.345F+swing)*r,ez-.52F*r,.06F*r,.066F*r,edge);
            }
            case CAVE -> {
                float feel=ex+s*(.23F+.09F*beat)*r;
                link(o,ex,ey,ez,feel,ey+.27F*r,ez-.14F*r,.098F*r,.112F*r,accent);
                link(o,feel,ey+.27F*r,ez-.14F*r,feel-s*.05F*r,ey+(.42F+swing)*r,ez+.22F*r,.073F*r,.083F*r,edge);
            }
            case FROST -> {
                link(o,ex,ey,ez,ex+s*.11F*r,ey+.31F*r,ez-.09F*r,.24F*r,.245F*r,accent);
                link(o,ex,ey,ez,ex+s*.30F*r,ey+.177F*r,ez+.045F*r,.18F*r,.21F*r,edge);
            }
            case NETHER -> {
                link(o,ex,ey,ez,ex+s*.23F*r,ey+.25F*r,ez-.25F*r,.19F*r,.23F*r,DARK);
                link(o,ex+s*.084F*r,ey,ez,ex+s*.336F*r,ey+.29F*r,ez-.26F*r,.081F*r,.11F*r,EMBER);
            }
            default -> {}
        }
        if(!state.elite()||erupt<.023F)return;
        float k=r*erupt;
        float jointX=ex-s*.11F*k,jointY=ey+k*(.32F+.145F*beat-.14F*strike),jointZ=ez-.38F*k;
        link(o,ex,ey,ez,jointX,jointY,jointZ,.171F*k,.152F*k,HIDE);
        link(o,jointX,jointY,jointZ,jointX+s*.17F*k,jointY+(.106F-swing)*k,jointZ-(.35F+.09F*strike)*k,
                .073F*k,.122F*k,BONE);
        o.box(jointX,jointY,jointZ,.179F*k,.181F*k,.179F*k,swing,s*.15F,.18F,accent==0x319ca9?ICE:EMBER);
    }

    static void link(Cell out,float x,float y,float z,float tx,float ty,float tz,float w,float h,int color){
        float u=tx-x,v=ty-y,a=tz-z,flat=(float)Math.sqrt(u*u+a*a);
        out.box((x+tx)*.5F,(y+ty)*.5F,(z+tz)*.5F,w,h,(float)Math.sqrt(flat*flat+v*v)+Math.min(w,h)*.21F,
                -(float)Math.atan2(v,flat),(float)Math.atan2(u,a),0,color);
    }
}
