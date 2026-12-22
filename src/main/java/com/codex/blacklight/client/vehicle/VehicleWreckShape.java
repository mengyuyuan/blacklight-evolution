package com.codex.blacklight.client.vehicle;

import java.util.Arrays;
import java.util.BitSet;
import net.minecraft.world.phys.Vec3;

/** Mesh-local centre, inverse principal moments per unit mass and a bounded support cloud.
 * Built once on fragmentation. No per-frame walks of rendered child cubes. */
public final class VehicleWreckShape {
    public final Vec3 center, inverseInertia;
    public final double radius;
    final double[] samples;
    // Keep a flat local array for one exact downward support query per substep.
    // A narrow barrel or antenna can fall between the coarse angular samples.
    final float[] vertices;
    // Local centre and half extents for each posed cube. The camera must
    // still see through openings (e.g. between a hatch and the gun barrel).
    private final float[] boxes;
    public int pointCount(){return samples.length/3;}

    private VehicleWreckShape(Vec3 center,Vec3 inverseInertia,double radius,double[] samples,float[] vertices){
        this.center=center;this.inverseInertia=inverseInertia;this.radius=radius;this.samples=samples;this.vertices=vertices;
        boxes=new float[vertices.length/4];
        for(int i=0,j=0;i<vertices.length;i+=24,j+=6)for(int axis=0;axis<3;axis++){
            float min=vertices[i+axis],max=min;
            for(int k=i+axis+3;k<i+24;k+=3){
                min=Math.min(min,vertices[k]);max=Math.max(max,vertices[k]);
            }
            boxes[j+axis]=(min+max)*.5f;
            boxes[j+axis+3]=(max-min)*.5f;
        }
    }

    /** Minimum box expansion that intersects the local camera-to-player
     * segment. Test its three coordinate axes and the three cross axes.
     * A point camera (first person) needs only the first three. */
    double clearance(Vec3 a,Vec3 b,double limit){
        double dx=(b.x-a.x)*.5,dy=(b.y-a.y)*.5,dz=(b.z-a.z)*.5;
        double sx=Math.abs(dx),sy=Math.abs(dy),sz=Math.abs(dz);
        double best=limit;
        for(int j=0;j<boxes.length;j+=6){
            double x=a.x+dx-boxes[j],rx=boxes[j+3];
            double d=Math.abs(x)-sx-rx;
            if(d>=best)continue;
            double y=a.y+dy-boxes[j+1],ry=boxes[j+4];
            d=Math.max(d,Math.abs(y)-sy-ry);
            if(d>=best)continue;
            double z=a.z+dz-boxes[j+2],rz=boxes[j+5];
            d=Math.max(d,Math.abs(z)-sz-rz);
            if(d>=best)continue;
            if(sx+sy>0)d=Math.max(d,(Math.abs(x*dy-y*dx)-rx*sy-ry*sx)/(sx+sy));
            if(sy+sz>0)d=Math.max(d,(Math.abs(y*dz-z*dy)-ry*sz-rz*sy)/(sy+sz));
            if(sz+sx>0)d=Math.max(d,(Math.abs(z*dx-x*dz)-rz*sx-rx*sz)/(sz+sx));
            if(d<=0)return 0;
            best=Math.min(best,d);
        }
        return best;
    }

    public static final class Builder {
        // Keep the model walk linear in memory. A tank has nearly 6,000 corner
        // samples; do not allocate several intermediate Vec3 objects for each one.
        private double[] corners=new double[192];
        private double mx,my,mz,mass;
        private int used;
        public int cubes(){return used/24;}
        public void box(Vec3 lo,Vec3 hi){
            double v=(hi.x-lo.x)*(hi.y-lo.y)*(hi.z-lo.z);
            for(int i=0;i<8;i++)point((i&1)==0?lo.x:hi.x,(i&2)==0?lo.y:hi.y,(i&4)==0?lo.z:hi.z,v);
        }
        /** Add the eight corners in model coordinates, using cube volume as a proxy for mass. */
        public void point(double x,double y,double z,double volume){
            if(!Double.isFinite(x*x+y*y+z*z)||!Double.isFinite(volume))throw new IllegalArgumentException("nonfinite model");
            if(used==corners.length)corners=Arrays.copyOf(corners,used*2);
            double m=Math.max(.00001,volume);
            mx+=x*m;my+=y*m;mz+=z*m;mass+=m;
            corners[used++]=x;corners[used++]=y;corners[used++]=z;
        }
        public VehicleWreckShape build(){
            if(used==0||used%24!=0)throw new IllegalStateException("empty or incomplete collision mesh");
            Vec3 center=new Vec3(mx,my,mz).scale(1/mass);
            double rx=0,ry=0,rz=0,radius=0;
            var local=new float[used];
            for(int i=0;i<used;i+=3){
                double x=corners[i]-center.x,y=corners[i+1]-center.y,z=corners[i+2]-center.z;
                rx=Math.max(rx,Math.abs(x));ry=Math.max(ry,Math.abs(y));rz=Math.max(rz,Math.abs(z));
                radius=Math.max(radius,x*x+y*y+z*z);
                local[i]=(float)x;local[i+1]=(float)y;local[i+2]=(float)z;
            }
            // Limits for very thin plates and rotor vanes avoid unbounded angular response.
            var inertia=new Vec3(3/Math.max(.12,ry*ry+rz*rz),3/Math.max(.12,rx*rx+rz*rz),3/Math.max(.12,rx*rx+ry*ry));
            var extreme=new BitSet(used/3);
            for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++)for(int z=-2;z<=2;z++){
                if(Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))!=2)continue;
                double max=-Double.MAX_VALUE;
                int index=0;
                for(int i=0;i<used;i+=3){
                    double value=(corners[i]-center.x)*x+(corners[i+1]-center.y)*y+(corners[i+2]-center.z)*z;
                    if(value>max){max=value;index=i;}
                }
                extreme.set(index/3);
            }
            var points=new double[extreme.cardinality()*3];
            int j=0;
            for(int i=extreme.nextSetBit(0);i>=0;i=extreme.nextSetBit(i+1)){
                points[j++]=corners[i*3]-center.x;
                points[j++]=corners[i*3+1]-center.y;
                points[j++]=corners[i*3+2]-center.z;
            }
            return new VehicleWreckShape(center,inertia,Math.sqrt(radius),points,local);
        }
    }
}
