package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.PrecisionWingPose;
import com.codex.blacklight.animation.SovereignWingMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.*;
import java.util.*;
import com.codex.blacklight.util.PackedGeometry;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Accepted neutral mesh with rigid outer fans and a body-fixed soft collar.
 * IO is shared once; per-draw work uses UV-safe LOD surfaces without per-vertex normalization. */
public final class PrecisionWingModel implements WingSurface {
    private record Mesh(int part,ResourceLocation color,ResourceLocation glow,float[] vertices,int[] indices,int[] emission){}
    private record LodMesh(int part,ResourceLocation color,ResourceLocation glow,float[] vertices,float[] weights,
                           int[] indices,int[] emission,int[] colorQuads,int[] glowQuads){}
    private final int[] packedNormals;
    private boolean normalsReady;

    /** Keep position references separate from the two UV channels. The final
     * repeated triangle corner is baked once, not rebuilt on every render. */
    static int[] quadCorners(float[] vertices,int[] faces,int channel){
        if(faces.length%3!=0)throw new IllegalArgumentException("Incomplete wing triangles");
        int[] result=new int[faces.length/3*16];
        for(int i=0,w=0;i<faces.length;i+=3){
            for(int k=0;k<4;k++){
                int id=faces[i+Math.min(k,2)],uv=id*10+channel;
                result[w++]=id*6;
                result[w++]=id;
                result[w++]=Float.floatToRawIntBits(vertices[uv]);
                result[w++]=Float.floatToRawIntBits(vertices[uv+1]);
            }
        }
        return result;
    }
    private record ClusterKey(int gx,int gy,int gz,int uvBucket){}
    private static final float LOD_STANDARD_CELL = 0.05F;
    private static final float LOD_SHADER_CELL = 0.07F;
    private static final class Loaded {
        static final List<Mesh> MESHES=read();
        static final List<LodMesh> LOD_STANDARD=decimateAll(MESHES,LOD_STANDARD_CELL);
        static final List<LodMesh> LOD_SHADER=decimateAll(MESHES,LOD_SHADER_CELL);
    }
    private final List<Mesh> meshes=Loaded.MESHES;
    private final Matrix4f[] parts={new Matrix4f(),new Matrix4f(),new Matrix4f()};
    private final List<float[]> prepared=new ArrayList<>();
    private final List<float[]> flightWeights=new ArrayList<>();
    private final List<float[]> lodStandardPrepared=new ArrayList<>();
    private final List<float[]> lodShaderPrepared=new ArrayList<>();
    private final Matrix4f lastBasePose=new Matrix4f();
    private boolean fullPreparedDirty;
    private boolean lastShaderActive;
    private float collarPin;
    private final Vector3f[][] tips=new Vector3f[2][4];
    private final Vector3f[][] edge=new Vector3f[2][];
    private final float[][] shadowBoxes=new float[3][];
    private final Matrix4f shadowPose=new Matrix4f();
    private final Matrix3f shadowNormal=new Matrix3f();

    public PrecisionWingModel(){
        float[] minX={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minY={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minZ={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] maxX={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxY={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxZ={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        for(var mesh:meshes){
            prepared.add(new float[mesh.vertices.length/10*6]);
            var weights=new float[mesh.vertices.length/10];
            int p=mesh.part;
            for(int v=0;v<weights.length;v++){
                float x=mesh.vertices[v*10],y=mesh.vertices[v*10+1],z=mesh.vertices[v*10+2];
                weights[v]=PrecisionWingPose.flightWeight(x,y,z);
                if(x<minX[p])minX[p]=x; if(x>maxX[p])maxX[p]=x;
                if(y<minY[p])minY[p]=y; if(y>maxY[p])maxY[p]=y;
                if(z<minZ[p])minZ[p]=z; if(z>maxZ[p])maxZ[p]=z;
            }
            flightWeights.add(weights);
        }
        for(var lod:Loaded.LOD_STANDARD)lodStandardPrepared.add(new float[lod.vertices.length/10*6]);
        for(var lod:Loaded.LOD_SHADER)lodShaderPrepared.add(new float[lod.vertices.length/10*6]);
        int longest=0;
        for(var view:lodStandardPrepared)longest=Math.max(longest,view.length/6);
        for(var view:lodShaderPrepared)longest=Math.max(longest,view.length/6);
        packedNormals=new int[longest];
        for(int p=0;p<3;p++)if(minX[p]<=maxX[p])shadowBoxes[p]=buildShadowBox(minX[p],minY[p],minZ[p],maxX[p],maxY[p],maxZ[p]);
        for(int side=0;side<2;side++){
            float sign=side==0?1:-1;
            // Traced on the actual front reference, then converted to this model's
            // skeleton space. These points move with the same rigid wing fan.
            float[][] pixels={{9,497},{62,603},{191,699},{310,633}};
            for(int i=0;i<4;i++)tips[side][i]=reference(pixels[i][0],pixels[i][1],sign);
            edge[side]=new Vector3f[]{reference(355,257,sign),reference(271,177,sign),reference(217,59,sign),reference(112,181,sign),reference(41,383,sign),reference(9,497,sign)};
        }
    }
    private static Vector3f reference(float x,float y,float side){return new Vector3f(side*(.84F-x/840*1.68F)*2.6F,(.71F-y/710*1.42F)*2.6F+1,.2F);}
    private static List<Mesh> read(){
        try {
            byte[] bytes = PackedGeometry.read(PrecisionWingModel.class.getResourceAsStream(
                    "/assets/blacklight/wing_models/precision_rigid.bin.gz"));
            var in = java.nio.ByteBuffer.wrap(bytes);
            if (in.getInt() != 0x50574731) throw new IOException("Unsupported precision wing format");
            int count = positive(in, 12), totalVertices = 0, totalIndices = 0;
            var result = new ArrayList<Mesh>();
            for (int s = 0; s < count; s++) {
                int part = in.getInt();
                if (part < 0 || part > 2) throw new IOException("Unknown precision wing group");
                // Export material names use DataOutput.writeUTF. Keep its modified UTF-8 contract.
                var names = new DataInputStream(new ByteArrayInputStream(bytes, in.position(), in.remaining()));
                var color = texture(names.readUTF());
                String glow = names.readUTF();
                in.position(bytes.length - names.available());
                var emissive = glow.isEmpty() ? null : texture(glow);
                int vertices = positive(in, 300_000), indices = positive(in, 600_000), emission = in.getInt();
                totalVertices += vertices;
                totalIndices += indices;
                if (totalVertices > 400_000 || totalIndices > 600_000 || indices % 3 != 0 || emission < 0
                        || emission > indices || emission % 3 != 0 || emission > 0 && emissive == null
                        || 40L * vertices + 4L * (indices + emission) > in.remaining())
                    throw new IOException("Precision wing topology budget exceeded");
                float[] values = new float[vertices * 10];
                in.asFloatBuffer().get(values);
                in.position(in.position() + values.length * Float.BYTES);
                for (float value : values) {
                    if (!Float.isFinite(value)) throw new IOException("Non-finite precision wing vertex");
                }
                int[] faces = indices(in, indices, vertices);
                int[] glowing = indices(in, emission, vertices);
                result.add(new Mesh(part, color, emissive, values, faces, glowing));
            }
            if (in.hasRemaining()) throw new IOException("Trailing precision wing data");
            return List.copyOf(result);
        } catch (IOException | IllegalArgumentException | java.nio.BufferUnderflowException ex) {
            throw new IllegalStateException("Could not load precision wings", ex);
        }
    }
    private static List<LodMesh> decimateAll(List<Mesh> source,float cellSize){
        var out=new ArrayList<LodMesh>(source.size());
        for(var m:source)out.add(decimateMesh(m,cellSize));
        return List.copyOf(out);
    }
    private static LodMesh decimateMesh(Mesh m,float cellSize){
        float inv=1F/cellSize;
        boolean splitUv=m.emission.length==0;
        int nv=m.vertices.length/10;
        var map=new HashMap<ClusterKey,Integer>(nv/4);
        int[] v2c=new int[nv];
        float[] sums=new float[Math.max(64,nv/2)*10];
        int[] counts=new int[Math.max(64,nv/2)];
        int clusterCount=0;
        for(int v=0;v<nv;v++){
            int s=v*10;
            float x=m.vertices[s],y=m.vertices[s+1],z=m.vertices[s+2];
            float u=m.vertices[s+6];
            int gx=(int)Math.floor(x*inv),gy=(int)Math.floor(y*inv),gz=(int)Math.floor(z*inv);
            int uvBucket=splitUv?(int)Math.floor(u*2F):0;
            var key=new ClusterKey(gx,gy,gz,uvBucket);
            Integer existing=map.get(key);
            int cid;
            if(existing==null){
                cid=clusterCount++;
                map.put(key,cid);
                if(cid>=counts.length){
                    counts=Arrays.copyOf(counts,counts.length*2);
                    sums=Arrays.copyOf(sums,sums.length*2);
                }
            }else{
                cid=existing;
            }
            v2c[v]=cid;
            counts[cid]++;
            int dst=cid*10;
            for(int k=0;k<10;k++)sums[dst+k]+=m.vertices[s+k];
        }
        float[] verts=new float[clusterCount*10];
        float[] weights=new float[clusterCount];
        for(int cid=0;cid<clusterCount;cid++){
            int c=counts[cid];
            float invC=1F/c;
            int off=cid*10;
            float ax=sums[off]*invC,ay=sums[off+1]*invC,az=sums[off+2]*invC;
            float nx=sums[off+3],ny=sums[off+4],nz=sums[off+5];
            float lenSq=nx*nx+ny*ny+nz*nz;
            if(lenSq>1e-8F){
                float invLen=(float)(1.0/Math.sqrt(lenSq));
                nx*=invLen;ny*=invLen;nz*=invLen;
            }else{
                nx=0F;ny=0F;nz=1F;
            }
            verts[off]=ax;verts[off+1]=ay;verts[off+2]=az;
            verts[off+3]=nx;verts[off+4]=ny;verts[off+5]=nz;
            verts[off+6]=sums[off+6]*invC;verts[off+7]=sums[off+7]*invC;
            verts[off+8]=sums[off+8]*invC;verts[off+9]=sums[off+9]*invC;
            weights[cid]=PrecisionWingPose.flightWeight(ax,ay,az);
        }
        int[] indices=remapFaces(m.indices,v2c);
        int[] emission=m.emission.length>0?remapFaces(m.emission,v2c):m.emission;
        return new LodMesh(m.part,m.color,m.glow,verts,weights,indices,emission,
                quadCorners(verts,indices,6),quadCorners(verts,emission,8));
    }
    private static int[] remapFaces(int[] src,int[] v2c){
        if(src.length==0)return src;
        int[] tmp=new int[src.length];
        var seen=new HashSet<Long>(src.length/3);
        int w=0;
        for(int i=0;i<src.length;i+=3){
            int a=v2c[src[i]],b=v2c[src[i+1]],c=v2c[src[i+2]];
            if(a==b||b==c||a==c)continue;
            long key;
            if(a<b&&a<c)key=((long)a<<40)|((long)b<<20)|c;
            else if(b<a&&b<c)key=((long)b<<40)|((long)c<<20)|a;
            else key=((long)c<<40)|((long)a<<20)|b;
            if(seen.add(key)){tmp[w++]=a;tmp[w++]=b;tmp[w++]=c;}
        }
        return w==tmp.length?tmp:Arrays.copyOf(tmp,w);
    }
    /** Packed material names, in draw order. Shared faces must not schedule duplicate decodes. */
    java.util.Set<ResourceLocation> textures() {
        var result = new java.util.LinkedHashSet<ResourceLocation>();
        for (var mesh : meshes) {
            result.add(mesh.color);
            if (mesh.emission.length > 0) result.add(mesh.glow);
        }
        return result;
    }

    private static ResourceLocation texture(String value)throws IOException{
        var id=new ResourceLocation(value);
        if(!id.getNamespace().equals("blacklight")||!id.getPath().startsWith("textures/wings_precision/")||!id.getPath().endsWith(".png"))throw new IOException("Invalid precision wing material");return id;
    }
    private static int positive(java.nio.ByteBuffer in, int max) throws IOException {
        int count = in.getInt();
        if (count < 1 || count > max) throw new IOException("Invalid precision wing array");
        return count;
    }

    private static int[] indices(java.nio.ByteBuffer in, int count, int vertices) throws IOException {
        int[] data = new int[count];
        in.asIntBuffer().get(data);
        in.position(in.position() + count * Integer.BYTES);
        for (int index : data) {
            if (index < 0 || index >= vertices) throw new IOException("Precision wing index outside vertices");
        }
        return data;
    }
    @Override public void prepare(SovereignWingMotion.Pose motion,Vector3f axis,float deployment,float air,int order){
        float t=Float.isFinite(air)?com.codex.blacklight.forge.WingMath.clamp(air,0,1):0;collarPin=t*t*(3-2*t);
        for(int i=0;i<parts.length;i++)parts[i].set(PrecisionWingPose.transform(i,motion,axis,deployment,air,order));
    }
    private static float[] buildShadowBox(float x0,float y0,float z0,float x1,float y1,float z1){
        float[] box=new float[24*6];int w=0;
        w=shadowQuad(box,w,-1,0,0,x0,y0,z0,x0,y0,z1,x0,y1,z1,x0,y1,z0);
        w=shadowQuad(box,w, 1,0,0,x1,y0,z1,x1,y0,z0,x1,y1,z0,x1,y1,z1);
        w=shadowQuad(box,w, 0,-1,0,x0,y0,z0,x1,y0,z0,x1,y0,z1,x0,y0,z1);
        w=shadowQuad(box,w, 0, 1,0,x0,y1,z1,x1,y1,z1,x1,y1,z0,x0,y1,z0);
        w=shadowQuad(box,w, 0,0,-1,x1,y0,z0,x0,y0,z0,x0,y1,z0,x1,y1,z0);
        shadowQuad(box,w, 0,0, 1,x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1);
        return box;
    }
    private static int shadowQuad(float[] dst,int w,float nx,float ny,float nz,float x0,float y0,float z0,float x1,float y1,float z1,float x2,float y2,float z2,float x3,float y3,float z3){
        float[][] pts={{x0,y0,z0},{x1,y1,z1},{x2,y2,z2},{x3,y3,z3}};
        for(var p:pts){dst[w++]=p[0];dst[w++]=p[1];dst[w++]=p[2];dst[w++]=nx;dst[w++]=ny;dst[w++]=nz;}
        return w;
    }
    @Override public void prepareRender(PoseStack stack){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        lastBasePose.set(stack.last().pose());
        fullPreparedDirty=true;
        boolean shader=com.codex.blacklight.client.ShaderPackCompat.active();
        lastShaderActive=shader;
        var lods=shader?Loaded.LOD_SHADER:Loaded.LOD_STANDARD;
        var dst=shader?lodShaderPrepared:lodStandardPrepared;
        for(int s=0;s<lods.size();s++){
            var lod=lods.get(s);
            transformSurface(lastBasePose,lod.part,lod.vertices,lod.weights,dst.get(s));
        }
    }
    private void computeFullPrepared(){
        for(int s=0;s<meshes.size();s++){
            var mesh=meshes.get(s);
            transformSurface(lastBasePose,mesh.part,mesh.vertices,flightWeights.get(s),prepared.get(s));
        }
        fullPreparedDirty=false;
    }
    private void transformSurface(Matrix4f basePose,int part,float[] vertices,float[] weights,float[] result){
        var matrix=new Matrix4f().set(basePose).mul(parts[part]);
        var normals=new Matrix3f();matrix.normal(normals);
        float nl=(float)Math.sqrt(normals.m00()*normals.m00()+normals.m01()*normals.m01()+normals.m02()*normals.m02());
        if(nl>1e-6F)normals.scale(1F/nl);
        float m00=matrix.m00(),m10=matrix.m10(),m20=matrix.m20(),m30=matrix.m30();
        float m01=matrix.m01(),m11=matrix.m11(),m21=matrix.m21(),m31=matrix.m31();
        float m02=matrix.m02(),m12=matrix.m12(),m22=matrix.m22(),m32=matrix.m32();
        float n00=normals.m00(),n10=normals.m10(),n20=normals.m20();
        float n01=normals.m01(),n11=normals.m11(),n21=normals.m21();
        float n02=normals.m02(),n12=normals.m12(),n22=normals.m22();
        int count=vertices.length/10;
        if(part==0||collarPin<=1e-6F){
            for(int v=0;v<count;v++){
                int s=v*10,t=v*6;
                float vx=vertices[s],vy=vertices[s+1],vz=vertices[s+2];
                float vnx=vertices[s+3],vny=vertices[s+4],vnz=vertices[s+5];
                result[t]  =Math.fma(m00,vx,Math.fma(m10,vy,Math.fma(m20,vz,m30)));
                result[t+1]=Math.fma(m01,vx,Math.fma(m11,vy,Math.fma(m21,vz,m31)));
                result[t+2]=Math.fma(m02,vx,Math.fma(m12,vy,Math.fma(m22,vz,m32)));
                result[t+3]=Math.fma(n00,vnx,Math.fma(n10,vny,n20*vnz));
                result[t+4]=Math.fma(n01,vnx,Math.fma(n11,vny,n21*vnz));
                result[t+5]=Math.fma(n02,vnx,Math.fma(n12,vny,n22*vnz));
            }
            return;
        }
        var point=new Vector3f();var normal=new Vector3f();
        var rotation=new Quaternionf();var blend=new Quaternionf();
        var bodyNormals=new Matrix3f();basePose.normal(bodyNormals);
        var pivot=PrecisionWingPose.pivot(part);
        float size=(float)Math.sqrt(parts[part].m00()*parts[part].m00()+parts[part].m01()*parts[part].m01()+parts[part].m02()*parts[part].m02());
        if(size>1e-6F)parts[part].getUnnormalizedRotation(rotation).normalize();else rotation.identity();
        for(int v=0;v<count;v++){
            int s=v*10,t=v*6;
            float weight=1-collarPin*(1-weights[v]);
            if(weight<1F){
                blend.identity().nlerp(rotation,weight);
                point.set(vertices[s],vertices[s+1],vertices[s+2]).sub(pivot).mul(size).rotate(blend).add(pivot);
                basePose.transformPosition(point);
                normal.set(vertices[s+3],vertices[s+4],vertices[s+5]).rotate(blend);
                bodyNormals.transform(normal).normalize();
                result[t]=point.x;result[t+1]=point.y;result[t+2]=point.z;
                result[t+3]=normal.x;result[t+4]=normal.y;result[t+5]=normal.z;
            }else{
                float vx=vertices[s],vy=vertices[s+1],vz=vertices[s+2];
                float vnx=vertices[s+3],vny=vertices[s+4],vnz=vertices[s+5];
                result[t]  =Math.fma(m00,vx,Math.fma(m10,vy,Math.fma(m20,vz,m30)));
                result[t+1]=Math.fma(m01,vx,Math.fma(m11,vy,Math.fma(m21,vz,m31)));
                result[t+2]=Math.fma(m02,vx,Math.fma(m12,vy,Math.fma(m22,vz,m32)));
                result[t+3]=Math.fma(n00,vnx,Math.fma(n10,vny,n20*vnz));
                result[t+4]=Math.fma(n01,vnx,Math.fma(n11,vny,n21*vnz));
                result[t+5]=Math.fma(n02,vnx,Math.fma(n12,vny,n22*vnz));
            }
        }
    }
    @Override public void draw(PoseStack stack,MultiBufferSource buffers,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass()){
            var output=buffers.getBuffer(RenderType.entityCutoutNoCull(meshes.get(0).color));
            var base=stack.last().pose();
            for(int p=0;p<shadowBoxes.length;p++){
                float[] box=shadowBoxes[p];if(box==null)continue;
                shadowPose.set(base).mul(parts[p]);shadowPose.normal(shadowNormal);
                float m00=shadowPose.m00(),m10=shadowPose.m10(),m20=shadowPose.m20(),m30=shadowPose.m30();
                float m01=shadowPose.m01(),m11=shadowPose.m11(),m21=shadowPose.m21(),m31=shadowPose.m31();
                float m02=shadowPose.m02(),m12=shadowPose.m12(),m22=shadowPose.m22(),m32=shadowPose.m32();
                float n00=shadowNormal.m00(),n10=shadowNormal.m10(),n20=shadowNormal.m20();
                float n01=shadowNormal.m01(),n11=shadowNormal.m11(),n21=shadowNormal.m21();
                float n02=shadowNormal.m02(),n12=shadowNormal.m12(),n22=shadowNormal.m22();
                for(int k=0;k<box.length;k+=6){
                    float vx=box[k],vy=box[k+1],vz=box[k+2],vnx=box[k+3],vny=box[k+4],vnz=box[k+5];
                    output.vertex(
                            Math.fma(m00,vx,Math.fma(m10,vy,Math.fma(m20,vz,m30))),
                            Math.fma(m01,vx,Math.fma(m11,vy,Math.fma(m21,vz,m31))),
                            Math.fma(m02,vx,Math.fma(m12,vy,Math.fma(m22,vz,m32))),
                            1F,1F,1F,1F,0.5F,0.5F,OverlayTexture.NO_OVERLAY,light,
                            Math.fma(n00,vnx,Math.fma(n10,vny,n20*vnz)),
                            Math.fma(n01,vnx,Math.fma(n11,vny,n21*vnz)),
                            Math.fma(n02,vnx,Math.fma(n12,vny,n22*vnz)));
                }
            }
            return;
        }
        var lods=lastShaderActive?Loaded.LOD_SHADER:Loaded.LOD_STANDARD;
        var xyzList=lastShaderActive?lodShaderPrepared:lodStandardPrepared;
        for(int s=0;s<lods.size();s++){
            var lod=lods.get(s);var xyz=xyzList.get(s);
            normalsReady=false;
            emitLod(lod.vertices,xyz,lod.indices,lod.colorQuads,false,buffers.getBuffer(RenderType.entityCutoutNoCull(lod.color)),light);
            if(lod.emission.length>0)emitLod(lod.vertices,xyz,lod.emission,lod.glowQuads,true,buffers.getBuffer(RenderType.eyes(lod.glow)),LightTexture.FULL_BRIGHT);
        }
    }
    private void emitLod(float[] verts,float[] xyz,int[] faces,int[] corners,boolean glow,VertexConsumer output,int light){
        int tint=glow?0xFF381F1F:-1,uvOffset=glow?8:6;
        try(var batch=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(output)){
            if(batch!=null){
                if(!normalsReady){
                    for(int a=3,i=0;a<xyz.length;a+=6,i++)
                        packedNormals[i]=com.codex.blacklight.client.renderer.ShaderQuads.normal(xyz[a],xyz[a+1],xyz[a+2]);
                    normalsReady=true;
                }
                batch.skin(xyz,packedNormals,corners,tint,OverlayTexture.NO_OVERLAY,light);
                return;
            }
        }
        float cr=((tint>>16)&255)/255F,cg=((tint>>8)&255)/255F,cb=(tint&255)/255F,ca=((tint>>>24)&255)/255F;
        for(int f=0;f<faces.length;f+=3){
            int i0=faces[f],i1=faces[f+1],i2=faces[f+2];
            int p0=i0*6,u0=i0*10+uvOffset;
            output.vertex(xyz[p0],xyz[p0+1],xyz[p0+2],cr,cg,cb,ca,verts[u0],verts[u0+1],OverlayTexture.NO_OVERLAY,light,xyz[p0+3],xyz[p0+4],xyz[p0+5]);
            int p1=i1*6,u1=i1*10+uvOffset;
            output.vertex(xyz[p1],xyz[p1+1],xyz[p1+2],cr,cg,cb,ca,verts[u1],verts[u1+1],OverlayTexture.NO_OVERLAY,light,xyz[p1+3],xyz[p1+4],xyz[p1+5]);
            int p2=i2*6,u2=i2*10+uvOffset;
            output.vertex(xyz[p2],xyz[p2+1],xyz[p2+2],cr,cg,cb,ca,verts[u2],verts[u2+1],OverlayTexture.NO_OVERLAY,light,xyz[p2+3],xyz[p2+4],xyz[p2+5]);
            output.vertex(xyz[p2],xyz[p2+1],xyz[p2+2],cr,cg,cb,ca,verts[u2],verts[u2+1],OverlayTexture.NO_OVERLAY,light,xyz[p2+3],xyz[p2+4],xyz[p2+5]);
        }
    }
    void emit(int surface,boolean glow,VertexConsumer output,int light){
        if(fullPreparedDirty)computeFullPrepared();
        var mesh=meshes.get(surface);var xyz=prepared.get(surface);var faces=glow?mesh.emission:mesh.indices;
        int tint=glow?0xFF381F1F:-1,uvOffset=glow?8:6;
        float cr=((tint>>16)&255)/255F,cg=((tint>>8)&255)/255F,cb=(tint&255)/255F,ca=((tint>>>24)&255)/255F;
        for(int f=0;f<faces.length;f+=3)for(int corner=0;corner<4;corner++){
            int index=faces[f+Math.min(corner,2)],p=index*6,u=index*10+uvOffset;
            output.vertex(xyz[p],xyz[p+1],xyz[p+2],cr,cg,cb,ca,mesh.vertices[u],mesh.vertices[u+1],OverlayTexture.NO_OVERLAY,light,xyz[p+3],xyz[p+4],xyz[p+5]);
        }
    }
    private Vector3f surfacePoint(int part,Vector3f source){
        var point=new Vector3f(source);float weight=1-collarPin*(1-PrecisionWingPose.flightWeight(source.x,source.y,source.z));
        if(weight>=1)return parts[part].transformPosition(point);
        float size=(float)Math.sqrt(parts[part].m00()*parts[part].m00()+parts[part].m01()*parts[part].m01()+parts[part].m02()*parts[part].m02());
        var rotation=size>1e-6F?parts[part].getUnnormalizedRotation(new Quaternionf()).normalize():new Quaternionf();
        var pivot=PrecisionWingPose.pivot(part);
        return point.sub(pivot).mul(size).rotate(new Quaternionf().nlerp(rotation,weight)).add(pivot);
    }
    @Override public Vector3f tip(String side,int number){int wing=side.equals("left")?0:1;return surfacePoint(wing+1,tips[wing][number-1]);}
    @Override public Vector3f[] leadingEdge(String side){int wing=side.equals("left")?0:1;return Arrays.stream(edge[wing]).map(p->surfacePoint(wing+1,p)).toArray(Vector3f[]::new);}
    int surfaceCount(){return meshes.size();}
    int triangles(){return meshes.stream().mapToInt(m->m.indices.length/3).sum();}
    public int lodTriangles(boolean shader){return (shader?Loaded.LOD_SHADER:Loaded.LOD_STANDARD).stream().mapToInt(m->m.indices.length/3).sum();}
    int part(int surface){return meshes.get(surface).part;}
    int[] faceIndices(int surface){return meshes.get(surface).indices;}
    float[] restVertices(int surface){return meshes.get(surface).vertices;}
    float[] drawnVertices(int surface){if(fullPreparedDirty)computeFullPrepared();return prepared.get(surface);}
}
