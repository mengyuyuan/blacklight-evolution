package com.codex.blacklight.client.renderer;

import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.ref.WeakReference;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/** Each distant actor still renders a moving body at its own interpolated world position. */
@EventBusSubscriber(modid="blacklight", value=Dist.CLIENT)
public final class DistantCrowdRenderer {
    private static final RenderType MATERIAL = RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));
    private static final int[] SHIRTS = {0xff884f43,0xff514f52,0xff866548,0xff5c5949};
    private static final ModelPart HEAD = box(0,24,0,-3.8F,0,-3.8F,7.6F,7.6F,7.6F);
    private static final ModelPart CHEST = box(0,12,0,-4.2F,0,-2.3F,8.4F,12,4.6F);
    private static final ModelPart HELMET = box(0,24,0,-4.35F,3.5F,-4.2F,8.7F,4.5F,8.4F);
    private static final ModelPart RIFLE = box(0,17,0,-5,-1,2,2,2.4F,11);
    private static final ModelPart[] LEGS = {box(-2.05F,12,0,-1.95F,-12,-2,3.9F,12,4),box(2.05F,12,0,-1.95F,-12,-2,3.9F,12,4)};
    private static final ModelPart[] ARMS = {box(-5.6F,23,0,-1.8F,-10.7F,-2,3.6F,11.4F,4),box(5.6F,23,0,-1.8F,-10.7F,-2,3.6F,11.4F,4)};

    private static WeakReference<ClientLevel> countedLevel=new WeakReference<>(null);
    private static long nextCount;
    private static boolean crowded;

    private static ModelPart box(float x,float y,float z,float left,float bottom,float back,float w,float h,float d) {
        var mesh=new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("part",CubeListBuilder.create().texOffs(0,0).addBox(left,bottom,back,w,h,d),PartPose.offset(x,y,z));
        return LayerDefinition.create(mesh,64,64).bakeRoot().getChild("part");
    }

    private static boolean ordinary(LivingEntity entity) {
        if (entity instanceof BlacklightCommonInfected) return true;
        if (entity.getType()!=ModEntities.BLACKWATCH_SOLDIER.get() && entity.getType()!=ModEntities.MILITARY_SOLDIER.get()) return false;
        var soldier=(com.codex.blacklight.entity.MilitarySoldier)entity;
        return soldier.commandRole()==com.codex.blacklight.military.MilitaryRole.TROOPER
                && soldier.rank().ordinal()<com.codex.blacklight.military.MilitaryRank.LIEUTENANT.ordinal();
    }

    private static boolean crowded(Minecraft mc) {
        var level=mc.level;
        if (level==null) return false;
        long now=level.getGameTime();
        if (level==countedLevel.get() && now<nextCount && now>=nextCount-10) return crowded;
        if (level!=countedLevel.get()) countedLevel=new WeakReference<>(level);
        nextCount=now+10;
        crowded=false;
        var camera=mc.gameRenderer.getMainCamera().getPosition();
        int count=0;
        for (var entity:level.entitiesForRendering()) {
            if (entity instanceof LivingEntity living && ordinary(living) && living.isAlive()
                    && living.distanceToSqr(camera)<96*96 && ++count>=128) {
                crowded=true;
                break;
            }
        }
        return crowded;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void before(RenderLivingEvent.Pre<?,?> event) {
        var entity=event.getEntity();
        if (!ordinary(entity) || !PassiveHudConfig.DISTANT_CROWD_MODELS.get() || entity.hasCustomName() || !entity.isAlive()
                || entity.isPassenger() || entity.isVehicle() || entity.isInvisible() || entity.isBaby()
                || entity.isCurrentlyGlowing() || entity.isSleeping() || entity.isSwimming()) return;
        var mc=Minecraft.getInstance();
        if (entity.level()!=mc.level || mc.crosshairPickEntity==entity || !LivingRenderScope.active(event.getPoseStack())
                || entity.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition())<32*32 || !crowded(mc)
                || entity instanceof BlacklightCommonInfected common && common.aggregateSlot()>=0
                || com.codex.blacklight.client.animation.ImpactRagdoll.active(entity) || AdaptiveRagdoll.active(entity)) return;
        draw(entity,event.getPartialTick(),event.getPoseStack(),event.getMultiBufferSource(),event.getPackedLight());
        event.setCanceled(true);
    }

    private static void draw(LivingEntity entity,float partial,PoseStack pose,MultiBufferSource buffers,int light) {
        var infected=entity instanceof BlacklightCommonInfected;
        var army=entity.getType()==ModEntities.MILITARY_SOLDIER.get();
        var cloth=infected ? SHIRTS[((BlacklightCommonInfected)entity).appearance()] : army ? 0xff747654 : 0xff4d5a60;
        var legs=infected ? 0xff42382f : army ? 0xff52583d : 0xff374347;
        var skin=infected ? 0xff995d51 : 0xff373b3a;
        var sleeve=infected ? cloth : army ? 0xff686e4d : 0xff465457;
        float stride=Mth.cos(entity.walkAnimation.position(partial)*.6662F)*entity.walkAnimation.speed(partial)*1.3F;
        int overlay=LivingEntityRenderer.getOverlayCoords(entity,0);
        var out=buffers.getBuffer(MATERIAL);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial,entity.yBodyRotO,entity.yBodyRot)));
        CHEST.render(pose,out,light,overlay,cloth);
        HEAD.render(pose,out,light,overlay,skin);
        if (!infected) {
            HELMET.render(pose,out,light,overlay,army ? 0xff626c47 : 0xff38434a);
            RIFLE.render(pose,out,light,overlay,0xff303435);
        }
        for (int i=0;i<2;i++) {
            float step=i==0 ? stride : -stride;
            LEGS[i].xRot=step;
            ARMS[i].xRot=infected ? -step-.28F : -.78F-step*.21F;
            LEGS[i].render(pose,out,light,overlay,legs);
            ARMS[i].render(pose,out,light,overlay,sleeve);
        }
        pose.popPose();
    }

    private DistantCrowdRenderer() {}
}
