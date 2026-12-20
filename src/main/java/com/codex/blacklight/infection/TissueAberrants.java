package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueSkeleton.*;
import com.codex.blacklight.infection.TissueStride.Cell;
import com.codex.blacklight.infection.TissueTopology.Mode;

/** Complete mature bodies, in host-local pixels. +Y up, +Z forward.
 * The only state is this sample. No native model, texture or pose is required. */
public final class TissueAberrants {
    private static final int FIBRE=0x701c31, EDGE=0x77606a, EYE=0xff3528, SOCKET=0x130f19;
    private static final float PI=3.14159265F;
    private final Cell out;
    private final int lead;
    private final float time,walk,pace,hit,look,nod,pump,growth,bulk,grip,breath,gape;

    public static void draw(Cell out,Mode mode,String id,TissueLineage f,float time,float phase,
                            float pace,float hit,float yaw,float pitch) {
        draw(out,mode,id,f,time,phase,pace,hit,yaw,pitch,pace,MorphPosture.Motion.REST);
    }
    static void draw(Cell out,Mode mode,String id,TissueLineage f,float time,float phase,
                     float pace,float hit,float yaw,float pitch,float plant,MorphPosture.Motion motion) {
        var body=new TissueAberrants(out,f,time,phase,pace,hit,yaw,pitch);
        switch(mode) {
            case ELASTIC -> body.elastic("minecraft:magma_cube".equals(id));
            case SHELLED -> body.shell();
            case ORBITAL -> body.vortex("minecraft:breeze".equals(id));
            case SEGMENTED -> body.crawler("minecraft:endermite".equals(id),plant,motion);
            default -> { }
        }
    }

    private TissueAberrants(Cell out,TissueLineage f,float time,float phase,
                            float pace,float hit,float yaw,float pitch) {
        this.out=out;lead=f.side()<0?-1:1;
        this.time=finite(time);walk=finite(phase);this.pace=unit(pace);this.hit=unit(hit);
        look=Math.max(-.62F,Math.min(.62F,finite(yaw)));
        nod=Math.max(-.44F,Math.min(.44F,finite(pitch)));
        growth=unit(.35F*f.old()+.35F*f.load()+.30F*f.stretch());
        bulk=unit(.62F*f.shell()+.38F*f.bulk());
        grip=unit(.56F*f.grip()+.44F*f.spring());
        breath=sin(this.time*.131F+lead)*(.73F+.27F*f.heart());
        pump=sin(this.time*.356F+.45F*breath);
        gape=.16F+.09F*breath+.11F*f.jaw()+.61F*this.hit;
    }
    private static float finite(float x){return Float.isFinite(x)?x:0;}
    private static float unit(float x){return Math.min(1,Math.max(0,finite(x)));}
    private static float sin(float x){return (float)Math.sin(x);}
    private static float cos(float x){return (float)Math.cos(x);}
    private void box(float x,float y,float z,float w,float h,float d,float p,float a,float r,int color){
        out.box(x,y,z,w,h,d,p,a,r,color);
    }
    private void solid(float x,float y,float z,float w,float h,float d,int color){
        box(x,y,z,w,h,d,0,0,0,color);
    }
    /** Local Z along two anatomical sockets, with a small overlap at the joint. */
    private void link(float ax,float ay,float az,float bx,float by,float bz,float w,float h,int color){
        float dx=bx-ax,dy=by-ay,dz=bz-az;
        double flat=dx*dx+dz*dz;
        box((ax+bx)*.5F,(ay+by)*.5F,(az+bz)*.5F,w,h,(float)Math.sqrt(flat+dy*dy)+.24F,
                -(float)Math.atan2(dy,Math.sqrt(flat)),(float)Math.atan2(dx,dz),0,color);
    }

    // Keep the eyes, maxilla and lower hinge together as the focus turns.
    private float fx,fy,fz,ca,sa,scale,heading;
    private void mask(float x,float y,float z,float size,boolean split) {
        fx=x;fy=y-.76F*nod;fz=z;heading=look*.74F;scale=size;ca=cos(heading);sa=sin(heading);
        face(0,0,0,5.4F,3.2F,3.75F,.08F*nod,0,.04F*lead,HIDE);
        face(0,-.49F,1.68F,4.38F,1.97F,1.28F,0,0,0,SOCKET);
        face(0,-.67F,2.28F,3.39F,.46F+.54F*gape,.28F,0,0,0,RED);
        face(0,-1.25F-.59F*gape,1.42F,4.1F,.86F,2.45F,.08F+.23F*gape,0,.035F*lead,DARK);
        face(.10F*lead,-1.48F-.54F*gape,1.79F,2.3F,.78F,1.49F,.14F+.21F*gape,0,0,PLATE);
        for(int s=-1;s<=1;s+=2){
            float large=s==lead?1:.44F;
            face(1.30F*s,.47F,1.93F,2.18F,1.12F,.72F,0,-s*.12F,s*.14F,SOCKET);
            face(1.32F*s,.50F,2.31F,split?1.33F:1.08F,.31F+.16F*large,.25F,0,-s*.12F,s*.17F,EYE);
            face(1.43F*s,1.16F,1.61F,2.91F,.83F,1.78F,.17F,-s*.15F,s*.21F,PLATE);
            face(1.08F*s,1.59F,.16F,2.74F,.81F+.32F*large,3.14F,.22F,-s*.11F,s*.08F,DARK);
            face(2.35F*s,-.29F,1.15F,1.07F,2.2F,1.98F,-.12F,-s*.24F,s*.26F,FIBRE);
            face(2.23F*s,-.97F-.24F*gape,1.95F,1.04F,1.34F,1.98F,-.17F,s*(.12F+.23F*gape),s*.21F,HIDE);
            face(1.92F*s,-.83F-.36F*gape,2.62F,.53F,.88F+.27F*grip,.61F,-.43F,0,-s*.24F,BONE);
            for(int i=0;i<2;i++)
                face(s*(.47F+.76F*i),-.31F,2.47F,.45F,.57F+.18F*i,.42F,-.13F,0,-s*.08F,BONE);
            if(split)face(2.63F*s,.22F,1.98F,.43F,.32F,.45F,0,-s*.19F,0,EYE);
        }
    }
    private void face(float x,float y,float z,float w,float h,float d,float p,float a,float r,int c){
        box(fx+(ca*x+sa*z)*scale,fy+y*scale,fz+(ca*z-sa*x)*scale,w*scale,h*scale,d*scale,p,a+heading,r,c);
    }

    /** A mobile mantle flows over the planted skirt. Hot fissures open between
     * the denser transverse sheets of the volcanic variant. */
    private void elastic(boolean hot) {
        float squash=pace*sin(2*walk-.59F);
        float rise=1+.073F*squash+.026F*breath-.115F*hit;
        float wide=1-.06F*squash+.074F*hit;
        float lurch=.56F*pace*sin(walk)+.32F*lead*growth;
        solid(0,.99F,0,10.8F*wide,1.98F,9.3F*wide,DARK);
        for(int i=0;i<8;i++){
            float t=i*PI*.25F+.13F, ripple=sin(time*.18F-i*1.2F+.68F*walk);
            float x=sin(t)*(5.06F+.34F*ripple)*wide,z=cos(t)*(4.96F+.28F*ripple)*wide;
            float h=1.24F+.37F*ripple+.32F*growth;
            box(x,.5F*h,z,2.95F,h,2.7F,0,t,0,i%3==0?FIBRE:HIDE);
            link(.61F*x,2.4F,.61F*z,x,h*.72F,z,1.88F,.87F,i%2==0?PLATE:DARK);
            box(x*1.05F,h*.67F,z*1.05F,.76F,.42F,2.28F,0,t,0,hot?RED:FIBRE);
        }
        box(lurch*.5F,5.74F*rise,0,9.3F*wide,9.45F*rise,8.12F*wide,0,0,-.07F*lurch,hot?RED:FIBRE);
        for(int i=0;i<6;i++){
            float q=i*.2F,ring=sin(time*.17F-.87F*i+.45F*walk);
            float w=wide*(11.73F-3.91F*q*q+.52F*ring),d=wide*(9.34F-2.25F*q*q);
            float y=(2.21F+i*1.76F)*rise,x=q*lurch+.16F*ring,z=.38F*q*hit-.35F*q;
            float twist=hot?.03F*ring:.11F*ring;
            box(x,y,z,w,hot?1.44F:2.39F,d,-.07F,twist,hot?0:-.052F*lurch,i%2==0?HIDE:DARK);
            for(int s=-1;s<=1;s+=2) {
                float large=s==lead?1:.47F;
                box(x+w*s*.47F,y+.12F,z-.83F,1.25F+.78F*large,hot?1.24F:2.43F,d*.79F,
                        -.11F,twist+.16F*s,-.16F*s,i%2==0?PLATE:HIDE);
                box(x+w*s*.48F,y+.63F,z+d*.29F,1.42F,hot?.49F:.75F,d*.27F,
                        -.32F,.24F*s,-.16F*s,hot&&i%2==0?EYE:RED);
                box(x+.28F*w*s,y+.45F,z-.45F*d,2.13F,.82F,1.55F,.16F,-.23F*s,-.18F*s,PLATE);
            }
        }
        for(int s=-1;s<=1;s+=2){
            float peak=s==lead?1:.32F;
            for(int i=0;i<3;i++){
                float x=lurch+s*(2.08F+.87F*i), z=-.28F-.88F*i;
                float y=(10.24F-.82F*i)*rise;
                float extension=1.12F+peak*(2.02F+.92F*bulk)+.27F*sin(.14F*time-i);
                link(x,y-.88F,z,x+s*.49F,y+extension,z-1.42F,2.33F,2.02F,i==1?DARK:PLATE);
                link(x+s*.53F,y+.17F,z+.76F,x+s*.8F,y+extension-.19F,z-.64F,.69F,.67F,i==0?EDGE:FIBRE);
            }
            link(3.8F*s,3.41F,3.8F,lurch+3.34F*s,7.51F*rise,3.65F,1.47F,1.69F,DARK);
        }
        mask(lurch,7.23F*rise,3.75F+1.14F*hit,1.32F,hot);
    }

    /** Two opposing lips, the upper one attached to a transverse hinge. */
    private void shell() {
        float open=.16F+.34F*hit+.044F*breath;
        solid(0,1.07F,-.3F,10.86F,2.14F,10.4F,DARK);
        solid(0,6.11F,-4.36F,9.85F,8.42F,3.57F,HIDE);
        solid(0,6.32F,-1.06F,8.48F,7.54F,5.3F,FIBRE);
        for(int s=-1;s<=1;s+=2) {
            float weight=s==lead?1:.46F;
            box(5.2F*s,3.43F,-.47F,2.91F,4.11F,10.02F,0,-.09F*s,-.21F*s,PLATE);
            box(5.72F*s,6.29F,-3.54F,2.39F,5.78F,4.32F,.25F,0,.17F*s,DARK);
            for(int i=0;i<3;i++) {
                float x=s*(4.08F+.41F*i),z=-3.85F+2.32F*i;
                link(x,3.77F,z,x-.68F*s,9.15F+open*(3.1F+2*i),z-.46F,1.46F,1.35F,i==1?RED:FIBRE);
                box(s*(6.2F+.34F*weight),4.76F-.38F*i,z,1.2F,3.48F,2.93F,
                        -.32F,-s*.07F,s*.23F,i==1?HIDE:PLATE);
            }
            box(4.2F*s,3.19F,3.99F,4.41F,3.09F,3.56F,-.13F,-.29F*s,.21F*s,HIDE);
            box(4.11F*s,4.99F,4.55F,2.72F,.82F,2.93F,-.23F,-.29F*s,.24F*s,RED);
            for(int i=0;i<3;i++){
                float x=s*(.91F+1.69F*i);
                box(x,3.6F+.24F*i,5.42F,1.99F,2.39F,2.1F,.19F,-s*.16F,.16F*s,PLATE);
                box(x,4.98F+.27F*i,5.76F,.7F,1.53F,1.02F,-.24F,0,.22F*s,BONE);
                lid(open,x,1.58F-.14F*i,9.6F,2.12F,2.16F,2.64F,.15F,-.12F*s,-.12F*s,HIDE);
                lid(open,x,.39F-.14F*i,9.88F,.8F,1.46F+.23F*i,.87F,.27F,0,-s*.13F,BONE);
            }
            for(int i=0;i<4;i++){
                float z=1.46F+2.44F*i,thick=1.36F+.7F*weight*bulk;
                lid(open,s*(4.88F+.32F*weight),2.37F,z,2.66F,3.36F,3.34F,.20F,.09F*s,-s*.27F,PLATE);
                lid(open,s*3.14F,3.76F,z,4.89F,thick,3.29F,-.34F,.06F*s,-.22F*s,i%2==0?HIDE:PLATE);
                lid(open,s*5.71F,2.85F,z,1.46F,.48F,2.95F,-.31F,0,-.32F*s,i==2?RED:FIBRE);
            }
            lid(open,1.42F*s,4.3F,5.7F,2.43F,1.53F+weight,8.34F,.09F,0,-s*.18F,DARK);
            lid(open,1.67F*s,5.25F,6.08F,1.2F,1.13F,5.6F,.12F,0,-s*.32F,EDGE);
        }
        solid(0,3.11F,2.82F,8.66F,3.12F,5.15F,DARK);
        lid(open,0,2.1F,5.26F,9.93F,3.65F,9.92F,0,0,0,DARK);
        lid(open,0,.72F,6.1F,8.37F,.78F,7.93F,0,0,0,FIBRE);
        mask(.47F*lead,6.65F+1.89F*open,3.72F+1.86F*hit,.98F,true);
    }
    private void lid(float open,float x,float y,float z,float w,float h,float d,float p,float a,float r,int c) {
        float co=cos(open),si=sin(open);
        box(x,6.84F+co*y+si*z,-4.48F+co*z-si*y,w,h,d,p-open,a,r,c);
    }

    /** A central column of wound tissue feeds two counter-rotating ranks.
     * Rods dip in front of the face and rise behind the shoulder. */
    private void vortex(boolean gust) {
        float hover=.4F*breath+.33F*pace*sin(walk);
        float sway=.48F*sin(time*.118F)+.38F*lead;
        solid(0,.48F,0,1.55F,.96F,1.55F,FIBRE);
        for(int i=0;i<6;i++) {
            float angle=i*.71F+time*.16F;
            float w=1.86F+.61F*i,y=1.41F+1.21F*i;
            box(.12F*i*sway,y,0,w,1.9F,.81F*w,.13F,angle,0,i%2==0?DARK:HIDE);
            for(int s=-1;s<=1;s+=2) {
                float x=.12F*i*sway+s*.46F*w*sin(angle);
                box(x,y+.12F,s*.46F*w*cos(angle),.8F*w,.79F,.94F,
                        .23F,angle,-.29F,s==lead?(gust?EDGE:RED):PLATE);
            }
        }
        box(sway,8.67F+hover,-.44F,5.86F,6.9F,5.18F,-.17F,0,-.083F*sway,FIBRE);
        for(int s=-1;s<=1;s+=2){
            float high=s==lead?1:.41F;
            for(int i=0;i<4;i++){
                float w=1.54F+.33F*i+.29F*high;
                box(sway+s*w,6.67F+1.35F*i+hover,-.46F,2.18F,2.24F,5.36F,
                        .28F,-.12F*s,-.34F*s,i%2==0?PLATE:DARK);
                box(sway+s*(w-.6F),6.77F+1.27F*i+hover,1.6F,2.46F,.81F,1.73F,.16F,-.36F*s,-.35F*s,HIDE);
            }
            for(int i=0;i<3;i++){
                float x=sway+s*(.88F+1.02F*i),y=13.47F+1.31F*high+.49F*growth-.48F*i+hover;
                link(x*.86F,10.71F+hover,-.8F,x,y,-2.81F,1.86F,1.93F,i==1?PLATE:HIDE);
                link(x,11.28F+hover,.07F,x,y,-1.85F,.59F,.79F,i==1?RED:EDGE);
            }
        }
        for(int i=0;i<9;i++){
            boolean high=i<5;
            float a=high?i*(2*PI/5)+time*.091F+walk*.28F:i*PI*.5F-time*.126F-walk*.31F;
            float s=sin(a),c=cos(a),radius=(high?5.62F:4.03F)+.64F*hit+.28F*sin(time*.23F-i);
            float y=(high?9.28F-2.55F*c:5.58F-1.29F*c)+hover+.51F*sin(2*a)-hit*.48F;
            float x=radius*s+sway*.55F,z=radius*c;
            link(sway*.78F+1.47F*s,high?9.58F+hover:6.74F,1.47F*c,x,y,z,.87F,1.04F,FIBRE);
            box(x,y,z,1.52F,1.58F,1.53F,0,a,.21F,PLATE);
            float direction=high?1:-1;
            if(gust){
                box(x,y,z,4.96F,1.27F,1.67F,.12F,a+.12F,.26F*direction,HIDE);
                box(x+.51F*c,y+.27F,z-.51F*s,5.24F,.48F,1.99F,.17F,a+.28F,.25F*direction,EDGE);
                box(x-1.34F*c,y-.36F*direction,z+1.34F*s,2.11F,.83F,1.43F,.06F,a-.18F,.41F*direction,RED);
            }else{
                float height=high?5.06F:4.25F;
                box(x,y,z,1.78F,height,1.48F,.24F,a,-.23F*direction,DARK);
                box(x+.69F*s,y+.33F,z+.69F*c,.79F,height*.77F,.52F,.23F,a,-.23F*direction,RED);
                box(x+.38F*c+.46F*s,y+1.93F*direction,z-.38F*s+.46F*c,1.38F,1.33F,1.36F,.34F,a,-.25F*direction,PLATE);
                box(x+.72F*s,y+.09F,z+.72F*c,.42F,1.83F,.61F,.28F,a,-.22F*direction,EYE);
            }
        }
        mask(sway,11.72F+hover-.46F*hit,1.99F+.78F*hit,1.12F,!gust);
    }

    /** The travelling compression starts at the head. Successive leg pairs
     * return on alternating strokes while the other side bears weight. */
    private void crawler(boolean mite,float plant,MorphPosture.Motion motion) {
        var axis=out.strideAxis();
        int count=mite?6:7;
        float step=mite?1.94F:2.08F;
        float first=mite?4.36F:5.15F;
        float hx=0,hy=0,tx=0,ty=0,tz=0;
        for(int i=0;i<count;i++){
            float t=i/(float)(count-1),arc=sin(t*PI);
            float pulse=walk-i*.91F;
            float x=(.22F+.66F*pace)*sin(pulse)+.24F*sin(.13F*time-i*.71F)+look*(1-t)+motion.turn()*(t-.4F)*2.2F;
            float y=3.22F+arc*(mite?1.14F:.76F)-.49F*t+.22F*pace*sin(2*pulse)-.31F*hit*(1-t);
            float z=first-step*i+.72F*(1-t)*hit;
            float w=(mite?3.15F:2.96F)+.61F*arc-1.64F*t*t+.25F*bulk;
            float turn=.19F*pace*cos(pulse)+.15F*look*(1-t);
            if(i==0){hx=x;hy=y;}
            tx=x;ty=y;tz=z;
            box(x,y,z,1.89F*w,3.34F,3.21F,0,turn,.09F*sin(pulse),FIBRE);
            box(x,y+1.02F,z,2.05F*w,2.44F,2.5F,-.14F,turn,0,DARK);
            box(x,y+2.18F,z-.13F,1.72F*w,1.37F+.52F*bulk,2.53F,-.28F,turn,0,PLATE);
            float ridge=.90F+arc*(.92F+growth)+(mite?.97F:0);
            box(x+.24F*lead,y+2.56F+.39F*ridge,z-.4F,.84F*w,ridge,1.8F,-.51F,turn,.16F*lead,HIDE);
            box(x+.28F*lead,y+2.60F+.68F*ridge,z-.20F,.36F*w,ridge*.66F,1.09F,-.46F,turn,.17F*lead,i%2==1?EDGE:RED);
            for(int s=-1;s<=1;s+=2){
                float strong=s==lead?.36F+.31F*grip:.13F;
                box(x+s*.88F*w,y+.68F,z,1.48F+strong,2.24F,2.19F,-.37F,turn,.28F*s,HIDE);
                box(x+s*(.91F*w+.33F),y+.81F,z+.31F,.84F,1.57F,1.66F,-.41F,turn,.23F*s,PLATE);
                if(i<count-2)box(x+s*(.92F*w+.64F),y+.50F,z+.51F,.45F,.74F,1.16F,-.31F,turn,.19F*s,RED);
                float swing=walk-i*2.37F+(s<0?PI:0);
                var contact=TissueStride.step(swing,plant);
                float lift=.93F*contact.lift()+.98F*motion.lift();
                float fore=axis.z()*contact.travel(),across=axis.x()*contact.travel();
                float kx=x+s*(w+1.12F+strong)+across*.49F,ky=y+.33F+.45F*lift,kz=z+.46F+fore*.5F;
                float toe=s*(w+1.93F+strong-.69F*motion.lift()+.36F*motion.crouch())+across,tip=z-.52F+fore;
                link(x+s*.78F*w,y,z,kx,ky,kz,1.18F,1.08F,DARK);
                link(kx,ky,kz,toe,.81F+lift,tip,.81F,.78F,PLATE);
                box(kx,ky,kz,1.18F,.95F,1.34F,.22F,-s*.31F,.18F*s,HIDE);
                box(toe,.51F+lift,tip+.16F,.94F,1.02F,1.42F,0,-s*.28F,0,i==0?BONE:DARK);
            }
        }
        for(int s=-1;s<=1;s+=2){
            float tip=tx+1.68F*s+.45F*sin(time*.17F+walk);
            link(tx+s*.61F,ty,tz,tip,ty+.82F,tz-1.95F,1.06F,1.27F,PLATE);
            link(tip,ty+.82F,tz-1.95F,tip+s*.36F,ty+(mite?2.59F:1.27F),tz-3.09F,.71F,.68F,mite?EDGE:BONE);
            float jaw=hx+s*(3.06F+.53F*gape);
            link(hx+1.97F*s,hy+.16F,first,jaw,hy-.5F,first+2.87F+hit,1.45F,1.39F,HIDE);
            link(jaw,hy-.5F,first+2.87F+hit,hx+s*(1.32F+.47F*gape),hy-.36F,first+4.41F+hit,.86F,.9F,BONE);
        }
        mask(hx,hy+.69F,first+1.17F+.74F*hit,.89F,mite);
    }
}
