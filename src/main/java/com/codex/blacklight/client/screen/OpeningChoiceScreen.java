package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import com.codex.blacklight.client.BlacklightUi;
import com.codex.blacklight.client.camera.OpeningAwakeningCamera;
import com.codex.blacklight.network.ApexPayloads;
import com.codex.blacklight.registry.ModAttachments;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Full-screen opening protocol choice: activate Apex Gene Mode or defer safely with a sample item. */
public final class OpeningChoiceScreen extends Screen {
    public static final boolean DEFAULT_AWAKEN_PROTOTYPE = false;
    private final List<String> detectedMods;
    private boolean awakenPrototype = DEFAULT_AWAKEN_PROTOTYPE;
    private boolean alreadyInfected;
    private boolean choiceSubmitted;
    private final MenuMotion focus = new MenuMotion();
    private Button activate, defer;

    public OpeningChoiceScreen(List<String> detectedMods) {
        super(Component.translatable("screen.blacklight.apex.title"));
        this.detectedMods = detectedMods == null ? List.of() : detectedMods;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        alreadyInfected = mc.player != null && mc.player.getData(ModAttachments.PLAYER_STATE).isInfected();
        if (alreadyInfected) awakenPrototype = false;

        int panelW = Math.min(440, width - 28);
        int panelH = Math.min(244, height - 14);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;
        int cardGap = 12;
        int cardW = (panelW - 28 - cardGap) / 2;
        int leftCardX = left + 14;
        int rightCardX = leftCardX + cardW + cardGap;
        int btnY = top + panelH - 32;

        if (!alreadyInfected) {
            addRenderableWidget(Button.builder(awakenLabel(), b -> {
                awakenPrototype = !awakenPrototype;
                b.setMessage(awakenLabel());
            }).bounds(leftCardX + 8, btnY - 24, cardW - 16, 18).build(TutorialButton::new));
        }

        boolean canActivate = com.codex.blacklight.client.ApexClientState.active()
                || mc.hasSingleplayerServer()
                || (mc.player != null && mc.player.hasPermissions(2));

        activate = addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.apex.activate_btn"), b -> {
            submitChoice(true);
        }).bounds(leftCardX + 8, btnY, cardW - 16, 22).build(TutorialButton::new));
        activate.active = canActivate;

        defer = addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.apex.defer_btn"), b -> {
            submitChoice(false);
        }).bounds(rightCardX + 8, btnY, cardW - 16, 22).build(TutorialButton::new));
    }

    private Component awakenLabel() {
        return Component.translatable("screen.blacklight.apex.awaken_toggle", awakenPrototype ? "✓" : " ");
    }

    private void submitChoice(boolean activate) {
        if (choiceSubmitted) return;
        choiceSubmitted = true;
        Minecraft mc = Minecraft.getInstance();
        boolean canActivate = com.codex.blacklight.client.ApexClientState.active()
                || mc.hasSingleplayerServer()
                || (mc.player != null && mc.player.hasPermissions(2));
        PacketDistributor.sendToServer(new ApexPayloads.ApexChoicePayload(activate, awakenPrototype && !alreadyInfected));
        if (activate && canActivate) {
            OpeningAwakeningCamera.beginSkyCrescendo();
        } else {
            OpeningAwakeningCamera.finishDeferred();
        }
        mc.setScreen(null);
    }

    @Override
    public void onClose() {
        submitChoice(false);
    }

    // This page paints its own backdrop. A second pass here would blur the completed page.
    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fillGradient(0, 0, width, height, 0x99120A0E, 0xC809090D);

        int panelW = Math.min(440, width - 28);
        int panelH = Math.min(244, height - 14);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;

        BlacklightUi.panel(g, left, top, left + panelW, top + panelH);
        int side=activate.active && (activate.isMouseOver(mouseX,mouseY) || activate.isFocused()) ? 1
                : defer.isMouseOver(mouseX,mouseY) || defer.isFocused() ? 2 : 0;
        focus.frame(side);
        MenuSkin.veins(g,left+1,top+1,panelW-2,55,.70F);
        MenuSkin.ribbon(g,left+1,top+1,panelW-2,53,.45F);
        MenuSkin.seal(g,left+10,top+6,32,2);
        MenuSkin.corners(g,left,top,left+panelW,top+panelH,0xFF9F575C);
        g.fill(left,top,left+Math.round(panelW*focus.enter()),top+2,BlacklightUi.RED);
        MenuSkin.glint(g,left,top,panelW,focus,MenuSkin.AMBER);

        int cx = width / 2;
        g.drawCenteredString(font, Component.translatable("screen.blacklight.apex.subtitle"), cx, top + 10, BlacklightUi.RED);
        g.drawCenteredString(font, title, cx, top + 24, BlacklightUi.TEXT);

        Component readout = detectedMods.isEmpty()
                ? Component.translatable("screen.blacklight.apex.no_external_mods")
                : Component.translatable("screen.blacklight.apex.detected_mods", String.join(", ", detectedMods));
        g.drawCenteredString(font, BlacklightUi.fit(font, readout.getString(), panelW - 24),
                cx, top + 40, detectedMods.isEmpty() ? BlacklightUi.MUTED : BlacklightUi.GOLD);

        int cardGap = 12;
        int cardW = (panelW - 28 - cardGap) / 2;
        int cardTop = top + 58;
        int cardBottom = top + panelH - 12;
        int leftCardX = left + 14;
        int rightCardX = leftCardX + cardW + cardGap;

        option(g,leftCardX,cardTop,cardW,cardBottom,true,side==1);
        option(g,rightCardX,cardTop,cardW,cardBottom,false,side==2);
        if (alreadyInfected) {
            String awakened = Component.translatable("screen.blacklight.apex.already_awakened").getString();
            MenuSkin.label(g,font,awakened,leftCardX+10,cardBottom-39,cardW-20,BlacklightUi.GOLD);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void option(GuiGraphics g,int x,int y,int w,int bottom,boolean start,boolean focused) {
        int color = start ? BlacklightUi.RED : MenuSkin.ICE;
        int ink = start ? 0xFF351E28 : 0xFF202B34;
        g.fillGradient(x,y,x+w,bottom,ink,0xFF14131A);
        MenuSkin.plate(g,x,y+1,w,22,start?MenuSkin.SELECTED:MenuSkin.INACTIVE);
        if (focused) {
            int glow=MenuSkin.tint(color,.09F*focus.focus());
            g.fill(x,y,x+w,bottom,glow);
            MenuSkin.corners(g,x,y,x+w,bottom,color);
        }
        g.fill(x,y,x+w,y+1,MenuSkin.tint(color,.7F));
        int extent=Math.round(w*(focused?focus.focus():focus.enter()*.23F));
        g.fill(x,y,x+extent,y+2,color);
        if(focused) MenuSkin.glint(g,x,y,w,focus,MenuSkin.AMBER);
        String prefix="screen.blacklight.apex."+(start?"activate":"defer");
        if (start) {
            SkillArt.draw(g, "mode", x+4, y+3, 18, true);
            if (!activate.active) SkillArt.badge(g, MenuSkin.LOCK, x+15, y+3);
        } else MenuSkin.icon(g,27,x+5,y+4,16,true);
        MenuSkin.label(g,font,Component.translatable(prefix+"_title").getString(),x+25,y+8,w-30,color);
        int textTop = y+27, limit = bottom-48;
        int artHeight=Math.max(0,Math.min((w-14)/4,limit-textTop-55));
        var first=Component.translatable(prefix+"_desc_1");
        var second=Component.translatable(prefix+"_desc_2");
        int count=font.split(first,w-18).size()+font.split(second,w-18).size();
        float scale=Math.max(.75F,Math.min(1F,(limit-textTop-artHeight-4F)/Math.max(10,count*10+4)));
        g.pose().pushPose();
        g.pose().translate(x+9,textTop,0);
        g.pose().scale(scale,scale,1);
        int line=0;
        for(int i=0;i<2;i++) {
            int textColor=i==0?BlacklightUi.TEXT:start?BlacklightUi.MUTED:BlacklightUi.GOLD;
            for(var part:font.split(i==0?first:second,(int)((w-18)/scale))){
                if (textTop+(line+9)*scale>limit) break;
                g.drawString(font,part,0,line,textColor,false);
                line+=10;
            }
            line+=4;
        }
        g.pose().popPose();
        int from=textTop+Math.round((line-4)*scale)+4;
        int h=Math.min(artHeight,limit-from);
        if (h>=15) {
            int artWidth=Math.min(w-14,6*h);
            int artX=x+(w-artWidth)/2, artY=limit-h;
            MenuSkin.horizon(g,artX,artY,artWidth,h,start,.30F+focus.enter()*(focused?.70F:.55F));
            MenuSkin.corners(g,artX,artY,artX+artWidth,artY+h,MenuSkin.tint(color,focused?1:.6F));
        }
    }
}
