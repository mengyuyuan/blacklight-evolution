package com.codex.blacklight.client.renderer;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderLivingEvent;

/** Victims retain their species model until it contracts into biomass. No replacement mob or item drop. */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class ConsumedMobVisuals {
    // Both transforms copy into primitive arguments before any downstream vertex callback.
    private static final ThreadLocal<org.joml.Vector3f> VERTEX =
            ThreadLocal.withInitial(org.joml.Vector3f::new);
    public static final ResourceLocation WHITE = new ResourceLocation("blacklight", "textures/entity/claw_white.png");
    private static final java.util.Set<LivingEntity> RENDERING = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private ConsumedMobVisuals() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(RenderLivingEvent.Pre<?, ?> event) {
        if (!LivingRenderScope.active(event.getPoseStack())) return;
        var mob = event.getEntity();
        if((com.codex.blacklight.client.animation.ImpactRagdoll.active(mob)||AdaptiveRagdoll.active(mob))&&!com.codex.blacklight.client.animation.RagdollDrive.captured(mob))return;
        if (RENDERING.contains(mob)) return;
        // The dispatcher coats vanilla and custom renderers once, after their posed mesh is emitted.
        if(com.codex.blacklight.power.BiomassSystem.claimant(mob)!=null)return;
        if (mob instanceof BlacklightHunter) return;
        var data = ModAttachments.peekData(mob, ModAttachments.CONSUME_VISUAL, com.codex.blacklight.combat.ConsumeVisual.EMPTY);
        if (!data.active()) {
            boolean feeding=DevourerFeedingFx.shrinkingVictim(mob,event.getPartialTick());
            var hit=ModAttachments.peekData(mob, ModAttachments.HIT_REACTION, com.codex.blacklight.combat.HitReaction.EMPTY);
            if(!feeding&&hit.weight(mob.level().getGameTime(),event.getPartialTick())<=0)return;
            if(!feeding&&mob instanceof net.minecraft.client.player.AbstractClientPlayer&&com.codex.blacklight.client.animation.NativeHitPose.available(mob))return;
            var stack=event.getPoseStack();LivingRenderScope.push(stack);
            if(feeding)DevourerFeedingFx.applyVictim(mob,event.getPartialTick(),stack);
            com.codex.blacklight.client.animation.HitBodyPose.apply(mob,stack,event.getPartialTick());
            return;
        }
        var owner = mob.level().getEntity(data.consumerId());
        if (owner == null) return;
        float partial = event.getPartialTick(), t = data.progress(mob.level().getGameTime(), partial);
        Vec3 placement=com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(mob,partial);
        var stack = event.getPoseStack();
        LivingRenderScope.push(stack);stack.translate(placement.x,placement.y,placement.z);
        if (t >= .995F && !com.codex.blacklight.combat.ConsumeSequence.boss(mob)) { stack.popPose();event.setCanceled(true); return; }
        boolean shadow=com.codex.blacklight.client.ShaderPackCompat.shadowPass();
        ConsumeFracture fragments=!shadow&&!PigRagdoll.active(mob)&&!AdaptiveRagdoll.active(mob)&&ConsumeFracture.visible(mob,partial)?new ConsumeFracture(mob,partial,stack,event.getMultiBufferSource(),ConsumeAbsorptionFx.destination(mob,partial,placement)):null;
        if(fragments!=null)fragments.bindModel(event.getRenderer().getModel());
        com.codex.blacklight.client.animation.ConsumeVictimPose.body(mob, stack, partial);
        if (fragments!=null) {
            event.setCanceled(true);
            var buffers=fragments==null?event.getMultiBufferSource():fragments;
            try {
                RENDERING.add(mob);
                renderVanilla(event,mob,buffers);
                if(fragments!=null)fragments.finish();
            } finally { RENDERING.remove(mob);stack.popPose(); }
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static void renderVanilla(RenderLivingEvent.Pre<?,?> event,LivingEntity mob,net.minecraft.client.renderer.MultiBufferSource buffers){
        ((net.minecraft.client.renderer.entity.LivingEntityRenderer)event.getRenderer()).render(mob,mob.getYRot(),event.getPartialTick(),event.getPoseStack(),buffers,event.getPackedLight());
    }

    // Circumference samples for the existing four- and six-sided tubes.
    private static final double[][] DIRECTIONS={ring(4),ring(6)};
    private static double[] ring(int sides){
        var result=new double[2*sides];
        for(int i=1;i<sides;i++){
            double angle=i*(2*Math.PI/sides);
            result[2*i]=Math.cos(angle);
            result[2*i+1]=Math.sin(angle);
        }
        return result;
    }
    public static void tube(PoseStack stack, VertexConsumer out, int light, Vec3 a, Vec3 b, double radius, int color) {
        Vec3 axis = b.subtract(a).normalize(), u = axis.cross(new Vec3(0,1,0)).normalize();
        if (u.lengthSqr() < .1) u = new Vec3(1,0,0);
        Vec3 v = axis.cross(u).normalize();
        int sides=BattleFrames.pressure()>0&&radius<.10&&CrowdDetail.distant(out,stack.last().pose())?4:6;
        var ring=DIRECTIONS[sides==4?0:1];
        double nx=u.x,ny=u.y,nz=u.z;
        for(int i=1;i<=sides;i++){
            double x=u.x,y=u.y,z=u.z;
            if(i<sides){
                double c=ring[2*i],s=ring[2*i+1];
                x=x*c+v.x*s;y=y*c+v.y*s;z=z*c+v.z*s;
            }
            edge(stack,out,light,a,radius,nx,ny,nz,color);
            edge(stack,out,light,b,radius,nx,ny,nz,color);
            edge(stack,out,light,b,radius,x,y,z,color);
            edge(stack,out,light,a,radius,x,y,z,color);
            nx=x;ny=y;nz=z;
        }
    }

    private static void edge(PoseStack stack,VertexConsumer out,int light,Vec3 p,double radius,
                             double nx,double ny,double nz,int color){
        vertex(stack,out,light,(float)(p.x+nx*radius),(float)(p.y+ny*radius),(float)(p.z+nz*radius),
                (float)nx,(float)ny,(float)nz,color,.5F,.5F);
    }
    private static void vertex(PoseStack stack, VertexConsumer out, int light, Vec3 p, Vec3 n, int color) {
        vertex(stack,out,light,p,n,color,.5F,.5F);
    }
    public static void vertex(PoseStack stack, VertexConsumer out, int light, Vec3 p, Vec3 n, int color,float u,float v) {
        vertex(stack,out,light,(float)p.x,(float)p.y,(float)p.z,(float)n.x,(float)n.y,(float)n.z,color,u,v);
    }
    private static void vertex(PoseStack stack,VertexConsumer out,int light,float px,float py,float pz,
                               float nx,float ny,float nz,int color,float u,float v){
        var stream=ShaderQuads.sink(out);
        if(stream!=null||out instanceof BufferBuilder&&(BattleFrames.levelPass()||BattleFrames.shaderView())){
            var pose=stack.last();
            var scratch=VERTEX.get();
            pose.pose().transformPosition(px,py,pz,scratch);
            float x=scratch.x,y=scratch.y,z=scratch.z;
            var normal=pose.normal().transform(nx,ny,nz,scratch);
            if(stream instanceof ShaderQuads page){
                page.vertex(x,y,z,color,u,v,OverlayTexture.NO_OVERLAY,light,normal.x,normal.y,normal.z);
                return;
            }
            out.vertex(x,y,z,(color>>>16&255)/255F,(color>>>8&255)/255F,(color&255)/255F,(color>>>24)/255F,
                    u,v,OverlayTexture.NO_OVERLAY,light,normal.x,normal.y,normal.z);
            return;
        }
        out.vertex((stack.last()).pose(),px,py,pz).color(color).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal((stack.last()).normal(),nx,ny,nz).endVertex();
    }
}
