package com.codex.blacklight.client.renderer;

import com.codex.blacklight.network.RagdollImpactPayload.BladeSpan;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** A finite, curved cutting ribbon. The closest patch gives its local side;
 * coverage is checked separately, so extrapolated side signs never authorize a sever. */
final class SweptBladeSurface {
    private record Patch(Vec3 a,Vec3 b,Vec3 c,Vec3 normal,Vec3 low,Vec3 high,int order) {}
    private final List<Patch> patches=new ArrayList<>();
    private final Node tree;
    SweptBladeSurface(List<BladeSpan> path){
        Vec3 previous=null;
        for(int i=1;i<path.size();i++){
            var a=path.get(i-1);var b=path.get(i);
            if(a.points().size()!=b.points().size())continue;
            for(int j=1;j<a.points().size();j++){
                previous=add(a.points().get(j-1),a.points().get(j),b.points().get(j),previous);
                previous=add(a.points().get(j-1),b.points().get(j),b.points().get(j-1),previous);
            }
        }
        var array=patches.toArray(Patch[]::new);tree=array.length==0?null:new Node(array,0,array.length);
    }
    private Vec3 add(Vec3 a,Vec3 b,Vec3 c,Vec3 previous){
        var cross=b.subtract(a).cross(c.subtract(a));double length=cross.length();if(length<1e-7)return previous;
        var normal=cross.scale(1/length);if(previous!=null&&normal.dot(previous)<0)normal=normal.scale(-1);
        patches.add(new Patch(a,b,c,normal,min(a,min(b,c)),max(a,max(b,c)),patches.size()));return normal;
    }
    boolean empty(){return patches.isEmpty();}
    List<Vec3[]> triangles(){return patches.stream().map(p->new Vec3[]{p.a,p.b,p.c}).toList();}
    boolean overlaps(Vec3 low,Vec3 high,double padding){return tree!=null&&tree.overlaps(low,high,padding);}
    // Both query paths consume this value immediately and make no nested queries.
    // No geometry, position object or world is retained between samples.
    private static final ThreadLocal<Nearest> QUERY=ThreadLocal.withInitial(Nearest::new);
    private Nearest sample(Vec3 p){
        var nearest=QUERY.get();
        nearest.reset();
        if(tree!=null)tree.find(p,nearest);
        return nearest;
    }
    private static Vec3 min(Vec3 a,Vec3 b){return new Vec3(Math.min(a.x,b.x),Math.min(a.y,b.y),Math.min(a.z,b.z));}
    private static Vec3 max(Vec3 a,Vec3 b){return new Vec3(Math.max(a.x,b.x),Math.max(a.y,b.y),Math.max(a.z,b.z));}
    private static double coordinate(Vec3 p,int axis){return axis==0?p.x:axis==1?p.y:p.z;}
    // A query can visit many patches. Keep trial coordinates on this query,
    // never on the shared surface. Equal-distance candidates retain stroke order.
    private static final class Nearest {
        private static final Vec3 UP=new Vec3(0,1,0);
        double distance;
        int order;
        double x,y,z;
        double nearestX,nearestY,nearestZ;
        Vec3 normal;
        void reset(){
            distance=Double.POSITIVE_INFINITY;
            order=Integer.MAX_VALUE;
            nearestX=nearestY=nearestZ=0;
            normal=UP;
        }
        void set(double x,double y,double z){this.x=x;this.y=y;this.z=z;}
        void consider(Vec3 p,Patch patch){
            closest(p,patch.a,patch.b,patch.c,this);
            double dx=p.x-x,dy=p.y-y,dz=p.z-z;
            double d=dx*dx+dy*dy+dz*dz;
            if(d<distance-1e-12||Math.abs(d-distance)<=1e-12&&patch.order<order){
                distance=d;
                nearestX=x;nearestY=y;nearestZ=z;
                normal=patch.normal;
                order=patch.order;
            }
        }
        double signed(Vec3 p){
            return (p.x-nearestX)*normal.x+(p.y-nearestY)*normal.y+(p.z-nearestZ)*normal.z;
        }
    }
    /** Curved blade profiles add patches, not an unbounded scan per skin vertex. */
    private static final class Node {
        final Vec3 low,high;final Patch[] patches;final int from,to;final Node left,right;
        Node(Patch[] patches,int from,int to){
            this.patches=patches;this.from=from;this.to=to;
            Vec3 lo=patches[from].low,hi=patches[from].high;for(int i=from+1;i<to;i++){lo=min(lo,patches[i].low);hi=max(hi,patches[i].high);}low=lo;high=hi;
            if(to-from<=8){left=right=null;return;}
            var size=high.subtract(low);int axis=size.x>=size.y&&size.x>=size.z?0:size.y>=size.z?1:2;
            Arrays.sort(patches,from,to,Comparator.comparingDouble(p->coordinate(p.low,axis)+coordinate(p.high,axis)));
            int mid=(from+to)/2;left=new Node(patches,from,mid);right=new Node(patches,mid,to);
        }
        double gap(Vec3 p){double x=Math.max(low.x-p.x,Math.max(0,p.x-high.x)),y=Math.max(low.y-p.y,Math.max(0,p.y-high.y)),z=Math.max(low.z-p.z,Math.max(0,p.z-high.z));return x*x+y*y+z*z;}
        boolean overlaps(Vec3 lo,Vec3 hi,double padding){
            if(high.x+padding<lo.x||low.x-padding>hi.x||high.y+padding<lo.y||low.y-padding>hi.y||high.z+padding<lo.z||low.z-padding>hi.z)return false;
            if(left!=null)return left.overlaps(lo,hi,padding)||right.overlaps(lo,hi,padding);
            for(int i=from;i<to;i++){var p=patches[i];if(p.high.x+padding>=lo.x&&p.low.x-padding<=hi.x
                    &&p.high.y+padding>=lo.y&&p.low.y-padding<=hi.y&&p.high.z+padding>=lo.z&&p.low.z-padding<=hi.z)return true;}
            return false;
        }
        void find(Vec3 p,Nearest best){
            if(gap(p)>best.distance+1e-12)return;
            if(left!=null){if(left.gap(p)<=right.gap(p)){left.find(p,best);right.find(p,best);}else{right.find(p,best);left.find(p,best);}return;}
            for(int i=from;i<to;i++)best.consider(p,patches[i]);
        }
    }
    double distance(Vec3 p){return sample(p).signed(p);}
    Vec3 normal(Vec3 p){return sample(p).normal;}
    double gap(Vec3 p){
        var best=sample(p);
        return best.order==Integer.MAX_VALUE?p.distanceTo(Vec3.ZERO):Math.sqrt(best.distance);
    }
    Vec3 project(Vec3 p){
        // Follow the local zero field, not the nearest finite edge. Otherwise a hole
        // in the ribbon could be silently collapsed to its rim and declared cut.
        for(int i=0;i<12;i++){var sample=sample(p);double d=sample.signed(p);if(Math.abs(d)<1e-6)break;p=p.subtract(sample.normal.scale(d));}
        return p;
    }
    boolean covers(Vec3 p){return !empty()&&sample(p).distance<=.045*.045;}
    boolean covers(Vec3 a,Vec3 b){
        int steps=Math.max(1,(int)Math.ceil(a.distanceTo(b)/.04));
        for(int i=0;i<=steps;i++)if(!covers(a.lerp(b,i/(double)steps)))return false;
        return true;
    }
    /** Closest point on a triangle, including edges and corners (not its infinite plane). */
    static Vec3 closest(Vec3 p,Vec3 a,Vec3 b,Vec3 c){
        var trial=QUERY.get();
        closest(p,a,b,c,trial);
        return new Vec3(trial.x,trial.y,trial.z);
    }

    /** Keep the same dot products, region tests and order of additions as the
     * vector form. Even one rounding change near a crease can flip a seam. */
    private static void closest(Vec3 p,Vec3 a,Vec3 b,Vec3 c,Nearest out){
        double ux=b.x-a.x,uy=b.y-a.y,uz=b.z-a.z;
        double vx=c.x-a.x,vy=c.y-a.y,vz=c.z-a.z;
        double ax=p.x-a.x,ay=p.y-a.y,az=p.z-a.z;
        double d1=ux*ax+uy*ay+uz*az,d2=vx*ax+vy*ay+vz*az;
        if(d1<=0&&d2<=0){out.set(a.x,a.y,a.z);return;}
        double bx=p.x-b.x,by=p.y-b.y,bz=p.z-b.z;
        double d3=ux*bx+uy*by+uz*bz,d4=vx*bx+vy*by+vz*bz;
        if(d3>=0&&d4<=d3){out.set(b.x,b.y,b.z);return;}
        double vc=d1*d4-d3*d2;
        if(vc<=0&&d1>=0&&d3<=0){
            double t=d1/(d1-d3);
            out.set(a.x+ux*t,a.y+uy*t,a.z+uz*t);
            return;
        }
        double cx=p.x-c.x,cy=p.y-c.y,cz=p.z-c.z;
        double d5=ux*cx+uy*cy+uz*cz,d6=vx*cx+vy*cy+vz*cz;
        if(d6>=0&&d5<=d6){out.set(c.x,c.y,c.z);return;}
        double vb=d5*d2-d1*d6;
        if(vb<=0&&d2>=0&&d6<=0){
            double t=d2/(d2-d6);
            out.set(a.x+vx*t,a.y+vy*t,a.z+vz*t);
            return;
        }
        double va=d3*d6-d5*d4;
        if(va<=0&&d4-d3>=0&&d5-d6>=0){
            double t=(d4-d3)/(d4-d3+d5-d6);
            out.set(b.x+(c.x-b.x)*t,b.y+(c.y-b.y)*t,b.z+(c.z-b.z)*t);
            return;
        }
        double sum=va+vb+vc;
        if(Math.abs(sum)<1e-20){out.set(a.x,a.y,a.z);return;}
        double u=vb/sum,v=vc/sum;
        out.set(a.x+ux*u+vx*v,a.y+uy*u+vy*v,a.z+uz*u+vz*v);
    }
}
