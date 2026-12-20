package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.ClientMorphState;
import com.codex.blacklight.client.ClientTargetLock;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.QuillOrgan;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.TissueGrowth;
import com.codex.blacklight.power.BiomassSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.core.registries.BuiltInRegistries;

/** A distant infection uses the same moving donor, equipment, wound atlas and combat
 * effects. Avoid constructing the per-bone grafts and duplicating the entire glow mesh
 * when the individual wounds occupy only a few pixels. Render thread only. */
public final class CrowdSkin implements MultiBufferSource,AutoCloseable {
    private static CrowdSkin current;
    private final CrowdSkin previous;
    private final Mob donor;
    private final MultiBufferSource source;
    private final ResourceLocation before,after;

    static boolean small(float depth,float height,float focal,int pixels){
        return Float.isFinite(depth) && depth>12 && height>0 && height<=4 && focal>0 && focal<=1.65F && pixels>0
                && height*focal*pixels < 2*depth*100;
    }
    static boolean eligible(Mob actor,PoseStack stack,MultiBufferSource source){
        boolean group=BattleFrames.groupView();
        if(!group&&(!BattleFrames.smallGroup()||!BattleFrames.shaderView()))return false;
        var mc=Minecraft.getInstance();
        if(!BattleFrames.sceneBuffer(source)||actor.level()!=mc.level
                ||mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(actor.position())<=144)return false;
        var projection=RenderSystem.getProjectionMatrix();
        if(projection.m23()!=-1||projection.m33()!=0
                ||!small(-stack.last().pose().m32(),actor.getBbHeight(),projection.m11(),mc.getWindow().getHeight()))return false;
        // Fresh native infections still use the moving donor. Their scars remain
        // in the atlas until close enough to need individual raised edges.
        if(!BattleFrames.dense()){
            float span=actor.getBbHeight()*projection.m11()*mc.getWindow().getHeight();
            float depth=-stack.last().pose().m32();
            // A partial first wave may have fewer than sixteen networked actors.
            // Only reuse an atlas in a small group when the host is under 48 px.
            if(!group&&(depth<22||span>depth*2*48))return false;
            if(span>depth*2*56&&(span>depth*2*72||depth<16||actor instanceof BlacklightInfectedHost
                    ||NativeInfection.age(actor)>=TissueGrowth.MATURITY_TICKS))return false;
        }
        if(actor.isInvisible()||actor.hasCustomName()||actor.isBaby()||!actor.isAlive()||actor.deathTime>0
                ||actor.isSleeping()||actor.isVehicle()||actor.isPassenger()
                ||(actor instanceof BlacklightInfectedHost h?h.hasMultipartBody():actor.isMultipartEntity())
                ||mc.crosshairPickEntity==actor||mc.shouldEntityAppearGlowing(actor)||ClientTargetLock.entityTarget()==actor
                ||ClientMorphState.isAnyTrackedBody(actor)||AdaptiveRagdoll.active(actor)||TissueCompetitionFx.active(actor)
                ||ModAttachments.peekData(actor,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY).active()
                ||BiomassSystem.claimant(actor)!=null||QuillOrgan.extracting(actor)!=null)return false;
        return true;
    }

    /** The dispatcher owns the scope. A delegated LivingEntityRenderer must not fit
     * the high-detail anatomy again. A different, nested actor keeps its own scope. */
    static boolean bound(Entity actor){return current!=null&&current.donor==actor;}
    public static CrowdSkin nativeMob(Entity actor,EntityRenderer<?> renderer,PoseStack stack,MultiBufferSource source){
        if(!(actor instanceof Mob mob)||mob instanceof BlacklightInfectedHost)return null;
        BattleFrames.count();
        if(!eligible(mob,stack,source))return null;
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        return id==null?null:open(mob,renderer,source,id.toString(),NativeInfection.age(mob),NativeInfection.seed(mob));
    }
    static CrowdSkin host(BlacklightInfectedHost h,Mob donor,EntityRenderer<?> renderer,PoseStack stack,MultiBufferSource source){
        if(!eligible(h,stack,source)||h.isMetamorphosing()||h.giantBoss()||h.devourerIdentity()
                ||h.morphPosture()!=null||h.adaptation().progress(h.level().getGameTime(),0)<1F)return null;
        return open(donor,renderer,source,h.speciesId(),h.tissueAge(),h.tissueSeed());
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    private static CrowdSkin open(Mob mob,EntityRenderer renderer,MultiBufferSource source,String id,long age,long seed){
        ResourceLocation texture;
        try{texture=renderer.getTextureLocation(mob);}catch(RuntimeException unsupported){return null;}
        if(texture==null)return null;
        int level=Math.max(1,InfectedWoundTextures.level(age));
        var skin=InfectedWoundTextures.blight(texture,id,java.util.List.of(),level,(int)TissueGrowth.mix(seed)&3);
        if(skin.texture()==null||texture.equals(skin.texture()))return null;
        return new CrowdSkin(mob,source,texture,skin.texture());
    }

    private CrowdSkin(Mob mob,MultiBufferSource source,ResourceLocation before,ResourceLocation after){
        this.donor=mob;this.source=source;this.before=before;this.after=after;
        previous=current;current=this;
    }
    @Override public void close(){current=previous;}
    @Override public VertexConsumer getBuffer(RenderType type){
        if(type==RenderType.entityCutoutNoCull(before))return BattleFrames.solid(source,RenderType.entityCutoutNoCull(after));
        if(type==RenderType.entityCutout(before))return BattleFrames.solid(source,RenderType.entityCutout(after));
        if(type==RenderType.entitySolid(before))return BattleFrames.solid(source,RenderType.entitySolid(after));
        if(type==RenderType.entityCutoutNoCull(before,false))return source.getBuffer(RenderType.entityCutoutNoCull(after,false));
        if(type==RenderType.entityTranslucent(before))return source.getBuffer(RenderType.entityTranslucent(after));
        if(type==RenderType.entityTranslucent(before,false))return source.getBuffer(RenderType.entityTranslucent(after,false));
        if(type==RenderType.entityTranslucentCull(before))return source.getBuffer(RenderType.entityTranslucentCull(after));
        return source.getBuffer(type);
    }
}
