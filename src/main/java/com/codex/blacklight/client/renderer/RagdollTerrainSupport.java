package com.codex.blacklight.client.renderer;

import java.util.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Support under the actual skin footprint, including a slab touched only by an edge. */
final class RagdollTerrainSupport {
    /** A downward probe that starts inside a wall reports UP too. That is not support;
     * the connected-skin pass must clear the overlap without climbing the column. */
    static boolean topSurface(net.minecraft.world.phys.BlockHitResult hit) {
        return !hit.isInside() && hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK
                && hit.getDirection()==net.minecraft.core.Direction.UP;
    }

    /** Clear a shallow side contact before interpreting the block as support.
     * Lifting first turns a toe barely across a slab edge into a whole-body hop. */
    static Vec3 settle(List<Vec3> quads,List<AABB> terrain){
        try(var points=RagdollPoints.of(quads)) { return settle(points,terrain); }
    }

    static Vec3 settle(RagdollPoints skin,List<AABB> terrain){
        if (skin.end==0 || terrain.isEmpty()) return Vec3.ZERO;
        terrain=mergeTiles(terrain);
        var shift=correction(skin,terrain);
        return shift.add(0,lift(skin,terrain,shift),0);
    }
    private static List<AABB> mergeTiles(List<AABB> terrain){
        if (terrain.size()<2) return terrain;
        var merged=new ArrayList<>(terrain);
        // Internal faces between adjacent floor/slab tiles are not exits. Keep
        // nonrectangular unions separate so empty corners remain empty.
        boolean changed;
        do{
            changed=false;
            outer:for(int i=0;i<merged.size();i++)for(int j=i+1;j<merged.size();j++){
                var a=merged.get(i);var b=merged.get(j);
                boolean x=a.minY==b.minY&&a.maxY==b.maxY&&a.minZ==b.minZ&&a.maxZ==b.maxZ&&a.minX<=b.maxX&&b.minX<=a.maxX;
                boolean z=a.minY==b.minY&&a.maxY==b.maxY&&a.minX==b.minX&&a.maxX==b.maxX&&a.minZ<=b.maxZ&&b.minZ<=a.maxZ;
                if(x||z){merged.set(i,a.minmax(b));merged.remove(j);changed=true;break outer;}
            }
        }while(changed);
        return merged;
    }
    /** Joint projection can put connected skin through a wall even when each
     * individual movement was collision-clipped. Move the intact component by
     * its shortest escape, rather than lifting a sideways contact onto the wall. */
    static Vec3 correction(List<Vec3> quads,List<AABB> terrain){
        try(var points=RagdollPoints.of(quads)) { return correction(points,terrain); }
    }

    private static Vec3 correction(RagdollPoints quads,List<AABB> terrain){
        if(quads.end==0||terrain.isEmpty())return Vec3.ZERO;
        Vec3 shift=Vec3.ZERO;
        for(int iteration=0;iteration<6;iteration++){
            double minX=quads.minX+shift.x,minY=quads.minY+shift.y,minZ=quads.minZ+shift.z;
            double maxX=quads.maxX+shift.x,maxY=quads.maxY+shift.y,maxZ=quads.maxZ+shift.z;
            boolean grounded=grounded(quads,terrain,minY,shift);
            Vec3 escape=null;
            for(var box:terrain){
                if(maxX<=box.minX||minX>=box.maxX||maxY<=box.minY||minY>=box.maxY||maxZ<=box.minZ||minZ>=box.maxZ||!intersects(quads,box,shift))continue;
                Vec3 candidate=null,side=null;
                for(var v:escapes(quads,box,shift)){
                    if(candidate==null||v.lengthSqr()<candidate.lengthSqr())candidate=v;
                    if(v.y==0&&shift.add(v).lengthSqr()<=.75*.75&&(side==null||v.lengthSqr()<side.lengthSqr()))side=v;
                }
                // When skin already rests on a lower floor, keep that support
                // while clearing a higher step. The shortest 3D escape can be
                // an upward hop even though a bounded sideways exit is clear.
                if(grounded&&box.maxY>minY+.025&&side!=null)candidate=side;
                if(candidate==null)continue;
                if(escape==null||candidate.lengthSqr()<escape.lengthSqr())escape=candidate;
            }
            if(escape==null)break;
            // Bounded per projection: malformed or trapped large rigs must not
            // teleport across the world while trying to clear an enclosure.
            if(shift.add(escape).lengthSqr()>.75*.75)break;
            shift=shift.add(escape);
        }
        return shift;
    }
    private static boolean grounded(RagdollPoints skin,List<AABB> terrain,double bottom,Vec3 shift){
        var xyz=skin.xyz;
        for(var box:terrain)if(Math.abs(box.maxY-bottom)<.025){
            for(int i=0;i<skin.end;i+=3){
                if(xyz[i+1]+shift.y>=bottom+.001)continue;
                double x=xyz[i]+shift.x,z=xyz[i+2]+shift.z;
                if(x>=box.minX&&x<=box.maxX&&z>=box.minZ&&z<=box.maxZ)return true;
            }
        }
        return false;
    }

    // Keep only primitive coordinates, never a reference to a mesh or world.
    private static final ThreadLocal<Polygon> SCRATCH=ThreadLocal.withInitial(Polygon::new);
    static final class Polygon {
        private double[] xyz=new double[3*4*64], work=new double[3*4*64];
        private int end;

        void load(RagdollPoints skin,int start,Vec3 shift) {
            end=12;
            if(shift==Vec3.ZERO) {
                System.arraycopy(skin.xyz,start,xyz,0,12);
                return;
            }
            for(int d=0;d<12;d+=3) {
                xyz[d]=skin.xyz[start+d]+shift.x;
                xyz[d+1]=skin.xyz[start+d+1]+shift.y;
                xyz[d+2]=skin.xyz[start+d+2]+shift.z;
            }
        }

        private void load(List<Vec3> skin,int start,int size) {
            if (size>xyz.length/6) {
                xyz=new double[size*6];
                work=new double[size*6];
            }
            for(int i=0;i<size;i++){
                var p=skin.get(start+i);
                xyz[3*i]=p.x;
                xyz[3*i+1]=p.y;
                xyz[3*i+2]=p.z;
            }
            end=3*size;
        }

        void interval(int axis,double low,double high) {
            if (end==0) return;
            double lo=xyz[axis],hi=lo;
            for (int i=axis+3;i<end;i+=3) {
                lo=Math.min(lo,xyz[i]);
                hi=Math.max(hi,xyz[i]);
            }
            if(hi<low || lo>high) { end=0; return; }
            if(lo<low)clip(axis,low,true);
            if(hi>high && end>0)clip(axis,high,false);
        }

        private void clip(int axis,double edge,boolean lower) {
            int at=0,prev=end-3;
            double da=xyz[prev+axis]-edge;
            boolean inside=lower?da>=0:da<=0;
            for(int i=0;i<end;i+=3) {
                double db=xyz[i+axis]-edge;
                boolean keep=lower?db>=0:db<=0;
                if(keep!=inside) {
                    double t=da/(da-db);
                    for(int d=0;d<3;d++) {
                        double a=xyz[prev+d];
                        work[at++]=a+t*(xyz[i+d]-a);
                    }
                }
                if(keep) {
                    work[at++]=xyz[i];
                    work[at++]=xyz[i+1];
                    work[at++]=xyz[i+2];
                }
                prev=i;
                da=db;
                inside=keep;
            }
            double[] swap=work;
            work=xyz;
            xyz=swap;
            end=at;
        }

        boolean overlapsY(double floor,double ceiling) {
            boolean above=false, below=false;
            for(int i=1;i<end;i+=3) {
                above|=xyz[i]>=floor;
                below|=xyz[i]<ceiling;
            }
            return above && below;
        }
        int size(){return end/3;}
        double coordinate(int i,int axis){return xyz[3*i+axis];}
    }

    private static List<Vec3> escapes(RagdollPoints quads,AABB box,Vec3 shift){
        var face=SCRATCH.get();
        var result=new ArrayList<Vec3>(6);
        double[] lower={box.minX,box.minY,box.minZ},upper={box.maxX,box.maxY,box.maxZ};
        for(int axis=0;axis<3;axis++){
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(int i=0;i+11<quads.end;i+=12){
                face.load(quads,i,shift);
                // Only skin in the block's perpendicular footprint limits this
                // escape. A raised foot beyond a slab must not prevent a thigh
                // beside its edge from moving sideways by a few centimeters.
                for(int other=0;other<3;other++)if(other!=axis){
                    face.interval(other,lower[other]+.00001,upper[other]-.00001);
                    if(face.end==0)break;
                }
                for(int j=axis;j<face.end;j+=3){
                    min=Math.min(min,face.xyz[j]);
                    max=Math.max(max,face.xyz[j]);
                }
            }
            if(!Double.isFinite(min))continue;
            double positive=upper[axis]+.001-min,negative=lower[axis]-.001-max;
            result.add(axis==0?new Vec3(positive,0,0):axis==1?new Vec3(0,positive,0):new Vec3(0,0,positive));
            result.add(axis==0?new Vec3(negative,0,0):axis==1?new Vec3(0,negative,0):new Vec3(0,0,negative));
        }
        return result;
    }
    private static boolean intersects(RagdollPoints quads,AABB box,Vec3 shift){
        var face=SCRATCH.get();
        for(int i=0;i+11<quads.end;i+=12){
            face.load(quads,i,shift);
            face.interval(0,box.minX+.00001,box.maxX-.00001);
            face.interval(1,box.minY+.00001,box.maxY-.00001);
            face.interval(2,box.minZ+.00001,box.maxZ-.00001);
            if(face.end!=0)return true;
        }
        return false;
    }
    static double lift(List<Vec3> quads,List<AABB> terrain){
        if(terrain.isEmpty())return 0;
        try(var points=RagdollPoints.of(quads)){return lift(points,terrain,Vec3.ZERO);}
    }
    private static double lift(RagdollPoints quads,List<AABB> terrain,Vec3 shift){
        var face=SCRATCH.get();
        double top=quads.maxY+shift.y,lift=0;
        for(var box:terrain){
            // A wall/ceiling above the skin is not a floor onto which the body can teleport.
            if(box.maxY>top+.12)continue;
            for(int i=0;i+11<quads.end;i+=12){
                face.load(quads,i,shift);
                if(!face.overlapsY(box.minY,box.maxY))continue;
                face.interval(0,box.minX,box.maxX);
                face.interval(2,box.minZ,box.maxZ);
                for(int j=1;j<face.end;j+=3)lift=Math.max(lift,box.maxY+.001-face.xyz[j]);
            }
        }
        return Double.isFinite(lift)?lift:0;
    }
    /** Signed displacement to the first top surface touched by the projected skin. */
    static double rest(List<Vec3> skin,List<AABB> terrain,double bottom){
        var face=SCRATCH.get();
        double best=Double.NEGATIVE_INFINITY;
        for(var box:mergeTiles(terrain)){
            if(box.maxY>bottom+1.02 || box.maxY<bottom-3)continue;
            for(int i=0;i+3<skin.size();i+=4){
                face.load(skin,i,4);
                face.interval(0,box.minX+.00001,box.maxX-.00001);
                face.interval(2,box.minZ+.00001,box.maxZ-.00001);
                for(int j=1;j<face.end;j+=3)best=Math.max(best,box.maxY-face.xyz[j]);
            }
        }
        return Double.isFinite(best)?best:0;
    }
    static List<Vec3> clip(List<Vec3> face,int axis,double plane,boolean lower){
        if(face.isEmpty())return face;
        var poly=face.size()<=128 ? SCRATCH.get() : new Polygon();
        poly.load(face,0,face.size());
        var before=poly.xyz;
        poly.interval(axis,lower?plane:Double.NEGATIVE_INFINITY,lower?Double.POSITIVE_INFINITY:plane);
        if(poly.size()==0)return List.of();
        if(before==poly.xyz)return face;
        var out=new ArrayList<Vec3>(poly.size());
        for(int i=0;i<poly.size();i++){
            out.add(new Vec3(poly.coordinate(i,0),poly.coordinate(i,1),poly.coordinate(i,2)));
        }
        return out;
    }

    private RagdollTerrainSupport(){}
}
