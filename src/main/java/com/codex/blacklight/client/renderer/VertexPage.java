package com.codex.blacklight.client.renderer;

import java.util.ArrayDeque;
import java.util.Arrays;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Transient capture of one material. The immutable world-space vertices used
 * by cut workers never point back into this storage. A nested entity render
 * gets a separate lease, and closing it drops all owner and bone references.
 */
final class VertexPage {
    private static final ThreadLocal<ArrayDeque<VertexPage>> AVAILABLE=ThreadLocal.withInitial(ArrayDeque::new);
    private Object[] owners;
    private float[] attributes;
    private int[] data;

    private VertexPage(){this(256);}
    private VertexPage(int capacity){
        owners=new Object[capacity];
        attributes=new float[capacity*8];
        data=new int[capacity*3];
    }
    private int count;
    private boolean bound,unbound;
    private double[] projected;
    private final java.util.BitSet removed=new java.util.BitSet(), selected=new java.util.BitSet();

    static VertexPage acquire() {
        var page=AVAILABLE.get().pollFirst();
        return page==null ? new VertexPage() : page;
    }

    void release() {
        clear();
        if (owners.length<=8192 && AVAILABLE.get().size()<6) AVAILABLE.get().addFirst(this);
    }

    void clear() {
        Arrays.fill(owners,0,count,null);
        count=0;
        removed.clear();
        selected.clear();
        bound=unbound=false;
    }

    int size() { return count; }
    boolean bound() { return bound; }
    boolean unbound() { return unbound; }
    Object owner(int i) { return owners[i]; }

    void add(Object key,float x,float y,float z,float nx,float ny,float nz,
             float u,float v,int color,int overlay,int light) {
        if (count==owners.length) {
            int next=count*2;
            owners=Arrays.copyOf(owners,next);
            attributes=Arrays.copyOf(attributes,next*8);
            data=Arrays.copyOf(data,next*3);
        }
        owners[count]=key;
        if (key!=null) bound=true; else unbound=true;
        int p=count*8, q=count*3;
        attributes[p]=x;attributes[p+1]=y;attributes[p+2]=z;
        attributes[p+3]=nx;attributes[p+4]=ny;attributes[p+5]=nz;
        attributes[p+6]=u;attributes[p+7]=v;
        data[q]=color;data[q+1]=overlay;data[q+2]=light;
        count++;
    }

    // A living wound follows the same joint for many frames. Keep the original
    // skin packed until a face actually intersects the wound. Only a successful
    // cut may take a face out of the original material stream.
    boolean prepareLive(Matrix4f inverse,Vec3 origin,boolean bones,Vector3f tmp) {
        if((count&3)!=0)return false;
        if(projected==null || projected.length<3*count)projected=new double[owners.length*3];
        removed.clear();
        selected.clear();
        for(int i=0,p=0,a=0;i<count;i++,p+=3,a+=8){
            if(bones&&owners[i]==null)return false; // mixed unbound layers use the full replay
            inverse.transformPosition(tmp.set(attributes[a],attributes[a+1],attributes[a+2]));
            double x=tmp.x+origin.x, y=tmp.y+origin.y, z=tmp.z+origin.z;
            double dx=x-origin.x,dy=y-origin.y,dz=z-origin.z;
            if(!Double.isFinite(x*x+y*y+z*z)||dx*dx+dy*dy+dz*dz>256*256)return false;
            projected[p]=x;
            projected[p+1]=y;
            projected[p+2]=z;
        }
        return true;
    }

    double faceDistance(int i,Vec3 at) {
        int p=i*3;
        double dx=gap(p,at.x),dy=gap(p+1,at.y),dz=gap(p+2,at.z);
        return dx*dx+dy*dy+dz*dz;
    }

    private double gap(int p,double value) {
        return CombatSurfaceWounds.gap(value,projected[p],projected[p+3],projected[p+6],projected[p+9]);
    }

    int remaining(){return count-4*removed.cardinality();}
    boolean removed(int i){return removed.get(i>>2);}
    void beginSelection(){selected.clear();}
    void select(int i){selected.set(i>>2);}
    void commit(){removed.or(selected);}

    void drawLive(RenderType type,net.minecraft.client.renderer.MultiBufferSource output,Matrix4f matrix,
                  Matrix3f toLocal,Matrix3f normals,Vec3 origin,Vector3f point,Vector3f normal) {
        int left=remaining();
        if(left==0)return;
        var out=output.getBuffer(type);
        try(var batch=RagdollSurface.begin(type,out,left)){
            int last=-1,packed=0;
            for(int i=0;i<count;i+=4){
                if(removed(i))continue;
                for(int j=i;j<i+4;j++){
                    int p=j*3,a=j*8;
                    point.set((float)(projected[p]-origin.x),(float)(projected[p+1]-origin.y),(float)(projected[p+2]-origin.z));
                    matrix.transformPosition(point);
                    // Flat faces share a normal. Compare individual corners for
                    // smooth models and skin layers emitted by other renderers.
                    if(last<0 || Float.compare(attributes[a+3],attributes[last+3])!=0
                            || Float.compare(attributes[a+4],attributes[last+4])!=0
                            || Float.compare(attributes[a+5],attributes[last+5])!=0) {
                        last=a;
                        toLocal.transform(normal.set(attributes[a+3],attributes[a+4],attributes[a+5]));
                        RagdollSurface.unit(normal);
                        normals.transform(normal);
                        RagdollSurface.unit(normal);
                        if(batch!=null)packed=CrowdStream.packNormal(normal.x,normal.y,normal.z);
                    }
                    if(batch!=null)batch.packed(point.x,point.y,point.z,CrowdStream.abgr(data[p]),
                            attributes[a+6],attributes[a+7],data[p+1],data[p+2],packed);
                    else RagdollSurface.emit(attributes[a+6],attributes[a+7],out,null,point,normal,data[p],data[p+1],data[p+2]);
                }
            }
        }
    }

    /**
     * A physical body has its own cut mesh. Its latest native pose is only
     * needed for surface queries, so keep a packed, indexed view and project a
     * vertex on demand. Copy the material runs into body-owned storage before
     * the capture pages return to the pool. Never use this mutable view as a
     * fracture worker input.
     */
    static final class NativePose extends java.util.AbstractList<AdaptiveRagdoll.Vertex> {
        private VertexPage storage;
        private RenderType[] materials;
        private Matrix4f inverse;
        private Matrix3f normals;
        private Vec3 origin;
        private final Vector3f tmp=new Vector3f();

        void reset(int size,Matrix4f inverse,Matrix3f normals,Vec3 origin){
            if(storage==null || storage.owners.length<size){
                int capacity=Math.max(256,Integer.highestOneBit(Math.max(1,size-1))<<1);
                storage=new VertexPage(capacity);
                materials=new RenderType[capacity];
            }else{
                Arrays.fill(materials,0,storage.count,null);
                storage.clear();
            }
            // Frame transforms are private immutable snapshots of the entry pose.
            this.inverse=inverse;
            this.normals=normals;
            this.origin=origin;
        }

        boolean append(VertexPage src,RenderType type,boolean bones,java.util.Map<Object,Object> aliases,Object whole){
            int start=storage.count, end=start+src.count;
            if(end>materials.length)return false;
            Object last=null,owner=null;
            for(int i=0;i<src.count;i++){
                Object key=src.owners[i];
                if(bones && key==null)return false;
                int p=i*8;
                inverse.transformPosition(tmp.set(src.attributes[p],src.attributes[p+1],src.attributes[p+2]));
                double x=tmp.x+origin.x,y=tmp.y+origin.y,z=tmp.z+origin.z;
                double dx=x-origin.x,dy=y-origin.y,dz=z-origin.z;
                if(!Double.isFinite(x*x+y*y+z*z)||dx*dx+dy*dy+dz*dz>256*256)return false;
                if(i==0||key!=last) {
                    owner=aliases.getOrDefault(key,key);
                    last=key;
                }
                storage.owners[storage.count++]=owner==null?whole:owner;
            }
            System.arraycopy(src.attributes,0,storage.attributes,start*8,src.count*8);
            System.arraycopy(src.data,0,storage.data,start*3,src.count*3);
            Arrays.fill(materials,start,end,type);
            return true;
        }

        @Override public int size(){return storage==null?0:storage.count;}
        @Override public AdaptiveRagdoll.Vertex get(int index){
            java.util.Objects.checkIndex(index,size());
            return storage.project(materials[index],index,storage.owners[index],inverse,normals,origin,new Vector3f());
        }
    }

    AdaptiveRagdoll.Vertex original(RenderType type,int i) {
        int p=i*8;
        return vertex(type,i,owners[i],new Vec3(attributes[p],attributes[p+1],attributes[p+2]),
                new Vec3(attributes[p+3],attributes[p+4],attributes[p+5]));
    }

    AdaptiveRagdoll.Vertex project(RenderType type,int i,Object owner,Matrix4f inverse,
                                   Matrix3f normals,Vec3 origin,Vector3f v) {
        int p=i*8;
        inverse.transformPosition(v.set(attributes[p],attributes[p+1],attributes[p+2]));
        Vec3 point=new Vec3(v.x+origin.x,v.y+origin.y,v.z+origin.z);
        if(!Double.isFinite(point.lengthSqr()) || point.distanceToSqr(origin)>256*256) return null;
        normals.transform(v.set(attributes[p+3],attributes[p+4],attributes[p+5]));
        double x=v.x,y=v.y,z=v.z,mag=Math.sqrt(x*x+y*y+z*z);
        Vec3 normal=mag<1e-4?Vec3.ZERO:new Vec3(x/mag,y/mag,z/mag);
        return vertex(type,i,owner,point,normal);
    }

    private AdaptiveRagdoll.Vertex vertex(RenderType type,int i,Object owner,Vec3 p,Vec3 n) {
        int a=i*8,b=i*3;
        return new AdaptiveRagdoll.Vertex(owner,type,p,n,attributes[a+6],attributes[a+7],
                data[b],data[b+1],data[b+2]);
    }
}
