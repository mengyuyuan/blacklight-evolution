package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ClientCarryPlacement;
import com.codex.blacklight.client.animation.ConsumeVictimPose;
import com.codex.blacklight.combat.*;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** One stage-driven effect for vanilla, Blacklight and Gecko receivers, including large targets. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ConsumeAbsorptionFx {
    private ConsumeAbsorptionFx() {}
    public static Vec3 destination(LivingEntity victim,float partial,Vec3 placement) {
        var data=ModAttachments.peekData(victim,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);
        var owner=victim.level().getEntity(data.consumerId());if(owner==null)return Vec3.ZERO;
        if((data.stage()==ConsumeVisual.MOUNT_CONSUME || data.stage()==ConsumeVisual.HUNTER_CONSUME) && HeavyConsume.braced(victim) && owner instanceof LivingEntity actor){
            Vec3 chest=ConsumeTrauma.chest(actor,partial);
            if (chest == null && data.heavyMove() != HeavyConsumeMove.ORIGINAL)
                chest = ConsumeTrauma.heavySockets(actor, victim, data, partial).chest();
            if (chest == null && data.stage() == ConsumeVisual.HUNTER_CONSUME) {
                var sockets = HunterConsume.sockets(actor, victim, data.facing(),
                        HunterConsume.seconds(data, victim.level().getGameTime(), partial), partial);
                if (sockets != null) chest = sockets.chest();
            }
            if(chest==null)chest=actor.getPosition(partial).add(0,actor.getBbHeight()*.63,0);
            return chest.subtract(victim.getPosition(partial).add(placement));
        }
        if(data.stage()==ConsumeVisual.MOBILE_CONSUME && owner instanceof LivingEntity actor){
            if(ChestConsumeTendrils.matches(data))
                return ChestConsumeTendrils.actorPoints(actor,partial)[0].subtract(victim.getPosition(partial).add(placement));
            var carried=MobileConsumeCarry.center(victim,actor,data,partial);
            if(carried!=null)return carried.subtract(victim.getPosition(partial).add(placement));
            var chest=ConsumeTrauma.chest(actor,partial);
            if(chest==null)chest=actor.getPosition(partial).add(0,actor.getBbHeight()*.63,0);
            return chest.subtract(victim.getPosition(partial).add(placement));
        }
        if(owner instanceof LivingEntity actor && ConsumeVisual.groundGate(data.form(),data.variant())>=0){
            Vec3 fitted=ConsumeTrauma.chest(actor,partial);
            if(fitted!=null)return fitted.subtract(victim.getPosition(partial).add(placement));
        }
        Vec3 chest=new Vec3(0,owner.getBbHeight()*.63,0);
        if(owner instanceof LivingEntity&&data.stage()!=ConsumeVisual.HUNTER_CONSUME){
            var form=PowerForm.values()[Math.clamp(data.form(),0,PowerForm.values().length-1)];
            var row=ConsumePlacementTrack.contactFrame(ConsumeSequence.clipKey(form,ConsumeSequence.mountedStage(data.stage()),data.variant()),data.motionProgress(victim.level().getGameTime(),partial)).orElse(null);
            if(row!=null){Vec3 f=Vec3.directionFromRotation(0,data.facing()),r=new Vec3(-f.z,0,f.x);chest=r.scale(row[7]*.9375).add(f.scale(row[9]*.9375)).add(0,row[8]*.9375,0);}
        }
        return owner.getPosition(partial).add(chest).subtract(victim.getPosition(partial).add(placement));
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES
                ||com.codex.blacklight.client.ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes())return;
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        if(!com.codex.blacklight.client.ClientCarryPlacement.hasActiveConsume()&&mc.level.players().stream().noneMatch(p->ModAttachments.peekData(p,ModAttachments.CONSUMING,false)))return;
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var camera=event.getCamera().getPosition();var stack=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();
        var type=RenderType.entityCutoutNoCull(ConsumedMobVisuals.WHITE);
        RenderType segmentType=null;
        boolean drewBody=false;
        var targets=ClientCarryPlacement.activeConsumes();
        if(targets.isEmpty())targets=com.codex.blacklight.client.ClientEntityTracker.living(mc.level);
        for(var entity:targets){
            if(entity instanceof LivingEntity small&&!small.isRemoved()&&small.distanceToSqr(camera)<=96*96){
                var v=ModAttachments.peekData(small,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);
                var bridges=ChestConsumeTendrils.bridges(v);
                if(bridges!=null&&!bridges.tracks().isEmpty()&&ConsumeSystem.smallDirectReceiver(small)&&mc.level.getEntity(v.consumerId()) instanceof LivingEntity owner){
                    if(segmentType==null)segmentType=RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE);
                    ChestConsumeTendrils.draw(stack,buffers.getBuffer(segmentType),mc.getEntityRenderDispatcher().getPackedLightCoords(small,partial),
                            camera,small,owner,v,bridges,partial);
                    continue;
                }
            }
            if(!(entity instanceof LivingEntity mob)||mob.distanceToSqr(camera)>96*96)continue;
            var visual=ModAttachments.peekData(mob,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);if(!visual.consuming()||mc.level.getEntity(visual.consumerId())==null)continue;
            boolean mounted=com.codex.blacklight.combat.ConsumeSequence.mountedStage(visual.stage());
            net.minecraft.client.renderer.entity.EntityRenderer<?> mobRenderer=mc.getEntityRenderDispatcher().getRenderer(mob);
            boolean custom=!mounted&&!(mobRenderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?>)
                    &&!com.codex.blacklight.combat.ConsumeSystem.smallDirectReceiver(mob)
                    &&!(mobRenderer instanceof AnatomicalGeoRenderer<?>)
                    &&!(mobRenderer instanceof InfectedHostRenderer)
                    &&!(mobRenderer instanceof SupremeHunterRenderer);
            if(!mounted&&!custom)continue;
            // The paired skin already emits strands from its displaced surface.
            // Drawing the original body centre as well leaves fibres in empty air.
            if (visual.stage()==ConsumeVisual.HUNTER_CONSUME && HeavyConsume.braced(mob)) {
                if (HeavyConsumeLinks.active(visual.heavyMove())
                        && mc.level.getEntity(visual.consumerId()) instanceof LivingEntity owner
                        && !(owner == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()
                                && !mc.gameRenderer.getMainCamera().isDetached())) {
                    if (segmentType == null) segmentType = RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE);
                    HeavyConsumeLinks.draw(stack, buffers.getBuffer(segmentType),
                            mc.getEntityRenderDispatcher().getPackedLightCoords(mob, partial), camera, mob, owner, visual, partial);
                }
                continue;
            }
            var phase=ConsumeFracture.phase(mob,partial);if(phase.opening()<=0)continue;
            var placement=ClientCarryPlacement.consumeOffset(mob,partial);
            Vec3 position=mob.getPosition(partial).add(placement).subtract(camera);
            Vec3 to=destination(mob,partial,placement);
            stack.pushPose();
            try{
                stack.translate(position.x,position.y,position.z);
                // A small receiver can switch the immediate buffer to the fibre atlas between bodies.
                var out=buffers.getBuffer(type);
                drewBody=true;
                draw(mob,visual,stack,out,mc.getEntityRenderDispatcher().getPackedLightCoords(mob,partial),to,phase);
            }finally{stack.popPose();}
        }
        if(drewBody)buffers.endBatch(type);
        if(segmentType!=null)buffers.endBatch(segmentType);
    }
    private static void draw(LivingEntity mob,ConsumeVisual visual,PoseStack stack,VertexConsumer out,int light,Vec3 to,ConsumeFracture.Phase phase) {
        if(visual.stage()==ConsumeVisual.MOUNT_CONSUME && HeavyConsume.braced(mob)){
            var center=ConsumePresentation.localSocket(HeavyConsume.impact(mob,visual.facing()),mob.position());
            var front=Vec3.directionFromRotation(0,visual.facing());
            double r=net.minecraft.util.Mth.clamp(mob.getBbWidth()*.14,.12,.40);
            var side=new Vec3(-front.z,0,front.x).scale(r);
            var roots=java.util.List.of(new ConsumeTendrils.Attachment(center,r),
                    new ConsumeTendrils.Attachment(center.add(side).add(0,r*.78,0),r*.75),
                    new ConsumeTendrils.Attachment(center.subtract(side).add(0,-r*.60,0),r*.70));
            drawPosed(stack,out,light,roots,to,phase,mob.getId());
            return;
        }
        Vec3 center=ConsumePresentation.localSocket(ConsumeSequence.contact(mob),mob.position());
        float radius=net.minecraft.util.Mth.clamp(mob.getBbWidth()*.20F,.24F,.55F);
        java.util.List<ConsumeTendrils.Attachment> roots=mob.getBbWidth()>=1.4F||mob.getBbHeight()>=2.2F
                ?java.util.List.of(new ConsumeTendrils.Attachment(center,radius),
                        new ConsumeTendrils.Attachment(center.add(0,mob.getBbHeight()*.32,0),radius*.82),
                        new ConsumeTendrils.Attachment(center.add(mob.getBbWidth()*.24,mob.getBbHeight()*.16,0),radius*.78))
                :java.util.List.of(new ConsumeTendrils.Attachment(center,radius));
        drawPosed(stack,out,light,roots,to,phase,mob.getId());
    }
    /** All inputs share the SAME render frame as the fractured skin, including its
     * skeleton, body projection, network interpolation and final fragment motion. */
    public static void drawPosed(PoseStack stack,VertexConsumer out,int light,java.util.List<ConsumeTendrils.Attachment> roots,Vec3 to,ConsumeFracture.Phase phase,int seed){
        drawPosed(stack,out,light,roots,to,phase,seed,false);
    }
    public static void drawPosed(PoseStack stack,VertexConsumer out,int light,java.util.List<ConsumeTendrils.Attachment> roots,Vec3 to,ConsumeFracture.Phase phase,int seed,boolean grounded){
        if(roots.isEmpty()||com.codex.blacklight.client.ShaderPackCompat.shadowPass()||VisionPowerRenderer.drawingSilhouettes())return;
        var level=Minecraft.getInstance().level;
        boolean sourced=false;
        if(level!=null&&level.getEntity(seed) instanceof LivingEntity small){
            var visual=ModAttachments.peekData(small,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY);
            sourced=visual.form()==phase.form().ordinal()&&ChestConsumeTendrils.bridges(visual)!=null&&ConsumeSystem.smallDirectReceiver(small);
        }
        if(!sourced)ConsumeTendrils.draw(stack,out,light,roots,to,phase,seed,grounded);
        // Brief moving flecks at the actual wound. They cannot remain in a frozen
        // radial halo for the rest of the consume animation.
        float age=(phase.progress()-phase.contact())/.14F;
        if(age<=0||age>=1)return;
        float burst=(float)Math.sin(age*Math.PI)*phase.opening();
        int count=phase.style()==ConsumeFracture.Style.CRUSH?12:8;
        for(int i=0;i<count;i++){
            Vec3 root=roots.get(i%roots.size()).center();double a=i*2.399963+seed*.17;
            Vec3 velocity=new Vec3(Math.cos(a)*.20,.16+(i%3)*.04,Math.sin(a)*.20);
            Vec3 point=root.add(velocity.scale(age)).add(0,-.25*age*age,0);
            Vec3 direction=velocity.normalize();double size=(.016+(i%3)*.006)*burst;
            ConsumedMobVisuals.tube(stack,out,light,point.subtract(direction.scale(size)),point.add(direction.scale(size)),size,i%2==0?0xff66242e:0xff28181d);
        }
    }
    private static float smooth(float t){t=Math.clamp(t,0,1);return t*t*(3-2*t);}
}
