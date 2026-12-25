package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import com.codex.blacklight.client.BlacklightUi;

import com.codex.blacklight.client.HealthHudLayout;
import com.codex.blacklight.client.PrototypeHealthHud;
import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.network.WingSpeedPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** HUD placement is local. Flight & world outbreak preferences are validated, saved and echoed by the server. */
public final class PresentationSettingsScreen extends Screen {
    public enum Mode { HEALTH_HUD, WING_SPEED, OUTBREAK_TUNING }
    private final Screen parent;
    private final Mode mode;
    private double horizontal,vertical;
    private int speed;
    private int spawnRatePercent,infectionChancePercent,infectionSpeedPercent;
    private final int initSpawnRatePercent,initInfectionChancePercent,initInfectionSpeedPercent;
    public PresentationSettingsScreen(Screen parent,boolean hud){
        this(parent,hud?Mode.HEALTH_HUD:Mode.WING_SPEED);
    }
    public PresentationSettingsScreen(Screen parent,Mode mode){
        super(Component.translatable(titleKey(mode)));
        this.parent=parent;this.mode=mode;
        horizontal=PassiveHudConfig.HEALTH_X.get();vertical=PassiveHudConfig.HEALTH_Y.get();
        var p=net.minecraft.client.Minecraft.getInstance().player;
        speed=p==null?100:p.getData(ModAttachments.SKILL_SETTINGS).wingSpeedPercent();
        initSpawnRatePercent=spawnRatePercent=com.codex.blacklight.client.ClientOutbreakTuning.spawnRatePercent();
        initInfectionChancePercent=infectionChancePercent=com.codex.blacklight.client.ClientOutbreakTuning.infectionChancePercent();
        initInfectionSpeedPercent=infectionSpeedPercent=com.codex.blacklight.client.ClientOutbreakTuning.infectionSpeedPercent();
    }
    private boolean canEditOutbreak(){
        var mc=net.minecraft.client.Minecraft.getInstance();
        return mc!=null&&(mc.hasSingleplayerServer()||(mc.player!=null&&mc.player.hasPermissions(2)));
    }
    private static String titleKey(Mode mode){
        return switch(mode){
            case HEALTH_HUD -> "setting.blacklight.health_hud";
            case WING_SPEED -> "setting.blacklight.wing_speed";
            case OUTBREAK_TUNING -> "setting.blacklight.outbreak_tuning";
        };
    }
    private static String descKey(Mode mode){
        return titleKey(mode)+".desc";
    }
    public boolean previewsHealth(){return mode==Mode.HEALTH_HUD;}
    private final MenuMotion motion = new MenuMotion();

    private int controlsTop(){
        int centered=(height-(mode==Mode.OUTBREAK_TUNING?176:mode==Mode.HEALTH_HUD?140:116))/2;
        // Leave the default portrait and its value clear of the title on compact displays.
        if(mode==Mode.HEALTH_HUD)centered=Math.max(centered,Math.min(78,height-122));
        return Math.max(40,centered);
    }
    @Override protected void init(){
        int w=Math.min(240,width-24),x=(width-w)/2,y=controlsTop();
        if(mode==Mode.HEALTH_HUD){
            addRenderableWidget(new Slider(x,y,w,"setting.blacklight.health_horizontal",horizontal,v->horizontal=v));
            addRenderableWidget(new Slider(x,y+24,w,"setting.blacklight.health_vertical",vertical,v->vertical=v));
        }else if(mode==Mode.WING_SPEED){
            addRenderableWidget(new Slider(x,y,w,"setting.blacklight.wing_speed",(speed-10)/90D,v->speed=10+(int)Math.round(v*90)));
        }else{
            boolean editable=canEditOutbreak();
            var s1=addRenderableWidget(new Slider(x,y,w,"setting.blacklight.spawn_rate",spawnRatePercent/500D,v->spawnRatePercent=(int)Math.round(v*50D)*10));
            var s2=addRenderableWidget(new Slider(x,y+24,w,"setting.blacklight.infection_chance",infectionChancePercent/500D,v->infectionChancePercent=(int)Math.round(v*50D)*10));
            var s3=addRenderableWidget(new Slider(x,y+48,w,"setting.blacklight.infection_speed",infectionSpeedPercent/500D,v->infectionSpeedPercent=(int)Math.round(v*50D)*10));
            s1.active=editable;s2.active=editable;s3.active=editable;
        }
        int buttons=y+(mode==Mode.OUTBREAK_TUNING?76:mode==Mode.HEALTH_HUD?52:28), half=(w-4)/2;
        Button resetBtn=addRenderableWidget(Button.builder(Component.translatable("controls.reset"),b->{
            horizontal=vertical=0;speed=100;
            spawnRatePercent=infectionChancePercent=infectionSpeedPercent=100;
            rebuildWidgets();
        }).bounds(x,buttons,half,20).build(TutorialButton::new));
        if(mode==Mode.OUTBREAK_TUNING&&!canEditOutbreak()){resetBtn.active=false;}
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(x+half+4,buttons,w-half-4,20).build(TutorialButton::new));
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int x,int y,float partial){
        g.fillGradient(0,0,width,height,0xA917171D,0xC5101116);
        int w=Math.min(240,width-24),left=(width-w)/2,top=controlsTop();
        var hint=Component.translatable(descKey(mode));
        var lines=font.split(hint,w-4);
        int textY=top+(mode==Mode.OUTBREAK_TUNING?106:mode==Mode.HEALTH_HUD?82:58);
        boolean lockedOutbreak=mode==Mode.OUTBREAK_TUNING&&!canEditOutbreak();
        int extraLock=lockedOutbreak?12:0;
        motion.frame(mode);
        int bottom=textY+lines.size()*10+7+extraLock;
        BlacklightUi.panel(g,left-6,top-26,left+w+6,bottom);
        MenuSkin.ribbon(g,left-6,top-25,w+12,23,.9F);
        MenuSkin.corners(g,left-6,top-26,left+w+6,bottom,0xFF995D61);
        g.fill(left-6,top-26,left-6+Math.round(w*.4F*motion.enter()),top-25,MenuSkin.SCARLET);
        MenuSkin.glint(g,left-6,top-26,w+12,motion,MenuSkin.AMBER);
        SkillArt.draw(g, switch (mode) {
            case HEALTH_HUD -> "health_hud";
            case WING_SPEED -> "wing_speed";
            case OUTBREAK_TUNING -> "outbreak_tuning";
        }, left+w-21, top-22, 18, true);
        if (lockedOutbreak) SkillArt.badge(g, MenuSkin.LOCK, left+w-10, top-22);
        BlacklightUi.title(g,font,Component.literal(BlacklightUi.fit(font,title.getString(),w-48)),left,top-17);
        for(var line:lines){g.drawString(font,line,left+2,textY,BlacklightUi.MUTED,false);textY+=10;}
        if(lockedOutbreak){
            g.drawString(font,Component.translatable("message.blacklight.apex.op_required"),left+2,textY+2,BlacklightUi.GOLD,false);
        }
        if(mode==Mode.HEALTH_HUD){
            int meter=HealthHudLayout.meterWidth(width);
            var point=HealthHudLayout.position(width,height,HealthHudLayout.footprint(meter),horizontal,vertical);
            PrototypeHealthHud.preview(g,point.x(),point.y(),meter);
        }
        super.render(g,x,y,partial);
    }
    @Override public void onClose(){
        if(mode==Mode.HEALTH_HUD){PassiveHudConfig.HEALTH_X.set(horizontal);PassiveHudConfig.HEALTH_Y.set(vertical);PassiveHudConfig.SPEC.save();}
        else if(mode==Mode.WING_SPEED)PacketDistributor.sendToServer(new WingSpeedPayload(speed));
        else if(canEditOutbreak()&&(spawnRatePercent!=initSpawnRatePercent||infectionChancePercent!=initInfectionChancePercent||infectionSpeedPercent!=initInfectionSpeedPercent)){
            PacketDistributor.sendToServer(new com.codex.blacklight.network.OutbreakTuningPayloads.SetOutbreakTuningPayload(
                    spawnRatePercent,infectionChancePercent,infectionSpeedPercent));
        }
        minecraft.setScreen(parent);
    }
    @Override public boolean isPauseScreen(){return false;}
    private final class Slider extends AbstractSliderButton {
        private final MenuMotion hover = new MenuMotion();
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial){
            boolean focus=active&&isHoveredOrFocused();
            hover.frame(focus);
            BlacklightUi.slider(g,net.minecraft.client.Minecraft.getInstance().font,getMessage(),getX(),getY(),getWidth(),getHeight(),value,active,focus);
            if(focus) MenuSkin.glint(g,getX(),getY(),getWidth(),hover,MenuSkin.AMBER);
        }

        private final String key;private final java.util.function.DoubleConsumer apply;
        Slider(int x,int y,int w,String key,double initial,java.util.function.DoubleConsumer apply){
            super(x,y,w,20,Component.empty(),initial);this.key=key;this.apply=apply;updateMessage();
        }
        @Override protected void updateMessage(){
            if(mode==Mode.OUTBREAK_TUNING){
                int pct=(int)Math.round(value*50D)*10;
                setMessage(Component.translatable(key).append(": ").append(com.codex.blacklight.client.ClientOutbreakTuning.formatMultiplier(pct)));
            }else{
                setMessage(Component.translatable(key).append(": "+Math.round(mode==Mode.HEALTH_HUD?value*100:10+value*90)+"%"));
            }
        }
        @Override protected void applyValue(){apply.accept(value);}
    }
}
