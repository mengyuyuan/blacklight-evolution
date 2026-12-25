package com.codex.blacklight.client;

import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

/** Fixed-size biological meter; health growth never adds rows of hearts. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class PrototypeHealthHud {
    private static final java.util.List<HealthHudLayout.Bounds> occupied = new java.util.ArrayList<>();
    private static boolean collecting;
    static void reserve(int left,int top,int right,int bottom) {
        if(collecting)occupied.add(new HealthHudLayout.Bounds(left,top,right,bottom));
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void beginFrame(RenderGuiEvent.Pre event) {
        occupied.clear();
        collecting=true;
        var g=event.getGuiGraphics();
        reserve(g.guiWidth()/2-98,g.guiHeight()-46,g.guiWidth()/2+98,g.guiHeight());
    }
    private static LocalPlayer owner;
    private static net.minecraft.client.multiplayer.ClientLevel world;
    private static final HealthHudMotion motion=new HealthHudMotion();
    private static final HealthHudMotion.Frame PREVIEW=new HealthHudMotion.Frame(.75F,.86F,1.5F,1.5F,0,0,0,0,0);

    public static void clearClientState(){
        collecting=false;
        occupied.clear();
        owner=null;
        world=null;
        motion.reset();
    }
    private PrototypeHealthHud(){}

    public static void preview(GuiGraphics g,int x,int y,int width){
        var p=Minecraft.getInstance().player;
        NativeHealthHud.render(g,p,x,y,width,PREVIEW,0);
    }
    public static boolean active(){
        var p=Minecraft.getInstance().player;
        return p!=null&&!p.isSpectator()&&ModAttachments.getData(p,ModAttachments.PLAYER_STATE).isInfected();
    }
    private static int height(LocalPlayer p,long now){
        int rows=ModAttachments.getData(p,ModAttachments.ADRENALINE).active(now)?1:0;
        if(ModAttachments.peekData(p,ModAttachments.PLAYER_ASSIMILATION_SURGE,
                com.codex.blacklight.power.PlayerAssimilationSurge.EMPTY).active(now))rows++;
        return HealthHudLayout.HEIGHT+rows*(Minecraft.getInstance().font.lineHeight+2);
    }
    public static int utilityTop(){
        var mc=Minecraft.getInstance();
        if(!active()||mc.level==null||com.codex.blacklight.config.PassiveHudConfig.HEALTH_X.get()>0
                ||com.codex.blacklight.config.PassiveHudConfig.HEALTH_Y.get()>0)return 10;
        return 16+height(mc.player,mc.level.getGameTime());
    }
    @SubscribeEvent public static void hideHearts(RenderGuiOverlayEvent.Pre event){
        if(event.getOverlay().id().equals(VanillaGuiOverlay.PLAYER_HEALTH.id())&&active())event.setCanceled(true);

    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void render(RenderGuiEvent.Post event){
        collecting=false;
        var mc=Minecraft.getInstance();
        if(!active()||mc.level==null){owner=null;world=null;motion.reset();return;}
        if(mc.options.hideGui || com.codex.blacklight.client.camera.OpeningAwakeningCamera.hidesGameplayHud()
                || mc.screen instanceof BlacklightStatusScreen
                || mc.screen instanceof com.codex.blacklight.client.screen.PresentationSettingsScreen settings && settings.previewsHealth()){
            motion.reset();
            return;
        }
        var p=mc.player;
        var g=event.getGuiGraphics();
        if(owner!=p||world!=mc.level){owner=p;world=mc.level;motion.reset();}
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        int capacity=state.hasCombatSkill(com.codex.blacklight.power.CombatSkill.CRITICAL_MASS)
                ?com.codex.blacklight.power.CombatSkill.criticalMassCapacity(state.getCombatSkillMask()):0;
        float reserve=capacity>0?ModAttachments.getData(p,ModAttachments.CRITICAL_MASS).reserve():0;
        float max=Math.max(1,p.getMaxHealth());
        long now=mc.level.getGameTime();
        var frame=motion.sample((double)now+mc.getFrameTime(),p.getHealth(),max,capacity,reserve);
        int w=HealthHudLayout.meterWidth(g.guiWidth());
        int height=height(p,now);
        var anchor=HealthHudLayout.position(g.guiWidth(),g.guiHeight(),HealthHudLayout.footprint(w),height,
                com.codex.blacklight.config.PassiveHudConfig.HEALTH_X.get(),
                com.codex.blacklight.config.PassiveHudConfig.HEALTH_Y.get());
        // Reserve room for learned charges even at zero. Charging never displaces the portrait.
        int drawnWidth=w+HealthHudLayout.extension(w,capacity);
        var position=HealthHudLayout.avoid(anchor,drawnWidth,height,g.guiHeight(),occupied);
        int x=position.x(),y=position.y();
        NativeHealthHud.render(g,p,x,y,w,frame,p.getAbsorptionAmount()/max);
        renderAdrenalineStatus(g,p,x,y+HealthHudLayout.HEIGHT,w,now);
    }

    private static void renderAdrenalineStatus(GuiGraphics g, LocalPlayer p, int x, int y, int w, long now) {
        var mass=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CRITICAL_MASS);
        var surge=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.ADRENALINE);
        if(surge.active(now)){
            boolean blocked=surge.ready(now)&&!mass.adrenalineReleaseAllowed(now);
            var hint=net.minecraft.network.chat.Component.translatable(surge.undamageable(now)?"hud.blacklight.adrenaline_grace"
                    :surge.chargeAvailable()?blocked?"hud.blacklight.adrenaline_cooldown":"hud.blacklight.adrenaline_ready"
                    :"hud.blacklight.adrenaline_recover",
                    (int)Math.ceil((surge.undamageable(now)?surge.undamageableUntil()-now
                            :blocked?mass.adrenalineWaitTicks(now):surge.until()-now)/20D));
            drawStatus(g,hint,x+6,y,w-10,0xFFFFBD53);
        }
        var pvpSurge=ModAttachments.peekData(p,ModAttachments.PLAYER_ASSIMILATION_SURGE,com.codex.blacklight.power.PlayerAssimilationSurge.EMPTY);
        if(pvpSurge.active(now)){
            String roman=switch(pvpSurge.tier()){case 3->"III";case 2->"II";default->"I";};
            int sy=surge.active(now)?y+Minecraft.getInstance().font.lineHeight+2:y;
            var label=net.minecraft.network.chat.Component.translatable("hud.blacklight.assimilation_surge",
                    roman,pvpSurge.victimName(),pvpSurge.remainingSeconds(now));
            drawStatus(g,label,x+6,sy,w-10,0xFFFF6E64);
        }
    }
    private static void drawStatus(GuiGraphics g,net.minecraft.network.chat.Component label,int x,int y,int available,int color){
        var font=Minecraft.getInstance().font;
        int textWidth=Math.max(1,font.width(label));
        float scale=Math.min(1,Math.max(1,available-4)/(float)textWidth);
        // Keep the text legible against sunlit snow and shader bloom. Only back the text.
        int right=x+Math.min(available,(int)Math.ceil(textWidth*scale)+4);
        g.fill(x,y-1,right,y+font.lineHeight+1,0xB0151019);
        g.pose().pushPose();
        try {
            g.pose().translate(x+2,y,0);
            g.pose().scale(scale,scale,1);
            g.drawString(font,label,0,0,color,true);
        } finally {g.pose().popPose();}
    }
}
