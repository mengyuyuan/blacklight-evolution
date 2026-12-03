package com.codex.blacklight.client.camera;

import com.codex.blacklight.BlacklightNeoMod;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;

/** Depth-aware Minecraft post pass, enabled only by an original CAM DFEN track.
 * Preserves scene depth for the later sensory silhouettes and never blurs the HUD.
 */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class SourceCameraDepthOfField {
    private static PostChain effect;
    private static RenderTarget savedDepth;
    private static Object level;
    private static int width,height;
    private static boolean failed;
    private static void close(){
        boolean destroyed=effect!=null||savedDepth!=null;
        if(effect!=null){effect.close();effect=null;}
        if(savedDepth!=null){savedDepth.destroyBuffers();savedDepth=null;}
        width=height=-1;
        if(destroyed)Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent e){if(e.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        var current=Minecraft.getInstance().level;
        if(current!=level){close();failed=false;level=current;}
    }
    @SubscribeEvent(priority=EventPriority.HIGH) public static void render(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var frame=PrototypeChaseCamera.filmFrame();
        if(frame==null||frame.dof()<.5||frame.weight()<=0){if(effect!=null)close();return;}
        if(com.codex.blacklight.client.ShaderPackCompat.active()){if(effect!=null)close();return;}
        com.codex.blacklight.client.ShaderPackCompat.afterLevel(()->apply(e));
    }
    private static void apply(RenderLevelStageEvent e) {
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL||com.codex.blacklight.client.ShaderPackCompat.active())return;
        var frame=PrototypeChaseCamera.filmFrame();
        if(frame==null||frame.dof()<.5||frame.weight()<=0){if(effect!=null)close();return;}
        var mc=Minecraft.getInstance();if(failed||mc.level==null)return;
        var main=mc.getMainRenderTarget();
        if(org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId)return;
        boolean preserveDepth=!com.codex.blacklight.client.ShaderPackCompat.active();
        boolean copied=false;
        boolean wasBlend=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        boolean wasDepth=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        try {
            mc.renderBuffers().bufferSource().endBatch();
            if(effect==null){effect=new PostChain(mc.getTextureManager(),mc.getResourceManager(),main,
                    new ResourceLocation("blacklight","shaders/post/source_dof.json"));width=height=-1;}
            if(width!=main.width||height!=main.height||(preserveDepth&&(savedDepth==null||savedDepth.isStencilEnabled()!=main.isStencilEnabled()))) {
                width=main.width;height=main.height;effect.resize(width,height);
                if(savedDepth!=null){savedDepth.destroyBuffers();savedDepth=null;}
                if(preserveDepth){
                    savedDepth=new TextureTarget(width,height,true,Minecraft.ON_OSX);
                    if(main.isStencilEnabled())savedDepth.enableStencil();
                }
            }else if(!preserveDepth&&savedDepth!=null){savedDepth.destroyBuffers();savedDepth=null;}
            if(preserveDepth&&savedDepth!=null){savedDepth.copyDepthFrom(main);copied=true;}
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"Strength",(float)frame.weight());
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"FocusDistance",(float)frame.focus());
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"FocusRange",(float)frame.range());
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"Aperture",(float)frame.aperture());
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"NearPlane",PrototypeChaseCamera.nearPlane());
            com.codex.blacklight.client.ClientPostUniforms.set(effect,"FarPlane",PrototypeChaseCamera.farPlane(mc.gameRenderer.getDepthFar()));
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.resetTextureMatrix();
            effect.process(e.getPartialTick());
        } catch(Exception ex) {
            failed=true;BlacklightNeoMod.LOGGER.error("Source cinematic depth pass unavailable; reload resources to retry",ex);
        } finally {
            if(copied&&savedDepth!=null)main.copyDepthFrom(savedDepth);
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            if(wasDepth)com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();else com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
            if(wasBlend)com.mojang.blaze3d.systems.RenderSystem.enableBlend();else com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            if(failed)close();
            else main.bindWrite(false);
        }
    }

    @EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
        @SubscribeEvent
        public static void reload(RegisterClientReloadListenersEvent e) {
            e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                    Minecraft.getInstance().execute(() -> {
                        close();
                        failed = false;
                    }));
        }
    }
}
