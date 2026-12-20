package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.ConsumeVictimPose;
import com.codex.blacklight.client.animation.HitBodyPose;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/** One complete body for late terrestrial hosts, including the shadow pass.
 * The local axes are +Z forward and +Y up, in the host's fitted physical frame. */
final class LineageRenderer implements TissueSkeleton.Rig {
    private final TissueBoxMesh boxes=new TissueBoxMesh();
    static final net.minecraft.resources.ResourceLocation TILES=new net.minecraft.resources.ResourceLocation("blacklight","textures/entity/lineage_tiles.png");
    private final PoseStack stack;
    private VertexConsumer out;
    private int overlay,light,alpha;
    private final TissueLineage form;
    private TissueRebody.Pattern pattern;
    private TissueFootfall.Axis strideAxis=TissueFootfall.Axis.FORWARD;
    @Override public TissueFootfall.Axis strideAxis(){return strideAxis;}
    private int variant;
    private String species;
    private TissueMolt sockets;

    static TissueMorphProfile profile(BlacklightInfectedHost h,net.minecraft.world.entity.Mob actor,TissueAdaptationState state){
        var active=TissueSpecialized.pulse(actor);
        return TissueMorphProfile.sample(h.speciesId(),h.nativeTissueCore(),h.tissueInheritance(),state,
                active!=null?active:h.organActionCore(),active==null?0:TissueSpecialized.pulseLeft(actor));
    }
    private int cells;
    private final Quaternionf rotation=new Quaternionf();
    private LineageRenderer(PoseStack stack,VertexConsumer out,int overlay,int light,int alpha,TissueLineage form){
        this.stack=stack;this.out=out;this.overlay=overlay;this.light=light;this.alpha=alpha;this.form=form;
        boxes.cull=alpha==255&&CrowdDetail.distant(out,stack.last().pose());
    }
    static LineageRenderer surface(PoseStack stack){
        return new LineageRenderer(stack,null,0,0,0,null);
    }
    ShaderQuads bindSurface(MultiBufferSource buffers,int overlay,int light,int alpha){
        // Modded buffer sources may flush between attachments. Refresh the writer for each joint.
        this.out=BattleFrames.solid(buffers,RenderType.entityCutoutNoCull(TILES));
        this.overlay=overlay;this.light=light;this.alpha=alpha;
        return ShaderQuads.begin(out);
    }
    static void render(BlacklightInfectedHost h,TissueLineage f,float partial,PoseStack stack,MultiBufferSource buffers,int light){
        render(h,f,null,null,partial,stack,buffers,light);
    }
    static void render(BlacklightInfectedHost h,TissueLineage f,TissueRebody.Pattern pattern,TissueTopology.Mode mode,
                       float partial,PoseStack stack,MultiBufferSource buffers,int light){
        var mc=Minecraft.getInstance();
        boolean hidden=h.isInvisible(),ghost=hidden&&mc.player!=null&&!h.isInvisibleTo(mc.player);
        if(hidden&&!ghost&&!mc.shouldEntityAppearGlowing(h))return;
        var visual=ModAttachments.getData(h, ModAttachments.CONSUME_VISUAL);
        boolean consuming=visual.active()&&h.level().getEntity(visual.consumerId())!=null;
        if(consuming&&visual.progress(h.level().getGameTime(),partial)>=.995F)return;
        net.minecraft.world.phys.Vec3 placement=net.minecraft.world.phys.Vec3.ZERO;
        if(consuming){
            placement=com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(h,partial);
            stack.translate(placement.x,placement.y,placement.z);
        }
        ConsumeFracture fracture=!com.codex.blacklight.client.ShaderPackCompat.shadowPass()&&consuming&&ConsumeFracture.visible(h,partial)
                ?new ConsumeFracture(h,partial,stack,buffers,ConsumeAbsorptionFx.destination(h,partial,placement)):null;
        if(consuming)ConsumeVictimPose.body(h,stack,partial);else HitBodyPose.apply(h,stack,partial);
        float body=Mth.rotLerp(partial,h.yBodyRotO,h.yBodyRot);
        float look=Mth.wrapDegrees(Mth.rotLerp(partial,h.yHeadRotO,h.yHeadRot)-body);
        float nod=Mth.lerp(partial,h.xRotO,h.getXRot());
        stack.mulPose(Axis.YP.rotationDegrees(-body));
        if(!consuming&&h.deathTime>0&&ModAttachments.getData(h, ModAttachments.HIT_REACTION).weight(h.level().getGameTime(),partial)<=0){
            float t=Math.min(1,(h.deathTime+partial)/20F);
            stack.translate(0,h.getBbHeight()*.29F*t,0);
            stack.mulPose(Axis.ZP.rotationDegrees(82*t));
        }
        float height=Math.max(.1F,h.hostData().getFloat("Height"));
        float per=pattern==null?TissueFootfall.unit(f.kind(),height):height/pattern.height;
        var axes=h.tissueFrame();
        float sc=per*h.tissueBodyScale();
        float lateral=pattern==null?TissueFootfall.depth(f.kind()):pattern.lateral(h.hostData().getFloat("Width"),height);
        if(pattern!=null)h.rebuiltStride(sc*axes.z*lateral);
        stack.scale(sc*axes.x*lateral,sc*axes.y,sc*axes.z*lateral);
        float elapsed=h.tissueStrikeElapsed(partial);
        float effort=elapsed<0?0:Math.max(0,1-Math.abs(elapsed-TissueOrgans.HIT)/9F);
        float hit=Math.max(effort,Mth.sin(Mth.PI*h.getAttackAnim(partial)));
        if(pattern==TissueRebody.Pattern.RIME&&h.nativeAction().equals("SNOW")){
            float t=h.nativeActionElapsed(partial);
            var move=h.nativeCombat().profile();
            hit=Math.max(hit,InfectionBranch.strike(t,move.contact,move.duration));
            nod-=18*InfectionBranch.loading(t,move.contact);
        }
        TissueCore action=h.organActionCore();
        if(action!=null && (h.morphPosture()==null || (action!=TissueCore.HORN
                && action!=TissueCore.PATAGIAL_WING && action!=TissueCore.OLFACTORY_TURBINATE))){
            float push=TissueOrganCycle.cycle(action).effort(h.organActionElapsed(partial));
            hit=Math.max(hit,push);if(action==TissueCore.HORN)nod+=22*push;
        }
        float stride=Mth.clamp(h.walkAnimation.speed(partial)*2,0,1);
        float phase=h.supportPhase(partial);
        float time=h.tickCount+partial;
        var skin=TILES;
        RenderType type=ghost?RenderType.entityTranslucent(skin):hidden?RenderType.outline(skin):RenderType.entityCutout(skin);
        var rig=new LineageRenderer(stack,!ghost&&!hidden&&fracture==null?BattleFrames.solid(buffers,type):(fracture==null?buffers:fracture).getBuffer(type),
                OverlayTexture.pack(0,h.hurtTime>0||h.deathTime>0),light,ghost?40:255,f);
        rig.boxes.trimShadow=!ghost&&!hidden&&!consuming&&BattleFrames.trimShadow(h);
        if(rig.boxes.trimShadow&&fracture==null
                &&rig.out instanceof com.mojang.blaze3d.vertex.BufferBuilder){
            rig.boxes.sunlight=CrowdDetail.sunlight(stack.last().pose(),
                    com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
        }
        if(!ghost&&!hidden&&fracture==null&&CrowdDetail.opaqueView(rig.out,stack.last().pose()))
            rig.boxes.cull=true;
        try(var page=ShaderQuads.begin(rig.out)){
            rig.pattern=pattern;
            rig.strideAxis=h.supportAxis(partial);
            rig.species=h.speciesId();
            var state=h.adaptation();
            var molt=state.active()?new TissueMolt(state,f.side(),state.progress(h.level().getGameTime(),partial),time,phase,stride,hit,
                    profile(h,h,state)):null;
            if(molt!=null)stack.scale(1,molt.heightScale(),1);
            rig.sockets=molt;
            var shell=molt==null?null:molt.body(rig,height/per);
            TissueSkeleton.Rig growing=shell==null?rig:shell;
            growing=WolfStance.wrap(growing,h,visual,partial);
            if(!consuming && h.morphPosture()!=null && pattern==null
                    && (f.kind()==TissueCranium.BULL || f.kind()==TissueCranium.BIRD || f.kind()==TissueCranium.HUNTER))
                growing=new MorphStance(growing,f.kind(),h.morphPosture(),partial,stride);
            growing=HostGripRig.wrap(growing,h,visual,partial);
            float sink=h.isColossusStaggered()?1:molt==null?0:molt.fold();
            rig.variant=state.active()?state.branch():h.tissueAge()>=TissueGrowth.ANCIENT_TICKS && rig.species.startsWith("minecraft:")
                    ?h.foundingBranch():0;
            if(pattern!=null){
                new TissueRebody(growing,pattern,mode,h.speciesId(),f,time,phase,stride,h.supportStrength(partial),
                        Mth.clamp(hit,0,1),sink)
                        .moving(!consuming && h.morphPosture()!=null?h.morphPosture().motion(partial):MorphPosture.Motion.REST)
                        .draw(Mth.clamp(-look*.015F,-.84F,.84F),Mth.clamp(nod*.012F,-.42F,.47F),rig.variant);
            }else if(rig.variant!=0){
                new TissueVariation(growing,rig.species,rig.variant,f,time,phase,stride,h.supportStrength(partial),
                        Mth.clamp(hit,0,1),sink)
                        .draw(Mth.clamp(-look*.015F,-.84F,.84F),Mth.clamp(nod*.012F,-.42F,.47F));
            }else new TissueSkeleton(growing,f,time,phase,stride,h.supportStrength(partial),Mth.clamp(hit,0,1),sink)
                    .draw(Mth.clamp(-look*.015F,-.84F,.84F),Mth.clamp(nod*.012F,-.42F,.47F));
            if(shell!=null)shell.finish();
        }
        if(pattern!=null)AdaptiveTissueRig.complete(h,mode,pattern,rig.cells);
        if(fracture!=null)fracture.finish();
    }
    static void mutation(BlacklightInfectedHost h,int branch,float partial,PoseStack stack,MultiBufferSource buffers,int light){
        var mc=Minecraft.getInstance();
        boolean hidden=h.isInvisible(),ghost=hidden&&mc.player!=null&&!h.isInvisibleTo(mc.player);
        if(hidden&&!ghost&&!mc.shouldEntityAppearGlowing(h))return;
        var visual=ModAttachments.getData(h, ModAttachments.CONSUME_VISUAL);
        boolean consuming=visual.active()&&h.level().getEntity(visual.consumerId())!=null;
        if(consuming&&visual.progress(h.level().getGameTime(),partial)>=.995F
                &&!com.codex.blacklight.combat.ConsumeSequence.boss(h))return;
        stack.pushPose();
        try{
            DevourerFeedingFx.applyVictim(h,partial,stack);
            var placement=net.minecraft.world.phys.Vec3.ZERO;
            if(consuming){
                placement=com.codex.blacklight.client.ClientCarryPlacement.consumeOffset(h,partial);
                stack.translate(placement.x,placement.y,placement.z);
            }
            ConsumeFracture fracture=!com.codex.blacklight.client.ShaderPackCompat.shadowPass()&&consuming&&ConsumeFracture.visible(h,partial)
                    ?new ConsumeFracture(h,partial,stack,buffers,ConsumeAbsorptionFx.destination(h,partial,placement)):null;
            if(consuming)ConsumeVictimPose.body(h,stack,partial);else HitBodyPose.apply(h,stack,partial);
            float body=Mth.rotLerp(partial,h.yBodyRotO,h.yBodyRot);
            float look=Mth.wrapDegrees(Mth.rotLerp(partial,h.yHeadRotO,h.yHeadRot)-body);
            float nod=Mth.lerp(partial,h.xRotO,h.getXRot());
            stack.mulPose(Axis.YP.rotationDegrees(-body));
            float scale=h.bodyScale();
            if(!consuming&&h.deathTime>0&&ModAttachments.getData(h, ModAttachments.HIT_REACTION).weight(h.level().getGameTime(),partial)<=0){
                float fall=Mth.clamp((h.deathTime+partial)/20F,0,1);
                float pivot=h.bossProfile().visualHeight()*scale*.46F;
                stack.translate(0,pivot,0);stack.mulPose(Axis.ZP.rotationDegrees(fall*73));stack.translate(0,-pivot,0);
            }
            stack.scale(scale,scale,scale);
            float elapsed=h.nativeActionElapsed(partial);
            var move=h.nativeCombat().profile();
            float hit=Math.max(Mth.sin(Mth.PI*h.getAttackAnim(partial)),InfectionBranch.strike(elapsed,move.contact,move.duration));
            float load=InfectionBranch.loading(elapsed,move.contact);
            float pace=Mth.clamp(h.walkAnimation.speed(partial)*2,0,1);
            float phase=h.walkAnimation.position(partial)*.6662F;
            float time=h.tickCount+partial;
            RenderType type=ghost?RenderType.entityTranslucent(TILES):hidden?RenderType.outline(TILES):RenderType.entityCutout(TILES);
            var rig=new LineageRenderer(stack,!ghost&&!hidden&&fracture==null?BattleFrames.solid(buffers,type):(fracture==null?buffers:fracture).getBuffer(type),
                    OverlayTexture.pack(0,h.hurtTime>0||h.deathTime>0),light,ghost?40:255,null);
            float yaw=Mth.clamp(-look*.017453293F,-.85F,.85F),pitch=Mth.clamp(nod*.017453293F,-.44F,.49F);
            var state=h.adaptation();
            int side=(h.getUUID().getLeastSignificantBits()&1L)==0?1:-1;
            var molt=state.active()?new TissueMolt(state,side,state.progress(h.level().getGameTime(),partial),time,phase,pace,hit,
                profile(h,h,state)):null;
            if(molt!=null){
                branch=state.branch();
                stack.scale(1,molt.heightScale(),1);
            }
            var shell=molt==null?null:molt.body(rig,h.bossProfile().visualHeight());
            TissueStride.Cell growing=shell==null?rig:shell;
            if(h.family().equals("air"))
                SkyMutation.draw(growing,h.speciesId(),branch,time,phase,pace,hit,load,yaw,pitch,!h.onGround());
            else GroundMutation.draw(growing,h.speciesId(),branch,time,phase,pace,hit,load,yaw,pitch,!h.onGround());
            if(shell!=null)shell.finish();
            if(fracture!=null)fracture.finish();
        }finally{stack.popPose();}
    }
    @Override public void head(float x,float y,float z,float pitch,float yaw,float roll,float size,float open){
        stack.pushPose();
        try{
            stack.translate(x,y,z);stack.mulPose(rotation.rotationYXZ(yaw,pitch,roll));stack.scale(size,size,size);
            if(pattern!=null)TissueRebody.skull(this,pattern,form,.46F*form.stretch()+.34F*form.load()+.2F*form.old(),open,variant,species);
            else if(variant!=0||form.kind()==TissueCranium.BIRD)TissueVariation.skull(this,form,species,variant,.46F*form.stretch()+.34F*form.load()+.2F*form.old(),open);
            else TissueCranium.draw(this,form.kind(),form.side(),.46F*form.stretch()+.34F*form.load()+.2F*form.old(),open,
                    TissueSkeleton.DARK,TissueSkeleton.HIDE,TissueSkeleton.PLATE,TissueSkeleton.RED,TissueSkeleton.BONE);
            if(sockets!=null)sockets.facial(this,4.21F,3.64F,4.19F);
        }finally{stack.popPose();}
    }
    @Override public void box(float x,float y,float z,float dx,float dy,float dz,float pitch,float yaw,float roll,int rgb){
        cells++;
        boxes.draw(stack.last(),out,overlay,light,alpha,x,y,z,dx,dy,dz,pitch,yaw,roll,rgb);
    }
}
