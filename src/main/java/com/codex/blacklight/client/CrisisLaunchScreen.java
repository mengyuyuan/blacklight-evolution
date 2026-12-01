package com.codex.blacklight.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** A playable incident board; the live city remains visible behind the overlay. */
final class CrisisLaunchScreen extends CommandBoardScreen {
    /** Launch Edition keeps original Blacklight survival storyline only; flip to false when merging Story/Sandbox in Full Release. */
    static final boolean LAUNCH_EDITION_LOCKED = true;
    private static final List<String> PRESETS=List.of("calm","police","constabulary","militia","army","outbreak");
    private final Screen parent;
    private int left,top,panelWidth,panelHeight,cardWidth,cardHeight;
    private String selected="calm";
    private int actual=-1;
    private net.minecraft.core.BlockPos street;
    void current(int stage,net.minecraft.core.BlockPos at){actual=stage;street=at;}
    private Button[] stages;
    private Button story,start,back;

    CrisisLaunchScreen(Screen parent){super(label("title"));this.parent=parent;}
    private static Component label(String key,Object...args){return Component.translatable("crisisui.blacklight."+key,args);}
    private static Component preset(String id){return Component.translatable("crisis.blacklight."+id);}
    @Override protected void initBoard(){
        int width=boardWidth,height=boardHeight;
        boolean compact=width<450||height<240;
        panelWidth=Math.min(compact?Math.max(300,Math.min(420,(int)(width*.86))):Math.max(460,Math.min(1000,(int)(width*.78))),width-12);
        panelHeight=Math.min(height-12,compact?Math.max(150,height-18):Math.max(236,Math.min(620,(int)(height*.78))));
        left=(width-panelWidth)/2;top=(height-panelHeight)/2;
        stages=new Button[PRESETS.size()];
        for(int i=0;i<stages.length;i++){
            int index=i;String id=PRESETS.get(i);
            stages[i]=addRenderableWidget(SwarmHudVisuals.button(
                    label("stage",index+1,preset(id)),b->{selected=id;layoutCards();},"crisis"));
            stages[i].setTooltip(Tooltip.create(label("stage_tip_"+id)));
        }
        story=addRenderableWidget(SwarmHudVisuals.button(label("story"),b->launch("blacklightcity crisis resume"),"atlas"));
        start=addRenderableWidget(SwarmHudVisuals.button(label("sandbox_start"),b->launch("blacklightcity crisis sandbox "+selected),"attack"));
        back=addRenderableWidget(SwarmHudVisuals.button(label("back"),b->onClose(),""));
        story.setTooltip(Tooltip.create(LAUNCH_EDITION_LOCKED?label("locked_tip"):label("story_tip")));
        if(LAUNCH_EDITION_LOCKED){
            start.setTooltip(Tooltip.create(label("locked_tip")));
            for(var stageBtn:stages)stageBtn.setTooltip(Tooltip.create(label("locked_tip")));
        }
        if(minecraft.player!=null&&com.codex.blacklight.city.CrisisDistrict.lab(minecraft.player.level().dimension()))minecraft.player.connection.sendCommand("blacklightcity crisis board");
        layoutCards();
    }
    private boolean compact(){return boardWidth<450||boardHeight<240;}
    private int tileTop(){return top+(compact()?68:77);}
    private int tileFooter(){return top+panelHeight-27;}
    private void layoutCards(){
        if(stages==null)return;
        int inner=panelWidth-20,y0=tileTop(),footer=tileFooter();
        cardWidth=(inner-8)/3;
        boolean compact=compact();
        cardHeight=Math.clamp((footer-y0-(compact?44:62))/2,compact?18:35,compact?48:150);
        for(int i=0;i<stages.length;i++){
            int row=i/3,col=i%3;var b=stages[i];
            place(b,left+10+col*(cardWidth+4),y0+row*(cardHeight+5),cardWidth,cardHeight);b.visible=true;b.active=!LAUNCH_EDITION_LOCKED;
            SwarmHudVisuals.style(b,!LAUNCH_EDITION_LOCKED&&selected.equals(PRESETS.get(i)),null,0,-1);
        }
        int innerWidth=panelWidth-20;
        place(story,left+10,top+(compact?29:36),innerWidth/2-3,20);
        story.visible=true;story.active=!LAUNCH_EDITION_LOCKED;SwarmHudVisuals.style(story,false,null,0,-1);
        place(start,left+10+innerWidth/2+3,top+(compact?29:36),innerWidth-innerWidth/2-3,20);
        start.visible=true;start.active=!LAUNCH_EDITION_LOCKED;SwarmHudVisuals.style(start,!LAUNCH_EDITION_LOCKED,null,0,-1);
        place(back,left+panelWidth-57,top+7,46,17);back.visible=back.active=true;
    }
    private void launch(String command){
        if(LAUNCH_EDITION_LOCKED||minecraft.player==null||minecraft.getConnection()==null)return;
        minecraft.player.connection.sendCommand(command);
        minecraft.setScreen(null);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(!LAUNCH_EDITION_LOCKED&&key>=GLFW.GLFW_KEY_1&&key<=GLFW.GLFW_KEY_6){selected=PRESETS.get(key-GLFW.GLFW_KEY_1);layoutCards();return true;}
        if(!LAUNCH_EDITION_LOCKED&&key==GLFW.GLFW_KEY_ENTER){launch("blacklightcity crisis sandbox "+selected);return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial){}
    @Override protected void drawBoard(GuiGraphics g){
        int right=left+panelWidth,bottom=top+panelHeight;
        g.fill(left+3,top+3,right-3,bottom-3,0xe10e1114);
        g.fill(left+7,top+7,right-7,top+31,0xee283338);
        g.fill(left+7,top+7,right-7,top+9,0xffdd6257);
        g.fill(left+7,top+9,left+9,top+31,0xffdd6257);
        g.hLine(left,left+17,top,0xffffb47e);g.vLine(left,top,top+17,0xffffb47e);
        g.hLine(right-17,right,top,0xffffb47e);g.vLine(right-1,top,top+17,0xffffb47e);
        CommandArt.ATLAS.draw(g,left+12,top+11,18,0xffffca91);
        g.drawString(font,getTitle(),left+36,top+14,0xfffff1de,false);
        String liveText=label("live_board").getString();
        int liveLeft=left+46+font.width(getTitle()),liveRight=right-63;
        int liveX=Math.max(liveLeft,liveRight-font.width(liveText));
        CommandDesk.clipped(g,font,liveText,liveX,top+15,Math.max(0,liveRight-liveX),0xffbbaea4);
        g.hLine(left+10,right-10,top+33,0xff694941);
        int captionY=top+(compact()?54:60);
        var geo=street==null?null:com.codex.blacklight.city.FutianDistricts.at(street);
        var caption=actual>=0&&actual<PRESETS.size()
                ?(geo!=null
                    ?label("stage_change_named",com.codex.blacklight.city.FutianDistricts.name(geo),preset(PRESETS.get(actual)),preset(selected))
                    :label("stage_change",preset(PRESETS.get(actual)),preset(selected),Math.floorDiv(street.getX(),128),Math.floorDiv(street.getZ(),128)))
                :label("story_or_sandbox");
        CommandDesk.clipped(g,font,caption.getString(),left+11,captionY,panelWidth-66,0xffffe8d0);
        var status=label("crisis_live");
        int statusWidth=font.width(status);
        g.fill(right-statusWidth-19,captionY+2,right-statusWidth-15,captionY+6,0xff91d39b);
        CommandDesk.clipped(g,font,status.getString(),right-statusWidth-11,captionY,statusWidth,0xffadd5ab);
        int y0=tileTop();
        int[] stageTints={0xff7bc9a4,0xff7cb7db,0xffe4be68,0xffe89658,0xffe46b59,0xffdf424a};
        for(int row=0;row<2;row++)for(int col=0;col<3;col++){
            int idx=row*3+col;
            int x=left+10+col*(cardWidth+4),y=y0+row*(cardHeight+5);
            g.fill(x,y+cardHeight+1,x+cardWidth,y+cardHeight+3,stageTints[idx]);
            if(idx==actual){
                g.fill(x+cardWidth-6,y+3,x+cardWidth-2,y+7,0xff91d39b);
            }
        }
        int selectedIndex=Math.max(0,PRESETS.indexOf(selected));
        int infoY=y0+2*cardHeight+18,infoBottom=bottom-30;
        if(infoY+13<infoBottom){
            g.fill(left+10,infoY-4,right-10,infoBottom,0xce1a2327);
            g.fill(left+10,infoY-4,left+12,infoBottom,stageTints[selectedIndex]);
            var icon=selected.equals("outbreak")?CommandArt.HQ:selected.equals("militia")?CommandArt.PROTOTYPE:CommandArt.ATLAS;
            icon.draw(g,left+17,infoY+1,19,stageTints[selectedIndex]);
            g.drawString(font,preset(selected),left+42,infoY+2,0xffffead6,false);
            int yy=infoY+14,room=panelWidth-70;
            for(var line:font.split(label("description_"+selected),room)){
                if(yy+font.lineHeight>infoBottom-2)break;
                g.drawString(font,line,left+42,yy,0xffd0c5b8,false);yy+=font.lineHeight+1;
            }
            g.drawString(font,"0"+(selectedIndex+1),right-29,infoY+1,stageTints[selectedIndex],false);
        }
        g.hLine(left+10,right-10,bottom-4,0xff67474a);
        CommandDesk.clipped(g,font,label("key_hint").getString(),left+13,bottom-16,panelWidth-28,0xffaaa298);
    }
}
