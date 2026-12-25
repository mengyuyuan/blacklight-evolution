package com.codex.blacklight.client.model;

import com.codex.blacklight.power.GuardReactionClock;

import com.codex.blacklight.client.renderer.ShaderQuads;
import com.codex.blacklight.client.renderer.ShieldShardEffects;
import com.codex.blacklight.client.renderer.VisionPowerRenderer;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Source-oriented forearm grip and authored, physically missing damage cells. */
public final class BlockShieldModel {
    // Per-model scratch. One projection per referenced corner, including moving
    // parry bands. Mirroring reverses the winding and the UV order together.
    private final Vector3f[] screen=new Vector3f[8];
    private final Vector3f screenNormal=new Vector3f();
    {
        for(int i=0;i<screen.length;i++)screen[i]=new Vector3f();
    }
    public static final net.minecraft.resources.ResourceLocation SKIN =
            new net.minecraft.resources.ResourceLocation("blacklight","textures/entity/weapons_mc.png");
    private static final net.minecraft.resources.ResourceLocation GLOW =
            new net.minecraft.resources.ResourceLocation("blacklight","textures/entity/weapons_mc_emissive.png");
    private record Part(Vector3f[] points, Vector3f[] normals, int material, int maxStage, boolean attachment,
                        float[] uv, int mask, boolean vein, float[] delay) { }
    // The paired shell ends in nine independent thorns. The six wedges around each
    // band share two rows. Use the exact same transform on each copy of a row,
    // including the inner vertices used to close the end caps.
    private static final int SIDES=6, BANDS=4, CELLS=SIDES*BANDS, THORNS=9;
    private static final float[] ALONG={0F,.18F,.38F,.74F,1F};
    private static final class Thorn {
        final Vector3f[] centers=new Vector3f[BANDS+1], offset=new Vector3f[BANDS+1];
        final float[] swell=new float[BANDS+1];
        final float reach;
        Thorn(List<Part> parts,int base) {
            for(int i=0;i<=BANDS;i++){
                var center=centers[i]=new Vector3f();
                offset[i]=new Vector3f();
                for(int j=0;j<SIDES;j++)
                    center.add(parts.get(base+Math.min(i,BANDS-1)*SIDES+j).points[i==BANDS?6:5]);
                center.mul(1F/SIDES);
            }
            reach=Math.min(1F,.22F+centers[BANDS].distance(centers[0])*1.23F);
        }
    }
    private final Thorn[] horns=new Thorn[THORNS];
    // Scratch positions are entirely local to the current render pass. Never change
    // authored vertices used by projectedItem, shattering or the opposite wrist.
    private final Vector3f[] skin=new Vector3f[8];
    private final Vector3f normal=new Vector3f(), edge=new Vector3f();
    private boolean bindHorns(){
        int start=parts.size()-THORNS*CELLS;
        if(!paired||start<0)return false;
        // Fall back to the authored static surface if a different topology is supplied.
        for(int i=start;i<parts.size();i++){
            int k=(i-start)%CELLS;
            var cell=parts.get(i);
            if(cell.points.length!=8||cell.vein||cell.attachment||cell.mask!=(2|(k<6?32:0)|(k>=18?16:0)))return false;
            if(k<CELLS-SIDES&&!cell.points[6].equals(parts.get(i+SIDES).points[5]))return false;
        }
        for(int i=0;i<skin.length;i++)skin[i]=new Vector3f();
        for(int h=0;h<horns.length;h++)horns[h]=new Thorn(parts,start+h*CELLS);
        return true;
    }
    private void extrude(float extension,float compression,float vibration,float thrust,float aim,
                         boolean ranged,boolean heavy,boolean handView,float load){
        float forward=(ranged?.355F:heavy?.59F:.455F)*extension;
        float scale=handView?.43F:1F;
        for(int h=0;h<horns.length;h++){
            var horn=horns[h];
            float drive=scale*horn.reach*(1F+.22F*aim);
            float twitch=vibration*((h&1)==0?1F:-.84F);
            for(int i=1;i<=BANDS;i++){
                float t=ALONG[i];
                // Blood fills the socket before the curved tip uncoils. Stretch the
                // shaft along its native arc and send the final section toward contact.
                float run=t*(.69F+.31F*t);
                float lift=run*drive*(forward-(.048F+.036F*load)*compression+.011F*twitch);
                horn.offset[i].set(horn.centers[i]).sub(horn.centers[0])
                        .mul(drive*(.235F*extension-.09F*compression))
                        .fma(lift,front).fma(-aim*.175F*lift,right).fma(run*scale*(.012F*twitch-.068F*load*compression),up);
                horn.swell[i]=scale*(1-t)*(.21F*compression+.14F*thrust+.054F*twitch);
            }
        }
    }
    private void poseBand(Part part,int cell){
        var horn=horns[cell/CELLS];
        int band=cell%CELLS/SIDES;
        for(int k=0;k<8;k++){
            int row=band+((k&2)>>1);
            Vector3f pt=part.points[k];
            if(row==0)skin[k].set(pt);
            else skin[k].set(pt).sub(horn.centers[row]).mul(horn.swell[row]).add(pt).add(horn.offset[row]);
        }
    }
    private Vector3f surfaceNormal(int f,Vector3f fallback){
        int[] face=faces[f];
        normal.set(skin[face[1]]).sub(skin[face[0]]).cross(edge.set(skin[face[2]]).sub(skin[face[0]]));
        return normal.lengthSquared()>1E-15F?normal.normalize():fallback;
    }
    private final boolean thornLayout;
    /** A short cutting wake on each raised plate. The defending hand owns the long
     * stroke and the other wrist catches the trailing flecks. No world particles. */
    private void wake(MultiBufferSource buffers,PoseStack.Pose pose,float xSign,float age,float thrust,
                      float compression,float aim,boolean heavy,boolean ranged,boolean first,float intensity){
        float peak=ranged?3.3F:heavy?6F:4.8F;
        float impact=Math.max(0,1-age/(heavy?3.7F:2.8F));
        float kick=Math.max(0,1-Math.abs(age-peak)/(ranged?1.45F:2.0F));
        if(impact+kick<.04F)return;
        boolean returning=kick>impact;
        float strength=(returning?kick*(.5F+.5F*thrust):impact*(.85F+.15F*compression))
                *(1F+Math.min(aim,0F)*.67F)*(first?.64F:1F)*intensity;
        float phase=returning?(age-peak)/(ranged?2.9F:4F)+.5F:1-impact;
        int count=first?3:aim<-.35F?4:heavy?9:7;
        var sparks=buffers.getBuffer(RenderType.entityTranslucent(com.codex.blacklight.client.renderer.ConsumedMobVisuals.WHITE));
        var point=new Vector3f();
        for(int ray=0;ray<count;ray++){
            boolean main=ray<2;
            float seed=ray*2.39996F+(returning?.61F:0F);
            float rise=main?(ray==0?.69F:-.53F):(float)Math.sin(seed)*1.17F;
            float outward=main?.82F:.17F+.52F*(float)Math.cos(seed);
            float slope=rise+(ranged?.32F:0F)+aim*.19F;
            float reach=(first?.58F:1F)*(heavy?.89F:ranged?.74F:.67F);
            float start=(.035F+phase*(main?.75F:1F)+.027F*(ray%4))*reach;
            float length=reach*(main?(ranged?.49F:.37F):.043F+.084F*(ray%3))*(1-phase*.65F);
            float size=(main?.018F:.008F)*(heavy?1.35F:ranged?.68F:1F)*(.4F+.6F*strength);
            int layers=main?2:1;
            for(int layer=0;layer<layers;layer++){
                boolean core=layer==1||ray%3==2;
                int red=255,green=core?(ranged?247:199):(heavy?44:71),blue=core?(ranged?208:119):37;
                int alpha=Math.min(255,(int)(strength*(core?255:204)));
                for(int v=0;v<4;v++){
                    int i=xSign<0?3-v:v;
                    float at=start+length*(i==0?0:i==2?1:.28F);
                    float side=(i==1?size:i==3?-size:0)*(core?.35F:1F);
                    float x=.125F-outward*at-side*slope;
                    float y=.064F+slope*at-side*outward-at*at*(main?.21F:.56F);
                    float z=.474F+(returning?.11F:0F)+at*(ranged?.63F:.29F)+.021F*(ray%4)+.004F*layer;
                    point.set(front).mul(z).fma(x,right).fma(y,up);
                    sparks.vertex(pose.pose(),point.x*xSign,point.y,point.z).color(red,green,blue,alpha).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(pose.normal(),front.x*xSign,front.y,front.z).endVertex();
                }
            }
        }
    }
    private static float smooth(float value) {
        float t=Math.max(0,Math.min(1,value));
        return t*t*(3-2*t);
    }
    // Resolve the leading wrist at contact, before the counter rotates the character.
    // Preserve the sign at the rear seam instead of using sin(pi) to select an arm.
    private static float handBias(float turn,boolean rightHand) {
        float weight=smooth((Math.abs(turn)-.68F)/.82F);
        return rightHand==(turn>=0)?weight:-weight;
    }
    private static float initialTurn(ParryPulse.Contact contact){
        float turn=contact.heading()-contact.yaw();
        float pi=(float)Math.PI;
        return turn<=-pi?turn+2*pi:turn>pi?turn-2*pi:turn;
    }
    private static float wristAge(ParryPulse pulse,float trailing) {
        float t=pulse.age();
        float lag=trailing*(pulse.ranged()?.63F:pulse.heavy()?1.48F:1.13F);
        // Keep the second stroke late through peak extension, then meet the same
        // rest pose before the server's 12-tick presentation expires.
        return t-lag*(1-smooth((t-7.5F)/4.5F));
    }
    private static float reach(float turn,float trailing,boolean heavy) {
        float rear=smooth((Math.abs(turn)-1.57F)/1.12F);
        return 1F-.25F*trailing-rear*((heavy?.26F:.19F)+.23F*trailing);
    }
    private static float flash(float t){
        return t>=0&&t<6?1-t/6:0;
    }
    private static float catchLight(float t,float bias){
        if(bias>=0)return flash(t)*(1+.18F*bias);
        float delayed=t+1.35F*bias;
        return flash(delayed)*(1+.71F*bias)*smooth(delayed/.72F+1+bias);
    }
    private static float impactBias(DefenseImpact hit,float yaw,boolean rightHand){
        double a=Math.toRadians(yaw),s=Math.sin(a),c=Math.cos(a);
        double lateral=hit.x()*c+hit.z()*s, rear=hit.z()*c-hit.x()*s;
        double length=Math.hypot(lateral,rear);
        if(length<.01)return 0F;
        if(rear>0) {
            float right=GuardReactionClock.rightCatches((float)(lateral/length))?1F:-1F;
            return rightHand?right:-right;
        }
        return handBias((float)Math.atan2(lateral,-rear),rightHand);
    }
    // Deployment is shorter than the 10-tick toggle interval. Sample the server
    // stamp directly so changing perspective or re-entering view cannot replay it.
    static float shellStrength(UtilityState utility,boolean active,boolean paired,boolean rightHand,double now) {
        if(utility.broken())return 0;
        double age=Math.max(0,now-utility.changedAt());
        if(!active) {
            if((utility.previousDefense()&PowerForm.SHIELD.bit())==0)return 0;
            return Math.max(0,1-(float)age*(paired?.125F:.208F));
        }
        if(utility.hitAt()>=utility.changedAt()&&utility.hitAt()<=now&&utility.hitAt()>0)return 1;
        double lag=paired&&rightHand?4.0/3.0:0;
        return Math.min(1,(float)Math.max(0,age-lag)*(paired?(rightHand?.178F:.19F):.273F));
    }
    // Only the shared parry response can drive the spines. The most recent
    // durability change may be a soft hit during the same stroke.
    static ParryPulse wristPulse(UtilityState utility,ParryPulse pulse,float trailing,float yaw) {
        if(!pulse.active()||trailing<=0)return pulse;
        return utility.guard().pulse().sample(wristAge(pulse,trailing),yaw);
    }
    private static final class State {
        long hit, routedAt=Long.MIN_VALUE;
        float bias, hp;
        int stage;
        State(UtilityState data) { hit = data.hitAt(); hp = data.shield(); stage = data.damageStage(); }
    }
    // At rest adjacent plates share positions but not necessarily normals or UVs.
    // Keep both winding orders, and preserve each damage stage's exact holes.
    static final class FixedShell {
        final Vector3f[] points, normals;
        final int[][] base, glow;
        final float[] xyz;
        final int[] packed;
        private static int index(Map<Vector3f,Integer> map,Vector3f value) {
            int count=map.size();
            Integer old=map.putIfAbsent(value,count);
            return old==null?count:old;
        }
        FixedShell(List<Part> parts,int[][] faces,int stage){
            int count=0,lit=0;
            for(var part:parts)if(part.maxStage>=stage){
                int n=Integer.bitCount(part.mask&((1<<faces.length)-1))*16;
                count+=n;
                if(part.vein)lit+=n;
            }
            var pos=new LinkedHashMap<Vector3f,Integer>();
            var dir=new LinkedHashMap<Vector3f,Integer>();
            base=new int[2][count];
            glow=new int[2][lit];
            int at=0,light=0;
            for(var part:parts){
                if(part.maxStage<stage)continue;
                for(int f=0;f<faces.length;f++){
                    if((part.mask&(1<<f))==0)continue;
                    int n=index(dir,part.normals[f]);
                    for(int v=0;v<4;v++){
                        int p=index(pos,part.points[faces[f][v]])*3;
                        int u=Float.floatToRawIntBits(part.uv[v==1||v==2?2:0]);
                        int t=Float.floatToRawIntBits(part.uv[v<2?1:3]);
                        for(int side=0;side<2;side++){
                            int dst=at+(side==0?v:3-v)*4;
                            var corners=base[side];
                            corners[dst]=p; corners[dst+1]=n;
                            corners[dst+2]=u; corners[dst+3]=t;
                        }
                    }
                    if(part.vein){
                        for(int side=0;side<2;side++)System.arraycopy(base[side],at,glow[side],light,16);
                        light+=16;
                    }
                    at+=16;
                }
            }
            points=pos.keySet().toArray(Vector3f[]::new);
            normals=dir.keySet().toArray(Vector3f[]::new);
            xyz=new float[points.length*3];packed=new int[normals.length];
        }
        void project(PoseStack.Pose pose,float sign,Vector3f scratch){
            int j=0;
            for(var p:points){
                pose.pose().transformPosition(p.x*sign,p.y,p.z,scratch);
                xyz[j++]=scratch.x;xyz[j++]=scratch.y;xyz[j++]=scratch.z;
            }
            j=0;
            for(var n:normals){
                pose.normal().transform(n.x*sign,n.y,n.z,scratch);
                packed[j++]=ShaderQuads.normal(scratch.x,scratch.y,scratch.z);
            }
        }
    }
    // A first-person guard can sit mostly below the screen. Reject a quad only
    // when all four corners are beyond the same clip plane, with overscan for
    // camera jitter. Crossing the eye plane, GUI and shadow views stay intact.
    static final class HandClip {
        private final org.joml.Matrix4f clip=new org.joml.Matrix4f();
        private byte[] sides=new byte[0];
        int[] visible=new int[0];

        boolean project(float[] xyz,org.joml.Matrix4f projection,org.joml.Matrix4f view){
            if(projection.m23()!=-1F||projection.m33()!=0F||!projection.isFinite()||!view.isFinite())return false;
            clip.set(projection).mul(view);
            if(sides.length<xyz.length)sides=new byte[xyz.length];
            for(int i=0;i<xyz.length;i+=3){
                float x=xyz[i],y=xyz[i+1],z=xyz[i+2];
                float w=clip.m03()*x+clip.m13()*y+clip.m23()*z+clip.m33();
                if(!(w>.001F)){sides[i]=0;continue;}
                float u=clip.m00()*x+clip.m10()*y+clip.m20()*z+clip.m30();
                float v=clip.m01()*x+clip.m11()*y+clip.m21()*z+clip.m31();
                float edge=1.12F*w+.001F;
                sides[i]=(byte)((u < -edge?1:u > edge?2:0) | (v < -edge?4:v > edge?8:0));
            }
            return true;
        }
        int select(int[] source){
            if(visible.length<source.length)visible=new int[source.length];
            int out=0;
            for(int i=0;i<source.length;i+=16){
                if((sides[source[i]]&sides[source[i+4]]&sides[source[i+8]]&sides[source[i+12]])!=0)continue;
                System.arraycopy(source,i,visible,out,16);
                out+=16;
            }
            return out;
        }
    }
    private final HandClip handClip=new HandClip();
    private final FixedShell[] fixed=new FixedShell[3];
    FixedShell fixedShell(int stage){
        if(fixed[stage]==null)fixed[stage]=new FixedShell(parts,faces,stage);
        return fixed[stage];
    }
    private final List<Part> parts = new ArrayList<>();
    private final Map<AbstractClientPlayer,State> leftStates = new WeakHashMap<>();
    private final Map<AbstractClientPlayer,State> rightStates = new WeakHashMap<>();
    private final List<Part> veins = new ArrayList<>();
    private final boolean paired;
    private final int[][] faces;
    private final org.joml.Matrix4f itemBasis;
    private final Vector3f right, up, front;
    public BlockShieldModel() {
        this("/assets/blacklight/models/shield_block.json");
    }
    public BlockShieldModel(String resourcePath) {
        paired=resourcePath.endsWith("shield_heller_spiked.json");
        try (var input = getClass().getResourceAsStream(resourcePath)) {
            if (input == null) throw new IllegalStateException("Missing rebuilt shield model: " + resourcePath);
            var root = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            right=vector(root.getAsJsonArray("right"));up=vector(root.getAsJsonArray("up"));front=vector(root.getAsJsonArray("front"));
            faces = new int[root.getAsJsonArray("faces").size()][4];
            for (int f=0; f<faces.length; f++) for (int i=0; i<4; i++) faces[f][i]=root.getAsJsonArray("faces").get(f).getAsJsonArray().get(i).getAsInt();
            for (var entry:root.getAsJsonArray("parts")) {
                var data=entry.getAsJsonObject(); var vertices=data.getAsJsonArray("points"); Vector3f[] points=new Vector3f[vertices.size()];
                for(int i=0;i<points.length;i++) { var p=vertices.get(i).getAsJsonArray();points[i]=new Vector3f(p.get(0).getAsFloat(),p.get(1).getAsFloat(),p.get(2).getAsFloat()); }
                Vector3f[] normals=new Vector3f[faces.length];
                for(int f=0;f<faces.length;f++) normals[f]=new Vector3f(points[faces[f][1]]).sub(points[faces[f][0]])
                        .cross(new Vector3f(points[faces[f][2]]).sub(points[faces[f][0]])).normalize();
                var tile=data.getAsJsonArray("uv");
                float[] uv=new float[4];
                for(int k=0;k<4;k++)uv[k]=tile.get(k).getAsFloat();
                float[] delay=new float[points.length];
                for(int i=0;i<points.length;i++){
                    var q=points[i];
                    // Shared vertices use the same clock so the surface stays continuous as it opens.
                    delay[i]=data.get("attachment").getAsBoolean()?0:Math.min(.54F,
                            Math.abs(q.dot(up))*.44F+Math.abs(q.dot(right))*.48F+(data.get("vein").getAsBoolean()?.06F:0F));
                }
                parts.add(new Part(points,normals,data.get("material").getAsInt(),data.get("maxStage").getAsInt(),
                        data.get("attachment").getAsBoolean(),uv,data.get("mask").getAsInt(),data.get("vein").getAsBoolean(),delay));
            }
        } catch(Exception e) { throw new IllegalStateException("Cannot load rebuilt block shield",e); }
        for (var part:parts) if (part.vein) veins.add(part);
        thornLayout=bindHorns();
        itemBasis=buildItemFrame();
    }
    private static Vector3f vector(com.google.gson.JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
    }
    /** Rebase the source grip mesh to Minecraft's builtin shield plate centre. */
    public org.joml.Matrix4f itemFrame() {return new org.joml.Matrix4f(itemBasis);}
    private org.joml.Matrix4f buildItemFrame() {
        var basis=new org.joml.Matrix4f().m00(right.x).m01(right.y).m02(right.z)
                .m10(up.x).m11(up.y).m12(up.z).m20(front.x).m21(front.y).m22(front.z).invert();
        var min=new Vector3f(Float.POSITIVE_INFINITY);var max=new Vector3f(Float.NEGATIVE_INFINITY);
        var local=new Vector3f();
        for(var part:parts)for(var point:part.points){basis.transformPosition(point,local);min.min(local);max.max(local);}
        var center=min.add(max).mul(.5F);
        return new org.joml.Matrix4f().translation(0,0,-1.5F/16F).scale(1,-1,-1)
                .translate(-center.x,-center.y,-center.z).mul(basis);
    }
    public com.codex.blacklight.client.animation.FirstPersonPose.Result projectedItem(org.joml.Matrix4f frame,org.joml.Matrix4f projection) {
        float near=Float.POSITIVE_INFINITY,x=0,y=0;
        var p=new Vector3f();
        for(var part:parts)for(var point:part.points){frame.transformPosition(point,p);near=Math.min(near,-p.z);x=Math.max(x,Math.abs(p.x*projection.m00()/-p.z));y=Math.max(y,Math.abs(p.y*projection.m11()/-p.z));}
        return new com.codex.blacklight.client.animation.FirstPersonPose.Result(new org.joml.Matrix4f[0],near,x,y);
    }
    public void render(AbstractClientPlayer player, PoseStack stack, MultiBufferSource buffers, int light, float partial) {
        render(player, stack, buffers, light, partial, false);
    }
    public void render(AbstractClientPlayer player, PoseStack stack, MultiBufferSource buffers, int light, float partial, boolean mirror) {
        render(player,stack,buffers,light,partial,mirror,mirror);
    }
    // In first person the hand renderer has already mirrored the camera transform.
    public void render(AbstractClientPlayer player, PoseStack stack, MultiBufferSource buffers,
                       int light,float partial,boolean mirror,boolean rightHand) {
        var states=rightHand?rightStates:leftStates;
        var data=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if(!player.isAlive()||!data.isInfected()||!data.isPrototypeMode()){states.remove(player);return;}
        var utility=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.UTILITY_STATE);
        boolean active=UtilityPowerSystem.active(player,PowerForm.SHIELD),enabled=active&&!utility.broken();
        State state=states.get(player);
        if(state==null&&!active&&(utility.previousDefense()&PowerForm.SHIELD.bit())==0)return;
        double now=(double)player.level().getGameTime()+partial;
        if(state==null){state=new State(utility);states.put(player,state);}
        float shell=shellStrength(utility,active,paired,rightHand,now);
        int stage=utility.damageStage();
        boolean effects=!VisionPowerRenderer.drawingSilhouettes()&&!com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        if(shell<=.001F && !(active&&utility.broken()))return;
        stack.pushPose();
        com.codex.blacklight.client.ClientPoseMatrices.multiply(stack,com.codex.blacklight.client.animation.DefenseImpactPose.shield(player,partial));
        var hit=ModAttachments.getData(player, ModAttachments.DEFENSE_IMPACT);
        float elapsed=GuardReactionClock.age(player,utility.hitAt(),partial);
        boolean owned=paired&&ParryPulse.owns(player,utility.hitAt());
        boolean localized=hit.shield()&&Math.abs(hit.at()-utility.hitAt())<=2
                &&(!paired||!ParryPulse.owns(player,hit.at()));
        if(localized&&state.routedAt!=hit.at()){
            state.routedAt=hit.at();
            state.bias=impactBias(hit,GuardReactionClock.facing(player,hit.at()),rightHand);
        }
        float bias=paired&&localized?state.bias:0F;
        if(effects && utility.hitAt()!=state.hit) {
            if(!owned&&elapsed>=0&&elapsed<3&&utility.shield()<state.hp) {
                double yaw=Math.toRadians(player.getYRot());
                double across=hit.x()*Math.cos(yaw)+hit.z()*Math.sin(yaw);
                boolean lateral=Math.abs(bias)>.5F;
                boolean both=!localized||(!lateral&&Math.abs(across)<.25)||utility.broken();
                if(!paired||both||(lateral?bias>0:rightHand==(across>0))) {
                    // Start close to the contact height, then sample several separated plates.
                    float y=localized?Math.max(-.48F,Math.min(.48F,hit.hitY()-.93F)):0F;
                    int first=-1; float shortest=Float.MAX_VALUE;
                    for(int i=0;i<parts.size();i++) {
                        var p=parts.get(i);
                        if(p.attachment||p.maxStage<state.stage||p.vein||(stage>state.stage&&p.maxStage>=stage))continue;
                        float d=Math.abs(p.points[0].dot(up)-y)-.23F*p.points[0].dot(front);
                        if(d<shortest){first=i;shortest=d;}
                    }
                    int budget=utility.broken()?20:stage>state.stage?8:2;
                    if(paired&&both)budget/=2;
                    for(int n=0;first>=0&&n<parts.size()&&budget>0;n++) {
                        var p=parts.get((first+37*n)%parts.size());
                        if(p.attachment||p.maxStage<state.stage||p.vein||(stage>state.stage&&p.maxStage>=stage))continue;
                        var points=p.points;
                        if(mirror) {
                            points=new Vector3f[8];
                            for(int i=0;i<8;i++){var v=p.points[i];points[i]=new Vector3f(-v.x,v.y,v.z);}
                        }
                        ShieldShardEffects.capture(player,stack,points,p.material,light,partial,utility.broken());
                        budget--;
                    }
                }
            }
            state.hit=utility.hitAt();
        }
        if(effects){state.hp=utility.shield();state.stage=stage;}
        var pose=stack.last();
        float xSign=mirror?-1F:1F;
        var response=ParryPulse.sample(player,partial);
        boolean counter=paired&&enabled&&response.active();
        float turn=counter?initialTurn(utility.guard().pulse()):0F;
        float side=handBias(turn,rightHand);
        float trailing=Math.max(0,-side);
        response=wristPulse(utility,response,trailing,net.minecraft.util.Mth.rotLerp(partial,player.yRotO,player.getYRot()));
        boolean parry=counter&&response.active();
        float emphasis=1F-.62F*trailing;
        // Give a fresh ordinary hit its own flash without cutting the stroke short.
        float flare=owned?(parry?flash(response.age())*emphasis:0F):catchLight(elapsed,bias);
        double beat=now*.265+player.getId();
        double blood=Math.pow(.5+.5*Math.sin(beat),5);
        int circulation=(int)Math.min(255,92+39*blood+130*flare);
        int pulseTint=(circulation<<24) | 0xFFFFFF;
        boolean handView=parry&&com.codex.blacklight.client.renderer.StandalonePlayerRendering.nativeHandPass();
        float aim=parry?(float)Math.sin(response.turn())*(rightHand?1F:-1F):0F;
        float load=parry&&response.heavy()&&!response.ranged()?Math.abs(side):0F;
        if(parry&&thornLayout){
            float stretch=reach(turn,trailing,load>0);
            // A heavy flank catch drives the tips down before unfurling them,
            // then rolls the keratin back into its sockets as the arms recover.
            float recoil=1-.43F*load*smooth((response.age()-6.45F)/2.05F);
            extrude(response.extension()*stretch*recoil,response.compression(),response.vibration()*emphasis,
                    response.thrust()*stretch,aim,response.ranged(),response.heavy(),handView,load);
        }
        float surge=parry?emphasis*Math.min(1F,.38F*response.settle()+.52F*response.thrust()
                +.39F*response.compression()+.18F*response.vibration()):0F;
        int firstHorn=parts.size()-THORNS*CELLS;
        FixedShell projectedShell=null;
        boolean clipHand=false;
        for(int pass=0;pass<(effects?2:1);pass++){
            boolean emission=pass==1;
            var out=buffers.getBuffer(emission?RenderType.entityTranslucentEmissive(GLOW):RenderType.entityCutoutNoCull(SKIN));
            try(var page=ShaderQuads.beginModel(out)){
                if(page!=null && !parry && shell==1F && stage>=0 && stage<fixed.length){
                    if(projectedShell==null){
                        projectedShell=fixedShell(stage);
                        projectedShell.project(pose,xSign,screenNormal);
                        clipHand=effects && com.codex.blacklight.client.renderer.StandalonePlayerRendering.nativeHandPass()
                                && handClip.project(projectedShell.xyz,
                                        com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix(),
                                        com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix());
                    }
                    int[] index=(emission?projectedShell.glow:projectedShell.base)[mirror?1:0];
                    int length=clipHand?handClip.select(index):index.length;
                    page.skin(projectedShell.xyz,projectedShell.packed,clipHand?handClip.visible:index,length,emission?pulseTint:-1,
                            OverlayTexture.NO_OVERLAY,emission?LightTexture.FULL_BRIGHT:light);
                    continue;
                }
                var batch=emission?veins:parts;
                boolean animate=parry&&thornLayout&&!emission;
                for(int partIndex=0;partIndex<batch.size();partIndex++) {
                    Part p=batch.get(partIndex);
                    if(p.maxStage<stage)continue;
                    float strength=p.attachment&&active&&utility.broken()?1:shell;
                    if(strength<=.001F)continue;
                    int packed=emission?LightTexture.FULL_BRIGHT:light;
                    boolean thorn=animate&&partIndex>=firstHorn;
                    if(thorn)poseBand(p,partIndex-firstHorn);
                    int tint=emission?pulseTint:0xFFFFFFFF;
                    float tremor=0;
                    if(parry&&p.vein){
                        float flow=.5F+.5F*(float)Math.sin(response.age()*1.87F
                                -p.points[0].dot(up)*6F-p.points[0].dot(right)*4F);
                        if(emission)tint=(Math.min(255,circulation+(int)((113+59*flow)*surge))<<24)|0xFFFFFF;
                        tremor=emphasis*(.0027F*response.vibration()+.002F*response.thrust());
                    }
                    if(page!=null){
                        // Every shell and vein tint is white RGB with varying alpha.
                        var coords=thorn?skin:p.points;
                        int projected=0;
                        for(int f=0;f<faces.length;f++){
                            if((p.mask&(1<<f))==0)continue;
                            var face=faces[f];
                            for(int index:face){
                                int bit=1<<index;
                                if((projected&bit)!=0)continue;
                                projected|=bit;
                                var q=coords[index];
                                float grow=1;
                                if(strength<1){
                                    float phase=Math.max(0,(strength-p.delay[index])/(1-p.delay[index]));
                                    grow=phase*phase*(3-2*phase);
                                }
                                pose.pose().transformPosition((q.x*grow+front.x*tremor)*xSign,
                                        q.y*grow+front.y*tremor,q.z*grow+front.z*tremor,screen[index]);
                            }
                            var n=thorn?surfaceNormal(f,p.normals[f]):p.normals[f];
                            pose.normal().transform(n.x*xSign,n.y,n.z,screenNormal);
                            int normal=ShaderQuads.normal(screenNormal.x,screenNormal.y,screenNormal.z);
                            float u0=p.uv[0],u1=p.uv[2],t0=p.uv[mirror?3:1],t1=p.uv[mirror?1:3];
                            page.quad(screen[face[mirror?3:0]],screen[face[mirror?2:1]],
                                    screen[face[mirror?1:2]],screen[face[mirror?0:3]],
                                    tint,OverlayTexture.NO_OVERLAY,packed,normal,u0,t0,u1,t0,u1,t1,u0,t1);
                        }
                        continue;
                    }
                    for(int f=0;f<faces.length;f++) {
                        if ((p.mask & (1<<f))==0)continue;
                        var n=thorn?surfaceNormal(f,p.normals[f]):p.normals[f];
                        for(int stepV=0;stepV<4;stepV++) {
                            int v=mirror?3-stepV:stepV;
                            int index=faces[f][v];
                            var q=thorn?skin[index]:p.points[index];
                            float grow=1;
                            if(strength<1) {
                                float phase=Math.max(0,(strength-p.delay[index])/(1-p.delay[index]));
                                grow=phase*phase*(3-2*phase);
                            }
                            float u=p.uv[(v==1||v==2)?2:0],t=p.uv[v<2?1:3];
                            out.vertex((pose).pose(),(q.x*grow+front.x*tremor)*xSign,q.y*grow+front.y*tremor,q.z*grow+front.z*tremor).color(tint)
                                    .uv(u,t).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(packed).normal((pose).normal(),n.x*xSign,n.y,n.z).endVertex();
                        }
                    }
                }
            }
        }
        if(parry&&effects)
            wake(buffers,pose,xSign,response.age(),response.thrust(),response.compression(),aim,
                    response.heavy(),response.ranged(),handView,emphasis);
        if(effects&&active&&utility.broken()) {
            float recovery=utility.rebuildProgress(now);
            // The rebuild remains non-blocking until the server restores shield HP.
            float pulse=.03F+.07F*recovery+(float)Math.sin(now*.65)*.008F;
            var veins=buffers.getBuffer(RenderType.entityTranslucent(com.codex.blacklight.client.renderer.ConsumedMobVisuals.WHITE));
            for(int lane=0;lane<3;lane++)for(int v=0;v<4;v++) {
                float y=(lane-1)*.04F+(v==1||v==2?.012F:0),z=v<2?-pulse:pulse;
                var point=new Vector3f(front).mul(.066F).fma(y,right).fma(z,up);
                veins.vertex((pose).pose(),point.x,point.y,point.z).color(111,27,28,180).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal((pose).normal(),front.x,front.y,front.z).endVertex();
            }
        }
        stack.popPose();
    }
}
