package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCore.*;
import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueMolt.link;
import static com.codex.blacklight.infection.TissueLineage.ramp;
import com.codex.blacklight.infection.TissueStride.Cell;

/** Shared, socket-local systems. Multiple organs can contribute to one
 * structure, e.g. a pair of ducts, one reservoir and its articulated outlet.
 * All motion is sampled from the actor; rendering does not advance a clock. */
final class TissueSystems {
    private static final int BLOOD=0x701c31,HOT=0xff3528,ICE=0x75fff3;
    private final TissueMorphProfile f;
    private final float time,growth,beat,stride,hit,peel,pressure;
    // Dense hosts share broad bones instead of stacking fine membranes,
    // preserving space for the elite skeleton in the 128-box trunk budget.
    private final boolean dense;
    private final int side;
    private Cell o;
    private float x,y,z,w,h,d,k;
    TissueSystems(TissueMorphProfile f,int side,float time,float progress,int stage,float beat,float stride,float hit,float peel){
        this.f=f;this.side=side;this.time=time;this.beat=beat;this.stride=stride;this.hit=hit;this.peel=peel;
        dense=Long.bitCount(f.specialized())>=6;
        float min=stage>=3?.47F:stage==2?.31F:0;
        growth=min+(1-min)*ramp((progress-.16F)/.61F);
        float left=f.pulse();
        pressure=left>0?ramp(Math.min(left/.38F,(1.1F-left)/.23F)):0;
    }
    private boolean has(TissueCore core){return f.has(core);}
    float effort(){return pressure;}
    private float pulse(TissueCore core){return f.active()==core?pressure:0;}
    private static float sin(float t){return (float)Math.sin(t);}
    float settle(){
        float a=has(ROLLING_SHIELD)?.28F:has(BROOD_POUCH)?.18F:has(CAUDAL_PROPULSOR)?.125F:0;
        if(has(PATAGIAL_WING))a+=.12F*(.55F+.45F*beat);
        if(has(SILK_GLAND))a+=.147F+.04F*sin(.29F*time);
        if(has(SETAL_PAD))a+=.085F;
        return growth*(a+.09F*pulse(ADRENAL_COMPLEX)+.14F*pulse(ROLLING_SHIELD));
    }
    float headAngle(){
        float pitch=has(ROLLING_SHIELD)?.19F:has(CAUDAL_PROPULSOR)?-.098F:has(PATAGIAL_WING)?-.073F:0;
        if(has(ECHOLOCATION))pitch-=.16F*pulse(ECHOLOCATION)+.047F*beat;
        if(has(OLFACTORY_TURBINATE))pitch+=.16F+.062F*sin(.39F*time);
        if(has(ADHESIVE_PAPILLA)||has(SPINNERET))pitch+=.068F-.17F*pressure;
        if(has(VESTIBULAR_ORGAN))pitch-=.037F*beat;
        return growth*pitch;
    }
    private boolean bind(Cell out,float cx,float cy,float cz,float width,float height,float depth){
        if(growth<.025F||!Float.isFinite(cx+cy+cz+width+height+depth)||Math.min(width,Math.min(height,depth))<.07F)return false;
        o=out;x=cx;y=cy;z=cz;w=width;h=height;d=depth;
        k=growth*Math.min(Math.max(.64F*h,w),Math.min(h*1.06F,d*1.14F));return true;
    }
    void trunk(Cell out,float cx,float cy,float cz,float width,float height,float depth){
        if(!bind(out,cx,cy,cz,width,height,depth))return;
        // Flat shells and the shallow native thoraces of winged hosts can
        // be much wider than the central socket. Keep the roots inside it,
        // scale the articulated spans to the surrounding tissue.
        if(f.frame()!=TissueMorphProfile.Frame.OTHER){
            k=Math.max(k,Math.min(Math.max(h,w)*.78F,Math.min(h,d)*1.56F)*growth);
        }
        if(has(PATAGIAL_WING))wings();
        if(has(CAUDAL_PROPULSOR)||has(AUTOTOMY_RING))caudal();
        if(has(ROLLING_SHIELD)||has(QUILL_FIELD)||has(ECDYSIAL_COMPLEX))carapace();
        if(has(SILK_GLAND)||has(SPINNERET))silkDucts();
        if(has(INK_SAC)||has(BROOD_POUCH)||has(BUDDING_DISC))abdomen();
        flanks();
        o=null;
    }
    private void wings(){
        boolean flyer=switch(f.frame().build){case BIRD,MOTH,STING,RAY -> true;default -> false;};
        float glide=.56F+.33F*pulse(PATAGIAL_WING)+.075F*beat;
        float action=sin(time*(has(TENDON)?.42F:.28F))*(.245F-.11F*hit);
        float size=k*(flyer?1.32F:1);
        for(int s=-1;s<=1;s+=2){
            float root=x+.21F*s*w,base=y+.24F*h,front=z+.17F*d;
            float span=(1.46F+.54F*glide+.074F*s*stride)*s*size;
            float elbow=root+.48F*span,up=base+(.77F+action+.19F*peel)*size,joint=z-.03F*size;
            float tip=root+span,tipY=up+size*(.26F+action+.064F*s*stride),back=joint-.49F*size;
            link(o,root,base,front,elbow,up,joint,.24F*size,.25F*size,HIDE);
            link(o,elbow,up,joint,tip,tipY,back,.18F*size,.17F*size,PLATE);
            link(o,root,base,front,elbow,up+.114F*size,joint,.11F*size,.088F*size,has(TENDON)?HOT:BONE);
            // The leading edge rotates as one connected arc, while the trailing
            // skin flexes independently. Broad, steep panels read at eye level.
            for(int i=0;i<5;i+=dense?2:1){
                float u=.305F+i*.157F;
                float t=u<.48F?u/.48F:(u-.48F)/.52F;
                float a=root+u*span,b=u<.48F?base+(up-base)*t:up+(tipY-up)*t;
                float c=u<.48F?front+(joint-front)*t:joint+(back-joint)*t;
                float drop=(.57F+.47F*sin(.71F*i)+.068F*beat)*size;
                float endX=a-s*(.23F-.064F*i)*size,endY=b-drop,endZ=c-size*(.93F+.097F*i);
                int tint=i%2==0?0xa33d58:0x812740;
                link(o,a,b,c,endX,endY,endZ,(dense?.695F:.439F)*size,.125F*size,tint);
                if(!dense&&i%2==0)link(o,a,b,c,endX,endY-.13F*size,endZ-.079F*size,.098F*size,.174F*size,i==4?BONE:DARK);
            }
            if(!dense)link(o,root,base,z-.19F*d,elbow,up,joint,.39F*size,.19F*size,BLOOD);
        }
    }
    private void caudal(){
        boolean prop=has(CAUDAL_PROPULSOR);
        float length=k*(prop?2.29F:.66F);
        float sweep=.31F*sin(.25F*time)+.19F*stride;
        float kick=.31F*sin(.25F*time-1.14F)+.20F*stride;
        float a=z-.31F*d,b=a-.49F*length,c=b-.51F*length;
        float e=x+sweep*length*.56F,v=y+((prop?.34F:.164F)+.083F*beat)*k;
        float t=e+kick*length,u=v+(.092F*beat+.13F*hit+(prop?.27F:0))*k;
        link(o,x,y,a,e,v,b,.57F*k,.45F*k,PLATE);
        link(o,e,v,b,t,u,c,.38F*k,.35F*k,HIDE);
        if(has(AUTOTOMY_RING))o.box(e,v,b,.61F*k,.51F*k,.16F*k,0,-sweep,0,pulse(AUTOTOMY_RING)>.1F?HOT:BONE);
        if(!prop)return;
        // One dorsal keel continues into a folded, forked fluke.
        boolean flat=f.frame()==TissueMorphProfile.Frame.DOLPHIN;
        float crest=y+.46F*h+k*(.72F+.082F*beat);
        link(o,x,y,z,e,crest,b+.35F*k,.26F*k,.67F*k,0x27868f);
        if(!dense)link(o,e,crest,b+.35F*k,e,v,b-.23F*k,.18F*k,.51F*k,0x174658);
        if(!dense)link(o,x,y+.31F*h,z+.22F*d,e,crest,b+.35F*k,.121F*k,.14F*k,0x61d4c2);
        for(int s=-1;s<=1;s+=2){
            float tip=t+k*(.21F*kick+(flat?1.01F:.28F)*s),high=u+k*(flat?.31F*s:s>0?1.01F:-.70F);
            link(o,t,u,c,tip,high,c-.71F*k,(flat?.62F:.24F)*k,(flat?.23F:.56F)*k,0x339baa);
            link(o,t,u,c+.17F*k,tip,high,c-.51F*k,.14F*k,.171F*k,ICE);
            if(dense)continue;
            link(o,x+s*.17F*w,y,a,e+s*.19F*k,v,b,.12F*k,.10F*k,0x53b6ae);
            link(o,e+s*.19F*k,v,b,t,u,c,.12F*k,.10F*k,0x47a697);
        }
    }
    private void carapace(){
        boolean shell=has(ROLLING_SHIELD),cast=has(ECDYSIAL_COMPLEX);
        float shield=.12F*hit+.18F*pulse(ROLLING_SHIELD);
        float split=cast?.24F*peel+.16F*pulse(ECDYSIAL_COMPLEX):0;
        int color=has(OSTEODERM)?0xbca383:0x855e61;
        for(int s=-1;s<=1;s+=2){
            float rib=x+s*(w*.42F+k*(.37F+split)),rise=y+.37F*h+(.21F+shield+split)*k;
            float at=z-.17F*d;
            link(o,x+s*.11F*w,y+.14F*h,z,rib,rise,at,.61F*k,.55F*k,HIDE);
            if(shell||cast){
                float lip=rib+s*(.19F-.12F*shield)*k;
                link(o,rib,rise,at,rib-s*.47F*k,rise+.29F*k,at-.74F*k,.82F*k,.32F*k,color);
                link(o,rib,rise,at,rib+s*.11F*k,rise-.10F*k,z+.54F*d,.74F*k,.37F*k,PLATE);
                if(!dense)link(o,rib,rise,at,lip,y+.09F*h,at-.38F*k,.43F*k,.55F*k,color);
                if(!dense)link(o,rib,rise,at+.28F*k,lip,y+.02F*h,at+.22F*k,.46F*k,.68F*k,0x946659);
                if(!dense)link(o,rib,rise,at+.51F*k,lip-s*.15F*k,y-.13F*h,at+.61F*k,.38F*k,.54F*k,color);
                if(cast&&!dense)link(o,rib,rise,at,rib-s*.29F*k,rise+.24F*k,at-.72F*k,.18F*k,.23F*k,peel>.1F?HOT:BONE);
            }
            if(has(QUILL_FIELD))for(int i=0;i<(dense?1:3);i++){
                float rake=.28F+.065F*i+.14F*beat+.16F*pulse(QUILL_FIELD);
                float start=at+(.23F-.19F*i)*k;
                link(o,rib,rise-.02F*k,start,rib+s*rake*k,rise+(.69F-.12F*i+shield)*k,start-.53F*k,
                        .141F*k,.178F*k,i==1?0xcc7453:BONE);
            }
        }
    }
    private void silkDucts(){
        float tension=.068F*beat+.13F*pressure;
        for(int s=-1;s<=1;s+=2){
            // Two sacs hang outside the hind ribs. Their ducts share the
            // actual hinge of the spinneret and fold toward each other.
            float p=x+s*(.42F*w+.37F*k),a=z+.10F*d;
            float r=p+s*(.16F+tension)*k,q=y+(.21F+.05F*beat)*k,b=z-.51F*d-.24F*k;
            float v=q+.17F*k,spread=(.25F+.17F*sin(time*.29F+s*.34F))*k;
            float tip=r+s*spread,reach=b-.66F*k;
            link(o,x+s*.12F*w,y,z,p,q,a,.58F*k,.63F*k,HIDE);
            link(o,p,q,a,r,v,b,.57F*k,.68F*k,has(SILK_GLAND)?0xc8997a:PLATE);
            if(!dense)link(o,p,q+.22F*k,a,r,v+.26F*k,b,.34F*k,.28F*k,0x733b4a);
            if(!dense)link(o,p+s*.24F*k,q,a,r+s*.22F*k,v,b,.17F*k,.159F*k,0xeac59b);
            if(has(SPINNERET)){
                link(o,r,v,b,tip,v+.39F*k,reach,.38F*k,.41F*k,PLATE);
                if(!dense)link(o,tip,v+.39F*k,reach,tip-s*.25F*k,v+.71F*k,reach-.32F*k,.16F*k,.24F*k,BONE);
                if(!dense)link(o,r,v,b,r-s*.16F*k,v+.47F*k,reach+.17F*k,.17F*k,.21F*k,BONE);
            }
            if(has(ADHESIVE_PAPILLA)){
                float joint=p+s*.18F*k,jaw=a+.47F*k;
                link(o,p,q,a,joint,q-.28F*k,jaw,.28F*k,.36F*k,0x8b3e52);
                if(!dense)link(o,joint,q-.28F*k,jaw,p-s*.08F*k,q-.34F*k,jaw+.48F*k,.156F*k,.22F*k,0xe8c295);
            }
        }
    }
    private void abdomen(){
        float flex=.068F*beat+.13F*pressure;
        float span=k*(.59F+flex+.15F*(has(BROOD_POUCH)?1:0));
        float y0=y-.19F*h-.04F*k,z0=z-.41F*d;
        float y1=y0+(.054F-.05F*beat)*k,z1=z0-.58F*k;
        int tissue=has(INK_SAC)?0x392d54:0x823948;
        link(o,x,y,z-.16F*d,x,y1,z1,span*1.32F,span,DARK);
        for(int s=-1;s<=1;s+=2){
            float q=x+s*.31F*span;
            link(o,x,y0,z0,q,y1,z1,.48F*span,.67F*span,tissue);
            if(dense)continue;
            if(has(INK_SAC)){
                float tip=q+s*k*(.097F+.093F*sin(time*.39F+s));
                link(o,q,y1,z1,tip,y1+.066F*k,z1-.32F*k,.143F*k,.179F*k,PLATE);
                link(o,tip,y1+.066F*k,z1-.32F*k,tip-s*.051F*k,y1+.03F*k,z1-.48F*k,
                        .112F*k,.105F*k,0x72489a);
            }
            if(has(BROOD_POUCH)||has(BUDDING_DISC)){
                float pad=span*(s==side?.63F:.42F);
                link(o,q,y1,z1,q+s*.24F*k,y1+.25F*k,z1-.21F*k,pad,pad,has(BUDDING_DISC)?RED:PLATE);
            }
        }
    }
    // Glands and circulatory organs live inside the flank. The same two
    // flexible ribs open under pressure instead of spawning a row of sacs.
    private void flanks(){
        boolean line=has(LATERAL_LINE),electric=has(ELECTRIC_ORGAN);
        boolean recovery=has(HEMATOPOIETIC_MARROW)||has(BLASTEMA_NICHE)||has(THYMIC_ORGAN)||has(LYMPH_NODE_CHAIN);
        boolean pump=has(HEPATIC_LOBE)||has(NEPHRIC_FILTER)||has(MALPIGHIAN_TUBULE)||has(ADRENAL_COMPLEX);
        boolean shell=has(CHROMATOPHORE)||has(MUCUS_SHEATH)||has(COUNTERCURRENT_RETE);
        if(!line&&!electric&&!recovery&&!pump&&!shell&&!has(ALARM_GLAND))return;
        for(int s=-1;s<=1;s+=2){
            float beatS=sin(time*.18F+.49F*s);
            float fl=x+s*(.44F*w+k*(.035F*beatS+.053F*pressure));
            float from=z+.32F*d,to=z-.41F*d;
            if(shell){
                float thickness=(has(MUCUS_SHEATH)?.241F:.167F)*k;
                int color=has(CHROMATOPHORE)?tint(beatS):has(MUCUS_SHEATH)?0x667e81:0x854552;
                link(o,x+s*.32F*w,y,from,fl,y-.085F*k,to,thickness,.57F*k,color);
                if(!dense)link(o,fl,y+.19F*k,from,fl,y+.16F*k,to,.13F*k,.15F*k,has(COUNTERCURRENT_RETE)?0xd68058:0x96c2c0);
            }
            if(recovery||pump){
                float pulse=(.32F+.04F*beatS+.081F*pressure)*k;
                float rise=(has(THYMIC_ORGAN)?.213F:has(NEPHRIC_FILTER)?-.19F:.012F)*k;
                int core=has(BLASTEMA_NICHE)?RED:has(HEMATOPOIETIC_MARROW)?BONE:has(HEPATIC_LOBE)?0x8c3440:
                        has(NEPHRIC_FILTER)?0x945b76:has(ADRENAL_COMPLEX)?0xd69344:has(MALPIGHIAN_TUBULE)?0xc7a969:0xd88b86;
                link(o,x+s*.21F*w,y,from,fl,y+rise,z,pulse,.37F*k,HIDE);
                link(o,fl,y+rise,z,fl-s*.13F*k,y+.054F*k,to,.215F*k,pulse,core);
                if(!dense)link(o,fl,y+rise,z,fl+s*.105F*k,y+rise+.076F*k,z-.17F*k,pulse*.71F,.16F*k,pressure>.45F?HOT:core);
                if(!dense&&has(LYMPH_NODE_CHAIN))link(o,fl,y+rise,z,fl,y+.11F*k,from,.144F*k,.13F*k,0x9b8694);
            }
            if(line||electric){
                float x0=x+s*(.51F*w+.48F*k),droop=y+(.14F+.046F*stride)*k;
                float chin=x+s*(.43F*w+.27F*k),tail=x+s*(.45F*w+.36F*k);
                float high=droop+.22F*k,rear=to-.31F*k;
                link(o,x+s*.21F*w,y,from,x0,droop,z,.35F*k,.39F*k,0x185061);
                if(!dense)link(o,chin,droop,from,x0,droop,z,.31F*k,.35F*k,0x246d79);
                link(o,x0,droop,z,tail,high,rear,.34F*k,.37F*k,0x206071);
                if(!dense)link(o,x0+s*.144F*k,droop,z,chin+s*.141F*k,droop,from,.13F*k,.093F*k,electric?0xf3bf53:ICE);
                link(o,x0+s*.144F*k,droop,z,tail+s*.152F*k,high,rear,.143F*k,.11F*k,ICE);
                if(line){
                    float fold=.24F*stride+.32F*pressure+.12F*beat;
                    float tip=x0+s*k*(.59F+.04F*beat),top=high+(.26F+fold)*k;
                    link(o,x0,droop,z,tip,top,rear-.41F*k,.42F*k,.18F*k,0x3a99b2);
                    if(!dense)link(o,x0,droop,z,tip,top-.22F*k,rear-.07F*k,.43F*k,.14F*k,0x205571);
                    if(!dense)link(o,x0,droop,z,tip,top+.065F*k,rear-.51F*k,.115F*k,.141F*k,0x71d7cd);
                }
                if(!dense&&electric)for(int i=-1;i<=1;i++)o.box(x0+s*.08F*k,droop,z+i*.135F*k,.18F*k,.31F*k,.092F*k,
                        .21F,0,-.18F*s,pulse(ELECTRIC_ORGAN)>.18F?ICE:0xb79559);
            }
            if(has(ALARM_GLAND)){
                float vent=.181F+.096F*pulse(ALARM_GLAND);
                link(o,x+s*.18F*w,y,to,fl,y+.24F*k,to-.27F*k,vent*k,.17F*k,0xb95846);
                if(!dense)link(o,fl,y+.24F*k,to-.27F*k,fl,y+.31F*k,to-.38F*k,.131F*k,.115F*k,HOT);
            }
        }
    }
    private static int tint(float wave){
        return (106+(int)(wave*43))<<16|(85-(int)(wave*15))<<8|107-(int)(wave*30);
    }
    void face(Cell out,float cx,float cy,float cz,float width,float height,float depth){
        if(!bind(out,cx,cy,cz,width,height,depth))return;
        boolean emit=has(ADHESIVE_PAPILLA)||has(VENOM_GLAND)||has(CORROSIVE_GLAND)||has(BIPARTITE_REACTOR);
        boolean detect=has(ELECTRORECEPTOR)||has(INFRARED_PIT)||has(OLFACTORY_TURBINATE)||has(SALT_GLAND);
        for(int s=-1;s<=1;s+=2){
            float a=x+s*.28F*w,v=y+.091F*h,t=z+.25F*d;
            if(has(ECHOLOCATION)){
                float ear=x+s*(.59F*w+.124F*k*pressure);
                float top=y+.55F*h+k*(.28F+.14F*beat);
                link(o,a,v,z,ear,top,z-.29F*k,.238F*k,.274F*k,PLATE);
                if(!dense)link(o,a,v,z+.137F*k,ear,top,z-.17F*k,.133F*k,.132F*k,pressure>.1F?HOT:0xc44a52);
            }
            if(has(COMPOUND_EYE)){
                float eye=x+s*.52F*w;
                link(o,a,v,t,eye,v+.12F*k,t+.14F*k,.3F*k,.33F*k,dense?0xdf7349:DARK);
                if(!dense)for(int i=0;i<3;i++)o.box(eye+s*.071F*k,v+(.13F+.089F*(i%2))*k,t+(.162F-.116F*i)*k,
                        .105F*k,.11F*k,.102F*k,0,0,.29F*s,i==1?HOT:0xdf7349);
            }
            if(detect){
                float nose=x+s*(has(OLFACTORY_TURBINATE)?.19F:.36F)*w;
                float length=has(OLFACTORY_TURBINATE)?.58F:has(SALT_GLAND)?.17F:.34F;
                float up=y-(.13F-.041F*beat)*h;
                float reach=z+.47F*d+k*length;
                link(o,a,y-.05F*h,z,nose,up,reach,.173F*k,.162F*k,PLATE);
                link(o,nose,up,reach,nose+s*.048F*k,up-.05F*k,reach+.091F*k,.12F*k,.107F*k,
                        has(ELECTRORECEPTOR)?ICE:has(INFRARED_PIT)?HOT:has(SALT_GLAND)?BONE:DARK);
                if(!dense&&has(ELECTRORECEPTOR))link(o,nose,up,reach,nose+s*.12F*k,up-.16F*k,reach+.097F*k,.058F*k,.061F*k,0x76bdc7);
            }
            if(emit){
                float angle=.083F*sin(time*.42F+s)+.154F*pressure;
                float mandible=x+s*(.49F*w+angle*k),low=y-.24F*h;
                float reach=z+.48F*d+(.26F+.26F*pressure)*k;
                int tint=has(ADHESIVE_PAPILLA)?0xc4a894:has(CORROSIVE_GLAND)?0xafcc47:has(BIPARTITE_REACTOR)?0xeb792f:0x95b757;
                link(o,a,v,z-.14F*d,mandible,low,z+.18F*d,.26F*k,.31F*k,tint);
                link(o,mandible,low,z+.18F*d,mandible-s*.083F*k,low+angle*k,reach,.166F*k,.137F*k,HIDE);
                if(!dense)link(o,mandible-s*.083F*k,low+angle*k,reach,mandible-s*.109F*k,low-.11F*k,reach+.13F*k,.11F*k,.12F*k,tint);
                if(!dense&&has(BIPARTITE_REACTOR))link(o,a,v,z,mandible,low+.14F*k,z+.13F*d,.17F*k,.21F*k,pressure>.18F?HOT:0xa13442);
            }
        }
        o=null;
    }
    void pad(Cell out,float cx,float cy,float cz,float width,float height,float depth){
        if(growth<.035F||!has(SETAL_PAD)||Math.min(width,Math.min(height,depth))<=.06F)return;
        float a=Math.min(width,depth)*growth;
        float thick=Math.min(.17F*height,.23F*a);
        for(int i=-1;i<=1;i+=2)
            out.box(cx+i*.29F*width,cy-.5F*height+thick*.64F,cz+.15F*depth,.68F*a,thick,depth*1.11F,
                    0,i*.095F,0,0xaf8467);
    }
}
