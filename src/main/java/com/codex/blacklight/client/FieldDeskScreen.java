package com.codex.blacklight.client;

import com.codex.blacklight.network.FormationBook;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/** Military staff work and the civilian atlas have independent controls, selection and back navigation. */
final class FieldDeskScreen extends LiveCommandScreen {
    private final SwarmReservePanel.Desk desk;
    private final SwarmReservePanel panel;
    private final Screen parent;
    private final BlockPos initialLocation;
    private final UUID initialPost;
    private final Runnable zoomBackToOverhead;
    private boolean opened;
    private boolean cleared;

    FieldDeskScreen(SwarmReservePanel.Desk desk,Screen parent,BlockPos at,UUID post){
        this(desk,parent,at,post,null);
    }
    static FieldDeskScreen withZoomBack(SwarmReservePanel.Desk desk,Screen parent,BlockPos at,UUID post,Runnable zoomBack){
        return new FieldDeskScreen(desk,parent,at,post,zoomBack);
    }
    private FieldDeskScreen(SwarmReservePanel.Desk desk,Screen parent,BlockPos at,UUID post,Runnable zoomBack){
        super(CommandDesk.txt(desk==SwarmReservePanel.Desk.ARMY?"army_room":desk==SwarmReservePanel.Desk.MILITARY_CITY?"military_city":"city_room"));
        this.desk=desk;this.parent=parent;initialLocation=at;initialPost=post;this.zoomBackToOverhead=zoomBack;panel=new SwarmReservePanel(desk);
    }
    @Override protected void init(){
        // A resize rebuilds widgets on the same screen. Revocation and fresh server
        // replies still govern access, including when returning from the atlas.
        cleared=opened&&cleared&&(!staff()||com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player));
        panel.init(this::addRenderableWidget,this::layout,this::onClose);
        if(zoomBackToOverhead!=null)panel.setZoomBackToOverhead(zoomBackToOverhead);
        if(!opened){
            panel.open(SwarmReservePanel.Tab.CITY);
            if(initialLocation!=null)panel.locate(initialLocation);
            if(initialPost!=null)panel.inspect(initialPost);
            opened=true;
        }else panel.renew();
        layout();
    }
    private boolean staff(){return desk==SwarmReservePanel.Desk.ARMY||desk==SwarmReservePanel.Desk.MILITARY_CITY;}
    private void layout(){
        panel.layout(width,height,null);
        if(staff()&&!cleared)for(var child:children())if(child instanceof net.minecraft.client.gui.components.Button button)button.visible=button.active=false;
    }
    private void revoke(){
        cleared=false;panel.forget();
        if(minecraft.player!=null)minecraft.player.displayClientMessage(CommandDesk.txt("officer_required"),true);
        Screen next=parent;
        while(next instanceof FieldDeskScreen previous&&previous.staff()){previous.cleared=false;previous.panel.forget();next=previous.parent;}
        minecraft.setScreen(next);
    }
    void update(SwarmCampaignStatePayload state){
        if(staff()&&state.action()==(desk==SwarmReservePanel.Desk.ARMY?com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.ARMY_DESK:
                com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.MILITARY_ATLAS)){
            if(state.affected()!=1||!com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player)){revoke();return;}
            cleared=true;
        }
        panel.accept(state);
    }
    void updateBook(FormationBook book){if(cleared&&desk==SwarmReservePanel.Desk.ARMY)panel.acceptBook(book);}
    void openAtlas(BlockPos at){
        if(parent instanceof FieldDeskScreen previous&&previous.desk==SwarmReservePanel.Desk.MILITARY_CITY){
            previous.panel.locate(at);minecraft.setScreen(previous);
        }else minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.MILITARY_CITY,this,at,null));
    }
    void openPost(UUID id){
        if(desk!=SwarmReservePanel.Desk.MILITARY_CITY||!cleared||!com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player))return;
        if(parent instanceof FieldDeskScreen previous&&previous.desk==SwarmReservePanel.Desk.ARMY){
            previous.panel.inspect(id);minecraft.setScreen(previous);
        }else minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY,this,null,id));
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        if(!ClientSwarmCommands.canCommand(minecraft)){minecraft.setScreen(null);return;}
        if(staff()&&!com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player)){revoke();return;}
        panel.tick();
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==GLFW.GLFW_KEY_ESCAPE||(desk==SwarmReservePanel.Desk.ARMY?ClientSwarmCommands.ARMY:ClientSwarmCommands.ATLAS).matches(key,scan)){
            onClose();return true;
        }
        return (!staff()||cleared)&&panel.mapKey(key)||super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseClicked(double x,double y,int button){return (!staff()||cleared)&&panel.mapClick(x,y,button)||super.mouseClicked(x,y,button);}
    @Override public boolean mouseScrolled(double x,double y,double h,double v){return (!staff()||cleared)&&panel.mapScroll(x,y,v)||super.mouseScrolled(x,y,h,v);}
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){return panel.mapDrag(x,y,button,dx,dy)||super.mouseDragged(x,y,button,dx,dy);}
    @Override public boolean mouseReleased(double x,double y,int button){return panel.mapRelease(button)||super.mouseReleased(x,y,button);}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int x,int y,float partial){
        if(staff()&&!cleared){g.drawCenteredString(font,CommandDesk.txt("checking_office"),width/2,height/2,CommandDesk.INK);return;}
        panel.render(g,font,x,y);super.render(g,x,y,partial);
    }
}
