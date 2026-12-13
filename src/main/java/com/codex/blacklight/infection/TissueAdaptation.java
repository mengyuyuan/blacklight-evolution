package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueSkeleton.*;
import static com.codex.blacklight.infection.TissueLineage.ramp;

/** Host-relative morph targets, in the joint's rest axes. Movement comes from
 * the host renderer. Contributions here are secondary and bounded. */
public final class TissueAdaptation {
    public record Shift(float sx,float sy,float sz,float pitch,float yaw,float roll){}
    private static final int FIBRE=0x701c31,SCAR=0x936969,PITH=0xdda586;
    private final boolean hasSeparateHead,replacing;
    private final Mode mode;
    private final TissueLineage f;
    private final float clock,strike,pace,stage,reach,armor,breath,flow,charge,wet;
    public TissueAdaptation(Mode mode,TissueLineage f,long age,float water,float clock,float effort,float speed){
        this(mode,f,age,water,clock,effort,speed,true,false);
    }
    public TissueAdaptation(Mode mode,TissueLineage f,long age,float water,float clock,float effort,float speed,boolean separate,boolean replace){
        this(mode,f,age,water,clock,effort,speed,separate,replace,0,"");
    }
    private final int variant;
    private final String species;
    private final TissueExomorph external;
    public void structure(Plan plan,boolean metadata){
        if(external!=null)external.structure(plan,metadata);
    }
    public void externalMolt(TissueAdaptationState state,float progress){
        if(external!=null)external.molt(state,progress);
    }
    public void anchor(Node node,Node trunk){
        if(external!=null)external.anchor(node,trunk);
    }
    public TissueAdaptation(Mode mode,TissueLineage f,long age,float water,float clock,float effort,float speed,
                            boolean separate,boolean replace,int variant,String species){
        this.variant=variant;this.species=species;
        hasSeparateHead=separate;replacing=replace;
        this.mode=mode;this.f=f;this.clock=clock;this.strike=unit(effort);this.pace=unit(speed);wet=unit(water);
        stage=unit(.32F*ramp((age-12000)/39000F)+.41F*f.stretch()+.27F*f.old()+.43F*f.load());
        reach=stage*(.47F+.33F*f.spring()+.20F*f.grip());
        armor=stage*(.37F+.47F*f.shell()+.16F*f.bulk());
        breath=sin(clock*.137F+f.side()*.9F)*(.54F+.46F*f.heart());
        flow=stage*(.52F+.23F*f.radial()+.25F*wet);
        charge=stage*(.24F+.33F*f.jaw()+.30F*f.grip()+.13F*f.upright());
        external=TissueExomorph.accepts(species,mode)
                ?new TissueExomorph(species,mode,f,variant,age,stage,clock,strike,pace,wet):null;
    }
    private static float sin(float v){return (float)Math.sin(v);}
    private static float unit(float v){return Float.isFinite(v)?Math.min(1,Math.max(0,v)):0;}
    public float stage(){return stage;}
    public Shift pose(Joint j,float w,float h,float d,boolean layered){
        if(external!=null)return external.pose(j,w,h,d,layered);
        int side=j.side();float major=side==f.side()?1:.41F;
        float x=1,y=1,z=1,rx=0,ry=0,rz=0;
        float wave=sin(clock*.12F-.74F*j.order()+side*.4F)*(.90F+.10F*pace);
        switch(j.role()){
            case TRUNK -> {
                x+=.15F*armor+.022F*stage*breath;
                y+=.048F*armor+.012F*stage*breath;
                if(mode==Mode.UPRIGHT){x+=.06F*stage;rx=.086F*stage+.052F*stage*strike;}
                if(mode==Mode.SWIMMER){z+=.22F*flow;x-=.08F*flow;ry=.036F*wave*flow;}
                if(mode==Mode.MANTLE){y+=.19F*flow;x+=.07F*flow*wave;z+=.10F*armor;}
                if(mode==Mode.WINGED){z+=.13F*reach;rx=.045F*flow*wave;}
                if(mode==Mode.MANY_LEGGED){x+=.09F*armor;z+=.18F*stage;}
                if(mode==Mode.ELASTIC){float pulse=stage*(.06F*wave+.14F*strike);x+=pulse;z+=pulse;y-=pulse*.78F;}
                if(mode==Mode.SEGMENTED)ry=.06F*wave*stage;
                if(layered){x=1;rx=0;y=1;z=1;}
            }
            case HEAD -> {
                x+=.07F*armor;y+=.045F*stage;z+=.12F*charge;
                rx=stage*(.035F*breath+.12F*strike);rz=f.side()*.044F*charge;
                if(mode==Mode.SHELLED||layered){x=1;y=1;z=1;rx=rz=0;}
            }
            case LEG -> {
                if(mode==Mode.MANY_LEGGED){
                    x+=.28F*reach+.105F*major*stage;z+=.10F*stage;
                    if(h<Math.max(w,d))y+=.21F*armor;ry=side*.042F*wave*stage;
                }else{
                    // Thicken along the two narrow axes; keep the native sole height.
                    if(h>=w&&h>=d){x+=.20F*armor+.06F*major*stage;z+=.16F*armor;}
                    else if(mode==Mode.WINGED){y+=.15F*reach;rz=.07F*side*wave*stage;}
                }
                if(layered){x=1;y=1;z=1;}
            }
            case ARM -> {
                x+=.22F*armor*major;y+=major*(.37F*reach+.29F*charge);z+=.18F*armor;
                rz=-side*major*.22F*stage;rx=major*stage*(-.24F-.24F*strike+.05F*wave);
            }
            case WING -> {
                x+=.32F*reach+.09F*major*stage;z+=.27F*flow;
                rz=side*stage*(.14F+.08F*wave+.11F*strike);ry=side*.16F*reach;
            }
            case TAIL -> {z+=.35F*flow;y+=.14F*flow;ry=wave*.22F*flow;rx=.09F*flow*breath;}
            case TENTACLE -> {y+=flow*(.32F+.08F*(j.order()%3))+.17F*strike*stage;x+=.22F*armor;rx=.20F*flow*wave;rz=.09F*flow*sin(clock*.16F+j.order());}
            case FIN -> {x+=.30F*flow;z+=.17F*reach;rz=side*.15F*flow*wave;}
            case SEGMENT -> {x+=.12F*stage+.055F*wave*stage;y+=.17F*armor;ry=.105F*wave*flow;rz=.037F*breath*stage;}
            default -> {}
        }
        return new Shift(x,y,z,rx,ry,rz);
    }
    /** The receiving pose is centered on the largest actual cube. +Y up, +Z
     * forward. No inferred ground plane, extra feet or detached donor models. */
    public void draw(TissueStride.Cell out,Joint j,float w,float h,float d){
        if(stage<.008F||w+h+d<.075F)return;
        if(Math.min(w,Math.min(h,d))<=.005F&&j.role()!=Role.WING&&j.role()!=Role.FIN&&j.role()!=Role.TAIL)return;
        if(external!=null){external.draw(out,j,w,h,d);return;}
        if(appendFluid(out,j,w,h,d)||appendNative(out,j,w,h,d))return;
        if(replacing&&j.role()==Role.HEAD){
            float bite=.1F+.5F*strike+.04F*breath;
            float a=stage;
            out.box(0,0,-.04F*d,.98F*w,.82F*h,1.08F*d,.07F,0,0,HIDE);
            out.box(0,.29F*h,-.14F*d,.84F*w,.49F*h,d,.18F,0,0,PLATE);
            out.box(0,-.08F*h,.38F*d,.90F*w,.58F*h,.62F*d,.08F,0,0,DARK);
            out.box(0,-.18F*h,.62F*d,.64F*w,h*(.13F+bite*.24F),.32F*d,.09F,0,0,FIBRE);
            out.box(0,-h*(.33F+.22F*bite),.53F*d,.72F*w,.22F*h,.86F*d,bite,0,0,HIDE);
            for(int i=-1;i<=1;i+=2){
                out.box(.42F*w*i,.12F*h,.27F*d,.31F*w,.44F*h,.91F*d,.13F,-.11F*i,.25F*i,DARK);
                out.box(.41F*w*i,.27F*h,.29F*d,.37F*w,.24F*h,.93F*d,.18F,-.18F*i,.14F*i,PLATE);
                out.box(.58F*w*i,.10F*h,.33F*d,.09F*w,.102F*h,.45F*d,.16F,-i*.08F,.1F*i,0xff3528);
                out.box(.34F*w*i,.055F*h,.71F*d,.32F*w,.112F*h,.11F*d,.09F,.18F*i,.19F*i,0xff3528);
                out.box(.25F*w*i,-.14F*h,.76F*d,.15F*w,h*(.25F+.10F*a),.18F*d,-.23F,0,.11F*i,BONE);
                out.box(.13F*w*i,-.13F*h,.78F*d,.08F*w,h*.19F,.18F*d,-.11F,0,0,BONE);
            }
            return;
        }
        int side=j.side();
        float major=side==f.side()?1:.46F;
        float v=Math.max(.12F,Math.max(w,Math.max(h,d)));

        float x=.5F*w,y=.5F*h,z=.5F*d;
        switch(j.role()){
            case TRUNK -> trunk(out,w,h,d);
            case HEAD -> {
                if(mode==Mode.SHELLED||mode==Mode.ORBITAL||w*h*d<.1)return;
                // Keep the centre of the face (eyes and mouth) unobstructed.
                for(int s=-1;s<=1;s+=2){
                    float a=s==f.side()?1:.45F;
                    float k=stage*(.56F+.44F*a);
                    out.box(s*x*.87F,y*.46F,z*.30F,w*.28F*k,h*.54F*k,d*.74F*k,.13F,-.10F*s,.18F*s,HIDE);
                    out.box(s*x*(.80F+.10F*k),y*.30F,z*.85F,w*.20F*k,h*.12F*k,d*.33F*k,.12F,-.16F*s,.2F*s,RED);
                    out.box(s*x*.79F,-y*.59F,z*.71F,w*.25F*k,h*.29F*k,d*(.40F*k+.45F*charge),-.18F-strike*.16F,.09F*s,0,DARK);
                    if(charge>.07F)out.box(s*x*.87F,-y*.69F,z*(.75F+.47F*k),w*.135F*k,h*.38F*charge,d*.24F*k,-.24F,.08F*s,-s*.10F,PITH);
                }
            }
            case LEG,ARM -> {
                if(j.order()>9||side==0||mode==Mode.WINGED)return;
                boolean arm=j.role()==Role.ARM;
                if(mode==Mode.MANY_LEGGED){
                    float t=Math.max(.14F*v,Math.min(v,.83F*Math.max(h,d)));
                    float q=stage*(.55F+.45F*major);
                    out.box(-side*.21F*w,.30F*h,0,w*.50F*q,t*1.59F*q,t*1.55F*q,0,0,side*.08F,PLATE);
                    out.box(-side*.13F*w,.49F*h,.31F*t,w*.46F*q,t*.48F*q,t*.82F*q,0,0,side*.09F,FIBRE);
                    return;
                }
                if(h<w*.72F||h<d*.72F)return;
                float p=stage*(.61F+.39F*major),m=Math.min(w,d);
                out.box(side*x*.90F,y*.32F,0,w*.63F*p,h*.58F*p,d*1.16F*p,.1F,0,.13F*side,HIDE);
                out.box(side*x*(.9F+.53F*p),y*.31F,0,w*.15F*p,h*.41F*p,d*.62F*p,.1F,0,.12F*side,RED);
                out.box(side*x*.86F,-y*.12F,z*.16F,w*.63F*p,h*.28F*p,d*.95F*p,-.03F,0,.22F*side,PLATE);
                if(arm&&side==f.side()){
                    out.box(.18F*side*w,-.50F*y,-.06F*d,w*1.54F*p,h*.45F*p,d*1.40F*p,.16F,0,side*.13F,DARK);
                    out.box((.42F+.13F*p)*side*w,-.61F*y,.14F*d,w*.87F*p,h*.43F*p,d*1.22F*p,.22F,.07F*side,side*.19F,HIDE);
                    out.box((.42F+.30F*p)*side*w,-.57F*y,(.14F+.54F*p)*d,w*.23F*p,h*.28F*p,d*.29F*p,.2F,0,.12F*side,FIBRE);
                }
                if(arm&&side==f.side())for(int a=-1;a<=1;a+=2)
                    out.box(a*.30F*w,-y*(.85F+.21F*charge),z*.45F,m*.33F*p,h*.45F*charge,m*.49F*p,-.29F,0,-a*.11F,PITH);
            }
            case TAIL,FIN -> {
                if(j.order()>7)return;
                float t=.11F*v*stage;
                if(j.role()==Role.FIN){
                    out.box(side*x*.59F,y*.4F,-z*.61F,Math.max(t,w*stage),Math.max(t,h*.76F*stage),v*.56F*stage,.1F,-side*.23F,.13F*side,PLATE);
                    out.box(side*x*.58F,y*.56F,-z*.21F,Math.max(t,w*.84F*stage),Math.max(t,h*.85F*stage),v*.19F*stage,.1F,-side*.20F,.13F*side,RED);
                }else{
                    for(int s=-1;s<=1;s+=2){
                        float len=v*stage*(s==f.side()?.98F:.69F);
                        out.box(s*x*.32F,s*(y*.5F+len*.08F),-z*.82F,Math.max(t,w*.73F*stage),v*.32F*stage,len,.29F*s,-.12F*s,0,s==f.side()?PLATE:HIDE);
                        out.box(s*x*.34F,s*(y*.54F+len*.18F),-z*.84F-len*.18F,Math.max(t,w*.77F*stage),v*.09F*stage,len*.76F,.29F*s,-.12F*s,0,FIBRE);
                    }
                }
            }
            case SEGMENT -> {
                if(mode==Mode.ELASTIC||j.order()>14)return;
                float q=stage*(.64F+.36F*sin(j.order()*1.56F));
                out.box(0,y*.91F,-.04F*d,w*1.19F*stage,Math.max(.15F,h*.51F)*q,d*1.17F*stage,.18F,0,.12F*f.side(),PLATE);
                out.box(.19F*w*f.side(),y*(.91F+.5F*q),-.10F*d,.27F*w*stage,.27F*h*stage,.90F*d*stage,.16F,0,.09F*f.side(),RED);
            }
            default -> {}
        }
    }
    private void trunk(TissueStride.Cell o,float w,float h,float d){
        float x=.5F*w,y=.5F*h,z=.5F*d;
        boolean high=mode==Mode.UPRIGHT||mode==Mode.MANTLE;
        boolean swept=mode==Mode.WINGED||mode==Mode.SWIMMER;
        boolean radial=mode==Mode.MANY_LEGGED||mode==Mode.MANTLE;
        boolean small=mode==Mode.SEGMENTED||mode==Mode.ELASTIC||mode==Mode.SHELLED;
        float thick=Math.max(.38F,Math.min(w,h));
        for(int s=-1;s<=1;s+=2){
            float major=s==f.side()?1:.55F;
            float k=stage*(.7F+.3F*major);
            float sx=s*x,sz=high?.24F*z:0;
            if(mode==Mode.SWIMMER){
                for(int i=0;i<3;i++){
                    o.box(sx*(.91F+.06F*i),y*.09F,z*(.66F-.32F*i),w*.22F*k,h*.75F*k,d*.22F*k,.27F,s*.14F,-s*.18F,i==1?FIBRE:PLATE);
                }
                float span=w*(.22F+.53F*flow);
                o.box(sx*(.82F+.31F*flow),-.18F*h,-.07F*d,span,.16F*h*k,.66F*d*k,.09F,.41F*s,.22F*s,HIDE);
                continue;
            }
            if(mode==Mode.ELASTIC){
                o.box(sx*.90F,y*.19F,-.11F*d,w*.39F*k,h*.69F*k,d*.84F*k,0,0,-.20F*s,PLATE);
                o.box(sx*.95F,-.02F*h,z*.67F,w*.23F*k,h*.43F*k,d*.24F*k,.26F,0,-.11F*s,RED);
                continue;
            }
            if(mode==Mode.QUADRUPED||mode==Mode.MANY_LEGGED){
                // Shoulder, exposed intercostal tissue and shorter, swept rear plates.
                float mass=(.65F+.35F*major)*k;
                float rise=h*(.26F+.18F*major);
                float lead=mode==Mode.MANY_LEGGED?-.14F:.19F;
                o.box(sx*.83F,rise*.52F,lead*d,w*.60F*mass,h*.86F*mass,d*.62F*k,.17F,-s*.19F,-s*.24F,DARK);
                o.box(sx*(.88F+.22F*mass),rise*.47F,lead*d,w*.38F*mass,h*.71F*mass,d*.47F*k,.31F,-s*.11F,-s*.29F,FIBRE);
                for(int i=0;i<3;i++){
                    float a=(1-.20F*i)*mass;
                    float cz=d*(lead+.09F-.215F*i-.02F*i*mass);
                    o.box(sx*(1+.24F*mass-.11F*i),rise*(.88F-.31F*i),cz,w*.51F*a,h*.62F*a,d*(.32F+.14F*major)*a,
                        .45F+.07F*i,-s*.18F,-s*.25F,i==1?HIDE:PLATE);
                }
                o.box(sx*(.92F+.71F*mass),rise*.77F,(lead+.08F)*d,w*.16F*mass,h*.22F*mass,d*.22F*mass,.5F,-s*.08F,-s*.28F,RED);
                if(s==f.side()){
                    o.box(.78F*sx,rise*(1+.19F*k),d*lead,w*.62F*k,h*.77F*k,d*.51F*k,.49F,-s*.18F,-s*.24F,HIDE);
                    o.box(.88F*sx,rise*(1+.69F*k),d*(lead-.09F*k),w*.36F*k,h*.57F*k,d*.37F*k,.65F,-s*.19F,-s*.28F,PLATE);
                    o.box(.96F*sx,rise*(.99F+.93F*k),d*(lead-.15F*k),w*.19F*k,h*.40F*k,d*.25F*k,.71F,-s*.21F,-s*.31F,SCAR);
                }
                continue;
            }
            float band=high?.39F:.69F;
            float top=y*(high?.73F:radial?.56F:.47F);
            o.box(sx*.92F,top,sz,w*(.41F+.13F*armor)*k,h*band*k,d*.94F*k,.20F,-.10F*s,-s*.20F,DARK);
            o.box(sx*(.96F+.27F*k),top,sz,w*.28F*k,h*band*.84F*k,d*.83F*k,.16F,-.08F*s,-s*.22F,FIBRE);
            for(int i=0;i<3;i++){
                float taper=k*(1-.16F*i);
                float cy=top+(high?.1F:-.03F)*h-i*(high?.21F:.12F)*h;
                float cx=sx*(1+.28F*k-.07F*i);
                float cz=sz-z*(.09F+.21F*i);
                o.box(cx,cy,cz,w*(.39F+.11F*major)*taper,h*(high?.31F:.37F)*taper,d*(.87F+.25F*major)*taper,
                        .30F+.19F*major,-s*.14F,-s*.23F,i==1?HIDE:PLATE);
            }
            o.box(sx*(.90F+.70F*k),top,sz-z*.16F,w*.09F*k,h*(high?.11F:.16F)*k,d*.63F*k,.43F,-s*.1F,-s*.26F,RED);
            if(!small&&s==f.side()&&charge>.045F){
                float height=thick*(.21F+.59F*charge);
                o.box(sx*.81F,top+.32F*height,sz-.21F*d,w*.39F*k,height,d*.69F*k,.39F,-s*.23F,-s*.22F,HIDE);
                o.box(sx*.94F,top+.67F*height,sz-.32F*d,w*.29F*k,height*.73F,d*.55F*k,.45F,-s*.21F,-s*.27F,SCAR);
            }
        }
        if(high||mode==Mode.ORBITAL){
            o.box(0,.09F*h,z*.97F,w*.40F*stage,h*.58F*stage,d*.29F*stage,.04F,0,-.05F*f.side(),DARK);
            o.box(0,.10F*h,z*(.97F+.26F*stage),w*(.105F+.04F*breath)*stage,h*.41F*stage,d*.07F*stage,.04F,0,-.09F*f.side(),RED);
            return;
        }
        for(int i=0;i<3;i++){
            float q=(1-.17F*i)*stage;
            float size=thick*(swept?.69F:.49F)*q;
            float center=y*.93F+.13F*size;
            o.box(0,center,z*(.59F-.56F*i),w*(swept?.35F:.77F)*q,size,d*.52F*stage,.30F,0,0,i==1?HIDE:PLATE);
            o.box(.06F*w*f.side(),center+size*.41F,z*(.56F-.56F*i),w*.12F*q,size*.37F,d*.33F*stage,.34F,0,0,RED);
        }
    }
// Each shape starts in the captured bone frame. Red is living tissue,
    // off-white is exposed keratin; only the eyes use the emissive texel.
    private boolean appendFluid(TissueStride.Cell o,Joint j,float w,float h,float d){
        if(replacing&&alternateFluid(o,j,w,h,d,variant,species))return true;
        if(mode!=Mode.WINGED&&mode!=Mode.SWIMMER&&mode!=Mode.MANTLE)return false;
        if(j.role()==Role.HEAD)return false;
        int i=j.order(),s=j.side()==0?((i&1)==0?1:-1):j.side();
        switch(mode){
            // Worst-case budgets, excluding the separate head: 76, 83, 123.
            case WINGED -> {
                if(j.role()==Role.TRUNK)flightBody(o,w,h,d);
                if(j.role()==Role.WING&&i<4)flightMembrane(o,s,i,w,h,d);
                if(j.role()==Role.TAIL&&i==0)fluidFluke(o,w,h,d,true);
            }
            case SWIMMER -> {
                if(j.role()==Role.TRUNK)swimmingBody(o,w,h,d);
                if(j.role()==Role.FIN&&i<18)fluidFin(o,j,s,w,h,d);
                if(j.role()==Role.TAIL&&i==0)fluidFluke(o,w,h,d,false);
            }
            case MANTLE -> {
                if(j.role()==Role.TRUNK)mantleBody(o,w,h,d);
                if(j.role()==Role.TENTACLE&&i<16)mantleArm(o,s,i,w,h,d);
            }
            default -> {}
        }
        return true;
    }

    // Align the long axis directly between two attachment points so flexing
    // the distal end can never pull it off its root.
    private static void fluidRay(TissueStride.Cell o,float x,float y,float z,float u,float v,float t,
                                 float width,float height,int color){
        float a=u-x,b=v-y,c=t-z;
        float flat=a*a+c*c;
        float len=(float)Math.sqrt(flat+b*b);
        if(len<=0)return;
        float tilt=b==0?0:-(float)Math.atan2(b,Math.sqrt(flat));
        float yaw=flat==0?0:(float)Math.atan2(a,c);
        o.box((x+u)*.5F,(y+v)*.5F,(z+t)*.5F,width,height,len*1.045F,tilt,yaw,0,color);
    }

    // The winged host has a full, deep breast, a pinched waist and a long
    // caudal spindle. A second pair of muscle bundles runs into the wing roots.
    private void flightBody(TissueStride.Cell o,float w,float h,float d){
        float k=stage,m=replacing?1:k;
        float l=Math.max(d,.62F*Math.max(w,h));
        float curl=.07F*breath+.08F*strike;
        float wt=w*(.94F+.15F*armor+.03F*breath),ht=h*(.88F+.12F*flow);
        o.box(0,.03F*h,.115F*d,wt*m,ht*m,.72F*d*m,-.14F,0,0,HIDE);
        o.box(0,-.21F*h,.125F*d,.66F*wt*m,.77F*ht*m,.57F*d*m,-.27F,0,0,DARK);
        o.box(0,.02F*h,-.255F*d,.65F*wt*m,.66F*ht*m,.54F*d*m,.09F,0,0,FIBRE);
        float a=-.29F*d,b=a-l*(.21F+.26F*k),t=b-l*(.19F+.24F*reach);
        float y=h*(.10F+curl);
        fluidRay(o,0,.04F*h,a,0,y,b,.82F*wt*m,.73F*ht*m,DARK);
        fluidRay(o,0,y,b,0,(.08F+curl)*h,t,.53F*wt*m,.50F*ht*m,HIDE);
        fluidRay(o,0,(.24F+curl)*h,b+.04F*d,0,(.30F+curl)*h,t,.19F*w*k,.14F*h*k,RED);
        for(int s=-1;s<=1;s+=2){
            float x=s*w;
            fluidRay(o,.10F*x,-.48F*h,.30F*d,.45F*x,.10F*h,-.18F*d,.29F*w*m,.36F*h*m,PLATE);
            fluidRay(o,.14F*x,-.52F*h,.30F*d,.51F*x,.04F*h,-.17F*d,.095F*w*m,.16F*h*m,FIBRE);
            fluidRay(o,.12F*x,.40F*h,.29F*d,.29F*x,.34F*h,-.31F*d,.22F*w*m,.25F*h*m,DARK);
            fluidRay(o,.13F*x,.52F*h,.24F*d,.29F*x,.44F*h,-.26F*d,.075F*w*k,.085F*h*k,RED);
            float len=l*(.19F+(s==f.side()?.39F:.25F)*reach);
            fluidRay(o,.14F*x,y,t+.09F*l,.32F*x,h*(.20F+curl*2),t-len,.16F*w*k,.19F*h*k,DARK);
        }
        if(!hasSeparateHead)fluidMaw(o,w,h,d,.03F,.47F,false);
    }

    // Local wing planes vary. A bee spreads in XZ, a folded parrot wing in
    // YZ, a bat's membrane in XY. The leading spar and the trailing fork
    // turn with that plane instead of forcing a horizontal fan on all three.
    private void flightMembrane(TissueStride.Cell o,int s,int i,float w,float h,float d){
        float v=Math.max(w,Math.max(h,d)),k=stage*(s==f.side()?1:.9F);
        boolean folded=w<Math.min(h,d),flat=d<Math.min(w,h);
        float bend=sin(clock*.18F-i*.4F)*.07F+strike*.12F;
        float t=v*k;
        float a=s*.41F*w,b=folded?-.38F*h:flat?.34F*h:.40F*h,c=flat?0:.32F*d;
        float u=a+s*t*(folded?.11F:.44F),y=b+t*(folded?-.31F:.12F+bend),z=c-t*(folded?.28F:.16F);
        fluidRay(o,-.29F*s*w,.31F*h,.22F*d,a,b,c,.135F*t,.14F*t,HIDE);
        fluidRay(o,a,b,c,u,y,z,.138F*t,.112F*t,PLATE);
        if(i>1)return;
        float rootX=folded?s*.37F*w:.09F*s*w,rootY=flat?-.14F*h:folded?-.06F*h:.27F*h;
        float rootZ=flat?0:-.12F*d;
        float tx=u+s*.08F*t,ty=y-(flat?.44F:folded?.18F:.04F)*t,tz=z-(flat?.14F:.49F)*t;
        float thick=.066F*t;
        fluidRay(o,u,y,z,tx,ty,tz,thick*1.6F,thick*1.35F,DARK);
        fluidRay(o,a,b,c,tx,ty,tz,t*(folded?.09F:.23F),t*(flat||folded?.20F:.075F),FIBRE);
        fluidRay(o,a,b,c,u,y+.04F*t,z,thick,thick,RED);
        fluidRay(o,rootX,rootY,rootZ,a,b,c,.13F*t,.115F*t,DARK);
        for(int n=0;n<3;n++){
            float p=n*.33F;
            float x=a+(rootX-a)*p,yy=b+(rootY-b)*p,zz=c+(rootZ-c)*p;
            float end=x+s*t*(.37F-.11F*n);
            float drop=t*(flat||folded?.48F+.12F*n:.12F+.06F*n-bend);
            float back=t*(flat?.23F:.78F-.09F*n);
            float breadth=t*(.23F-.035F*n);
            fluidRay(o,x,yy,zz,end,yy-drop,zz-back,folded?thick:breadth,flat||folded?breadth:thick,n==1?HIDE:DARK);
            fluidRay(o,x,yy,zz,end+.03F*s*t,yy-drop*.92F+.04F*t,zz-back*1.06F,thick*.72F,thick*.77F,n==1?RED:PLATE);
        }
    }

    // A broad gill basket narrows into a flexible peduncle. A single curved,
    // raked sail follows the spine, with a sliver of flesh in the leading edge.
    private void swimmingBody(TissueStride.Cell o,float w,float h,float d){
        float k=stage,m=replacing?1:k;
        float l=Math.min(Math.max(d,.64F*h),Math.max(w,h)*1.26F);
        float breadth=w*(1+.13F*flow+.04F*breath);
        o.box(0,0,.16F*d,breadth*m,.96F*h*m,.65F*d*m,-.04F,0,0,HIDE);
        o.box(0,-.16F*h,.03F*d,.76F*w*m,.82F*h*m,.77F*d*m,-.08F,0,0,PLATE);
        o.box(0,.06F*h,-.20F*d,.77F*w*m,.84F*h*m,.56F*d*m,.09F,0,0,DARK);
        o.box(0,0,-.43F*d,.49F*w*m,.49F*h*m,.41F*d*m,-.12F,0,0,HIDE);
        float rise=Math.min(.74F*Math.max(w,h),.68F*l)*(.42F*k+.55F*flow);
        float rake=.29F*l*k,top=.42F*h+rise;
        fluidRay(o,0,.39F*h,.18F*d,0,top,-rake,.14F*w*k,.34F*l*k,0x865762);
        fluidRay(o,0,.40F*h,.22F*d,0,top+.055F*rise,-rake+.08F*l*k,.09F*w*k,.097F*l*k,0xe95545);
        fluidRay(o,0,.36F*h,-.08F*d,0,top-.25F*rise,-rake-.10F*l*k,.10F*w*k,.28F*l*k,FIBRE);
        fluidRay(o,0,.33F*h,-.22F*d,0,top-.43F*rise,-rake-.14F*l*k,.11F*w*k,.19F*l*k,PLATE);
        fluidRay(o,0,top-.10F*rise,-rake,0,top+.075F*rise,-rake-.23F*l*k,.085F*w*k,.13F*l*k,DARK);
        for(int s=-1;s<=1;s+=2){
            float x=s*breadth;
            float flare=.045F*breath+.095F*strike;
            o.box(.47F*x,0,.16F*d,.26F*w*m,.80F*h*m,.50F*d*m,.18F,-.14F*s,.02F*s,DARK);
            for(int n=0;n<2;n++){
                float z=(.27F-n*.20F)*d;
                float a=.53F+n*.025F;
                fluidRay(o,.48F*x,.33F*h,z+.04F*d,(a+.05F+flare)*x,-.26F*h,z-.13F*d,.115F*w*m,.125F*d*m,n==0?RED:FIBRE);
                fluidRay(o,.49F*x,.36F*h,z,(a+.12F+flare)*x,-.22F*h,z-.25F*d,.16F*w*m,.15F*d*m,n==0?0x94646d:PLATE);
            }
        }
        if(!hasSeparateHead)fluidMaw(o,w,h,d,.055F,.46F,true);
    }

    private void fluidFin(TissueStride.Cell o,Joint j,int s,float w,float h,float d){
        float v=Math.max(w,Math.max(h,d)),t=v*stage;
        boolean vertical=w<Math.min(h,d);
        float x=s*.31F*w,y=.18F*h,z=-.26F*d;
        if(h>Math.max(w,d)*1.9F){ // urchin-like rays follow their local Y axis
            float tip=.45F*h+.21F*t;
            fluidRay(o,0,-.21F*h,0,0,tip,0,.20F*t,.19F*t,0x884853);
            fluidRay(o,0,.32F*h,0,0,tip+.29F*t,-.33F*t,.097F*t,.10F*t,PITH);
            return;
        }
        float u=x+s*t*(vertical?.05F:.46F),b=y+t*(vertical?.50F:-.13F+.04F*breath);
        fluidRay(o,x,y,z,u,b,z-.64F*t,vertical?.095F*t:.31F*t,vertical?.32F*t:.088F*t,HIDE);
        fluidRay(o,x,y,z,u,b+.03F*t,z-.71F*t,.072F*t,.11F*t,RED);
    }

    private void fluidFluke(TissueStride.Cell o,float w,float h,float d,boolean bird){
        float v=Math.max(w,Math.max(h,d)),k=stage*v;
        boolean across=bird||w>h;
        for(int s=-1;s<=1;s+=2){
            float x=.23F*s*w,y=.24F*s*h,z=-.32F*d;
            float l=k*(s==f.side()?.89F:.67F);
            float u=x+s*l*(across?.51F:.055F),p=y+s*l*(across?.085F:.62F);
            float b=z-l*(bird?1.04F:.58F);
            float wide=.29F*k,thin=.115F*k;
            fluidRay(o,x,y,z,u,p,b,across?wide:thin,across?thin:wide,HIDE);
            fluidRay(o,x,y,z,u,p+.026F*k,b,.083F*k,.095F*k,RED);
            fluidRay(o,u,p,b,u+.07F*s*k,p+.055F*s*k,b-.27F*k,across?.17F*k:thin,across?thin:.17F*k,DARK);
        }
    }

    // Distended lower bell and an off-centre, contracting siphon. Both
    // ventral lobes descend into the original ring of tentacle roots.
    private void mantleBody(TissueStride.Cell o,float w,float h,float d){
        float k=stage,m=replacing?1:k;
        float pulse=breath*.07F+strike*.11F;
        float a=w*(1.01F+pulse),b=d*(1.01F+pulse);
        float twist=f.side()*.16F*w*flow;
        o.box(0,-.15F*h,0,a*m,.64F*h*m,b*m,0,0,0,0x57434e);
        o.box(0,-.42F*h,0,.89F*w*m,.26F*h*m,.9F*d*m,0,0,0,DARK);
        o.box(0,.18F*h,-.015F*d,.84F*a*m,.55F*h*m,.84F*b*m,.085F,0,0,0x433642);
        float end=h*(.44F+.22F*k-pulse);
        fluidRay(o,0,.27F*h,-.025F*d,twist,end,-.12F*d,.63F*a*m,.65F*b*m,0x745360);
        fluidRay(o,twist,end-.06F*h,-.12F*d,twist*1.53F,end+.17F*h*k,-.26F*d,.39F*w*m,.40F*d*m,0xac7e75);
        for(int s=-1;s<=1;s+=2){
            float x=s*a;
            float fl=.16F+flow*(s==f.side()?.34F:.24F)+pulse;
            float tip=(.48F+fl)*x;
            fluidRay(o,.40F*x,-.30F*h,.13F*d,.30F*x+twist,end-.16F*h,-.115F*d,.27F*a*m,.50F*d*m,FIBRE);
            fluidRay(o,.49F*x,-.30F*h,.25F*d,.31F*x+twist,end-.14F*h,.04F*d,.14F*w*m,.26F*d*m,PLATE);
            fluidRay(o,.51F*x,-.16F*h,.21F*d,.37F*x+twist,end-.21F*h,.025F*d,.083F*w*k,.11F*d*k,RED);
            fluidRay(o,.35F*x,.13F*h,-.13F*d,tip,h*(.37F+pulse),-.32F*d,.37F*d*m,.15F*h*m,0x8c6774);
            fluidRay(o,.40F*x,.15F*h,-.04F*d,tip,h*(.40F+pulse),-.20F*d,.12F*d*k,.11F*h*k,RED);
            // Two long feeding palps grow out of the upper mantle and
            // curl around the real animated tentacles below the eye line.
            float span=Math.min(h*1.25F,Math.max(w,d))*m;
            float bob=sin(clock*.116F+s)*.16F;
            float root=.46F*x,outer=root+s*span*(.32F+.35F*flow+bob);
            float inner=outer+s*span*(.08F-bob);
            float tipY=h*(-.53F-.32F*flow+bob*.34F+.22F*strike);
            float tipZ=.28F*d+span*(.24F+.29F*strike);
            fluidRay(o,root,.06F*h,.18F*d,outer,-.21F*h,.39F*d,.26F*span,.24F*span,0x78535d);
            fluidRay(o,root,.12F*h,.26F*d,outer,-.19F*h,.48F*d,.13F*span,.12F*span,0xe25248);
            fluidRay(o,outer,-.21F*h,.39F*d,inner,tipY,tipZ,.18F*span,.20F*span,HIDE);
            fluidRay(o,inner,tipY,tipZ,inner-.23F*s*span,tipY-.12F*span,tipZ+.17F*span,.14F*span,.12F*span,SCAR);
            if(!hasSeparateHead)fluidRay(o,inner-.23F*s*span,tipY-.12F*span,tipZ+.17F*span,
                    inner-.35F*s*span,tipY+.03F*span,tipZ+.26F*span,.086F*span,.083F*span,BONE);
        }
        if(!hasSeparateHead)fluidMaw(o,a,h,b,.04F,.44F,false);
    }

    private void mantleArm(TissueStride.Cell o,int s,int i,float w,float h,float d){
        float t=Math.max(w,d)*stage;
        float l=h*(.59F*stage+flow*((i%3)==0?.48F:.22F)+.17F*strike*stage);
        float flex=sin(clock*.16F-.95F*i)*(.86F+.14F*pace);
        float x=s*l*(.49F+.26F*flex),z=l*(.28F+.22F*breath);
        float y=-.42F*h;
        fluidRay(o,0,.31F*h,0,0,y,0,1.33F*t,1.29F*t,0x72505c);
        fluidRay(o,0,y,0,x,y-l*.67F,z,1.08F*t,1.07F*t,0xa34051);
        if(i>=8)return;
        float tx=x+s*.14F*l,ty=y-l*.93F,tz=z+.24F*l;
        fluidRay(o,x,y-l*.67F,z,tx,ty,tz,.87F*t,.86F*t,HIDE);
        fluidRay(o,tx,ty,tz,tx-s*.20F*l,ty-.09F*l,tz+.19F*l,.63F*t,.61F*t,PLATE);
        fluidRay(o,tx-s*.20F*l,ty-.09F*l,tz+.19F*l,tx-s*.32F*l,ty+.04F*l,tz+.23F*l,.36F*t,.35F*t,PITH);
        // Two flush suction pads, alternating with the bend of the wrist.
        o.box(0,-.11F*h,.55F*d,.82F*t,.78F*t,.35F*t,0,0,0,SCAR);
        o.box(0,-.31F*h,.57F*d,.65F*t,.62F*t,.31F*t,0,0,0,RED);
    }

    // For models whose eyes are part of the thorax, recover the facial mass
    // on the same bone. Models with a mobile skull use the shared head pass.
    private void fluidMaw(TissueStride.Cell o,float w,float h,float d,float level,float front,boolean single){
        float m=replacing?1:stage;
        float y=level*h,z=front*d;
        float a=w*m,b=h*m;
        float l=Math.min(Math.max(w*.78F,h*.66F),d*1.45F)*m;
        float slit=y+.12F*b,lip=y-.064F*b;
        float angle=.14F+.043F*breath+.19F*strike;
        float reachZ=z+l*(.38F+charge*.11F);
        int voidColor=0x190e18,skin=0x785963;
        // Skull tapers toward the upper palate. The dark throat is set
        // back far enough to leave a real opening between the jaw tips.
        o.box(0,y+.03F*b,z,.86F*a,.55F*b,.37F*l,.07F,0,0,0x5d414f);
        o.box(0,y-.105F*b,z+.18F*l,.68F*a,.37F*b,.19F*l,0,0,0,voidColor);
        o.box(0,y+.013F*b,z+.31F*l,.50F*a,.18F*b,.29F*l,.085F,0,0,skin);
        o.box(0,lip,reachZ-.07F*l,.51F*a,.067F*b,.15F*l,.065F,0,0,0xa23943);
        float lower=lip-angle*b;
        o.box(0,lower-.05F*b,reachZ-.055F*l,.48F*a,.13F*b,.20F*l,angle,0,0,0x694652);
        o.box(0,lower+.01F*b,reachZ-.084F*l,.43F*a,.052F*b,.14F*l,angle,0,0,RED);
        if(single){
            o.box(0,slit+.028F*b,z+.20F*l,.56F*a,.28F*b,.13F*l,.03F,0,0,voidColor);
            o.box(0,slit+.03F*b,z+.278F*l,.37F*a,.176F*b,.066F*l,0,0,0,0xd16e54);
            o.box(0,slit+.03F*b,z+.325F*l,.114F*a,.184F*b,.052F*l,0,0,0,0xff3528);
            o.box(0,slit+.146F*b,z+.25F*l,.46F*a,.064F*b,.14F*l,.02F,0,0,0xb3887a);
        }
        for(int s=-1;s<=1;s+=2){
            float x=s*a;
            if(!single){
                o.box(.327F*x,slit,z+.165F*l,.275F*a,.19F*b,.18F*l,.04F,0,0,voidColor);
                o.box(.342F*x,slit,z+.26F*l,.216F*a,.043F*b,.03F*l,0,0,.04F*s,0xff3528);
                o.box(.463F*x,slit,z+.18F*l,.038F*a,.045F*b,.16F*l,.05F,0,0,0xff3528);
                o.box(.305F*x,slit+.105F*b,z+.177F*l,.31F*a,.107F*b,.235F*l,.10F,.107F*s,.044F*s,0x936572);
            }
            fluidRay(o,.406F*x,y+.05F*b,z,.225F*x,lip+.036F*b,reachZ-.08F*l,.155F*a,.15F*b,PLATE);
            fluidRay(o,.37F*x,y-.08F*b,z,.19F*x,lower-.055F*b,reachZ,.16F*a,.16F*b,HIDE);
            fluidRay(o,.396F*x,y-.058F*b,z+.06F*l,.234F*x,lower,reachZ-.047F*l,.065F*a,.054F*b,0xd84b52);
            // Offset lower incisors pass between the longer upper teeth.
            o.box(.19F*x,lip-.056F*b,reachZ-.016F*l,.077F*a,.164F*b,.096F*l,.165F,0,-.08F*s,BONE);
            o.box(.044F*x,lip-.029F*b,reachZ,.061F*a,.096F*b,.068F*l,.10F,0,0,PITH);
            o.box(.114F*x,lower+.05F*b,reachZ+.015F*l,.061F*a,.121F*b,.074F*l,.045F,0,.06F*s,BONE);
        }
    }
// Preserve the animated model. Each moving joint owns only its flesh,
    // never another face or another foot. Leave the native skin between cords.
    private boolean appendNative(TissueStride.Cell out,Joint j,float w,float h,float d){
        if(replacing||stage<.45F||mode!=Mode.UPRIGHT&&mode!=Mode.QUADRUPED)return false;
        if(Math.min(w,Math.min(h,d))<=.005F)return true;
        boolean low=mode==Mode.QUADRUPED;
        float k=.36F+.64F*ramp((stage-.45F)/.55F);
        int s=j.side()!=0?j.side():(j.order()%2==0?1:-1);
        // Hard limits even on models with extra arms, nested tails or claws.
        // Trunk 22, skull 18, arms 2*18, legs 4*6, tail 6.
        switch(j.role()){
            case TRUNK -> nativeTorso(out,w,h,d,k,low);
            case HEAD -> nativeBite(out,w,h,d,k,low);
            case ARM -> {
                if(j.order()<2)nativeGrasp(out,w,h,d,k,s);
            }
            case LEG -> {
                if(j.order()<4)nativeHaunch(out,w,h,d,k,s,low);
            }
            case TAIL -> {
                if(j.order()==0)nativeBrush(out,w,h,d,k);
            }
            default -> {}
        }
        return true;
    }

    private void nativeTorso(TissueStride.Cell o,float w,float h,float d,float k,boolean low){
        float gauge=Math.min(w,Math.max(h,d));
        float m=gauge*k*(.82F+.24F*f.bulk()+.035F*breath);
        // The pelvis and the scruff lie along different axes in a running
        // quadruped and a stooped biped. The extensors arch between them.
        float ay=low?.26F*h:-.34F*h,az=low?-.42F*d:-.41F*d;
        float by=low?.47F*h+.18F*m:.19F*h,bz=low?.05F*d:-.46F*d-.31F*m;
        float cy=low?.39F*h+.04F*m:.51F*h+.05F*m,cz=low?.48F*d:-.14F*d;
        float pull=.08F*f.side()*m;
        fluidRay(o,0,ay,az,pull,by,bz,.57F*m,.37F*m,DARK);
        fluidRay(o,pull,by,bz,0,cy,cz,.63F*m,.51F*m,HIDE);
        fluidRay(o,pull,by+(low?.17F*m:0),bz-(low?0:.18F*m),
                0,cy+.17F*m,cz,.14F*m,.12F*m,FIBRE);
        float sternY=low?-.12F*h:.08F*h,sternZ=.45F*d;
        float hollow=low?-.32F*h:-.27F*h;
        fluidRay(o,0,sternY,sternZ,0,hollow,.49F*d,.31F*m,.25F*m,DARK);
        for(int s=-1;s<=1;s+=2){
            float bulk=m*(s==f.side()?1:.78F);
            float hip=s*.36F*w;
            float root=s*(.42F*w+.086F*bulk);
            float neck=s*.19F*w;
            float py=low?.12F*h:.33F*h,pz=low?.24F*d:-.26F*d;
            // Axial fibres twist from the flank toward the nape. The upper
            // bight merges with the central mass instead of capping the arm.
            fluidRay(o,hip,ay,az,root,py,pz,.30F*bulk,.38F*bulk,HIDE);
            fluidRay(o,root,py,pz,neck,cy,cz,.34F*bulk,.38F*bulk,FIBRE);
            fluidRay(o,hip,ay,az,s*.26F*w+pull,by,bz,.24F*bulk,.24F*bulk,PLATE);
            fluidRay(o,s*.26F*w+pull,by,bz,neck,cy,cz,.28F*bulk,.31F*bulk,DARK);
            fluidRay(o,s*.30F*w,ay,az,s*.39F*w,by-.06F*m,bz,.10F*bulk,.12F*bulk,FIBRE);
            // A diagonal chest, pointed sternum and open flanks preserve
            // the host's own chest colour even at the maximum expression.
            float x=root+s*.06F*bulk;
            float ty=low?-.12F*h:.27F*h;
            fluidRay(o,root,py,pz,x,ty,.31F*d,.26F*bulk,.34F*bulk,DARK);
            fluidRay(o,x,ty,.31F*d,s*.08F*w,sternY,sternZ+.09F*m,.23F*bulk,.25F*bulk,HIDE);
            fluidRay(o,x,ty-.06F*bulk,.37F*d,s*.10F*w,sternY-.07F*m,sternZ+.18F*m,.109F*bulk,.11F*bulk,RED);
            fluidRay(o,x,ty-.06F*bulk,.30F*d,s*.22F*w,hollow,sternZ,.14F*bulk,.11F*bulk,FIBRE);
        }
    }

    private void nativeBite(TissueStride.Cell o,float w,float h,float d,float k,boolean low){
        // The real eye line, ears, nose and central snout stay exposed. Two
        // flensing jaw halves pivot from the sides of the moving head.
        float m=Math.min(w,Math.max(h,d))*k;
        float gap=(.055F+.045F*breath+.21F*strike)*m;
        float throatY=low?-.18F*h:-.38F*h;
        float depth=Math.max(d,.78F*w);
        float end=.46F*d+(low?.54F:.32F)*depth*(.52F*k+.48F*charge);
        float y=-.36F*h-gap;
        for(int s=-1;s<=1;s+=2){
            float b=s==f.side()?1:.74F;
            float x=s*.46F*w,cheek=x+s*.068F*m*b;
            float hinge=.12F*d;
            float tip=s*(.24F*w+.05F*m*b);
            float lip=end-.06F*depth*k;
            // Neck, masseter and the seam of the jaw share one hinge.
            fluidRay(o,s*.28F*w,throatY,-.43F*d,cheek,-.20F*h,hinge,.34F*m*b,.38F*m*b,DARK);
            fluidRay(o,x,.20F*h,-.33F*d,cheek,-.20F*h,hinge,.23F*m*b,.32F*m*b,HIDE);
            fluidRay(o,x+s*.09F*m,.10F*h,-.23F*d,cheek+s*.11F*m,-.17F*h,hinge,.089F*m,.106F*m,RED);
            fluidRay(o,cheek,-.20F*h,hinge,tip,y,end,.235F*m*b,.20F*m,DARK);
            fluidRay(o,cheek,-.16F*h,hinge,tip,y+.07F*m,lip,.18F*m*b,.11F*m,FIBRE);
            fluidRay(o,tip,y,end,tip*.65F,y+.06F*m,end+.13F*m,.136F*m,.165F*m,PLATE);
            fluidRay(o,tip*.65F,y+.06F*m,end+.13F*m,tip*.64F,y+(.14F+.105F*b)*m,end+.16F*m,.09F*m,.079F*m,BONE);
            float cusp=s*.36F*w;
            fluidRay(o,x,-.13F*h,.33F*d,cusp,-.15F*h,lip,.16F*m*b,.16F*m,HIDE);
            fluidRay(o,cusp,-.15F*h,lip,cusp*.91F,-.15F*h-.18F*m*b,lip+.06F*m,.084F*m,.09F*m,PITH);
        }
    }

    // A few Geo models rotate the cube inside its arm bone at bind time.
    // In that case the distal end is +Z rather than -Y. Rotate only the
    // new geometry, leaving the captured animation completely untouched.
    private static void nativeCord(TissueStride.Cell o,boolean alongZ,float x,float y,float z,
                                   float u,float v,float t,float a,float b,int color){
        if(alongZ)fluidRay(o,x,z,-y,u,t,-v,a,b,color);
        else fluidRay(o,x,y,z,u,v,t,a,b,color);
    }

    private void nativeGrasp(TissueStride.Cell o,float w,float h,float d,float k,int side){
        boolean forward=d>h*1.21F;
        float len=forward?d:h,deep=forward?h:d;
        float size=Math.min(w,Math.min(deep,len));
        float b=side==f.side()?1:.70F;
        float m=size*k*b;
        float x=.4F*side*w,elbow=x+side*.25F*m;
        float y=-.04F*len,z=-.24F*deep;
        float palm=side*.14F*w;
        float palmY=-.43F*len,palmZ=.20F*deep+.10F*m;
        // Opposed muscle groups climb the arm, cross over the elbow and
        // converge on the palm. The hand can rotate without detaching them.
        nativeCord(o,forward,.18F*side*w,.44F*len,.17F*deep,elbow,y,z,.92F*m,.72F*m,HIDE);
        nativeCord(o,forward,.37F*side*w,.39F*len,.34F*deep,elbow+side*.18F*m,y,z,.36F*m,.44F*m,FIBRE);
        nativeCord(o,forward,.27F*side*w,.38F*len,.33F*deep,x,.06F*len,.57F*deep,.55F*m,.52F*m,DARK);
        nativeCord(o,forward,elbow,y,z,palm,palmY,palmZ,1.06F*m,.85F*m,HIDE);
        nativeCord(o,forward,elbow+side*.27F*m,y,z,palm+.36F*side*m,palmY,palmZ,.31F*m,.35F*m,PLATE);
        nativeCord(o,forward,x,.06F*len,.57F*deep,palm,palmY,palmZ,.56F*m,.52F*m,FIBRE);
        nativeCord(o,forward,x+side*.04F*m,.06F*len,.68F*deep,palm,palmY,palmZ+.16F*m,.16F*m,.22F*m,RED);
        nativeCord(o,forward,-.23F*side*w,.02F*len,.34F*deep,palm,palmY,palmZ,.44F*m,.48F*m,DARK);
        nativeCord(o,forward,palm,palmY+.12F*m,palmZ,palm,palmY-.28F*m,palmZ+.08F*m,1.37F*m,.82F*m,DARK);
        // The central digit grows longer, while the two neighbours curl in.
        float claw=m*(.71F+.36F*f.grip()+.21F*strike);
        float curl=.35F+.29F*strike+.055F*breath;
        for(int n=-1;n<=1;n++){
            float root=palm+.46F*m*n;
            float tip=root+.11F*m*n;
            float bend=palmY-.18F*m-claw*(n==0?.75F:.56F);
            float z1=palmZ+.32F*m;
            float z2=z1+curl*claw;
            nativeCord(o,forward,root,palmY,palmZ,tip,bend,z1,.35F*m,.39F*m,HIDE);
            nativeCord(o,forward,tip,bend,z1,tip,bend-.24F*m,z2,.24F*m,.27F*m,SCAR);
            nativeCord(o,forward,tip,bend-.24F*m,z2,root,bend-.11F*m,z2+.34F*m,.14F*m,.15F*m,BONE);
        }
    }

    private void nativeHaunch(TissueStride.Cell o,float w,float h,float d,float k,int s,boolean low){
        // Keep all tissue above the native sole, including splayed short legs.
        float m=Math.min(h,Math.min(w,d))*k*(low?1:.83F);
        float x=s*.42F*w,u=x+s*.14F*m;
        float y=.07F*h,z=.26F*d;
        fluidRay(o,x*.6F,.38F*h,-.25F*d,u,y,z,.60F*m,.52F*m,HIDE);
        fluidRay(o,x,.29F*h,-.31F*d,u+s*.17F*m,y,z,.26F*m,.29F*m,FIBRE);
        fluidRay(o,u,y,z,.27F*s*w,-.27F*h,-.30F*d,.38F*m,.37F*m,DARK);
        fluidRay(o,u+s*.14F*m,y,z,.40F*s*w,-.27F*h,-.22F*d,.13F*m,.14F*m,RED);
        fluidRay(o,x*.51F,.27F*h,.40F*d,u,y,.45F*d,.33F*m,.31F*m,PLATE);
        fluidRay(o,u,y,.45F*d,.21F*s*w,-.21F*h,.42F*d,.18F*m,.20F*m,HIDE);
    }

    private void nativeBrush(TissueStride.Cell o,float w,float h,float d,float k){
        float len=Math.max(h,d),m=k*Math.max(w,Math.min(h,d));
        boolean along=h>d;
        float wave=sin(clock*.17F)*.10F;
        for(int s=-1;s<=1;s+=2){
            float end=len*(.44F+.36F*k)+.11F*s*m*f.side();
            float x=s*.35F*w,b=x+s*.28F*m;
            float t=(wave+.22F*s)*m;
            nativeCord(o,along,x,0,-.05F*len,b,.06F*m,-.43F*len,.66F*m,.54F*m,HIDE);
            nativeCord(o,along,b,.06F*m,-.43F*len,x,t,-end,.37F*m,.39F*m,s==f.side()?FIBRE:DARK);
            nativeCord(o,along,x,t,-end,.5F*x,t-.08F*m,-end-.25F*m,.21F*m,.20F*m,SCAR);
        }
    }

    // Late fluid bodies retain the sampled hinges. The two growths differ
    // in actual load-bearing geometry, including their jaw and tail pivots.
    private enum WaterAir {
        ALLAY(0x67b9cd), BAT(0xb87577), BEE(0xe69839), PARROT(0xdf5143),
        PHANTOM(0x798dcc), VEX(0xb4a9d0),
        COD(0xbe9868), DOLPHIN(0x7da4b4), ELDER(0xd3aaa1), GUARDIAN(0x65aa95),
        PUFFER(0xe09c47), SALMON(0xef7761), TADPOLE(0xaa824e), TROPICAL(0xe79a6d),
        GHAST(0xe1cdc2), GLOW(0x57e1cf), SQUID(0x8395bd);
        final int edge;
        WaterAir(int edge){this.edge=edge;}
        boolean sentinel(){return this==GUARDIAN||this==ELDER;}
        boolean spirit(){return this==ALLAY||this==VEX;}
    }

    private boolean alternateFluid(TissueStride.Cell o,Joint j,float w,float h,float d,int branch,String id){
        if(branch<0||branch>2||id==null||mode!=Mode.WINGED&&mode!=Mode.SWIMMER&&mode!=Mode.MANTLE)return false;
        WaterAir p=switch(id){
            case "minecraft:allay" -> WaterAir.ALLAY;
            case "minecraft:bat" -> WaterAir.BAT;
            case "minecraft:bee" -> WaterAir.BEE;
            case "minecraft:parrot" -> WaterAir.PARROT;
            case "minecraft:phantom" -> WaterAir.PHANTOM;
            case "minecraft:vex" -> WaterAir.VEX;
            case "minecraft:cod" -> WaterAir.COD;
            case "minecraft:dolphin" -> WaterAir.DOLPHIN;
            case "minecraft:elder_guardian" -> WaterAir.ELDER;
            case "minecraft:guardian" -> WaterAir.GUARDIAN;
            case "minecraft:pufferfish" -> WaterAir.PUFFER;
            case "minecraft:salmon" -> WaterAir.SALMON;
            case "minecraft:tadpole" -> WaterAir.TADPOLE;
            case "minecraft:tropical_fish" -> WaterAir.TROPICAL;
            case "minecraft:ghast" -> WaterAir.GHAST;
            case "minecraft:glow_squid" -> WaterAir.GLOW;
            case "minecraft:squid" -> WaterAir.SQUID;
            default -> null;
        };
        if(p==null)return false;
        boolean wide=branch==2;
        int i=j.order(),s=j.side()==0?(i%2==0?1:-1):j.side();
        switch(j.role()){
            case TRUNK -> {
                if(branch==0)balancedBody(o,p,w,h,d);
                else switch(mode){
                    case WINGED -> alternateBreast(o,p,wide,w,h,d);
                    case SWIMMER -> alternateHull(o,p,wide,w,h,d);
                    case MANTLE -> alternateBell(o,p,wide,w,h,d);
                    default -> {return false;}
                }
                if(!hasSeparateHead&&replacing){
                    float at=mode==Mode.MANTLE?-.04F*h:.035F*h;
                    alternateMuzzle(o,p,wide,w*.89F,h*.79F,Math.min(d,Math.max(w,h)*1.15F)*.72F,at,.40F*d);
                }
            }
            case HEAD -> {
                if(!replacing)return false;
                alternateMuzzle(o,p,wide,w,h,d,0,0);
            }
            case WING -> {if(i<4)alternateWing(o,p,wide,s,i,w,h,d);}
            case FIN -> {
                // Tropical dorsal joints sit above the flattened body. The hull owns its crest.
                if(i<18&&(p!=WaterAir.TROPICAL||j.side()!=0))alternateFin(o,p,wide,s,i,w,h,d);
            }
            case TAIL -> {if(i==0)alternateTail(o,p,wide,w,h,d);}
            case TENTACLE -> {if(i<12)alternateWrist(o,p,wide,i,s,w,h,d);}
            default -> {}
        }
        return true;
    }

    /** The balanced branch retains host-specific optics, hinge thicknesses
     * and caudal motion. All coordinates remain relative to the native joint. */
    private void balancedBody(TissueStride.Cell o,WaterAir p,float w,float h,float d){
        float t=Math.min(h,Math.max(w,.48F*d));
        float pulse=breath*.06F+.11F*strike;
        if(mode==Mode.WINGED){
            boolean flat=p==WaterAir.PHANTOM,bee=p==WaterAir.BEE;
            float width=w*(flat?1.44F:bee?1.1F:p.spirit()?.84F:1);
            float high=h*(flat?.66F:bee?.90F:p==WaterAir.PARROT?1.16F:1);
            float len=Math.max(d,.59F*high)*(flat?1.23F:1);
            o.box(0,0,0,width,high*.88F,len,-.084F,0,0,HIDE);
            o.box(0,-.25F*h,.14F*d,width*.77F,high*.66F,len*.67F,-.21F,0,0,FIBRE);
            float back=-.5F*len;
            for(int i=0;i<3;i++){
                float n=i/3F,drop=bee?.08F:p.spirit()?.30F:.15F;
                float lift=(flat?.19F:-drop)*n+pulse;
                float mass=1-n*(bee?.65F:.84F);
                o.box(0,lift*h,back-len*.235F*i,width*.90F*mass,high*mass,.33F*len,
                        n*.13F,0,0,i%2==0?p.edge:DARK);
            }
            for(int s=-1;s<=1;s+=2){
                float x=s*width;
                fluidRay(o,.13F*x,-.31F*h,.21F*d,.51F*x,.26F*high,-.18F*len,.26F*width,.30F*high,PLATE);
                fluidRay(o,.24F*x,-.29F*h,.31F*d,.56F*x,.19F*high,-.11F*len,.106F*width,.15F*high,p.edge);
                if(flat||p.spirit()){
                    float tip=(flat?.88F:.54F)*x;
                    fluidRay(o,.27F*x,0,-.16F*len,tip,(.22F+pulse)*h,-.95F*len,.26F*width,.15F*high,HIDE);
                    fluidRay(o,tip,(.22F+pulse)*h,-.95F*len,tip*.73F,pulse*h,-1.47F*len,.087F*width,.112F*high,p.edge);
                }
            }
            if(bee)fluidRay(o,0,0,-.89F*len,0,-(.21F+.27F*strike)*h,-1.39F*len,.143F*width,.131F*high,BONE);
        }else if(mode==Mode.SWIMMER){
            boolean round=p.sentinel()||p==WaterAir.PUFFER;
            float g=p==WaterAir.PUFFER?1.12F+pulse*1.52F:1;
            float width=w*g*(p==WaterAir.TADPOLE?1.24F:.98F),height=h*g*(p==WaterAir.TROPICAL?1.21F:.96F);
            float fin=p==WaterAir.SALMON?.58F:p==WaterAir.TROPICAL?.89F:p==WaterAir.DOLPHIN?.54F:.32F;
            float l=d*(p==WaterAir.SALMON?1.2F:p==WaterAir.TADPOLE?.84F:1);
            o.box(0,.011F*h,.13F*d,width,height,.74F*l,-.05F,0,0,p.sentinel()?PLATE:HIDE);
            o.box(0,-.21F*h,-.11F*d,.79F*width,.58F*height,.82F*l,.06F,0,0,p.edge);
            o.box(0,.12F*h,-.28F*d,.82F*width,.65F*height,.64F*l,0,0,0,PLATE);
            float swing=sin(clock*.23F)*(.046F+.094F*pace)*width;
            fluidRay(o,0,0,-.11F*l,swing,0,-.73F*l,.51F*width,.54F*height,DARK);
            if(!round){
                float lift=.40F*height+fin*t;
                fluidRay(o,0,.22F*h,.12F*l,swing,lift,-.41F*l,.14F*width,.35F*l,p.edge);
                fluidRay(o,0,.23F*h,-.18F*l,swing,lift,-.41F*l,.13F*width,.21F*l,PLATE);
            }
            for(int s=-1;s<=1;s+=2){
                float x=s*width;
                for(int i=0;i<3;i++){
                    float at=(.36F-.22F*i)*l;
                    if(round){
                        float lift=(.49F-.48F*i)*height;
                        fluidRay(o,.29F*x,.54F*lift,at,.81F*x,lift*1.51F,at-.16F*l,.18F*width,.18F*height,
                                i==1?p.edge:BONE);
                    }else{
                        float hinge=(.56F+pulse+.022F*i)*x;
                        fluidRay(o,.38F*x,.31F*h,at,hinge,-.21F*h,at-.23F*l,.178F*width,.125F*l,i==1?p.edge:PLATE);
                        fluidRay(o,.41F*x,.26F*h,at+.021F*d,hinge*1.07F,-.21F*h,at-.18F*l,.092F*width,.066F*l,FIBRE);
                    }
                }
            }
        }else{
            boolean broad=p==WaterAir.GHAST;
            float width=w*(broad?1.13F:1+pulse),height=h*(broad?.91F:1-pulse);
            o.box(0,-.11F*h,0,width,height*.79F,d,0,0,0,broad?0x9b7978:HIDE);
            o.box(0,.29F*h,-.071F*d,width*.82F,height*.42F,d*.91F,.16F,0,0,PLATE);
            o.box(0,-.41F*h,0,width*.92F,height*.28F,.91F*d,0,0,0,DARK);
            float high=(broad?.54F:.81F+pulse)*height;
            fluidRay(o,0,.21F*h,0,0,high,-.23F*d,width*.63F,.57F*d,broad?BONE:HIDE);
            for(int s=-1;s<=1;s+=2){
                float x=width*s;
                for(int i=0;i<3;i++){
                    float z=(.28F-.25F*i)*d;
                    float a=(.59F+.06F*i+pulse)*x;
                    fluidRay(o,.32F*x,.21F*h,z,a,-.28F*h,z-.11F*d,.21F*width,.23F*d,PLATE);
                    fluidRay(o,a,-.28F*h,z-.11F*d,a*.85F,(-.49F+pulse)*h,z+.07F*d,.127F*width,.14F*d,
                            p==WaterAir.GLOW?0x75fff3:p.edge);
                }
            }
        }
    }

    private void alternateMuzzle(TissueStride.Cell o,WaterAir p,boolean wide,float w,float h,float d,float y,float z){
        float x=w*(wide?1.18F:.91F),v=h*(wide?.86F:1.03F);
        float l=Math.max(d,.62F*Math.min(w,h)),snap=.055F*breath+.24F*strike;
        float front=z+.38F*l;
        int light=0xff3528;
        if(p==WaterAir.PHANTOM){
            // A blind keel running straight into the wing roots.
            float a=.68F*x,t=z+(wide?.89F:1.29F)*l;
            fluidRay(o,0,y,z-.45F*d,0,y+.03F*v,t,a,.54F*v,0x404057);
            for(int s=-1;s<=1;s+=2){
                fluidRay(o,.47F*s*x,y,z-.19F*l,.24F*s*x,y+.16F*v,t,.23F*x,.27F*v,p.edge);
                fluidRay(o,.37F*s*x,y-.13F*v,z,.14F*s*x,y-(.36F+snap)*v,t-.11F*l,.18F*x,.20F*v,FIBRE);
            }
            return;
        }
        o.box(0,y,z-.02F*d,.87F*x,.81F*v,1.04F*d,.04F,0,0,p==WaterAir.GHAST?0xae8684:HIDE);
        o.box(0,y+.22F*v,z-.08F*d,.72F*x,.53F*v,.88F*d,.12F,0,0,p==WaterAir.BEE?0xbc7225:PLATE);
        if(p.sentinel()){
            float q=p==WaterAir.ELDER?1.14F:1;
            float lens=x*.85F*q;
            o.box(0,y,front+.12F*l,lens*1.22F,.96F*v,.42F*l,0,0,0,DARK);
            o.box(0,y,front+.34F*l,lens,.79F*v,.19F*l,0,0,0,p.edge);
            o.box(0,y,front+.46F*l,lens*.72F,.64F*v,.13F*l,0,0,0,p==WaterAir.ELDER?BONE:0xe8bd84);
            float focus=.06F*breath*x;
            o.box(focus,y,front+.54F*l,.53F*lens,.58F*v,.12F*l,0,0,0,0x241521);
            o.box(focus,y,front+.61F*l,(wide?.46F:.17F)*lens,(wide?.14F:.56F)*v,.055F*l,0,0,0,light);
            for(int s=-1;s<=1;s+=2)
                o.box(0,y+s*(.415F-.14F*strike)*v,front+.42F*l,lens,.14F*v,.25F*l,.15F*s,0,0,HIDE);
            return;
        }
        if(p==WaterAir.BEE){
            for(int s=-1;s<=1;s+=2){
                float a=s*x;
                o.box(.37F*a,y+.04F*v,front,.41F*x,.72F*v,.53F*l,0,-s*.15F,0,0x201626);
                o.box(.39F*a,y+.08F*v,front+.28F*l,.32F*x,.56F*v,.09F*l,0,-s*.15F,0,0x893338);
                o.box(.52F*a,y+.06F*v,front+.21F*l,.145F*x,.48F*v,.27F*l,0,-s*.25F,0,0x502434);
                o.box(.33F*a,y+.23F*v,front+.342F*l,.124F*x,.17F*v,.08F*l,0,0,0,light);
                fluidRay(o,.17F*a,y+.29F*v,front,.35F*a,y+.72F*v,front+.22F*l,.078F*x,.085F*l,DARK);
                fluidRay(o,.35F*a,y+.72F*v,front+.22F*l,.53F*a,y+.79F*v,front+.39F*l,.088F*x,.092F*l,p.edge);
                fluidRay(o,.21F*a,y-.17F*v,front,.13F*a,y-.39F*v,front+(wide?.37F:.54F)*l,.133F*x,.19F*v,PLATE);
            }
            fluidRay(o,0,y-.20F*v,front,0,y-(wide?.68F:.42F)*v,front+(wide?.31F:.79F)*l,.095F*x,.12F*v,RED);
            return;
        }
        if(p==WaterAir.SQUID||p==WaterAir.GLOW){
            // Lateral W pupils and inverted, interlocking mouth parts.
            for(int s=-1;s<=1;s+=2){
                float a=s*x;
                o.box(.47F*a,y+.11F*v,front,.44F*x,.49F*v,.50F*l,0,0,0,DARK);
                o.box(.49F*a,y+.11F*v,front+.25F*l,.38F*x,.36F*v,.12F*l,0,0,0,p==WaterAir.GLOW?p.edge:PITH);
                o.box(.49F*a,y+.11F*v,front+.32F*l,.36F*x,.097F*v,.05F*l,0,0,0,DARK);
                o.box(.49F*a,y+.11F*v,front+.34F*l,.093F*x,.24F*v,.04F*l,0,0,0,0x150f19);
                o.box(.693F*a,y+.11F*v,front,.068F*x,.26F*v,.34F*l,0,0,0,p.edge);
                fluidRay(o,.36F*a,y-.075F*v,front,.24F*a,y-(wide?.41F:.27F)*v,front+.51F*l,.17F*x,.21F*v,FIBRE);
            }
            o.box(0,y-.08F*v,front+.25F*l,.45F*x,.42F*v,.49F*l,.12F,0,0,DARK);
            o.box(0,y-.08F*v,front+.47F*l,.31F*x,.235F*v,.29F*l,-.38F,0,0,SCAR);
            fluidRay(o,0,y-.33F*v,front+.22F*l,0,y-(.16F+snap)*v,front+.75F*l,.20F*x,.14F*v,BONE);
            return;
        }
        if(p==WaterAir.PARROT){
            float q=wide?.82F:1.09F;
            fluidRay(o,0,y+.28F*v,z+.12F*l,0,y+q*v,z-.53F*l,.41F*x,.46F*l,p.edge);
            fluidRay(o,0,y+.32F*v,z+.32F*l,0,y+q*.84F*v,z-.23F*l,.32F*x,.23F*l,0xf1a652);
            for(int s=-1;s<=1;s+=2){
                o.box(.37F*s*x,y+.085F*v,front,.30F*x,.52F*v,.41F*l,-.11F,0,0,0xe5b791);
                o.box(.41F*s*x,y+.12F*v,front+.10F*l,.28F*x,.25F*v,.32F*l,0,0,0,DARK);
                o.box(.47F*s*x,y+.15F*v,front+.22F*l,.17F*x,.129F*v,.17F*l,0,0,0,light);
            }
            float end=front+q*.64F*l;
            fluidRay(o,0,y+.14F*v,front,0,y+.04F*v,end,.52F*x,.38F*v,0xe89a50);
            fluidRay(o,0,y+.10F*v,end,0,y-.28F*v,end+.09F*l,.39F*x,.28F*l,0xc37548);
            fluidRay(o,0,y-.24F*v,end+.08F*l,0,y-.46F*v,end-.075F*l,.225F*x,.145F*l,DARK);
            fluidRay(o,0,y-.21F*v,front,0,y-(.34F+snap)*v,end-.11F*l,.32F*x,.19F*v,SCAR);
            return;
        }
        if(p==WaterAir.DOLPHIN){
            o.box(0,y+.18F*v,z+.16F*l,.92F*x,.68F*v,.97F*l,.12F,0,0,0x72889d);
            o.box(0,y+.12F*v,front+.21F*l,.78F*x,.54F*v,.49F*l,.17F,0,0,p.edge);
            for(int s=-1;s<=1;s+=2){
                o.box(.447F*s*x,y+.025F*v,front,.16F*x,.21F*v,.42F*l,0,0,0,DARK);
                o.box(.51F*s*x,y+.042F*v,front+.13F*l,.095F*x,.089F*v,.221F*l,0,0,0,light);
            }
            float tip=front+(wide?.86F:1.11F)*l;
            fluidRay(o,0,y-.085F*v,front,0,y-.115F*v,tip,.45F*x,.205F*v,0x537387);
            fluidRay(o,0,y-.27F*v,front,0,y-(.30F+snap)*v,tip-.03F*l,.40F*x,.151F*v,0xc9b7aa);
            fluidRay(o,0,y-.18F*v,front,0,y-(.23F+snap)*v,tip-.01F*l,.35F*x,.064F*v,FIBRE);
            return;
        }
        if(p==WaterAir.BAT){
            for(int s=-1;s<=1;s+=2){
                float a=s*x,u=(wide?.76F:.59F)*a;
                fluidRay(o,.30F*a,y+.16F*v,z,u,y+.97F*v,z-.16F*l,.33F*x,.24F*l,DARK);
                fluidRay(o,.32F*a,y+.26F*v,z+.12F*l,u,y+.95F*v,z-.04F*l,.20F*x,.12F*l,0xc25f63);
                fluidRay(o,u,y+.90F*v,z-.16F*l,u+.07F*a,y+1.37F*v,z-.33F*l,.147F*x,.14F*l,PLATE);
                o.box(.37F*a,y+.05F*v,front,.24F*x,.24F*v,.45F*l,0,0,0,DARK);
                o.box(.36F*a,y+.045F*v,front+.227F*l,.105F*x,.095F*v,.07F*l,0,0,0,light);
                o.box(.18F*a,y-.30F*v,front+.34F*l,.112F*x,.37F*v,.121F*l,.12F,0,.07F*s,BONE);
            }
            o.box(0,y-.17F*v,front+.12F*l,.55F*x,.32F*v,.46F*l,0,0,0,DARK);
            o.box(0,y-.05F*v,front+.35F*l,.34F*x,.18F*v,.135F*l,0,0,0,p.edge);
            o.box(0,y-(.38F+snap)*v,front+.11F*l,.41F*x,.18F*v,.46F*l,.17F+snap,0,0,0x713947);
            return;
        }
        o.box(0,y-.13F*v,front,.72F*x,.49F*v,.41F*l,0,0,0,0x170f1b);
        for(int side=-1;side<=1;side+=2){
            float a=side*x;
            float eye=p==WaterAir.TADPOLE?.53F:.36F;
            o.box(eye*a,y+.10F*v,front,.32F*x,.33F*v,.48F*l,.10F,-side*.12F,0,DARK);
            o.box(eye*a,y+.085F*v,front+.245F*l,(wide?.14F:.22F)*x,(wide?.21F:.072F)*v,.063F*l,0,-side*.12F,.08F*side,light);
            o.box((eye+.154F)*a,y+.10F*v,front+.08F*l,.073F*x,.068F*v,.31F*l,.09F,0,0,light);
            if(p.spirit()){
                float u=(wide?.82F:.51F)*a;
                fluidRay(o,.30F*a,y+.20F*v,z,u,y+.77F*v,z-(wide?.12F:.46F)*l,.20F*x,.17F*l,DARK);
                fluidRay(o,.33F*a,y+.28F*v,z+.063F*l,u,y+.74F*v,z-(wide?.04F:.38F)*l,.106F*x,.075F*l,p.edge);
            }
            if(wide){
                // The two mandibles swing outward before the strike.
                float elbow=(.59F+.15F*strike)*a,tip=(.32F+.25F*snap)*a;
                float low=y-(.23F+snap)*v;
                fluidRay(o,.37F*a,y-.14F*v,z+.16F*l,elbow,low,front+.32F*l,.27F*x,.30F*v,PLATE);
                fluidRay(o,elbow,low,front+.32F*l,tip,low+.045F*v,front+.65F*l,.21F*x,.21F*v,FIBRE);
                fluidRay(o,tip,low+.045F*v,front+.65F*l,tip*.55F,low+.19F*v,front+.72F*l,.101F*x,.139F*v,BONE);
                o.box(.16F*a,y-.114F*v,front+.239F*l,.107F*x,.21F*v,.108F*l,.21F,0,.1F*side,PITH);
            }
        }
        if(wide){
            o.box(0,y-.32F*v,front+.10F*l,.52F*x,.21F*v,.62F*l,.14F+snap,0,0,HIDE);
            o.box(0,y-.20F*v,front+.24F*l,.41F*x,.085F*v,.42F*l,.14F+snap,0,0,RED);
        }else{
            float tip=front+l*(p.spirit()?.40F:.67F);
            float low=y-(.31F+snap)*v;
            float jaw=.44F*x;
            fluidRay(o,0,y+.01F*v,front,0,y-.061F*v,tip,jaw,.19F*v,0x825d62);
            fluidRay(o,0,y-.21F*v,front,0,low,tip-.04F*l,jaw*.88F,.15F*v,HIDE);
            fluidRay(o,0,y-.15F*v,front+.05F*l,0,low+.045F*v,tip-.09F*l,jaw*.71F,.068F*v,RED);
            o.box(0,y-.109F*v,tip,jaw*.74F,.17F*v,.16F*l,-.30F,0,0,p.edge);
            for(int s=-1;s<=1;s+=2){
                o.box(.35F*jaw*s,y-.177F*v,tip-.14F*l,.16F*jaw,.171F*v,.092F*l,.1F,0,.1F*s,PITH);
                o.box(.30F*jaw*s,low+.092F*v,tip-.27F*l,.16F*jaw,.134F*v,.071F*l,-.2F,0,0,BONE);
            }
        }
    }

    private void alternateBreast(TissueStride.Cell o,WaterAir p,boolean wide,float w,float h,float d){
        float m=replacing?1:stage;
        float x=w*m*(wide?1.24F:.87F),y=h*m*(p==WaterAir.PHANTOM?.65F:wide?1.07F:.85F);
        float l=Math.max(d,.70F*w),v=sin(clock*.18F)*.07F;
        o.box(0,0,.13F*d,x,y,.73F*d*m,-.11F,0,0,HIDE);
        o.box(0,-.22F*h,.12F*d,x*.70F,y*.80F,d*.56F*m,-.23F,0,0,DARK);
        for(int s=-1;s<=1;s+=2){
            fluidRay(o,s*.08F*w,-.37F*h,.38F*d,s*.41F*x,.27F*y,-.19F*d,.29F*x,.27F*y,PLATE);
            fluidRay(o,s*.14F*w,-.41F*h,.38F*d,s*.49F*x,.23F*y,-.19F*d,.083F*x,.15F*y,p.edge);
        }
        if(p==WaterAir.BEE){
            float band=x*(wide?1.08F:1.01F);
            float depth=y*(wide?1.04F:1.13F);
            o.box(0,.035F*h,-.27F*l,band,depth,.42F*l*m,.035F,0,0,p.edge);
            o.box(0,.05F*h,-.55F*l,band*.97F,depth*.98F,.31F*l*m,.05F,0,0,DARK);
            o.box(0,.055F*h,-.78F*l,band*.82F,depth*.86F,.29F*l*m,-.10F,0,0,p.edge);
            o.box(0,.01F*h,-.97F*l,band*.58F,depth*.62F,.28F*l*m,-.16F,0,0,DARK);
            fluidRay(o,0,0,-1.03F*l,0,-(.14F+strike*.32F)*h,-(wide?1.33F:1.57F)*l,.13F*x,.12F*y,PITH);
            return;
        }
        if(wide){
            float bulb=.89F;
            o.box(0,-.06F*h,-.39F*d,x*.87F*bulb,y*bulb,.59F*d*m,.12F,0,0,p.edge);
            o.box(0,-.10F*h,-.61F*d,x*.81F*bulb,y*.93F*bulb,.32F*d*m,.15F,0,0,HIDE);
            for(int s=-1;s<=1;s+=2){
                float tip=s*x*(.77F+.22F*reach);
                fluidRay(o,.28F*s*x,0,-.37F*d,tip,(.24F+v)*y,-.74F*l,.34F*x,.22F*y,FIBRE);
                fluidRay(o,tip,(.24F+v)*y,-.74F*l,tip*.91F,(.17F+v)*y,-1.13F*l,.18F*x,.12F*y,SCAR);
            }
        }else{
            float tipY=y*(.14F+v-.20F*strike);
            fluidRay(o,0,0,-.16F*d,0,tipY,-.63F*l,.61F*x,.62F*y,DARK);
            fluidRay(o,0,tipY,-.57F*l,0,tipY*.8F,-.94F*l,.53F*x,.49F*y,p.edge);
            fluidRay(o,0,tipY*.8F,-.87F*l,0,-.13F*y,-1.26F*l,.36F*x,.32F*y,HIDE);
            fluidRay(o,0,-.13F*y,-1.24F*l,0,-.29F*y,-1.53F*l,.12F*x,.12F*y,p==WaterAir.BEE?BONE:RED);
        }
    }

    private void alternateWing(TissueStride.Cell o,WaterAir p,boolean wide,int s,int i,float w,float h,float d){
        float v=Math.max(w,Math.max(h,d))*stage;
        boolean fold=w<Math.min(h,d),vertical=d<Math.min(w,h);
        float wave=sin(clock*(p==WaterAir.BEE?.64F:.28F)-.41F*i)*(.085F+.09F*pace);
        if(p==WaterAir.ALLAY||p==WaterAir.VEX){
            float lift=wave+(wide?.26F:.53F);
            float jointX=s*.41F*v,jointY=lift*v,jointZ=-.18F*v;
            float tipX=s*(wide?1.37F:1.11F)*v,tipY=(lift+.22F+wave)*v,tipZ=-(wide?.66F:1.19F)*v;
            int color=p==WaterAir.ALLAY?0x71dee4:0xad77d2;
            fluidRay(o,-.12F*w*s,0,.16F*d,jointX,jointY,jointZ,.16F*v,.15F*v,HIDE);
            fluidRay(o,jointX,jointY,jointZ,tipX,tipY,tipZ,.141F*v,.124F*v,color);
            for(int n=0;n<4;n++){
                float u=n*.286F,tx=jointX+(tipX-jointX)*u,ty=jointY+(tipY-jointY)*u,tz=jointZ+(tipZ-jointZ)*u;
                float end=tx+s*(.27F-.28F*u)*v,drop=ty-(n%2==1?.49F:.74F)*v,back=tz-(n%2==0?.83F:.47F)*v;
                fluidRay(o,tx,ty,tz,end,drop,back,.29F*v,.104F*v,n==1?0x793c58:0x385e78);
                fluidRay(o,tx,ty,tz,end-s*.085F*v,drop-.074F*v,back,.088F*v,.081F*v,n==0?0x75fff3:color);
            }
            return;
        }

        if(p==WaterAir.BEE||p==WaterAir.PHANTOM||p==WaterAir.BAT){
            boolean bee=p==WaterAir.BEE,blind=p==WaterAir.PHANTOM;
            float base=-.33F*s*w,len=bee?.74F:blind?1.16F:.90F;
            float tx=s*v*(len+(wide?.18F:.03F)),ty=v*((blind?.29F:bee?.53F:.38F)+wave);
            float back=v*(wide?-.23F:-.56F);
            fluidRay(o,base,0,.29F*d,tx,ty,back,(bee?.29F:.39F)*v,.11F*v,bee?0xa99a8f:blind?0x555680:HIDE);
            fluidRay(o,base,0,.36F*d,tx,ty+.05F*v,back+.08F*v,.074F*v,.088F*v,bee?BONE:p.edge);
            if(i>1)return;
            if(bee){
                fluidRay(o,base,0,.09F*d,tx*.87F,ty*.81F,back-.32F*v,.24F*v,.09F*v,0x8c6878);
                fluidRay(o,base,0,-.16F*d,tx*.55F,ty*.47F,back-.48F*v,.18F*v,.068F*v,0xceaca2);
            }else{
                for(int n=0;n<3;n++){
                    float t=(n+1)*.24F;
                    float x=tx+(base-tx)*t,y=ty*(1-t);
                    float a=x+s*v*(.22F-t*.17F),b=y-v*(blind?.015F:.28F);
                    float z=back-v*(blind?.29F+.34F*t:.52F-.21F*t);
                    fluidRay(o,x,y,back*(1-t)+.29F*d*t,a,b,z,.39F*v,.087F*v,blind?0x43476a:0x773446);
                    fluidRay(o,x,y,back*(1-t)+.29F*d*t,a,b+.05F*v,z-.08F*v,.094F*v,.11F*v,blind?p.edge:DARK);
                }
            }
            return;
        }
        float root=-.28F*w*s,elbow=s*(.35F*w+(fold?.16F:.08F)*v);
        float sy=fold?-.29F*h:.27F*h,up=sy+v*(wide?.15F:.34F)+wave*v;
        float sweep=-v*(wide?.24F:.89F);
        float tip=elbow+s*v*(wide?.58F:.26F);
        fluidRay(o,root,.21F*h,.19F*d,elbow,up,.14F*d,.15F*v,.14F*v,HIDE);
        fluidRay(o,elbow,up,.14F*d,tip,sy+.16F*v,sweep,.13F*v,.115F*v,p.edge);
        if(i>1)return;
        if(wide){
            for(int n=0;n<4;n++){
                float t=n/3F,base=elbow+(root-elbow)*.68F*t;
                float x=tip-.59F*s*t*v;
                float y=sy+v*(.11F+wave-.41F*t-(vertical||fold?.48F:0));
                float z=sweep-v*(.23F+.51F*t);
                fluidRay(o,base,up+(.21F*h-up)*.68F*t,.1F*d,x,y,z,v*(fold?.12F:.32F),v*(vertical||fold?.25F:.105F),n==1?FIBRE:PLATE);
                fluidRay(o,base,up+(.21F*h-up)*.68F*t,.1F*d,x,y+.08F*v,z-.09F*v,.073F*v,.076F*v,n%2==0?p.edge:RED);
            }
        }else{
            fluidRay(o,elbow,up,.14F*d,tip-.13F*s*v,sy+.09F*v,sweep,.31F*v,.15F*v,HIDE);
            fluidRay(o,tip,sy+.16F*v,sweep,tip-.24F*s*v,sy+wave*v,sweep-.32F*v,.115F*v,.088F*v,SCAR);
            fluidRay(o,root,.21F*h,.10F*d,tip-.24F*s*v,sy,sweep+.08F*v,.28F*v,.098F*v,FIBRE);
            fluidRay(o,root,.21F*h,.12F*d,elbow,up+.05F*v,.13F*d,.071F*v,.067F*v,p.edge);
        }
    }

    private void alternateHull(TissueStride.Cell o,WaterAir p,boolean wide,float w,float h,float d){
        float k=replacing?1:stage;
        boolean round=p==WaterAir.PUFFER||p.sentinel()||p==WaterAir.TADPOLE;
        float inflate=p==WaterAir.PUFFER?1.19F+.18F*strike+.085F*breath:1;
        float x=w*k*(wide?1.14F:.90F)*inflate;
        float y=h*k*(wide?.81F:.91F)*inflate;
        float l=d*k;
        o.box(0,0,.16F*d,x,y,.70F*l,-.05F,0,0,0x503644);
        o.box(0,-.18F*h,.046F*d,.74F*x,.79F*y,.77F*l,-.08F,0,0,PLATE);
        o.box(0,.07F*h,-.19F*d,.78F*x,.76F*y,.54F*l,.06F,0,0,HIDE);
        fluidRay(o,0,0,-.31F*d,.07F*x*breath,.01F*h,-.59F*d,.54F*x,.52F*y,DARK);
        float span=Math.max(w,Math.min(d,1.5F*h))*k;
        if(wide){
            if(p==WaterAir.TROPICAL){
                float ridge=(.73F+.045F*breath)*y;
                fluidRay(o,0,.19F*y,.14F*d,0,ridge,-.22F*d,.23F*x,.21F*l,PLATE);
                fluidRay(o,0,.24F*y,-.30F*d,0,ridge,-.22F*d,.17F*x,.15F*l,p.edge);
            }
            // The ray's broad discs undulate with a phase offset at the tips.
            for(int s=-1;s<=1;s+=2){
                float root=.37F*x*s,tip=root+s*span*(round?.62F:1.02F);
                float dy=.28F*span*sin(clock*.22F+.35F*s);
                fluidRay(o,root,0,.18F*d,tip,dy,-.26F*d,.59F*l,.17F*y,0x956471);
                fluidRay(o,root,-.02F*h,-.14F*d,tip*.86F,dy-.09F*h,-.55F*d,.49F*l,.13F*y,HIDE);
                fluidRay(o,root,.12F*h,.39F*d,tip,dy,-.15F*d,.13F*l,.16F*y,p.edge);
                fluidRay(o,root,.11F*h,.06F*d,tip*.85F,dy+.04F*h,-.36F*d,.077F*l,.079F*y,FIBRE);
            }
        }else{
            float crest=p==WaterAir.SALMON||p==WaterAir.TROPICAL?.51F:.22F;
            float lift=y*(.45F+crest+.065F*breath);
            fluidRay(o,0,.26F*y,.23F*d,0,lift,-.18F*d,.27F*x,.29F*l,HIDE);
            fluidRay(o,0,lift,-.18F*d,0,lift*.74F,-.56F*d,.18F*x,.18F*y,p.edge);
            fluidRay(o,0,.32F*y,-.23F*d,0,lift,-.18F*d,.24F*x,.27F*l,FIBRE);
        }
        for(int s=-1;s<=1;s+=2){
            float a=x*s;
            fluidRay(o,.44F*a,.36F*y,.27F*d,.56F*a,-.19F*y,-.12F*d,.19F*x,.21F*y,p.edge);
            fluidRay(o,.50F*a,.34F*y,.21F*d,.59F*a,-.26F*y,-.15F*d,.09F*x,.12F*y,RED);
            if(!wide)fluidRay(o,.42F*a,.12F*y,.09F*d,.26F*a,.14F*y,-.58F*d,.19F*x,.15F*y,p.edge);
        }
    }

    private void alternateFin(TissueStride.Cell o,WaterAir p,boolean wide,int s,int i,float w,float h,float d){
        float t=Math.max(w,Math.max(h,d))*stage;
        float flex=.095F*sin(clock*.20F-i*.49F);
        if(p.sentinel()){
            float y=.5F*h+(wide?.13F:.29F)*t;
            float tip=(wide?.38F:.19F)*t;
            fluidRay(o,0,.07F*h,0,0,y,-tip,.21F*t,.17F*t,p.edge);
            fluidRay(o,0,y,-tip,0,y+(.13F+flex)*t,-1.54F*tip,.11F*t,.09F*t,HIDE);
        }else{
            float x=.22F*s*w,y=.21F*h,z=-.16F*d;
            float a=x+s*t*(wide?.63F:.24F),b=y+t*(flex+(w<h?.38F:-.23F));
            float tail=z-(wide?.48F:.92F)*t;
            fluidRay(o,x,y,z,a,b,tail,.31F*t,.13F*t,p.edge);
            fluidRay(o,x,y,z,a,b+.08F*t,tail-.08F*t,.15F*t,.09F*t,HIDE);
        }
    }

    private void alternateTail(TissueStride.Cell o,WaterAir p,boolean wide,float w,float h,float d){
        float t=stage*Math.max(w,Math.max(h,d));
        float beat=sin(clock*(.23F+.18F*pace))*t*.18F;
        boolean horizontal=mode==Mode.WINGED||p==WaterAir.DOLPHIN;
        float x=horizontal?0:beat,y=horizontal?beat:0,z=-.4F*d-.33F*t;
        fluidRay(o,0,0,0,x,y,z,.27F*t,.27F*t,HIDE);
        for(int s=-1;s<=1;s+=2){
            float span=s*t*(wide?.74F:.28F),end=z-(wide?.40F:.88F)*t;
            float u=x+(horizontal?span:0),v=y+(horizontal?0:span);
            fluidRay(o,x,y,z,u,v,end,(horizontal?.28F:.11F)*t,(horizontal?.10F:.26F)*t,p.edge);
            fluidRay(o,x,y,z,u*.97F,v*.90F,end-.12F*t,.10F*t,.11F*t,FIBRE);
        }
    }

    private void alternateBell(TissueStride.Cell o,WaterAir p,boolean wide,float w,float h,float d){
        float k=replacing?1:stage;
        float pump=sin(clock*(.16F+.12F*pace))*.088F+.14F*strike;
        float a=w*k*(wide?1.22F+pump:.91F-pump),b=h*k,c=d*k;
        int skin=p==WaterAir.GHAST?0x977778:p==WaterAir.GLOW?0x466577:0x544157;
        o.box(0,-.16F*h,0,a,b*.66F,c,-.03F,0,0,skin);
        o.box(0,-.39F*h,-.04F*d,.84F*a,.32F*b,.78F*c,0,0,0,DARK);
        if(wide){
            // Low swimming bell with a broad scalloped rim.
            o.box(0,.19F*h,0,.92F*a,.36F*b,1.09F*c,0,0,0,HIDE);
            o.box(0,.32F*h,0,.71F*a,.26F*b,.81F*c,0,0,0,skin);
            for(int s=-1;s<=1;s+=2){
                float x=s*a,tip=x*(.98F+pump);
                fluidRay(o,.24F*x,.26F*h,0,tip,.05F*h,0,.82F*c,.24F*b,skin);
                fluidRay(o,.84F*tip,.12F*h,0,tip,-.26F*h,0,.69F*c,.18F*b,FIBRE);
                fluidRay(o,.27F*x,.31F*h,.34F*d,tip,.07F*h,.36F*d,.105F*c,.12F*b,p.edge);
                fluidRay(o,tip,.06F*h,.32F*d,tip,-.27F*h,.28F*d,.11F*c,.13F*b,p.edge);
            }
        }else{
            float lift=(.95F+pump)*h;
            fluidRay(o,0,0,0,0,.57F*h,-.14F*d,.81F*a,.79F*c,HIDE);
            fluidRay(o,0,.45F*h,-.13F*d,0,lift,-.37F*d,.49F*a,.52F*c,skin);
            fluidRay(o,0,lift,-.37F*d,0,lift+.25F*b,-.60F*d,.31F*a,.30F*c,p.edge);
            for(int s=-1;s<=1;s+=2){
                float x=a*s;
                fluidRay(o,.38F*x,-.16F*h,.33F*d,.21F*x,lift,-.23F*d,.16F*a,.19F*c,p.edge);
                fluidRay(o,.31F*x,.24F*h,.24F*d,.16F*x,lift,-.15F*d,.092F*a,.10F*c,FIBRE);
            }
        }
        for(int s=-1;s<=1;s+=2){
            float x=s*a,spread=x*(wide?.72F:1.18F);
            float y=(-.61F-pump)*h,z=(.70F+.35F*strike)*d;
            fluidRay(o,.39F*x,-.01F*h,.22F*d,spread,y,.53F*d,.23F*a,.23F*b,skin);
            fluidRay(o,spread,y,.53F*d,.85F*spread,y+.19F*h,z,.16F*a,.16F*b,p.edge);
            fluidRay(o,.85F*spread,y+.19F*h,z,.70F*spread,y+.38F*h,z+.11F*d,.095F*a,.10F*b,BONE);
        }
    }

    private void alternateWrist(TissueStride.Cell o,WaterAir p,boolean wide,int i,int s,float w,float h,float d){
        float t=Math.max(w,d)*stage,l=h*stage;
        float wave=sin(clock*(.13F+.11F*pace)-.72F*i),curl=sin(clock*.18F-i*.72F-.68F);
        float x=s*l*(wide?.56F+.18F*wave:.22F*wave);
        float y=-.37F*h-l*(wide?.24F:.46F+.17F*(i%2)),z=.31F*l*curl;
        float u=x+s*l*(wide?.21F:-.26F*curl),v=y+l*(wide?.23F+.12F*wave:-.31F);
        float end=z+l*(.35F+.22F*strike);
        fluidRay(o,0,.32F*h,0,0,-.34F*h,0,1.35F*t,1.23F*t,HIDE);
        fluidRay(o,0,-.34F*h,0,x,y,z,1.11F*t,1.07F*t,p.edge);
        fluidRay(o,x,y,z,u,v,end,.84F*t,.79F*t,FIBRE);
        fluidRay(o,u,v,end,u-s*.12F*l,v+.20F*l,end+.20F*l,.47F*t,.46F*t,SCAR);
        if(i>=9)return;
        o.box(.5F*x,.5F*(y-.34F*h),.5F*z+.42F*t,.62F*t,.73F*t,.35F*t,p==WaterAir.GLOW?.11F:0,0,0,p==WaterAir.GLOW?0xff3528:BONE);
        o.box(u,v,end,1.05F*t,.94F*t,1.16F*t,.29F,0,.17F*s,wide?p.edge:PLATE);
    }
}
