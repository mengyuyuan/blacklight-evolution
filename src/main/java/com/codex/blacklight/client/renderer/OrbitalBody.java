package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.camera.CosmicOpeningTimeline;
import com.codex.blacklight.client.camera.CosmicOpeningTimeline.Frame;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.client.renderer.OrbitBatch.ink;
import static com.codex.blacklight.client.renderer.OrbitBatch.shade;
import static java.lang.Math.*;

/** A local coordinate system, one unit from the centre to each face. */
final class OrbitalBody {
    final Vec3 center;
    final Vec3 right;
    final Vec3 up;
    final Vec3 front;
    final double half;
    private final Vec3 eye;
    private static final int[] MOON_LIGHT = {0xffededff, 0xff696a7a, 0xffffffff};
    private static final int[] LAND_LIGHT = {0xfff6ffff, 0xff7776a4, 0xffffffff};
    private static final int[] SUN_LIGHT = {0xfffff9e4, 0xffe7a581, 0xffffffff};

    OrbitalBody(Frame shot, Vec3 at, double half, double yaw, double tilt) {
        this.half = half;
        this.center = at;
        this.eye = shot.camPos().subtract(at);
        right = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(half,0,0), yaw, tilt);
        up = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(0,half,0), yaw, tilt);
        front = CosmicOpeningTimeline.rotatePlanetLocal(new Vec3(0,0,half), yaw, tilt);
    }

    Vec3 pos(double x, double y, double z) {
        return new Vec3(center.x + x*right.x + y*up.x + z*front.x,
                center.y + x*right.y + y*up.y + z*front.y,
                center.z + x*right.z + y*up.z + z*front.z);
    }

    Vec3 pos(Vec3 local) {
        return pos(local.x, local.y, local.z);
    }

    private boolean visible(int face) {
        double d = eye.dot(switch (face % 3) {case 0 -> front; case 1 -> right; default -> up;});
        return (face < 3 ? d : -d) > half * half;
    }

    Vec3 point(int face, double u, double v, double scale) {
        double a = (2*u-1)*scale, b = (1-2*v)*scale;
        return switch (face) {
            case 0 -> pos(a,b,scale);
            case 1 -> pos(scale,b,-a);
            case 2 -> pos(a,scale,-b);
            case 3 -> pos(-a,b,-scale);
            case 4 -> pos(-scale,b,a);
            default -> pos(a,-scale,b);
        };
    }

    private void face(OrbitBatch out, int face, double s, int tile, int color) {
        out.quad(point(face,0,0,s), point(face,0,1,s), point(face,1,1,s), point(face,1,0,s), tile, color);
    }

    void rock(OrbitBatch out, int color, int material) {
        for (int face=0; face<6; face++) {
            if (visible(face)) face(out,face,1,material,shade(color, switch (face%3) {
                case 0 -> .88; case 1 -> .55; default -> 1.12;
            }));
        }
    }

    void limb(OrbitBatch out, int hue, double strength) {
        for (int i=1; i<=7; ++i) {
            double s = 1 + i*i*.004;
            for (int face=0; face<6; face++) if (visible(face)) {
                face(out, face, s, 27, ink(hue, strength * .17 * (1-i/8.0)));
            }
        }
    }

    void sun(OrbitBatch out, Frame shot, boolean details) {
        double clock = shot.ticks() * .56;
        int idx = (int)clock;
        for (int f=0; f<3; ++f) if (visible(f)) {
            int offset = idx + f*5;
            face(out,f,1,offset & 15,SUN_LIGHT[f]);
            if (details) face(out,f,1.00005,(offset+1)&15,ink(SUN_LIGHT[f],clock-idx));
        }
        face(out,0,1.00015,25,0xfff7efe5);
    }

    void satellite(OrbitBatch out, boolean moon) {
        for (int f=0;f<3;f++) if (visible(f))
            face(out, f, 1, (moon ? 16 : 19)+f, (moon ? MOON_LIGHT : LAND_LIGHT)[f]);
    }

    // The terminator and dimming fields are sampled in unrotated local space. The edge
    // coincides exactly on adjacent faces, independent of camera motion and FOV.
    void occlusion(OrbitBatch out, Frame frame, boolean full) {
        int n = full ? 26 : 14;
        for (int f=0;f<3;f++) if (visible(f)) {
            for (int j=0; j<=n; j++) for (int i=0; i<=n; i++) {
                double u = (double)i/n, v = (double)j/n;
                double x = f == 1 ? 1 : 2*u-1;
                double y = f == 2 ? 1 : 1-2*v;
                double z = f == 0 ? 1 : f == 1 ? 1-2*u : 2*v-1;
                double w = .060*sin(y*6 + z*4) + .024*cos(x*9 - y*12 + z*5);
                double front, dim;
                if (frame.stage() == CosmicOpeningTimeline.Stage.MOON_WRAP) {
                    front = frame.moonEclipse()*3.5 - 1.17 - x + w - (1-z)*.61;
                    dim = .81;
                } else if (frame.stage() == CosmicOpeningTimeline.Stage.EARTH_WRAP) {
                    front = frame.earthInfection()*2.05 - 1.17 + y + w - (1-z)*.45;
                    dim = .54;
                } else {
                    double dx = x - CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.x / CosmicOpeningTimeline.SUN_HALF;
                    double dy = y - CosmicOpeningTimeline.METEOR_IMPACT_LOCAL.y / CosmicOpeningTimeline.SUN_HALF;
                    double d = sqrt(dx*dx + dy*dy + (1-z)*(1-z));
                    front = 1.45*frame.sunEclipse() - d + 1.7*w;
                    dim = .68;
                }
                int color = ink(0x10091c,dim * min(1,max(0,front*7.8)));
                if (front < 0 && front > -.16) color = ink(0x9c2232,.5*(1+front/.16));
                surfaceColor[j*(n+1)+i] = color;
            }
            for (int j=0;j<n;j++) for (int i=0;i<n;i++) {
                int o = j*(n+1)+i;
                int a = surfaceColor[o], b = surfaceColor[o+n+1], c = surfaceColor[o+n+2], d = surfaceColor[o+1];
                if (((a|b|c|d) >>> 24) == 0) continue;
                double u=(double)i/n,v=(double)j/n,du=1.0/n;
                out.vertex(point(f,u,v,1.001),0,0,27,a);
                out.vertex(point(f,u,v+du,1.001),0,1,27,b);
                out.vertex(point(f,u+du,v+du,1.001),1,1,27,c);
                out.vertex(point(f,u+du,v,1.001),1,0,27,d);
            }
        }
    }
    private static final int[] surfaceColor = new int[27*27];

    void clouds(OrbitBatch out, Frame frame, boolean full) {
        int n = full ? 15 : 8;
        for (int f=0; f<3; f++) if (visible(f)) {
            int color = ink(LAND_LIGHT[f],f == 0 ? .88 : .78);
            for (int j=0;j<n;j++) for (int i=0;i<n;i++) {
                cloudVertex(out,f,i,j,n,frame,color);
                cloudVertex(out,f,i,j+1,n,frame,color);
                cloudVertex(out,f,i+1,j+1,n,frame,color);
                cloudVertex(out,f,i+1,j,n,frame,color);
            }
        }
    }

    private void cloudVertex(OrbitBatch out,int f,int i,int j,int n,Frame frame,int color) {
        double u=(double)i/n, v=(double)j/n;
        double dx=u-.41,dy=v-.16;
        double w=16*u*v*(1-u)*(1-v);
        double shear=frame.earthWrap() * w / (.28+dx*dx+dy*dy);
        double movedU=u + w*.032*sin(3*v+frame.timeSec()*1.65) - shear*dy*.22;
        double movedV=v + w*.018*cos(3*u+frame.timeSec()) + shear*dx*.28;
        double height=1.024+.014*w*frame.earthWrap();
        out.vertex(point(f,u,v,height), max(0,min(1,movedU)),max(0,min(1,movedV)),22+f,color);
    }
}
