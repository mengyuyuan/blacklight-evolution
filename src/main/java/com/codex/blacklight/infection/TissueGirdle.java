package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueLineage.ramp;
import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueMolt.link;
import static com.codex.blacklight.infection.TissueMorphProfile.Frame.*;
import com.codex.blacklight.infection.TissueStride.Cell;

/** A native shoulder, fin base or mantle, in the animated local frame.
 * Every fork starts on a shared hinge. No detached ornaments or second feet. */
final class TissueGirdle {
    private static final int MUSCLE=0x701c31,HOT=0xff3528,ICE=0x75fff3;
    private final TissueMorphProfile profile;
    private final TissueMorphProfile.Frame frame;
    private final TissueAdaptationState state;
    private final Cell o;
    private final int side,accent;
    private final float progress,peel,spasm,pulse,step,hit,drive;
    private float x,y,z,k,ox,oy,oz;
    TissueGirdle(Cell out,TissueMorphProfile profile,TissueAdaptationState state,int side,
                  float progress,float peel,float spasm,float beat,float gait,float hit){
        o=out;this.profile=profile;this.state=state;this.side=side;
        frame=profile.frame();this.progress=progress;this.peel=peel;this.spasm=spasm;
        pulse=beat;step=gait;this.hit=hit;drive=profile.active()==null?hit:Math.min(1,hit*1.31F);
        accent=switch(state.habitat()){
            case WATER -> 0x3fb5b7;
            case CAVE -> 0xad7eca;
            case FROST -> 0xa6ceef;
            case NETHER -> 0xed692a;
            default -> frame.edge;
        };
    }
    void draw(float cx,float cy,float cz,float w,float h,float d){
        float gauge=Math.min(Math.max(w,.63F*h),Math.min(h*1.08F,d*1.13F));
        float mature=state.stage()==1?.59F:state.stage()==2?.81F:1;
        float carry=state.stage()==1?0:state.elite()?.24F:.40F;
        float grip=gauge*(carry+(mature-carry)*ramp((progress-.21F)/.46F));
        if(state.trait()==TissueAdaptationState.Trait.GRIP&&grip>.025F)tethers(cx,cy,cz,w,h,d,grip);
        for(int s=-1;s<=1;s+=2){
            float t=progress-(s==side?0:.052F);
            float open=carry+(mature-carry)*ramp((t-.05F)/.31F);
            if(open<.02F)continue;
            float g=gauge*open;
            float spread=state.branch()==2?1.12F:state.branch()==1?(s==side?1.17F:.74F):1;
            float bob=.051F*pulse+.064F*step*s+.076F*spasm*s;
            // Rooted within the trunk even when its cross section is much
            // thinner than the length (e.g. cod, endermen, tethered fins).
            x=cx+s*w*.23F;y=cy+h*.17F;z=cz-.12F*d;
            float ax=cx+s*(.31F*w+(.105F+.19F*peel)*g),ay=cy+.26F*h+g*(.112F+.27F*peel+bob);
            float az=cz-d*.23F-g*(.05F+.093F*peel);
            link(o,cx+.048F*s*w,cy+.09F*h,cz-.06F*d,ax,ay,az,.264F*g,.246F*g,HIDE);
            link(o,x,y,z,ax,ay+.14F*g,az,.12F*g,.141F*g,peel>.38F?HOT:accent);
            float emerged=carry+(mature-carry)*ramp((t-.24F)/.51F);
            if(emerged<.025F)continue;
            k=gauge*emerged*spread*(state.elite()?1.07F:.96F);
            ox=ax;oy=ay;oz=az;
            float span=frame.span,up=frame.rise,sweep=frame.sweep;
            float flex=bob+.075F*s*step;
            // Each species grows from the moving load path of its native
            // skeleton. A fluke folds back, a clavicle swings forward.
            switch(frame.build){
                case YOKE,TUSK,FORGE -> {
                    boolean tusk=frame.build==TissueMorphProfile.Build.TUSK;
                    float lean=tusk?.21F:.046F;
                    shaft(s*(.24F*span+.086F*hit),up*(tusk?-.15F:.24F)+flex,.14F+.21F*hit,.37F,.31F,PLATE);
                    band(s*.13F,.11F,lean,.30F,.24F,accent);
                    shaft(s*(.19F*span-.13F*hit),tusk?.24F:.16F-.24F*hit,sweep*(.51F+.24F*hit),.218F,.22F,tusk?BONE:HIDE);
                    shaft(-s*.15F,up*(.18F-.15F*hit),.18F,.116F,.15F,frame==IRON_GOLEM?accent:BONE);
                }
                case BIRD -> {
                    float fly=.21F*pulse+.13F*step*s+.21F*peel;
                    shaft(s*.73F*span,.37F+fly,-.17F,.224F,.21F,HIDE);
                    float ex=x,ey=y,ez=z;
                    shaft(s*.43F,.047F+fly,-.47F,.202F,.21F,accent);
                    for(int i=0;i<4;i++){
                        float n=i/3F;
                        float q=ex+(x-ex)*n,v=ey+(y-ey)*n,b=ez+(z-ez)*n;
                        link(o,q,v,b,q+s*(.09F+.29F*n)*k,v-(.53F-.15F*n)*k,b-(.65F+.38F*n)*k,
                                .31F*k,.126F*k,i==1?accent:i==2?HIDE:0xbfa798);
                    }
                }

                case SADDLE,SNOW -> {
                    // Broad overlapping vanes share their base with the neck.
                    for(int i=0;i<3;i++){
                        float l=(.63F-.093F*i)*sweep;
                        link(o,ax,ay,az,ax+s*k*span*(.08F+.13F*i),ay+k*(up*(.49F-.19F*i)+flex),
                                az-k*l,.185F*k,.188F*k,i==0?accent:i==2?PLATE:MUSCLE);
                    }
                    shaft(s*.11F*span,.49F*up+flex,-.63F*sweep,.143F,.186F,HIDE);
                    shaft(-s*.05F,.11F*up-.18F*hit,-.27F*sweep,.127F,.121F,accent);
                }
                case SHELL,BURROW,HINGE -> {
                    float rise=up*(.18F+.23F*peel+.11F*drive);
                    shaft(s*.18F*span,rise+flex,-.12F,.38F,.37F,PLATE);
                    band(0,.14F,-.17F,.39F,.19F,accent);
                    shaft(s*.165F*span,-.19F+flex,-.48F*sweep,.44F,.22F,DARK);
                    shaft(-s*.06F,-.16F,-.11F,.34F,.11F,frame==POLAR_BEAR?BONE:accent);
                }
                case WEB,COIL,LEAPER -> {
                    boolean low=frame.build==TissueMorphProfile.Build.COIL;
                    shaft(s*.4F*span,.23F*up+flex,-.26F,.148F,.155F,HIDE);
                    band(s*.07F,.035F,.04F,.175F,.158F,accent);
                    shaft(s*(.31F-.18F*drive),-.28F+.09F*pulse,(low?-.57F:.41F)*sweep,.098F,.119F,MUSCLE);
                    shaft(-s*.046F,-.154F*up,(low?-.19F:.29F)+.18F*hit,.076F,.086F,BONE);
                }
                case RIB,COWL,CARRION,HUNCH,ECHO -> {
                    boolean hood=frame.build==TissueMorphProfile.Build.COWL;
                    float reach=hood?.24F:frame==WARDEN?.64F:.47F;
                    float spreadX=(.21F+.17F*drive)*span;
                    for(int j=0;j<2;j++){
                        float dy=(hood?.48F:-.05F)-.24F*j;
                        float ax1=ax+s*k*spreadX,ay1=ay+k*(dy*up+flex),az1=az+k*reach*.48F;
                        link(o,ax,ay,az,ax1,ay1,az1,.19F*k,(hood?.33F:.13F)*k,HIDE);
                        link(o,ax1,ay1,az1,ax1-s*.107F*k,ay1+(.122F-.12F*hit)*k,az1+k*reach*sweep,
                                .13F*k,(hood?.27F:.117F)*k,j==1?accent:frame==WARDEN?0x2f818b:BONE);
                    }
                    shaft(s*spreadX,up*(hood?.48F:-.05F)+flex,reach*.48F,.133F,.16F,MUSCLE);
                    shaft(s*.092F,.39F*up,-.16F*sweep,.134F,.13F,accent);
                }
                case STING,FUSE,GEL,BELL -> {
                    float pump=.048F*pulse+.132F*drive;
                    float a=.29F+pump;
                    shaft(s*span*.21F,up*(.18F+pump),-.37F*sweep,a+.05F,a,HIDE);
                    band(0,.12F,-.04F,a,.165F,accent);
                    shaft(-s*.08F,frame==BEE?-.09F:.16F*up,-.29F*sweep,a*.84F,a*.73F,MUSCLE);
                    shaft(-s*.064F,frame==BEE?-.19F:.122F,-.16F*sweep,a*.58F,.137F,accent);
                }
                case MOTH,RAY,DRAKE,CETACEAN,SHOAL -> {
                    boolean fin=frame.build==TissueMorphProfile.Build.SHOAL||frame==DOLPHIN;
                    float flap=flex+.12F*pulse+.18F*peel;
                    float spreadX=span*(fin?.21F:.49F);
                    shaft(s*spreadX,up*.21F+flap,-.22F,.15F,.163F,HIDE);
                    float ex=x,ey=y,ez=z;
                    shaft(s*spreadX*.76F,flap-.18F*drive,-.41F*sweep,.121F,.156F,accent);
                    link(o,ax,ay,az,x,y,z,.285F*k,.083F*k,frame==ENDER_DRAGON?0x664365:PLATE);
                    link(o,ax,ay,az,ex+s*.04F*k,ey-.15F*k,ez-.44F*sweep*k,.25F*k,.092F*k,MUSCLE);
                    link(o,ex,ey,ez,x,y+.065F*k,z,.074F*k,.063F*k,frame==ALLAY?ICE:BONE);
                }
                case SQUID,TRIAD -> {
                    float droop=frame==WITHER?.17F:-.39F;
                    shaft(s*.33F*span,up*(.22F+flex),-.24F,.226F,.21F,accent);
                    shaft(s*(.27F+.17F*step),droop+flex,-.36F*sweep,.157F,.174F,PLATE);
                    shaft(s*.14F,-.22F*up,(-.24F+.43F*hit)*sweep,.114F,.127F,MUSCLE);
                    shaft(-s*.14F,-.075F+.114F*pulse,.26F,.088F,.096F,frame==GLOW_SQUID?ICE:BONE);
                }
                case LENS,WISP,MANTIS -> {
                    float openAngle=.19F*peel+.14F*hit;
                    shaft(s*(.26F+openAngle)*span,.33F*up+flex,-.201F,.157F,.197F,DARK);
                    band(s*.052F,.03F,.01F,.195F,.203F,accent);
                    shaft(-s*.12F,.34F*up+flex,.09F*sweep,.151F,.15F,PLATE);
                    shaft(-s*.12F,.12F-.21F*drive,.16F*sweep,.09F,.122F,frame==BLAZE?HOT:accent);
                }
                case SPRINTER,GENERIC -> {
                    shaft(s*.19F*span,up*(.23F+flex),-.38F*sweep,.211F,.237F,DARK);
                    band(s*.082F,.076F,-.014F,.176F,.173F,accent);
                    shaft(s*.07F,up*(.12F-.26F*hit),-.45F*sweep,.165F,.18F,HIDE);
                    shaft(-s*.086F,-.155F+flex,-.19F*sweep,.10F,.14F,accent);
                }
            }
            organ(s);
            if(state.armored()){
                link(o,ax,ay+.097F*k,az,ox+s*.21F*k,oy+.35F*k,oz-.087F*k,.37F*k,.34F*k,PLATE);
                link(o,ax,ay+.15F*k,az,ox+s*.26F*k,oy+.42F*k,oz-.066F*k,.29F*k,.16F*k,0xb49980);
            }
            if(state.elite())elite(s,ramp((t-.44F)/.36F));
        }
    }

    // Paired oral grasping cords wrap forwards from the lower thorax. Their
    // free ends clear a narrow muzzle instead of disappearing behind it.
    private void tethers(float cx,float cy,float cz,float w,float h,float d,float g){
        boolean small=frame==ALLAY||frame==BEE;
        float reach=(small?1.62F:profile.fluid()?1.31F:1.16F)+.52F*drive;
        for(int s=-1;s<=1;s+=2){
            float sway=.081F*step*s+.089F*pulse;
            float elbow=cx+s*(.46F*w+g*(.27F+.076F*peel));
            float level=cy-(small?.21F:.06F)*h+g*sway;
            float front=cz+.51F*d;
            float x1=elbow+s*g*(.27F-.27F*drive);
            float y1=level+g*(.20F+.159F*step*s);
            float z1=front+g*reach*.64F;
            float palm=x1-s*g*(.22F+.16F*hit);
            float y2=y1+g*(.28F+.124F*pulse);
            float z2=front+g*reach;
            link(o,cx+.19F*s*w,cy,cz+.15F*d,elbow,level,front,.254F*g,.27F*g,HIDE);
            link(o,elbow,level,front,x1,y1,z1,.173F*g,.194F*g,MUSCLE);
            link(o,elbow,level+.071F*g,front,x1,y1+.086F*g,z1,.092F*g,.096F*g,RED);
            link(o,x1,y1,z1,palm,y2,z2,.153F*g,.142F*g,0xc85259);
            link(o,palm,y2,z2,palm-s*.146F*g,y2+.06F*g,z2+.113F*g,.086F*g,.117F*g,BONE);
        }
    }

    private void shaft(float dx,float dy,float dz,float width,float depth,int rgb){
        float tx=x+dx*k,ty=y+dy*k,tz=z+dz*k;
        link(o,x,y,z,tx,ty,tz,width*k,depth*k,rgb);
        x=tx;y=ty;z=tz;
    }
    private void band(float dx,float dy,float dz,float width,float depth,int rgb){
        link(o,x,y,z,x+dx*k,y+dy*k,z+dz*k,width*k,depth*k,rgb);
    }
    private void organ(int s){
        var organ=profile.organ();
        if(organ==null||state.trait()==TissueAdaptationState.Trait.GRIP)return;
        float a=.76F+.24F*profile.strength(),m=profile.active()==organ?drive:hit*.58F;
        switch(organ){
            case CARAPACE,OSTEODERM,NACRE -> {
                shaft(s*.12F,.06F,-.24F*a,.305F,.188F,PLATE);
                band(0,.063F,-.19F,.228F,.159F,organ==TissueCore.NACRE?0xc9e3f5:BONE);
            }
            case GILL_LAMELLA,GILL_RAKER,AIRFLOW,TRACHEA,BOOK_LUNG,LUNG -> {
                for(int n=0;n<3;n++){
                    float tip=.18F+.087F*pulse+.081F*m;
                    band(s*(tip+.035F*n),(.26F-n*.17F)*a,-.35F+.055F*n,.129F,.073F,
                            n==1?MUSCLE:state.habitat()==TissueAdaptationState.Habitat.WATER?ICE:accent);
                }
            }
            case HYDROSTAT,TENDON,HYDRAULIC,SADDLE,MUSCLE -> {
                link(o,ox,oy,oz,x,y,z,.128F*k,.134F*k,MUSCLE);
                band(s*.064F,.087F+.082F*m,-.18F*a,.136F,.09F,RED);
            }
            case GIZZARD,FERMENT,ABSORPTIVE,PANCREAS,CROP,FAT,EXTRAORAL -> {
                float pump=.32F+.036F*pulse+.091F*m;
                shaft(s*.048F,.105F,-.065F,pump,pump*.94F,MUSCLE);
                band(s*.091F,.04F,0,pump*.75F,pump*.69F,organ==TissueCore.EXTRAORAL?0xf7793c:0xb86c55);
            }
            case HEART,BRANCHIAL_HEART,SPLEEN,VASCULAR -> {
                float pump=.204F+.067F*pulse+.065F*m;
                link(o,ox,oy,oz,x,y,z,pump*k,.118F*k,MUSCLE);
                band(s*.06F,.13F,-.034F,pump,pump,RED);
                band(s*.081F,.18F,-.032F,pump*.43F,pump*.47F,HOT);
            }
            case TONGUE,PHARYNX,JAW -> {
                float open=.07F+.04F*pulse+.108F*m;
                band(.025F*s,.08F+open,.24F,.11F,.088F,BONE);
                band(.025F*s,-.08F-open,.24F,.11F,.083F,BONE);
                band(-s*.14F,-.071F,.4F+.38F*m,.098F,.087F,RED);
            }
            case CHELA,GRASP -> {
                float gap=.15F-.094F*m+.028F*pulse;
                for(int n=-1;n<=1;n+=2)band(n*gap,-.12F,.235F,.109F,.12F,BONE);
            }
            case BLADE,CREST,HORN -> {
                shaft(s*.079F,.154F,.24F*a,.137F,.207F,accent);
                shaft(-s*.123F,-.084F-.16F*m,.293F*a,.08F,.115F,BONE);
            }
            case CLUB -> {
                shaft(s*.089F,-.14F-m*.13F,.16F,.345F,.34F,PLATE);
                band(0,-.09F,.12F,.309F,.30F,BONE);
            }
            case CNIDOCYTE -> {
                band(s*.072F,.07F,.036F,.227F,.211F,0x9cbe4a);
                band(-s*.082F,-.27F,.32F+.18F*m,.069F,.094F,0xbfe274);
            }
            default -> {}
        }
    }

    private void elite(int s,float emerge){
        if(emerge<.035F)return;
        float length=k*emerge;
        float turn=frame.build==TissueMorphProfile.Build.SQUID?-.59F:
                frame.build==TissueMorphProfile.Build.TRIAD?.58F:-.17F;
        float a=ox+s*length*frame.span*(.38F+.085F*step*s);
        float b=oy+length*frame.rise*(.46F+.093F*pulse-.13F*drive);
        float c=oz-length*(.39F+.17F*frame.sweep);
        float endX=a+s*length*(.217F+.123F*drive),endY=b+length*(turn+.117F*pulse);
        float endZ=c+length*(-.32F*frame.sweep+.39F*drive);
        link(o,ox,oy,oz,a,b,c,.205F*length,.183F*length,DARK);
        link(o,a,b,c,endX,endY,endZ,.168F*length,.159F*length,MUSCLE);
        o.box(a,b,c,.219F*length,.204F*length,.235F*length,.14F,s*.11F,.08F,frame==WARDEN?ICE:HOT);
        link(o,endX,endY,endZ,endX-s*.12F*length,endY-.24F*length,endZ+.254F*length,
                .12F*length,.114F*length,BONE);
    }
}
