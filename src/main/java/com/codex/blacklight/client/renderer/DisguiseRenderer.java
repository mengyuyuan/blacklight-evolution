package com.codex.blacklight.client.renderer;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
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
    private static final Set<String> BROKEN_RENDER_TYPES=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Map<UUID, net.minecraft.resources.ResourceLocation> PLAYER_SKIN_TEX_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, String> PLAYER_SKIN_MODEL_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final class Entry {
        final DisguiseIdentity identity;final Mob avatar;int tick=Integer.MIN_VALUE;
        Entry(DisguiseIdentity i,Mob m){identity=i;avatar=m;}
    }
    @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e){CACHE.clear();RENDERING.clear();BROKEN_RENDER_TYPES.clear();PLAYER_SKIN_TEX_CACHE.clear();PLAYER_SKIN_MODEL_CACHE.clear();}
    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload e){if(e.getLevel().isClientSide()){CACHE.clear();RENDERING.clear();BROKEN_RENDER_TYPES.clear();PLAYER_SKIN_TEX_CACHE.clear();PLAYER_SKIN_MODEL_CACHE.clear();}}
    public static net.minecraft.resources.ResourceLocation disguisedSkinTexture(net.minecraft.client.player.AbstractClientPlayer p) {
        if (p == null || !DisguiseSystem.active(p)) return null;
        DisguiseIdentity identity = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (!identity.isPlayerDisguise()) return null;
        UUID targetId = identity.disguisedPlayerUuid();
        if (targetId == null) return null;
        var conn = Minecraft.getInstance().getConnection();
        var info = conn == null ? null : conn.getPlayerInfo(targetId);
        if (info != null) {
            var tex = info.getSkinLocation();
            PLAYER_SKIN_TEX_CACHE.put(targetId, tex);
            PLAYER_SKIN_MODEL_CACHE.put(targetId, info.getModelName());
            return tex;
        }
        var cached = PLAYER_SKIN_TEX_CACHE.get(targetId);
        return cached != null ? cached : net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin(targetId);
    }
    public static String disguisedSkinModel(net.minecraft.client.player.AbstractClientPlayer p) {
        if (p == null || !DisguiseSystem.active(p)) return null;
        DisguiseIdentity identity = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (!identity.isPlayerDisguise()) return null;
        UUID targetId = identity.disguisedPlayerUuid();
        if (targetId == null) return null;
        var conn = Minecraft.getInstance().getConnection();
        var info = conn == null ? null : conn.getPlayerInfo(targetId);
        if (info != null) {
            String model = info.getModelName();
            PLAYER_SKIN_MODEL_CACHE.put(targetId, model);
            return model;
        }
        String cached = PLAYER_SKIN_MODEL_CACHE.get(targetId);
        return cached != null ? cached : net.minecraft.client.resources.DefaultPlayerSkin.getSkinModelName(targetId);
    }
    @SubscribeEvent public static void renderNameTag(net.minecraftforge.client.event.RenderNameTagEvent e) {
        if (!(e.getEntity() instanceof Player p) || !DisguiseSystem.active(p)) return;
        var st = ModAttachments.peekData(p, ModAttachments.PLAYER_STATE, null);
        if (st != null && st.getAlert() > 0) return;
        DisguiseIdentity identity = ModAttachments.peekData(p, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (identity.isPlayerDisguise() && identity.replacesNameTag() && !identity.disguisedPlayerName().isBlank()) {
            e.setContent(net.minecraft.network.chat.Component.literal(identity.disguisedPlayerName()));
        }
    }
    private DisguiseRenderer(){}
    private static Mob avatar(Player p){
        var identity=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);if(!identity.valid())return null;
        Entry entry=CACHE.get(p);
        if(entry==null||!entry.identity.equals(identity)||entry.avatar!=null&&entry.avatar.level()!=p.level()){
            Mob mob=null;
            try{
                var entity=identity.entityType().create(p.level());
                if(entity instanceof Mob m){
                    try{m.load(identity.bodyTag());}catch(Throwable ignored){}
                    if(m instanceof com.codex.blacklight.entity.EncounterMob encounter
                            && encounter.kind()==com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE){
                        encounter.applyMorphGreeneForm(identity.greeneForm());
                    }
                    m.setHealth(m.getMaxHealth());m.setNoAi(true);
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
                        identity.restoreNativeGenes(tissue);
                        tissue.putLong("SampledAt", p.level().getGameTime());
                        ModAttachments.setData(m, ModAttachments.NATIVE_TISSUE, tissue);
                    }
                    mob=m;
                }
            }catch(Throwable ex){com.codex.blacklight.BlacklightNeoMod.LOGGER.error("Cannot render disguise {}",identity.type(),ex);}
            entry=new Entry(identity,mob);CACHE.put(p,entry);
        }
        var mob=entry.avatar;if(mob==null)return null;
        boolean newTick=entry.tick!=p.tickCount;
        if(newTick){
            entry.tick=p.tickCount;
            double travel=mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                    ?Math.hypot(p.getX()-p.xo,p.getZ()-p.zo):p.getDeltaMovement().horizontalDistance();
            float speed=(float)Math.min(1,travel*4);
            if(p.onGround())speed=Math.max(speed,p.walkAnimation.speed());else speed=0;
            mob.walkAnimation.update(speed,.5F);
        }
        mob.setPos(p.getX(),p.getY(),p.getZ());mob.xo=p.xo;mob.yo=p.yo;mob.zo=p.zo;
        mob.xOld=p.xOld;mob.yOld=p.yOld;mob.zOld=p.zOld;
        mob.tickCount=p.tickCount;
        mob.setYRot(com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.getYRot()));
        mob.yRotO=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.yRotO);
        if(newTick&&mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon){
            dragon.oFlapTime=dragon.flapTime;
            dragon.flapTime+=p.onGround()?0.04F:0.13F;
            if(dragon.posPointer<0){
                for(int i=0;i<dragon.positions.length;++i){
                    dragon.positions[i][0]=dragon.getYRot();
                    dragon.positions[i][1]=dragon.getY();
                    dragon.positions[i][2]=0.0D;
                }
                dragon.posPointer=0;
            }
            if(++dragon.posPointer>=dragon.positions.length){
                dragon.posPointer=0;
            }
            dragon.positions[dragon.posPointer][0]=dragon.getYRot();
            dragon.positions[dragon.posPointer][1]=dragon.getY();
            dragon.positions[dragon.posPointer][2]=0.0D;
        }
        if(mob instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) {
            mob.setXRot(0F);mob.xRotO=0F;
        } else {
            mob.setXRot(p.getXRot());mob.xRotO=p.xRotO;
        }
        Float previousFacing=p instanceof net.minecraft.client.player.AbstractClientPlayer cp
                ?com.codex.blacklight.client.PrototypeAnimationController.movementFacing(cp,0):null;
        Float facing=p instanceof net.minecraft.client.player.AbstractClientPlayer cp
                ?com.codex.blacklight.client.PrototypeAnimationController.movementFacing(cp,1):null;
        // The local disguise must follow the player's view, not the free-locomotion travel yaw.
        // Remote players keep the replicated movement-facing interpolation.
        if(p==Minecraft.getInstance().player&&DisguiseSystem.active(p)) {
            mob.yBodyRot=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.getYRot());
            mob.yBodyRotO=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.yRotO);
        } else {
            float rawBody=facing==null?p.yBodyRot:facing;
            float rawBodyO=previousFacing==null?p.yBodyRotO:previousFacing;
            mob.yBodyRot=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,rawBody);
            mob.yBodyRotO=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,rawBodyO);
        }
        mob.yHeadRot=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.yHeadRot);
        mob.yHeadRotO=com.codex.blacklight.disguise.MorphBodyManager.morphBodyYaw(mob,p.yHeadRotO);
        mob.setOnGround(p.onGround());
        if(newTick&&mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost host)
            host.syncMorphFootfall(p);
        net.minecraft.world.phys.Vec3 avatarVel=p.getDeltaMovement();
        if(p!=Minecraft.getInstance().player&&avatarVel.horizontalDistanceSqr()<1.0E-6D){
            avatarVel=new net.minecraft.world.phys.Vec3(p.getX()-p.xo,p.getY()-p.yo,p.getZ()-p.zo);
        }
        mob.setDeltaMovement(avatarVel);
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
        boolean playerDisguise=disguised&&ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY).isPlayerDisguise();
        if(playerDisguise&&!transition)return;
        var mc=Minecraft.getInstance();
        boolean guiPaperdoll=mc!=null&&mc.screen!=null&&e.getPackedLight()==15728880&&Math.abs(e.getPoseStack().last().pose().determinant())>4.0F;
        Mob liveBody=(disguised&&!playerDisguise)?com.codex.blacklight.client.ClientMorphState.bodyEntity(p):null;
        boolean hasLiveBody=disguised&&!playerDisguise&&liveBody!=null&&!guiPaperdoll;
        Mob avatar=(disguised&&!playerDisguise&&!hasLiveBody)?avatar(p):null;
        if(disguised&&!playerDisguise&&!hasLiveBody&&avatar==null)return;
        e.setCanceled(true);var stack=e.getPoseStack();stack.pushPose();RENDERING.add(p);
        try{
            float progress=transition?morph.progress(p.level().getGameTime(),e.getPartialTick()):0;
            boolean incoming=(disguised==morph.entering());
            float[] bodyCoat=(transition&&progress>.005F&&progress<.995F&&!com.codex.blacklight.client.ShaderPackCompat.shadowPass())
                    ?MorphTendrilVfx.bodyCoatParams(progress,incoming):null;
            stack.pushPose();
            try{
                if(transition){
                    float weight=(float)Math.sin(progress*Math.PI);
                    float xz=1F-.03F*weight+.015F*(float)Math.sin(progress*Math.PI*3F)*weight;
                    stack.scale(xz,1F-.02F*weight,xz);
                }
                if(disguised && !playerDisguise){
                    if(!hasLiveBody){
                        if(bodyCoat!=null&&bodyCoat[0]>.005F){
                            var coat=new BiomassCoatBuffers(avatar,stack,e.getMultiBufferSource(),
                                    bodyCoat[0],bodyCoat[1],p.tickCount+e.getPartialTick());
                            renderAvatar(avatar,e,coat);
                            coat.finish();
                        }else{
                            renderAvatar(avatar,e,e.getMultiBufferSource());
                        }
                        if(p instanceof net.minecraft.client.player.AbstractClientPlayer owner)
                            ConsumeExteriorWrap.captureDisguise(owner,avatar,stack,e.getPartialTick());
                    }
                }else if(p instanceof net.minecraft.client.player.AbstractClientPlayer cp){
                    var st=com.codex.blacklight.registry.ModAttachments.getData(cp,ModAttachments.PLAYER_STATE);
                    var protoRenderer=st.isPrototypeMode()?StandalonePlayerRendering.rendererFor(cp):null;
                    boolean ysm=com.codex.blacklight.client.compat.YsmAppearanceBridge.prepare(cp,e.getPartialTick());
                    boolean weaving=com.codex.blacklight.world.WeaveCell.channelOf(cp)!=null;
                    if(ysm&&!weaving&&protoRenderer!=null){
                        e.setCanceled(false);
                        protoRenderer.renderYsmAttachments(cp,e.getPartialTick(),stack,e.getMultiBufferSource(),e.getPackedLight());
                    }else{
                        net.minecraft.client.renderer.entity.EntityRenderer<? super net.minecraft.client.player.AbstractClientPlayer> targetRenderer=
                                protoRenderer!=null?protoRenderer:e.getRenderer();
                        if(bodyCoat!=null&&bodyCoat[0]>.005F){
                            var coat=new BiomassCoatBuffers(cp,stack,e.getMultiBufferSource(),
                                    bodyCoat[0],bodyCoat[1],p.tickCount+e.getPartialTick());
                            targetRenderer.render(cp,p.getYRot(),e.getPartialTick(),stack,coat,e.getPackedLight());
                            coat.finish();
                        }else{
                            targetRenderer.render(cp,p.getYRot(),e.getPartialTick(),stack,e.getMultiBufferSource(),e.getPackedLight());
                        }
                    }
                }
            }finally{
                stack.popPose();
            }
            if(transition&&progress>.005F&&progress<.995F&&!com.codex.blacklight.client.ShaderPackCompat.shadowPass()){
                MorphTendrilVfx.render3dMorphCocoon(p,liveBody!=null?liveBody:avatar,
                        ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY),stack,e.getMultiBufferSource(),
                        e.getPackedLight(),progress,e.getPartialTick(),morph.entering());
            }
        }finally{RENDERING.remove(p);stack.popPose();}
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static void renderAvatar(Mob avatar,RenderPlayerEvent.Pre e,MultiBufferSource buffers){
        String typeKey=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(avatar.getType()).toString();
        if(BROKEN_RENDER_TYPES.contains(typeKey))return;
        var renderer=(net.minecraft.client.renderer.entity.EntityRenderer)Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(avatar);
        if(renderer==null)return;
        var humanoid=renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer living
                &&living.getModel() instanceof net.minecraft.client.model.HumanoidModel model?model:null;
        boolean crouching=humanoid!=null&&humanoid.crouching;
        // Epic Fight's real-world animator does not tick this visual surrogate.
        // Draw the animated species model once, without its frozen second rig.
        var stack=e.getPoseStack();
        stack.pushPose();
        try(var scope=NativePlayerRenderScope.enter(avatar)) {
            if(humanoid!=null)humanoid.crouching=avatar.isCrouching();
            renderer.render(avatar,avatar.getYRot(),e.getPartialTick(),stack,buffers,e.getPackedLight());
        }catch(Throwable failure){
            BROKEN_RENDER_TYPES.add(typeKey);
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Disabling broken morph renderer for {}",typeKey,failure);
        }finally{
            stack.popPose();
            if(humanoid!=null)humanoid.crouching=crouching;
        }
    }
}
