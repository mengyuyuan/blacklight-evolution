package com.codex.blacklight.client;

import com.codex.blacklight.mode.PrototypeSurvivalLock;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** The same labelled entry opens three distinct destinations from an already mouse-driven menu. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class CommandMenuScreen extends CommandBoardScreen {
    private final Screen origin;
    private int left,top,panelWidth,panelHeight;
    private Button crisis;

    private CommandMenuScreen(Screen origin){
        super(CommandDesk.txt("command_menu"));
        this.origin=origin;
    }
    public static Button entry(Screen origin){
        return new EntryButton(origin);
    }
    private static boolean personalInventory(Screen screen){
        return screen instanceof InventoryScreen||screen instanceof CreativeModeInventoryScreen;
    }
    @SubscribeEvent public static void addMenuEntry(ScreenEvent.Init.Post event){
        Screen screen=event.getScreen();
        if(personalInventory(screen)||screen instanceof PauseScreen pause&&pause.showsPauseMenu()){
            var button=new EntryButton(screen);
            button.anchor();
            event.addListener(button);
        }
    }
    /** The recipe book can consume clicks outside its panel on small screens. Keep the external entry reachable. */
    @SubscribeEvent public static void clickInventoryEntry(ScreenEvent.MouseButtonPressed.Pre event){
        if(!personalInventory(event.getScreen()))return;
        for(var child:event.getScreen().children())if(child instanceof EntryButton button){
            button.anchor();
            if(!button.visible||!button.getRectangle().containsPoint((int)event.getMouseX(),(int)event.getMouseY()))return;
            event.setCanceled(true);
            if(event.getButton()==0&&button.available())button.mouseClicked(event.getMouseX(),event.getMouseY(),0);
            return;
        }
    }
    private static final class EntryButton extends Button {
        private final Screen origin;
        EntryButton(Screen origin){
            super(0,0,Math.max(66,Minecraft.getInstance().font.width(CommandDesk.txt("command_menu"))+24),18,
                    CommandDesk.txt("command_menu"),b->{},DEFAULT_NARRATION);
            this.origin=origin;
            setTooltip(Tooltip.create(CommandDesk.txt("command_entry_tip")));
        }
        boolean available(){
            return ClientSwarmCommands.canCommand(Minecraft.getInstance())
                    &&(!(origin instanceof AbstractContainerScreen<?> inventory)||inventory.getMenu().getCarried().isEmpty());
        }
        void anchor(){
            active=available();
            if(origin instanceof AbstractContainerScreen<?> inventory){
                int tabs=inventory instanceof CreativeModeInventoryScreen?30:0;
                setX(Math.clamp(inventory.getGuiLeft()+inventory.getXSize()-getWidth(),3,Math.max(3,origin.width-getWidth()-3)));
                setY(Math.max(2,inventory.getGuiTop()-tabs-getHeight()-3));
            }else if(origin instanceof PauseScreen){
                setX(origin.width-getWidth()-7);setY(7);
            }
        }
        @Override public void onPress(){
            if(available())Minecraft.getInstance().setScreen(new CommandMenuScreen(origin));
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
            anchor();
            int x=getX(),y=getY(),w=getWidth(),h=getHeight();
            int accent=active?0xfff2bd80:0xff9d9990;
            g.fill(x,y,x+w,y+h,isHoveredOrFocused()&&active?0xff513b32:0xff2c2b2b);
            g.renderOutline(x,y,w,h,isFocused()?0xffffedcf:0xff78645a);
            g.fill(x,y,x+2,y+h,accent);
            CommandArt.DOCK.draw(g,x+3,y+(h-14)/2,14,accent);
            CommandDesk.clipped(g,Minecraft.getInstance().font,getMessage().getString(),x+20,y+(h-9)/2+1,w-22,active?0xffffebd7:0xffafa9a2);
        }
    }
    @Override protected void initBoard(){
        int width=boardWidth,height=boardHeight;
        boolean column=width<385||height<240;
        panelWidth=Math.min(column?330:Math.max(475,Math.min(900,(int)(width*.76))),width-12);
        int itemHeight=column?Math.min(54,Math.max(20,(height-92)/3)):Math.min(200,Math.max(104,height-160));
        panelHeight=Math.min(height-12,column?65+3*(itemHeight+4):90+itemHeight);
        left=(width-panelWidth)/2;top=(height-panelHeight)/2;
        int cell=column?panelWidth-12:(panelWidth-18)/3;
        addDestination(0,column,cell,itemHeight,CommandArt.PROTOTYPE,"mind_room","menu_mind",0xfff48d82,ClientSwarmCommands.PANEL,
                ()->minecraft.setScreen(new MindCommandScreen(this)));
        addDestination(1,column,cell,itemHeight,CommandArt.HQ,"army_room","menu_army",0xffe9cc8c,ClientSwarmCommands.ARMY,
                ()->minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY,this,null,null)));
        addDestination(2,column,cell,itemHeight,CommandArt.ATLAS,"city_room","menu_atlas",0xff99d7dd,ClientSwarmCommands.ATLAS,
                ()->minecraft.setScreen(new FieldDeskScreen(ClientSwarmCommands.cityDesk(minecraft),this,null,null)));
        var back=addRenderableWidget(SwarmHudVisuals.button(CommandDesk.txt("close_desk"),b->onClose(),""));
        place(back,left+panelWidth-49,top+7,42,18);
        boolean crisisLocked=CrisisLaunchScreen.LAUNCH_EDITION_LOCKED;
        crisis=addRenderableWidget(SwarmHudVisuals.button(
                CommandDesk.txt(crisisLocked?"crisis_launch_locked":"crisis_launch"),
                b->{if(!crisisLocked)minecraft.setScreen(new CrisisLaunchScreen(this));},"attack"));
        place(crisis,left+7,top+panelHeight-23,panelWidth-14,17);
        crisis.active=!crisisLocked;
        crisis.setTooltip(Tooltip.create(CommandDesk.txt(crisisLocked?"crisis_launch_locked_tip":"crisis_launch_tip")));
    }
    private void addDestination(int index,boolean column,int w,int h,CommandArt icon,String title,String help,int accent,KeyMapping key,Runnable navigate){
        int x=left+7+(column?0:index*(w+2)),y=top+42+(column?index*(h+3):0);
        var shortcut=key.isUnbound()?null:Tooltip.create(CommandDesk.txt("direct_key",key.getTranslatedKeyMessage()));
        var tile=new Button(x,y,w,h,CommandDesk.txt(title),b->navigate.run(),fallback->fallback.get()){
            private String reason;
             @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
                 g.pose().pushPose();
                 try{g.pose().scale(boardScale,boardScale,1);drawTile(g);}
                 finally{g.pose().popPose();}
             }
             private void drawTile(GuiGraphics g){
                int base=switch(icon){case PROTOTYPE->0xec37141f;case HQ->0xe91f382e;default->0xe91d3540;};
                active=icon!=CommandArt.HQ||(minecraft!=null&&minecraft.player!=null&&com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player));
                int ink=active?accent:0xffa09c91;
                int opacity=isHoveredOrFocused()?0xf4:0xde;
                g.fill(x+2,y+2,x+w-2,y+h-2,active?(base&0x00ffffff)|(opacity<<24):0xc31e1d20);
                g.fill(x+2,y+2,x+w-2,y+4,ink);
                g.fill(x+2,y+4,x+4,y+h-2,ink);
                int notch=Math.min(11,Math.min(w/5,h/4));
                g.hLine(x,x+notch,y,accent);g.vLine(x,y,y+notch,accent);
                g.hLine(x+w-notch,x+w-1,y,accent);g.vLine(x+w-1,y,y+notch,accent);
                g.hLine(x,x+notch,y+h-1,0xff766459);g.vLine(x,y+h-notch,y+h-1,0xff766459);
                g.hLine(x+w-notch,x+w-1,y+h-1,0xff766459);g.vLine(x+w-1,y+h-notch,y+h-1,0xff766459);
                boolean tight=!column&&w<176;
                int size=column?Math.min(32,h-10):tight?20:Math.min(38,h-20);
                int iconX=column?x+8:tight?x+6:x+10,iconY=column?y+(h-size)/2:y+8;
                icon.draw(g,iconX,iconY,size,ink);
                int textX=column?x+size+15:tight?x+size+10:x+size+19;
                int textY=y+(column?8:tight?10:17);
                String cap=active&&!key.isUnbound()?"["+key.getTranslatedKeyMessage().getString()+"]":null;
                int cw=cap==null?0:font.width(cap)+4;
                boolean showCap=cap!=null&&cw<w-28;
                int badgeReserve=showCap&&textY+2<y+18?cw+4:0;
                int room=Math.max(12,x+w-textX-(active?5:15)-badgeReserve);
                g.fill(textX,textY-3,textX+Math.min(room,18),textY-1,accent);
                CommandDesk.fitted(g,font,getMessage().getString(),textX,textY+2,room,0xfffff1df);
                String lock=active||minecraft==null||minecraft.player==null?"":com.codex.blacklight.city.CommandAccess.lockReason(minecraft.player);
                if(!lock.equals(reason)){reason=lock;setTooltip(active?shortcut:Tooltip.create(CommandDesk.txt(lock)));}
                String desc=CommandDesk.txt(!active?lock:icon==CommandArt.ATLAS&&ClientSwarmCommands.cityDesk(minecraft)==SwarmReservePanel.Desk.MILITARY_CITY?"menu_staff_atlas":help).getString();
                int yy=textY+20;
                if(column||tight){
                    yy=y+size+10;textX=x+8;room=w-16;
                }
                for(var line:font.split(Component.literal(desc),room)){
                    if(yy+font.lineHeight>y+h-8)break;
                    g.drawString(font,line,textX,yy,active?0xffd4c6b9:0xff99908b,false);yy+=font.lineHeight+1;
                }
                if(active){
                    if(showCap){
                        int kx=x+w-cw-5,ky=y+6;
                        g.fill(kx,ky,kx+cw,ky+11,0xcc14191d);
                        g.renderOutline(kx,ky,cw,11,accent);
                        g.drawString(font,cap,kx+2,ky+1,accent,false);
                    }
                    int sx=x+w-11,sy=y+h-11;
                    g.fill(sx,sy,sx+5,sy+1,accent);g.fill(sx+4,sy-3,sx+5,sy+2,accent);
                }else{g.renderOutline(x+w-14,y+9,8,6,ink);g.renderOutline(x+w-12,y+5,4,5,ink);}
            }
        };
        tile.active=icon!=CommandArt.HQ||(minecraft!=null&&minecraft.player!=null&&com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player));
        place(tile,x,y,w,h);
        addRenderableWidget(tile);
    }
    @Override public void onClose(){
        if(personalInventory(origin)){
            if(minecraft.player==null||PrototypeSurvivalLock.isLocked(minecraft.player)){minecraft.setScreen(null);return;}
            // Starting a fresh personal inventory also restores the creative item-picker container correctly.
            minecraft.setScreen(new InventoryScreen(minecraft.player));
        }else minecraft.setScreen(origin);
    }
    @Override public boolean isPauseScreen(){return origin!=null&&origin.isPauseScreen();}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial){}
    @Override protected void drawBoard(GuiGraphics g){
        int pulse=minecraft.level==null?0:(int)(minecraft.level.getGameTime()%80);
        g.fill(0,0,boardWidth+1,boardHeight+1,0x64100c10);
        g.fillGradient(left-3,top+1,left+panelWidth+3,top+panelHeight,0xe30d1114,0xe80b0c10);
        g.fill(left+6,top+7,left+panelWidth-6,top+37,0xf02c1a20);
        g.fill(left+6,top+7,left+panelWidth-6,top+9,0xffd85349);
        g.fill(left+6,top+9,left+8,top+37,0xffd85349);
        g.hLine(left-3,left+18,top+1,0xffffad7d);g.vLine(left-3,top+1,top+18,0xffffad7d);
        g.hLine(left+panelWidth-18,left+panelWidth+2,top+1,0xffffad7d);g.vLine(left+panelWidth+2,top+1,top+18,0xffffad7d);
        g.hLine(left-3,left+18,top+panelHeight,0xff6f4447);
        g.vLine(left-3,top+panelHeight-18,top+panelHeight,0xff6f4447);
        g.hLine(left+panelWidth-18,left+panelWidth+2,top+panelHeight,0xff6f4447);
        g.vLine(left+panelWidth+2,top+panelHeight-18,top+panelHeight,0xff6f4447);
        CommandArt.DOCK.draw(g,left+12,top+12,21,0xffffc39c);
        g.drawString(font,title,left+40,top+17,0xfffff2e3,false);
        String channel=CommandDesk.txt("return_hint",ClientSwarmCommands.RETURN_TO_BODY.getTranslatedKeyMessage()).getString();
        CommandDesk.clipped(g,font,channel,left+panelWidth/2,top+18,panelWidth/2-53,0xffbba59b);
        int signal=left+10+(panelWidth-20)*pulse/80;
        g.fill(signal,top+panelHeight-4,Math.min(left+panelWidth-10,signal+6),top+panelHeight-2,0xffe86555);
        if(crisis!=null&&crisis.active&&crisis.isHoveredOrFocused())
            g.renderOutline(left+5,top+panelHeight-25,panelWidth-10,21,0xffffb080);
    }
}
