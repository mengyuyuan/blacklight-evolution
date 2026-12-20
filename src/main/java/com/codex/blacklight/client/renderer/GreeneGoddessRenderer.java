package com.codex.blacklight.client.renderer;

import com.codex.blacklight.entity.GreeneGoddess;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.codex.blacklight.combat.GoddessRig;
import org.joml.Matrix4f;
import java.io.*;
import com.codex.blacklight.util.PackedGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

/** Rigid groups and sampled world-space joint transforms exported from Greene-second-form.blend. */
public final class GreeneGoddessRenderer extends EntityRenderer<GreeneGoddess> {
    private static final ResourceLocation MESH = new ResourceLocation("blacklight","models/greene_fullbody.mesh.gz");
    private static final ResourceLocation COLONY = new ResourceLocation("blacklight","models/greene_outbreak_fullbody.mesh.gz");
    private final ResourceLocation mesh;
    private final ResourceLocation bodySkin;
    private static final ResourceLocation OUTBREAK_SKIN = new ResourceLocation("blacklight","textures/entity/greene_goddess_tissue.png");
    private static final ResourceLocation SKIN = new ResourceLocation("blacklight","textures/entity/greene_goddess.png");
    record Group(float[] transforms, float[] vertices, int[] colors, int skin, int carrier, int joint) {}
    private volatile Group[] groups;
    private Group[] jointOrder;
    private float[][] coreShadowBoxes;
    private static final int[] SHADOW_COLORS = new int[24];
    static { java.util.Arrays.fill(SHADOW_COLORS, -1); }
    private GoddessJaw jaw;
    private final GoddessLimbFlow.Profile[] flows=new GoddessLimbFlow.Profile[3];
    private final GoddessLimbFlow.WetSurface liquidSheen=new GoddessLimbFlow.WetSurface();
    private final Quaternionf from=new Quaternionf(), to=new Quaternionf();
    private final org.joml.Matrix4f transform=new org.joml.Matrix4f();
    private final org.joml.Matrix4f groupPose=new org.joml.Matrix4f();
    private final org.joml.Matrix3f groupNormal=new org.joml.Matrix3f();
    private final org.joml.Matrix3f tmpNormal=new org.joml.Matrix3f();
    private org.joml.Matrix3f[] offsetNormals=new org.joml.Matrix3f[0];
    private boolean[] offsetNormalValid=new boolean[0];
    private java.util.concurrent.CompletableFuture<Void> loading;
    private boolean failed;
    void warm(){
        if(groups==null && !failed && loading==null)loading=java.util.concurrent.CompletableFuture.runAsync(this::load,net.minecraft.Util.backgroundExecutor());
    }
    private boolean ensureLoaded(){
        if(groups!=null)return true;
        if(failed)return false;
        warm();
        if(loading==null)return groups!=null;
        try{
            loading.join();
            return groups!=null;
        }catch(RuntimeException ex){
            failed=true;
            com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Greene goddess mesh unavailable",ex);
            return false;
        }finally{loading=null;}
    }
    private int frames, fps;

    public GreeneGoddessRenderer(EntityRendererProvider.Context context) { this(context,false); }
    GreeneGoddessRenderer(EntityRendererProvider.Context context,boolean outbreak) {
        super(context);mesh=outbreak?COLONY:MESH;bodySkin=outbreak?OUTBREAK_SKIN:SKIN;
    }
    @Override public ResourceLocation getTextureLocation(GreeneGoddess entity) { return SKIN; }
    @Override public void render(GreeneGoddess entity,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(180-yaw));
        draw(entity.tickCount+partial,stack,buffers,light,OverlayTexture.NO_OVERLAY);
        stack.popPose();
        super.render(entity,yaw,partial,stack,buffers,light);
    }

    private void load() {
        var manager=Minecraft.getInstance().getResourceManager();
        try {
            var in = java.nio.ByteBuffer.wrap(PackedGeometry.read(manager.open(mesh)));
            if(in.getInt()!=0x47464d31) throw new IOException("Unknown Greene mesh version");
            int groupsCount = in.getInt();
            frames = in.getInt();
            fps = in.getInt();
            if (groupsCount < 1 || frames < 1 || fps < 1
                    || 4L + frames * 28L > in.remaining() / groupsCount)
                throw new IOException("Invalid body animation dimensions");
            var parts = new Group[groupsCount];
            for(int p=0;p<parts.length;p++) {
                int count = in.getInt();
                if (count < 0 || count * 36L + frames * 28L > in.remaining())
                    throw new IOException("Invalid body group size");
                float[] transforms=new float[frames*7], vertices=new float[count*8];
                int[] colors=new int[count];
                in.asFloatBuffer().get(transforms);
                in.position(in.position() + transforms.length * Float.BYTES);
                for(int i=0;i<count;i++) {
                    for(int c=0;c<8;c++) vertices[8*i+c]=in.getFloat();
                    colors[i]=in.getInt();
                }
                int skinIndex=-1;
                if(p>=35 && vertices.length>0){
                    float u=0,vv=0;for(int i=0;i<count;i++){u+=vertices[i*8+3];vv+=vertices[i*8+4];}
                    int col=(int)(2*u/count),row=(int)(4*vv/count);skinIndex=col+2*row;
                    for(int i=0;i<count;i++){vertices[i*8+3]=vertices[i*8+3]*2-col;vertices[i*8+4]=vertices[i*8+4]*4-row;}
                }
                parts[p]=new Group(transforms,vertices,colors,skinIndex,mesh.equals(COLONY)?GoddessRig.carrier(p):0,p);
            }
            jointOrder=parts.clone();
            coreShadowBoxes=buildCoreShadowBoxes(jointOrder);
            if(mesh.equals(COLONY)){
                jaw=new GoddessJaw(parts[0]);
                parts=expandedColony(parts);
                for(int stage=0;stage<3;stage++)flows[stage]=GoddessLimbFlow.bind(parts,stage);
            }
            java.util.Arrays.sort(parts,java.util.Comparator.comparingInt(Group::skin));groups=parts;
        } catch(IOException | java.nio.BufferUnderflowException e) { throw new IllegalStateException("Cannot load the Greene full-body mesh",e); }
    }
    private Group[] expandedColony(Group[] original){
        var expanded=java.util.Arrays.copyOf(original,GreeneColonies.JOINTS);
        int index=original.length;var q=new Quaternionf();var anchor=new org.joml.Vector3f();
        for(var a:GreeneColonies.GROUPS){
            var owner=original[a.owner()].transforms();var donor=original[a.source()].transforms();
            var delta=new float[3*frames];
            for(int f=0;f<frames;f++){
                int i=f*7;
                q.set(owner[i+3],owner[i+4],owner[i+5],owner[i+6]);
                anchor.set(a.x(),a.y(),a.z()).rotate(q);
                delta[f*3]=anchor.x+owner[i]-donor[i];
                delta[f*3+1]=anchor.y+owner[i+1]-donor[i+1];
                delta[f*3+2]=anchor.z+owner[i+2]-donor[i+2];
            }
            for(int j=0;j<12;j++){
                var src=original[a.source()+j];var t=src.transforms().clone();
                for(int f=0;f<frames;f++)for(int d=0;d<3;d++)t[f*7+d]+=delta[f*3+d];
                expanded[index]=new Group(t,src.vertices(),src.colors(),src.skin(),a.owner(),index);
                index++;
            }
        }
        return expanded;
    }
    private static float[][] buildCoreShadowBoxes(Group[] jointOrder) {
        int coreCount = Math.min(35, jointOrder.length);
        float[][] boxes = new float[coreCount][];
        for (int j = 0; j < coreCount; j++) {
            float[] v = jointOrder[j].vertices();
            if (v.length < 8) continue;
            float x0 = Float.POSITIVE_INFINITY, y0 = Float.POSITIVE_INFINITY, z0 = Float.POSITIVE_INFINITY;
            float x1 = Float.NEGATIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY, z1 = Float.NEGATIVE_INFINITY;
            for (int k = 0; k < v.length; k += 8) {
                float x = v[k], y = v[k + 1], z = v[k + 2];
                if (x < x0) x0 = x; if (x > x1) x1 = x;
                if (y < y0) y0 = y; if (y > y1) y1 = y;
                if (z < z0) z0 = z; if (z > z1) z1 = z;
            }
            float[] box = new float[24 * 8];
            int w = 0;
            w = writeBoxFace(box, w, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
            w = writeBoxFace(box, w,  1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
            w = writeBoxFace(box, w,  0,-1, 0, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
            w = writeBoxFace(box, w,  0, 1, 0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0);
            w = writeBoxFace(box, w,  0, 0,-1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
            writeBoxFace(box, w,  0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
            boxes[j] = box;
        }
        return boxes;
    }

    private static int writeBoxFace(float[] dst, int w, float nx, float ny, float nz,
                                    float x0, float y0, float z0, float x1, float y1, float z1,
                                    float x2, float y2, float z2, float x3, float y3, float z3) {
        w = writeBoxVert(dst, w, x0, y0, z0, nx, ny, nz);
        w = writeBoxVert(dst, w, x1, y1, z1, nx, ny, nz);
        w = writeBoxVert(dst, w, x2, y2, z2, nx, ny, nz);
        return writeBoxVert(dst, w, x3, y3, z3, nx, ny, nz);
    }

    private static int writeBoxVert(float[] dst, int w, float x, float y, float z, float nx, float ny, float nz) {
        dst[w++] = x; dst[w++] = y; dst[w++] = z;
        dst[w++] = 0.5F; dst[w++] = 0.5F;
        dst[w++] = nx; dst[w++] = ny; dst[w++] = nz;
        return w;
    }

    private static void drawVertices(float[] v, int[] colors, Matrix4f pm, org.joml.Matrix3f nm, VertexConsumer out, int light, int overlay) {
        float m00 = pm.m00(), m10 = pm.m10(), m20 = pm.m20(), m30 = pm.m30();
        float m01 = pm.m01(), m11 = pm.m11(), m21 = pm.m21(), m31 = pm.m31();
        float m02 = pm.m02(), m12 = pm.m12(), m22 = pm.m22(), m32 = pm.m32();
        float n00 = nm.m00(), n10 = nm.m10(), n20 = nm.m20();
        float n01 = nm.m01(), n11 = nm.m11(), n21 = nm.m21();
        float n02 = nm.m02(), n12 = nm.m12(), n22 = nm.m22();
        for (int i = 0; i < colors.length; i++) {
            int k = i * 8, c = colors[i];
            float vx = v[k], vy = v[k + 1], vz = v[k + 2];
            float vnx = v[k + 5], vny = v[k + 6], vnz = v[k + 7];
            float px = Math.fma(m00, vx, Math.fma(m10, vy, Math.fma(m20, vz, m30)));
            float py = Math.fma(m01, vx, Math.fma(m11, vy, Math.fma(m21, vz, m31)));
            float pz = Math.fma(m02, vx, Math.fma(m12, vy, Math.fma(m22, vz, m32)));
            float nx = Math.fma(n00, vnx, Math.fma(n10, vny, n20 * vnz));
            float ny = Math.fma(n01, vnx, Math.fma(n11, vny, n21 * vnz));
            float nz = Math.fma(n02, vnx, Math.fma(n12, vny, n22 * vnz));
            out.vertex(px, py, pz, ((c >> 16) & 255) / 255F, ((c >> 8) & 255) / 255F, (c & 255) / 255F, ((c >>> 24) & 255) / 255F,
                    v[k + 3], v[k + 4], overlay, light, nx, ny, nz);
        }
    }

    // Shader packs receive the very same entity vertices and materials during emergence and combat.
    void drawMolt(float[] matrices,PoseStack stack,MultiBufferSource buffers,int light) {
        if(!ensureLoaded())return;
        Matrix4f basePose = stack.last().pose();
        if (com.codex.blacklight.client.ShaderPackCompat.shadowPass() && coreShadowBoxes != null) {
            VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(bodySkin));
            for (int j = 0; j < coreShadowBoxes.length; j++) {
                float[] box = coreShadowBoxes[j];
                if (box == null) continue;
                groupPose.set(basePose).mul(transform.set(matrices, j * 16));
                groupPose.normal(groupNormal);
                drawVertices(box, SHADOW_COLORS, groupPose, groupNormal, out, light, OverlayTexture.NO_OVERLAY);
            }
            return;
        }
        int skin=-2;
        VertexConsumer out=null;
        org.joml.Matrix3f baseNormal=stack.last().normal();
        for(var group:groups){
            if(group.skin()!=skin){
                skin=group.skin();
                out=buffers.getBuffer(RenderType.entityCutoutNoCull(skin<0?bodySkin:CommonInfectedRenderer.skin(skin)));
            }
            groupPose.set(basePose).mul(transform.set(matrices,group.joint()*16));
            groupNormal.set(baseNormal).mul(transform.get3x3(tmpNormal));
            drawVertices(group.vertices(),group.colors(),groupPose,groupNormal,out,light,OverlayTexture.NO_OVERLAY);
        }
    }
    void writeJointMatrices(float ticks,float[] matrices) {
        if(!ensureLoaded())return;
        ticks=Float.isFinite(ticks)?Math.max(0F,ticks):0F;
        float sample=ticks*fps/20F%frames;
        int frame=(int)sample, a=7*frame, b=7*((frame+1)%frames);
        float mix=sample-frame;
        for(int i=0;i<jointOrder.length;i++) {
            float[] t=jointOrder[i].transforms();
            from.set(t[a+3],t[a+4],t[a+5],t[a+6]);to.set(t[b+3],t[b+4],t[b+5],t[b+6]);
            transform.translationRotate(t[a]+mix*(t[b]-t[a]),t[a+1]+mix*(t[b+1]-t[a+1]),
                    t[a+2]+mix*(t[b+2]-t[a+2]),from.slerp(to,mix)).get(matrices,16*i);
        }
    }
    void draw(float ticks,PoseStack stack,MultiBufferSource buffers,int light,int overlay) {
        draw(ticks,stack,buffers,light,overlay,null,null,0);
    }
    void draw(float ticks,PoseStack stack,MultiBufferSource buffers,int light,int overlay,Matrix4f[] offsets,com.codex.blacklight.entity.EncounterMob boss,float partial) {
        if(!ensureLoaded())return;
        ticks=Float.isFinite(ticks)?Math.max(0F,ticks):0F;
        boolean shadow = com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        if (shadow && coreShadowBoxes != null) {
            if (mesh.equals(COLONY) && boss != null)
                offsets = com.codex.blacklight.combat.GoddessCrownColonies.expanded(boss.goddess.attacks.crown, offsets, ticks, partial);
            float sample = (ticks * fps / 20F) % frames;
            int frame = (int)sample, a = frame * 7, b = ((frame + 1) % frames) * 7;
            float mix = sample - frame;
            Matrix4f basePose = stack.last().pose();
            VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(bodySkin));
            var q = new Quaternionf();
            var next = new Quaternionf();
            for (int j = 0; j < coreShadowBoxes.length; j++) {
                float[] box = coreShadowBoxes[j];
                if (box == null) continue;
                var group = jointOrder[j];
                int skinSlot = com.codex.blacklight.combat.GoddessCrownColonies.offsetIndex(offsets, group.joint(), group.carrier());
                if (offsets != null && offsets[skinSlot].m33() == 0) continue;
                var t = group.transforms();
                groupPose.set(basePose);
                if (offsets != null) groupPose.mul(offsets[skinSlot]);
                groupPose.translate(t[a] + mix * (t[b] - t[a]), t[a + 1] + mix * (t[b + 1] - t[a + 1]), t[a + 2] + mix * (t[b + 2] - t[a + 2]));
                q.set(t[a + 3], t[a + 4], t[a + 5], t[a + 6]);
                next.set(t[b + 3], t[b + 4], t[b + 5], t[b + 6]);
                groupPose.rotate(q.slerp(next, mix));
                groupPose.normal(groupNormal);
                drawVertices(box, SHADOW_COLORS, groupPose, groupNormal, out, light, overlay);
            }
            return;
        }
        var flow=GoddessLimbFlow.active(boss,partial,flows);
        if(flow!=null)liquidSheen.reset();
        float jawOpening=boss==null || boss.goddess.attacks.move()!=com.codex.blacklight.combat.GoddessAttacks.Move.SONIC_CRY?0:
                com.codex.blacklight.combat.GoddessTerrainCast.jawOpening(boss.goddess.attacks.age(partial));
        boolean speaking=jawOpening>.001F;
        boolean resident=false;
        if(mesh.equals(COLONY)){
            if(boss!=null)offsets=com.codex.blacklight.combat.GoddessCrownColonies.expanded(boss.goddess.attacks.crown,offsets,ticks,partial);
            var gpuOffsets=offsets;
            if(offsets!=null && (flow!=null || speaking)){
                gpuOffsets=offsets.clone();
                var hidden=new Matrix4f().zero();
                for(int i=0;i<gpuOffsets.length;i++)if((speaking && i==0) || (flow!=null && flow.receives(i)))gpuOffsets[i]=hidden;
            }
            float radiance=boss==null?0:GreeneMoltRenderer.combatRadiance(boss,partial);
            if(!VisionPowerRenderer.drawingSilhouettes()){
                if(com.codex.blacklight.client.ShaderPackCompat.active()){
                    if(boss!=null && !shadow)GreeneMoltRenderer.queueRadiance(boss,this,ticks,light,overlay,gpuOffsets,radiance);
                }else{
                    resident=GreeneMoltRenderer.drawColony(this,ticks,stack,light,overlay,gpuOffsets,radiance);
                }
                if(resident && flow==null && !speaking)return;
            }
        }
        float sample=(ticks*fps/20F)%frames;
        int frame=(int)sample, a=frame*7, b=((frame+1)%frames)*7;
        float mix=sample-frame;
        VertexConsumer out=null;int skinIndex=-2;
        var q=new Quaternionf(); var next=new Quaternionf();
        Matrix4f basePose = stack.last().pose();
        org.joml.Matrix3f baseNormal = stack.last().normal();
        boolean shaderActive = com.codex.blacklight.client.ShaderPackCompat.active();
        if (offsets != null) {
            if (offsetNormals.length < offsets.length) {
                int oldLen = offsetNormals.length;
                offsetNormals = java.util.Arrays.copyOf(offsetNormals, offsets.length);
                offsetNormalValid = new boolean[offsets.length];
                for (int i = oldLen; i < offsets.length; i++) offsetNormals[i] = new org.joml.Matrix3f();
            }
            java.util.Arrays.fill(offsetNormalValid, 0, offsets.length, false);
        }
        for(var group:groups) {
            int skinSlot=com.codex.blacklight.combat.GoddessCrownColonies.offsetIndex(offsets,group.joint(),group.carrier());
            if(offsets!=null && offsets[skinSlot].m33()==0)continue;
            boolean fluid=flow!=null && flow.receives(group.carrier());
            if(shaderActive && !fluid && group.joint()>=GreeneColonies.NATIVE && (((group.joint()-GreeneColonies.NATIVE)/12)&1)==1)continue;
            if(resident && !fluid && !(speaking && skinSlot==0))continue;
            if(skinIndex!=group.skin()){
                skinIndex=group.skin();out=buffers.getBuffer(RenderType.entityCutoutNoCull(skinIndex<0?bodySkin:CommonInfectedRenderer.skin(skinIndex)));
            }
            var t=group.transforms();
            if(fluid){
                q.set(t[a+3],t[a+4],t[a+5],t[a+6]);next.set(t[b+3],t[b+4],t[b+5],t[b+6]);
                var posed=new Matrix4f(offsets!=null?offsets[skinSlot]:new Matrix4f()).translate(t[a]+mix*(t[b]-t[a]),
                        t[a+1]+mix*(t[b+1]-t[a+1]),t[a+2]+mix*(t[b+2]-t[a+2])).rotate(q.slerp(next,mix));
                flow.draw(group,posed,stack.last(),out,light,overlay,liquidSheen);
                continue;
            }
            groupPose.set(basePose);
            if(offsets!=null)groupPose.mul(offsets[skinSlot]);
            groupPose.translate(t[a]+mix*(t[b]-t[a]), t[a+1]+mix*(t[b+1]-t[a+1]), t[a+2]+mix*(t[b+2]-t[a+2]));
            q.set(t[a+3],t[a+4],t[a+5],t[a+6]);
            next.set(t[b+3],t[b+4],t[b+5],t[b+6]);
            groupPose.rotate(q.slerp(next,mix));
            if(offsets==null){
                groupNormal.set(baseNormal).rotate(q);
            }else{
                if(!offsetNormalValid[skinSlot]){
                    offsets[skinSlot].normal(tmpNormal);
                    baseNormal.mul(tmpNormal,offsetNormals[skinSlot]);
                    offsetNormalValid[skinSlot]=true;
                }
                groupNormal.set(offsetNormals[skinSlot]).rotate(q);
            }
            var targetGroup = speaking && group.joint()==0 ? jaw.pose(jawOpening) : group;
            drawVertices(targetGroup.vertices(),targetGroup.colors(),groupPose,groupNormal,out,light,overlay);
        }
        if(flow!=null)liquidSheen.draw(stack.last(),buffers);
    }
}
