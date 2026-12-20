package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCranium.*;
import static com.codex.blacklight.infection.TissueLineage.ramp;

/** Articulated late bodies in model pixels. The neck carries a separate head
 * transform; the ground is not a child of the breathing or turning thorax. */
public final class TissueSkeleton {
    public interface Rig extends TissueStride.Cell {
        default float wingSpread(){return 0;}
        void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float open);
    }
    public static final int DARK=0x221922,HIDE=0x392f3f,PLATE=0x5f505e,RED=0xd63747,BONE=0xe9cba9;
    private static final int MUSCLE=0x701c31,EDGE=0x77606a,SCAR=0x9c756a;
    private final TissueLineage f;
    private final Rig out;
    private final boolean bird,bull,hog,human;
    private final float g,load,b,old,phase,speed,support,breath,swing,attack,step,sink;
    private float hipY,hipZ,backY,chestY,chestZ,half,waist;
    private static float sin(float a){return (float)Math.sin(a);}
    private static float cos(float a){return (float)Math.cos(a);}
    public TissueSkeleton(Rig out,TissueLineage f,float time,float phase,float speed,float attack,float sink){
        this(out,f,time,phase,speed,speed,attack,sink);
    }
    public TissueSkeleton(Rig out,TissueLineage f,float time,float phase,float speed,float support,float attack,float sink){
        this.support=support;
        this.out=out;this.f=f;this.phase=phase;this.speed=speed;this.attack=attack;this.sink=sink;
        bird=f.kind()==BIRD;bull=f.kind()==BULL;hog=f.kind()==HOG;human=f.kind()==HUMAN;
        g=f.stretch();load=f.load();b=f.brace();old=f.old();
        breath=sin(time*.115F+f.side())*(1-.48F*speed);
        swing=sin(time*.076F)*.09F+sin(phase)*.18F*speed;
        step=(.5F-.5F*cos(phase*2-.7F))*speed;
    }
    public void draw(float yaw,float pitch){
        float heavy=f.bulk(),reach=.8F*g+.86F*load+.54F*old+.45F*f.spring();
        float dip=1.67F*sink;
        hipY=(bird?6.92F:human?8.76F:hog?5.28F:bull?7.85F:6.6F)+.58F*reach-.67F*heavy+.37F*step-dip;
        hipZ=human?-.45F-3.25F*b:bird?-.82F-1.82F*b:-3.22F-.46F*reach;
        chestZ=(human?1.05F+2.6F*b:bird?1.88F+1.29F*b:2.92F)+.66F*reach+1.05F*attack;
        chestY=(human?13.6F-2.26F*b:bird?8.72F-.62F*b:bull?9.54F:hog?6.91F:7.86F)
                +(bull?2.12F:hog?.38F:1.19F)*heavy+.48F*f.upright()+.33F*step+.14F*breath-.69F*attack-dip;
        backY=hipY+(bird?.68F:human?.28F:.81F);
        half=(bird?2.81F:human?2.60F:bull?3.90F:hog?3.58F:2.64F)+.69F*heavy+.26F*f.radial();
        waist=half*(human?.66F:bird?.73F:.78F);
        trunk();
        for(int side=-1;side<=1;side+=2)limbs(side);
        if(!human)tail();
        float neckLift=bird?3.58F-1.54F*g-1.41F*b:human?2.41F-1.12F*b:bull?-.71F-.98F*heavy:hog?-.51F:.45F;
        float neckReach=bird?2.3F+1.18F*g+.55F*b:human?1.92F+.77F*b:3.72F;
        float headY=chestY+neckLift-.36F*attack+.11F*breath+.13F*step;
        float headZ=chestZ+neckReach+.67F*attack+.34F*f.jaw();
        float headSize=(bull?1.24F:hog?1.12F:human?.99F:1)+.125F*f.jaw()+.055F*load;
        float headPitch=pitch+.04F+.027F*breath+.23F*attack;
        headY=Math.max(headY,headSize*(3.45F+1.70F*Math.max(0,pitch)+1.30F*attack));
        float headX=yaw*1.23F+f.side()*(human?.48F:.16F);
        float dz=headZ-chestZ,dy=headY-chestY;
        float neckAngle=-(float)Math.atan2(dy,dz);
        float neckLength=(float)Math.sqrt(dy*dy+dz*dz);
        cell(headX*.5F,chestY+dy*.5F,chestZ+dz*.5F,3.59F*headSize,3.33F*headSize,neckLength+.42F,neckAngle,yaw*.24F,0,HIDE);
        for(int i=-1;i<=1;i+=2){
            cell(headX*.51F+i*1.77F*headSize,chestY+dy*.5F-.4F,chestZ+dz*.5F,
                    .49F*headSize,1.71F,neckLength+.38F,neckAngle+.07F,yaw*.21F,0,MUSCLE);
        }
        cell(headX*.42F,chestY+dy*.5F+1.38F,chestZ+dz*.41F-.57F,3.34F*headSize,1.4F,neckLength+.57F,neckAngle,yaw*.22F,0,PLATE);
        out.head(headX,headY,headZ,headPitch,yaw,
                -.042F*f.side()+.021F*breath+.18F*f.side()*attack,headSize,.10F+.06F*breath+.08F*speed+.73F*attack);
    }
    private void trunk(){
        float rise=chestY-backY,span=chestZ-hipZ;
        float angle=-(float)Math.atan2(rise,span);
        float length=(float)Math.sqrt(rise*rise+span*span);
        float depth=(bull?5.93F:hog?5.04F:human?4.61F:4.32F)+.76F*f.bulk()+.1F*breath;
        float armor=.58F*f.shell()+.29F*old+.3F*load;
        // Pelvis, narrower oblique abdomen, broad forward rib cage. The exposed
        // tissue is continuous underneath the three overlapping rib plates.
        cell(0,backY,hipZ,2*waist+.75F,3.59F+.58F*f.bulk(),4.28F,angle*.36F,0,0,HIDE);
        cell(0,backY+rise*.45F,hipZ+span*.45F,waist*1.97F,depth*.74F,length+.69F,angle,0,0,MUSCLE);
        cell(0,backY+rise*.41F-.46F,hipZ+span*.41F,waist*1.85F,depth*.71F,length+.25F,angle,0,0,DARK);
        cell(0,chestY,chestZ,half*2,depth,4.64F+f.bulk(),angle*.51F,0,.029F*f.side(),HIDE);
        cell(0,chestY-.58F,chestZ+1.71F,half*1.64F,depth*.81F,2.39F,angle*.22F,0,0,DARK);
        cell(0,chestY-.79F,chestZ+2.91F,1.28F,depth*.47F,.65F,.05F,0,0,MUSCLE);
        cell(0,chestY-1.18F,chestZ+3.24F,.49F,.72F+.8F*f.heart(),.15F,.05F,0,0,RED);
        for(int side=-1;side<=1;side+=2){
            float x=side*waist;
            cell(x,backY+.39F*rise,hipZ+.39F*span,.48F,depth*.43F,length*.84F,angle,0,0,RED);
            for(int i=0;i<3;i++){
                float t=.16F+.185F*i;
                cell(side*(waist+.18F+.14F*i),backY+t*rise+.22F,hipZ+t*span,
                        .87F+.22F*i,depth*(.55F+.06F*i),1.01F+.12F*i,angle+.36F,-side*.12F,-side*.12F,i==2?PLATE:HIDE);
            }
            cell(side*half*.6F,chestY-1.01F,chestZ+2.38F,half*.84F,depth*.52F,1.2F,.25F,-side*.28F,-side*.17F,PLATE);
            cell(side*half*.59F,chestY-.61F,chestZ+2.94F,half*.62F,.38F,.41F,.15F,-side*.28F,-side*.17F,HIDE);
        }
        // Wide low scutes. Their bases always enter the back; no free needles.
        for(int i=0;i<4;i++){
            float t=i/3F,y=backY+t*rise+(1.42F+t*(.44F+.42F*f.bulk()));
            float w=waist*1.48F+t*(half*1.66F-waist*1.48F);
            cell(0,y,hipZ+span*t,w,1.23F+t*.61F+.40F*armor,2.45F+armor,angle+.17F,0,0,i%2==0?HIDE:PLATE);
            cell(.08F*f.side(),y+.63F+t*.31F,hipZ+span*t-.22F,w*.48F,.64F+.87F*t*armor,2.11F,angle+.31F,0,0,i==3?DARK:PLATE);
            if(i!=0)cell(.04F*f.side(),y+.75F+t*.29F,hipZ+span*t-.68F,.56F,.57F+.80F*t*armor,1.53F,angle+.34F,0,0,RED);
        }
    }
    private void limbs(int side){
        boolean major=side==f.side();
        float p=phase+(side>0?0:3.141593F);
        float rearX=waist+(human?-.32F:.04F);
        float hindMass=(human?.94F:bull?1.26F:hog?1.1F:1.04F)+.19F*f.bulk()+.08F*f.spring();
        float stance=rearX+.32F+.33F*load;
        float hindZ=hipZ+(bird?.87F-1.85F*b:human?.04F-.66F*b:-.72F);
        float sweep=bird?-2.01F-.45F*g:human?1.58F:1.25F+.51F*f.spring();
        TissueStride.leg(out,side,false,!bull&&!hog,side*rearX,hipY,hipZ,side*stance,hindZ,p,support,hindMass,sweep,DARK,HIDE,PLATE,MUSCLE,BONE);
        cell(side*rearX,hipY+.35F,hipZ,2.11F*hindMass,2.71F*hindMass,2.8F*hindMass,.28F,side*.12F,0,HIDE);
        cell(side*(rearX+.88F*hindMass),hipY+.67F,hipZ-.26F,.88F*hindMass,1.92F*hindMass,2.41F*hindMass,.28F,side*.12F,0,PLATE);
        float offset=(major?.7F:.04F)*(.41F+f.grip()+load);
        float crown=ramp((f.bulk()-.14F)/.79F);
        float arch=crown*(major?1:.49F);
        float sx=half+.1F+offset*.32F,sy=chestY+.04F+(major?.28F:-.19F),sz=chestZ+.17F+offset*.36F;
        float mass=(bull?1.35F:hog?1.26F:human?1.02F:.90F)+.19F*f.bulk()+.26F*offset;
        float flare=bird?1.11F:bull?1.27F:human?.87F:.62F;
        cell(side*sx,sy,sz,2.16F*mass,2.94F*mass,3.0F*mass,.08F,0,side*.14F,DARK);
        cell(side*(sx+.62F*mass),sy+.22F,sz,1.49F*mass,2.62F*mass,2.84F*mass,.18F,0,side*.19F,MUSCLE);
        // Folded flight plates survive as the outer surfaces of the new forelimbs.
        float spread=bird?1.92F+.65F*g-.85F*b:.39F+.36F*f.shell();
        float fan=bird?.32F*speed*sin(p)+.08F*breath:0;
        float open=bird?out.wingSpread():0;
        for(int j=0;j<3;j++){
            float len=(bird?5.7F:3.37F)+spread+offset-.71F*j;
            float x=sx+mass*(.56F+j*.34F);
            float y=sy+1.41F+.39F*offset-.76F*j;
            float z=sz+1.16F-.5F*len;
            float angle=(bird?-.07F+.24F*b:bull?.37F:human?.26F:.14F)+.14F*offset-.21F*j+fan;
            if(j==0&&crown>.015F){
                // The outer collar grows back out of the infected shoulder.
                // A single broken arcade gives the silhouette a dominant side.
                float ox=side*(x-.19F);
                float oy=y+.24F*mass;
                float fx=arch*flare;
                cell(ox,oy+.57F*fx,z-.21F,1.78F*mass,1.15F+1.46F*fx,3.62F+.88F*fx,.50F,-side*.31F,side*.11F,MUSCLE);
                cell(ox+side*.36F,oy+1.22F*fx,z-.59F,1.48F*mass,1.24F+1.12F*fx,3.81F+.82F*fx,.62F,-side*.21F,side*.15F,HIDE);
                cell(ox+side*.44F,oy+2.29F*fx,z-1.21F,1.04F*mass,.55F+.94F*fx,2.73F+.57F*fx,.61F,-side*.29F,side*.09F,PLATE);
                cell(ox+side*.54F,oy+2.99F*fx,z-1.85F,.84F*mass,.63F+.54F*fx,2.04F+.46F*fx,.28F,-side*.32F,side*.11F,major?0xc39983:EDGE);
                cell(ox+side*1.19F*mass,oy+.82F*fx,z-.16F,.37F,.78F+.44F*fx,3.19F,.54F,-side*.29F,side*.09F,RED);
            }
            float spreadYaw=(.10F+.095F*j)+open*(1.04F-.13F*j);
            // Rotate at the leading edge. The attachment remains buried in the shoulder.
            x+=.43F*len*open*(.86F-.1F*j);
            z+=len*.25F*open;
            y+=open*(.72F-.23F*j);
            angle+=open*(.07F+.11F*j);
            cell(side*x,y,z,1.32F*mass,1.26F*mass,len,angle,-side*spreadYaw,side*.18F,j==1?HIDE:PLATE);
            if(j==1)cell(side*(x+.79F*mass),y+.12F,z-.33F,.31F,.41F*mass,len*.84F,angle,-side*spreadYaw,side*.18F,RED);
            if(j==0)cell(side*x,y+.61F*mass,z-.13F,1.18F*mass,.59F*mass,len*.79F,angle,-side*spreadYaw,side*.18F,major&&f.bulk()>.42F?MUSCLE:EDGE);
        }
        // A dangling arm becomes a weight-bearing foot without duplicating it.
        float planted=human?(major?ramp(.55F+b):ramp((b-.68F)/.32F)):
                bird?(major?ramp(b/.75F):ramp((b-.52F)/.48F)):b;
        planted*=1-open;
        float free=1-planted;
        float lift=free*(human?(major?2.2F:4.24F):bird?4.59F:0);
        float footX=sx+.42F+.76F*b+.73F*offset+f.radial()*.79F+(human?1.46F*b:hog?.63F:0);
        float footZ=sz+1.02F+offset-1.05F*attack+free*1.63F*attack+free*(bird?-.51F:1.21F);
        float weight=Math.min(1.5F,mass);
        if(arch>.07F){
            cell(side*(sx+1.21F*mass),sy-.91F,sz+.1F,.51F+.66F*arch,1.88F+.76F*arch,2.35F,.53F,-side*.18F,-side*.22F,HIDE);
            cell(side*(sx+1.49F*mass),sy-1.45F,sz-.41F,.38F+.61F*arch,1.02F+.51F*arch,2.02F,.57F,-side*.16F,-side*.27F,SCAR);
        }
        if(lift>0){
            lift=Math.min(lift,sy-3.84F);
            final float dy=lift;
            float curl=ramp(lift/2.75F);
            float wrist=(bird?1.59F:1.03F)*curl;
            TissueStride.Cell arm=(x,y,z,w,h,d,rx,ry,rz,rgb)->out.box(x,y+dy,z,w,h,d,rx,ry,rz,rgb);
            TissueStride.hand(arm,side,side*sx,sy-lift,sz,side*footX,footZ,p+3.141593F,support*(1-.68F*curl),
                    weight*(1-.14F*curl),-1.6F-.69F*f.grip(),DARK,HIDE,PLATE,RED,BONE,wrist);
        }else{
            TissueStride.leg(out,side,true,!hog&&!bull,side*sx,sy,sz,side*footX,footZ,p+3.141593F,support,weight,-1.44F-.62F*f.grip(),DARK,HIDE,PLATE,RED,BONE);
        }
    }
    private void tail(){
        float x=0,y=backY+.12F,z=hipZ-1.1F;
        float len=bird?1.57F+.67F*g+.54F*old+.38F*load:bull||hog?1.07F:1.42F+.27F*g;
        for(int i=0;i<4;i++){
            float w=(bird?3.47F:bull||hog?1.42F:2.1F)*(1-.167F*i)+.41F*load;
            float a=(bird?.19F-.14F*i+.18F*b:bull||hog?-1.0F+.13F*i:-.65F+.28F*i)+.09F*breath+.17F*step;
            float turn=swing*(1+.23F*i)+.06F*f.side()*i;
            float dx=-sin(turn)*cos(a)*len,dy=sin(a)*len,dz=-cos(turn)*cos(a)*len;
            cell(x+dx*.5F,y+dy*.5F,z+dz*.5F,w,w*.73F,len+.57F,a,turn,0,i==3?DARK:HIDE);
            cell(x+dx*.5F,y+dy*.5F+w*.34F,z+dz*.5F,w*.75F,.52F,len+.21F,a,turn,0,i==2?MUSCLE:PLATE);
            x+=dx;y+=dy;z+=dz;
        }
    }
    private void cell(float x,float y,float z,float w,float h,float d,float rx,float ry,float rz,int rgb){
        out.box(x,y,z,w,h,d,rx,ry,rz,rgb);
    }
}
