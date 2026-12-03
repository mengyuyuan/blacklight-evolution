package com.codex.blacklight.client.camera;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.DevastatorEffectTimeline;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.client.renderer.BulletFlightVisualRenderer;
import com.codex.blacklight.client.renderer.DevastatorEffectRenderer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import com.codex.blacklight.client.renderer.SpiderPainEffect;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;

/** Scene-only radial lens response to source explosion/retract events.
 * The scene is copied through a PostChain swap target; its depth is restored.
 * This class never changes perspective, camera rotation, input or physics. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ClientDevastatorPostEffect {
    private static PostChain effect;
    private static RenderTarget savedDepth;
    private static Object level;
    private static int width,height;
    private static boolean failed;
    private static long passes;
    private static float lastBurst,lastRetract,lastFlight;
    private static float lastFlowX,lastFlowY,lastFlightAxis;
    private ClientDevastatorPostEffect() { }
    public record Statistics(long passes,float burst,float retract,float flight,boolean failed,
                             float flowX,float flowY,float flightAxis) { }
    public static Statistics statistics(){return new Statistics(passes,lastBurst,lastRetract,lastFlight,failed,lastFlowX,lastFlowY,lastFlightAxis);}
    private static void close(){
        boolean destroyed=effect!=null||savedDepth!=null;
        if(effect!=null){effect.close();effect=null;}
        if(savedDepth!=null){savedDepth.destroyBuffers();savedDepth=null;}
        lastBurst=lastRetract=lastFlight=0;
        lastFlowX=lastFlowY=lastFlightAxis=0;
        // Target destruction unbinds its FBO. Native hands are drawn after
        // AFTER_LEVEL, before vanilla binds the main target again for the HUD.
        if(destroyed)Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event){
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)manager->
                Minecraft.getInstance().execute(()->{close();SpiderPainEffect.reset();failed=false;com.codex.blacklight.client.renderer.GreeneMoltRenderer.invalidate();}));
    }
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var current=Minecraft.getInstance().level;
        if(current!=level){close();SpiderPainEffect.reset();com.codex.blacklight.client.renderer.GreeneMoltRenderer.invalidate();failed=false;level=current;}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        com.codex.blacklight.client.renderer.GreeneMoltRenderer.finishFrame(event.getModelViewMatrix(),event.getProjectionMatrix(),event.getCamera().getPosition(),
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
        SpiderPainEffect.finishFrame(event.getModelViewMatrix(),event.getProjectionMatrix(),event.getCamera().getPosition(),
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
        com.codex.blacklight.client.ShaderPackCompat.afterLevel(()->apply(event));
    }
    private static void apply(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||mc.level==null||!player.isAlive()){close();return;}
        var visual=player.getData(ModAttachments.DEVASTATOR_VISUAL);
        if(visual.kind()<0||visual.phase()==0||visual.released()<0){close();return;}
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var lens=DevastatorEffectTimeline.lens(visual.kind(),visual.phase(),visual.age(player,partial),
                visual.effectStart(),visual.fallHeight(),visual.downSpeed());
        var flight=BulletFlightVisualRenderer.sample(player,partial);
        if(visual.kind()==3&&visual.phase()==2)lens=new DevastatorEffectTimeline.Lens(0,0,
                flight==null?0:flight.optics().strength()*mc.options.screenEffectScale().get());
        if(!lens.active()){close();return;}
        if(failed)return;
        var main=mc.getMainRenderTarget();
        if(GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId)return;
        boolean preserveDepth=!com.codex.blacklight.client.ShaderPackCompat.active();
        boolean copied=false;
        boolean wasBlend=GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasDepth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasDepthMask=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevDepthFunc=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        var prevShader=RenderSystem.getShader();
        int prevTex0=RenderSystem.getShaderTexture(0);
        float[] prevCol=RenderSystem.getShaderColor().clone();
        try {
            mc.renderBuffers().bufferSource().endBatch();
            if(effect==null){
                effect=new PostChain(mc.getTextureManager(),mc.getResourceManager(),main,
                        ResourceLocation.fromNamespaceAndPath("blacklight","shaders/post/devastator_lens.json"));
                width=height=-1;
            }
            if(width!=main.width||height!=main.height||(preserveDepth&&(savedDepth==null||savedDepth.isStencilEnabled()!=main.isStencilEnabled()))){
                width=main.width;height=main.height;effect.resize(width,height);
                if(savedDepth!=null){savedDepth.destroyBuffers();savedDepth=null;}
                if(preserveDepth){
                    savedDepth=new TextureTarget(width,height,true,Minecraft.ON_OSX);
                    if(main.isStencilEnabled())savedDepth.enableStencil();
                }
            }
            float centreX=.5F,centreY=.5F;
            if(!mc.options.getCameraType().isFirstPerson()){
                var camera=event.getCamera().getPosition();
                var attached=DevastatorEffectRenderer.capturedChest(player.getId());
                var origin=(attached==null?player.getPosition(partial).add(0,player.getBbHeight()*.58,0):attached).subtract(camera);
                var projected=new Vector4f((float)origin.x,(float)origin.y,(float)origin.z,1);
                projected.mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
                if(projected.w>.001F){
                    centreX=Math.clamp(projected.x/projected.w*.5F+.5F,.05F,.95F);
                    centreY=Math.clamp(projected.y/projected.w*.5F+.5F,.05F,.95F);
                }
            }
            if(preserveDepth&&savedDepth!=null){savedDepth.copyDepthFrom(main);copied=true;}
            lastBurst=(float)lens.burst();lastRetract=(float)lens.retract();lastFlight=(float)lens.flight();
            lastFlowX=lastFlowY=0;lastFlightAxis=1;
            if(flight!=null){
                var flow=flight.airflow();
                var viewed=new Vector4f((float)flow.x,(float)flow.y,(float)flow.z,0).mul(event.getModelViewMatrix());
                float aspect=width/(float)Math.max(1,height);
                lastFlowX=viewed.x/aspect;lastFlowY=viewed.y;lastFlightAxis=Math.abs(viewed.z);
            }
            effect.setUniform("Burst",lastBurst);
            effect.setUniform("Retract",lastRetract);
            effect.setUniform("Flight",lastFlight);
            effect.setUniform("CentreX",centreX);effect.setUniform("CentreY",centreY);
            effect.setUniform("FlowX",lastFlowX);effect.setUniform("FlowY",lastFlowY);
            effect.setUniform("FlightAxis",lastFlightAxis);
            effect.setUniform("Rush",flight==null?0:(float)DevastatorEffectTimeline.flightRush(flight.speed()));
            effect.setUniform("FlightTime",flight==null?0:(float)(flight.seconds()%4096));
            RenderSystem.resetTextureMatrix();
            effect.process(partial);passes++;
        }catch(Exception exception){
            failed=true;BlacklightNeoMod.LOGGER.error("Devastator scene lens unavailable; reload resources to retry",exception);
        }finally{
            if(copied&&savedDepth!=null)mc.getMainRenderTarget().copyDepthFrom(savedDepth);
            mc.getMainRenderTarget().bindWrite(false);if(failed)close();
            RenderSystem.depthMask(wasDepthMask);
            RenderSystem.depthFunc(prevDepthFunc);
            if(wasDepth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            if(wasBlend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
            if(prevShader!=null)RenderSystem.setShader(()->prevShader);
            RenderSystem.setShaderTexture(0,prevTex0);
            RenderSystem.setShaderColor(prevCol[0],prevCol[1],prevCol[2],prevCol[3]);
        }
    }
}
