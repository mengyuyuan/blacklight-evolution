package com.codex.blacklight.client.model;

import com.codex.blacklight.combat.MotionResources;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.client.renderer.BlacklightBoneRendering;
import com.codex.blacklight.client.renderer.ShaderQuads;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.client.renderer.VisionPowerRenderer;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.joml.Matrix4f;
import net.minecraft.world.entity.EquipmentSlot;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Articulated armour with cut edges and independent growth tracks for each shell. */
public final class BlockArmorModel {
    public static final ResourceLocation TEXTURE = new ResourceLocation("blacklight", "textures/entity/armor_block.png");
    private static final ResourceLocation WHITE = new ResourceLocation("blacklight", "textures/entity/claw_white.png");
    private record Part(String joint, String region, boolean core, boolean shoulder, int material, Vector3f[] points,
                        Vector3f center, Vector3f[] normals, float[] growth, float[][][] uv) { }
    private record Bone(String name,int core,int[] indexes,Carapace.Face[] plates,
                        boolean arm,boolean left,boolean shin,EquipmentSlot slot) {}
    private static final class Transition {
        long stamp = Long.MIN_VALUE;
        long sampledTick=Long.MIN_VALUE;
        float sampledPartial,weight;
        boolean active,visible;
        final float[] start, values;
        Transition(int count) { start = new float[count]; values = new float[count]; }
    }
    private static BlockArmorModel instance;
    private final List<Part> parts = new ArrayList<>();
    private final Map<AbstractClientPlayer, Transition> transitions = new WeakHashMap<>();
    private final Map<String,int[]> regionCores=new HashMap<>();
    private final Map<String,Bone> bones=new LinkedHashMap<>();
    private final int[][] faces;
    private final float fps, duration;
    private final int materialCount;
    private final float renderScale;

    public static BlockArmorModel get() {
        if (instance == null) instance = new BlockArmorModel();
        return instance;
    }
    public static void invalidate() { instance = null; }

    private BlockArmorModel() {
        var motion = MotionResources.read("armor-growth.data", 2_000_000)
                .orElseThrow(() -> new IllegalStateException("Missing armor-growth.data in private motion profile"));
        fps = motion.get("fps").getAsFloat(); duration = motion.get("duration").getAsFloat();
        if (!(fps > 0 && duration > 0)) throw new IllegalStateException("Invalid armor growth timing");
        try (var input = getClass().getResourceAsStream("/assets/blacklight/models/armor_block.json")) {
            if (input == null) throw new IllegalStateException("Missing approved armor model");
            var root = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            renderScale = root.has("renderScale") ? root.get("renderScale").getAsFloat() : 1;
            if (!Float.isFinite(renderScale) || renderScale < .25F || renderScale > 3) throw new IllegalStateException("Invalid armor render scale");
            var materials=root.getAsJsonArray("materials");
            materialCount=materials.size();
            int seam=0;
            for(int i=0;i<materialCount;i++)if(materials.get(i).getAsString().equals("seam"))seam=i;
            var faceData = root.getAsJsonArray("faces"); faces = new int[faceData.size()][4];
            for (int f = 0; f < faces.length; f++) for (int v = 0; v < 4; v++) faces[f][v] = faceData.get(f).getAsJsonArray().get(v).getAsInt();
            for (var element : root.getAsJsonArray("parts")) {
                var part = element.getAsJsonObject(); var vertices = part.getAsJsonArray("points");
                Vector3f[] points = new Vector3f[vertices.size()]; Vector3f center = new Vector3f();
                for (int i = 0; i < points.length; i++) {
                    var v = vertices.get(i).getAsJsonArray();
                    points[i] = new Vector3f(v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat());
                }
                String name = part.get("name").getAsString();
                Carapace.shape(name,points);
                for(var point:points)center.add(point);
                center.div(points.length);
                Vector3f[] normals = new Vector3f[faces.length];
                for (int f = 0; f < faces.length; f++) normals[f] = new Vector3f(points[faces[f][1]]).sub(points[faces[f][0]])
                        .cross(new Vector3f(points[faces[f][2]]).sub(points[faces[f][0]])).normalize();

                var track = motion.getAsJsonObject("parts").getAsJsonObject(name).getAsJsonArray("growth");
                float[] curve = new float[track.size()];
                for (int i = 0; i < curve.length; i++) {
                    curve[i] = track.get(i).getAsFloat();
                    if (!Float.isFinite(curve[i]) || curve[i] < 0 || curve[i] > 1) throw new IllegalStateException("Invalid armor curve: " + name);
                }
                if (curve.length != Math.round(duration * fps) + 1) throw new IllegalStateException("Incomplete armor curve: " + name);
                float[][][] uv = null;
                if (part.has("uv")) {
                    var data = part.getAsJsonArray("uv");
                    if (data.size() != faces.length) throw new IllegalStateException("Incomplete armor UV: " + name);
                    uv = new float[faces.length][4][2];
                    for (int f = 0; f < faces.length; f++) {
                        var face = data.get(f).getAsJsonArray();
                        if (face.size() != 4) throw new IllegalStateException("Invalid armor UV face: " + name);
                        for (int v = 0; v < 4; v++) {
                            var point = face.get(v).getAsJsonArray();
                            if (point.size() != 2) throw new IllegalStateException("Invalid armor UV point: " + name);
                            for (int axis = 0; axis < 2; axis++) {
                                float value = point.get(axis).getAsFloat();
                                if (!Float.isFinite(value) || value < 0 || value > 1) throw new IllegalStateException("Invalid armor UV coordinate: " + name);
                                uv[f][v][axis] = value;
                            }
                        }
                    }
                }
                // Use the graphite seam tile for the two legacy burgundy waist fibres.
                int material=part.get("material").getAsInt();
                if(materials.get(material).getAsString().equals("fiber"))material=seam;
                parts.add(new Part(part.get("joint").getAsString(), part.get("region").getAsString(), part.get("core").getAsBoolean(), part.get("shoulder").getAsBoolean(),
                        material, points, center, normals, curve, uv));
            }
        } catch (Exception e) { throw new IllegalStateException("Cannot load approved block armor", e); }
        var byJoint=new LinkedHashMap<String,List<Integer>>();
        var cores=new HashMap<String,List<Integer>>();
        for(int i=0;i<parts.size();i++){
            var part=parts.get(i);
            byJoint.computeIfAbsent(part.joint,k->new ArrayList<>()).add(i);
            if(part.core)cores.computeIfAbsent(part.region,k->new ArrayList<>()).add(i);
        }
        cores.forEach((region,indexes)->regionCores.put(region,indexes.stream().mapToInt(i->i).toArray()));
        byJoint.forEach((name,indexes)->{
            int core=indexes.stream().filter(i->parts.get(i).core).findFirst().orElseThrow();
            boolean arm=name.startsWith("Arm_")||name.startsWith("Hand_");
            boolean shin=name.startsWith("Leg_");
            var slot=name.equals("Head")?EquipmentSlot.HEAD:
                    shin||name.startsWith("Thigh_")?EquipmentSlot.LEGS:EquipmentSlot.CHEST;
            var plates=Carapace.bake(name);
            bones.put(name,new Bone(name,core,indexes.stream().mapToInt(i->i).toArray(),plates,
                    arm,name.endsWith("_L"),shin,slot));
        });
    }

    private static float smooth(float t) { t = com.codex.blacklight.util.MathCompat.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
    private float sample(Part part,float seconds) {
        float f=com.codex.blacklight.util.MathCompat.clamp(seconds*fps,0,part.growth.length-1);
        int i=(int)f;
        float value=part.growth[i]+(part.growth[Math.min(i+1,part.growth.length-1)]-part.growth[i])*(f-i);
        // The shell closes over one second, finishing with the original head track.
        if(part.core&&part.joint.equals("Head"))value=Math.max(value,.994F*smooth((seconds-2.53F)/1.03F));
        return value;
    }

    /** A retracted form grows back from its current shape instead of snapping.
     * All body masks, passes and equipment layers use one sample per sub-tick. */
    private Transition state(AbstractClientPlayer player,float partial) {
        var data=ModAttachments.getData(player,ModAttachments.PLAYER_STATE);
        if(!player.isAlive()||!data.isInfected()||!data.isPrototypeMode()){transitions.remove(player);return null;}
        boolean active=(ModAttachments.peekData(player,ModAttachments.UTILITY_POWERS)&PowerForm.ARMOR.bit())!=0;
        var state=transitions.get(player);
        var utility=ModAttachments.getData(player,ModAttachments.UTILITY_STATE);
        if(state==null&&!active&&(utility.previousDefense()&PowerForm.ARMOR.bit())==0)return null;
        if(state==null){
            state=new Transition(parts.size());
            if(!active)Arrays.fill(state.values,1);
            transitions.put(player,state);
        }
        long now=player.level().getGameTime();
        if(state.stamp!=utility.changedAt()||state.active!=active){
            System.arraycopy(state.values,0,state.start,0,state.values.length);
            state.stamp=utility.changedAt();
            state.active=active;
        }else if(state.sampledTick==now && state.sampledPartial==partial)return state;
        float age=Math.max(0,(now-state.stamp+partial)/20F);
        float retract=active?0:1-smooth(age/.45F);
        state.visible=false;
        float weight=0;
        for(int i=0;i<parts.size();i++){
            float value=active?state.start[i]+(1-state.start[i])*sample(parts.get(i),age):state.start[i]*retract;
            state.values[i]=value;
            weight+=value;
            if(value>.005F)state.visible=true;
        }
        state.weight=weight/state.values.length;
        state.sampledTick=now;
        state.sampledPartial=partial;
        return state;
    }

    public boolean covers(AbstractClientPlayer player,String region,float partial){
        return regionGrowth(player,region,partial)>=.995F;
    }
    public float regionGrowth(AbstractClientPlayer player,String region,float partial){
        var current=state(player,partial);
        if(current==null)return 0;
        var indexes=regionCores.get(region);
        if(indexes==null)return 0;
        float value=1;
        for(int index:indexes)value=Math.min(value,current.values[index]);
        return value;
    }
    public Set<String> joints(){return Collections.unmodifiableSet(bones.keySet());}
    public float bodyScale(AbstractClientPlayer player,float partial){
        var current=state(player,partial);
        return current==null?1:1+(renderScale-1)*current.weight;
    }
    public boolean visible(AbstractClientPlayer player,float partial){
        var current=state(player,partial);
        return current!=null&&current.visible;
    }

    private static final int SHELL=0,CUTS=1,FLOW=2;
    // Preserve the pack's authored UVs and material grain underneath the cut surfaces.
    private static final int[] TINT={0xffcbd1d9,0xffe2e5f3,0xffeff6ff,0xfff8fbff,0xffb8c3cc};

    /** Draw one material across the whole skeleton before changing buffers. */
    public void render(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffers,int light,
                       float partial,Matrix4f[] poses,boolean firstPerson,int side) {
        var state=state(player,partial);
        if(state==null||!state.visible)return;
        var morph=com.codex.blacklight.client.renderer.WeaponMorphTracker.sample(player,partial);
        draw(player,stack,buffers,light,partial,poses,firstPerson,side,state,
                morph.coverage(true)>=.72F,morph.coverage(false)>=.72F,null);
    }

    /** Compatibility entry for layers that have already moved into one joint's frame. */
    public void renderJoint(String joint,AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffers,
                            int light,float partial,boolean weaponArm) {
        var state=state(player,partial);
        if(state==null||!state.visible||!bones.containsKey(joint))return;
        draw(player,stack,buffers,light,partial,null,false,-1,state,weaponArm,weaponArm,joint);
    }

    private void draw(AbstractClientPlayer player,PoseStack stack,MultiBufferSource buffers,int light,
                      float partial,Matrix4f[] poses,boolean firstPerson,int side,Transition current,
                      boolean leftWeapon,boolean rightWeapon,String only) {
        var camera=net.minecraft.client.Minecraft.getInstance().getCameraEntity();
        double distanceSq=camera==null?0:player.distanceToSqr(camera);
        boolean near=firstPerson||distanceSq<=32*32;
        boolean silhouette=VisionPowerRenderer.drawingSilhouettes();
        boolean shadow=com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        // The translucent flow follows the opaque shell and casts no independent shadow.
        boolean head=!shadow&&ArmorFlow.visible(player,EquipmentSlot.HEAD);
        boolean chest=!shadow&&ArmorFlow.visible(player,EquipmentSlot.CHEST);
        boolean legs=!shadow&&ArmorFlow.visible(player,EquipmentSlot.LEGS);
        boolean shoes=!shadow&&ArmorFlow.visible(player,EquipmentSlot.FEET);
        boolean flow=head||chest||legs||shoes;
        float phase=flow?ArmorFlow.phase(player,partial):0;
        int overlay=OverlayTexture.pack(0,player.hurtTime>0);
        // Keep the same phase across the opaque and symbiote passes.
        float breath=near&&!firstPerson?Carapace.breath(player.tickCount,partial,player.getId()):0;
        var skeleton=poses==null?null:com.codex.blacklight.animation.PlayerMotionController.skeleton();
        for(int pass=0;pass<=(flow?FLOW:CUTS);pass++){
            Batch batch=null;
            try{
                for(var bone:bones.values()){
                    if(only!=null&&!only.equals(bone.name))continue;
                    if(firstPerson&&(!bone.arm||side>=0&&bone.left!=(side==1)))continue;
                    boolean weapon=bone.arm&&(bone.left?leftWeapon:rightWeapon);
                    if(weapon&&bone.name.startsWith("Hand_"))continue;
                    float coverage=current.values[bone.core];
                    if(coverage<=.005F)continue;
                    boolean ink=bone.slot==EquipmentSlot.HEAD?head:bone.slot==EquipmentSlot.CHEST?chest:legs;
                    if(pass==FLOW&&!ink&&!(bone.shin&&shoes))continue;
                    var joint=skeleton==null?null:skeleton.searchJointByName(bone.name);
                    if(poses!=null&&(joint==null||joint.getId()>=poses.length))continue;
                    if(batch==null){
                        var type=pass==FLOW?RenderType.entityTranslucent(ArmorFlow.TEXTURE)
                                :RenderType.entityCutoutNoCull(pass==SHELL?TEXTURE:WHITE);
                        batch=new Batch(buffers.getBuffer(type),overlay);
                    }
                    boolean chestBone=bone.name.equals("Chest");
                    boolean move=chestBone||bone.slot==EquipmentSlot.HEAD;
                    if(poses!=null||move)stack.pushPose();
                    try{
                        if(poses!=null)BlacklightBoneRendering.apply(stack,poses[joint.getId()]);
                        // Lower the skull into the mantle. Only the formed shell breathes.
                        // Keep the skin, weapon sockets and movement animation untouched.
                        if(move){
                            float grown=smooth((coverage-.76F)/.24F);
                            float lift=breath*grown;
                            if(chestBone){
                                stack.translate(0,.012F*lift,-.009F*lift);
                                stack.scale(1+.037F*lift,1,1+.045F*lift);
                            }else stack.translate(0,-.037F*grown+.012F*lift,-.065F*grown-.006F*lift);
                        }
                        if(pass==SHELL||pass==FLOW)drawBase(batch,stack.last(),bone,current,weapon,coverage,light,
                                pass==FLOW,ink,shoes,phase,silhouette);
                        if(pass!=SHELL)drawCuts(batch,stack.last(),bone,weapon,coverage,light,
                                near&&!silhouette&&!shadow,pass==FLOW,ink,shoes,phase);
                    }finally{
                        if(poses!=null||move)stack.popPose();
                    }
                }
            }finally{if(batch!=null)batch.close();}
        }
    }

    private void drawBase(Batch batch,PoseStack.Pose pose,Bone bone,Transition current,
                          boolean weapon,float rootScale,int light,boolean flow,
                          boolean ink,boolean shoes,float phase,boolean silhouette){
        var root=parts.get(bone.core).center;
        for(int i:bone.indexes){
            var part=parts.get(i);
            if(weapon&&!part.shoulder||flow&&!(bone.shin&&part.center.y>.24F?shoes:ink))continue;
            // A ridge travels with its growing core, then unfolds about its own centre.
            // It cannot start as a detached miniature at its full-size position.
            float growth=part.core?current.values[i]:Math.min(current.values[i],rootScale);
            if(growth<=.005F)continue;
            var center=part.center;
            float x=root.x+(center.x-root.x)*rootScale;
            float y=root.y+(center.y-root.y)*rootScale;
            float z=root.z+(center.z-root.z)*rootScale;
            int color=flow||silhouette||part.uv!=null||part.material>=TINT.length?0xffffffff:TINT[part.material];
            for(int f=0;f<faces.length;f++){
                var normal=part.normals[f];
                float lift=flow?.0015F:0;
                batch.normal(pose,normal);
                for(int v=0;v<4;v++){
                    var point=part.points[faces[f][v]];
                    float u=(part.material+(v==1||v==2?.969F:.031F))/materialCount;
                    float tv=v<2?.031F:.969F;
                    if(part.uv!=null){u=part.uv[f][v][0];tv=part.uv[f][v][1];}
                    if(flow){u=ArmorFlow.u(point,phase);tv=ArmorFlow.v(point,phase);}
                    batch.vertex(pose,x+(point.x-center.x)*growth+normal.x*lift,
                            y+(point.y-center.y)*growth+normal.y*lift,
                            z+(point.z-center.z)*growth+normal.z*lift,color,u,tv,light);
                }
            }
        }
    }

    private void drawCuts(Batch batch,PoseStack.Pose pose,Bone bone,boolean weapon,float growth,
                          int light,boolean fine,boolean flow,boolean ink,boolean shoes,float phase){
        var root=parts.get(bone.core).center;
        boolean helmet=bone.slot==EquipmentSlot.HEAD;
        // While the player skin is visible, slide the two rigid sides along
        // the outside of the square head. Their outer corners stay linked.
        float wrap=helmet?4*growth*(1-growth):0;
        float width=growth*(1+.22F*wrap);
        float height=growth+.24F*wrap;
        float depth=helmet?.79F+.21F*smooth(growth*2)+.066F*wrap:growth;
        float y=root.y*(1-height),z=root.z*(1-depth);
        for(var face:bone.plates){
            if(weapon&&!face.shoulder()||!fine&&face.fine())continue;
            if(flow&&!(bone.shin&&face.points()[0].y>.24F?shoes:ink))continue;
            float x=(helmet?face.side()*.246F:root.x)*(1-growth);
            float lift=flow?.0015F:0;
            var n=face.normal();
            batch.normal(pose,n);
            for(int v=0;v<4;v++){
                var p=face.points()[v];
                float u=flow?ArmorFlow.u(p,phase):(v==1||v==2?1:0);
                float tv=flow?ArmorFlow.v(p,phase):(v<2?0:1);
                batch.vertex(pose,x+p.x*width+n.x*lift,y+p.y*height+n.y*lift,z+p.z*depth+n.z*lift,
                        flow?0xffffffff:face.shades()[v],u,tv,light);
            }
        }
    }

    private static final class Batch implements AutoCloseable {
        final VertexConsumer out;
        final ShaderQuads page;
        final int overlay;
        final Vector3f position=new Vector3f(),normal=new Vector3f();
        private int packed;
        Batch(VertexConsumer out,int overlay){this.out=out;this.overlay=overlay;page=ShaderQuads.beginModel(out);}
        void normal(PoseStack.Pose pose,Vector3f n){
            pose.normal().transform(n,normal).normalize();
            if(page!=null)packed=ShaderQuads.normal(normal.x,normal.y,normal.z);
        }
        void vertex(PoseStack.Pose pose,float x,float y,float z,int color,float u,float v,int light){
            pose.pose().transformPosition(x,y,z,position);
            if(page!=null)page.packed(position.x,position.y,position.z,
                    (color&0xff00ff00)|((color&255)<<16)|((color>>>16)&255),u,v,overlay,light,packed);
            else out.vertex(position.x,position.y,position.z).color(color).uv(u,v).overlayCoords(overlay)
                    .uv2(light).normal(normal.x,normal.y,normal.z).endVertex();
        }
        @Override public void close(){if(page!=null)page.close();}
    }
}
