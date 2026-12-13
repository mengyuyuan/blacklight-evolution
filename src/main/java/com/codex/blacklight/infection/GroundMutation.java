package com.codex.blacklight.infection;

/** Native-size infected wardens and golems. Parent space is in model pixels,
 * +Z forward. No dependencies on entity renderers or authored boss rigs. */
public final class GroundMutation {
    private static final int VOID=0x130f19, ROOT=0x241c29, HIDE=0x392f3f, SHELL=0x554959,
            MUSCLE=0x771d38, RED=0xc43749, HOT=0xff3528, BONE=0xe8d8c5,
            RUST=0x786f7a, IRON=0xa6a0aa, DEEP=0x16303c, TEAL=0x285461,
            AZURE=0x41979b, CYAN=0x76e1da;
    private final TissueStride.Cell out;
    private final boolean sonic,runner,heavy;
    private final float phase,pace,breathe,beat,load,drive;
    private final int skin,rim,light;
    private float x,y,z,hip,hx,hy,hz,cy,sy,cp,sp;

    public static void draw(TissueStride.Cell out,String id,int branch,float time,float phase,float pace,
                            float hit,float charge,float yaw,float pitch,boolean airborne){
        new GroundMutation(out,id,branch,time,phase,pace,hit,charge).pose(yaw,pitch,airborne);
    }

    private GroundMutation(TissueStride.Cell out,String id,int branch,float time,float phase,float pace,
                           float hit,float charge){
        this.out=out;
        sonic="minecraft:warden".equals(id);
        runner=branch==1;
        heavy=branch==2;
        this.phase=phase;
        this.pace=unit(pace);
        breathe=sin(time*(runner?.16F:.11F));
        beat=sin(time*.32F);
        drive=unit(hit);
        load=unit(charge)*(1-drive);
        skin=sonic?DEEP:SHELL;
        rim=sonic?TEAL:RUST;
        light=sonic?CYAN:IRON;
    }
    private static float sin(float a){return (float)Math.sin(a);}
    private static float cos(float a){return (float)Math.cos(a);}
    private static float unit(float a){return Math.min(1,Math.max(0,a));}

    private void block(int c,float x,float y,float z,float w,float h,float d){
        out.box(x,y,z,w,h,d,0,0,0,c);
    }
    private void link(int c,float x,float y,float z,float a,float b,float f,float w,float h){
        float u=a-x,v=b-y,q=f-z,r=(float)Math.sqrt(u*u+q*q);
        out.box((x+a)*.5F,(y+b)*.5F,(z+f)*.5F,w,h,(float)Math.sqrt(r*r+v*v)+.38F,
                -(float)Math.atan2(v,r),(float)Math.atan2(u,q),0,c);
    }

    private void pose(float yaw,float pitch,boolean air){
        float step=air?0:pace;
        float swing=sin(phase-.23F)*step;
        float sink=(.5F-.5F*cos(phase*2-.48F))*step;
        float lunge=runner?1.59F:heavy?.79F:1.08F;
        float lean=runner?1.86F:heavy?.87F:.32F;
        float offset=sonic?0:-.44F;
        hip=(sonic?12.46F:10.63F)+(runner?.48F:heavy?-1.39F:0)
                -.65F*sink-.87F*load-(heavy?1.56F:.44F)*drive;
        x=.59F*swing+offset-.78F*load+(runner?1.61F:.65F)*drive;
        y=(sonic?21:18)+.28F*breathe-.91F*sink-(runner?.41F:heavy?1.19F:0)
                -(heavy?1.55F:1.19F)*load+(sonic&&!heavy?.84F:heavy?-2.04F:-.76F)*drive;
        z=lean+.48F*step-.84F*load+2.36F*lunge*drive;
        float half=(sonic?6.48F:5.92F)+(runner?-1.28F:heavy?1.22F:0);
        float depth=runner?5.63F:heavy?8.21F:6.89F;
        block(ROOT,0,hip,-1,sonic?9.8F:8.78F,4.61F,5.81F);
        link(MUSCLE,0,hip,-1,x,y,z,half*1.32F,depth*.81F);
        block(skin,x,y,z,half*2,sonic?9.12F:7.92F,depth);
        if(out instanceof TissueMolt.Body body)body.anchor(x,y,z,half*2,sonic?9.12F:7.92F,depth);
        block(ROOT,x,y-.25F,z+depth*.43F,half*1.2F,7.19F,2.05F);
        // An exposed vertebral column follows the sloped spine.
        for(int j=0;j<6;j++){
            float t=(j+.42F)/5;
            out.box(x*t,hip+(y+2.75F-hip)*t,-3.32F+(z+1-depth*.16F)*t,
                    runner?2.24F:3.28F,1.84F,3.21F,.24F,0,0,j%2==0?rim:skin);
        }
        for(int s=-1;s<=1;s+=2){
            float sign=s*swing;
            link(skin,s*2.51F,hip,-1,x+s*half*.83F,y+.21F,z,3.21F,depth*.89F);
            link(RED,s*2.36F,hip,1.18F,x+s*half*.71F,y,z+depth*.46F,1.31F,1.18F);
            out.box(s*3.2F,hip,.12F,3.4F,3.23F,5.17F,.11F,0,s*.2F,rim);
            leg(s,air);
            shoulder(s,half,sign);
        }
        core(half,depth);
        float q=Math.max(-1,Math.min(1,yaw))*.82F-.06F*swing;
        float p=Math.max(-.57F,Math.min(.63F,pitch))*.72F+.06F+.13F*load+(heavy?.23F:-.1F)*drive;
        hx=x+1.26F*sin(q);hy=y+(sonic?8.73F:7.84F)-.45F*load+.18F*breathe;
        hz=z+(sonic?2.19F:1.39F)+(runner?1.96F:heavy?2.57F:0)+1.27F*drive;
        link(ROOT,x,y+1,z-.41F,hx,hy,hz,5.71F,5.3F);
        for(int s=-1;s<=1;s+=2){
            link(s<0?MUSCLE:skin,x+s*half*.91F,y+2.14F,z,hx+s*2.76F,hy-.9F,hz-.88F,2.82F,3.84F);
            link(s<0?RED:rim,x+s*half*.79F,y+1.11F,z+2.47F,hx+s*1.79F,hy-1.28F,hz+.87F,1.16F,1.31F);
        }
        cp=cos(p);sp=sin(p);cy=cos(q);sy=sin(q);
        face(p,q);
    }

    private void leg(int s,boolean air){
        float mass=(sonic?1.23F:1.14F)+(runner?-.11F:heavy?.19F:0)+(s<0?.06F:0);
        float k=sonic?1.88F:1.73F;
        float track=(sonic?5:4.5F)+(runner?-.65F:heavy?.68F:0);
        float az=(runner?-1.42F:-.48F)*s-.43F;
        float raise=air?(s>0?1.83F:.76F):0;
        // Both soles keep their own contact track through a shoulder swing.
        TissueStride.leg((a,b,c,w,h,d,p,q,r,t)->out.box(a*k,raise+b*k,c*k,w*k,h*k,d*k,p,q,r,t),
                s,false,sonic||runner,s*(track-.86F)/k,(hip+.49F-raise)/k,-1/k,
                s*track/k,(az+(air?s*1.68F:0))/k,phase+(s<0?3.14159265F:0),air?0:pace,mass,
                (runner?1.32F:.96F)+.61F*load+.36F*drive,ROOT,skin,rim,MUSCLE,sonic?AZURE:BONE);
    }

    private void resonator(float half,float f,float pulse){
        float gap=unit(.31F+.56F*load+.35F*drive+.09F*breathe);
        float u=runner?.86F:heavy?1.16F:1;
        float v=runner?1.16F:heavy?.95F:1;
        float beatSize=1+.19F*pulse;
        float center=y-(heavy?1.21F:.51F);
        block(VOID,x,center,f,9*u,9.6F*v,2.38F);
        // The paired lobes emerge through a permanent notch in the sternum.
        for(int s=-1;s<=1;s+=2){
            float a=x+s*u*(1.07F+.59F*gap);
            float b=center+.62F+s*.34F*beat;
            out.box(a,b,f+1.08F,2.92F*u*beatSize,5.69F*v*beatSize,1.67F,.03F,0,-s*.27F,AZURE);
            out.box(a,b,f+1.67F,1.94F*u*beatSize,4.14F*v*beatSize,1.03F,.03F,0,-s*.27F,CYAN);
            out.box(a,b,f+2.08F,1.08F*u*beatSize,2.71F*v*beatSize,.61F,.03F,0,-s*.27F,0x75fff3);
            for(int j=0;j<3;j++){
                float row=j-1;
                float t=half+.61F+gap*.72F;
                float height=center+row*3.14F*v;
                float tip=1.56F+gap*2.41F+(j==1?1.19F:0);
                link(j==1?TEAL:DEEP,x+s*(half-1),height,z-1.69F,x+s*t,height+.31F,f+.42F,2.36F,2.4F);
                link(j==1?AZURE:TEAL,x+s*t,height+.31F,f+.42F,x+s*(t-.88F),height+.04F,f+2.64F,1.68F,1.96F);
                link(j==1?BONE:CYAN,x+s*(t-.88F),height+.04F,f+2.64F,x+s*tip,
                        height+row*(1.34F*gap+.16F),f+2.92F+gap,1.14F,1.09F);
            }
            // Load-bearing carapace. The low form brings the hump above its head.
            float back=z-(heavy?4.61F:3.03F);
            link(skin,x+2*s,hip,-2,x+3*s,y+(heavy?7.34F:4.38F),back,5.41F,5.92F);
            for(int j=0;j<4;j++){
                float rise=heavy?11.57F-j*1.96F:runner?3.26F-j*1.31F:5.34F-j*1.42F;
                link(j==0?TEAL:DEEP,x+s*3,y+1.83F-j,back,x+s*(4.46F+j*1.69F),
                        y+rise,back-(runner?6.91F:3.23F)+j*.76F,heavy?4.31F:2.54F,heavy?4.84F:3.16F);
            }
        }
        block(AZURE,x,center-2.01F,f+1,1.64F,2.91F,1.27F);
        block(0x75fff3,x,center-1.84F,f+1.67F,.96F,1.55F,.62F);
    }

    private void listeningArm(int s,float ax,float ay,float az,float ex,float ey,float ez,
                              float wx,float wy,float wz,float k){
        float breadth=heavy?7.08F:runner?4.05F:5.26F;
        link(TEAL,x+s*4,y+1.33F,z-1.17F,ex,ey,ez,breadth,breadth+.63F);
        link(DEEP,ax+s*1.32F,ay+1.87F,az,ex+s*1.21F,ey,ez,breadth*.87F,breadth+.34F);
        link(DEEP,ex,ey,ez,wx,wy,wz,breadth,breadth);
        for(int j=-1;j<=1;j++){
            float g=j*1.56F*k;
            link(j==0?MUSCLE:TEAL,ax+g,ay,az+2.27F*k,ex+g,ey,ez+2.46F*k,1.76F*k,1.74F*k);
            link(j==0?AZURE:skin,ex+g,ey,ez+2.46F*k,wx+g,wy,wz+1.82F*k,1.74F*k,1.66F*k);
        }
        // Paired hook-like digits curl inward and a smaller thumb opposes them.
        block(DEEP,wx,wy,wz,4.82F*k,4.36F*k,5.14F*k);
        for(int j=-1;j<=1;j+=2){
            float u=wx+s*j*1.72F*k,v=wy-.88F*k;
            float length=(runner?4.88F:heavy?2.66F:3.12F)+drive;
            float a=u+s*j*(.82F+load),b=Math.max(1.44F,v-k*(heavy?1.53F:2.61F)),c=wz+length;
            link(TEAL,u,wy,wz,a,b,c,2.07F*k,1.98F*k);
            link(j==1?CYAN:AZURE,a,b,c,a-s*j*1.29F,Math.max(.94F,b-.73F),c+1.87F,1.36F,1.2F);
        }
        link(AZURE,wx-s*1.11F*k,wy,wz-1.25F,wx-s*3.17F*k,wy-1.83F*k,wz+1.61F,1.69F*k,1.86F*k);
    }

    private void splitClaw(float a,float b,float c,float k){
        block(HIDE,a,b,c,5.37F*k,4.64F*k,4.56F*k);
        for(int j=-1;j<=1;j++){
            float d=a+j*1.93F*k,e=d+j*(1.34F+load-drive*.64F);
            float height=b+(j==0?1.21F:-.31F);
            float tip=c+(j==0?9.61F:7.76F);
            link(j==0?RUST:skin,d,b,c,e,height,c+3.71F,1.92F,2.56F);
            link(j==0?RED:MUSCLE,e,height,c+3.71F,e,height-.43F,tip-2.53F,1.67F,1.96F);
            link(BONE,e,height-.43F,tip-2.53F,e-.49F*j,height-2.76F,tip,1.16F,1.47F);
        }
        link(IRON,a+1.28F,b,c,a+3.69F,b-2.17F,c+4.49F,1.41F,1.76F);
    }

    private void core(float half,float depth){
        float f=z+depth*.5F;
        float pulse=.2F*beat+.19F*breathe+load+drive;
        if(sonic){resonator(half,f,pulse);return;}
        float vent=1.26F+.42F*pulse;
        block(VOID,x,y,f,2*vent+1.36F,6.46F,1.76F);
        block(MUSCLE,x,y,f+.38F,2*vent,5.51F,1.21F);
        block(RED,x,y+.46F,f+.99F,vent,2.78F+pulse,1.05F);
        block(HOT,x,y+.58F,f+1.46F,.88F,1.72F+.56F*pulse,.52F);
        for(int s=-1;s<=1;s+=2){
            if(heavy){
                out.box(x+s*3.52F,y,f+.46F,5.66F,7.33F,2.32F,0,-s*.12F,-s*.19F,IRON);
                out.box(x+s*3.75F,y+.43F,f+1.58F,4.41F,5.92F,1.55F,0,-s*.12F,-s*.19F,RUST);
                link(ROOT,x+s*5.92F,y+1.64F,f+2.33F,x+s*.84F,y-1.93F,f+1.93F,1.76F,1.49F);
            }else if(runner){
                for(int j=0;j<3;j++)link(s<0?IRON:MUSCLE,x+s*(half-.63F),y+2.43F-j*1.81F,f-.78F,
                        x+.38F*s,y+.57F-j*1.98F,f+1.31F,1.43F,1.27F);
            }else for(int j=0;j<4;j++){
                float t=(j-1.5F)*1.63F,fan=(1-.09F*t*t);
                float tip=.59F+fan*.34F;
                float h=y+t+.35F*s*drive;
                link(j==2?MUSCLE:rim,x+s*(half-.51F),h+.73F,z-.14F,
                        x+s*(half-.34F),h+.18F,f+.43F,1.78F,1.47F);
                link(s<0?IRON:rim,
                        x+s*(half-.34F),h+.18F,f+.43F,x+s*tip,h-.61F+fan*.64F,f+1.31F,1.03F,1.03F);
            }
            // A counterweight behind the collar opens when the sternum expands.
            float back=z-depth*.47F;
            if(runner){
                for(int j=0;j<3;j++)link(j==1?MUSCLE:skin,x+s*3.1F,y+2-j*1.61F,back+.81F,
                        x+s*(6.3F+j),y+5.39F-j*2.01F,back-5.43F-j*.74F,1.67F,2.03F);
            }else if(heavy){
                for(int j=0;j<3;j++)out.box(x+s*(2.23F+2.25F*j),y+2.64F,back+.31F-j*.91F,
                        3.37F,8.86F-j*.78F,4.26F,-.35F,0,-s*.21F,j==2?skin:rim);
            }else{
                link(skin,x+s*3.67F,y-2.39F,back,x+s*4.37F,y+4.81F,back-1.58F,3.01F,3.57F);
            }
            for(int j=0;j<3;j++)out.box(x+s*(2.23F+.31F*j),y+2.51F-j*1.81F,back-1.04F,
                    3.89F,1.16F,2.25F,.18F,-s*.16F,s*.31F,j==1?MUSCLE:skin);
        }
    }

    private void shoulder(int s,float half,float swing){
        boolean main=s<0;
        float big=main?1:0;
        float size=(runner?.86F:heavy?1.19F:1)+big*.13F;
        float ax=x+s*(half+1.32F),ay=y+1.61F+.78F*big+.38F*swing+1.34F*load;
        float az=z-.74F-1.41F*swing+s*(1.65F*load-1.77F*drive);
        float reach=main||heavy?1:sonic?.77F:.31F;
        float cast=drive*reach;
        float wx=s*((sonic?12.68F:11.74F)+(runner?-1.37F:heavy?.56F:0)
                +.49F*breathe-.43F*swing+(sonic&&!runner?2.16F:-2.36F)*cast);
        float wy=(sonic?6.19F:5.26F)+.77F*big+.23F*beat+.83F*swing
                +(heavy?11.5F:main?7.9F:3.93F)*load+(heavy?-2.95F:runner?8.46F:sonic?6.32F:2.87F)*cast;
        wy=Math.max(wy,(runner?3.5F:heavy?3.18F:3.24F)*size+.34F);
        float wz=(sonic?4.1F:3.23F)-swing*(runner?5.46F:3.86F)
                +(runner?(main?2:-3):0)+load*(heavy?3.2F:-4.24F)+(runner?14.82F:heavy?6.2F:sonic?5.27F:10.47F)*cast;
        if(runner&&!sonic){
            if(main){wx-=1.12F;wz+=4.48F-3.49F*drive;ay+=1.89F;az+=2.04F;}
            else{wx-=2.21F;wy+=5.66F;wz+=1.47F;ay-=2.43F;az-=1.86F;size=.71F;}
        }else if(heavy){
            wy=Math.max(3.39F*size,wy-1.53F);
            wz+=1.74F;
            ay+=sonic?2.11F:-.47F;
        }
        float ex=ax*.45F+wx*.55F+s*(1.69F+1.26F*load);
        float ey=ay*.48F+wy*.52F+(runner?1.18F:-.27F)+.72F*load;
        float ez=az*.54F+wz*.46F-3.76F+1.68F*cast;
        if(sonic){listeningArm(s,ax,ay,az,ex,ey,ez,wx,wy,wz,size);return;}
        link(HIDE,x+s*3.75F,y,z,ax,ay,az,5.73F,5.31F);
        link(MUSCLE,ax,ay,az,ex,ey,ez,4.43F*size,4.62F*size);
        link(skin,ax+s*1.19F,ay,az,ex+s*1.01F,ey,ez,3.37F*size,5.06F*size);
        link(RED,ax,ay,az+2.03F*size,ex,ey,ez+1.97F*size,1.52F,1.49F);
        block(ROOT,ex,ey,ez,4.49F*size,4.63F*size,4.64F*size);
        block(rim,ex+s*1.97F*size,ey,ez,1.49F*size,3.34F*size,3.34F*size);
        link(skin,ex,ey,ez,wx,wy,wz,4.42F*size,4.17F*size);
        link(MUSCLE,ex-s*1.41F,ey,ez,wx-s*1.92F,wy,wz,2.49F*size,2.84F*size);
        link(main?rim:HIDE,ex+s*1.37F,ey,ez-.48F,wx+s*1.66F,wy,wz,2.21F*size,4.56F*size);
        link(RED,ex,ey,ez+1.91F,wx,wy,wz+1.75F,1.41F,1.19F);
        block(skin,ax,ay,az,5.77F*size,5.54F*size,5.91F*size);
        for(int j=0;j<(heavy?4:3);j++){
            float u=ax+s*(.59F+j*1.28F),v=ay+(runner?1.18F+j*.59F:2.41F-j*.91F);
            out.box(u,v,az-j*(runner?1.53F:.32F),3.42F*size,2.33F*size,
                    (runner?6.37F:6.98F)*size,runner?.42F:.14F,s*.09F,s*(runner?.41F:-.26F),
                    j==0?rim:j==1&&main?light:j==2?skin:rim);
        }
        link(main?light:rim,ax,ay+1.76F,az+2.37F,ax+s*2.51F,ay-.87F,az+2.8F,1.52F,1.96F);
        if(heavy)link(RED,ax,ay+2.97F,az+1.67F,ax+s*3.23F,ay+1.37F,az+3.46F,1.58F,1.07F);
        fist(s,wx,wy,wz,size);
    }

    private void fist(int s,float a,float b,float c,float k){
        if(runner&&s<0){splitClaw(a,b,c,k);return;}
        boolean hammer=(s<0||heavy)&&!runner;
        block(ROOT,a,b,c,4.62F*k,4.87F*k,4.68F*k);
        if(hammer){
            if(heavy){
                block(ROOT,a,b+.17F*k,c-1.19F*k,6.84F*k,5.68F*k,5.74F*k);
                block(RUST,a,b+2.91F*k,c-.93F*k,6.77F*k,1.74F*k,6.38F*k);
                block(IRON,a,b-2.46F*k,c-.91F*k,7.21F*k,1.37F*k,6.39F*k);
            }
            // Broken metal plates form a continuous weight around the wrist.
            block(rim,a,b-.29F*k,c,5.83F*k,4.82F*k,5.25F*k);
            block(skin,a,b-.25F*k,c,3.79F*k,5.13F*k,6.27F*k);
            block(MUSCLE,a,b+.21F*k,c+3.04F*k,2.57F*k,2.98F*k,.74F*k);
            block(HOT,a,b+.21F*k,c+3.41F*k,.68F*k,2.09F*k,.45F*k);
            for(int r=-1;r<=1;r+=2){
                block(IRON,a+r*2.21F*k,b-.15F*k,c+1.16F*k,1.76F*k,4.12F*k,4.26F*k);
                block(ROOT,a+r*1.42F*k,b-2.57F*k,c,2.61F*k,1.08F*k,5.83F*k);
                block(BONE,a+r*1.42F*k,b-2.37F*k,c+2.91F*k,2.13F*k,1.16F*k,1.16F*k);
            }
            return;
        }
        block(skin,a,b+.39F*k,c+.88F*k,5.49F*k,4.21F*k,3.32F*k);
        block(MUSCLE,a-s*1.87F*k,b+.16F*k,c+1.41F*k,2.71F*k,2.56F*k,3.21F*k);
        for(int j=-1;j<=1;j++){
            float u=a+s*j*1.74F*k,v=b+(.1F-.36F*j*j)*k;
            float length=runner?(j==0?5.49F:3.94F):1.92F;
            block(j==0?rim:skin,u,v,c+2.49F*k,1.58F*k,3.72F*k,2.6F*k);
            link(j==0?BONE:light,u,v-1.32F*k,c+2.85F*k,u+s*.28F*j,
                    b-(runner?2.68F:2.42F)*k,c+(2.27F+length)*k,1.24F*k,1.08F*k);
        }
        if(runner)link(rim,a+s*1.32F,b+.56F,c,a+s*2.14F,b+1.13F,c+6.07F,1.18F,1.42F);
    }

    private void face(float p,float q){
        float w=sonic?(runner?4.08F:heavy?5.63F:5.12F):(runner?2.87F:heavy?3.97F:3.58F);
        head(skin,0,0,0,2*w,sonic?7.09F:7.53F,6.34F,0,p,q);
        head(ROOT,0,-.48F,2.21F,w*1.81F,4.63F,2.86F,0,p,q);
        head(rim,0,2.65F,-.45F,w*1.86F,2.41F,6.73F,0,p,q);
        if(sonic){
            float gap=1.06F+.29F*beat+1.33F*load+1.04F*drive;
            head(VOID,0,-.91F,3.32F,w*1.53F,2.86F+gap*.35F,1.73F,0,p,q);
            head(MUSCLE,0,-1.09F,4.13F,w*1.13F,1.39F,.36F,0,p,q);
            head(HOT,0,-.88F,4.27F,w*.36F,.61F,.34F,0,p,q);
            head(TEAL,0,-2.55F-gap*.3F,2.22F,w*1.58F,1.52F,4.37F,0,p,q);
            for(int j=-2;j<=2;j++){
                head(BONE,j*w*.29F,-.05F+.17F*j*j,4.14F,.84F,1.46F,.72F,.14F*j,p,q);
                head(AZURE,j*w*.28F,-2.18F-gap*.24F,4.14F,.96F,1.13F,.84F,0,p,q);
            }
        }else{
            head(IRON,0,1.32F,.54F,w*1.89F,3.56F,6.24F,0,p,q);
            head(RUST,0,-1.32F,3.64F,1.86F,4.24F,2.66F,0,p,q);
            head(IRON,0,-1.16F,4.81F,1.71F,3.64F,.73F,0,p,q);
            head(MUSCLE,0,-3.14F,2.39F,w*1.42F,1.73F,2.14F,0,p,q);
            head(ROOT,0,-3.46F-drive*.55F,1.73F,w*1.66F,1.39F,3.76F,0,p,q);
        }

        for(int s=-1;s<=1;s+=2){
            float a=w-.57F;
            head(s<0?MUSCLE:skin,s*a,-.65F,.43F,2.13F,5.26F,5.88F,.14F*s,p,q);
            head(s<0?RED:rim,s*(a+.94F),-.45F,1.46F,.94F,4.29F,2.1F,-s*.14F,p,q);
            if(sonic){
                // Overlapping auricular plates flex as the throat opens.
                float lift=.42F*load+.23F*drive+.19F*breathe;
                head(DEEP,s*(w+.42F),1.69F,-.53F,2.93F,3.37F,3.23F,-s*.27F,p,q);
                for(int j=0;j<3;j++){
                    float ear=w+1.07F+j*(runner?2.47F:1.18F);
                    float top=2.41F+lift+(runner?.24F:heavy?.36F:.74F)*j;
                    float back=-1-j*(runner?1.44F:.46F);
                    if(runner){
                        head(DEEP,s*ear,top,back,3.41F,4.18F,3.67F,-s*.38F,p,q);
                        head(AZURE,s*(ear+.53F),top+1.57F,back,2.71F,3.19F,2.86F,-s*.42F,p,q);
                        head(0x75fff3,s*(ear+.81F),top+2.72F,back+.66F,1.33F,1.73F,2.83F,-s*.42F,p,q);
                        continue;
                    }
                    head(j==1?AZURE:TEAL,s*ear,top,back,1.96F,heavy?3.34F:2.38F,runner?4.41F:2.07F,-s*.44F,p,q);
                    head(CYAN,s*(ear+.38F),top+(heavy?1.57F:1.09F),back,1.07F,1.36F,1.43F,-s*.44F,p,q);
                }
                head(TEAL,s*w*.44F,1.62F,2.96F,w*1.09F,2.03F,2.16F,.1F*s,p,q);
            }else{
                head(VOID,s*w*.53F,.28F,3.54F,w*.81F,1.72F,.97F,0,p,q);
                head(HOT,s*w*.48F,.21F,4,1.39F,.73F,.46F,0,p,q);
                head(s<0?SHELL:RUST,s*w*.48F,1.59F,3.61F,w*1.07F,1.24F,1.42F,s*.22F,p,q);
                head(BONE,s*w*.61F,-2.31F,3.46F,.86F,2.16F,1.17F,-s*.24F,p,q);
            }
            if(heavy)head(sonic?AZURE:IRON,s*(w-.72F),-1.19F,3.49F,1.83F,4.82F,2.16F,-s*.34F,p,q);
            if(runner)head(s<0?RED:rim,s*a,2.03F,-3.27F,1.42F,1.53F,5.67F,-s*.14F,p,q);
        }
    }

    // Transform each component around the same neck root. Local roll
    // composes directly after the shared yaw and pitch in Y-X-Z order.
    private void head(int rgb,float a,float b,float c,float w,float h,float d,float r,float p,float q){
        float f=sp*b+cp*c;
        out.box(hx+cy*a+sy*f,hy+cp*b-sp*c,hz+cy*f-sy*a,w,h,d,p,q,r,rgb);
    }
}
