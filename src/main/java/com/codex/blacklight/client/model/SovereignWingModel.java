package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.SovereignWingMotion;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import org.joml.Quaternionf;
import org.joml.Matrix4f;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Cached skinned surfaces; file IO and vertex construction never occur in the render loop. */
public final class SovereignWingModel implements WingSurface {
    private static final net.minecraft.resources.ResourceLocation COLOR_TEX=new net.minecraft.resources.ResourceLocation("blacklight","textures/sovereign_wings.png");
    private static final net.minecraft.resources.ResourceLocation GLOW_TEX=new net.minecraft.resources.ResourceLocation("blacklight","textures/sovereign_wings_emissive.png");
    private record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz,Bone a,Bone b,float blend,byte rootSide){}
    private static final class Bone {
        final Quaternionf[] folded={new Quaternionf(),new Quaternionf()};
        String name;Vector3f pivot;Bone parent;List<Vector3f> path=new ArrayList<>();
        final Matrix4f frame=new Matrix4f(),skin=new Matrix4f();
        byte rootGroup;
    }
    private static final Vector3f ZERO_VEC=new Vector3f();
    private final Map<String,Bone> bones=new LinkedHashMap<>();
    private final Map<String,List<Vector3f>> roots=new HashMap<>();
    private final List<Vertex> mesh=new ArrayList<>();
    private float[] prepared, viewPrepared;
    private Vector3f leftRootBase, rightRootBase;
    private Bone mountBone, leftRootBone, rightRootBone;
    private final float[][] shadowBoxes=new float[3][];
    private final Matrix4f tmpMat=new Matrix4f();
    private final org.joml.Matrix3f tmpNorm=new org.joml.Matrix3f();
    private final Vector3f scratchP=new Vector3f(), scratchOther=new Vector3f(), scratchN=new Vector3f();
    private static final int[][] FACES={{0,3,2,1},{4,5,6,7},{0,4,7,3},{1,2,6,5},{0,1,5,4},{3,7,6,2}};
    private static final String[] DIRECTIONS={"north","south","west","east","down","up"};
    public SovereignWingModel(){
        try(var in=getClass().getResourceAsStream("/assets/blacklight/wing_models/sovereign_wings.json")){
            if(in==null)throw new IllegalStateException("Missing sovereign wing model");
            var data=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            for(var item:data.getAsJsonArray("bones")){
                var json=item.getAsJsonObject();var b=new Bone();b.name=json.get("name").getAsString();b.pivot=vec(json.getAsJsonArray("pivot"));
                b.pivot.div(16);
                b.rootGroup=b.name.equals("wing_mount")?(byte)0:(byte)(b.name.startsWith("left")?1:2);
                if(!json.get("parent").isJsonNull())b.parent=bones.get(json.get("parent").getAsString());
                for(int order=0;order<2;order++){
                    var q=data.getAsJsonObject("fold_poses").getAsJsonObject(order==0?"left_over":"right_over").getAsJsonArray(b.name);
                    b.folded[order].set(q.get(0).getAsFloat(),q.get(1).getAsFloat(),q.get(2).getAsFloat(),q.get(3).getAsFloat()).normalize();
                }
                bones.put(b.name,b);
            }
            mountBone=bones.get("wing_mount");
            for(var b:bones.values()){
                if(leftRootBone==null&&b.name.startsWith("left"))leftRootBone=b;
                else if(rightRootBone==null&&b.name.startsWith("right"))rightRootBone=b;
            }
            if(leftRootBone==null)leftRootBone=mountBone;
            if(rightRootBone==null)rightRootBone=mountBone;
            if(data.has("skin_paths"))for(var entry:data.getAsJsonObject("skin_paths").entrySet())
                for(var point:entry.getValue().getAsJsonArray())bones.get(entry.getKey()).path.add(vec(point.getAsJsonArray()).div(16));
            if(data.has("root_paths"))for(var entry:data.getAsJsonObject("root_paths").entrySet()){
                var path=new ArrayList<Vector3f>();
                for(var point:entry.getValue().getAsJsonArray())path.add(vec(point.getAsJsonArray()).div(16));
                roots.put(entry.getKey(),path);
            }
            leftRootBase=roots.containsKey("left_root")&&!roots.get("left_root").isEmpty()?roots.get("left_root").get(0):ZERO_VEC;
            rightRootBase=roots.containsKey("right_root")&&!roots.get("right_root").isEmpty()?roots.get("right_root").get(0):ZERO_VEC;
            for(var item:data.getAsJsonArray("elements")){
                var e=item.getAsJsonObject();var bone=bones.get(e.get("_parent").getAsString());
                if(e.has("type")&&e.get("type").getAsString().equals("mesh")){addSurface(e);continue;}
                var a=vec(e.getAsJsonArray("from"));var b=vec(e.getAsJsonArray("to"));var origin=vec(e.getAsJsonArray("origin"));
                var angles=e.getAsJsonArray("rotation");
                var rotation=new Quaternionf().rotationXYZ((float)Math.toRadians(angles.get(0).getAsFloat()),(float)Math.toRadians(angles.get(1).getAsFloat()),(float)Math.toRadians(angles.get(2).getAsFloat()));
                Vector3f[] raw={new Vector3f(a.x,a.y,a.z),new Vector3f(b.x,a.y,a.z),new Vector3f(b.x,b.y,a.z),new Vector3f(a.x,b.y,a.z),new Vector3f(a.x,a.y,b.z),new Vector3f(b.x,a.y,b.z),new Vector3f(b.x,b.y,b.z),new Vector3f(a.x,b.y,b.z)};
                var posed=new Vector3f[8];for(int i=0;i<8;i++)posed[i]=new Vector3f(raw[i]).sub(origin).rotate(rotation).add(origin).div(16);
                boolean skin=e.has("_skin")&&e.get("_skin").getAsBoolean();
                for(int f=0;f<6;f++){
                    int[] corners=FACES[f];var uv=e.getAsJsonObject("faces").getAsJsonObject(DIRECTIONS[f]).getAsJsonArray("uv");
                    float u0=uv.get(0).getAsFloat(),v0=uv.get(1).getAsFloat(),u1=uv.get(2).getAsFloat(),v1=uv.get(3).getAsFloat();
                    int ax=f<2?0:f<4?2:0,ay=f<4?1:2;
                    var n=new Vector3f(posed[corners[1]]).sub(posed[corners[0]]).cross(new Vector3f(posed[corners[2]]).sub(posed[corners[0]])).normalize();
                    for(int index:corners){var point=posed[index];float fu=(raw[index].get(ax)-a.get(ax))/(b.get(ax)-a.get(ax)),fv=(raw[index].get(ay)-a.get(ay))/(b.get(ay)-a.get(ay));
                        Bone first=bone,second=bone;float blend=0;
                        if(e.has("_root_skin")){
                            // Attachment tissue follows the body frame only. The outer
                            // spars articulate around the overlapping root hinge.
                            first=bones.get("wing_mount");second=bones.get(e.get("_root_skin").getAsString());blend=0;
                        }else if(e.has("_shoulder_skin")){
                            // The mantle is part of the scapula, not the swinging arm.
                            // Blending its low corners onto Arm_R/L collapsed the cap
                            // as the arms opened. The native upper-arm surface still
                            // bends normally underneath this fixed shoulder crown.
                            first=bones.get("wing_mount");second=bones.get(e.get("_shoulder_skin").getAsString()+"_root");
                            blend=0;
                        }else if(skin){
                            float near=Float.MAX_VALUE,next=Float.MAX_VALUE;
                            String side=bone.name.startsWith("left")?"left":"right";
                            for(var candidate:bones.values()){
                                if(!candidate.name.startsWith(side)||candidate.path.size()<2)continue;
                                float d=distance(point,candidate.path);
                                if(d<near){second=first;next=near;first=candidate;near=d;}
                                else if(d<next){second=candidate;next=d;}
                            }
                            blend=near+next>.00001F?near/(near+next):.5F;
                        }
                        byte sideRoot=(first.name.equals("wing_mount")&&second.name.endsWith("_root"))?(byte)(second.name.startsWith("left")?1:2):0;
                        mesh.add(new Vertex(point.x,point.y,point.z,(u0+(u1-u0)*fu)/256,(v1-(v1-v0)*fv)/256,n.x,n.y,n.z,first,second,blend,sideRoot));}
                }
            }
            prepared=new float[mesh.size()*6];viewPrepared=new float[prepared.length];
            buildShadowBoxes();
        }catch(Exception ex){throw new IllegalStateException("Could not load Sovereign Wings",ex);}
    }
    private void buildShadowBoxes(){
        float[] minX={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minY={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minZ={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] maxX={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxY={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxZ={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        for(var v:mesh){
            int g=v.a.rootGroup;
            if(v.x<minX[g])minX[g]=v.x; if(v.x>maxX[g])maxX[g]=v.x;
            if(v.y<minY[g])minY[g]=v.y; if(v.y>maxY[g])maxY[g]=v.y;
            if(v.z<minZ[g])minZ[g]=v.z; if(v.z>maxZ[g])maxZ[g]=v.z;
        }
        for(int g=0;g<3;g++)if(minX[g]<=maxX[g]){
            float[] box=new float[24*6];int w=0;
            w=sq(box,w,-1,0,0,minX[g],minY[g],minZ[g],minX[g],minY[g],maxZ[g],minX[g],maxY[g],maxZ[g],minX[g],maxY[g],minZ[g]);
            w=sq(box,w, 1,0,0,maxX[g],minY[g],maxZ[g],maxX[g],minY[g],minZ[g],maxX[g],maxY[g],minZ[g],maxX[g],maxY[g],maxZ[g]);
            w=sq(box,w, 0,-1,0,minX[g],minY[g],minZ[g],maxX[g],minY[g],minZ[g],maxX[g],minY[g],maxZ[g],minX[g],minY[g],maxZ[g]);
            w=sq(box,w, 0, 1,0,minX[g],maxY[g],maxZ[g],maxX[g],maxY[g],maxZ[g],maxX[g],maxY[g],minZ[g],minX[g],maxY[g],minZ[g]);
            w=sq(box,w, 0,0,-1,maxX[g],minY[g],minZ[g],minX[g],minY[g],minZ[g],minX[g],maxY[g],minZ[g],maxX[g],maxY[g],minZ[g]);
            sq(box,w, 0,0, 1,minX[g],minY[g],maxZ[g],maxX[g],minY[g],maxZ[g],maxX[g],maxY[g],maxZ[g],minX[g],maxY[g],maxZ[g]);
            shadowBoxes[g]=box;
        }
    }
    private static int sq(float[] dst,int w,float nx,float ny,float nz,float x0,float y0,float z0,float x1,float y1,float z1,float x2,float y2,float z2,float x3,float y3,float z3){
        float[][] pts={{x0,y0,z0},{x1,y1,z1},{x2,y2,z2},{x3,y3,z3}};
        for(var p:pts){dst[w++]=p[0];dst[w++]=p[1];dst[w++]=p[2];dst[w++]=nx;dst[w++]=ny;dst[w++]=nz;}
        return w;
    }
    private void addSurface(JsonObject element){
        var points=element.getAsJsonObject("vertices");var weights=element.getAsJsonObject("_weights");
        for(var value:element.getAsJsonObject("faces").entrySet()){
            var face=value.getValue().getAsJsonObject();var corners=face.getAsJsonArray("vertices");
            if(corners.size()<3||corners.size()>4)throw new IllegalArgumentException("Wing surface requires triangles or quads");
            var a=vec(points.getAsJsonArray(corners.get(0).getAsString()));
            var b=vec(points.getAsJsonArray(corners.get(1).getAsString()));
            var c=vec(points.getAsJsonArray(corners.get(2).getAsString()));
            var normal=b.sub(a).cross(c.sub(a));
            if(normal.lengthSquared()<1e-12F)throw new IllegalArgumentException("Degenerate wing surface");
            normal.normalize();
            for(int i=0;i<4;i++){
                // Minecraft's entity buffer consumes quads; repeat the third corner
                // to emit a triangle without an extra visible diagonal surface.
                String key=corners.get(Math.min(i,corners.size()-1)).getAsString();
                var point=vec(points.getAsJsonArray(key)).div(16);var uv=face.getAsJsonObject("uv").getAsJsonArray(key);
                var weight=weights.getAsJsonArray(key);var first=bones.get(weight.get(0).getAsString());var second=bones.get(weight.get(1).getAsString());
                float blend=weight.get(2).getAsFloat();
                if(first==null||second==null||!Float.isFinite(blend)||blend<0||blend>1)throw new IllegalArgumentException("Invalid wing skin weights");
                byte sideRoot=(first.name.equals("wing_mount")&&second.name.endsWith("_root"))?(byte)(second.name.startsWith("left")?1:2):0;
                mesh.add(new Vertex(point.x,point.y,point.z,uv.get(0).getAsFloat()/256,uv.get(1).getAsFloat()/256,
                        normal.x,normal.y,normal.z,first,second,blend,sideRoot));
            }
        }
    }
    private static Vector3f vec(JsonArray a){return new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());}
    private static float distance(Vector3f point,List<Vector3f> path){
        float best=Float.MAX_VALUE;
        for(int i=1;i<path.size();i++){
            var a=path.get(i-1);var delta=new Vector3f(path.get(i)).sub(a);
            float t=com.codex.blacklight.forge.WingMath.clamp(new Vector3f(point).sub(a).dot(delta)/Math.max(.000001F,delta.lengthSquared()),0,1);
            best=Math.min(best,point.distance(delta.mul(t).add(a)));
        }
        return best;
    }
    /** Evaluate once per actor, reuse the same deformed surface for colour and emission. */
    public void prepare(SovereignWingMotion.Pose motion,Vector3f strokeAxis,float deployment,float air,int foldVariant){
        for(var bone:bones.values()){
            var parent=bone.parent==null?ZERO_VEC:bone.parent.pivot;
            if(bone.parent==null)bone.frame.identity();else bone.frame.set(bone.parent.frame);
            bone.frame.translate(bone.pivot.x-parent.x,bone.pivot.y-parent.y,bone.pivot.z-parent.z);
            bone.frame.rotate(SovereignWingMotion.articulation(bone.name,motion,strokeAxis,air,bone.folded[foldVariant&1]));
            bone.skin.set(bone.frame).translate(-bone.pivot.x,-bone.pivot.y,-bone.pivot.z);
            if(bone.rootGroup!=0){
                var base=bone.rootGroup==1?leftRootBase:rightRootBase;
                // Each wing emerges from its own embedded tissue root. Scaling the
                // whole accessory about the spine would pull both roots off the skin.
                float growth=com.codex.blacklight.animation.WingMorphTimeline.growth(bone.name,deployment);
                tmpMat.translation(base).scale(growth).translate(-base.x,-base.y,-base.z).mul(bone.skin,bone.skin);
            }
        }
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var p=scratchP;var other=scratchOther;var n=scratchN;int at=0;
        float capScale=Math.min(1,deployment*4);
        for(var v:mesh){
            v.a.skin.transformPosition(v.x,v.y,v.z,p);
            if(v.rootSide!=0){
                var base=v.rootSide==1?leftRootBase:rightRootBase;
                p.sub(base).mul(capScale).add(base);
            }
            if(v.blend>0){v.b.skin.transformPosition(v.x,v.y,v.z,other);p.lerp(other,v.blend);}
            v.a.skin.transformDirection(v.nx,v.ny,v.nz,n);
            if(v.blend>0){v.b.skin.transformDirection(v.nx,v.ny,v.nz,other);n.lerp(other,v.blend);}
            n.normalize();prepared[at++]=p.x;prepared[at++]=p.y;prepared[at++]=p.z;
            prepared[at++]=n.x;prepared[at++]=n.y;prepared[at++]=n.z;
        }
    }
    /** Posed endpoints let the wake originate on the actual mesh, even while banking. */
    public Vector3f tip(String side,int number){
        var bone=bones.get(side+"_tip_"+number);
        return bone.skin.transformPosition(new Vector3f(bone.path.get(bone.path.size()-1)));
    }
    /** Deformed outer spar, from the shoulder hinge to its tip. */
    public Vector3f[] leadingEdge(String side){
        var points=new ArrayList<Vector3f>();
        for(String part:new String[]{"rib","arch","finger","tip"}){
            var bone=bones.get(side+"_"+part+"_1");
            for(var point:bone.path)points.add(bone.skin.transformPosition(new Vector3f(point)));
        }
        return points.toArray(Vector3f[]::new);
    }
    /** Same camera-space surface for both passes; do not allocate vectors per emitted vertex. */
    public void prepareRender(PoseStack stack){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass())return;
        var pose=stack.last();var p=scratchP;var n=scratchN;
        for(int at=0;at<prepared.length;at+=6){
            pose.pose().transformPosition(prepared[at],prepared[at+1],prepared[at+2],p);
            pose.normal().transform(prepared[at+3],prepared[at+4],prepared[at+5],n);
            viewPrepared[at]=p.x;viewPrepared[at+1]=p.y;viewPrepared[at+2]=p.z;
            viewPrepared[at+3]=n.x;viewPrepared[at+4]=n.y;viewPrepared[at+5]=n.z;
        }
    }
    public void render(PoseStack stack,VertexConsumer output,int light){
        int at=0;
        for(var v:mesh){
            output.vertex(viewPrepared[at],viewPrepared[at+1],viewPrepared[at+2],1,1,1,1,v.u,v.v,
                    OverlayTexture.NO_OVERLAY,light,viewPrepared[at+3],viewPrepared[at+4],viewPrepared[at+5]);at+=6;
        }
    }
    @Override public void draw(PoseStack stack,net.minecraft.client.renderer.MultiBufferSource buffers,int light){
        if(com.codex.blacklight.client.ShaderPackCompat.shadowPass()){
            var out=buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(COLOR_TEX));
            var base=stack.last().pose();
            Bone[] groupBones={mountBone,leftRootBone,rightRootBone};
            for(int g=0;g<3;g++){
                float[] box=shadowBoxes[g];Bone b=groupBones[g];
                if(box==null||b==null)continue;
                tmpMat.set(base).mul(b.skin);tmpMat.normal(tmpNorm);
                float m00=tmpMat.m00(),m10=tmpMat.m10(),m20=tmpMat.m20(),m30=tmpMat.m30();
                float m01=tmpMat.m01(),m11=tmpMat.m11(),m21=tmpMat.m21(),m31=tmpMat.m31();
                float m02=tmpMat.m02(),m12=tmpMat.m12(),m22=tmpMat.m22(),m32=tmpMat.m32();
                float n00=tmpNorm.m00(),n10=tmpNorm.m10(),n20=tmpNorm.m20();
                float n01=tmpNorm.m01(),n11=tmpNorm.m11(),n21=tmpNorm.m21();
                float n02=tmpNorm.m02(),n12=tmpNorm.m12(),n22=tmpNorm.m22();
                for(int k=0;k<box.length;k+=6){
                    float vx=box[k],vy=box[k+1],vz=box[k+2],vnx=box[k+3],vny=box[k+4],vnz=box[k+5];
                    out.vertex(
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
        render(stack,buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(COLOR_TEX)),light);
        render(stack,buffers.getBuffer(net.minecraft.client.renderer.RenderType.eyes(GLOW_TEX)),net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
    }
}
