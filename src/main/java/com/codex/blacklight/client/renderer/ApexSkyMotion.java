package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Shared timing and coordinates for both sky paths. */
public final class ApexSkyMotion {
    public static final int CELL = 24;
    public static final double RANGE = 156;
    private ApexSkyMotion() {}

    public static float ramp(double a, double b, double v) {
        double t = Math.max(0, Math.min(1, (v-a)/(b-a)));
        return (float)(t*t*(3-2*t));
    }

    public static float pulse(float burst) {
        return ramp(.08,.33,burst)*(1-ramp(.33,.86,burst));
    }

    public static double mantle(double stage) {
        return ramp(2.03,3.0,stage);
    }

    public static double closure(double stage) {
        return ramp(4,5,stage);
    }

    public static double seed(int x, int z) {
        int h = x*0x1f1f1f1f ^ z*0x41c64e6d ^ 0x1118;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        h = (h ^ (h >>> 15)) * 0x846ca68b;
        return ((h ^ (h >>> 16)) & 0xffff)/65535.0;
    }

    /** Continuous across grid boundaries. Individual roots never translate with horizontal camera motion. */
    public static Vec3 anchor(int x, int z, Vec3 eye) {
        var p=anchor(x,z,eye,new Vector3d());
        return new Vec3(p.x,p.y,p.z);
    }

    static Vector3d anchor(int x, int z, Vec3 eye, Vector3d result) {
        double dx=(x+.14+.72*seed(x,z))*CELL - eye.x;
        double dz=(z+.14+.72*seed(z+15,x-7))*CELL - eye.z;
        double h=82+24*seed(z,x+5)-Math.max(-15,Math.min(13,(eye.y-80)*.56));
        return result.set(dx,h,dz);
    }

    public static double fade(double distance) {
        return (1-ramp(RANGE-29,RANGE,distance))*ramp(2,29,distance);
    }

    /** Only direction matters at sky depth. Discard the world's near and far clips. */
    public static org.joml.FrustumIntersection bounds(org.joml.Matrix4f projection, org.joml.Matrix4f view) {
        var sky = new org.joml.Matrix4f(projection).mul(view);
        sky.m02(0).m12(0).m22(0).m32(0);
        return new org.joml.FrustumIntersection(sky);
    }

    public static boolean inView(org.joml.FrustumIntersection bounds, Vec3 root) {
        return inView(bounds,root.x,root.y,root.z);
    }

    static boolean inView(org.joml.FrustumIntersection bounds,double x,double y,double z) {
        // Include 23 blocks of curvature, 19 of branching and the width of a full glint.
        return bounds.testAab((float)x-53, -27, (float)z-53,
                (float)x+53, (float)y+30, (float)z+53);
    }

    /** The tip lags the root. A secondary filament starts at the exact bend of its parent. */
    public static Vec3 spine(Vec3 root, double seed, double t, double seconds, double late) {
        var p=spine(new Vector3d(root.x,root.y,root.z),seed,t,seconds,late,new Vector3d());
        return new Vec3(p.x,p.y,p.z);
    }

    static Vector3d spine(Vector3d root, double seed, double t, double seconds, double late, Vector3d result) {
        double phase = seed*41.53;
        double lag = seconds*(.72+.38*seed) + phase - 3.45*t;
        double length = (.55 + .245*seed + late*.115)*root.y;
        // Keep curvature continuous. Large bends form first, broadening into a loose hook at the tip.
        double x = t*(8.7*Math.sin(phase+1.7*t)+5.3*Math.sin(lag)+5.2*Math.cos(phase+7.6*t));
        double z = t*(9.3*Math.cos(phase+2.6*t)+4.8*Math.cos(lag)+5.9*Math.sin(phase+7.6*t));
        double side = (1.7+.74*seed)*Math.sin(phase+11.2*t)*Math.sin(t*Math.PI);
        return result.set(root).add(x+side,-t*length+t*t*1.69*Math.sin(lag),z-.51*side);
    }

    public static double shadow(double dx, double dz, double phase) {
        double swept = dx*.85 - dz*.52 + Math.cos(.61*dz-.24*dx)*1.77 + 25 - 50*phase;
        return ramp(.05,.24,phase)*(1-ramp(.78,.96,phase))
                * (1-ramp(1.1,6.6,Math.abs(swept))) * (1-ramp(8.5,14,Math.hypot(dx,dz)));
    }
}
