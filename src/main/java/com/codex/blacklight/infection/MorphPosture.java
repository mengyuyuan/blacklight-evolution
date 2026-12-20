package com.codex.blacklight.infection;

/** Render state sampled once per owner tick. Works for both a live body and its local fallback. */
public final class MorphPosture {
    private int last=Integer.MIN_VALUE;
    private float turn,oldTurn,compression,oldCompression,spread,oldSpread,spring,oldSpring;
    private boolean wasAir;
    private float angle;
    private double lastX,lastZ;
    private float curve,oldCurve;
    /** A sidestep into forward flight can turn the flight path without turning the camera. */
    public void travel(int tick,float yaw,boolean air,double dx,double dy,double dz,TissueCore cast,float elapsed,boolean climbing){
        if(last==tick)return;
        double speed=Math.hypot(dx,dz);
        float bend=0;
        if(tick==last+1 && speed>.045 && speed<2 && Math.hypot(lastX,lastZ)>.045){
            double dot=lastX*dx+lastZ*dz;
            double cross=lastX*dz-lastZ*dx;
            if(dot>0 || Math.abs(cross)>Math.abs(dot)*.15)bend=clamp((float)Math.atan2(cross,dot)*3.4F);
        }
        tick(tick,yaw,air,(float)dy,(float)speed,cast,elapsed,climbing);
        oldCurve=curve;curve=approach(curve,bend,.31F);
        if(speed>.045 && speed<2){lastX=dx;lastZ=dz;}else lastX=lastZ=0;
    }
    private TissueCore action;
    private float actionTime;
    public TissueCore action(){return action;}
    public float actionTime(float partial){return action==null?-1:actionTime+Math.max(0,Math.min(1,partial));}
    private float speed,oldSpeed,depth,oldDepth,brake,oldBrake,stroke,oldStroke;
    private float surge,oldSurge,fold,oldFold,wall,oldWall;
    private static float clamp(float v){return Math.max(-1,Math.min(1,v));}
    private static float finite(float v){return Float.isFinite(v)?v:0;}
    private static float approach(float value,float target,float step){
        return value+Math.max(-step,Math.min(step,target-value));
    }
    private static float sample(float a,float b,float t){return a+(b-a)*Math.max(0,Math.min(1,t));}
    public void tick(int tick,float yaw,boolean air,float velocityY,float speed,TissueCore cast,float elapsed) {
        tick(tick,yaw,air,velocityY,speed,cast,elapsed,false);
    }

    public void tick(int tick,float yaw,boolean air,float velocityY,float speed,TissueCore cast,float elapsed,boolean climbing) {
        if(last==tick)return;
        speed=Math.max(0,finite(speed));velocityY=finite(velocityY);
        yaw=finite(yaw);elapsed=finite(elapsed);
        action=cast;actionTime=elapsed;
        if(speed>2 || Math.abs(velocityY)>3){speed=velocityY=0;last=Integer.MIN_VALUE;}
        boolean reset=last==Integer.MIN_VALUE || tick!=last+1;
        if(reset){
            angle=yaw;turn=compression=spread=spring=0;wasAir=air;
            this.speed=depth=brake=stroke=surge=fold=wall=curve=oldCurve=0;
        }
        last=tick;oldTurn=turn;oldCompression=compression;oldSpread=spread;oldSpring=spring;
        float delta=(yaw-angle)%360;
        if(delta>180)delta-=360;
        if(delta< -180)delta+=360;
        angle=yaw;
        float bank=Math.max(-1,Math.min(1,delta/22))*Math.min(1,Math.max(.13F,speed*4));
        turn=approach(turn,bank,.27F);
        float brace=cast==TissueCore.HORN?TissueLineage.ramp((elapsed+1)/5):0;
        compression=approach(compression,brace,brace>compression?.29F:.21F);
        boolean glide=cast==TissueCore.PATAGIAL_WING;
        float extension=air?(glide?1:velocityY>.07F?.75F:.53F):0;
        spread=approach(spread,extension,air?.26F:.22F);
        spring=!air&&wasAir?1:approach(spring,0,.23F);
        wasAir=air;
        oldSpeed=this.speed;oldDepth=depth;oldBrake=brake;oldSurge=surge;oldFold=fold;oldWall=wall;
        if(stroke>256)stroke=(float)(stroke%(Math.PI*2));
        oldStroke=stroke;
        // Distance drives a continuous wave. Do not multiply an absolute clock by speed.
        float travel=(float)Math.hypot(speed,velocityY);
        float target=Math.min(1,travel*3.5F);
        this.speed=approach(this.speed,target,.26F);
        depth=approach(depth,clamp(velocityY*3.5F),.31F);
        brake=Math.max(Math.max(0,brake-.17F),Math.max(0,oldSpeed-target));
        wall=approach(wall,climbing?1:0,.36F);
        float push=cast==TissueCore.CAUDAL_PROPULSOR && elapsed>=0?TissueLineage.ramp((10-elapsed)/6):0;
        surge=approach(surge,push,push>surge?.65F:.23F);
        stroke+=.115F+Math.min(.84F,travel*1.75F)+.27F*surge;
        float crouch=cast==TissueCore.TENDON?TissueLineage.ramp((elapsed+1)/3)*TissueLineage.ramp((5-elapsed)/2):0;
        fold=approach(fold,air&&!climbing?(cast==TissueCore.HYDRAULIC?1:.66F):-crouch,.38F);
    }

    public record Motion(float pace,float rise,float turn,float brake,float wave,float surge,float fold,
                         float landing,float wall,float wings) {
        public static final Motion REST=new Motion(0,0,0,0,0,0,0,0,0,0);
        public float lift(){return Math.max(0,fold);}
        public float crouch(){return Math.max(-fold,Math.max(landing,brake*.64F));}

        /** Secondary bending follows the native skeleton. Preserve all load-bearing parents. */
        public TissueAdaptation.Shift bend(TissueTopology.Mode mode,TissueTopology.Joint joint,
                                           TissueAdaptation.Shift base,boolean supportsFoot){
            if(supportsFoot || mode==TissueTopology.Mode.PRESERVE)return base;
            int s=joint.side();
            float p=0,a=0,r=0;
            switch(mode){
                case SWIMMER -> {
                    float arc=.16F*pace+.38F*surge;
                    switch(joint.role()){
                        case TAIL -> a=arc*(float)Math.sin(wave-1.24F)+turn*.22F;
                        case FIN -> {r=s*(.13F*pace+.25F*brake-.17F*surge);p=.18F*rise;a=s*.22F*surge;}
                        case HEAD -> a=-.18F*turn;
                        case TRUNK -> a=.35F*arc*(float)Math.sin(wave);
                        default -> {}
                    }
                }
                case MANTLE -> {
                    if(joint.role()==TissueTopology.Role.TENTACLE){
                        p=(.15F*pace+.13F*surge)*(float)Math.cos(wave-.52F*joint.order())-.26F*surge+.14F*brake;
                        r=.13F*turn;
                    }
                }
                case WINGED -> {
                    if(joint.role()==TissueTopology.Role.WING){
                        float beat=(float)Math.sin(wave*2)*(.16F+.19F*Math.max(0,rise));
                        r=s*wings*(.22F+beat-.16F*rise)+.19F*turn*wings;
                        a=s*(.18F*pace-.27F*brake)*wings;
                    }else if(joint.role()==TissueTopology.Role.TAIL)p=.24F*rise+.17F*brake;
                }
                case MANY_LEGGED -> {
                    if(joint.role()==TissueTopology.Role.LEG){
                        p=s*(.17F*lift()+.31F*wall*(float)Math.sin(wave+joint.order()*2.5F));
                        r=s*(.32F*lift()-.14F*crouch());
                    }else if(joint.role()==TissueTopology.Role.HEAD)a=-turn*.18F;
                }
                case SEGMENTED -> {
                    if(joint.role()==TissueTopology.Role.SEGMENT){
                        a=.17F*turn*(float)Math.cos(joint.order()*.56F)+.09F*pace*(float)Math.sin(wave-joint.order()*.89F);
                        p=.16F*lift()*(float)Math.cos(joint.order()*.62F);
                    }
                }
                default -> {}
            }
            if(p==0 && a==0 && r==0)return base;
            return new TissueAdaptation.Shift(base.sx(),base.sy(),base.sz(),base.pitch()+p,base.yaw()+a,base.roll()+r);
        }
    }
    public Motion motion(float partial){
        float bank=turn(partial),arc=sample(oldCurve,curve,partial);
        return new Motion(sample(oldSpeed,speed,partial),sample(oldDepth,depth,partial),Math.abs(arc)>Math.abs(bank)?arc:bank,
                sample(oldBrake,brake,partial),sample(oldStroke,stroke,partial),sample(oldSurge,surge,partial),
                sample(oldFold,fold,partial),landing(partial),sample(oldWall,wall,partial),wings(partial));
    }
    public float turn(float partial){return sample(oldTurn,turn,partial);}
    public float brace(float partial){return sample(oldCompression,compression,partial);}
    public float wings(float partial){return sample(oldSpread,spread,partial);}
    public float landing(float partial){return sample(oldSpring,spring,partial);}
}
