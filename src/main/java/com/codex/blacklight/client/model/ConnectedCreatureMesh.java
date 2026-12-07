package com.codex.blacklight.client.model;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.*;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.util.RenderUtil;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Shared indexed surface, smoothly weighted to the live Gecko skeleton. */
public final class ConnectedCreatureMesh {
    private record Vertex(Vector3f p,int aIdx,int bIdx,float weight){}
    private record Face(int a,int b,int c,int anatomy,float au,float av,float bu,float bv,float cu,float cv){}
    private static final class BoneSlot{
        final Matrix4f transform=new Matrix4f();
        boolean hidden;
        com.codex.blacklight.animation.RigidSkinning.Joint joint;
    }
    private static final class RenderScratch{
        final PoseStack pose=new PoseStack();
        BoneSlot[] slots=new BoneSlot[0];
        boolean[] loaded=new boolean[0];
        final Vector3f q=new Vector3f(),edge=new Vector3f(),normal=new Vector3f();
        final Quaternionf real=new Quaternionf(),dual=new Quaternionf();
        void ensure(int count){
            if(slots.length<count){
                int prev=slots.length;
                slots=Arrays.copyOf(slots,count);
                for(int i=prev;i<count;i++)slots[i]=new BoneSlot();
                loaded=new boolean[count];
            }
            Arrays.fill(loaded,0,count,false);
        }
    }
    private static final ThreadLocal<RenderScratch> SCRATCH=ThreadLocal.withInitial(RenderScratch::new);
    private final boolean rigidSkinning;
    private final String[] boneNames;
    private final Map<String,Integer> boneIndices=new HashMap<>();
    private final Vertex[] vertices;
    private final Face[] faces;
    private final Vector3f[] points;
    private final boolean[] hidden;
    private static final Map<String,Optional<ConnectedCreatureMesh>> CACHE=new HashMap<>();
    public static void invalidate(){CACHE.clear();}
    public static ConnectedCreatureMesh get(String name){return CACHE.computeIfAbsent(name,n->{
        try(var in=Minecraft.getInstance().getResourceManager().open(ResourceLocation.fromNamespaceAndPath("blacklight","models/"+n+"_connected.json"));var reader=new InputStreamReader(in,StandardCharsets.UTF_8)){
            return Optional.of(new ConnectedCreatureMesh(JsonParser.parseReader(reader).getAsJsonObject()));
        }catch(Exception e){BlacklightNeoMod.LOGGER.error("Cannot load connected creature {}",n,e);return Optional.empty();}
    }).orElse(null);}
    private ConnectedCreatureMesh(com.google.gson.JsonObject root){
        rigidSkinning=root.has("skinning")&&root.get("skinning").getAsString().equals("dual_quaternion");
        if(root.get("schema").getAsInt()!=2)throw new IllegalArgumentException("Unsupported skin schema");
        var vs=root.getAsJsonArray("vertices");vertices=new Vertex[vs.size()];
        points=new Vector3f[vertices.length];hidden=new boolean[vertices.length];
        var names=new ArrayList<String>();
        for(int i=0;i<vertices.length;i++){
            var v=vs.get(i).getAsJsonObject();var p=v.getAsJsonArray("p");var w=v.getAsJsonArray("w");
            var point=new Vector3f(p.get(0).getAsFloat(),p.get(1).getAsFloat(),p.get(2).getAsFloat());float weight=w.get(2).getAsFloat();
            if(!point.isFinite()||!Float.isFinite(weight)||weight<0||weight>1)throw new IllegalArgumentException("Invalid surface vertex");
            String boneA=w.get(0).getAsString(),boneB=w.get(1).getAsString();
            Integer aIdx=boneIndices.get(boneA);
            if(aIdx==null){aIdx=names.size();boneIndices.put(boneA,aIdx);names.add(boneA);}
            Integer bIdx=boneIndices.get(boneB);
            if(bIdx==null){bIdx=names.size();boneIndices.put(boneB,bIdx);names.add(boneB);}
            vertices[i]=new Vertex(point,aIdx,bIdx,weight);
            points[i]=new Vector3f();
        }
        boneNames=names.toArray(String[]::new);
        var fs=root.getAsJsonArray("faces");faces=new Face[fs.size()];
        for(int i=0;i<faces.length;i++){
            var f=fs.get(i).getAsJsonArray();int a=f.get(0).getAsInt(),b=f.get(1).getAsInt(),c=f.get(2).getAsInt();
            if(a<0||b<0||c<0||a>=vertices.length||b>=vertices.length||c>=vertices.length)throw new IllegalArgumentException("Invalid surface index");
            for(int uv=4;uv<10;uv++){float value=f.get(uv).getAsFloat();if(!Float.isFinite(value)||value<0||value>1)throw new IllegalArgumentException("Invalid skin UV");}
            faces[i]=new Face(a,b,c,ConsumeAnatomy.named(boneNames[vertices[a].aIdx],0),f.get(4).getAsFloat(),f.get(5).getAsFloat(),f.get(6).getAsFloat(),f.get(7).getAsFloat(),f.get(8).getAsFloat(),f.get(9).getAsFloat());
        }
    }
    private void collect(GeoBone bone,PoseStack pose,boolean hidden,BoneSlot[] slots,boolean[] loaded){
        pose.pushPose();RenderUtil.prepMatrixForBone(pose,bone);
        Integer idx=boneIndices.get(bone.getName());
        if(idx!=null){
            var slot=slots[idx];
            slot.transform.set(pose.last().pose());
            slot.hidden=hidden||bone.isHidden();
            slot.joint=com.codex.blacklight.animation.RigidSkinning.Joint.from(slot.transform);
            loaded[idx]=true;
        }
        for(var child:bone.getChildBones())collect(child,pose,hidden||bone.isHidingChildren(),slots,loaded);
        pose.popPose();
    }
    public void render(GeoBone root,PoseStack pose,VertexConsumer out,int light,int overlay,int tint){
        var s=SCRATCH.get();
        s.ensure(boneNames.length);
        s.pose.setIdentity();
        collect(root,s.pose,false,s.slots,s.loaded);
        // Reuse scratch vertices: this runs for every visible creature on every frame.
        var q=s.q;
        var real=s.real;var dual=s.dual;
        for(int i=0;i<vertices.length;i++){
            var v=vertices[i];
            if(!s.loaded[v.aIdx]||!s.loaded[v.bIdx])throw new IllegalStateException("Missing skin joint "+boneNames[v.aIdx]+" / "+boneNames[v.bIdx]);
            var a=s.slots[v.aIdx];var b=s.slots[v.bIdx];
            if(rigidSkinning&&a.joint.rigid()&&b.joint.rigid())
                com.codex.blacklight.animation.RigidSkinning.transform(a.joint,b.joint,v.weight,v.p,points[i],real,dual);
            else { // Deliberate jaw scaling during consumption remains supported.
                a.transform.transformPosition(v.p,points[i]);b.transform.transformPosition(v.p,q);points[i].lerp(q,v.weight);
            }
            hidden[i]=v.weight<.5F?a.hidden:b.hidden;
        }
        var edge=s.edge;var normal=s.normal;
        var anatomyConsumer=out instanceof ConsumeAnatomy.Consumer c?c:null;
        var poseLast=pose.last();
        for(var f:faces){
            if(hidden[f.a]||hidden[f.b]||hidden[f.c])continue;
            var a=points[f.a];var b=points[f.b];var c=points[f.c];b.sub(a,edge);c.sub(a,normal);edge.cross(normal,normal);
            if(normal.lengthSquared()<1e-12F)continue;normal.normalize();
            if(anatomyConsumer!=null)anatomyConsumer.anatomy(f.anatomy);
            emit(out,poseLast,a,normal,f.au,f.av,tint,overlay,light);
            emit(out,poseLast,b,normal,f.bu,f.bv,tint,overlay,light);
            emit(out,poseLast,c,normal,f.cu,f.cv,tint,overlay,light);
            emit(out,poseLast,c,normal,f.cu,f.cv,tint,overlay,light);
        }
    }
    private static void emit(VertexConsumer out,PoseStack.Pose pose,Vector3f p,Vector3f normal,float u,float v,int color,int overlay,int light){
        out.addVertex(pose,p.x,p.y,p.z).setColor(color).setUv(u,v).setOverlay(overlay).setLight(light).setNormal(pose,normal.x,normal.y,normal.z);
    }
}
