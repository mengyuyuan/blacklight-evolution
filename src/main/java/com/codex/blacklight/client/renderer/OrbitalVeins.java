package com.codex.blacklight.client.renderer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.client.camera.CosmicOpeningTimeline.*;
import static com.codex.blacklight.client.renderer.OrbitBatch.ink;
import static java.lang.Math.*;

/**
 * Deterministic surface paths in a folded chart. Parents, forks and their exact junctions are
 * built once. Growth reveals a continuous prefix, so advancing time never relocates a fork.
 */
public final class OrbitalVeins {
    private static final Pattern SUN = grow(METEOR_IMPACT_LOCAL.x/SUN_HALF, METEOR_IMPACT_LOCAL.y/SUN_HALF,
            14, 0.03, 2*PI, 2.23);
    private static final Pattern MOON = grow(-.99,.04,8,-1.4,2.8,2.44);
    private static final Pattern EARTH = grow(-.21,.996,10,-3.02,2.95,2.21);

    private OrbitalVeins() {}

    /** Front face is [-1,1]^2. Outside it, the chart wraps over the four adjacent faces. */
    public static Vec3 fold(double x, double y) {
        double m = max(1,max(abs(x),abs(y)));
        return new Vec3(x/m,y/m,max(-1,2-m));
    }

    private record Node(double x, double y, double nx, double ny) {}
    private record Arm(Node[] nodes, double radius, double delay, double duration, boolean fork) {}
    private record Pattern(Vec3 root, List<Arm> arms) {}

    private static Pattern grow(double x, double y, int count, double angle, double spread, double length) {
        List<Arm> arms = new ArrayList<>();
        for (int i=0; i<count; ++i) {
            double seed = 4.712*i+.8;
            double theta = angle + spread*(i+.12*sin(i*37.7))/count;
            double len = length*(.84 + .18*cos(i*4.26));
            double radius = .065 + .025*(.5+.5*cos(i*2.327));
            double delay = i == 0 ? 0 : .03+.14*(.5+.5*sin(seed*.78));
            Arm trunk = arm(x,y,theta,len,seed,radius,delay,.75,false);
            arms.add(trunk);
            for (int k=0;k<3;k++) {
                int split = 9 + k*9 + i%4;
                double at = split / (double)(trunk.nodes.length-1);
                Node pivot = trunk.nodes[split];
                double turn = ((k+i)%2 == 0 ? 1 : -1) * (.42+.35*abs(sin(7*i+k)));
                double start = delay + trunk.duration*at;
                arms.add(arm(pivot.x,pivot.y,theta+turn, len*(.34-.035*k), seed+3*k,
                        radius*(.39-.07*k),start,min(.3,.995-start),true));
            }
        }
        return new Pattern(fold(x,y), List.copyOf(arms));
    }

    private static Arm arm(double x,double y,double theta,double len,double seed,double radius,
                           double delay,double duration,boolean fork) {
        int n = fork ? 16 : 42;
        Node[] nodes = new Node[n+1];
        for (int i=0;i<=n;i++) {
            double u = (double)i/n;
            double a = theta + .43*sin(10*u+seed)+.36*sin(17*u-.8*seed)+.17*sin(38*u+1.6*seed);
            nodes[i] = new Node(x,y,-sin(a),cos(a));
            x += len/n*cos(a);
            y += len/n*sin(a);
        }
        return new Arm(nodes,radius,delay,duration,fork);
    }

    static void emit(OrbitBatch out, OrbitalBody body, Frame shot, boolean details) {
        Pattern pattern;
        double growth;
        if (shot.stage()==Stage.SUN_WRAP) {
            pattern=SUN;
            growth=shot.sunWrap();
        } else if (shot.stage()==Stage.MOON_WRAP) {
            pattern=MOON;
            growth=pow(shot.moonWrap(),.78);
        } else {
            pattern=EARTH;
            growth=pow(shot.earthWrap(),.68);
        }
        if (growth < .001) return;
        int index = 0;
        for (Arm arm : pattern.arms) {
            int seed=index++;
            if (!details && arm.fork && (seed&3)!=1) continue;
            double local=(growth-arm.delay)/arm.duration;
            if (local <= 0) continue;
            double end = min(1,local)*(arm.nodes.length-1);
            Vec3 oldLeft=null, oldRight=null, oldRidge=null, oldTrace=null;
            int oldRed=0;
            for (int i=0; i<=ceil(end); i++) {
                double p = min(i,end), u=p/(arm.nodes.length-1);
                Node cur = arm.nodes[i];
                Node prev = arm.nodes[max(0,i-1)];
                double x=cur.x + (prev.x-cur.x)*(i-p);
                double y=cur.y + (prev.y-cur.y)*(i-p);
                double pulse=sin(shot.timeSec()*4.2-14*u+seed);
                double width = arm.radius*pow(max(.001,1-u),.82)*min(1,(end-p)*.24)
                        * (1+.08*sin(22*u+seed)+.045*pulse);
                double lift = 1.008 + width*.09;
                double dx=cur.nx*width,dy=cur.ny*width;
                Vec3 left=body.pos(fold(x-dx,y-dy).scale(lift));
                Vec3 right=body.pos(fold(x+dx,y+dy).scale(lift));
                Vec3 ridge=body.pos(fold(x+dx*.12,y+dy*.12).scale(lift+width*.44));
                Vec3 trace=body.pos(fold(x+dx*.29,y+dy*.29).scale(lift+width*.4));
                int red = ink(pulse>.86 ? 0xad2136 : 0x6b1d30,.73+.27*pulse);
                if (i>0) {
                    if (arm.fork || !details) {
                        out.quad(oldLeft,oldRight,right,left,27,0xff110b18);
                    } else {
                        out.quad(oldLeft,oldRidge,ridge,left,27,0xff080615);
                        out.quad(oldRidge,oldRight,right,ridge,27,0xff251021);
                        out.vertex(oldRidge,0,0,27,oldRed);
                        out.vertex(oldTrace,0,1,27,oldRed);
                        out.vertex(trace,1,1,27,red);
                        out.vertex(ridge,1,0,27,red);
                    }
                    if (details && !arm.fork && i==10 && (seed%3)==0) {
                        double r=body.half*.15;
                        out.sprite(ridge,r,r,26,ink(0xfa1d24,.31+.16*pulse));
                        out.sprite(ridge,r*.18,r*.18,28,ink(0xff9154,.82+.18*pulse));
                    }
                }
                oldLeft=left;
                oldRight=right;
                oldRidge=ridge;
                oldTrace=trace;
                oldRed=red;
            }
        }
        Vec3 p = body.pos(pattern.root.scale(1.033));
        double r = body.half * min(1,growth*6);
        out.sprite(p,r*.48,r*.48,26,0xa4c42737);
        out.sprite(p,r*.09,r*.09,28,0xb7ff7a55);
    }
}
