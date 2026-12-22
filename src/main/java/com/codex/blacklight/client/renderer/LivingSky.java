package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import static com.codex.blacklight.client.renderer.ApexSkyMotion.*;
import static com.codex.blacklight.client.renderer.OrbitBatch.ink;
import static com.codex.blacklight.client.renderer.OrbitBatch.shade;
import static java.lang.Math.*;

/** The evolving sky viewed from the player's actual position, with no camera or input ownership. */
final class LivingSky {
    private static final int SIDES=48, RINGS=14;
    private static final Vec3[][] HEMISPHERE = hemisphere();

    private LivingSky() {}

    static void render(SkyMesh mesh, Vec3 eye, Vec3 pole, float tilt, float radius, float stage, float time,
                       float vis, float day, float beat, boolean fallback, boolean details, boolean moon, org.joml.FrustumIntersection bounds) {
        double net = ramp(1.03,2,stage);
        double film = mantle(stage);
        double late = closure(stage);
        double light = .57+.43*day;
        if (fallback) {
            // Use the same three stereographic materials when a resource pack replaces or disables the core shader.
            if (late>0) shell(mesh,SkyMesh.VAULT,radius,1,late,light,time,beat);
            if (film>0) shell(mesh,SkyMesh.MEMBRANE,radius*.987,1-.12*ramp(3,5,stage),
                    film*(1-.56*late),light,time,beat);
            if (net>0) shell(mesh,SkyMesh.FILAMENTS,radius*.974,1,net*(.68-.29*late),light,time,beat);
        }
        mesh.start(SkyMesh.UMBRA);
        if (vis>.01 && stage>.002) eclipse(mesh,pole,tilt,radius*.95,stage,vis,time,details,moon);
        if (stage>3) pendants(mesh,eye,radius,stage,time,beat,details,bounds);
    }

    private static void eclipse(SkyMesh mesh, Vec3 pole, double tilt, double r, double stage,
                                double vis, double time, boolean details, boolean moon) {
        // Roll with the orbital plane. The basis remains continuous as the sun crosses the zenith.
        Vec3 right = SkyOrbit.rotate(new Vec3(0,0,-1),(float)tilt);
        Vec3 up = right.cross(pole).normalize();
        Vec3 across=right;
        Vec3 vertical=up;
        double g=ramp(0,1,stage);
        double late=closure(stage);
        double alpha=vis*(1-late*.86);
        double tier=ramp(1,2,stage);
        double bite=(.044+.022*tier+.008*mantle(stage))*g*(moon?.80:1);
        Vec3 base=pole.add(across.scale(-.012)).add(vertical.scale((moon?.049:.074)-.5*bite));
        Vec3 centre=base.scale(r);
        mesh.patch(centre,across.scale(bite*r),vertical.scale(bite*r),0,.5,ink(0xffffff,alpha));
        Vector3d axis=new Vector3d(), pos=new Vector3d(), side=new Vector3d();
        Vector3d now=new Vector3d(), scale=new Vector3d(), previous=new Vector3d(), edge=new Vector3d();
        Vector3d tip=new Vector3d(), last=new Vector3d(), next=new Vector3d(), width=new Vector3d();
        int n=details?13:9;
        for (int i=0;i<n;i++) {
            double seed = i*3.83;
            boolean early = i%3==1;
            double grow = ramp(1+.28*(.5+.5*sin(seed)),1.96,stage);
            if (!early && grow<.007) continue;
            double angle = PI*2*(i+.27*sin(3.04*i))/n;
            double length = (early ? (.04+.048*(.5+.5*cos(seed)))*g : 0) + (.80+.35*cos(i*7.17))*grow;
            double thickness = .0019*g + (.0058+.0017*sin(i*1.83))*grow;
            int old=0;
            // Keep fork origins and their winding stable throughout the reveal.
            int count=grow==0 ? 8 : 40;
            for (int k=0;k<=count;k++) {
                double u=(double)k/count, p=length*u;
                double q=p+.052*u;
                double motion=(.27*sin(5.3*q+seed)+.14*cos(9.6*q+seed*.48)+.082*sin(18*q+seed*2.3)
                        +.046*sin(37*q+seed-time*.35))/(1+.55*q);
                double theta=angle+motion+.024*sin(time*.4+seed);
                double ca=cos(theta), sa=sin(theta);
                axis.set(across.x*ca+vertical.x*sa,across.y*ca+vertical.y*sa,across.z*ca+vertical.z*sa);
                unit(pos.set(base.x,base.y,base.z).mul(cos(p)).fma(sin(p),axis));
                unit(side.set(pos).cross(axis));
                double w=thickness*r*pow(1-u,.87)*(.86+.12*cos(seed+23*p));
                int c=ink(0x190d1e,alpha*ramp(.037,.2,pos.y)*min(1,4.5*(1-u)));
                now.set(pos).mul(r);
                scale.set(side).mul(w);
                if (k>0 && ((c | old)>>>24)>0) mesh.strip(previous,now,edge,scale,old,c);
                if (details && grow>.18 && (k==count/4 || k==count*3/5)) {
                    double sign=((i&1)==0 ? 1 : -1)*(k==count/4 ? 1 : -1);
                    tip.set(now);
                    last.set(scale).mul(.58);
                    for (int part=1;part<=14;part++) {
                        double b=part/14.0;
                        double turn=sign*(.15*b+.028*(cos(7*b+seed)-cos(seed))+.011*sin(16*b));
                        unit(next.set(pos).fma(.31*b*grow,axis).fma(turn*grow,side)).mul(r);
                        width.set(scale).mul(.58*(1-b));
                        int tint=ink(0x291021,alpha*ramp(.05,.22,next.y/r)*ramp(.18,.58,grow));
                        if ((tint>>>24)>0) mesh.strip(tip,next,last,width,tint,tint);
                        tip.set(next);
                        last.set(width);
                    }
                }
                previous.set(now);
                edge.set(scale);
                old=c;
            }
        }
        double size=(.012+.028*tier)*g*r;
        mesh.patch(centre.scale(.993),across.scale(size),vertical.scale(size),.5,0,ink(0xfa4025,alpha*.51));
    }

    private static Vec3[][] hemisphere() {
        Vec3[][] nodes=new Vec3[RINGS+1][SIDES+1];
        for (int j=0;j<=RINGS;j++) {
            double a=PI*.5*j/RINGS;
            for (int i=0;i<=SIDES;i++) {
                double b=2*PI*i/SIDES;
                nodes[j][i]=new Vec3(cos(a)*cos(b),sin(a),cos(a)*sin(b));
            }
        }
        return nodes;
    }

    private static void shell(SkyMesh mesh, net.minecraft.resources.ResourceLocation texture,
                              double r, double scale, double opacity, double light, double time, double beat) {
        mesh.start(texture);
        double ca=.494*cos(.018*sin(.17*time))*scale;
        double sa=.494*sin(.018*sin(.17*time))*scale;
        int color=shade(ink(0xffffff,opacity),light+.46*beat);
        for (int j=0;j<RINGS;j++) for (int i=0;i<SIDES;i++) {
            shellVertex(mesh,HEMISPHERE[j][i],r,ca,sa,color);
            shellVertex(mesh,HEMISPHERE[j+1][i],r,ca,sa,color);
            shellVertex(mesh,HEMISPHERE[j+1][i+1],r,ca,sa,color);
            shellVertex(mesh,HEMISPHERE[j][i+1],r,ca,sa,color);
        }
    }

    private static void shellVertex(SkyMesh mesh, Vec3 p, double r, double ca, double sa, int color) {
        double u=.5+(ca*p.x-sa*p.z)/(1+p.y), v=.5+(sa*p.x+ca*p.z)/(1+p.y);
        mesh.vertex((float)(r*p.x),(float)(r*p.y),(float)(r*p.z),(float)max(.001,min(.999,u)),
                (float)max(.001,min(.999,v)),color);
    }


    private static void pendants(SkyMesh mesh, Vec3 eye, double radius, double stage, double time, double beat,
                                 boolean details, org.joml.FrustumIntersection bounds) {
        mesh.start(SkyMesh.SUSPENSOR);
        double late=closure(stage);
        int x0=(int)floor(eye.x/CELL), z0=(int)floor(eye.z/CELL);
        int reach=(int)ceil(RANGE/CELL);
        Vector3d root=new Vector3d(), side=new Vector3d();
        Vector3d next=new Vector3d(), edge=new Vector3d(), last=new Vector3d(), prevWidth=new Vector3d();
        Vector3d start=new Vector3d(), hair=new Vector3d(), pos=new Vector3d(), tipWidth=new Vector3d();
        int lights=0;
        for(int ix=x0-reach;ix<=x0+reach;ix++) for(int iz=z0-reach;iz<=z0+reach;iz++) {
            double key=seed(ix*3,iz-42);
            if (!details && key<.41) continue;
            anchor(ix,iz,eye,root);
            double distance=sqrt(root.x*root.x+root.z*root.z);
            double fade=fade(distance);
            if (fade<.002 || !inView(bounds,root.x,root.y,root.z)) continue;
            double growth=ramp(3+.28*seed(ix-45,iz),3.78+.21*key,stage);
            if (fade*growth<.002) continue;
            double scale=radius/215;
            double width=(1.31+3.1*key)*(1+.48*late)*sqrt(growth);
            double weight=(.78+.23*key+.24*beat);
            int parts=details ? 27 : 16;
            double flicker=seed(iz-99,ix+8);
            int knot=11+(int)(flicker*10);
            // Sample each section once. Use a centred tangent for the ribbon and its side branches.
            for(int i=0;i<=parts;i++) spine(root,key,growth*i/parts,time,late,SPINE[i]);
            double prevV=0;
            int old=0;
            for(int i=0;i<=parts;i++) {
                double u=(double)i/parts, at=growth*u;
                Vector3d p=SPINE[i];
                unit(side.set(SPINE[min(i+1,parts)]).sub(SPINE[max(0,i-1)]).cross(p));
                double slope=pow(1-u,.73)*(1+.089*cos(16*at+key*31));
                double w=width*slope;
                double v=.004+.992*u;
                edge.set(side).mul(w*scale);
                next.set(p).mul(scale);
                int col=shade(ink(0xffffff,fade*ramp(0,.21,u)),weight);
                if(i>0) strip(mesh,last,next,prevWidth,edge,prevV,v,old,col);
                if (details && ((i==9 && key>.21) || (i==16 && key>.59)) && growth>.34) {
                    double sign=(key>.67?1:-1)*(i==9?1:-1);
                    start.set(next);
                    hair.set(edge).mul(.52);
                    int tipColor=ink(0xffd9dc,fade*ramp(.34,.67,growth));
                    for(int j=1;j<=14;j++) {
                        double q=j/14.0;
                        double spread=(4.2+11.7*key)*q+2.42*sin(q*5.9);
                        spine(root,key,at+.361*q*growth,time,late,pos).fma(sign*spread*growth,side).mul(scale);
                        tipWidth.set(edge).mul(.52*(1-q));
                        strip(mesh,start,pos,hair,tipWidth,(j-1)*.07,j*.07,tipColor,tipColor);
                        start.set(pos);
                        hair.set(tipWidth);
                    }
                }
                if (details && i==knot && key>.36 && lights<GLINTS.length && fade>.05) {
                    GLINTS[lights].set(next).fma(-.25,edge);
                    GLOW_SIZE[lights]=(.020+.021*flicker)*radius;
                    GLOW_PHASE[lights]=.57*ix+1.79*iz;
                    GLOW_GAIN[lights]=ramp(.05,.83,fade)*ramp(.47,.97,growth);
                    lights++;
                }
                last.set(next);
                prevWidth.set(edge);
                prevV=v;
                old=col;
            }
        }
        if (lights==0) return;
        mesh.start(SkyMesh.UMBRA);
        Vector3d normal=new Vector3d(), r=new Vector3d(), u=new Vector3d();
        for(int i=0;i<lights;i++) {
            Vector3d at=GLINTS[i];
            double f=.5+.5*sin(time*1.14+GLOW_PHASE[i]);
            double glow=(.24+.36*f+.26*beat)*GLOW_GAIN[i];
            double size=GLOW_SIZE[i];
            unit(normal.set(at));
            unit(r.set(-normal.z,0,normal.x)).mul(size);
            u.set(r).cross(normal);
            mesh.glint(at,r,u,ink(0xff2319,glow));
            mesh.glint(at,r.mul(.24),u.mul(.24),ink(0xffc276,glow*1.32));
        }
    }

    // Bounded scratch storage. Access is confined to the render thread.
    private static Vector3d[] vectors(int count) {
        var points=new Vector3d[count];
        for (int i=0;i<count;i++) points[i]=new Vector3d();
        return points;
    }

    private static Vector3d unit(Vector3d v) {
        double len2=v.lengthSquared();
        return len2<1e-8 ? v.zero() : v.mul(1/sqrt(len2));
    }

    private static final Vector3d[] SPINE=vectors(28);
    private static final Vector3d[] GLINTS=vectors(196);
    private static final double[] GLOW_PHASE=new double[GLINTS.length];
    private static final double[] GLOW_SIZE=new double[GLINTS.length];
    private static final double[] GLOW_GAIN=new double[GLINTS.length];

    private static void strip(SkyMesh mesh, Vector3d a, Vector3d b, Vector3d wa, Vector3d wb,
                              double va, double vb, int start, int end) {
        mesh.vertex((float)(a.x-wa.x),(float)(a.y-wa.y),(float)(a.z-wa.z),.007F,(float)va,start);
        mesh.vertex((float)(a.x+wa.x),(float)(a.y+wa.y),(float)(a.z+wa.z),.993F,(float)va,start);
        mesh.vertex((float)(b.x+wb.x),(float)(b.y+wb.y),(float)(b.z+wb.z),.993F,(float)vb,end);
        mesh.vertex((float)(b.x-wb.x),(float)(b.y-wb.y),(float)(b.z-wb.z),.007F,(float)vb,end);
    }
}
