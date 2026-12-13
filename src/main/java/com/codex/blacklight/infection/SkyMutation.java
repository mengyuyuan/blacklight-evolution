package com.codex.blacklight.infection;

/** Articulated infection bodies. The caller supplies the actor transform and
 * the light pass. All units are local pixels, +Z forward, +Y up. */
public final class SkyMutation {
    private static final int VOID=0x190f1c, HIDE=0x352538, MEAT=0x701c31, SCAR=0xb55c63,
            RIDGE=0x77606a, MARROW=0xe9cba9, VEIN=0xd63747, EYE=0xff3528,
            VIOLET=0x735287, LILAC=0xca94d4, MEMBRANE=0x522945, GUM=0x9e344c;
    private final TissueStride.Cell out;
    private final boolean swift,heavy,air;
    private final float time,phase,pace,strike,load,look,nod,breath,beat;

    private static float sin(float n){return (float)Math.sin(n);}
    private static float cos(float n){return (float)Math.cos(n);}
    private static float clamp(float n,float min,float max){return Math.max(min,Math.min(n,max));}
    private static float blend(float a,float b,float t){return a+(b-a)*t;}

    public static void draw(TissueStride.Cell out,String id,int branch,float time,float phase,float pace,
                            float hit,float charge,float yaw,float pitch,boolean airborne){
        if(out==null||!Float.isFinite(time+phase+pace+hit+charge+yaw+pitch))return;
        SkyMutation body=new SkyMutation(out,branch,time,phase,pace,hit,charge,yaw,pitch,airborne);
        if("minecraft:wither".equals(id))body.brood();
        else if("minecraft:ender_dragon".equals(id))body.drake();
    }
    private SkyMutation(TissueStride.Cell out,int branch,float time,float phase,float pace,float hit,float charge,
                        float yaw,float pitch,boolean airborne){
        this.out=out;this.time=time;this.phase=phase;this.pace=clamp(pace,0,1);
        strike=clamp(hit,0,1);load=clamp(charge,0,1);
        look=clamp(yaw,-1.06F,1.06F);nod=clamp(pitch,-.68F,.68F);
        air=airborne;swift=branch==1;heavy=branch==2;
        breath=sin(time*.123F);
        beat=sin(time*(swift?.34F:heavy?.205F:.258F));
    }
    private void box(float x,float y,float z,float w,float h,float d,int rgb){
        out.box(x,y,z,w,h,d,0,0,0,rgb);
    }
    // Both ends are joint coordinates. The slight overlap closes seams
    // when a limb folds or a wing finger reverses direction.
    private void cord(float x,float y,float z,float u,float v,float t,float w,float h,int rgb){
        float dx=u-x,dy=v-y,dz=t-z,flat=dx*dx+dz*dz;
        float len=(float)Math.sqrt(flat+dy*dy);
        if(len<.001F)return;
        float pitch=dy==0?0:-(float)Math.atan2(dy,Math.sqrt(flat));
        float yaw=flat==0?0:(float)Math.atan2(dx,dz);
        out.box((x+u)*.5F,(y+v)*.5F,(z+t)*.5F,w,h,len*1.045F,pitch,yaw,0,rgb);
    }

    // A local yaw/pitch frame follows each skull. The jaws pivot around
    // the throat, so the lower teeth stay embedded throughout the bite.
    private float hx,hy,hz,sy,cy,sp,cp,scale,turn,tilt;
    private void skullCell(float x,float y,float z,float w,float h,float d,float p,float roll,int color){
        float q=z*cp+y*sp;
        out.box(hx+scale*(x*cy+q*sy),hy+scale*(y*cp-z*sp),hz+scale*(-x*sy+q*cy),
                w*scale,h*scale,d*scale,tilt+p,turn,roll,color);
    }
    private void chin(float x,float y,float z,float w,float h,float d,float gape,int color){
        float a=cos(gape),b=sin(gape);
        skullCell(x,-1.14F+y*a-z*b,.4F+y*b+z*a,w,h,d,gape,0,color);
    }
    private void skull(float x,float y,float z,float size,float yaw,float pitch,float open,boolean reptile){
        hx=x;hy=y;hz=z;turn=yaw;tilt=pitch;scale=size;
        sy=sin(yaw);cy=cos(yaw);sp=sin(pitch);cp=cos(pitch);
        if(swift){lance(open,reptile);return;}
        if(heavy&&!reptile){split(open,size>1);return;}
        if(heavy)crop(open);
        float cheek=heavy?4.05F:swift?2.74F:3.45F;
        float snout=reptile?(swift?10.5F:heavy?6.5F:8.45F):(swift?5.12F:3.78F);
        int palate=reptile?VIOLET:RIDGE;
        skullCell(0,.12F,-.54F,cheek*1.9F,5.4F,5.61F,0,0,HIDE);
        skullCell(0,2.24F,-.39F,cheek*1.68F,2.18F,5.54F,.13F,0,palate);
        skullCell(0,.55F,2.21F,cheek*2,2.82F,1.46F,0,0,VOID);
        skullCell(0,-1.12F,1.80F,cheek*1.49F,2.67F,2.10F,0,0,MEAT);
        float muzzle=cheek*(reptile?1.34F:1.57F);
        float gape=.075F+.045F*breath+open*(heavy?.51F:.42F);
        skullCell(0,-.08F,(snout+1.6F)*.5F,muzzle,1.76F,snout-1.2F,.036F,0,HIDE);
        skullCell(0,-.83F,(snout+1.8F)*.5F,muzzle*.97F,.54F,snout-1.55F,0,0,GUM);
        if(reptile){
            skullCell(0,.67F,.53F*snout,muzzle*.68F,1.35F,.81F*snout,.153F,0,palate);
            skullCell(0,-.22F,snout-.21F,muzzle*.90F,1.44F,1.2F,.08F,0,VOID);
        }else{
            skullCell(0,.86F,2.84F,1.16F,3.15F,1.42F,.23F,0,MARROW);
            skullCell(0,.97F,3.57F,.37F,1.96F,.18F,.22F,0,EYE);
        }
        chin(0,-1.03F,.46F*snout,muzzle*.95F,1.05F,.98F*snout,gape,palate);
        chin(0,-.54F,.47F*snout,muzzle*.76F,.50F,.93F*snout,gape,VEIN);
        for(int s=-1;s<=1;s+=2){
            float a=s*cheek;
            skullCell(.66F*a,1.13F,2.98F,.64F*cheek,.64F,.33F,0,.13F*s,EYE);
            skullCell(.98F*a,1.1F,1.56F,.45F,.69F,2.73F,.06F,0,reptile?LILAC:EYE);
            skullCell(.69F*a,2.05F,2.04F,cheek*.86F,1.16F,2.76F,.11F,.19F*s,reptile?RIDGE:MARROW);
            skullCell(.92F*a,-.72F,.43F,1.1F,2.43F,3.45F,-.23F,.10F*s,SCAR);
            skullCell(.43F*muzzle*s,-1.40F,.89F*snout,.74F,1.87F,.81F,.14F,-.09F*s,MARROW);
            chin(.27F*muzzle*s,.07F,.88F*snout,.65F,1.49F,.74F,gape,MARROW);
            if(reptile)skullCell(.42F*muzzle*s,-1.29F,.64F*snout,.56F,1.34F,.69F,.13F,0,MARROW);
            if(heavy){
                skullCell(1.11F*a,.16F,-.45F,2.09F,3.18F,4.05F,.17F,-s*.30F,palate);
                chin(.65F*muzzle*s,.13F,.60F*snout,1.18F,3.58F,1.47F,gape,MARROW);
            }else if(swift){
                skullCell(.75F*a,1.91F,-3.95F,1.14F,1.33F,6.8F,.26F,.12F*s,palate);
            }else{
                skullCell(.75F*a,2.93F,-2.12F,1.25F,1.51F,4.74F,.61F,.12F*s,RIDGE);
                skullCell(.76F*a,4.42F,-4.36F,.88F,.91F,2.18F,.47F,0,MARROW);
            }
        }
    }

    // The long skull has a single nuchal crest and an undercut rostrum.
    // On the dragon, the trailing edge clears the raised curve of the neck.
    private void lance(float open,boolean dragon){
        float bite=.115F+.31F*open+.016F*breath;
        float length=dragon?11.9F:7.29F;
        float arc=dragon?.57F:.39F;
        skullCell(0,.21F,-.86F,5.07F,4.52F,6.21F,.05F,0,HIDE);
        skullCell(0,1.23F,1.54F,4.08F,2.27F,4.42F,.16F,0,VOID);
        skullCell(0,2.32F,-1.97F,2.75F,2.51F,7.77F,arc,0,VIOLET);
        if(dragon){
            skullCell(0,5.87F,-7.28F,1.96F,2.43F,7.48F,.49F,0,0x985dad);
            skullCell(0,7.98F,-12.29F,1.26F,1.48F,4.23F,.21F,0,LILAC);
            skullCell(0,4.50F,-7.21F,1.31F,1.27F,6.42F,.46F,0,GUM);
        }else{
            skullCell(0,3.96F,-5.75F,1.53F,1.33F,3.28F,.28F,0,MARROW);
        }
        skullCell(0,.08F,.41F*length,3.47F,1.78F,.84F*length,.07F,0,HIDE);
        skullCell(0,.65F,.51F*length,1.77F,1.75F,.81F*length,.16F,0,dragon?VIOLET:RIDGE);
        skullCell(0,-.24F,.88F*length,2.23F,1.33F,.32F*length,.08F,0,VOID);
        skullCell(0,-.86F,length,1.28F,2.1F,1.08F,-.22F,0,MARROW);
        skullCell(0,-.86F,.47F*length,3.28F,.49F,.79F*length,0,0,MEAT);
        chin(0,-1.02F,.36F*length,3.23F,1.13F,.88F*length,bite,dragon?VIOLET:RIDGE);
        chin(0,-.41F,.39F*length,3.14F,.44F,.82F*length,bite,VEIN);
        chin(0,-.99F,.82F*length,1.92F,.86F,.22F*length,bite,HIDE);
        for(int s=-1;s<=1;s+=2){
            skullCell(1.71F*s,1.12F,3.02F,1.36F,.64F,1.65F,.05F,.35F*s,EYE);
            skullCell(2.44F*s,1.35F,1.04F,.56F,.72F,3.33F,.16F,0,EYE);
            skullCell(2.26F*s,1.95F,.28F,1.42F,.96F,5.17F,.19F,.21F*s,dragon?LILAC:RIDGE);
            skullCell(2.31F*s,-.81F,-1.63F,1.19F,1.67F,5.19F,.25F,.23F*s,MEAT);
            skullCell(1.47F*s,-1.54F,.66F*length,.66F,2.16F,1.11F,-.28F,0,MARROW);
            chin(1.22F*s,.03F,.44F*length,.62F,1.34F,.76F,bite,MARROW);
            if(dragon)skullCell(1.52F*s,-1.31F,.42F*length,.53F,1.35F,.89F,-.22F,0,MARROW);
        }
    }

    // The cheek bones shear outwards around a central, vertical mouth.
    private void split(float open,boolean main){
        float gape=.18F+open*.51F;
        float shift=.17F*breath+open*(main?1.17F:.59F);
        skullCell(0,.63F,-.77F,8.14F,5.82F,5.26F,0,0,HIDE);
        skullCell(0,.06F,1.71F,7.7F,4.51F,2.92F,0,0,MEAT);
        skullCell(0,.11F,3.05F,4.36F,4.39F,.85F,0,0,VOID);
        skullCell(0,2.65F,.15F,3.42F,2.62F,5.41F,.03F,0,RIDGE);
        skullCell(0,.28F,3.57F,1.2F+open,2.58F,.62F,0,0,EYE);
        chin(0,-1.13F,1.98F,4.82F,1.66F,4.55F,gape,GUM);
        for(int s=-1;s<=1;s+=2){
            float a=s*((main?4.17F:3.78F)+shift);
            skullCell(3.28F*s,1.08F,2.71F,2.67F,.82F,1.41F,0,-.07F*s,EYE);
            skullCell(.88F*a,2.47F,.38F,4.17F,1.72F,6.18F,-.09F,-.13F*s,MARROW);
            skullCell(1.12F*a,1.59F,-1.54F,2.99F,2.66F,3.85F,.23F,-s*.34F,RIDGE);
            skullCell(.95F*a,-.35F,1.21F,3.88F,2.13F,4.88F,.17F,-s*.39F,SCAR);
            skullCell(a,-.44F,3.13F,1.74F,2.71F,2.47F,.27F,-s*.35F,MARROW);
            skullCell(.71F*a,-1.24F,4.36F,1.97F,1.15F,1.62F,.21F,-s*.21F,MARROW);
            chin(2.11F*s+.33F*a,-1.44F,2.11F,2.48F,1.83F,5.35F,gape,RIDGE);
            chin(1.17F*s,-1.55F,3.73F,2.32F,1.75F,2.34F,gape,MARROW);
            chin(1.53F*s,-.43F,4.52F,.86F,1.91F,.84F,gape,MARROW);
        }
    }

    private void crop(float open){
        float puff=.31F*breath+.72F*load-.68F*strike;
        float gap=.075F+.045F*breath+open*.51F;
        skullCell(0,-2.88F,-1.34F,7.18F+puff,4.97F+puff,5.19F,.23F,0,MEMBRANE);
        skullCell(0,-4.16F,-1.19F,5.77F+puff,3.33F+puff,4.92F,.11F,0,GUM);
        chin(0,-2.17F,2.13F,7.46F,2.53F,7.51F,gap,VIOLET);
        chin(0,-2.29F,5.41F,6.86F,1.87F,3.41F,gap,RIDGE);
        for(int s=-1;s<=1;s+=2){
            chin(3.39F*s,-1.35F,4.13F,1.77F,2.62F,5.73F,gap,MARROW);
            chin(3.58F*s,-.36F,6.87F,1.29F,3.14F,1.54F,gap,MARROW);
            skullCell(s*(3.08F+puff*.5F),-3.28F,-1.38F,1.14F,4.19F+puff,2.13F,.20F,.31F*s,VEIN);
            skullCell(4.19F*s,1.14F,2.22F,.69F,.92F,2.98F,.11F,0,EYE);
        }
    }

    private void brood(){
        float y=22.8F+.62F*breath+(air?.46F*beat:0)-1.48F*load+.89F*strike;
        float reach=heavy?12.1F:swift?8.7F:10.9F;
        float width=heavy?6.05F:swift?3.25F:4.4F;
        float z=1.63F*strike-1.06F*load;
        float opening=.53F*breath+1.5F*load-1.04F*strike;
        cord(0,y-8,-2,0,y+5,z,4.11F,4.58F,HIDE);
        box(0,y,-.8F,width*1.60F,7.24F,5.37F,MEAT);
        if(out instanceof TissueMolt.Body body)body.anchor(0,y,-.8F,width*1.60F,7.24F,5.37F);
        box(0,y+2.45F,0,width*1.89F,3.47F,5.61F,RIDGE);
        box(0,y-.8F,2.1F,width*1.25F,5.74F,2.53F,VOID);
        float heart=2.61F+.21F*beat+.74F*load;
        box(0,y-.75F,3.08F,heart,heart*1.26F,heart,VEIN);
        box(0,y-.56F,3.22F+heart*.5F,1.18F+load,2.64F,.52F,EYE);
        float mx=1.69F*sin(look),my=y+9.33F+.45F*breath,mz=2.06F+z+(swift?2.70F:0);
        cord(0,y+1,-.5F,mx,my,mz,5.41F,4.85F,HIDE);
        for(int s=-1;s<=1;s+=2){
            float a=width*s;
            for(int i=0;i<(heavy?4:3);i++){
                float height=y+1.55F-i*2.14F;
                float mid=a*(1.18F-.115F*i);
                float tip=s*(1.37F+.42F*i+.57F*opening);
                cord(.47F*a,height,-2,mid,height-.33F,1.47F,1.32F,1.48F,SCAR);
                cord(mid,height-.33F,1.47F,tip,height-1.18F,4.36F,1.28F,1.01F,MARROW);
            }
            float wave=sin(time*.115F+1.44F*s);
            float sx=s*(reach+.69F*wave+load*.68F),sy=y+(swift?5.45F+3.17F*s:7.28F)+.85F*wave;
            float sz=1+z+(swift?2.41F-s*2.02F:heavy?-1.7F:0)+1.37F*wave;
            float elbow=.75F*sx,ey=y+(heavy?2.15F:swift?4.38F:3.65F),ez=swift?-5.3F:-2.9F;
            cord(s*1.1F,y+1,0,elbow,ey,ez,3.78F,3.45F,HIDE);
            cord(elbow,ey,ez,sx,sy,sz,3.37F,3.41F,VIOLET);
            cord(a,y+1,1.5F,sx,sy-.22F,sz+.58F,1.22F,1.75F,MEAT);
            cord(elbow+s,ey,ez,sx+s,sy,sz,.74F,.98F,VEIN);
            skull(sx,sy,sz,swift?.67F:.76F,look*.44F+s*(.25F+.20F*wave)-s*.33F*strike,
                    nod*.56F+.18F*wave,.19F+load*.56F+strike*.23F,false);
            float bend=heavy?8:swift?2.17F:5.13F;
            float hand=elbow+s*(bend*.46F+.72F*opening),down=y-6.72F+wave;
            float forward=heavy?4.47F:swift?-6.04F:.55F;
            cord(elbow,ey,ez,hand,down,forward,heavy?3.47F:1.89F,heavy?3.6F:2.13F,HIDE);
            cord(elbow+s,ey,ez,hand+s,down,forward,.77F,1.08F,SCAR);
            cord(hand,down,forward,hand-.57F*s*bend,down-4.81F,forward+3.17F,1.67F,1.91F,VIOLET);
            cord(hand-.57F*s*bend,down-4.81F,forward+3.17F,hand-s*bend,down-5.55F,forward+5.77F,1.03F,1.22F,MARROW);
            if(heavy){
                // Tripartite fan, rooted behind the hanging arms.
                for(int i=0;i<3;i++){
                    float tx=s*(17.2F-i*1.66F+opening);
                    float ty=y+1.58F-3.75F*i+opening;
                    cord(elbow,ey-i*1.39F,ez,tx,ty,-4.22F,1.59F,2.12F,i==0?RIDGE:MEMBRANE);
                    cord(tx,ty,-4.22F,tx+1.28F*s,ty-3.31F,-2.83F,1.41F,1.58F,MARROW);
                    cord(elbow,ey-i*1.39F,ez,tx,ty-2.26F,-3.09F,.76F,1.67F,GUM);
                }
                cord(a,y-3,-1,hand,down,forward,2.8F,3.79F,MEAT);
                cord(.6F*a,y-5,0,hand,down-.8F,forward,1.41F,1.19F,VEIN);
            }
        }
        skull(mx,my,mz,1.10F,look,nod,.10F+.78F*strike+.19F*load,false);
        // Trailing roots share a tapered spine. Their tips follow the
        // attack with a delay and lift away from the ground as it surges.
        int count=heavy?3:swift?1:2;
        for(int r=-count;r<=count;r++){
            float x=r*.88F,v=y-4.51F,a=-1.38F;
            float mass=r==0?3.3F:2.13F;
            for(int i=1;i<=5;i++){
                float u=i*.2F,wave=sin(time*.163F+1.13F*r-i*.72F);
                float bx=r*(.94F+u*(heavy?2.35F:1.49F))+u*wave*2.32F;
                float by=blend(y-4.51F,1.28F+Math.abs(r)*1.52F+load*3.3F,u);
                float bz=-1.42F+u*((swift?-11F:-2.91F)+wave*2.7F)+u*u*strike*8;
                float girth=mass*(1.11F-.16F*i);
                cord(x,v,a,bx,by,bz,girth,girth,i==5?SCAR:i%2==0?MEAT:HIDE);
                if(r==0)cord(x,v,a+girth*.50F,bx,by,bz+girth*.42F,.68F,.62F,VEIN);
                x=bx;v=by;a=bz;
            }
        }
    }

    private void drake(){
        float bob=air?1.37F*beat:.46F*pace*cos(phase*2);
        float y=18+bob+.42F*breath-1.93F*load+.98F*strike;
        float hip=15.42F+bob*.6F-.58F*load,width=heavy?10.2F:swift?6.21F:8.03F;
        float mid=blend(y,hip,.51F);
        cord(0,hip,-13,0,y,3,width*1.4F,10.5F,HIDE);
        box(0,hip,-12.1F,width*1.66F,9.66F,9.23F,RIDGE);
        box(0,y,-.28F,width*1.93F,heavy?14.44F:10.83F,12.46F,HIDE);
        if(out instanceof TissueMolt.Body body)body.anchor(0,y,-.28F,width*1.93F,heavy?14.44F:10.83F,12.46F);
        box(0,y-2.06F,4.31F,width*1.55F,7.91F,7.59F,MEAT);
        box(0,y-2.36F,7.36F,width*.93F,5.29F,3.63F,VOID);
        box(0,y-2.74F,9.12F,1.9F+load*1.2F,3.48F,.82F,load>.72F?EYE:VEIN);
        cord(0,hip+3.25F,-14.71F,0,y+4.46F,3,width*.81F,3.65F,VIOLET);
        for(int s=-1;s<=1;s+=2){
            float a=s*width;
            cord(.49F*a,hip-3,-12.8F,.74F*a,mid-3,-5.3F,2.17F,3.89F,MEAT);
            cord(.74F*a,mid-3,-5.3F,.90F*a,y+2.1F,3,2.31F,3.8F,RIDGE);
            for(int i=0;i<3;i++){
                float z=3.8F-3.43F*i;
                cord(.91F*a,y+2-i*.77F,z,.48F*a,y-5.11F-i*.5F,z+2.23F,1.42F,1.53F,i==0?MARROW:SCAR);
            }
            if(heavy){
                cord(a*.35F,y+1.7F,6,a*1.02F,y+8.82F,-2,4.87F,5.09F,RIDGE);
                cord(a*1.02F,y+8.82F,-2,a*.68F,hip+5.21F,-12,3.33F,3.44F,MEAT);
            }
            foot(s,true,y,phase+(s<0?3.141593F:0));
            foot(s,false,hip,phase+(s>0?3.141593F:0));
            wing(s,y);
        }
        // Neck root stays on the breast. A travelling bend precedes the bite.
        float x=0,v=y+.97F,z=3.82F;
        float nx=sin(look)*9.16F,ny=28+bob-nod*5.45F-3.51F*strike+1.4F*load;
        float nz=(swift?34.63F:heavy?29.86F:32)+3.12F*strike-3.07F*load;
        for(int i=1;i<=6;i++){
            float t=i/6F,arc=sin(3.141593F*t);
            float u=nx*t*t+arc*sin(time*.14F-1.12F*t)*1.66F;
            float a=blend(y+.97F,ny,t)+arc*((heavy?8.51F:swift?1.92F:5.8F)+2.35F*load);
            float b=blend(3.82F,nz,t);
            float m=(heavy?10.62F:swift?6.3F:8.31F)*(1-.38F*t);
            cord(x,v,z,u,a,b,m,m*.95F,HIDE);
            cord(x,v+.38F*m,z,u,a+.38F*m,b,m*.59F,.44F*m,VIOLET);
            for(int s=-1;s<=1;s+=2)
                cord(x+s*.46F*m,v-.14F*m,z,u+s*.44F*m,a-.13F*m,b,.21F*m,.29F*m,i%2==0?SCAR:VEIN);
            x=u;v=a;z=b;
        }
        skull(nx,ny,nz,heavy?1.54F:swift?1.17F:1.36F,look,nod-.08F+.22F*strike,.09F+.81F*strike+.34F*load,true);
        x=0;v=hip;z=-13.8F;
        for(int i=1;i<=10;i++){
            float t=i*.10F;
            float u=t*((swift?9.42F:6.61F)*sin(time*(swift?.19F:.14F)-t*4)+strike*8.1F);
            float a=blend(hip,15,t)-sin(t*3.14159F)*(air?3.05F:6.97F)+1.91F*t*sin(time*.13F-4*t);
            float b=blend(-13.8F,-58,t);
            float m=(heavy?9.21F:swift?5.72F:7.23F)*(1-.86F*t);
            cord(x,v,z,u,a,b,m,m*.88F,HIDE);
            cord(x,v+.39F*m,z,u,a+.38F*m,b,m*.59F,.36F*m,i%3==0?MEAT:VIOLET);
            if(heavy&&i>=8){
                cord(x,v,z,u,a,b,9.67F-i*.37F,6.42F,SCAR);
            }else if(swift&&i>6){
                for(int s=-1;s<=1;s+=2)cord(x,v,z,u+s*2.1F,a,b-1.16F,.93F,1.72F,VEIN);
            }
            x=u;v=a;z=b;
        }
    }

    private void foot(int s,boolean fore,float y,float stride){
        float m=heavy?1.26F:swift?.86F:1;
        float x=s*(heavy?7.75F:6.93F),z=fore?6:-13;
        float stance=air?(fore?5.1F:4.33F)+.51F*beat:Math.max(0,sin(stride))*3.68F*pace;
        float step=air?(fore?-3.75F:-6.9F):cos(stride)*4.33F*pace;
        float bend=fore?-1:1;
        float kx=x+s*1.65F*m,ky=.53F*y+stance*.44F,kz=z+bend*3.15F+step*.41F;
        float ankle=stance+1.72F*m;
        cord(x*.78F,y,z-1,kx,ky,kz,5.19F*m,5.09F*m,HIDE);
        cord(x+s*.32F,y-1,z,kx+s*1.46F*m,ky,kz,1.94F*m,2.47F*m,MEAT);
        box(kx,ky,kz,4.5F*m,4.86F*m,4.52F*m,VIOLET);
        cord(kx,ky,kz,x,ankle,z+step,3.51F*m,3.08F*m,VOID);
        cord(kx+1.67F*s*m,ky,kz,x+1.25F*s*m,ankle,z+step,.83F*m,.98F*m,SCAR);
        box(x,stance+.96F*m,z+step,4.16F*m,1.92F*m,4.32F*m,RIDGE);
        for(int n=-1;n<=1;n++){
            float toe=x+n*1.39F*m,tip=z+step+(n==0?3.58F:2.83F)*m;
            box(toe,stance+.68F*m,tip-1.03F*m,1.29F*m,1.36F*m,2.95F*m,HIDE);
            box(toe,stance+.44F*m,tip+.77F*m,1.06F*m,.88F*m,1.58F*m,MARROW);
        }
    }

    // Three connected spars carry contiguous strips of membrane. Shared
    // endpoints let the elbow lead the downstroke and the tip follow it.
    private void wing(int s,float y){
        float flap=air?beat:.15F*breath+.04F*pace;
        float drag=air?sin(time*(swift?.34F:heavy?.205F:.258F)-.68F):.24F*breath;
        float ex=swift?22.8F:25,ey=y+12+flap*5.66F+load*4.56F;
        float ez=swift?1.2F:heavy?8.31F:5;
        if(heavy){
            float finger=ey+4.21F+2.81F*flap;
            cord(ex*s,ey,ez,31.27F*s,finger,14.11F,2.99F,3.28F,VIOLET);
            cord(31.27F*s,finger,14.11F,39.43F*s,finger-3.28F,18.38F,2.16F,2.71F,LILAC);
            cord(39.43F*s,finger-3.28F,18.38F,42.35F*s,finger-8.29F,18.93F,1.54F,1.77F,MARROW);
            cord(30.66F*s,finger-.92F,13.01F,34.62F*s,finger-2.36F,21.35F,1.98F,2.12F,RIDGE);
            cord(34.62F*s,finger-2.36F,21.35F,34.12F*s,finger-5.84F,24.48F,1.27F,1.44F,MARROW);
            cord(16.62F*s,blend(y,ey,.57F),6.28F,31.27F*s,finger-.88F,14.11F,2.58F,1.76F,GUM);
        }
        float wrist=heavy?40:37.7F,wy=y+(heavy?10.91F:6.53F)+drag*9.08F+load*5.64F;
        float wz=swift?-9.94F:.6F;
        float tx=swift?53.7F:56,ty=y+(swift?4.23F:1.41F)+drag*13.65F-3.18F*strike;
        ty=Math.max(5.65F,ty);
        float tz=swift?-25.3F:heavy?-4.12F:-10.13F;
        float span=heavy?1.28F:swift?.77F:1;
        float x=6,v=y+2.33F,z=1;
        for(int i=0;i<3;i++){
            float u=i==0?ex:i==1?wrist:tx,a=i==0?ey:i==1?wy:ty,b=i==0?ez:i==1?wz:tz;
            float r=(3.83F-1.06F*i)*span;
            cord(s*x,v,z,s*u,a,b,r,r*.92F,HIDE);
            cord(s*x,v+.28F*r,z+.29F*r,s*u,a+.28F*r,b+.29F*r,r*.54F,r*.42F,i==0?RIDGE:LILAC);
            int strips=i==0?7:6;
            float slope=(float)Math.atan2(a-v,u-x)*s;
            for(int n=0;n<strips;n++){
                float k=(n+.5F)/strips;
                float px=blend(x,u,k),py=blend(v,a,k),pz=blend(z,b,k);
                float along=(px-6)/(tx-6);
                float chord=(7.31F+18.7F*sin(along*3.141593F))*(1-.38F*along)*span;
                float dip=chord*(.17F+.16F*drag+.11F*strike);
                float width=(u-x)/strips/Math.max(.33F,cos(slope))*1.15F;
                float p=-(float)Math.atan2(dip,chord);
                out.box(px*s,py-dip*.50F,pz-chord*.5F,width,1.06F*span,chord*1.03F,p,0,slope,
                        n==0?GUM:i==1?MEMBRANE:0x4b334d);
                if(n==0||n==strips-1)
                    cord(px*s,py+.45F,pz,px*s,py-dip+.43F,pz-chord,.93F,.79F,n==0?VEIN:RIDGE);
            }
            x=u;v=a;z=b;
        }
    }
}
