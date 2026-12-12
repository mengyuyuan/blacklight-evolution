package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;

/** Transport a ribbed cross-section along the cord. Long strands have independently
 * contracting lobes and a narrow, intermittent glow under the textured surface. */
final class BioBombSkin {
    private static final Vec3 Y = new Vec3(0,1,0), X = new Vec3(1,0,0);
    private final PoseStack stack;
    private final VertexConsumer out;
    private final int light;
    private Vec3 eye=Vec3.ZERO;
    private final Vec3[][] vertices=new Vec3[2][12], normals=new Vec3[2][12];
    private final int[][] colors=new int[2][12];
    private final double[][] glints=new double[2][12];
    private final int[] lights=new int[2];

    BioBombSkin(PoseStack stack,VertexConsumer out,int light) {
        this.stack=stack;
        this.out=out;
        this.light=light;
    }

    BioBombSkin viewedFrom(Vec3 eye) { this.eye=eye; return this; }

    private void vertex(int row,int i,float u,float v) {
        ConsumedMobVisuals.vertex(stack,out,lights[row],vertices[row][i],normals[row][i],colors[row][i],u,v);
    }

    private static double unit(double x) { return Math.max(0,Math.min(1,x)); }
    private static int color(double r,double g,double b) {
        return 0xff000000 | ((int)Math.min(255,r)<<16) | ((int)Math.min(255,g)<<8) | (int)Math.min(255,b);
    }

    static int ember(double heat) {
        double h=unit(heat);
        return color(159+96*h,62+93*h,42+48*h);
    }

    static double pulse(double t,double wave) {
        double d=t-wave;
        double main=Math.max(0,1-50*d*d);
        double tail=Math.max(0,1-112*(d+.15)*(d+.15));
        return main*main+.23*tail*tail;
    }

    // Subdivide without moving any sampled endpoint. A cardinal spline with restrained tangents
    // keeps bends soft even when the original path has just six segments.
    static Vec3 mid(Vec3 a,Vec3 b,Vec3 c,Vec3 d) {
        return b.lerp(c,.5).add(c.subtract(a).subtract(d.subtract(b)).scale(.049));
    }

    private static Vec3 at(Vec3[] p,int j,boolean refine) {
        if (!refine) return p[j];
        int k=j>>1;
        if ((j&1)==0) return p[k];
        return mid(p[Math.max(0,k-1)],p[k],p[k+1],p[Math.min(p.length-1,k+2)]);
    }

    void muscle(Vec3[] p,double root,double end,double roll,double heat,double wave,boolean detailed) {
        if (root<.0025 || p.length<2) return;
        boolean rich=detailed && root>.042;
        boolean refine=rich && p.length>5 && p.length<18;
        int count=(p.length-1)*(refine?2:1), sides=rich?12:root>.039?7:5;
        Vec3 basis=null,prev=p[0],pos=p[0];
        // Preserve sub-harmonic continuity when one turn completes.
        double phase=roll;
        double warm=unit(heat);
        float lastV=0;
        double span=Math.min(.95,.27+.17*p[0].distanceTo(p[p.length-1]));
        for(int j=0;j<=count;j++) {
            int row=j&1, back=1-row;
            Vec3 next=j==count?pos:at(p,j+1,refine);
            Vec3 axis=next.subtract(prev).normalize();
            if (axis.lengthSqr()<.5) axis=Y;
            if (basis!=null) basis=basis.subtract(axis.scale(axis.dot(basis))).normalize();
            if (basis==null || basis.lengthSqr()<.5) basis=axis.cross(Math.abs(axis.y)<.9?Y:X).normalize();
            Vec3 other=axis.cross(basis);
            double t=j/(double)count;
            double load=pulse(t,wave);
            double beat=phase*2+11*t;
            double middle=Math.sin(t*Math.PI);
            double twist=phase+1.8*t+.26*Math.sin(beat*.65)+.15*Math.sin(beat*1.63);
            double width=end+(root-end)*Math.pow(1-t,.88);
            double lobes=.16*Math.sin(beat*1.82)+.12*Math.sin(beat*3.05)+.235*Math.cos(t*7+phase);
            width*=.87+middle*lobes+.57*load;
            double flex=middle*(.08+.18*load);
            Vec3 center=pos.add(basis.scale(width*flex*Math.cos(beat))).add(other.scale(width*flex*Math.sin(beat)));
            Vec3 view=eye.subtract(pos).normalize();
            Vec3 half=view.add(-.32,.87,.36).normalize();
            double v= .018+t*span;
            float vf=(float)v;
            lights[row]=load>.29 || heat>.88?LightTexture.FULL_BRIGHT:light;
            for (int i=0;i<sides;i++) {
                double a=twist+i*Math.PI*2/sides;
                double cs=Math.cos(a),sn=Math.sin(a);
                Vec3 n=basis.scale(cs).add(other.scale(sn));
                double fold=Math.cos(3*a-2*twist+beat*.24)+.49*Math.sin(5*a+beat*.47);
                double ridge=1+.168*fold+.156*Math.sin(2*a-beat*.67);
                normals[row][i]=n;
                vertices[row][i]=center.add(n.scale(width*ridge));
                double gloss=Math.max(0,n.dot(half));
                gloss*=gloss;
                double rim=1-Math.abs(n.dot(view));
                double gleam=gloss*gloss*gloss*101+rim*rim*38;
                double base=151+39*fold+gleam;
                if (rich) {
                    double wet=.52+.32*Math.sin(beat*1.86+a*2)+.16*Math.cos(t*39-a);
                    double facing=unit(n.dot(view)*2.8);
                    glints[row][i]=unit((gloss-.52)*2.12)*wet*facing;
                }
                double flush=(.23+.32*warm+.55*load)*(.5+.5*Math.cos(a*2.0-beat*.64));
                colors[row][i]=color(base+35+102*flush,base+26-56*flush,base+29-72*flush);
            }
            if (j!=0) {
                for (int i=0;i<sides;i++) {
                    int k=(i+1)%sides;
                    float u=i/(float)sides,u1=(i+1)/(float)sides;
                    vertex(back,i,u,lastV); vertex(back,k,u1,lastV);
                    vertex(row,k,u1,vf); vertex(row,i,u,vf);
                    if (rich && glints[row][i]+glints[back][i]>.55) {
                        // Taper the reflection at both ends as the membrane turns from the eye.
                        sheen(back,i,k);
                        sheen(row,i,k);
                    }
                }
                if (rich && warm>.09) {
                    int edge=sides/3;
                    double flow=unit((.17+.83*load)*(.58+.42*Math.cos(t*19+phase)));
                    if (flow>.06) {
                        slit(back,edge,flow,warm);
                        slit(row,edge,flow,warm);
                    }
                }
            }
            prev=pos;
            pos=next;
            lastV=vf;
        }
    }

    private void sheen(int row,int i,int next) {
        double amount=unit((glints[row][i]-.18)*1.29);
        Vec3 v=vertices[row][i],edge=vertices[row][next].subtract(v),n=normals[row][i];
        Vec3 center=v.add(edge.scale(.22)).add(n.scale(.001));
        Vec3 off=edge.scale(.105*amount);
        int tint=color(61+167*amount,44+167*amount,41+169*amount);
        for (int k=0;k<2;k++) {
            Vec3 p=k==row?center.subtract(off):center.add(off);
            ConsumedMobVisuals.vertex(stack,out,lights[row],p,n,tint,.5F,.983F);
        }
    }

    private void slit(int row,int i,double pulse,double heat) {
        Vec3 a=vertices[row][i],b=vertices[row][i+1];
        Vec3 n=normals[row][i];
        double w=(.032+.17*pulse)*heat;
        int tint=color(128+183*heat,33+143*pulse,24+84*pulse);
        // Small warm fissures are offset from the surface just enough to avoid z fighting.
        for (int k=0;k<2;k++) {
            Vec3 pt=a.lerp(b,.45+(k==row?-1:1)*w).add(n.scale(.0018));
            ConsumedMobVisuals.vertex(stack,out,LightTexture.FULL_BRIGHT,pt,n,tint,.5F,.995F);
        }
    }

    void barb(Vec3 root,Vec3 bend,Vec3 tip,double width,double roll,double heat) {
        if (width<.004 || root.distanceToSqr(tip)<.0009) return;
        muscle(new Vec3[]{root,root.lerp(bend,.58),bend,bend.lerp(tip,.48),tip},width,.001,roll,heat,.28,false);
    }

    void node(Vec3 p,double r,double height,double phase,double heat) {
        if (r<.005) return;
        BiomassGeometry.ellipsoid(stack,out,LightTexture.FULL_BRIGHT,p,r,height,r,phase,ember(heat));
    }
}
