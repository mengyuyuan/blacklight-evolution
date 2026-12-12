package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;

/** Arm-local cast geometry. Time is measured in animation ticks, including hit-stop. */
final class TendrilCastMesh {
    private TendrilCastMesh() {}
    enum Style { LASH, CROSS, VORTEX, AIR }
    interface Clip { Vec3 end(Vec3 from, Vec3 to); }

    static double smooth(double x) {
        double t=Math.max(0,Math.min(1,x));
        return t*t*(3-2*t);
    }

    // attackPose is a held *animation sample*, measured after the animation's blend-in.
    // At a confirmed contact the physical tip must remain extended during that blend.
    static double contactClock(double tick,int start,boolean held) {
        return held ? Math.max(start+.84,tick) : tick;
    }

    static double reach(double tick,int start,int end) {
        double t=Math.max(0,Math.min(1,(tick-start+1)/1.8));
        return (1-(1-t)*(1-t)*(1-t))*smooth((end+4.4-tick)/3.3);
    }

    static boolean current(long birth,long started,int age,double tick,int start,int end) {
        // A newly tracked older web has local age zero. Wait for its authoritative first frame.
        if (birth==Long.MIN_VALUE || tick<start || tick>=end+4.4 || age<0) return false;
        double elapsed=(double)(birth-started);
        return elapsed>=start-1 && elapsed<=Math.min(end+1,tick+1);
    }

    record Binding(int web,long birth,int move,long started) {
        boolean sameCast(int id,long stamp,int action,long onset) {
            // The server shifts this same animation's start by up to seven held ticks.
            return id==web && stamp==birth && action==move && onset>=started && onset-started<=7;
        }
    }

    static Vec3 side(Vec3 axis, Vec3 hint) {
        Vec3 v=hint.subtract(axis.scale(axis.dot(hint)));
        if (v.lengthSqr()<1.e-6) v=axis.cross(Math.abs(axis.y)>.9 ? new Vec3(1,0,0) : new Vec3(0,1,0));
        return v.normalize();
    }

    static Vec3[] spine(Style style, Vec3 forward, Vec3 tip, Vec3 right, Vec3 up,
                        int hand,double phase,double extension,int steps) {
        Vec3[] p=new Vec3[steps+1];
        p[0]=Vec3.ZERO;
        p[steps]=tip;
        double length=tip.length();
        double load=Math.min(1,length/3)*extension;
        for(int i=1;i<steps;i++) {
            double t=i/(double)steps;
            double arch=Math.sin(Math.PI*t);
            double a=phase-t*4.8;
            double lateral, rise;
            switch(style) {
                case CROSS -> { lateral=hand*(.4-1.86*t); rise=hand*.31+.18*Math.sin(a); }
                case VORTEX -> { lateral=.81*hand*Math.cos(a); rise=.65*hand*Math.sin(a); }
                case AIR -> { lateral=hand*(.55+.32*Math.sin(a)); rise=.98*(1.35-t); }
                default -> { lateral=hand*(.39+.43*Math.sin(a)); rise=.43*Math.cos(a+.5); }
            }
            double tangent=t*(1-t)*(1-t);
            Vec3 root=forward.scale(Math.min(2.6,length)).subtract(tip).scale(tangent);
            p[i]=tip.scale(t).add(root).add(right.scale(lateral*arch*load)).add(up.scale(rise*arch*load));
        }
        return p;
    }

    static boolean clear(Vec3[] points, Clip clip) {
        for(int i=1;i<points.length;i++)
            if (clip.end(points[i-1],points[i]).distanceToSqr(points[i])>1.e-7) return false;
        return true;
    }

    static Vec3[] fork(Vec3 from,Vec3 tip,Vec3 axis,Vec3 out,double spread,boolean curl) {
        Vec3[] tine=new Vec3[6];
        tine[0]=from;
        for(int i=1;i<tine.length;i++) {
            double t=i/5.0;
            double flare=Math.sin(t*(curl ? 2.82 : 1.94));
            // The points hook back towards the impact without projecting through its surface.
            tine[i]=from.lerp(tip,t).add(out.scale(spread*flare)).subtract(axis.scale(spread*t*t*.32));
        }
        return tine;
    }

    static double elbowRelease(double phase,double extension,boolean left) {
        return phase>0 ? smooth(1-extension)*(left?.77:.45) : 0;
    }

    /** A second, thinner tract leaves the elbow and closes against the wrist tract at contact. */
    static void elbow(BioBombSkin skin,Vec3 root,Vec3 tip,Vec3 across,int hand,double phase,
                      double extent,boolean close,Clip clip) {
        Vec3 delta=tip.subtract(root);
        double length=delta.length();
        if(length<.18 || extent<.06)return;
        Vec3 axis=delta.normalize(),side=side(axis,across),up=side.cross(axis);
        double size=Math.min(length*.22,.83)*extent;
        Vec3[] arc=new Vec3[13];
        for(int i=0;i<=12;i++){
            double t=i/12.,f=size*Math.sin(t*Math.PI);
            double twist=hand*(phase*.68-t*5.73)+.48*Math.sin(t*7.5+phase);
            arc[i]=root.lerp(tip,t).add(side.scale(f*(hand*.24+.69*Math.sin(twist))))
                    .add(up.scale(f*(.72*Math.cos(twist)+.29)));
        }
        if(!clear(arc,clip)) return;
        skin.muscle(arc,.077*extent,.014,phase,.44,1-(phase*.17-Math.floor(phase*.17)),close);
        if (close) {
            Vec3 bend=arc[6].lerp(arc[10],.4).add(0,-.27*extent,0);
            skin.barb(arc[6],bend,arc[10],.039*extent,phase,.51);
        }
    }

    static void draw(BioBombSkin skin,Style style,Vec3 tip,Vec3 forward,Vec3 across,
                     boolean left,double phase,double extension,boolean bound,double detail,Clip clip) {
        double length=tip.length();
        if(length<.032) return;
        int hand=left?-1:1;
        Vec3 axis=tip.scale(1/length);
        Vec3 right=side(axis,across),up=right.cross(axis);
        boolean close=detail>.34;
        int steps=close?14:8;
        Vec3[] p=spine(style,forward,tip,right,up,hand,phase,extension,steps);
        // The straight line is already clipped. Straighten when the bowed arm meets cover.
        if(!clear(p,clip)) for(int i=1;i<steps;i++) p[i]=tip.scale(i/(double)steps);
        double wave=.06+.86*extension-.22*Math.sin(phase*.68);
        double heat=.26+.32*extension+(bound?.23:0);
        double width=(style==Style.LASH?.163:.139)*Math.min(1,length*2);
        skin.muscle(p,width*1.13,.016,phase*hand,heat,wave,close);
        if(close) {
            // Two smaller muscles spiral out of the wrist and fuse back under the main spine.
            for(int c=0;c<2;c++) {
                Vec3[] braid=new Vec3[p.length];
                for(int i=0;i<=steps;i++) {
                    double t=i/(double)steps;
                    double angle=hand*(phase*.35+t*6.1)+c*2.65+.29*Math.sin(phase+9*t);
                    double r=width*(.74+(.7+.51*Math.sin(phase+10*t+c))*Math.sin(t*Math.PI))*(1-.71*t);
                    braid[i]=p[i].add(right.scale(r*Math.cos(angle))).add(up.scale(r*Math.sin(angle)));
                }
                skin.muscle(braid,width*(c==0?.51:.28),.004,phase+c,.41*heat,wave,false);
            }
        }
        double bloom=smooth((extension-.28)/.60)*Math.min(1,length*.44);
        if(bloom<.03) return;
        int count=style==Style.LASH || style==Style.VORTEX?3:2;
        if(!close) count=2;
        double spread=bloom*(style==Style.CROSS?.70:style==Style.AIR?.67:style==Style.VORTEX?.54:.52);
        for(int k=0;k<count;k++) {
            double angle=switch(style) {
                case LASH -> hand*((k-1)*1.22+.24*Math.sin(phase));
                case CROSS -> (k==0?.55:2.6)*hand;
                case VORTEX -> phase*.65+k*2.094+hand*1.57;
                case AIR -> k*Math.PI+hand*.7;
            };
            Vec3 out=right.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
            int forkIndex=Math.max(1,steps-(int)Math.ceil(steps*Math.min(.46,2.6/length))-k);
            double setback=(k==1?.04:k==0?.29:.43)*bloom;
            Vec3 pad=tip.subtract(axis.scale(Math.min(length*.21,setback))).add(out.scale(.053*bloom));
            Vec3[] tine=fork(p[forkIndex],pad,axis,out,spread*(k==1?1.0:k==0?.74:.58),bound);
            if(!clear(tine,clip)) continue;
            skin.muscle(tine,.092*bloom,.001,phase+k,heat,.58,close);
            if(detail>.65) {
                Vec3 barb=tine[3].add(out.scale(.19*bloom)).subtract(axis.scale(.22*bloom));
                if(clip.end(tine[3],barb).distanceToSqr(barb)<1.e-7)
                    skin.barb(tine[3],tine[3].lerp(barb,.57),barb,.055*bloom,angle,heat);
            }
        }
    }
}
