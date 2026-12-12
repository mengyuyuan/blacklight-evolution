package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueLineage.ramp;
import static java.lang.Math.max;
import static java.lang.Math.min;

/**
 * Living growth on a foreign skeleton. All positions are relative to the native
 * cube, after the host renderer has finished its animation. No source geometry
 * is consumed. Metadata-only adapters get the same contours without posing
 * or editing the foreign model. This object lasts one draw of one actor.
 */
final class TissueExomorph {
    private static final int MARROW=0xe6bc96, MEAT=0x8b2940, GUM=0xbc5262, LIT=0xff3528;
    private static final TissueAdaptation.Shift STILL=new TissueAdaptation.Shift(1,1,1,0,0,0);
    private final Mode mode;
    private final int lead,flesh,edge,streak;
    private final boolean lean,heavy,runner,swollen,ape,beast;
    private final float mass,g,k,breath,bite,coil,drive,clock,pace;
    private boolean metadata;
    private int trunkIndex=-1,legs;
    private Node slot,root;
    private float w,h,d,unit;
    private TissueStride.Cell sink;
    private static float sin(float n){return (float)Math.sin(n);}
    static boolean accepts(String id,Mode mode){
        if(id==null||id.startsWith("minecraft:")||id.indexOf(':')<=0||id.endsWith(":"))return false;
        return switch(mode){
            case UPRIGHT,QUADRUPED,WINGED,MANY_LEGGED,SWIMMER,MANTLE,LIMBLESS,SEGMENTED -> true;
            default -> false;
        };
    }
    TissueExomorph(String id,Mode mode,TissueLineage f,int variant,long age,float stage,float time,float hit,float speed,float wet){
        this.mode=mode;
        lead=f.side()<0?-1:1;
        lean=variant==1;
        heavy=variant==2;
        runner=id.endsWith("_hound")||id.endsWith(":hound")||id.endsWith("_wolf");
        swollen=id.endsWith("creeper");
        ape=id.endsWith("gorilla")||id.endsWith("mutant_zombie");
        beast=id.endsWith("bear")||id.endsWith("ravager");
        boolean cold=id.contains("sculk");
        boolean fungus=id.startsWith("spore:");
        flesh=cold?0x244554:fungus?0x603346:swollen?0x523340:beast?0x573343:0x502b40;
        edge=cold?0x528a98:fungus?0xc37d61:swollen?0xa07a67:beast?0x95716a:0x876278;
        streak=cold?0x65d2c7:fungus?0xff935e:RED;
        clock=Float.isFinite(time)?time:0;
        pace=speed;
        // A juvenile first changes proportions. Free ends grow out of the
        // skin after that. Meal-derived stage can accelerate either phase.
        g=ramp(stage*.94F+.43F*ramp((age-12000)/62000F));
        k=.06F+.94F*g;
        mass=.86F+.17F*f.bulk()+.12F*f.shell()+(heavy?.18F:lean?-.09F:0);
        breath=sin(clock*.138F+.83F*lead)*(.55F+.45F*f.heart());
        bite=g*(.14F+.08F*breath+.24F*f.jaw()+.55F*hit);
        coil=g*(.55F+.20F*f.grip()+.14F*f.radial()+.11F*wet+.10F*f.spring());
        drive=g*(hit+.09F*pace*sin(clock*.31F));
    }
    void structure(Plan plan,boolean metadata){
        this.metadata=metadata;
        if(plan!=null&&plan.mode()==mode&&!plan.joints().isEmpty()){
            trunkIndex=plan.joints().get(0).index();legs=plan.legs();
        }
    }
    void anchor(Node slot,Node root){this.slot=slot;this.root=root;}
    private static boolean sane(float w,float h,float d){
        return Float.isFinite(w+h+d)&&min(w,min(h,d))>=0&&max(w,max(h,d))<=160&&w+h+d>.15F;
    }
    TissueAdaptation.Shift pose(Joint j,float w,float h,float d,boolean layered){
        if(layered||metadata||!sane(w,h,d)||g<=.002F)return STILL;
        int side=j.side();
        float major=side==lead?1:.45F;
        return switch(j.role()){
            case TRUNK -> j.index()!=trunkIndex?STILL:new TissueAdaptation.Shift(
                    1+g*(heavy?.19F:lean?-.06F:.06F),1,1+g*(mode==Mode.UPRIGHT?.22F:.12F),.09F*g,0,0);
            case ARM -> j.order()>1?STILL:new TissueAdaptation.Shift(
                    1+.18F*mass*g*major,1+(ape?.08F:.23F)*coil*major,1+.16F*mass*g,-.08F*g*major,0,-.10F*g*side);
            case HEAD -> new TissueAdaptation.Shift(1+(heavy?.14F:lean?-.05F:.03F)*g,1,
                    1+(runner?.25F:.10F)*g,.045F*g,0,lead*.038F*g);
            case LEG -> h<max(w,d)?STILL:new TissueAdaptation.Shift(1+.16F*mass*g,1,1+.12F*g,0,0,0);
            case WING -> new TissueAdaptation.Shift(1+.25F*coil,1,1+.15F*g,0,0,.07F*side*g);
            case TAIL,FIN,TENTACLE -> new TissueAdaptation.Shift(1+.14F*g,1,1+.17F*g,0,0,0);
            default -> STILL;
        };
    }
    private void block(int c,float x,float y,float z,float a,float b,float length,float p,float yaw,float roll){
        if(min(a,min(b,length))>.01F&&Float.isFinite(x+y+z+a+b+length+p+yaw+roll))
            sink.box(x,y,z,a,b,length,p,yaw,roll,c);
    }
    private void ray(int c,float x,float y,float z,float u,float v,float t,float width,float height){
        float dx=u-x,dy=v-y,dz=t-z;
        float flat=dx*dx+dz*dz,len=(float)Math.sqrt(flat+dy*dy);
        if(!(len>.01F))return;
        block(c,(x+u)*.5F,(y+v)*.5F,(z+t)*.5F,width,height,len+.17F*min(width,height),
                -(float)Math.atan2(dy,Math.sqrt(flat)),flat==0?0:(float)Math.atan2(dx,dz),0);
    }
    private static boolean namedArm(String name){
        if(name==null)return false;
        for(int i=0;i<=name.length()-3;i++)if(name.regionMatches(true,i,"arm",0,3))return true;
        return false;
    }
    void draw(TissueStride.Cell out,Joint j,float width,float height,float depth){
        if(g<.002F||!sane(width,height,depth)||root==null||slot==null||trunkIndex<0)return;
        float span=max(root.w(),max(root.h(),root.d()));
        if(!(span>.1F&&span<=160)||max(width,max(height,depth))>4.5F*span)return;
        // Metadata may call unrelated spikes or facial feelers "claws".
        // A raised shoulder can sit well above a short chest. Only reject
        // unlabelled hands there, leaving named arms attached to their pose.
        if(j.role()==Role.ARM&&slot.y()<root.y()-.57F*root.h()&&!namedArm(slot.name()))return;
        int side=Math.abs(slot.x()-root.x())>.08F*root.w()?(slot.x()>root.x()?1:-1):j.side();
        if(side==0)side=(j.order()&1)==0?1:-1;
        sink=out;w=width;h=height;d=depth;
        unit=min(max(w,h),min(max(h,d),max(w,d)));
        boolean fore=slot.z()<root.z()-.08F*root.d();
        switch(j.role()){
            case TRUNK -> {
                if(j.index()!=trunkIndex)return;
                if(mode==Mode.UPRIGHT)ribcage();
                else if(mode==Mode.QUADRUPED)spine();
                else if(mode==Mode.WINGED&&legs>=4){spine();keel();}
                else abdomen();
            }
            case HEAD -> {if(j.order()==0)head();}
            case ARM -> {if(j.order()<2)arm(side);}
            case LEG -> {if(j.order()<8)leg(side,fore,j.order());}
            case WING -> {if(j.order()<2)wing(side);}
            case TAIL,FIN,TENTACLE,SEGMENT -> strand(j,side);
            default -> {}
        }
    }
    // A twisted sternum grows into a ventral mouth. The other half of
    // the chest, neck opening, and both original shoulder lines remain bare.
    private void ribcage(){
        float a=lead*w,b=min(w,1.25F*h)*mass*k;
        float back=-.43F*d-(.55F+.05F*breath)*b;
        ray(DARK,-.25F*a,-.32F*h,-.31F*d,.12F*a,.16F*h,back,.59F*b,.47F*b);
        ray(flesh,.12F*a,.16F*h,back,.29F*a,.48F*h+.13F*b,-.25F*d,.65F*b,.45F*b);
        ray(MEAT,.30F*a,.11F*h,back,.40F*a,.49F*h,-.28F*d,.16F*b,.19F*b);
        float x=.27F*a,y=-.04F*h,z=.47F*d+.19F*b;
        ray(flesh,-.23F*a,.39F*h,.30F*d,x,y,z,.58F*b,.43F*b);
        ray(DARK,x,y,z,.04F*a,-.34F*h,.36F*d,.46F*b,.41F*b);
        block(MEAT,x,y,z+.15F*b,.45F*b,.67F*b,.21F*b,.13F,0,lead*.34F);
        block(LIT,x,y,z+.27F*b,.13F*b,.47F*b,.08F*b,.13F,0,lead*.34F);
        for(int s=-1;s<=1;s+=2){
            float start=s*.44F*w;
            float tx=x+s*(.17F+.13F*bite)*b;
            ray(HIDE,start,.24F*h,.20F*d,tx,y+.23F*b,z,.29F*b,.32F*b);
            ray(flesh,tx,y+.23F*b,z,tx+.07F*s*b,y-.23F*b,z+.25F*b,.23F*b,.25F*b);
            for(int i=0;i<2;i++){
                float yy=y+(.14F-.22F*i)*b;
                ray(MARROW,tx+.04F*s*b,yy,z+.17F*b,tx-s*.11F*b,yy-.09F*b,z+.32F*b,.10F*b,.12F*b);
            }
        }
        float bx=.42F*a+lead*.24F*b;
        ray(MEAT,.36F*a,-.34F*h,.21F*d,bx,.03F*h,.24F*d,.28F*b,.30F*b);
        ray(HIDE,bx,.03F*h,.24F*d,.35F*a,.41F*h,-.17F*d,.34F*b,.41F*b);
        ray(edge,bx,.05F*h,.32F*d,.41F*a,.34F*h,.13F*d,.12F*b,.19F*b);
    }
    private void spine(){
        float b=min(w,1.25F*h)*mass*k;
        float top=.41F*h+b*((runner?.60F:swollen?.40F:.47F)+.06F*breath);
        float bend=lead*b*.10F,front=.32F*d;
        ray(DARK,0,.17F*h,-.39F*d,bend,top,.01F*d,.64F*b,.54F*b);
        ray(flesh,bend,top,.01F*d,0,.34F*h,.51F*d,.78F*b,.55F*b);
        ray(edge,bend,top+.21F*b,.01F*d,0,.45F*h+.09F*b,.49F*d,.23F*b,.16F*b);
        ray(MEAT,0,.32F*h,-.40F*d,bend,top+.19F*b,.01F*d,.24F*b,.18F*b);
        for(int s=-1;s<=1;s+=2){
            float x=.39F*s*w,tx=x+.23F*s*b;
            float high=.39F*h+.20F*b;
            ray(HIDE,x,.02F*h,-.33F*d,tx,.23F*h,.08F*d,.35F*b,.34F*b);
            ray(flesh,tx,.23F*h,.08F*d,x*.56F,high,front,.39F*b,.31F*b);
            ray(MEAT,tx,.27F*h,.11F*d,x*.48F,high+.11F*b,front,.18F*b,.14F*b);
            if(swollen){
                float q=b*(s==lead?.89F:.68F)*(1+.04F*breath);
                block(HIDE,tx,.29F*h,-.22F*d,.88F*q,1.05F*q,.99F*q,.26F,0,-.24F*s);
                block(MEAT,tx+s*.23F*q,.41F*h,-.18F*d,.69F*q,.84F*q,.75F*q,.22F,0,-.26F*s);
                block(streak,tx+s*.54F*q,.38F*h,-.13F*d,.13F*q,.57F*q,.37F*q,.22F,0,-.26F*s);
            }else{
                float peak=high+(s==lead?.36F:.19F)*b;
                ray(HIDE,x*.60F,high,front,x*.83F,peak,front-.22F*b,.23F*b,.29F*b);
                ray(edge,x*.83F,peak,front-.22F*b,x*.85F,peak+.19F*b,front-.42F*b,.16F*b,.16F*b);
            }
        }
        if(swollen||runner){
            float end=-.48F*d-b*(runner?1.09F:.66F);
            ray(flesh,0,.06F*h,-.31F*d,bend,.33F*h,end,.60F*b,.52F*b);
            ray(GUM,bend,.33F*h,end,bend,.44F*h,end-.32F*b,.26F*b,.32F*b);
        }
    }
    private void head(){
        float b=min(w,max(h,d))*k;
        boolean bird=mode==Mode.WINGED&&legs>=4;
        boolean insect=mode==Mode.WINGED&&!bird||mode==Mode.MANY_LEGGED;
        boolean low=mode==Mode.QUADRUPED;
        float length=b*(swollen?.26F:bird?.54F:runner?.83F:beast?.59F:ape?.31F:low?.65F:insect?.72F:.42F);
        float hinge=-.23F*h,end=-.36F*h-(.06F+.25F*bite)*b;
        // No duplicate eyes. Existing faces stay open above the cheek line.
        // The lower jaw divides, revealing gums where it leaves the skin.
        for(int s=-1;s<=1;s+=2){
            float q=s*(.43F*w+(s==lead?.17F:.09F)*b);
            float front=.43F*d+length*(s==lead?1:.81F);
            float tx=s*(.39F*w+(.08F*bite-.04F)*b);
            float base=.35F*d;
            ray(HIDE,s*.37F*w,.11F*h,-.12F*d,q,hinge,base,.31F*b,.35F*b);
            ray(flesh,q,hinge,base,tx,end,front,.24F*b,.27F*b);
            ray(MEAT,q-s*.08F*b,hinge+.12F*b,base,tx-s*.07F*b,end+.09F*b,front,.15F*b,.14F*b);
            ray(streak,q+s*.08F*b,hinge+.11F*b,base,s*.48F*w,.18F*h,.04F*d,.075F*b,.095F*b);
            if(insect||bird){
                ray(MARROW,tx,end,front,tx-s*.21F*b,end-.21F*b,front+.18F*b,.145F*b,.18F*b);
            }else{
                float tip=(s==lead?.55F:.32F)*b*(ape?.67F:1);
                ray(edge,tx,end,front,tx+s*.07F*b,end+.43F*tip,front+.14F*b,.21F*b,.18F*b);
                ray(MARROW,tx+s*.07F*b,end+.43F*tip,front+.14F*b,
                        tx-s*.035F*b,end+tip,front+.10F*b,.12F*b,.13F*b);
            }
        }
        if(swollen){
            ray(MEAT,.29F*lead*w,.29F*h,-.1F*d,.42F*lead*w,.56F*h+.20F*b,.12F*d,.40F*b,.43F*b);
            ray(flesh,-.27F*lead*w,.32F*h,-.18F*d,.21F*lead*w,.53F*h,.28F*d,.35F*b,.28F*b);
        }else if(mode==Mode.UPRIGHT){
            float x=.42F*w*lead;
            ray(flesh,x,.08F*h,-.27F*d,x+.17F*b*lead,.36F*h+.08F*b,.24F*d,.34F*b,.31F*b);
            ray(edge,x+.17F*b*lead,.36F*h+.08F*b,.24F*d,x,.54F*h+.29F*b,-.33F*d,.22F*b,.19F*b);
            block(MEAT,x,.13F*h,.48F*d,.22F*b,.62F*b,.13F*b,0,0,.26F*lead);
        }else if(insect){
            float tip=-.41F*h-.80F*b;
            ray(DARK,0,-.22F*h,.27F*d,0,tip,.51F*d,.31F*b,.31F*b);
            ray(GUM,0,tip,.51F*d,.11F*lead*b,tip-.14F*b,.43F*d,.16F*b,.16F*b);
        }else{
            float x=lead*.42F*w;
            ray(flesh,x,.07F*h,-.14F*d,x,.40F*h+.12F*b,-.44F*d,.26F*b,.32F*b);
            ray(edge,x,.40F*h+.12F*b,-.44F*d,x*1.2F,.50F*h+.31F*b,-.48F*d-.45F*b,.16F*b,.21F*b);
        }
    }
    private void arm(int s){
        // The sleeve remains visible on the inner face. The upper tendon
        // narrows at the elbow and splits into opposing hooks below the wrist.
        boolean large=s==lead;
        float b=min(max(w,d),h)*mass*k*(large?1:.71F);
        float x=.40F*s*w,rootZ=.21F*d,tx=x+s*.27F*b,ty=-.31F*h;
        ray(flesh,x,.34F*h,-.17F*d,tx,.01F*h,rootZ,.73F*b,.71F*b);
        ray(DARK,tx,.01F*h,rootZ,.16F*s*w,ty,.26F*d,.91F*b,.73F*b);
        ray(MEAT,x+.13F*s*b,.28F*h,.12F*d,tx+.16F*s*b,-.08F*h,.33F*d,.27F*b,.29F*b);
        ray(streak,tx+.16F*s*b,-.08F*h,.33F*d,.34F*s*w,ty,.54F*d,.14F*b,.15F*b);
        float wrist=-.44F*h;
        block(flesh,.13F*s*w,wrist,.17F*d,1.31F*b,.82F*b,1.14F*b,.12F,0,.11F*s);
        float extension=(large?.69F:.39F)+.29F*coil+(lean?.24F:0);
        if(ape)extension*=.62F;
        for(int i=-1;i<=1;i++){
            float ax=.15F*s*w+i*.40F*b;
            float end=wrist-(extension-.16F*Math.abs(i))*b;
            float far=.44F*d+b*(.29F+.16F*drive);
            ray(i==0?HIDE:flesh,ax,wrist,.31F*d,ax+i*.06F*b,end,far,.34F*b,.46F*b);
            ray(i==0?MARROW:edge,ax+i*.06F*b,end,far,
                    ax-i*.05F*b,end-.18F*b,far+.33F*b,.19F*b,.24F*b);
        }
        if(large){
            ray(HIDE,tx,ty,.13F*d,tx+s*.55F*b,wrist,-.19F*d,.45F*b,.52F*b);
            ray(MARROW,tx+s*.55F*b,wrist,-.19F*d,tx+s*.57F*b,wrist-.41F*b,.12F*d,.21F*b,.31F*b);
        }
    }
    private void leg(int s,boolean fore,int ord){
        if(mode==Mode.MANY_LEGGED||h<max(w,d)){
            float b=unit*k;
            float r=s*.38F*w;
            ray(flesh,-r,.14F*h,0,r,.18F*h,.26F*d,.53F*b,.71F*b);
            ray(edge,r,.18F*h,.26F*d,r+s*.36F*b,.14F*h+.52F*b,.12F*d,.25F*b,.34F*b);
            return;
        }
        boolean fist=fore&&(ape||beast);
        float b=max(w,d)*mass*k*(fore?1:.76F),x=s*.41F*w;
        float y=min(.25F*h,.64F*b);
        ray(flesh,x,.34F*h,-.12F*d,x+.21F*s*b,.03F*h,.14F*d,.64F*b,.68F*b);
        ray(HIDE,x+.21F*s*b,.03F*h,.14F*d,x,-y,.29F*d,.43F*b,.55F*b);
        ray(MEAT,x+.26F*s*b,.18F*h,.25F*d,x+.19F*s*b,-.11F*h,.41F*d,.21F*b,.20F*b);
        if((fore||swollen)&&mode!=Mode.WINGED){
            // Fan the digits out from the wrist rather than replacing the
            // host's paw. Primates load their knuckles, cats rake forward.
            float m=min(b,.48F*h),lower=-.46F*h+.44F*m;
            ray(HIDE,x,-.16F*h,.23F*d,x*.55F,lower,.38F*d,(ape?.80F:.56F)*m,.57F*m);
            if(ape){
                ray(flesh,x+.08F*s*m,.24F*h,.32F*d,x*.69F,lower,.43F*d,.58F*m,.46F*m);
                ray(MEAT,x,.15F*h,.50F*d,x*.46F,lower+.08F*m,.56F*d,.16F*m,.20F*m);
            }
            for(int i=-1;i<=1;i++){
                float rx=.10F*s*w+i*(fist?.32F:.27F)*m;
                float z=.41F*d+((ape?.44F:.33F)-.09F*Math.abs(i))*m;
                float bend=-.46F*h+(ape?.31F:.26F)*m;
                ray(i==0?HIDE:flesh,rx,lower+.12F*m,.21F*d,rx,bend,z,(ape?.34F:.28F)*m,.33F*m);
                ray(ape?edge:i==0?MARROW:edge,rx,bend,z,rx+.07F*i*m,
                        -.46F*h+.14F*m,z+(ape?.08F:beast?.37F:.27F)*m,.17F*m,(ape?.24F:.18F)*m);
            }
        }else if(ord<4){
            ray(DARK,x*.32F,-.14F*h,-.29F*d,x,-.13F*h,-.46F*d-.25F*b,.45F*b,.40F*b);
            ray(edge,x,-.13F*h,-.46F*d-.25F*b,x,.04F*h,-.5F*d-.44F*b,.17F*b,.23F*b);
        }
    }
    private void keel(){
        float b=min(w,h)*k;
        ray(DARK,0,-.14F*h,.32F*d,0,-.42F*h,.52F*d,.91F*b,.70F*b);
        for(int s=-1;s<=1;s+=2){
            ray(flesh,.29F*s*w,.08F*h,.38F*d,.33F*s*w,-.32F*h,.51F*d,.40F*b,.46F*b);
            ray(edge,.33F*s*w,-.32F*h,.51F*d,.20F*s*w,-.51F*h-.16F*b,.47F*d,.22F*b,.18F*b);
        }
    }
    private void abdomen(){
        float b=unit*k*mass,x=lead*b*(.14F+.08F*breath);
        boolean diving=mode==Mode.SWIMMER;
        float y=.12F*h+.36F*b,base=-.37F*d;
        float aft=base-b*(diving?1.29F:.97F);
        if(mode==Mode.MANTLE){
            ray(flesh,0,.29F*h,0,x,.50F*h+.67F*b,-.22F*d,.84F*b,.74F*b);
            ray(MEAT,x,.50F*h+.67F*b,-.22F*d,0,.51F*h+.94F*b,-.48F*d,.42F*b,.39F*b);
        }else{
            ray(HIDE,0,0,base,x,y,aft,.98F*b,.84F*b);
            ray(flesh,x,y,aft,x,y-.22F*b,aft-.55F*b,.66F*b,.59F*b);
            ray(edge,x,y-.22F*b,aft-.55F*b,0,y-.53F*b,aft-.73F*b,.22F*b,.26F*b);
        }
        for(int s=-1;s<=1;s+=2){
            float q=s*.43F*w;
            ray(flesh,q,.18F*h,-.31F*d,q+s*.21F*b,.41F*h,.16F*d,.47F*b,.43F*b);
            ray(MEAT,q+s*.21F*b,.41F*h,.16F*d,q*.65F,.27F*h,.43F*d,.31F*b,.29F*b);
            ray(streak,q+s*.23F*b,.49F*h,.16F*d,q,.29F*h,.42F*d,.13F*b,.11F*b);
            if(mode==Mode.WINGED||mode==Mode.MANY_LEGGED){
                float qy=-.42F*h-(.31F+.07F*sin(clock*.24F+s))*b;
                ray(DARK,.22F*s*w,-.22F*h,.19F*d,q,qy,.39F*d,.25F*b,.29F*b);
                ray(MARROW,q,qy,.39F*d,q*.49F,qy-.37F*b,.48F*d,.13F*b,.15F*b);
            }
        }
        if(diving){
            ray(flesh,0,.29F*h,-.05F*d,0,.49F*h+.55F*b,-.33F*d,.25F*b,.75F*b);
            ray(edge,0,.49F*h+.55F*b,-.33F*d,0,.58F*h+.85F*b,base-.31F*b,.15F*b,.29F*b);
        }
    }
    private void wing(int s){
        float span=max(w,max(h,d))*k;
        float m=min(span,.85F*max(root.w(),root.h())*k);
        if(m<.03F)return;
        float x=w*max(.08F,.46F*g),z=-.29F*d;
        float from=-.28F*w*s,to=x*s;
        float wave=sin(clock*.34F+.7F*s)*(.054F+.075F*pace);
        // A narrow second fork leaves the host's membrane visible, including
        // alpha-cutout and planar wings. Never manufacture a second wing pair.
        ray(flesh,from,0,.15F*d,to,wave*m,z,.18F*m,.24F*m);
        for(int i=0;i<2;i++){
            float tip=to+s*(i==0?.65F:.38F)*m;
            float ty=m*(wave+(i==0?.17F:-.18F));
            float tz=z-m*(i==0?.25F:.72F);
            ray(i==0?edge:MEAT,to,wave*m,z,tip,ty,tz,.15F*m,.18F*m);
            ray(i==0?MARROW:streak,tip,ty,tz,tip+s*.22F*m,ty-.09F*m,tz-.31F*m,.08F*m,.09F*m);
        }
    }
    private void strand(Joint j,int s){
        if(j.order()>=8)return;
        float b=max(unit,.17F*max(w,max(h,d)))*k;
        float drift=.11F*sin(clock*.19F-j.order()*.78F);
        switch(j.role()){
            case SEGMENT -> ray(flesh,-s*.25F*w,.41F*h,-.31F*d,.29F*s*w,.43F*h+.25F*b,.23F*d,.36F*b,.36F*b);
            case TENTACLE -> {
                ray(flesh,s*.2F*w,.23F*h,0,s*.41F*w,-.29F*h,.43F*d,.69F*b,.60F*b);
                ray(MEAT,s*.41F*w,-.29F*h,.43F*d,s*b*(.44F+drift),-.48F*h-.47F*b,.28F*d,.30F*b,.39F*b);
            }
            case FIN -> ray(edge,0,0,0,s*(.46F*w+.62F*b),drift*b,-.47F*d-.37F*b,.36F*b,.16F*b);
            case TAIL -> {
                float end=-.43F*d-.75F*b;
                ray(flesh,0,0,.18F*d,s*.21F*b,drift*b,end,.78F*b,.68F*b);
                for(int a=-1;a<=1;a+=2)
                    ray(a==lead?edge:MEAT,s*.21F*b,drift*b,end,.38F*a*b,(.48F*a+drift)*b,end-.56F*b,.22F*b,.28F*b);
            }
            default -> {}
        }
    }
}
