package com.codex.blacklight.client.renderer;

import com.google.gson.JsonArray;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** Editable three-dimensional models sculpted from reference, with raised tissue and veins. */
public final class AuthoredDevastatorMesh {
    private record Mesh(float[] p,float[] n,float[] uv,int[] indices,float[] min,float[] max,
                        boolean textured,float scale,ResourceLocation texture,int[] colors,float[] shaped) { }
    private record RigidDraw(VertexBuffer buffer,ResourceLocation texture,Matrix4f pose,
                             Matrix3f normal,int light,int alpha,RigidBiomassMaterial.Curve curve) { }
    private static final Map<String,VertexBuffer> RIGID_BUFFERS=new HashMap<>();
    private static final List<RigidDraw> RIGID_DRAWS=new ArrayList<>();
    private static final class Loaded {
        static final Map<String,Mesh> ALL=read();
        static final List<ResourceLocation> DISTINCT_TEXTURES=ALL.values().stream().map(Mesh::texture).distinct().toList();
    }
    private static Map<String,Mesh> read(){
        var result=new HashMap<String,Mesh>();
        for(String resource:new String[]{"spikes","tendrils","weapon_skills"}){
            try(var stream=AuthoredDevastatorMesh.class.getResourceAsStream("/assets/blacklight/models/devastators/"+resource+".json")){
                boolean textured=resource.equals("weapon_skills");
                if(stream==null)throw new IllegalStateException("Missing authored model "+resource);
                var data=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                for(var entry:data.getAsJsonObject("meshes").entrySet()){
                    var m=entry.getValue().getAsJsonObject();
                    float[] p=array(m.getAsJsonArray("positions")),n=array(m.getAsJsonArray("normals")),uv=array(m.getAsJsonArray("uvs"));
                    int[] indices=new int[m.getAsJsonArray("indices").size()],colors=new int[p.length/3];
                    for(int i=0;i<indices.length;i++)indices[i]=m.getAsJsonArray("indices").get(i).getAsInt();
                    if(textured)java.util.Arrays.fill(colors,0xFFFFFF);
                    else for(int i=0;i<colors.length;i++)colors[i]=m.getAsJsonArray("colors").get(i).getAsInt();
                    if(p.length%3!=0||n.length!=p.length||uv.length!=p.length/3*2||indices.length%3!=0||indices.length>60_000)
                        throw new IllegalStateException("Invalid authored effect model "+entry.getKey());
                    for(int index:indices)if(index<0||index>=p.length/3)throw new IllegalStateException("Model index outside vertices");
                    var bounds=m.getAsJsonObject("bounds");
                    result.put(textured?"skill_"+entry.getKey():entry.getKey(),new Mesh(p,n,uv,indices,array(bounds.getAsJsonArray("min")),array(bounds.getAsJsonArray("max")),
                            textured,1,m.has("textureName")?ResourceLocation.parse(m.get("textureName").getAsString()):ConsumedMobVisuals.WHITE,colors,new float[p.length*2]));
                }
            }catch(java.io.IOException error){throw new IllegalStateException("Cannot read authored model "+resource,error);}
        }
        return Map.copyOf(result);
    }
    private static float[] array(JsonArray a){float[] values=new float[a.size()];for(int i=0;i<values.length;i++){values[i]=a.get(i).getAsFloat();if(!Float.isFinite(values[i]))throw new IllegalStateException("Non-finite effect coordinate");}return values;}
    private static Mesh mesh(String id){var mesh=Loaded.ALL.get(id);if(mesh==null)throw new IllegalStateException("Missing authored effect "+id);return mesh;}
    public static void finish(MultiBufferSource.BufferSource buffers){
        // Flush the dynamic tissue consumer before changing VAO/shader. The
        // caller has finished its complete effect pass; no consumer survives it.
        for(var texture:Loaded.DISTINCT_TEXTURES) {
            buffers.endBatch(LiquidBiomassMaterial.mesh(texture));
            buffers.endBatch(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(texture));
        }
        if(RIGID_DRAWS.isEmpty())return;
        net.minecraft.client.renderer.RenderType material=null;
        try{
            var shader=RigidBiomassMaterial.shader();
            if(shader==null||!RigidBiomassMaterial.ready())return; // A resource reload or shader-pack toggle also clears this queue.
            for(var draw:RIGID_DRAWS){
                var next=RigidBiomassMaterial.mesh(draw.texture);
                if(material!=next){
                    if(material!=null)material.clearRenderState();
                    material=next;material.setupRenderState();
                }
                RigidBiomassMaterial.instance(draw.pose,draw.normal,draw.light,draw.alpha,draw.curve);
                draw.buffer.bind();
                draw.buffer.drawWithShader(RenderSystem.getModelViewMatrix(),RenderSystem.getProjectionMatrix(),shader);
            }
        }finally{
            VertexBuffer.unbind();
            if(material!=null)material.clearRenderState();
            RIGID_DRAWS.clear();
        }
    }
    static String skillModel(net.minecraft.world.entity.LivingEntity owner,String id) {
        return owner instanceof net.minecraft.world.entity.player.Player && Loaded.ALL.containsKey("skill_"+id) ? "skill_"+id : id;
    }
    static void playerShard(PoseStack stack,MultiBufferSource buffers,int light,String id,float yaw,double growth) {
        if (growth>0) drawSpikeFaces(stack,buffers,light,mesh(id),Vec3.ZERO,yaw,growth,1,255);
    }
    public static boolean available(){return !Loaded.ALL.isEmpty();}
    static boolean has(String id){return Loaded.ALL.containsKey(id);}
    public static int vertices(String id){return RigidBiomassMaterial.ready()?mesh(id).indices.length:mesh(id).indices.length/3*4;}
    public static int spike(PoseStack stack,MultiBufferSource buffers,int light,String id,Vec3 base,
                            float yaw,double growth,double size,int alpha){
        var m=mesh(id);
        if(RigidBiomassMaterial.ready()){
            // The sculpted positions, normals and colors stay on the GPU. Only
            // an instance transform and lighting change during growth/retraction.
            var buffer=RIGID_BUFFERS.computeIfAbsent(id,key->uploadRigid(m));
            RIGID_DRAWS.add(new RigidDraw(buffer,m.texture,rigidPose(stack,base,yaw,growth,m.scale*size,m.max[1]),
                    rigidNormal(stack,yaw),light,alpha,null));
            return m.indices.length;
        }
        return drawSpikeFaces(stack,buffers,light,m,base,yaw,growth,size,alpha);
    }
    private static int drawSpikeFaces(PoseStack stack,MultiBufferSource buffers,int light,Mesh m,Vec3 base,
                                      float yaw,double growth,double size,int alpha) {
        var material=net.minecraft.client.renderer.RenderType.entityCutoutNoCull(m.texture);
        var out=buffers.getBuffer(material);double sine=Math.sin(yaw),cosine=Math.cos(yaw);
        double scale=m.scale*size;
        // Source GroundSpikeClusterDescendTrack translates whole cuboids back
        // underground. Their dimensions/normals stay intact during emergence.
        double underground=(1-Math.clamp(growth,0,1))*m.max[1]*scale;
        var pose=stack.last();
        var pm=pose.pose();var nm=pose.normal();
        float m00=pm.m00(),m10=pm.m10(),m20=pm.m20(),m30=pm.m30();
        float m01=pm.m01(),m11=pm.m11(),m21=pm.m21(),m31=pm.m31();
        float m02=pm.m02(),m12=pm.m12(),m22=pm.m22(),m32=pm.m32();
        float n00=nm.m00(),n10=nm.m10(),n20=nm.m20();
        float n01=nm.m01(),n11=nm.m11(),n21=nm.m21();
        float n02=nm.m02(),n12=nm.m12(),n22=nm.m22();
        int alphaBits=alpha<<24;
        for(int face=0;face<m.indices.length;face+=3)for(int corner=0;corner<4;corner++){
            // Corner 3 closes the triangle at the midpoint of its third edge, never on a
            // repeated vertex: shader packs derive quad normals/tangents, which a
            // degenerate quad turns into NaN and an invisible face.
            int index=m.indices[face+(corner==3?0:corner)],p=index*3,u=index*2;
            int last=m.indices[face+2],far=last*3;float mix=corner==3?.5F:0;
            double x=(m.p[p]+(m.p[far]-m.p[p])*mix)*scale,z=(m.p[p+2]+(m.p[far+2]-m.p[p+2])*mix)*scale;
            double y=(m.p[p+1]+(m.p[far+1]-m.p[p+1])*mix)*scale-underground;
            double nx=m.n[p]+(m.n[far]-m.n[p])*mix,ny=m.n[p+1]+(m.n[far+1]-m.n[p+1])*mix,nz=m.n[p+2]+(m.n[far+2]-m.n[p+2])*mix;
            double invLen=1.0/Math.sqrt(nx*nx+ny*ny+nz*nz);
            float lx=(float)(base.x+x*cosine-z*sine),ly=(float)(base.y+y),lz=(float)(base.z+x*sine+z*cosine);
            float lnx=(float)((nx*cosine-nz*sine)*invLen),lny=(float)(ny*invLen),lnz=(float)((nx*sine+nz*cosine)*invLen);
            out.addVertex(
                    Math.fma(m00,lx,Math.fma(m10,ly,Math.fma(m20,lz,m30))),
                    Math.fma(m01,lx,Math.fma(m11,ly,Math.fma(m21,lz,m31))),
                    Math.fma(m02,lx,Math.fma(m12,ly,Math.fma(m22,lz,m32))),
                    alphaBits|(m.colors[index]&0xFFFFFF),
                    m.uv[u]+(m.uv[last*2]-m.uv[u])*mix,m.uv[u+1]+(m.uv[last*2+1]-m.uv[u+1])*mix,
                    OverlayTexture.NO_OVERLAY,light,
                    Math.fma(n00,lnx,Math.fma(n10,lny,n20*lnz)),
                    Math.fma(n01,lnx,Math.fma(n11,lny,n21*lnz)),
                    Math.fma(n02,lnx,Math.fma(n12,lny,n22*lnz)));
        }
        return m.indices.length/3*4;
    }
    private static VertexBuffer uploadRigid(Mesh mesh){
        RenderSystem.assertOnRenderThread();
        var buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
        // A private builder cannot interrupt a dynamic effect's active consumer.
        // Indexed TRIANGLES retains every authored face while shared vertices
        // run the growth/Bezier shader once through the GPU's vertex cache.
        int vertices=mesh.p.length/3;
        var indexType=VertexFormat.IndexType.least(vertices);
        try(var bytes=new ByteBufferBuilder(vertices*DefaultVertexFormat.NEW_ENTITY.getVertexSize());
            var indexBytes=new ByteBufferBuilder(mesh.indices.length*indexType.bytes)){
            var out=new BufferBuilder(bytes,VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.NEW_ENTITY);
            for(int index=0;index<vertices;index++){
                int p=index*3;
                out.addVertex(mesh.p[p],mesh.p[p+1],mesh.p[p+2],0xFF000000|(mesh.colors[index]&0xFFFFFF),
                        mesh.uv[index*2],mesh.uv[index*2+1],OverlayTexture.NO_OVERLAY,0,mesh.n[p],mesh.n[p+1],mesh.n[p+2]);
            }
            // The full-format addVertex writes all attributes immediately. Use
            // its bytes with the authored index count instead of sequential
            // BufferBuilder topology; both MeshData/result are owned by upload.
            var data=bytes.build();
            if(data==null)throw new IllegalStateException("Empty authored GPU mesh");
            buffer.bind();buffer.upload(new MeshData(data,new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,
                    vertices,mesh.indices.length,VertexFormat.Mode.TRIANGLES,indexType)));
            indexBytes.reserve(mesh.indices.length*indexType.bytes);
            var indices=indexBytes.build();
            if(indices==null)throw new IllegalStateException("Empty authored GPU indices");
            var packed=indices.byteBuffer().order(ByteOrder.nativeOrder());
            for(int index:mesh.indices){
                if(indexType==VertexFormat.IndexType.SHORT)packed.putShort((short)index);
                else packed.putInt(index);
            }
            buffer.uploadIndexBuffer(indices);
            return buffer;
        }catch(RuntimeException|Error error){buffer.close();throw error;}
        finally{VertexBuffer.unbind();}
    }
    // Package-visible for differential tests against the previous CPU path.
    static Matrix4f rigidPose(PoseStack stack,Vec3 base,float yaw,double growth,double size,float top){
        double underground=(1-Math.clamp(growth,0,1))*top*size;
        // JOML's Y rotation has the opposite sign to the authored X/Z convention.
        return new Matrix4f(stack.last().pose()).translate((float)base.x,(float)(base.y-underground),(float)base.z)
                .rotateY(-yaw).scale((float)size);
    }
    static Matrix3f rigidNormal(PoseStack stack,float yaw){
        return new Matrix3f(stack.last().normal()).rotateY(-yaw);
    }
    static void clearRigidBuffers(){
        if(!RenderSystem.isOnRenderThread()){
            RenderSystem.recordRenderCall(AuthoredDevastatorMesh::clearRigidBuffers);return;
        }
        for(var buffer:RIGID_BUFFERS.values())buffer.close();
        RIGID_BUFFERS.clear();RIGID_DRAWS.clear();
    }
    public static int strand(PoseStack stack,MultiBufferSource buffers,int light,String id,Vec3 root,
                             Vec3 control,Vec3 tip,double width,int alpha,double twist){
        var m=mesh(id);
        double sourceLength=m.max[1]-m.min[1],length=root.distanceTo(tip);
        if(length<.025)return 0;
        if(RigidBiomassMaterial.ready()){
            var buffer=RIGID_BUFFERS.computeIfAbsent(id,key->uploadRigid(m));
            // Curve coordinates stay near zero. A root translation in WorldPose
            // preserves precision even far from the world's origin.
            var curve=RigidBiomassMaterial.Curve.of(root,control,tip,m.min[1],sourceLength,length,m.scale*width,twist,m.textured);
            var pose=new Matrix4f(stack.last().pose()).translate((float)root.x,(float)root.y,(float)root.z);
            RIGID_DRAWS.add(new RigidDraw(buffer,m.texture,pose,new Matrix3f(stack.last().normal()),light,alpha,curve));
            return m.indices.length;
        }
        var material=m.textured?net.minecraft.client.renderer.RenderType.entityCutoutNoCull(m.texture):LiquidBiomassMaterial.mesh(m.texture);var out=buffers.getBuffer(material);
        // Deform each authored vertex once, then reuse it through the model index buffer.
        // No per-triangle Vec3 allocation or procedural replacement topology.
        double ax=root.x,ay=root.y,az=root.z,bx=control.x,by=control.y,bz=control.z,cx=tip.x,cy=tip.y,cz=tip.z;
        double c=Math.cos(twist),s=Math.sin(twist);
        double hx=cx-ax,hz=cz-az,hl=Math.sqrt(hx*hx+hz*hz);
        double refX=hl<.00001?1:-hz/hl,refZ=hl<.00001?0:hx/hl;
        for(int index=0;index<m.p.length/3;index++){
            int p=index*3,q=index*6;
            double t=Math.clamp((m.p[p+1]-m.min[1])/sourceLength,0,1),one=1-t;
            double tx=(bx-ax)*2*one+(cx-bx)*2*t,ty=(by-ay)*2*one+(cy-by)*2*t,tz=(bz-az)*2*one+(cz-bz)*2*t;
            double mag=Math.max(.00001,Math.sqrt(tx*tx+ty*ty+tz*tz));tx/=mag;ty/=mag;tz/=mag;
            double projection=refX*tx+refZ*tz;
            double rx=refX-projection*tx,ry=-projection*ty,rz=refZ-projection*tz;
            double rm=Math.max(.00001,Math.sqrt(rx*rx+ry*ry+rz*rz));rx/=rm;ry/=rm;rz/=rm;
            double ux=ry*tz-rz*ty,uy=rz*tx-rx*tz,uz=rx*ty-ry*tx;
            double taper=m.textured?1:Math.max(.08,1-t*.86),cross=m.scale*width*taper;
            double x=(m.p[p]*c-m.p[p+2]*s)*cross,z=(m.p[p]*s+m.p[p+2]*c)*cross;
            m.shaped[q]=(float)(ax*one*one+2*bx*one*t+cx*t*t+rx*x+ux*z);
            m.shaped[q+1]=(float)(ay*one*one+2*by*one*t+cy*t*t+ry*x+uy*z);
            m.shaped[q+2]=(float)(az*one*one+2*bz*one*t+cz*t*t+rz*x+uz*z);
            double nx=m.n[p]*c-m.n[p+2]*s,nz=m.n[p]*s+m.n[p+2]*c,along=m.n[p+1]*sourceLength/length;
            double ox=rx*nx+ux*nz+tx*along,oy=ry*nx+uy*nz+ty*along,oz=rz*nx+uz*nz+tz*along;
            double nm=Math.max(.00001,Math.sqrt(ox*ox+oy*oy+oz*oz));
            m.shaped[q+3]=(float)(ox/nm);m.shaped[q+4]=(float)(oy/nm);m.shaped[q+5]=(float)(oz/nm);
        }
        for(int face=0;face<m.indices.length;face+=3)for(int corner=0;corner<4;corner++){
            // See spike(): a midpoint closes the triangle without a degenerate quad.
            int index=m.indices[face+(corner==3?0:corner)],q=index*6,u=index*2,far=m.indices[face+2]*6;
            float mix=corner==3?.5F:0;
            out.addVertex(stack.last(),m.shaped[q]+(m.shaped[far]-m.shaped[q])*mix,
                    m.shaped[q+1]+(m.shaped[far+1]-m.shaped[q+1])*mix,m.shaped[q+2]+(m.shaped[far+2]-m.shaped[q+2])*mix).setColor((alpha<<24)|(m.colors[index]&0xFFFFFF))
                    .setUv(m.textured ? m.uv[u]+(m.uv[m.indices[face+2]*2]-m.uv[u])*mix : .8F,
                        m.textured ? m.uv[u+1]+(m.uv[m.indices[face+2]*2+1]-m.uv[u+1])*mix : .5F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(stack.last(),m.shaped[q+3],m.shaped[q+4],m.shaped[q+5]);
        }
        return m.indices.length/3*4;
    }
}
