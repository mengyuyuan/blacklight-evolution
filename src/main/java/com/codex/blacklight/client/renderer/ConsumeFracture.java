package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.ConsumeVictimPose;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HunterConsume;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;

/** Anatomical separation of the inherited pose; cut pieces no longer animate as a live receiver.
 * Source split markers and Minecraft fragment return timings have separate clocks. */
public final class ConsumeFracture implements MultiBufferSource {
    public enum Style { HEAD_CRUSH, RIP, SEVER, CRUSH, COIL, HEAD_IMPACT, LASH, ARM_RIP, CHEST_ABSORB }
    public record Phase(PowerForm form,float progress,float opening,float returnFlow,float contact,Style style,boolean nativeEvents) {
        public Phase(PowerForm form,float progress,float opening,float returnFlow,float contact,Style style){
            this(form,progress,opening,returnFlow,contact,style,false);
        }
    }
    private final LivingEntity receiver;
    private final float renderPartial;
    private ConsumeBodyImpact.Frame recoil;
    private Vec3 renderCamera;
    private final MultiBufferSource target;
    private final Matrix4f frame,inverse;
    private final Vector3f sink;
    private final Phase phase;
    private final float spread;
    private final int divisions;
    private final int seed,light;
    private final boolean headOnly;
    private final HunterReturn pairedReturn;
    private HeavySeparation separation;
    private boolean bridged;
    private final Vector3f normalScratch = new Vector3f();
    private final boolean bisect;
    private final boolean sourcedReceiver;
    private final boolean physicalPull;
    private final float materialFront;
    private final boolean pairedSkinEffect;
    private final Vector3f cutNormal;
    private final Vector3f cutCenter=new Vector3f();
    private final Vector3f up,side,spinAxis,ground;
    private final float fragmentAge;
    private final Vector3f[] pieceCenter={new Vector3f(),new Vector3f()};
    private final Vector3f[] pieceLow={new Vector3f(),new Vector3f()},pieceHigh={new Vector3f(),new Vector3f()};
    private final float[] pieceFloor=new float[2];
    private final org.joml.Quaternionf[] pieceSpin={new org.joml.Quaternionf(),new org.joml.Quaternionf()};
    private final Map<RenderType,Collector> streams=new LinkedHashMap<>();
    private final Map<ModelPart,Integer> modelParts=new IdentityHashMap<>();
    private final Vector3f[] centers=new Vector3f[ConsumeAnatomy.COUNT];
    private final float[] radii=new float[ConsumeAnatomy.COUNT];
    private final boolean[] present=new boolean[ConsumeAnatomy.COUNT];
    private static final float[][] UNIT_WEIGHTS=new float[ConsumeAnatomy.COUNT][ConsumeAnatomy.COUNT];
    static{for(int i=0;i<ConsumeAnatomy.COUNT;i++)UNIT_WEIGHTS[i][i]=1F;}
    private final PoseStack bridgePose=new PoseStack();
    private final org.joml.Matrix3f scratchInvRot=new org.joml.Matrix3f();
    private final Vector3f scratchDisplaced=new Vector3f(),scratchOffset=new Vector3f(),scratchLocal=new Vector3f(),scratchRadial=new Vector3f(),scratchSink=new Vector3f(),scratchCapU=new Vector3f(),scratchCapV=new Vector3f();
    private final List<V> polyBuf=new ArrayList<>(8),clipBufA=new ArrayList<>(16),clipBufB=new ArrayList<>(16),clipBufC=new ArrayList<>(16),clipBufD=new ArrayList<>(16);
    private record Edge(Vector3f a,Vector3f b) {}

    public static Phase phase(LivingEntity mob,float partial) {
        var v=com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL);
        var form=PowerForm.values()[net.minecraft.util.Mth.clamp(v.form(),0,PowerForm.values().length-1)];
        boolean large=ConsumeSequence.mountedStage(v.stage());
        // A mounted blade scene has no human receiver split event. Keep its
        // posed skin connected as the tissue returns to the rider.
        Style style=switch(form){case CLAWS->Style.HEAD_CRUSH;case MUSCLE_MASS->Style.RIP;case BLADE->large?Style.CHEST_ABSORB:Style.SEVER;case HAMMERFISTS->Style.CRUSH;case WHIPFIST->Style.COIL;default->large?Style.RIP:Style.HEAD_CRUSH;};
        if(!v.consuming())return new Phase(form,0,0,0,1,style);
        if(v.stage()==ConsumeVisual.HUNTER_CONSUME) {
            float seconds=HunterConsume.seconds(v,mob.level().getGameTime(),partial);
            float begin=HunterConsume.EFFECT_BEGIN_SECONDS,reverse=HunterConsume.EFFECT_REVERSE_SECONDS,end=HunterConsume.COMPLETE_SECONDS;
            // Source supplies Head/start/reverse/consume events. Mesh shrink is our shader substitute.
            return new Phase(form,seconds/end,smooth((seconds-begin)/(reverse-begin)),
                    smooth((seconds-reverse)/(end-reverse)),begin/end,mob instanceof com.codex.blacklight.entity.BlacklightHunter ? Style.HEAD_CRUSH : Style.CHEST_ABSORB);
        }
        var scene=com.codex.blacklight.combat.ConsumeReceiverScene.profile(form,large,v.variant());
        if(scene!=null){
            float seconds=v.elapsed(mob.level().getGameTime(),partial)/20F;
            // Some source branches begin the consume shader before spawnGib.
            // Never pull the complete body away before its actual separation.
            float flowStart=com.codex.blacklight.combat.ConsumeReceiverScene.flowStartSeconds(form,v.variant(),scene);
            float flowEnd=form==PowerForm.NONE && v.variant()==com.codex.blacklight.combat.ConsumeVariant.BEATDOWN
                    ? com.codex.blacklight.combat.ConsumeReceiverScene.absorptionSeconds(form,v.variant()) : scene.finishSeconds();
            return new Phase(form,net.minecraft.util.Mth.clamp(seconds/scene.finishSeconds(),0,1),
                    smooth((seconds-scene.deformSeconds())/scene.settleSeconds()),
                    smooth((seconds-flowStart)/(flowEnd-flowStart)),
                    (scene.style().equals("SEVER")?scene.deformSeconds():scene.effectSeconds())/scene.finishSeconds(),
                    v.grip()!=0?Style.CHEST_ABSORB:Style.valueOf(scene.style()),true);
        }
        float t=v.motionProgress(mob.level().getGameTime(),partial),hit=ConsumeSequence.contact(form,large);
        // prototype_consume / blades / receiver: two spawnGib records and
        // visibility switch at 0.833333s. Geometry/trajectory below adapt this to MC.
        if(form==PowerForm.BLADE&&!large)hit=.833333F/Math.max(.05F,(v.duration()-1)/20F);
        float flow=large?ConsumeSequence.mountedReturn((mob.level().getGameTime()-v.started())+partial,
                v.duration(),ConsumeSequence.completionTick(form,true,v.variant()))
                :smooth((t-(ConsumeSequence.completion(form,false)-.125F))/.125F);
        return new Phase(form,t,smooth((t-hit)/.08F),flow,hit,style);
    }
    private static float smooth(float t){t=net.minecraft.util.Mth.clamp(t,0,1);return t*t*(3-2*t);}
    public static float cutHeight(PowerForm form){return form==PowerForm.NONE?.8F:.6F;}
    public static boolean visible(LivingEntity mob,float partial){
        if(AdaptiveRagdoll.active(mob))return false;
        var v=com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL);if(!v.consuming())return false;
        var p=phase(mob,partial);
        // Unsupported renderers must not substitute an anatomical/fixed split
        // for a missing visible blade sweep.
        if(p.style()==Style.SEVER)return false;
        var scene=com.codex.blacklight.combat.ConsumeReceiverScene.profile(p.form(),ConsumeSequence.mountedStage(v.stage()),v.variant());
        return scene!=null?v.elapsed(mob.level().getGameTime(),partial)/20F>=Math.min(scene.deformSeconds(),scene.effectSeconds()):p.progress()>=Math.max(0,p.contact()-.08F);
    }
    public void bindModel(EntityModel<?> model){modelParts.putAll(ConsumeAnatomy.model(model));}
    public ConsumeFracture(LivingEntity mob,float partial,PoseStack stack,MultiBufferSource target,Vec3 destination) {
        receiver=mob;renderPartial=partial;
        this.target=target;phase=phase(mob,partial);seed=mob.getId();
        headOnly=mob instanceof com.codex.blacklight.entity.BlacklightHunter && com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.HUNTER_CONSUME;
        sourcedReceiver=phase.nativeEvents();
        pairedSkinEffect=ChestConsumeReceiver.effect(ModAttachments.getData(mob,ModAttachments.CONSUME_VISUAL))!=null;
        physicalPull=com.codex.blacklight.client.animation.ImpactRagdoll.absorbing(mob);
        var materialScene=com.codex.blacklight.combat.ConsumeReceiverScene.profile(phase.form(),ConsumeSequence.mountedStage(com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL).stage()),com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL).variant());
        float seconds=com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL).elapsed(mob.level().getGameTime(),partial)/20F;
        materialFront=materialScene==null?phase.opening():net.minecraft.util.Mth.clamp((seconds-materialScene.effectSeconds())*1.4F,0,1);
        boolean vertical=phase.style()==Style.ARM_RIP;
        bisect=(vertical||phase.style()==Style.SEVER)&&!ConsumeSequence.mountedStage(com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL).stage());
        cutNormal=vertical?new Vector3f(1,0,0):ConsumeSequence.quadruped(mob)?new Vector3f(0,0,1):new Vector3f(0,1,0);
        light=net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getPackedLightCoords(mob,partial);
        frame=new Matrix4f(stack.last().pose()).mul(ConsumeVictimPose.effectTransform(mob,partial));
        inverse=new Matrix4f(frame).invert();
        var visual=com.codex.blacklight.registry.ModAttachments.getData(mob, ModAttachments.CONSUME_VISUAL);
        if(bisect&&!ConsumeSequence.quadruped(mob)){
            var projected=com.codex.blacklight.combat.ConsumePlacementTrack.projection(
                    com.codex.blacklight.combat.GrappleMotion.sceneKey(mob,visual),
                    com.codex.blacklight.combat.GrappleMotion.receiverProgress(mob,visual,partial)).orElse(null);
            if(projected!=null){
                var chest=com.codex.blacklight.combat.ConsumePlacementTrack.quaternion(projected,11);
                if(vertical)new org.joml.Quaternionf(-chest.x,-chest.y,chest.z,chest.w).transform(cutNormal);
                else cutNormal.set(com.codex.blacklight.combat.CorpseFragmentMotion.torsoNormal(chest));
            }
        }
        float split=ConsumeSequence.splitSeconds(phase.form(),ConsumeSequence.mountedStage(visual.stage()),visual.variant());
        fragmentAge=Float.isFinite(split)?Math.max(0,visual.elapsed(mob.level().getGameTime(),partial)/20F-split):0;
        up=inverse.transformDirection(stack.last().pose().transformDirection(new Vector3f(0,1,0))).normalize();
        side=vertical?new Vector3f(cutNormal):inverse.transformDirection(stack.last().pose().transformDirection(new Vector3f(1,0,0))).normalize();
        spinAxis=inverse.transformDirection(stack.last().pose().transformDirection(new Vector3f(0,0,1))).normalize();
        float floor=(float)(visual.origin().y-mob.getPosition(partial).y-com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob,partial).y);
        ground=inverse.transformPosition(stack.last().pose().transformPosition(new Vector3f(0,floor,0)));
        sink=inverse.transformPosition(stack.last().pose().transformPosition(new Vector3f((float)destination.x,(float)destination.y,(float)destination.z)));
        spread=net.minecraft.util.Mth.clamp(mob.getBbWidth()*.3F,.18F,.65F);
        if (visual.stage() == ConsumeVisual.HUNTER_CONSUME && !headOnly
                && mob.level().getEntity(visual.consumerId()) instanceof LivingEntity actor) {
            Vec3 grip = ConsumeTrauma.wrist(actor, mob, visual, partial)
                    .subtract(mob.getPosition(partial).add(com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob, partial)));
            Vector3f local = inverse.transformPosition(stack.last().pose().transformPosition(grip.toVector3f()));
            float span = Math.max(mob.getBbWidth() * 1.35F, mob.getBbHeight());
            var move = visual.heavyMove();
            boolean splitSkin = !(mob instanceof net.minecraft.world.entity.player.Player)
                    && com.codex.blacklight.combat.HeavyConsume.braced(mob);
            float tick = HunterConsume.seconds(visual, mob.level().getGameTime(), partial) * 20F;
            if (splitSkin) {
                Vec3 base = mob.getPosition(partial).add(com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob,partial));
                var sockets = ConsumeTrauma.heavySockets(actor, mob, visual, partial);
                Vector3f left = inverse.transformPosition(stack.last().pose().transformPosition(sockets.left().subtract(base).toVector3f()));
                Vector3f right = inverse.transformPosition(stack.last().pose().transformPosition(sockets.right().subtract(base).toVector3f()));
                if (move == com.codex.blacklight.combat.HeavyConsumeMove.ORIGINAL) right.set(local);
                var history = MountedConsumeWound.history(mob,visual);
                if (!com.codex.blacklight.client.ShaderPackCompat.shadowPass()) history.hands(tick,left,right);
                separation = new HeavySeparation(history,move,tick,visual.facing(),span,side,up,spinAxis,ground,
                        left,right,sink,com.codex.blacklight.combat.HeavyConsume.brood(mob) || mob.getBbWidth() >= .78F * mob.getBbHeight())
                        .injury(com.codex.blacklight.combat.BattleWounds.state(mob));
            }
            pairedReturn = new HunterReturn(local,sink,span,splitSkin ? 0 : HunterConsume.returnFraction(seconds));
        } else pairedReturn = null;
        divisions=bisect?2:phase.style()==Style.CRUSH?4:1;
        for(int i=0;i<centers.length;i++)centers[i]=new Vector3f(0,mob.getBbHeight()*.5F,0);
    }
    @Override public VertexConsumer getBuffer(RenderType type) {
        if(type.format()!=DefaultVertexFormat.NEW_ENTITY ||
                (type.mode()!=VertexFormat.Mode.QUADS&&type.mode()!=VertexFormat.Mode.TRIANGLES))return target.getBuffer(type);
        return streams.computeIfAbsent(type,Collector::new);
    }
    /** Custom native rigs retain their own pose and colour. Only the contacted polygons change. */
    private Vector3f surfacePointInto(Vector3f local,Vector3f out){
        frame.transformPosition(local,out);
        if(recoil==null)return out;
        var inv=com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix();
        inv.transform(out);
        var moved=recoil.cameraPoint(out,renderCamera);
        return scratchInvRot.set(inv).transpose().transform(moved);
    }
    private Vector3f surfacePoint(Vector3f local){return surfacePointInto(local,new Vector3f());}
    public void finishMountedSurface(){
        if (separation != null) { finish(); return; }
        for(var layer:streams.values())layer.flush();
        var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        renderCamera=camera;recoil=ConsumeBodyImpact.receiver(receiver,com.codex.blacklight.registry.ModAttachments.getData(receiver,com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL),renderPartial);
        if(!com.codex.blacklight.client.ShaderPackCompat.shadowPass()) {
            var inv=com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix();
            MountedConsumeWound.apply(receiver,ModAttachments.getData(receiver,ModAttachments.CONSUME_VISUAL),renderPartial,streams,v->{
                var p=inv.transform(surfacePointInto(v.p,scratchDisplaced));return camera.add(p.x,p.y,p.z);
            });
        }
        for(var entry:streams.entrySet()){
            var out=target.getBuffer(entry.getKey());
            for(var v:entry.getValue().vertices){
                var p=surfacePointInto(v.p,scratchDisplaced);
                out.vertex(p.x,p.y,p.z).color(v.r,v.g,v.b,v.a).uv(v.u,v.v).overlayCoords(v.overlay).uv2(v.light).normal(v.nx,v.ny,v.nz).endVertex();
            }
        }
        streams.clear();
    }
    public void finish() {
        // Lock the posed input before the wound patch changes its topology.
        // Normals must be brought back into the current camera's frame.
        boolean shadow = com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        if (separation != null && separation.detached()) {
            var rotation = frame.getUnnormalizedRotation(new org.joml.Quaternionf()).normalize();
            for (var entry : streams.entrySet()) {
                var layer = entry.getValue();
                layer.flush();
                separation.trace.lock(entry.getKey(),layer.vertices,layer.quads ? 4 : 3,ground,rotation,shadow);
            }
        }
        // One set of posed part pivots for skin, clothing and copied layers.
        Vector3f[] lo=new Vector3f[centers.length],hi=new Vector3f[centers.length];
        for(int i=0;i<lo.length;i++){lo[i]=new Vector3f(Float.MAX_VALUE);hi[i]=new Vector3f(-Float.MAX_VALUE);}
        for(var c:streams.values()){
            c.flush();for(var v:c.vertices)for(int a=0;a<centers.length;a++)if(v.weights[a]>.15F){lo[a].min(v.p);hi[a].max(v.p);present[a]=true;}
        }
        for(int a=0;a<centers.length;a++)if(present[a]){centers[a].set(lo[a]).add(hi[a]).mul(.5F);radii[a]=net.minecraft.util.Mth.clamp(lo[a].distance(hi[a])*.25F,.05F,.55F);}
        var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var paired=ModAttachments.getData(receiver,ModAttachments.CONSUME_VISUAL);
        renderCamera=camera;recoil=ConsumeBodyImpact.receiver(receiver,com.codex.blacklight.registry.ModAttachments.getData(receiver,com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL),renderPartial);
        if (!shadow) {
            var inv=com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix();
            MountedConsumeWound.apply(receiver,paired,renderPartial,streams,v->{
                var p=inv.transform(separation == null ? displaced(v.p,sideOf(v)) : surfacePoint(v.p));
                return camera.add(p.x,p.y,p.z);
            },separation);
        }
        if (separation != null) {
            prepareSeparation();
            if (separation != null && !shadow) updateEndpoints(paired);
        }
        if (separation == null) cutCenter.set(centers[ConsumeAnatomy.BODY]);
        if(bisect)preparePieces();
        for(var entry:streams.entrySet()){
            Collector c=entry.getValue();VertexConsumer out=target.getBuffer(entry.getKey());int count=c.quads?4:3;
            if (separation != null) {
                if (separation.split()) separateSkin(c, out, count);
                else for (V vertex : c.vertices) emit(out,vertex,0);
                continue;
            }
            if (pairedReturn != null) {
                // A continuous surface has no cut planes, caps or detached anatomy.
                for (V vertex : c.vertices) emit(out, vertex, 0);
                continue;
            }
            List<List<Edge>> caps=new ArrayList<>();for(int i=0;i<centers.length*divisions;i++)caps.add(new ArrayList<>());
            for(int i=0;i+count<=c.vertices.size();i+=count){
                polyBuf.clear();
                for(int k=0;k<count;k++)polyBuf.add(c.vertices.get(i+k));
                for(int a=0;a<centers.length;a++){
                    boolean any=false;
                    for(int k=0;k<count;k++)if(polyBuf.get(k).weights[a]>.00001F){any=true;break;}
                    if(!any)continue;
                    clipBufA.clear();clipBufA.addAll(polyBuf);
                    List<V> cur=clipBufA,next=clipBufB;
                    for(int rival=0;rival<centers.length&&!cur.isEmpty();rival++)if(rival!=a){
                        clipWeight(cur,next,a,rival);
                        List<V> tmp=cur;cur=next;next=tmp;
                    }
                    if(cur.size()<3)continue;
                    for(int d=0;d<divisions;d++){
                        int piece=a*divisions+d;List<V> cut;
                        int sx=(d&1)==0?-1:1,sz=(d&2)==0?-1:1;
                        if(bisect){clipBisect(cur,clipBufC,sx);cut=clipBufC;}
                        else if(divisions>1){clipAxisX(cur,clipBufC,centers[a].x,sx);clipAxisZ(clipBufC,clipBufD,centers[a].z,sz);cut=clipBufD;}
                        else cut=cur;
                        if(cut.size()<3)continue;
                        for(int e=0;e<cut.size();e++){
                            V va=cut.get(e),vb=cut.get((e+1)%cut.size());if(va.p.distanceSquared(vb.p)<1e-8F)continue;
                            boolean seam=bisect?Math.abs(dotCut(va.p))<.0001F&&Math.abs(dotCut(vb.p))<.0001F:
                                    divisions>1&&((Math.abs(va.p.x-centers[a].x)<.0001F&&Math.abs(vb.p.x-centers[a].x)<.0001F)||(Math.abs(va.p.z-centers[a].z)<.0001F&&Math.abs(vb.p.z-centers[a].z)<.0001F));
                            for(int rival=0;rival<centers.length&&!seam;rival++)if(rival!=a&&va.weights[a]>.001F&&vb.weights[a]>.001F)
                                seam=Math.abs(va.weights[a]-va.weights[rival])<.0001F&&Math.abs(vb.weights[a]-vb.weights[rival])<.0001F;
                            if(seam)caps.get(piece).add(new Edge(va.p,vb.p));
                        }
                        for(int j=1;j<cut.size()-1;j++){
                            emit(out,cut.get(0),piece);emit(out,cut.get(j),piece);emit(out,cut.get(j+1),piece);if(c.quads)emit(out,cut.get(j+1),piece);
                        }
                    }
                }
            }
            VertexConsumer inner=target.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
            for(int i=0;i<caps.size();i++)cap(inner,caps.get(i),i,new Vector3f(0,1,0));
        }
        tissueBridges();absorption();streams.clear();
    }
    private int rigidParts;

    // Derive the fracture plane from the contact and the undeformed torso.
    // Wound tessellation changes vertex counts, so use pre-patch bounds.
    private void prepareSeparation() {
        int core = ConsumeAnatomy.BODY;
        if (!present[core]) {
            for (int i=1; i<present.length; i++) if (present[i]) { core=i; break; }
        }
        if (!present[core]) {
            separation = null;
            return;
        }
        separation.prepare(centers[core]);
        cutNormal.set(separation.normal);
        cutCenter.set(separation.pin);
        if (separation.split()) {
            rigidParts = (1 << ConsumeAnatomy.COUNT) - 2;
            // Keep unstruck appendages intact. The struck region itself
            // must participate in the seam even if it is a rigid model part.
            for (int part=1;part<ConsumeAnatomy.COUNT;part++)
                if (separation.struck(part)) rigidParts &= ~(1 << part);
            for (var layer : streams.values()) {
                int count = layer.quads ? 4 : 3;
                for (int i = 0; i + count <= layer.vertices.size(); i += count) {
                    int parts = 0;
                    for (int j = 0; j < count; j++) {
                        var weights = layer.vertices.get(i + j).weights;
                        for (int k = 0; k < weights.length; k++) if (weights[k] > .00001F) parts |= 1 << k;
                    }
                    if (Integer.bitCount(parts) > 1) rigidParts &= ~parts;
                }
            }
        }
        for (var layer : streams.values()) for (var v : layer.vertices)
            separation.weigh(v.p,sideOf(v));
        separation.release();
        if (!separation.split()) return;
        var rotation = frame.getUnnormalizedRotation(new org.joml.Quaternionf()).normalize();
        var inverseRotation = new org.joml.Quaternionf(rotation).conjugate();
        for (int d=0; d<2; d++) {
            pieceSpin[d].set(rotation).mul(separation.spin(d)).mul(inverseRotation).normalize();
        }
        for (var layer : streams.values()) for (var v : layer.vertices)
            separation.support(v.p, sideOf(v));
    }

    private void updateEndpoints(ConsumeVisual scene) {
        if (!HeavyConsumeLinks.active(separation.move) || separation.trace.hit(0)==null && separation.trace.hit(1)==null) return;
        Vector3f l = displaced(cutCenter,0);
        Vector3f r = separation.split() ? displaced(cutCenter,1) : new Vector3f(l);
        if (separation.split() && separation.handPart(true)==0) {
            var tmp = l; l = r; r = tmp;
        }
        var inv = com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix();
        inv.transform(l); inv.transform(r);
        MountedConsumeWound.endpoints(receiver,scene,renderCamera.add(l.x,l.y,l.z),renderCamera.add(r.x,r.y,r.z));
    }

    private int sideOf(V v) {
        if (separation == null) return MountedConsumeWound.anatomy(v) * divisions;
        return !separation.split() || cutCoordinate(v) < 0 ? 0 : 1;
    }

    private float cutCoordinate(V v) {
        if (rigidParts != 0) {
            int part = MountedConsumeWound.anatomy(v);
            // Keep rigid outlying limbs together with their half. Do not
            // reclassify any vertices on a smooth skinned joint.
            if ((rigidParts & (1 << part)) != 0 && present[part])
                return dotCut(centers[part]) < 0 ? -1 : 1;
        }
        return dotCut(v.p);
    }

    private void separateSkin(Collector layer, VertexConsumer out, int count) {
        var edges = new ArrayList<Edge>();
        for (int i = 0; i + count <= layer.vertices.size(); i += count) {
            float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
            for (int j = 0; j < count; j++) {
                float coord = cutCoordinate(layer.vertices.get(i + j));
                lo = Math.min(lo, coord);
                hi = Math.max(hi, coord);
            }
            if (lo >= 0 || hi <= 0) {
                int side = lo >= 0 ? 1 : 0;
                for (int j = 0; j < count; j++) emit(out, layer.vertices.get(i + j), side);
                continue;
            }
            polyBuf.clear();
            for (int j = 0; j < count; j++) polyBuf.add(layer.vertices.get(i + j));
            // Clip only straddling faces. The two halves share the exact same
            // edge, including UV/light interpolation on a sloping plate.
            for (int d = 0; d < 2; d++) {
                clipBisect(polyBuf, clipBufC, d == 0 ? -1 : 1);
                int n = clipBufC.size();
                if (n < 3) continue;
                if (d == 0) for (int j = 0; j < n; j++) {
                    var a = clipBufC.get(j).p;
                    var b = clipBufC.get((j + 1) % n).p;
                    if (Math.abs(dotCut(a)) < .0001F && Math.abs(dotCut(b)) < .0001F && !same(a,b)) {
                        edges.add(new Edge(a,b));
                    }
                }
                for (int j = 1; j < n - 1; j++) {
                    emit(out, clipBufC.get(0), d);
                    emit(out, clipBufC.get(j), d);
                    emit(out, clipBufC.get(j + 1), d);
                    if (layer.quads) emit(out, clipBufC.get(j + 1), d);
                }
            }
        }
        if (edges.isEmpty()) return;
        var inner = target.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        // Stitch complete loops only. Bound the existing quadratic stitcher
        // for very dense third-party geometry.
        if (edges.size() <= 512) {
            cap(inner, edges, 0, cutNormal);
            cap(inner, edges, 1, cutNormal);
        }
        if (!bridged && !com.codex.blacklight.client.ShaderPackCompat.shadowPass()) {
            seamFibres(inner, edges);
            bridged = true;
        }
    }

    private void seamFibres(VertexConsumer out, List<Edge> edges) {
        if (separation.open <= 0 || separation.age > 10) return;
        bridgePose.setIdentity();
        int count = Math.min(7, edges.size());
        for (int i = 0; i < count; i++) {
            var edge = edges.get(i * edges.size() / count);
            var point = new Vector3f(edge.a).lerp(edge.b,.26F+(i%3)*.22F);
            var a = displaced(point,0);
            var b = displaced(point,1);
            float length = a.distance(b);
            if (length < .025F || length > 2.6F) continue;
            // Vary strand lengths. Stretch until taut, then retract from the
            // centre so neither stump floats away from its own cut edge.
            float strain = length / (.58F + (i%4)*.21F);
            float recoil = smooth((separation.age - 5.2F - (i%4)*.78F + Math.min(2,strain)) / 1.72F);
            if (recoil >= 1) continue;
            var mid = new Vector3f(a).lerp(b,.48F);
            var down = frame.transformDirection(new Vector3f(up)).normalize();
            mid.fma(-Math.min(.15F, length*.17F) / (1+strain),down);
            var p = new Vec3(a.x,a.y,a.z);
            var q = new Vec3(b.x,b.y,b.z);
            var m = new Vec3(mid.x,mid.y,mid.z);
            double r = (.017 + .008 * (i % 3)) * (1-recoil) / Math.sqrt(Math.max(.8F,strain));
            int color = i % 3 == 0 ? 0xff722429 : 0xff300f18;
            ConsumedMobVisuals.tube(bridgePose,out,0x00900090,p,m.lerp(p,recoil),r,color);
            ConsumedMobVisuals.tube(bridgePose,out,0x00900090,q,m.lerp(q,recoil),r*.83,color);
        }
    }

    /** Only recess a closed, star-shaped boundary. Never fan across a gap
     * between limbs or across a concavity in a detailed third-party skin. */
    private boolean insetSeam(VertexConsumer out,List<Vector3f> loop,int part,Vector3f u,Vector3f v,float winding) {
        if (loop.size() > 40) return false;
        var center = new Vector3f();
        for (var p : loop) center.add(p);
        center.div(loop.size());
        float radius = Float.MAX_VALUE;
        for (int i=0;i<loop.size();i++) {
            var a = loop.get(i);
            var b = loop.get((i+1)%loop.size());
            float area = turn(a,b,center,u,v)*winding;
            if (area < .000001F) return false;
            radius = Math.min(radius,area/Math.max(.001F,a.distance(b)));
        }
        if (radius < .027F) return false;
        float depth = (part==0 ? -1 : 1)*Math.min(.096F,radius*.34F)*separation.open;
        var inside = new Vector3f(center).fma(depth,cutNormal);
        var rim = new Vector3f[loop.size()];
        for (int i=0;i<rim.length;i++) {
            var a = loop.get(i);
            rim[i] = new Vector3f(a).lerp(center, Math.min(.29F,.075F/a.distance(center))).fma(depth*.46F,cutNormal);
        }
        for (int i=0;i<rim.length;i++) {
            int j = (i+1)%rim.length;
            // A thin pulled rim around a dark inset instead of one bright plane.
            int rimColor = i%3==0 ? 0xff581b22 : 0xff39131b;
            capVertex(out,loop.get(i),part,0xff210f16);
            capVertex(out,loop.get(j),part,0xff210f16);
            capVertex(out,rim[j],part,rimColor);
            capVertex(out,rim[i],part,rimColor);
            capVertex(out,rim[i],part,0xff2a0f16);
            capVertex(out,rim[j],part,0xff2a0f16);
            capVertex(out,inside,part,0xff100c12);
            capVertex(out,inside,part,0xff100c12);
        }
        return true;
    }

    private float dotCut(Vector3f p){return (p.x-cutCenter.x)*cutNormal.x+(p.y-cutCenter.y)*cutNormal.y+(p.z-cutCenter.z)*cutNormal.z;}
    private static void clipWeight(List<V> in,List<V> out,int a,int b){
        out.clear();if(in.isEmpty())return;
        V prev=in.get(in.size()-1);double da=prev.weights[a]-prev.weights[b];
        for(V cur:in){double db=cur.weights[a]-cur.weights[b];if((da>=0)!=(db>=0))out.add(prev.mix(cur,(float)(da/(da-db))));if(db>=0)out.add(cur);prev=cur;da=db;}
    }
    private float clipDistance(V v) { return separation == null ? dotCut(v.p) : cutCoordinate(v); }
    private void clipBisect(List<V> in,List<V> out,int sx){
        out.clear();if(in.isEmpty())return;
        V prev=in.get(in.size()-1);double da=clipDistance(prev)*sx;
        for(V cur:in){double db=clipDistance(cur)*sx;if((da>=0)!=(db>=0))out.add(prev.mix(cur,(float)(da/(da-db))));if(db>=0)out.add(cur);prev=cur;da=db;}
    }
    private static void clipAxisX(List<V> in,List<V> out,float cx,int sx){
        out.clear();if(in.isEmpty())return;
        V prev=in.get(in.size()-1);double da=(prev.p.x-cx)*sx;
        for(V cur:in){double db=(cur.p.x-cx)*sx;if((da>=0)!=(db>=0))out.add(prev.mix(cur,(float)(da/(da-db))));if(db>=0)out.add(cur);prev=cur;da=db;}
    }
    private static void clipAxisZ(List<V> in,List<V> out,float cz,int sz){
        out.clear();if(in.isEmpty())return;
        V prev=in.get(in.size()-1);double da=(prev.p.z-cz)*sz;
        for(V cur:in){double db=(cur.p.z-cz)*sz;if((da>=0)!=(db>=0))out.add(prev.mix(cur,(float)(da/(da-db))));if(db>=0)out.add(cur);prev=cur;da=db;}
    }
    private float start(int part){
        if(headOnly)return part==ConsumeAnatomy.HEAD?phase.contact():Float.POSITIVE_INFINITY;
        float hit=phase.contact();
        return switch(phase.style()){
            case HEAD_CRUSH,HEAD_IMPACT->part==ConsumeAnatomy.HEAD?hit:.85F;
            case RIP->part==ConsumeAnatomy.RIGHT_ARM?hit:part==ConsumeAnatomy.LEFT_ARM?Math.min(.79F,hit+.07F):.85F;
            case SEVER->part>=2&&part<=5?Math.min(.81F,hit+(part-2)*.085F):part==1?Math.min(.83F,hit+.34F):.86F;
            case CRUSH->Math.min(.83F,hit+part*.008F);
            case COIL,LASH,ARM_RIP,CHEST_ABSORB->hit;
        };
    }
    private float opening(int part){return smooth((phase.progress()-start(part))/.08F);}
    private org.joml.Quaternionf pieceRotation(int piece){
        return pieceSpin[piece];
    }
    private void preparePieces(){
        for(int d=0;d<2;d++){pieceLow[d].set(cutCenter);pieceHigh[d].set(cutCenter);}
        for(var stream:streams.values())for(var v:stream.vertices){int d=new Vector3f(v.p).sub(cutCenter).dot(cutNormal)<0?0:1;pieceLow[d].min(v.p);pieceHigh[d].max(v.p);}
        for(int d=0;d<2;d++){
            pieceSpin[d].rotationAxis((d==0?-1:1)*Math.min(.55F,fragmentAge)*.8F,spinAxis.x,spinAxis.y,spinAxis.z);
            pieceCenter[d].set(pieceLow[d]).add(pieceHigh[d]).mul(.5F);var rotation=pieceRotation(d);float lowest=Float.POSITIVE_INFINITY;
            for(int x=0;x<2;x++)for(int y=0;y<2;y++)for(int z=0;z<2;z++){
                var p=new Vector3f(x==0?pieceLow[d].x:pieceHigh[d].x,y==0?pieceLow[d].y:pieceHigh[d].y,z==0?pieceLow[d].z:pieceHigh[d].z);
                p.sub(pieceCenter[d]).rotate(rotation).add(pieceCenter[d]).sub(ground);lowest=Math.min(lowest,p.dot(up));
            }
            pieceFloor[d]=lowest;
        }
    }
    private Vector3f displaced(Vector3f p,int piece){return displacedInto(p,piece,new Vector3f());}
    private Vector3f displacedInto(Vector3f p,int piece,Vector3f out){
        if (separation != null) return surfacePointInto(separation.position(p, piece, out), out);
        int part=piece/divisions,d=piece%divisions;Vector3f pivot=centers[part];
        if(bisect){
            // Two coherent halves: attached head/limbs share their half's transform.
            float sign=d==0?-1:1,open=phase.opening(),flow=phase.returnFlow();
            if(open<=0)return surfacePointInto(p,out);
            float shrink=com.codex.blacklight.combat.CorpseFragmentMotion.shrink(flow),travel=physicalPull?0:smooth((flow-.30F)/.70F);
            Vector3f pivotPiece=pieceCenter[d];
            scratchOffset.set(side).mul(sign*(spread*.65F+Math.min(fragmentAge,.6F)*.12F)*open)
                    .fma(com.codex.blacklight.combat.CorpseFragmentMotion.drop(fragmentAge,pieceFloor[d])*open,up);
            out.set(p).sub(pivotPiece).rotate(pieceRotation(d))
                    .mul(1-shrink*.997F).add(pivotPiece).fma(1-travel,scratchOffset);
            scratchSink.set(sink).sub(pivotPiece).mul(travel);
            return surfacePointInto(out.add(scratchSink),out);
        }
        if (pairedReturn != null) return surfacePointInto(pairedReturn.pull(p, out), out);
        if(headOnly) {
            if(part!=ConsumeAnatomy.HEAD)return surfacePointInto(p,out);
            float flow=phase.returnFlow();
            out.set(p).sub(pivot).mul(1-flow*.999F).add(pivot);
            scratchSink.set(sink).sub(pivot).mul(flow);
            return surfacePointInto(out.add(scratchSink),out);
        }
        float open=sourcedReceiver?phase.opening():opening(part),flow=phase.returnFlow();
        if(sourcedReceiver&&(phase.style()==Style.HEAD_CRUSH||phase.style()==Style.HEAD_IMPACT))
            flow=part==ConsumeAnatomy.HEAD?smooth(flow/.7F):smooth((flow-.16F)/.84F);
        float shrink=smooth(flow/.6F),travel=physicalPull?0:smooth((flow-.4F)/.6F);
        if(phase.style()==Style.LASH||phase.style()==Style.CHEST_ABSORB){
            // Lash has no spawnGib event. Keep the receiver connected as it
            // contracts into the absorption stream; do not spin every limb apart.
            Vector3f anchor=phase.style()==Style.LASH&&present[ConsumeAnatomy.HEAD]?centers[ConsumeAnatomy.HEAD]:centers[ConsumeAnatomy.BODY];
            out.set(p).sub(anchor);
            if(phase.style()==Style.CHEST_ABSORB&&part==ConsumeAnatomy.BODY)out.z*=1-.20F*open;
            out.mul(1-shrink*.997F).add(anchor);
            scratchSink.set(sink).sub(anchor).mul(travel);
            return surfacePointInto(out.add(scratchSink),out);
        }

        scratchRadial.set(pivot).sub(centers[0]);
        if(scratchRadial.lengthSquared()<.001F)scratchRadial.set(0,1,0);else scratchRadial.normalize();
        scratchOffset.zero();
        scratchLocal.set(p).sub(pivot);
        switch(phase.style()){
            case RIP->{if(part==2||part==3){scratchOffset.set(scratchRadial).mul(spread*open*1.8F);scratchLocal.rotateZ((part==2?1:-1)*open*.3F);}else scratchOffset.set(scratchRadial).mul(spread*.25F*open);}
            case SEVER->{if(part!=0){scratchOffset.set(scratchRadial).mul(spread*open);scratchOffset.y-=spread*.65F*open*open;scratchLocal.rotateZ((part%2==0?1:-1)*open*.65F);} }
            case HEAD_CRUSH->{if(part==1){scratchLocal.mul(1-open*.72F,1-open*.48F,1-open*.72F);scratchOffset.y-=spread*.25F*open;} }
            case HEAD_IMPACT->{if(part==ConsumeAnatomy.HEAD){scratchLocal.mul(1+open*.12F,1-open*.82F,1+open*.12F);scratchOffset.y-=spread*.18F*open;} }
            case CRUSH->{scratchOffset.set((d&1)==0?-1:1,.2F,(d&2)==0?-1:1).mul(spread*.65F*open);scratchLocal.y*=1-open*.7F;scratchLocal.rotateY((d-1.5F)*open*.5F);scratchOffset.y-=spread*.45F*open;}
            case COIL->{float angle=open*(part%2==0?1:-1)*1.6F;scratchLocal.rotateY(angle).mul(1-open*.55F,1-open*.22F,1-open*.55F);scratchOffset.set(scratchRadial).rotateY(angle).mul(spread*.4F*open);}
            case LASH,ARM_RIP,CHEST_ABSORB->{}
        }
        out.set(scratchLocal).mul(1-shrink*.997F).add(pivot).fma(1-travel,scratchOffset);
        scratchSink.set(sink).sub(pivot).mul(travel);
        out.add(scratchSink);
        return surfacePointInto(out,out);
    }
    private void emit(VertexConsumer out,V v,int piece){
        Vector3f p=displacedInto(v.p,piece,scratchDisplaced);
        int start=(phase.style()==Style.HEAD_CRUSH||phase.style()==Style.HEAD_IMPACT)?ConsumeAnatomy.HEAD:ConsumeAnatomy.BODY;
        float distance=v.p.distance(centers[start]);
        float dark=headOnly&&piece/divisions!=ConsumeAnatomy.HEAD?0:Math.max(phase.returnFlow(),smooth((materialFront-distance/Math.max(.2F,radii[start]+.9F))/.22F)*.8F);
        if (pairedReturn != null) {
            float phaseFront = phase.opening() * .68F + phase.returnFlow() * .55F;
            dark = Math.max(phase.returnFlow(), .82F * smooth((phaseFront - pairedReturn.distance(v.p)) / .23F));
        }
        float nx = v.nx, ny = v.ny, nz = v.nz;
        if (separation != null) {
            var n = normalScratch.set(nx, ny, nz).rotate(pieceSpin[piece]);
            nx = n.x; ny = n.y; nz = n.z;
            // Keep the original outer material readable until each piece folds.
            float flow = separation.flow(piece);
            float inner = separation.split() ? 1 - smooth(Math.abs(dotCut(v.p)) / .11F) : 0;
            dark = Math.max(.72F * inner * separation.open, Math.max(dark * .32F, smooth(flow)));
        }
        if(pairedSkinEffect)dark=0; // The posed receiver owns its advancing tissue layer.
        out.vertex(p.x,p.y,p.z).color((int)(v.r*(1-dark)+66*dark),(int)(v.g*(1-dark)+12*dark),(int)(v.b*(1-dark)+19*dark),v.a).uv(v.u,v.v).overlayCoords(v.overlay).uv2(v.light).normal(nx,ny,nz).endVertex();
    }
    private void tissueBridges(){
        if(headOnly||bisect)return;
        if(phase.style()!=Style.RIP&&phase.style()!=Style.SEVER)return;
        var out=target.getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));bridgePose.setIdentity();
        for(int a=1;a<centers.length;a++){
            if(!present[a])continue;float open=sourcedReceiver?phase.opening():opening(a),fade=1-smooth((phase.progress()-start(a)-.13F)/.12F);
            if(open<=0||fade<=0)continue;
            Vector3f base=displaced(new Vector3f(centers[0]).lerp(centers[a],.6F),0),end=displaced(new Vector3f(centers[a]),a*divisions);
            for(int strand=0;strand<3;strand++){
                double side=(strand-1)*.025;
                Vec3 p=new Vec3(base.x+side,base.y,base.z),q=new Vec3(end.x+side,end.y,end.z);
                ConsumedMobVisuals.tube(bridgePose,out,0x00900090,p,q,.018*fade,0xff3b181d);
                ConsumedMobVisuals.tube(bridgePose,out,0x00900090,p,q,.006*fade,0xffa23b40);
            }
        }
    }
    private void absorption(){
        List<ConsumeTendrils.Attachment> roots=new ArrayList<>();
        if (separation != null) {
            // Draw from the live contact. The canonical tendrils handle the
            // earlier cast. No extra chest cables during the initial grab.
            if (separation.tick < 32 || com.codex.blacklight.client.ShaderPackCompat.shadowPass()) return;
            for (int d=0; d<separation.count(); d++) {
                var point=displaced(cutCenter,d);
                float r=Math.max(.065F,radii[0]*.5F)*(1-smooth(separation.flow(d)));
                if (r > .012F) roots.add(new ConsumeTendrils.Attachment(new Vec3(point.x,point.y,point.z),r));
            }
        } else if(bisect)for(int d=0;d<2;d++){
            var p=displaced(new Vector3f(cutCenter).fma(d==0?-.12F:.12F,cutNormal),d);
            roots.add(new ConsumeTendrils.Attachment(new Vec3(p.x,p.y,p.z),Math.max(.1F,radii[0])*(1-phase.returnFlow())));
        }
        else for(int a=0;a<centers.length;a++)if(present[a]&&(!headOnly||a==ConsumeAnatomy.HEAD)){
            if(phase.style()==Style.CHEST_ABSORB&&a!=ConsumeAnatomy.BODY)continue;
            var p=displaced(new Vector3f(centers[a]),a*divisions);roots.add(new ConsumeTendrils.Attachment(new Vec3(p.x,p.y,p.z),radii[a]*(1-smooth(phase.returnFlow()/.6F)*.997F)));
        }
        Vector3f end=frame.transformPosition(new Vector3f(sink));
        // Effects are not combat-target silhouettes, even for externally glowing mobs.
        var out=net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource().getBuffer(RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE));
        ConsumeAbsorptionFx.drawPosed(new PoseStack(),out,light,roots,new Vec3(end.x,end.y,end.z),phase,seed);
    }
    private static Vector3f loopNormal(List<Vector3f> loop){
        Vector3f n=new Vector3f();for(int i=0;i<loop.size();i++){Vector3f a=loop.get(i),b=loop.get((i+1)%loop.size());n.add((a.y-b.y)*(a.z+b.z),(a.z-b.z)*(a.x+b.x),(a.x-b.x)*(a.y+b.y));}
        return n.lengthSquared()<1e-10F?new Vector3f(0,1,0):n.normalize();
    }
    /** Stitch actual boundary edges, never the convex hull of unrelated limbs. */
    private void cap(VertexConsumer out,List<Edge> edges,int part,Vector3f n) {
        var pending=new ArrayList<Edge>();
        for(Edge e:edges){
            boolean duplicate=false;
            for(Edge old:pending)if((same(e.a,old.a)&&same(e.b,old.b))||(same(e.a,old.b)&&same(e.b,old.a))){duplicate=true;break;}
            if(!duplicate)pending.add(e);
        }
        while(!pending.isEmpty()){
            Edge first=pending.remove(pending.size()-1);
            var loop=new ArrayList<Vector3f>();loop.add(first.a);loop.add(first.b);
            Vector3f end=first.b;
            while(!same(end,first.a)){
                int found=-1;Vector3f next=null;
                for(int i=0;i<pending.size();i++){
                    Edge e=pending.get(i);
                    if(same(end,e.a)){found=i;next=e.b;break;}
                    if(same(end,e.b)){found=i;next=e.a;break;}
                }
                if(found<0)break;
                pending.remove(found);end=next;loop.add(end);
            }
            // Open/non-manifold cuts get no invented bridging surface.
            if(!same(end,first.a)||loop.size()<4)continue;
            loop.remove(loop.size()-1);triangulate(out,loop,part,loopNormal(loop));
        }
    }
    private static boolean same(Vector3f a,Vector3f b){return a.distanceSquared(b)<.00000004F;}
    private void triangulate(VertexConsumer out,List<Vector3f> loop,int part,Vector3f n){
        scratchCapU.set(n).cross(Math.abs(n.z)>.9F?0:0,Math.abs(n.z)>.9F?1:0,Math.abs(n.z)>.9F?0:1).normalize();
        scratchCapV.set(n).cross(scratchCapU).normalize();
        Vector3f u=scratchCapU,v=scratchCapV;
        for(int i=loop.size()-1;i>=0&&loop.size()>3;i--){
            int size=loop.size();if(Math.abs(turn(loop.get((i+size-1)%size),loop.get(i),loop.get((i+1)%size),u,v))<.0000001F)loop.remove(i);
        }
        float area=0;for(int i=0;i<loop.size();i++){Vector3f a=loop.get(i),b=loop.get((i+1)%loop.size());area+=a.dot(u)*b.dot(v)-b.dot(u)*a.dot(v);}
        if(Math.abs(area)<.0000001F)return;float winding=Math.signum(area);
        if (separation != null && insetSeam(out,loop,part,u,v,winding)) return;
        while(loop.size()>=3){
            boolean found=false;
            for(int i=0;i<loop.size();i++){
                int size=loop.size();Vector3f a=loop.get((i+size-1)%size),b=loop.get(i),c=loop.get((i+1)%size);
                if(turn(a,b,c,u,v)*winding<=.0000001F)continue;
                boolean inside=false;
                for(Vector3f p:loop){if(p==a||p==b||p==c)continue;
                    if(turn(a,b,p,u,v)*winding>=0&&turn(b,c,p,u,v)*winding>=0&&turn(c,a,p,u,v)*winding>=0){inside=true;break;}}
                if(inside)continue;
                int edge = separation == null ? 0xff341a20 : 0xff1e1016;
                capVertex(out,a,part,edge);capVertex(out,b,part,separation == null ? 0xff6b242b : 0xff37131a);
                capVertex(out,c,part,edge);capVertex(out,c,part,edge);
                loop.remove(i);found=true;break;
            }
            if(!found)break;
        }
    }
    private static float turn(Vector3f a,Vector3f b,Vector3f c,Vector3f u,Vector3f v){
        float x=b.dot(u)-a.dot(u),y=b.dot(v)-a.dot(v);return x*(c.dot(v)-a.dot(v))-y*(c.dot(u)-a.dot(u));
    }
    private void capVertex(VertexConsumer out,Vector3f source,int part,int color){
        Vector3f p=displacedInto(source,part,scratchDisplaced);
        out.vertex(p.x,p.y,p.z).color(color).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0x00c000c0).normal(0,1,0).endVertex();
    }
    static final class V {
        Vector3f p;float[] weights;int r=255,g=255,b=255,a=255,overlay=OverlayTexture.NO_OVERLAY,light;float u,v,nx,ny=1,nz;
        V mix(V b,float t){V c=new V();c.p=new Vector3f(p).lerp(b.p,t);c.weights=new float[ConsumeAnatomy.COUNT];for(int i=0;i<c.weights.length;i++)c.weights[i]=weights[i]+(b.weights[i]-weights[i])*t;c.r=(int)(r+(b.r-r)*t);c.g=(int)(g+(b.g-g)*t);c.b=(int)(this.b+(b.b-this.b)*t);c.a=(int)(a+(b.a-a)*t);c.u=u+(b.u-u)*t;c.v=v+(b.v-v)*t;c.overlay=overlay;c.light=light;c.nx=nx+(b.nx-nx)*t;c.ny=ny+(b.ny-ny)*t;c.nz=nz+(b.nz-nz)*t;return c;}
    }
    final class Collector implements VertexConsumer,ConsumeAnatomy.Consumer {
        final boolean quads;final List<V> vertices=new ArrayList<>();V current;float[] weights={1,0,0,0,0,0,0};
        Collector(RenderType type){quads=type.mode()==VertexFormat.Mode.QUADS;}
        @Override public void anatomy(int part){weights=UNIT_WEIGHTS[net.minecraft.util.Mth.clamp(part,0,UNIT_WEIGHTS.length-1)];}
        @Override public void anatomy(ModelPart part){anatomy(modelParts.getOrDefault(part,0));}
        @Override public void anatomy(float[] values){weights=values.clone();float sum=0;for(float value:weights)sum+=value;if(sum<.001F)anatomy(0);else for(int i=0;i<weights.length;i++)weights[i]/=sum;}
        void flush(){if(current!=null){vertices.add(current);current=null;}}
        @Override public void endVertex(){flush();}
        @Override public void defaultColor(int r,int g,int b,int a){}
        @Override public void unsetDefaultColor(){}
        @Override public VertexConsumer vertex(double x,double y,double z){flush();current=new V();current.p=inverse.transformPosition(new Vector3f((float)x,(float)y,(float)z));current.weights=weights;return this;}
        @Override public VertexConsumer color(int r,int g,int b,int a){current.r=r;current.g=g;current.b=b;current.a=a;return this;}
        @Override public VertexConsumer uv(float u,float v){current.u=u;current.v=v;return this;}
        @Override public VertexConsumer overlayCoords(int u,int v){current.overlay=u|(v<<16);return this;}
        @Override public VertexConsumer uv2(int u,int v){current.light=u|(v<<16);return this;}
        @Override public VertexConsumer normal(float x,float y,float z){current.nx=x;current.ny=y;current.nz=z;return this;}
    }
}
