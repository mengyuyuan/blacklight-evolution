package com.codex.blacklight.infection;

/** Two-link legs measured in the host's model pixels. Y is up, Z is forward,
 * the sole plane is Y=0. Angles are radians, applied in Y-X-Z order. */
public final class TissueStride {
    private static final double TURN=2*Math.PI;
    private TissueStride(){}

    @FunctionalInterface
    public interface Cell {
        default TissueFootfall.Axis strideAxis(){return TissueFootfall.Axis.FORWARD;}
        void box(float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb);
    }

    public record Step(float travel,float lift) {}
    /** In support the foot travels backwards five model pixels per cycle, exactly
     * cancelling the displacement integrated by TissueFootfall on either axis. */
    public static Step step(float phase,float stride){
        float walk=Math.max(0F,Math.min(1F,stride));
        double cycle=phase/TURN;
        float t=(float)(cycle-Math.floor(cycle));

        // Two feet offset by half a turn share 20% of a cycle in support.
        // The return curve matches the constant ground velocity at both ends.
        float travel=1F-t/.30F,clearance=0;
        if(t>.60F){
            float u=(t-.60F)/.40F;
            travel=-1F+2F*u*u*(3F-2F*u)-(4F/3F)*u*(1F-u)*(1F-2F*u);
            clearance=16F*u*u*(1F-u)*(1F-u)*walk;
        }
        return new Step(travel*walk*1.5F,clearance);
    }

    /** Phase already includes the caller's left/right and fore/hind offsets.
     * Positive bend puts the knee in front, negative bend sweeps it back.
     * Cells 0 and 3 are the upper and lower bones, each along local +Y. */
    public static void leg(Cell out,int side,boolean fore,boolean talon,float x,float y,float z,
                           float footX,float footZ,float phase,float stride,float mass,float bend,
                           int dark,int hide,int plate,int red,int horn) {
        articulated(out,side,fore,talon,x,y,z,footX,footZ,phase,stride,mass,bend,dark,hide,plate,red,horn,0);
    }
    public static void hand(Cell out,int side,float x,float y,float z,float footX,float footZ,float phase,float stride,
                            float mass,float bend,int dark,int hide,int plate,int red,int horn,float wrist){
        articulated(out,side,true,true,x,y,z,footX,footZ,phase,stride,mass,bend,dark,hide,plate,red,horn,wrist);
    }
    private static void articulated(Cell out,int side,boolean fore,boolean talon,float x,float y,float z,
                           float footX,float footZ,float phase,float stride,float mass,float bend,
                           int dark,int hide,int plate,int red,int horn,float wrist) {
        float m=Math.max(.8F,Math.min(1.5F,mass));
        float sign=side<0?-1F:1F;
        float kneeSign=bend<0?-1F:bend>0?1F:fore?-1F:1F;
        float walk=Math.max(0F,Math.min(1F,stride));
        Step contact=step(phase,walk);
        float clearance=contact.lift();
        float sole=clearance*(fore?1.08F:.94F);
        float ankle=1.04F*m;
        var axis=out.strideAxis();
        float offset=contact.travel();
        float ax=footX+axis.x()*offset+sign*.115F*m*clearance,ay=ankle+sole,az=footZ+axis.z()*offset;
        float dx=ax-x,drop=y-ay,dz=az-z;
        float sagittal=hypot(drop,dz),distance=hypot(sagittal,dx);
        if(drop<=0F)return;

        // Fit resting lengths from the exact sockets. Only soften the last
        // fraction of a pixel at full extension, never slide a planted foot.
        float rest=hypot(hypot(y-ankle,footZ-z),footX-x);
        float bow=Math.min(3F,Math.abs(bend));
        float upper=hypot(rest*.52F,bow),lower=hypot(rest*.48F,bow);
        float reach=upper+lower,soft=.12F*walk;
        if(soft>0F&&distance>reach-soft){
            float scale=distance/(reach-soft*soft/(distance-reach+2F*soft));
            upper*=scale;
            lower*=scale;
        }
        float along=(distance*distance+(upper-lower)*(upper+lower))/(2F*distance);
        float arc=(float)Math.sqrt(Math.max(0F,(upper-along)*(upper+along)));
        float fraction=along/distance;
        float kx=x+dx*fraction,ky=y-drop*fraction,kz=z+dz*fraction;
        // Use a sagittal pole so the patella does not cross the opposite leg.
        // For very short, deeply crouched bodies shorten the bend before the
        // knee would pass the ankle or rise through the shoulder.
        float py=kneeSign*dz/sagittal;
        if(py>0F)arc=Math.min(arc,(y-ky-.17F*m)/py);
        if(py<0F)arc=Math.min(arc,(ky-ay-.17F*m)/-py);
        arc=Math.max(0F,arc);
        ky+=py*arc;
        kz+=kneeSign*drop/sagittal*arc;

        // The exterior lamellae sit astride the red muscle strip. Keep a
        // broad, unbroken dark section on the inner face of the limb.
        shaft(out,kx,ky,kz,x,y,z,m,sign,true,fore,hide,plate,red);
        shaft(out,ax,ay,az,kx,ky,kz,m,sign,false,fore,dark,plate,red);
        block(out,kx,ky,kz,1.56F*m,1.17F*m,1.58F*m,dark);
        block(out,kx+sign*.13F*m,ky+.095F*m,kz+kneeSign*.58F*m,
                1.41F*m,.86F*m,.75F*m,plate);
        block(out,ax,ay,az,1.47F*m,.91F*m,1.45F*m,hide);

        // A shared heel carries the weight. Split hooves have a blunt front,
        // talons a stepped keratin tip with a longer middle toe.
        if(wrist>0){
            float c=(float)Math.cos(wrist),s=(float)Math.sin(wrist);
            Cell arm=out;
            out=(xx,yy,zz,w,h,d,p,q,r,rgb)->{
                float ty=yy-ay,tz=zz-az;
                arm.box(ax+(xx-ax)*(1-.16F*s),ay+c*ty-s*tz,az+s*ty+c*tz,w*(1-.16F*s),h,d,p+wrist,q,r,rgb);
            };
        }
        float rear=talon?-.45F:-.28F;
        block(out,ax,sole+.355F*m,az+rear*m,1.98F*m,.71F*m,(talon?1.97F:1.73F)*m,dark);
        block(out,ax+sign*.075F*m,sole+.735F*m,az-.58F*m,1.65F*m,.56F*m,1.22F*m,plate);
        if(talon){
            for(int digit=-1;digit<=1;digit++){
                float toeX=ax+digit*sign*.725F*m;
                float length=digit==0?1.16F:.925F;
                block(out,toeX,sole+.395F*m,az+(.06F+.5F*length)*m,.624F*m,.67F*m,length*m,hide);
                block(out,toeX,sole+.215F*m,az+(.20F+length)*m,.48F*m,.43F*m,.57F*m,horn);
            }
        }else{
            for(int digit=-1;digit<=1;digit+=2){
                float toeX=ax+sign*digit*.546F*m;
                block(out,toeX,sole+.425F*m,az+.445F*m,.986F*m,.85F*m,1.035F*m,plate);
                block(out,toeX,sole+.283F*m,az+.966F*m,.902F*m,.566F*m,.365F*m,horn);
            }
        }
    }

    private static float hypot(float a,float b){
        return (float)Math.sqrt(a*a+b*b);
    }

    private static void shaft(Cell out,float x,float y,float z,float endX,float endY,float endZ,
                              float m,float side,boolean upper,boolean fore,int core,int shell,int flesh){
        float dx=endX-x,dy=endY-y,dz=endZ-z;
        float yz=hypot(dy,dz),len=hypot(dx,yz);
        float pitch=(float)Math.atan2(dz,dy),roll=(float)-Math.atan2(dx,yz);
        float width=(upper?(fore?1.42F:1.53F):1.05F)*m;
        float depth=(upper?(fore?1.51F:1.65F):1.10F)*m;
        out.box(x+dx*.5F,y+dy*.5F,z+dz*.5F,width,len,depth,pitch,0,roll,core);
        // Local +X transformed by the same rotation as the shaft. These
        // offsets keep the plates and tendon seated even on a splayed leg.
        float ox=side*yz/len,oy=-side*dx*dy/(len*yz),oz=-side*dx*dz/(len*yz);
        float offset=.47F*width;
        out.box(x+.45F*dx+ox*offset,y+.45F*dy+oy*offset,z+.45F*dz+oz*offset,
                .25F*m,.70F*len,.41F*depth,pitch,0,roll,flesh);
        float centre=upper?.73F:.54F;
        offset=.35F*width;
        out.box(x+centre*dx+ox*offset,y+centre*dy+oy*offset,z+centre*dz+oz*offset,
                .73F*width,(upper?.51F:.52F)*len,1.12F*depth,pitch,0,roll,shell);
    }

    private static void block(Cell out,float x,float y,float z,float w,float h,float d,int color){
        out.box(x,y,z,w,h,d,0,0,0,color);
    }
}
