package com.codex.blacklight.client.renderer;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderPlayerEvent;
import java.util.*;

/** Render-only species surrogate, never registered/ticked/spawned as a world entity. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class DisguiseRenderer {
    private static final Map<Player,Entry> CACHE=new WeakHashMap<>();
    private static final Set<Player> RENDERING=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final class Entry {
        final DisguiseIdentity identity;final Mob avatar;int tick=Integer.MIN_VALUE;
        Entry(DisguiseIdentity i,Mob m){identity=i;avatar=m;}
    }
    @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e){CACHE.clear();RENDERING.clear();}
    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload e){if(e.getLevel().isClientSide()){CACHE.clear();RENDERING.clear();}}
    private DisguiseRenderer(){}
    private static Mob avatar(Player p){
        var identity=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);if(!identity.valid())return null;
        Entry entry=CACHE.get(p);
        if(entry==null||!entry.identity.equals(identity)||entry.avatar!=null&&entry.avatar.level()!=p.level()){
            Mob mob=null;
            try{
                var entity=identity.entityType().create(p.level());
                if(entity instanceof Mob m){
                    m.load(identity.appearance().copy());m.setHealth(m.getMaxHealth());m.setNoAi(true);
                    m.setCustomName(null);m.setCustomNameVisible(false);m.setInvisible(false);
                    m.refreshDimensions();
                    if (identity.profile().stats().nativeInfected()
                            && com.codex.blacklight.infection.NativeInfection.preserve(m)) {
                        var tissue = new net.minecraft.nbt.CompoundTag();
                        tissue.putInt("Schema", 1);
                        tissue.putLong("Age", Math.max(200L, identity.appearance().getLong("BlacklightNativeAge")));
                        String coreId = identity.appearance().getString("BlacklightNativeCore");
                        if (coreId.isBlank()) coreId = com.codex.blacklight.infection.NativeTissue.coreId(m);
                        tissue.putString("Core", coreId);
                        tissue.putLong("SampledAt", p.level().getGameTime());
                        ModAttachments.setData(m, ModAttachments.NATIVE_TISSUE, tissue);
                    }
                    mob=m;
                }
            }catch(RuntimeException ex){com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Cannot render disguise {}",identity.type(),ex);}
            entry=new Entry(identity,mob);CACHE.put(p,entry);
        }
        var mob=entry.avatar;if(mob==null)return null;
        if(entry.tick!=p.tickCount){
            entry.tick=p.tickCount;
            float speed=(float)Math.min(1,p.getDeltaMovement().horizontalDistance()*4);
            if(p.onGround())speed=Math.max(speed,p.walkAnimation.speed());else speed=0;
            mob.walkAnimation.update(speed,.5F);
        }
        mob.setPos(p.getX(),p.getY(),p.getZ());mob.xo=p.xo;mob.yo=p.yo;mob.zo=p.zo;
        mob.tickCount=p.tickCount;mob.setYRot(p.getYRot());mob.yRotO=p.yRotO;
        mob.setXRot(p.getXRot());mob.xRotO=p.xRotO;
        Float previousFacing=p instanceof net.minecraft.client.player.AbstractClientPlayer cp
                ?com.codex.blacklight.client.PrototypeAnimationController.movementFacing(cp,0):null;
        Float facing=p instanceof net.minecraft.client.player.AbstractClientPlayer cp
                ?com.codex.blacklight.client.PrototypeAnimationController.movementFacing(cp,1):null;
        // The local disguise must follow the player's view, not the free-locomotion travel yaw.
        // Remote players keep the replicated movement-facing interpolation.
        if(p==Minecraft.getInstance().player&&DisguiseSystem.active(p)) {
            mob.yBodyRot=p.getYRot();mob.yBodyRotO=p.yRotO;
        } else {
            mob.yBodyRot=facing==null?p.yBodyRot:facing;
            mob.yBodyRotO=previousFacing==null?p.yBodyRotO:previousFacing;
        }
        mob.yHeadRot=p.yHeadRot;mob.yHeadRotO=p.yHeadRotO;
        mob.setOnGround(p.onGround());mob.setDeltaMovement(p.getDeltaMovement());
        mob.hurtTime=p.hurtTime;mob.hurtDuration=p.hurtDuration;mob.deathTime=0;
        mob.attackAnim=p.attackAnim;mob.oAttackAnim=p.oAttackAnim;mob.swinging=p.swinging;
        // The surrogate never ticks AI. Copy presentation state explicitly so
        // its species renderer can select crouch, swim and attack poses.
        mob.setPose(p.getPose());mob.setShiftKeyDown(p.isShiftKeyDown());
        mob.setSprinting(p.isSprinting());mob.setSwimming(p.isSwimming());
        mob.setAggressive(p.swinging||p.attackAnim>0);
        return mob;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void render(RenderPlayerEvent.Pre e){
        Player p=e.getEntity();if(RENDERING.contains(p))return;
        if(p.isRemoved()){CACHE.remove(p);return;}
        boolean disguised=DisguiseSystem.active(p);var morph=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.DISGUISE_MORPH);
        boolean transition=DisguiseSystem.morphing(p);
        if(!disguised&&!transition){CACHE.remove(p);return;}
        Mob liveBody=disguised?com.codex.blacklight.client.ClientMorphState.bodyEntity(p):null;
        boolean hasLiveBody=disguised&&liveBody!=null;
        Mob avatar=(disguised&&!hasLiveBody)?avatar(p):null;
        if(disguised&&!hasLiveBody&&avatar==null)return;
        e.setCanceled(true);var stack=e.getPoseStack();stack.pushPose();RENDERING.add(p);
        try{
            float progress=transition?morph.progress(p.level().getGameTime(),e.getPartialTick()):0;
            float weight=transition?(float)Math.sin(progress*Math.PI):0;
            float pulse=transition?1-.05F*weight+.03F*(float)Math.sin(progress*Math.PI*4F)*weight:1F;
            stack.scale(pulse,1-.03F*weight,pulse);
            if(disguised){
                if(!hasLiveBody){
                    renderAvatar(avatar,e);
                    if(p instanceof net.minecraft.client.player.AbstractClientPlayer owner)
                        ConsumeExteriorWrap.captureDisguise(owner,avatar,stack,e.getPartialTick());
                }
            }
            else if(p instanceof net.minecraft.client.player.AbstractClientPlayer cp)
                e.getRenderer().render(cp,p.getYRot(),e.getPartialTick(),stack,e.getMultiBufferSource(),e.getPackedLight());
            if(transition&&progress>.005F&&progress<.995F){
                MorphTendrilVfx.render3dMorphCocoon(p,liveBody!=null?liveBody:avatar,
                        ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY),stack,e.getMultiBufferSource(),
                        e.getPackedLight(),progress,morph.entering());
            }
        }finally{RENDERING.remove(p);stack.popPose();}
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static void renderAvatar(Mob avatar,RenderPlayerEvent.Pre e){
        var renderer=(net.minecraft.client.renderer.entity.EntityRenderer)Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(avatar);
        var humanoid=renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer living
                &&living.getModel() instanceof net.minecraft.client.model.HumanoidModel model?model:null;
        boolean crouching=humanoid!=null&&humanoid.crouching;
        // Epic Fight's real-world animator does not tick this visual surrogate.
        // Draw the animated species model once, without its frozen second rig.
        try(var scope=NativePlayerRenderScope.enter(avatar)) {
            if(humanoid!=null)humanoid.crouching=avatar.isCrouching();
            renderer.render(avatar,avatar.getYRot(),e.getPartialTick(),e.getPoseStack(),e.getMultiBufferSource(),e.getPackedLight());
        }finally{if(humanoid!=null)humanoid.crouching=crouching;}
    }
}
