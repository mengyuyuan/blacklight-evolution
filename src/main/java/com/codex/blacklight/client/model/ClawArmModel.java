package com.codex.blacklight.client.model;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.animation.BiomassSurface;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Blender surfaces authored in the Blacklight skeleton's joint-local space. */
public final class ClawArmModel extends Model {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(
            new ResourceLocation(BlacklightNeoMod.MOD_ID, "claw_arm"), "main");
    private record Triangle(float[][] points, float[][] normals, int color, int[] vertices, float[][] uv, boolean emissive) { }
    private record Position(int x, int y, int z) {
        Position(float[] p) { this(Float.floatToIntBits(p[0]), Float.floatToIntBits(p[1]), Float.floatToIntBits(p[2])); }
    }
    private record Surface(BiomassSurface.Vertex[] vertices, float[] posed, float[] opacity,
                           float[] xyz, float[] wristWeights) {
        Surface(BiomassSurface.Vertex[] vertices) {
            this(vertices, new float[vertices.length*6], new float[vertices.length],
                    new float[vertices.length*3], new float[vertices.length]);
            for (int i=0; i<vertices.length; i++) {
                wristWeights[i]=wristWeight(vertices[i].y());
            }
        }
    }
    private final Map<String, Triangle[]> joints = new HashMap<>();
    private final Map<String, RestMesh> rest = new HashMap<>();

    /** Segregate solid and raised emissive triangles once. Indices in the dynamic mesh stay unchanged. */
    /** Fold one material into a compact list of shared positions. The original per-corner
     * UVs and vertex normals remain authoritative, including any future smooth meshes. */
    private record RestBatch(Triangle[] faces, int[] at, float[] source, float[] xyz, boolean flat,
                             int[] records, float[] normals, Wrist wrist, int[] vertexIds, int[] faceIds) {
        static RestBatch bake(Triangle[] faces, int[] faceIds, int vertices, boolean textured) {
            int[] indices = new int[vertices];
            java.util.Arrays.fill(indices,-1);
            int[] at = new int[faces.length*3];
            float[] p = new float[vertices*3];
            int count=0, i=0;
            boolean flat=true;
            for (var face : faces) {
                for (int v=0; v<3; v++) {
                    int vertex=face.vertices[v];
                    if (indices[vertex]<0) {
                        indices[vertex]=count;
                        System.arraycopy(face.points[v],0,p,count,3);
                        count+=3;
                    }
                    at[i++]=indices[vertex];
                    if (v>0 && !java.util.Arrays.equals(face.normals[0],face.normals[v])) flat=false;
                }
            }
            int[] records = null;
            float[] normals = null;
            if (flat) {
                records = new int[faces.length*10];
                normals = new float[faces.length*3];
                for (int f=0; f<faces.length; f++) {
                    var face = faces[f];
                    var uv = textured ? face.uv : SOLID_UV;
                    for (int v=0; v<3; v++) {
                        int base = f*10+v*3;
                        records[base] = at[f*3+v];
                        records[base+1] = Float.floatToRawIntBits(uv[v][0]);
                        records[base+2] = Float.floatToRawIntBits(uv[v][1]);
                    }
                    int color = textured ? -1 : face.color;
                    records[f*10+9] = color&0xff00ff00 | (color&255)<<16 | (color>>>16&255);
                    System.arraycopy(face.normals[0],0,normals,f*3,3);
                }
            }
            var source=java.util.Arrays.copyOf(p,count);
            int[] ids=new int[count/3];
            for (int v=0;v<indices.length;v++) if (indices[v]>=0) ids[indices[v]/3]=v;
            return new RestBatch(faces,at,source,new float[count],flat,records,normals,
                    flat ? Wrist.bake(source,normals) : null,ids,faceIds);
        }
    }
    private static float wristWeight(float y) {
        float w=net.minecraft.util.Mth.clamp((y-.28F)/.10F,0,1);
        return w*w*(3-2*w);
    }

    // Stable geometry can bend throughout flight. The attack shape, when
    // present, normalizes even at identity. Retain both normal sources.
    private record Wrist(float[] weights, float[] unit, int[] packed, float[] terms) {
        static Wrist bake(float[] source, float[] raw) {
            var weights=new float[source.length/3];
            for(int i=0;i<weights.length;i++) weights[i]=wristWeight(source[i*3+1]);
            var unit=new float[raw.length];
            var v=new org.joml.Vector3f();
            for(int i=0;i<raw.length;i+=3) {
                v.set(raw[i],raw[i+1],raw[i+2]).normalize();
                unit[i]=v.x;
                unit[i+1]=v.y;
                unit[i+2]=v.z;
            }
            return new Wrist(weights,unit,new int[raw.length],new float[5*weights.length]);
        }
    }

    private record RestMesh(RestBatch solid, RestBatch glow) {
        static RestMesh split(Triangle[] all, int vertices, boolean textured) {
            int count=0;
            for (var face : all) if (face.emissive) count++;
            Triangle[] solid = new Triangle[all.length-count], glow = new Triangle[count];
            int[] solidIds=new int[solid.length], glowIds=new int[glow.length];
            int a=0,b=0;
            for (int i=0;i<all.length;i++) {
                var face=all[i];
                if (face.emissive) {glowIds[a]=i;glow[a++]=face;}
                else {solidIds[b]=i;solid[b++]=face;}
            }
            return new RestMesh(RestBatch.bake(solid,solidIds,vertices,textured),
                    RestBatch.bake(glow,glowIds,vertices,textured));
        }
    }

    private final Map<String, Surface> surfaces = new HashMap<>();
    private final Map<String, org.joml.Vector3f> anchors = new HashMap<>();
    private ResourceLocation texture = new ResourceLocation("blacklight", "textures/entity/claw_white.png");
    private ResourceLocation emissiveTexture = texture;
    private boolean textured;
    private final java.util.BitSet strikingPlate = new java.util.BitSet();

    public static final float DEPLOYED_GRAB=Float.NEGATIVE_INFINITY;
    private final java.util.BitSet whipTerminal=new java.util.BitSet();

    public boolean hasFaces(String joint,boolean emissive) {
        var mesh=rest.get(joint);
        return mesh!=null && (emissive?mesh.glow:mesh.solid).faces.length!=0;
    }
    public ResourceLocation texture() { return texture; }
    public ResourceLocation emissiveTexture() { return emissiveTexture; }
    public org.joml.Vector3f anchor(String name, org.joml.Vector3f fallback) {
        return new org.joml.Vector3f(anchors.getOrDefault(name, fallback));
    }

    public ClawArmModel(ModelPart unused) {
        this("claw_blender");
    }

    public ClawArmModel(String asset) {
        super(RenderType::entityCutoutNoCull);
        try (var stream = ClawArmModel.class.getResourceAsStream("/assets/blacklight/models/" + asset + ".json")) {
            if (stream == null) throw new IllegalStateException("Missing authored claw mesh");
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            textured = root.has("texture");
            if (textured) texture = new ResourceLocation("blacklight", root.get("texture").getAsString());
            if (root.has("emissiveTexture")) emissiveTexture = new ResourceLocation("blacklight", root.get("emissiveTexture").getAsString());
            if (root.has("anchors")) for (var entry : root.getAsJsonObject("anchors").entrySet()) {
                var p = entry.getValue().getAsJsonArray();
                anchors.put(entry.getKey(), new org.joml.Vector3f(p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()));
            }
            if(asset.equals("form_whipfist"))for(var entry:root.getAsJsonObject("parts").entrySet()){
                if(!com.codex.blacklight.client.renderer.WhipGrabMesh.terminal(entry.getKey()))continue;
                var part=entry.getValue().getAsJsonObject();int first=part.get("start").getAsInt();
                whipTerminal.set(first,first+part.get("count").getAsInt());
            }
            if (asset.equals("form_hammerfists")) {
                for (var entry : root.getAsJsonObject("parts").entrySet()) {
                    var part = entry.getValue().getAsJsonObject();
                    if (!part.get("joint").getAsString().equals("Hand_R")) continue;
                    String name = entry.getKey();
                    if (name.startsWith("Heavy fist mass") || name.startsWith("Broad outer knuckle plate") || name.startsWith("Knuckle bone tip")) {
                        int first = part.get("start").getAsInt();
                        strikingPlate.set(first, first + part.get("count").getAsInt());
                    }
                }
            }
            for (var entry : root.getAsJsonObject("joints").entrySet()) {
                var source = entry.getValue().getAsJsonArray();
                Triangle[] triangles = new Triangle[source.size()];
                var indices = new HashMap<Position, Integer>();
                var unique = new ArrayList<float[]>();
                for (int i = 0; i < triangles.length; i++) {
                    var face = source.get(i).getAsJsonObject();
                    float[][] p = new float[3][3];
                    for (int v = 0; v < 3; v++) for (int axis = 0; axis < 3; axis++)
                        p[v][axis] = face.getAsJsonArray("p").get(v).getAsJsonArray().get(axis).getAsFloat();
                    float ux=p[1][0]-p[0][0], uy=p[1][1]-p[0][1], uz=p[1][2]-p[0][2];
                    float vx=p[2][0]-p[0][0], vy=p[2][1]-p[0][1], vz=p[2][2]-p[0][2];
                    float nx=uy*vz-uz*vy, ny=uz*vx-ux*vz, nz=ux*vy-uy*vx;
                    float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
                    if (len < 1e-8F) throw new IllegalStateException("Degenerate claw face");
                    var c = face.getAsJsonArray("c");
                    int color=0xFF000000 | c.get(0).getAsInt()<<16 | c.get(1).getAsInt()<<8 | c.get(2).getAsInt();
                    float[][] normals=new float[3][3];
                    for(int v=0;v<3;v++) {
                        if(face.has("n")) {
                            var n=face.getAsJsonArray("n").get(v).getAsJsonArray();
                            for(int axis=0;axis<3;axis++)normals[v][axis]=n.get(axis).getAsFloat();
                        } else normals[v]=new float[]{nx/len,ny/len,nz/len};
                    }
                    if(!root.has("approvedProportions")&&asset.equals("form_blade")&&entry.getKey().equals("Hand_R"))for(int v=0;v<3;v++){
                        float sy=BladeShape.lengthScale(p[v][1]);
                        p[v][0]*=BladeShape.WIDTH;p[v][2]*=BladeShape.WIDTH;p[v][1]=BladeShape.length(p[v][1]);
                        var n=normals[v];n[0]/=BladeShape.WIDTH;n[1]/=sy;n[2]/=BladeShape.WIDTH;
                        float size=(float)Math.sqrt(n[0]*n[0]+n[1]*n[1]+n[2]*n[2]);
                        for(int axis=0;axis<3;axis++)n[axis]/=size;
                    }
                    int[] vertices = new int[3];
                    for (int v = 0; v < 3; v++) {
                        Position position = new Position(p[v]);
                        Integer index = indices.get(position);
                        if (index == null) { index = unique.size(); indices.put(position, index); unique.add(p[v]); }
                        vertices[v] = index;
                    }
                    float[][] uv = new float[3][2];
                    for (int v=0;v<3;v++) for(int axis=0;axis<2;axis++)
                        uv[v][axis] = face.has("uv") ? face.getAsJsonArray("uv").get(v).getAsJsonArray().get(axis).getAsFloat() : .5F;
                    triangles[i] = new Triangle(p,normals,color,vertices,uv,face.has("emissive")&&face.get("emissive").getAsBoolean());
                }
                joints.put(entry.getKey(), triangles);
                rest.put(entry.getKey(), RestMesh.split(triangles,unique.size(),textured));
                float length = .08F;
                for (float[] point : unique) length = Math.max(length, Math.abs(point[1]));
                boolean lower = entry.getKey().startsWith("Hand") || entry.getKey().startsWith("Tip");
                var descriptors = new BiomassSurface.Vertex[unique.size()];
                for (int v = 0; v < descriptors.length; v++) {
                    float[] point = unique.get(v);
                    descriptors[v] = BiomassSurface.vertex(point[0], point[1], point[2], length, lower);
                }
                surfaces.put(entry.getKey(), new Surface(descriptors));
            }
            // The whip hook is a separate draw group in the forearm's coordinate
            // system, not another anatomical segment. Both groups must sample
            // the same liquid field at their overlapping attachment surface.
            for (var entry : surfaces.entrySet()) if (entry.getKey().startsWith("Tip_")) {
                String handName = "Hand_" + entry.getKey().substring(4);
                Surface hand = surfaces.get(handName), tip = entry.getValue();
                if (hand == null) continue;
                float extent = .08F;
                for (var vertex : hand.vertices) extent = Math.max(extent, Math.abs(vertex.y()));
                for (var vertex : tip.vertices) extent = Math.max(extent, Math.abs(vertex.y()));
                surfaces.put(handName, sharedDistalSurface(hand, extent));
                surfaces.put(entry.getKey(), sharedDistalSurface(tip, extent));
            }
            com.codex.blacklight.client.animation.FirstPersonPose.prepareWeapon(asset,root);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load Blender claw mesh", e);
        }
    }

    private static Surface sharedDistalSurface(Surface surface, float extent) {
        var vertices = new BiomassSurface.Vertex[surface.vertices.length];
        for (int i = 0; i < vertices.length; i++) {
            var vertex = surface.vertices[i];
            vertices[i] = BiomassSurface.vertex(vertex.x(), vertex.y(), vertex.z(), extent, true);
        }
        return new Surface(vertices, surface.posed, surface.opacity, surface.xyz, surface.wristWeights);
    }

    public static LayerDefinition createLayer() {
        return LayerDefinition.create(new MeshDefinition(), 1, 1);
    }

    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                            int light, int overlay, float progress, float talonLength) {
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,null);
    }

    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta) {
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,wristDelta,Float.POSITIVE_INFINITY);
    }
    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta,float distalLimit) {
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,wristDelta,distalLimit,null);
    }
    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta,float distalLimit,
                             com.codex.blacklight.combat.WeaponAttackScales.Shape hammer) {
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,wristDelta,distalLimit,hammer,BiomassSurface.Frame.stable(progress),0);
    }
    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta,float distalLimit,
                             com.codex.blacklight.combat.WeaponAttackScales.Shape hammer, BiomassSurface.Frame liquid) {
        float time = 0;
        if (liquid != null && liquid.liquid()) {
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            if (minecraft.level != null) time = minecraft.level.getGameTime() + minecraft.getFrameTime();
        }
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,wristDelta,distalLimit,hammer,liquid,time);
    }
    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta,float distalLimit,
                             com.codex.blacklight.combat.WeaponAttackScales.Shape hammer, BiomassSurface.Frame liquid, float time) {
        renderJoint(joint,stack,consumer,light,overlay,progress,talonLength,wristDelta,distalLimit,hammer,liquid,time,false);
    }
    public void renderJoint(String joint, PoseStack stack, VertexConsumer consumer,
                             int light, int overlay, float progress, float talonLength,Matrix4f wristDelta,float distalLimit,
                             com.codex.blacklight.combat.WeaponAttackScales.Shape hammer, BiomassSurface.Frame liquid, float time, boolean emissivePass) {
        var mesh = rest.get(joint);
        if (mesh == null || progress <= .001F || liquid != null && !liquid.visible()) return;
        var part = emissivePass ? mesh.glow : mesh.solid;
        if (part.faces.length == 0) return;
        if (liquid == null) liquid = BiomassSurface.Frame.stable(progress);
        float t=com.codex.blacklight.util.MathCompat.clamp(progress,0,1);
        float sheath=com.codex.blacklight.infection.InfectionTimeline.stage(t,.05F,.70F);
        float blade=com.codex.blacklight.infection.InfectionTimeline.stage(t,.48F,1);
        float width=.08F+.92F*sheath;
        boolean forearm=joint.startsWith("Hand")||joint.startsWith("Tip");
        var capture = emissivePass ? null : com.codex.blacklight.client.renderer.ConsumeBladeContact.current();
        if (capture == null && t == 1F && liquid.flow() == 0F
                && (!forearm || distalLimit == Float.POSITIVE_INFINITY)) {
            int lit = emissivePass ? 0xF000F0 : light;
            if (forearm && hammer!=null && !com.codex.blacklight.combat.WeaponAttackScales.Shape.IDENTITY.equals(hammer)) {
                if (part.flat && drawStrike(part,stack.last(),consumer,overlay,lit,talonLength,wristDelta,hammer))
                    return;
            } else if (!forearm || wristDelta == null) {
                drawRest(part, stack.last(), consumer, overlay, lit, forearm ? talonLength : 1F);
                return;
            } else if (part.flat && drawWrist(part,stack.last(),consumer,overlay,lit,talonLength,wristDelta,hammer!=null))
                return;
        }
        Surface surface = surfaces.get(joint);
        float[] posed = surface.posed;
        // During a morph or grip the liquid field is local to the joint.
        // Sample only this pass's points, while keeping original IDs for
        // clipping the whip and for the paired consume contact recorder.
        for (int i : part.vertexIds) {
            var vertex = surface.vertices[i];
            float y = vertex.y();
            if (forearm && y > .30F) y = .30F + (y - .30F) * blade * talonLength;
            // Fold rear-facing spurs back into the elbow along with the distal tip.
            if (forearm && y < -.04F) y = -.04F + (y + .04F) * blade;
            float coating=BiomassSurface.coating(vertex,liquid);
            float tissueWidth=width+(1-width)*liquid.flow()*coating;
            surface.opacity[i]=1-liquid.flow()+liquid.flow()*coating;
            BiomassSurface.deform(vertex, liquid, time, vertex.x() * tissueWidth, y, vertex.z() * tissueWidth, posed, i * 6);
        }
        // Capture and third-party wrappers require local coordinates. A native
        // quad writer can consume the already posed points without re-running
        // the same wrist, growth and camera transforms for every incident face.
        PoseStack.Pose pose=stack.last();
        var growthPoint=new org.joml.Vector3f();
        var growthNormal=new org.joml.Vector3f();
        float[] xyz=surface.xyz;
        boolean bend=wristDelta!=null && forearm;
        boolean stretch=hammer!=null && forearm;
        // Reuse the strike scratch buffer when the morph path takes over.
        // part.vertexIds follows the same compact order as part.at / 3.
        float[] terms=stretch && part.wrist!=null ? part.wrist.terms : null;
        boolean useAtlas=textured && (emissivePass || !liquid.liquid());
        int lighting=emissivePass ? 0xF000F0 : light;
        try (var page = capture==null ? com.codex.blacklight.client.renderer.ShaderQuads.beginModel(consumer) : null) {
            int termOffset=0;
            for (int i : part.vertexIds) {
                int at=i*6;
                growthPoint.set(posed[at],posed[at+1],posed[at+2]);
                if (terms!=null) {
                    hammer.pointAndNormalTerms(growthPoint,terms,termOffset);
                    termOffset+=5;
                } else if (stretch) hammer.point(growthPoint);
                if (bend) bendPoint(growthPoint,wristDelta,surface.wristWeights[i]);
                if (page!=null) pose.pose().transformPosition(growthPoint);
                xyz[i*3]=growthPoint.x;
                xyz[i*3+1]=growthPoint.y;
                xyz[i*3+2]=growthPoint.z;
            }
            for (int local=0;local<part.faces.length;local++) {
                int faceIndex=part.faceIds[local];
                Triangle face=part.faces[local];
                if(forearm&&(distalLimit==DEPLOYED_GRAB?whipTerminal.get(faceIndex):Math.max(face.points[0][1],Math.max(face.points[1][1],face.points[2][1]))>distalLimit))continue;
                // QUADS require a repeated final vertex for triangular authored surfaces.
                for (int v=0;v<(page==null?4:3);v++) {
                    int corner = Math.min(v,2), index = face.vertices[corner], offset = index * 6;
                    float[] p=face.points[corner];
                    float[] n=face.normals[corner];
                    float x=xyz[index*3],y=xyz[index*3+1],z=xyz[index*3+2];
                    float nx=n[0],ny=n[1],nz=n[2];
                    float wet = posed[offset+3];
                    if (wet > 0) {
                        var vertex = surface.vertices[index];
                        float soften = wet * .24F;
                        nx = nx * (1 - soften) + vertex.radialX() * soften;
                        ny *= 1 - wet * .12F;
                        nz = nz * (1 - soften) + vertex.radialZ() * soften;
                        float normalLength = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (normalLength > 1E-6F) { nx /= normalLength; ny /= normalLength; nz /= normalLength; }
                    }
                    if (stretch) {
                        growthNormal.set(nx,ny,nz);
                        if (terms!=null) {
                            int term=part.at[local*3+corner]/3*5;
                            com.codex.blacklight.combat.WeaponAttackScales.Shape.normal(terms,term,growthNormal);
                        } else hammer.normal(posed[offset],posed[offset+1],posed[offset+2],growthNormal);
                        nx=growthNormal.x;ny=growthNormal.y;nz=growthNormal.z;
                    }
                    if (bend) {
                        float w=surface.wristWeights[index];
                        float rx=wristDelta.m00()*nx+wristDelta.m10()*ny+wristDelta.m20()*nz;
                        float ry=wristDelta.m01()*nx+wristDelta.m11()*ny+wristDelta.m21()*nz;
                        float rz=wristDelta.m02()*nx+wristDelta.m12()*ny+wristDelta.m22()*nz;
                        nx+=(rx-nx)*w;ny+=(ry-ny)*w;nz+=(rz-nz)*w;
                        float length=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
                        if(length>1e-6F){nx/=length;ny/=length;nz/=length;}
                    }
                    int color=useAtlas?0xFFFFFFFF:BiomassSurface.color(face.color,wet,posed[offset+4],posed[offset+5]);
                    color=(Math.round(surface.opacity[index]*255)<<24)|(color&0xFFFFFF);
                    if(capture!=null&&v<3&&(strikingPlate.isEmpty()?face.color==0xff9ca69d:strikingPlate.get(faceIndex))&&surface.opacity[index]>.95F
                            &&capture.wants(faceIndex))
                        com.codex.blacklight.client.renderer.ConsumeBladeContact.vertex(faceIndex,v,
                                new net.minecraft.world.phys.Vec3(p[0],p[1],p[2]),new net.minecraft.world.phys.Vec3(x,y,z));
                    float u=useAtlas ? face.uv[corner][0] : liquid.liquid() ? wet : .5F;
                    float texV=useAtlas ? face.uv[corner][1] : .5F;
                    if (page!=null) {
                        pose.normal().transform(nx,ny,nz,growthNormal);
                        page.vertex(x,y,z,color,u,texV,overlay,lighting,growthNormal.x,growthNormal.y,growthNormal.z);
                    } else {
                        consumer.vertex(pose.pose(),x,y,z).color(color).uv(u,texV)
                                .overlayCoords(overlay).uv2(lighting).normal(pose.normal(),nx,ny,nz).endVertex();
                    }
                }
                if (page!=null) page.closeTriangle();
            }
        }
    }

    static void bendPoint(org.joml.Vector3f v, Matrix4f wrist, float weight) {
        float x=v.x, y=v.y, z=v.z;
        float tx=wrist.m00()*x+wrist.m10()*y+wrist.m20()*z+wrist.m30();
        float ty=wrist.m01()*x+wrist.m11()*y+wrist.m21()*z+wrist.m31();
        float tz=wrist.m02()*x+wrist.m12()*y+wrist.m22()*z+wrist.m32();
        v.set(x+(tx-x)*weight,y+(ty-y)*weight,z+(tz-z)*weight);
    }

    private static final float[][] SOLID_UV={{.5F,.5F},{.5F,.5F},{.5F,.5F}};

    private static boolean drawStrike(RestBatch mesh, PoseStack.Pose pose, VertexConsumer out,
                                      int overlay,int light,float length,Matrix4f bend,
                                      com.codex.blacklight.combat.WeaponAttackScales.Shape shape) {
        try (var batch=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)) {
            if (batch==null) return false;
            var v=new org.joml.Vector3f();
            var src=mesh.source;
            var xyz=mesh.xyz;
            var weights=mesh.wrist.weights;
            var terms=mesh.wrist.terms;
            for (int at=0,index=0; at<src.length; at+=3,index++) {
                float y=src[at+1];
                if(y>.30F) y=.30F+(y-.30F)*length;
                if(y<-.04F) y=-.04F+(y+.04F);
                v.set(src[at],y,src[at+2]);
                shape.pointAndNormalTerms(v,terms,index*5);
                if(bend!=null)bendPoint(v,bend,weights[index]);
                pose.pose().transformPosition(v);
                xyz[at]=v.x;
                xyz[at+1]=v.y;
                xyz[at+2]=v.z;
            }
            var normals=mesh.normals;
            int[] packed=mesh.wrist.packed;
            for (int i=0; i<normals.length; i+=3) {
                // Only flat-shaded meshes reach this path. Reuse a corner's
                // lighting within its triangle when the complete deformation
                // matches, including the wrist. Never merge across hard edges.
                int first=mesh.at[i]/3;
                for (int c=0; c<3; c++) {
                    int id=mesh.at[i+c]/3;
                    if(c!=0 && (bend==null || weights[first]==weights[id])
                            && sameNormalTerms(terms,first*5,id*5)) {
                        packed[i+c]=packed[i];
                        continue;
                    }
                    v.set(normals[i],normals[i+1],normals[i+2]);
                    com.codex.blacklight.combat.WeaponAttackScales.Shape.normal(terms,id*5,v);
                    if(bend==null) {
                        pose.normal().transform(v.x,v.y,v.z,v);
                        packed[i+c]=com.codex.blacklight.client.renderer.ShaderQuads.normal(v.x,v.y,v.z);
                    } else {
                        float x=v.x,y=v.y,z=v.z;
                        float dx=bend.m00()*x+bend.m10()*y+bend.m20()*z-x;
                        float dy=bend.m01()*x+bend.m11()*y+bend.m21()*z-y;
                        float dz=bend.m02()*x+bend.m12()*y+bend.m22()*z-z;
                        packed[i+c]=bendNormal(pose,v,x,y,z,dx,dy,dz,weights[id]);
                    }
                }
            }
            batch.articulated(xyz,mesh.records,packed,overlay,light);
            return true;
        }
    }

    private static boolean sameNormalTerms(float[] terms,int a,int b) {
        return terms[a]==terms[b] && terms[a+1]==terms[b+1] && terms[a+2]==terms[b+2]
                && terms[a+3]==terms[b+3] && terms[a+4]==terms[b+4];
    }

    private static boolean drawWrist(RestBatch mesh, PoseStack.Pose pose, VertexConsumer out,
                                     int overlay, int light, float length, Matrix4f delta, boolean unit) {
        try (var batch=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)) {
            if (batch==null) return false;
            var v=new org.joml.Vector3f();
            var weights=mesh.wrist.weights;
            var src=mesh.source;
            var xyz=mesh.xyz;
            for(int at=0;at<src.length;at+=3) {
                float y=src[at+1];
                if(y>.30F) y=.30F+(y-.30F)*length;
                if(y<-.04F) y=-.04F+(y+.04F);
                v.set(src[at],y,src[at+2]);
                bendPoint(v,delta,weights[at/3]);
                pose.pose().transformPosition(v);
                xyz[at]=v.x;
                xyz[at+1]=v.y;
                xyz[at+2]=v.z;
            }
            // The majority of triangles are wholly on either side of the wrist.
            // A crossing triangle retains the distinct weight of every corner.
            float[] normals=unit?mesh.wrist.unit:mesh.normals;
            int[] packed=mesh.wrist.packed;
            for(int i=0;i<normals.length;i+=3) {
                float nx=normals[i],ny=normals[i+1],nz=normals[i+2];
                float dx=delta.m00()*nx+delta.m10()*ny+delta.m20()*nz-nx;
                float dy=delta.m01()*nx+delta.m11()*ny+delta.m21()*nz-ny;
                float dz=delta.m02()*nx+delta.m12()*ny+delta.m22()*nz-nz;
                float a=weights[mesh.at[i]/3], b=weights[mesh.at[i+1]/3], c=weights[mesh.at[i+2]/3];
                packed[i]=bendNormal(pose,v,nx,ny,nz,dx,dy,dz,a);
                packed[i+1]=b==a?packed[i]:bendNormal(pose,v,nx,ny,nz,dx,dy,dz,b);
                packed[i+2]=c==a?packed[i]:c==b?packed[i+1]:bendNormal(pose,v,nx,ny,nz,dx,dy,dz,c);
            }
            batch.articulated(xyz,mesh.records,packed,overlay,light);
            return true;
        }
    }

    private static int bendNormal(PoseStack.Pose pose, org.joml.Vector3f out, float x,float y,float z,
                                  float dx,float dy,float dz,float weight) {
        x+=dx*weight;
        y+=dy*weight;
        z+=dz*weight;
        float mag=(float)Math.sqrt(x*x+y*y+z*z);
        if(mag>1e-6F) { x/=mag; y/=mag; z/=mag; }
        pose.normal().transform(x,y,z,out);
        return com.codex.blacklight.client.renderer.ShaderQuads.normal(out.x,out.y,out.z);
    }

    private void drawRest(RestBatch mesh, PoseStack.Pose pose, VertexConsumer out,
                          int overlay, int light, float length) {
        if (mesh.faces.length==0) return;
        var m = pose.pose();
        var raw = mesh.source;
        var xyz = mesh.xyz;
        var point = new org.joml.Vector3f();
        for (int p=0; p<raw.length; p+=3) {
            float y=raw[p+1];
            if (y>.30F) y=.30F+(y-.30F)*length;
            m.transformPosition(point.set(raw[p],y,raw[p+2]));
            xyz[p]=point.x; xyz[p+1]=point.y; xyz[p+2]=point.z;
        }
        var normal = new org.joml.Vector3f();
        try (var batch = com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)) {
            if (mesh.flat && batch != null) {
                batch.surface(xyz,mesh.records,mesh.normals,pose,overlay,light);
                return;
            }
            int index=0;
            for (var face : mesh.faces) {
                int color = textured ? 0xFFFFFFFF : face.color;
                var uv = textured ? face.uv : SOLID_UV;
                var n = face.normals[0];
                normal.set(n[0],n[1],n[2]);
                pose.normal().transform(normal);
                for (int i=0;i<4;i++) {
                    int v = Math.min(i,2);
                    int p = mesh.at[index+v];
                    if (!mesh.flat && i>0 && i<3) {
                        n = face.normals[i];
                        normal.set(n[0],n[1],n[2]);
                        pose.normal().transform(normal);
                    }
                    if (batch==null) {
                        out.vertex(xyz[p],xyz[p+1],xyz[p+2],((color>>>16)&255)/255F,((color>>>8)&255)/255F,
                            (color&255)/255F,(color>>>24)/255F,uv[v][0],uv[v][1],overlay,light,normal.x,normal.y,normal.z);
                    } else if (i<3) {
                        batch.vertex(xyz[p],xyz[p+1],xyz[p+2],color,uv[v][0],uv[v][1],overlay,light,
                                normal.x,normal.y,normal.z);
                    } else batch.closeTriangle();
                }
                index+=3;
            }
        }
    }

    private static float smooth(float t){t=com.codex.blacklight.util.MathCompat.clamp(t,0,1);return t*t*(3-2*t);}
    private static float slope(float value,float width){float t=value/width;return t<=0||t>=1?0:6*t*(1-t)/width;}
    private static float integral(float value,float width){
        if(value<=0)return 0;if(value>=width)return value-width*.5F;
        float t=value/width;return width*(t*t*t-.5F*t*t*t*t);
    }

    @Override
    public void renderToBuffer(PoseStack stack, VertexConsumer consumer, int light, int overlay, float red,float green,float blue,float alpha) {
        renderJoint("Hand_R",stack,consumer,light,overlay,1,1);
    }
}
