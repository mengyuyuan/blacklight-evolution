package com.codex.blacklight.client.model;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.client.tuning.MercerAppearance;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** V4 cuboids skinned by the same final pose matrices as Blacklight's weapons and effects. */
public final class MercerPlayerMesh {
    public static final ResourceLocation TEXTURE=new ResourceLocation("blacklight","textures/entity/mercer_v4.png");
    private record Vertex(Vector3f p,Vector3f n,Vector3f blink,float u,float v,int a,int b,float weight) { }
    private record Part(int region,boolean shoulder,Vertex[] vertices) { }
    private final List<Part> parts=new ArrayList<>();
    private ConsumeBodySurface consumeSurface;
    public ConsumeBodySurface consumeSurface() {
        if(consumeSurface!=null)return consumeSurface;
        var surface=new ConsumeBodySurface();
        Vector3f[] positions=new Vector3f[4], normals=new Vector3f[4];
        int[] first=new int[4],second=new int[4];float[] weight=new float[4];
        for(var part:parts){
            if(part.region!=ConsumeAnatomy.BODY&&part.region!=ConsumeAnatomy.RIGHT_ARM&&part.region!=ConsumeAnatomy.LEFT_ARM)continue;
            for(int j=0;j<part.vertices.length;j+=4){
                for(int i=0;i<4;i++){
                    var v=part.vertices[j+i];positions[i]=v.p;normals[i]=v.n;
                    first[i]=v.a;second[i]=v.b;weight[i]=v.weight;
                }
                surface.addMercerFace(part.region,positions,normals,first,second,weight);
            }
        }
        return consumeSurface=surface;
    }
    private final MercerRig rig;
    private final float restHeight;
    private final float[][] regionShadowBoxes=new float[6][];
    private final int[] regionShadowBone=new int[6];
    private final Matrix4f shadowPose=new Matrix4f();
    private final Matrix3f shadowNormal=new Matrix3f();
    private static MercerPlayerMesh instance;
    private static boolean attempted;
    private MercerPlayerMesh() throws java.io.IOException {
        try(var stream=MercerPlayerMesh.class.getResourceAsStream("/assets/blacklight/models/mercer_v4.json")) {
            if(stream==null)throw new java.io.IOException("Missing Mercer V4 mesh");
            var root=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("format").getAsInt()!=2)throw new java.io.IOException("Unknown Mercer mesh format");
            rig=new MercerRig(root.getAsJsonArray("bones"));
            restHeight=root.has("restHeight")?root.get("restHeight").getAsFloat():2F;
            if(!Float.isFinite(restHeight)||restHeight<1F||restHeight>4F)throw new java.io.IOException("Invalid Mercer rest height");
            for(var entry:root.getAsJsonArray("parts")) {
                var part=entry.getAsJsonObject();var values=part.getAsJsonArray("vertices");
                if(values.size()%4!=0)throw new java.io.IOException("Incomplete Mercer quad");
                var vertices=new Vertex[values.size()];
                for(int i=0;i<vertices.length;i++) {
                    var v=values.get(i).getAsJsonObject();var w=v.getAsJsonArray("w");var uv=v.getAsJsonArray("uv");
                    int a=rig.index(w.get(0).getAsString()),b=rig.index(w.get(1).getAsString());
                    vertices[i]=new Vertex(vector(v,"p"),vector(v,"n"),vector(v,"blink"),uv.get(0).getAsFloat(),uv.get(1).getAsFloat(),a,b,w.get(2).getAsFloat());
                }
                parts.add(new Part(part.get("region").getAsInt(),part.get("shoulder").getAsBoolean(),vertices));
            }
            buildShadowBoxes();
        }
    }
    private void buildShadowBoxes(){
        float[] minX={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minY={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] minZ={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        float[] maxX={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxY={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        float[] maxZ={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
        int[][] boneCounts=new int[6][32];
        for(var part:parts){
            int r=part.region;
            if(r<0||r>=6)continue;
            for(var v:part.vertices){
                if(v.a>=0&&v.a<32)boneCounts[r][v.a]++;
                if(v.p.x<minX[r])minX[r]=v.p.x; if(v.p.x>maxX[r])maxX[r]=v.p.x;
                if(v.p.y<minY[r])minY[r]=v.p.y; if(v.p.y>maxY[r])maxY[r]=v.p.y;
                if(v.p.z<minZ[r])minZ[r]=v.p.z; if(v.p.z>maxZ[r])maxZ[r]=v.p.z;
            }
        }
        for(int r=0;r<6;r++)if(minX[r]<=maxX[r]){
            int bestBone=0,bestCount=-1;
            for(int b=0;b<32;b++)if(boneCounts[r][b]>bestCount){bestCount=boneCounts[r][b];bestBone=b;}
            regionShadowBone[r]=bestBone;
            float[] box=new float[24*6];int w=0;
            w=sq(box,w,-1,0,0,minX[r],minY[r],minZ[r],minX[r],minY[r],maxZ[r],minX[r],maxY[r],maxZ[r],minX[r],maxY[r],minZ[r]);
            w=sq(box,w, 1,0,0,maxX[r],minY[r],maxZ[r],maxX[r],minY[r],minZ[r],maxX[r],maxY[r],minZ[r],maxX[r],maxY[r],maxZ[r]);
            w=sq(box,w, 0,-1,0,minX[r],minY[r],minZ[r],maxX[r],minY[r],minZ[r],maxX[r],minY[r],maxZ[r],minX[r],minY[r],maxZ[r]);
            w=sq(box,w, 0, 1,0,minX[r],maxY[r],maxZ[r],maxX[r],maxY[r],maxZ[r],maxX[r],maxY[r],minZ[r],minX[r],maxY[r],minZ[r]);
            w=sq(box,w, 0,0,-1,maxX[r],minY[r],minZ[r],minX[r],minY[r],minZ[r],minX[r],maxY[r],minZ[r],maxX[r],maxY[r],minZ[r]);
            sq(box,w, 0,0, 1,minX[r],minY[r],maxZ[r],maxX[r],minY[r],maxZ[r],maxX[r],maxY[r],maxZ[r],minX[r],maxY[r],maxZ[r]);
            regionShadowBoxes[r]=box;
        }
    }
    private static int sq(float[] dst,int w,float nx,float ny,float nz,float x0,float y0,float z0,float x1,float y1,float z1,float x2,float y2,float z2,float x3,float y3,float z3){
        float[][] pts={{x0,y0,z0},{x1,y1,z1},{x2,y2,z2},{x3,y3,z3}};
        for(var p:pts){dst[w++]=p[0];dst[w++]=p[1];dst[w++]=p[2];dst[w++]=nx;dst[w++]=ny;dst[w++]=nz;}
        return w;
    }
    private static Vector3f vector(JsonObject o,String key) {
        var a=o.getAsJsonArray(key);return new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
    }
    public static void invalidate() { instance=null;attempted=false; }
    public static MercerPlayerMesh get() {
        if(!attempted) {
            attempted=true;
            try { instance=new MercerPlayerMesh(); }
            catch(java.io.IOException|RuntimeException e) { BlacklightNeoMod.LOGGER.error("Cannot load Mercer model; keeping player skin",e); }
        }
        return instance;
    }
    public static boolean active(AbstractClientPlayer player) { return MercerAppearance.active(player)&&get()!=null; }
    /** Three-block standing appearance; ordinary armour retains its own proportions. */
    public static float displayScale(AbstractClientPlayer player,float partial) {
        if(!active(player))return 1F;
        float armor=MercerArmorMesh.get()!=null?0F:com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,com.codex.blacklight.power.PowerForm.ARMOR,partial);
        float size=com.codex.blacklight.client.vehicle.VehicleSeatPose.appearanceScale(player.getBbHeight(),get().restHeight,
                3F/(.9375F*get().restHeight),player.getVehicle() instanceof com.codex.blacklight.entity.MilitaryVehicle||player.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter);
        return net.minecraft.util.Mth.lerp(net.minecraft.util.Mth.clamp(armor,0F,1F),size,1F);
    }
    public MercerRig.Frame sample(AbstractClientPlayer player,float partial,Matrix4f[] source) {
        boolean grip=com.codex.blacklight.registry.ModAttachments.getData(player,com.codex.blacklight.registry.ModAttachments.GRAB_STAGE)!=0
                ||com.codex.blacklight.combat.BlockThrowSystem.held(player)!=null;
        float armor=MercerArmorMesh.get()!=null?0F:com.codex.blacklight.power.UtilityPowerSystem.visualWeight(player,com.codex.blacklight.power.PowerForm.ARMOR,partial);
        return rig.sample(source,grip,armor,displayScale(player,partial));
    }
    /** First-person sleeve in Minecraft's arm frame. HMI moves this frame and its
     * item together; the YSM full-body arm rig must not apply another camera offset. */
    public void renderHeldArm(PoseStack stack,VertexConsumer out,int light,int overlay,boolean left) {
        int region=left?3:2;
        float wrist=left?-.24375F:.24375F,anchor=left?.375F:-.375F;
        var p=new Vector3f();var n=new Vector3f();
        for(var part:parts)if(part.region==region)for(var v:part.vertices){
            p.set(-(v.p.x-wrist)*1.4F+anchor,-(v.p.y-.928125F)+.625F,v.p.z*1.4F);
            n.set(-v.n.x/1.4F,-v.n.y,v.n.z/1.4F).normalize();
            out.vertex(stack.last().pose(),p.x,p.y,p.z).color(-1).uv(v.u,v.v).overlayCoords(overlay).uv2(light).normal(stack.last().normal(),n.x,n.y,n.z).endVertex();
        }
    }
    public void render(BlacklightPlayerModel model,AbstractClientPlayer player,float partial,PoseStack stack,VertexConsumer out,
                       int light,int overlay,int color,Matrix4f[] skin,Matrix3f[] normals,boolean rightBiological,boolean leftBiological) {
        float cr=((color>>16)&255)/255F,cg=((color>>8)&255)/255F,cb=(color&255)/255F,ca=((color>>>24)&255)/255F;
        if(!(out instanceof ConsumeAnatomy.Consumer)&&com.codex.blacklight.client.ShaderPackCompat.shadowPass()){
            var basePose=stack.last().pose();
            boolean[] vis={model.body.visible,model.head.visible,model.rightArm.visible||rightBiological,model.leftArm.visible||leftBiological,model.rightLeg.visible,model.leftLeg.visible};
            for(int r=0;r<6;r++){
                float[] box=regionShadowBoxes[r];
                if(!vis[r]||box==null)continue;
                int bone=regionShadowBone[r];
                if(bone>=skin.length)continue;
                shadowPose.set(basePose).mul(skin[bone]);shadowPose.normal(shadowNormal);
                float m00=shadowPose.m00(),m10=shadowPose.m10(),m20=shadowPose.m20(),m30=shadowPose.m30();
                float m01=shadowPose.m01(),m11=shadowPose.m11(),m21=shadowPose.m21(),m31=shadowPose.m31();
                float m02=shadowPose.m02(),m12=shadowPose.m12(),m22=shadowPose.m22(),m32=shadowPose.m32();
                float n00=shadowNormal.m00(),n10=shadowNormal.m10(),n20=shadowNormal.m20();
                float n01=shadowNormal.m01(),n11=shadowNormal.m11(),n21=shadowNormal.m21();
                float n02=shadowNormal.m02(),n12=shadowNormal.m12(),n22=shadowNormal.m22();
                for(int k=0;k<box.length;k+=6){
                    float vx=box[k],vy=box[k+1],vz=box[k+2],vnx=box[k+3],vny=box[k+4],vnz=box[k+5];
                    out.vertex(
                            Math.fma(m00,vx,Math.fma(m10,vy,Math.fma(m20,vz,m30))),
                            Math.fma(m01,vx,Math.fma(m11,vy,Math.fma(m21,vz,m31))),
                            Math.fma(m02,vx,Math.fma(m12,vy,Math.fma(m22,vz,m32))),
                            cr,cg,cb,ca,0.5F,0.5F,overlay,light,
                            Math.fma(n00,vnx,Math.fma(n10,vny,n20*vnz)),
                            Math.fma(n01,vnx,Math.fma(n11,vny,n21*vnz)),
                            Math.fma(n02,vnx,Math.fma(n12,vny,n22*vnz)));
                }
            }
            return;
        }
        // Tick time (including partial) keeps eyelids independent of frame rate, pause and death/rejoin caches.
        float phase=(player.tickCount+partial+Math.floorMod(player.getUUID().hashCode(),71))%83F;
        float blink=phase>79?Math.max(0,1-Math.abs(phase-81)/2):0;
        var pose=stack.last();
        var pm=pose.pose();var nm=pose.normal();
        float m00=pm.m00(),m10=pm.m10(),m20=pm.m20(),m30=pm.m30();
        float m01=pm.m01(),m11=pm.m11(),m21=pm.m21(),m31=pm.m31();
        float m02=pm.m02(),m12=pm.m12(),m22=pm.m22(),m32=pm.m32();
        float n00=nm.m00(),n10=nm.m10(),n20=nm.m20();
        float n01=nm.m01(),n11=nm.m11(),n21=nm.m21();
        float n02=nm.m02(),n12=nm.m12(),n22=nm.m22();
        var p=new Vector3f();var q=new Vector3f();var base=new Vector3f();var n=new Vector3f();var n2=new Vector3f();
        for(var part:parts) {
            boolean visible=switch(part.region) {
                case 1->model.head.visible;case 2->model.rightArm.visible;case 3->model.leftArm.visible;
                case 4->model.rightLeg.visible;case 5->model.leftLeg.visible;default->model.body.visible;
            };
            if(!visible && !(part.shoulder&&(part.region==2?rightBiological:leftBiological)))continue;
            if(out instanceof ConsumeAnatomy.Consumer anatomy)anatomy.anatomy(part.region);
            for(var v:part.vertices) {
                base.set(v.p).fma(blink,v.blink);
                skin[v.a].transformPosition(base,p);skin[v.b].transformPosition(base,q);p.lerp(q,v.weight);
                normals[v.a].transform(v.n,n);normals[v.b].transform(v.n,n2);n.lerp(n2,v.weight);
                if(n.lengthSquared()<1e-8F)n.set(v.n);n.normalize();
                out.vertex(
                        Math.fma(m00,p.x,Math.fma(m10,p.y,Math.fma(m20,p.z,m30))),
                        Math.fma(m01,p.x,Math.fma(m11,p.y,Math.fma(m21,p.z,m31))),
                        Math.fma(m02,p.x,Math.fma(m12,p.y,Math.fma(m22,p.z,m32))),
                        cr,cg,cb,ca,v.u,v.v,overlay,light,
                        Math.fma(n00,n.x,Math.fma(n10,n.y,n20*n.z)),
                        Math.fma(n01,n.x,Math.fma(n11,n.y,n21*n.z)),
                        Math.fma(n02,n.x,Math.fma(n12,n.y,n22*n.z)));
            }
        }
    }
}
