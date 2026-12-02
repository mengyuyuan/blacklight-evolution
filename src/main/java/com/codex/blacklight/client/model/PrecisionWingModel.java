package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.PrecisionWingPose;
import com.codex.blacklight.animation.SovereignWingMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Accepted neutral mesh with rigid outer fans and a body-fixed soft collar.
 * IO is shared once; per-draw work never rebuilds geometry or allocates per vertex. */
public final class PrecisionWingModel implements WingSurface {
    private record Mesh(int part,ResourceLocation color,ResourceLocation glow,float[] vertices,int[] indices,int[] emission){}
    private static final class Loaded { static final List<Mesh> MESHES=read(); }
    private final List<Mesh> meshes=Loaded.MESHES;
    private final Matrix4f[] parts={new Matrix4f(),new Matrix4f(),new Matrix4f()};
    private final List<float[]> prepared=new ArrayList<>();
    private final List<float[]> flightWeights=new ArrayList<>();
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
        try(var source=PrecisionWingModel.class.getResourceAsStream("/assets/blacklight/wing_models/precision_rigid.bin.gz")){
            if(source==null)throw new IOException("Missing precision wing mesh");
            byte[] bytes;try(var gzip=new GZIPInputStream(source)){bytes=gzip.readNBytes(32*1024*1024+1);}
            if(bytes.length>32*1024*1024)throw new IOException("Precision wing output budget exceeded");
            try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
                if(in.readInt()!=0x50574731)throw new IOException("Unsupported precision wing format");
                int count=positive(in,12),totalVertices=0,totalIndices=0;var result=new ArrayList<Mesh>();
                for(int s=0;s<count;s++){
                    int part=in.readInt();if(part<0||part>2)throw new IOException("Unknown precision wing group");
                    var color=texture(in.readUTF());String glow=in.readUTF();var emissive=glow.isEmpty()?null:texture(glow);
                    int vertices=positive(in,300_000),indices=positive(in,600_000),emission=in.readInt();
                    totalVertices+=vertices;totalIndices+=indices;
                    if(totalVertices>400_000||totalIndices>600_000||indices%3!=0||emission<0||emission>indices||emission%3!=0||emission>0&&emissive==null)throw new IOException("Precision wing topology budget exceeded");
                    float[] values=new float[vertices*10];for(int i=0;i<values.length;i++){values[i]=in.readFloat();if(!Float.isFinite(values[i]))throw new IOException("Non-finite precision wing vertex");}
                    int[] faces=indices(in,indices,vertices),glowing=indices(in,emission,vertices);
                    result.add(new Mesh(part,color,emissive,values,faces,glowing));
                }
                if(in.read()!=-1)throw new IOException("Trailing precision wing data");return List.copyOf(result);
            }
        }catch(IOException|IllegalArgumentException ex){throw new IllegalStateException("Could not load precision wings",ex);}
    }
    private static ResourceLocation texture(String value)throws IOException{
        var id=new ResourceLocation(value);
        if(!id.getNamespace().equals("blacklight")||!id.getPath().startsWith("textures/wings_precision/")||!id.getPath().endsWith(".png"))throw new IOException("Invalid precision wing material");return id;
    }
    private static int positive(DataInputStream in,int max)throws IOException{int n=in.readInt();if(n<1||n>max)throw new IOException("Invalid precision wing array");return n;}
    private static int[] indices(DataInputStream in,int count,int vertices)throws IOException{
        int[] data=new int[count];for(int i=0;i<count;i++){data[i]=in.readInt();if(data[i]<0||data[i]>=vertices)throw new IOException("Precision wing index outside vertices");}return data;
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
        var point=new Vector3f();var normal=new Vector3f();var matrix=new Matrix4f();var normals=new Matrix3f();
        var rotation=new Quaternionf();var blend=new Quaternionf();var bodyNormals=new Matrix3f();stack.last().pose().normal(bodyNormals);
        for(int s=0;s<meshes.size();s++){
            var mesh=meshes.get(s);var result=prepared.get(s);matrix.set(stack.last().pose()).mul(parts[mesh.part]);matrix.normal(normals);
            var pivot=PrecisionWingPose.pivot(mesh.part);float size=parts[mesh.part].m00()*parts[mesh.part].m00()+parts[mesh.part].m01()*parts[mesh.part].m01()+parts[mesh.part].m02()*parts[mesh.part].m02();size=(float)Math.sqrt(size);
            if(size>1e-6F)parts[mesh.part].getUnnormalizedRotation(rotation).normalize();else rotation.identity();
            for(int v=0;v<mesh.vertices.length/10;v++){
                int source=v*10,target=v*6;
                float weight=1-collarPin*(1-flightWeights.get(s)[v]);
                if(mesh.part!=0&&weight<1){
                    blend.identity().nlerp(rotation,weight);
                    point.set(mesh.vertices[source],mesh.vertices[source+1],mesh.vertices[source+2]).sub(pivot).mul(size).rotate(blend).add(pivot);
                    stack.last().pose().transformPosition(point);
                    normal.set(mesh.vertices[source+3],mesh.vertices[source+4],mesh.vertices[source+5]).rotate(blend);bodyNormals.transform(normal).normalize();
                }else{
                    matrix.transformPosition(mesh.vertices[source],mesh.vertices[source+1],mesh.vertices[source+2],point);
                    normals.transform(mesh.vertices[source+3],mesh.vertices[source+4],mesh.vertices[source+5],normal).normalize();
                }
                result[target]=point.x;result[target+1]=point.y;result[target+2]=point.z;result[target+3]=normal.x;result[target+4]=normal.y;result[target+5]=normal.z;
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
        for(int s=0;s<meshes.size();s++){
            var mesh=meshes.get(s);emit(s,false,buffers.getBuffer(RenderType.entityCutoutNoCull(mesh.color)),light);
            if(mesh.emission.length>0)emit(s,true,buffers.getBuffer(RenderType.eyes(mesh.glow)),LightTexture.FULL_BRIGHT);
        }
    }
    void emit(int surface,boolean glow,VertexConsumer output,int light){
        var mesh=meshes.get(surface);var xyz=prepared.get(surface);var faces=glow?mesh.emission:mesh.indices;
        int tint=glow?0xFF381F1F:-1,uvOffset=glow?8:6;
        for(int f=0;f<faces.length;f+=3)for(int corner=0;corner<4;corner++){
            int index=faces[f+Math.min(corner,2)],p=index*6,u=index*10+uvOffset;
            output.vertex(xyz[p],xyz[p+1],xyz[p+2],((tint>>16)&255)/255F,((tint>>8)&255)/255F,(tint&255)/255F,((tint>>>24)&255)/255F,mesh.vertices[u],mesh.vertices[u+1],OverlayTexture.NO_OVERLAY,light,xyz[p+3],xyz[p+4],xyz[p+5]);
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
    int part(int surface){return meshes.get(surface).part;}
    int[] faceIndices(int surface){return meshes.get(surface).indices;}
    float[] restVertices(int surface){return meshes.get(surface).vertices;}
    float[] drawnVertices(int surface){return prepared.get(surface);}
}
