package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.client.camera.ImpactEnvelope;
import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import org.lwjgl.opengl.GL11;

/**
 * Local hit accents driven by confirmed server impacts: a short held peak, zoom blur,
 * colour split, red vignette and an FOV punch. Never changes input, physics or damage.
 * Respects the client toggle, its strength and vanilla screen/FOV effect scales.
 */
@EventBusSubscriber(modid=BlacklightNeoMod.MOD_ID,value=Dist.CLIENT)
public final class CombatCinematics {
    private static final ResourceLocation EFFECT=new ResourceLocation(BlacklightNeoMod.MOD_ID,"shaders/post/impact_grade.json");
    private static PostChain chain;
    private static boolean failed;
    private static int width=-1,height=-1;
    private static final ImpactEnvelope accent=new ImpactEnvelope();
    private static double deflectStart=-10,deflectPeak;
    private static double pressureAt=-10;
    private static long passes;
    private CombatCinematics(){}

    public static void accept(PhysicalFeedbackPayload payload){
        if(payload.effect()==PhysicalFeedbackPayload.Effect.BOSS_ARMOR||payload.effect()==PhysicalFeedbackPayload.Effect.SHIELD_BRACE){
            deflectStart=seconds();
            deflectPeak=com.codex.blacklight.util.MathCompat.clamp(payload.intensity(),.35,1.25);
        }
        if(!PassiveHudConfig.CINEMATIC_COMBAT.get()||payload.intensity()<=0)return;
        double base=switch(payload.effect().pattern()){
            case CLAW_HIT -> .34;
            case CLAW_RETURN -> .36;
            case SPINE_SHOT_LEFT, SPINE_SHOT_RIGHT -> .34;
            case CHARGE_SURGE -> .36;
            case MUSCLE_IMPACT -> .42;
            case WHIP_SNAP, WHIP_RETURN_SNAP -> .44;
            case SHIELD_PARRY -> .52;
            case SHIELD_BRACE -> .68;
            case SPINE_VOLLEY -> .72;
            case BOSS_ARMOR -> .16;
            case BOSS_HIT -> .40;
            case BOSS_WEAK, BOSS_STRIKE -> .72;
            case BOSS_BREAK -> 1;
            case BLADE_CUT,BLADE_RETURN -> .40;
            case HEAVY_LANDING -> .28;
            case SPRINT_COLLISION -> .66;
            case HAMMER_IMPACT -> .68;
            case CLAW_HEAVY -> .74;
            case UPPERCUT_LAUNCH -> .76;
            case BLADE_HEAVY -> .84;
            case HAMMER_SLAM -> .92;
            case GROUND_SPIKE,DEVASTATING_LANDING -> 1.0;
            default -> 0;
        };
        if(base<=0)return;
        double next=Math.min(1.25,base*Math.min(1.2,payload.intensity()+.25));
        boolean big=next>=.6 && payload.intensity()>=.72F;
        if(big&&seconds()-pressureAt>.09)pressureAt=seconds();
        boolean finisher=big&&payload.intensity()>=1.3F;
        accent.hit(seconds(),next,payload.lateralSign(),big?1:.40,
                big?.026:.016,finisher?.032:big?.016:.005,finisher?.26:big?.18:.10);
    }
    public static double pulse(){return accent.value(seconds());}
    public static double deflectPulse(){
        double age=seconds()-deflectStart;
        if(age<0||age>=.18||deflectPeak<=0)return 0;
        double shape=age<.02?age/.02:1-(age-.02)/.16;
        return deflectPeak*shape*shape;
    }
    public static long passes(){return passes;}
    private static double seconds(){return System.nanoTime()*1e-9;}
    private static double scale(Minecraft mc){
        return PresentationSettings.effects()*PassiveHudConfig.CINEMATIC_STRENGTH.get()*mc.options.screenEffectScale().get();
    }
    private static boolean blocked(Minecraft mc){
        return mc.player==null||mc.level==null||!mc.player.isAlive()
                ||com.codex.blacklight.client.camera.HydraCinematicCamera.active()
                ||com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView();
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void fov(ViewportEvent.ComputeFov event){
        var mc=Minecraft.getInstance();
        if(!event.usedConfiguredFov()||event.getCamera()!=mc.gameRenderer.getMainCamera()||blocked(mc))return;
        if(!PassiveHudConfig.CINEMATIC_COMBAT.get())return;
        double now=seconds();
        double p=accent.value(now)*accent.weight(now)*PresentationSettings.fov()*PassiveHudConfig.CINEMATIC_STRENGTH.get()*mc.options.fovEffectScale().get();
        if(p<.002)return;
        // All rigs share this short lens change. Neither travel nor chase adds a second punch.
        double punch=mc.options.getCameraType().isFirstPerson()?.008:.012;
        if(ClientTargetLock.hasValidLock())punch*=.5;
        event.setFOV(event.getFOV()*(1-punch*Math.min(1.25,p)));
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL||failed)return;
        var mc=Minecraft.getInstance();
        if(mc.screen!=null||blocked(mc)||!PassiveHudConfig.CINEMATIC_COMBAT.get()||Math.min(1.4,pulse()*scale(mc))<.01)return;
        // Full-screen grading is reserved for heavy impacts on the standard renderer.
        // Shader packs and busy fights retain local geometry, audio and the same camera beat.
        if (accent.weight(seconds())<.65 || ShaderPackCompat.active()
                || com.codex.blacklight.client.renderer.BattleFrames.massed()) return;
        ShaderPackCompat.afterLevel(()->apply(event));
    }
    private static void apply(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL||failed)return;
        var mc=Minecraft.getInstance();
        if(mc.screen!=null||blocked(mc)||!PassiveHudConfig.CINEMATIC_COMBAT.get())return;
        double now=seconds();
        float strength=(float)Math.min(1.4,accent.value(now)*scale(mc));
        if(strength<.01F)return;
        var main=mc.getMainRenderTarget();
        // Shader packs may own another output here; never sample or rebind over it.
        if(GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId)return;
        boolean preserveDepth=!ShaderPackCompat.active();
        boolean copied=false,wasBlend=GL11.glIsEnabled(GL11.GL_BLEND),wasDepth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        try{
            if(chain==null){chain=new PostChain(mc.getTextureManager(),mc.getResourceManager(),main,EFFECT);width=height=-1;}
            if(width!=main.width||height!=main.height){
                width=main.width;height=main.height;chain.resize(width,height);
            }
            mc.renderBuffers().bufferSource().endBatch();
            if(preserveDepth)copied=ClientSharedDepthBuffer.save(main);
            float partial=event.getPartialTick();
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Pulse",strength);
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"BlurStrength",PresentationSettings.blur());
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"WaveAge",(float)((now-pressureAt)/.29));
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Heavy",(float)accent.weight(now));
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Side",(float)accent.direction(now));
            com.codex.blacklight.client.ClientPostUniforms.set(chain,"Time",(float)(seconds()%4096));
            RenderSystem.disableBlend();RenderSystem.disableDepthTest();RenderSystem.resetTextureMatrix();
            chain.process(partial);passes++;
        }catch(Exception exception){
            failed=true;BlacklightNeoMod.LOGGER.error("Combat impact grade unavailable; reload resources to retry",exception);
        }finally{
            if(copied)ClientSharedDepthBuffer.restore(main);
            RenderSystem.defaultBlendFunc();
            if(wasDepth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            if(wasBlend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
            main.bindWrite(false);
            if(failed)close();
        }
    }
    @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){close();failed=false;accent.clear();pressureAt=-10;deflectStart=-10;deflectPeak=0;}
    public static void close(){
        boolean destroyed=chain!=null;
        if(chain!=null)chain.close();chain=null;
        width=height=-1;
        if(destroyed)Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
    @EventBusSubscriber(modid=BlacklightNeoMod.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
        @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event){
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)manager->
                    Minecraft.getInstance().execute(()->{close();failed=false;}));
        }
    }
}
