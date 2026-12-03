package com.codex.blacklight.client;

import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.mode.PrototypeSurvivalLock;
import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import com.codex.blacklight.network.SwarmStatePayload;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * R14.2.2 Enriched Quick Command Hub ([F9]):
 * Three non-overlapping tactical destination cards filled with live telemetry
 * (Swarm Mind status, 3-step Officer Infiltration / Joint Force overview, City Grid & Logistics)
 * plus integrated bottom quick-launch sub-bars (Tactical / Grand Horde / Army HQ / 3D RTS / 3D Bestiary / Visuals).
 */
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

    private void openSwarmDirect(boolean horde){
        if(minecraft==null||minecraft.player==null)return;
        var cam=minecraft.gameRenderer.getMainCamera();
        var aim=ClientSwarmCommands.aim(minecraft,cam.getPosition(),Vec3.directionFromRotation(cam.getXRot(),cam.getYRot()),64);
        minecraft.setScreen(new SwarmCommandScreen(aim,new MindCommandScreen(this),horde));
    }

    @Override protected void initBoard(){
        int width=boardWidth,height=boardHeight;
        boolean column=width<385||height<240;
        panelWidth=Math.min(column?330:Math.max(484,Math.min(900,(int)(width*.78))),width-12);
        int itemHeight=column?Math.min(54,Math.max(20,(height-92)/3)):Math.min(168,Math.max(122,height-176));
        panelHeight=Math.min(height-12,column?65+3*(itemHeight+4):92+itemHeight);
        left=(width-panelWidth)/2;top=(height-panelHeight)/2;
        int gap=4;
        int cell=column?panelWidth-14:(panelWidth-14-gap*2)/3;
        boolean showSubBar=!column&&itemHeight>=118;
        int mainH=showSubBar?itemHeight-24:itemHeight;

        addDestination(0,column,cell,mainH,gap,CommandArt.PROTOTYPE,"mind_room","menu_mind",0xfff48d82,ClientSwarmCommands.PANEL,
                ()->minecraft.setScreen(new MindCommandScreen(this)));
        addDestination(1,column,cell,mainH,gap,CommandArt.HQ,"army_room","menu_army",0xffe9cc8c,ClientSwarmCommands.ARMY,
                ()->minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY,this,null,null)));
        addDestination(2,column,cell,mainH,gap,CommandArt.ATLAS,"city_room","menu_atlas",0xff99d7dd,ClientSwarmCommands.ATLAS,
                ()->minecraft.setScreen(new FieldDeskScreen(ClientSwarmCommands.cityDesk(minecraft),this,null,null)));

        if(showSubBar){
            int subY=top+42+mainH+3;
            int subH=19;
            // Card 1 sub-bar: Tactical Direct & Grand Horde
            int c0=left+7;
            int half0=(cell-3)/2;
            addQuickSubButton(c0,subY,half0,subH,CommandDesk.txt("menu_sub_tactical"),0xfff48d82,0xec2e131b,true,
                    ()->openSwarmDirect(false));
            addQuickSubButton(c0+half0+3,subY,cell-half0-3,subH,CommandDesk.txt("menu_sub_horde"),0xfff48d82,0xec2e131b,true,
                    ()->openSwarmDirect(true));

            // Card 2 sub-bar: Unlocked (wearing officer) -> Army HQ + 3D RTS; Locked -> Preview Military Bestiary
            int c1=left+7+(cell+gap);
            boolean officer=minecraft!=null&&minecraft.player!=null&&com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player);
            boolean rtsOk=TacticalCameraController.canMilitaryRtsClient(minecraft);
            if(officer){
                int half1=(cell-3)/2;
                addQuickSubButton(c1,subY,half1,subH,CommandDesk.txt("menu_sub_hq"),0xffe9cc8c,0xe91a3026,true,
                        ()->minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.ARMY,this,null,null)));
                addQuickSubButton(c1+half1+3,subY,cell-half1-3,subH,CommandDesk.txt("menu_sub_rts"),0xff7ae8b8,0xe91a3026,rtsOk,
                        TacticalCameraController::enterMilitaryRts);
            }else{
                addQuickSubButton(c1,subY,cell,subH,CommandDesk.txt("menu_sub_preview_bestiary"),0xffd8be86,0xe2242322,true,
                        ()->minecraft.setScreen(new FieldBestiaryScreen(BestiaryCatalog.Faction.REGULAR_MILITARY,this)));
            }

            // Card 3 sub-bar: 3D Field Bestiary + Visual Settings
            int c2=left+7+2*(cell+gap);
            int half2=(cell-3)/2;
            addQuickSubButton(c2,subY,half2,subH,CommandDesk.txt("menu_sub_bestiary"),0xff99d7dd,0xe9162b35,true,
                    ()->minecraft.setScreen(new FieldBestiaryScreen(this)));
            addQuickSubButton(c2+half2+3,subY,cell-half2-3,subH,CommandDesk.txt("menu_sub_visual"),0xff99d7dd,0xe9162b35,true,
                    ()->minecraft.setScreen(new BattlefieldVisualSettingsScreen(this)));
        }

        addQuickSubButton(left+panelWidth-52,top+10,42,18,CommandDesk.txt("close_desk"),0xff9eb4c2,0xe61c2830,true,this::onClose);
        boolean crisisLocked=CrisisLaunchScreen.LAUNCH_EDITION_LOCKED;
        crisis=addQuickSubButton(left+7,top+panelHeight-24,panelWidth-14,18,
                CommandDesk.txt(crisisLocked?"crisis_launch_locked":"crisis_launch"),
                0xffe8856d,0xeb2c1a1d,!crisisLocked,
                ()->{if(!crisisLocked)minecraft.setScreen(new CrisisLaunchScreen(this));});
        crisis.setTooltip(Tooltip.create(CommandDesk.txt(crisisLocked?"crisis_launch_locked_tip":"crisis_launch_tip")));
    }

    private Button addQuickSubButton(int x,int y,int w,int h,Component msg,int accent,int bgTint,boolean enabled,Runnable action){
        var btn=new Button(x,y,w,h,msg,b->action.run(),fallback->fallback.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
                g.pose().pushPose();
                try{
                    g.pose().scale(boardScale,boardScale,1);
                    boolean hov=active&&isHoveredOrFocused();
                    int fill=!active?0xcc1a1b1e:hov?((bgTint&0x00ffffff)|0xf8000000):bgTint;
                    int border=!active?0x66565656:hov?accent:((accent&0x00ffffff)|0x88000000);
                    g.fill(x,y,x+w,y+h,fill);
                    g.renderOutline(x,y,w,h,border);
                    g.fill(x,y+h-2,x+w,y+h,active?accent:0xff555555);
                    String txt=getMessage().getString();
                    int avail=Math.max(8,w-6);
                    String fit=font.width(txt)<=avail?txt:font.plainSubstrByWidth(txt,Math.max(4,avail-font.width("…")))+"…";
                    g.drawCenteredString(font,fit,x+w/2,y+(h-font.lineHeight)/2+1,!active?0xff7f7b76:hov?0xffffffff:0xffe9e4dc);
                }finally{g.pose().popPose();}
            }
        };
        btn.active=enabled;
        place(btn,x,y,w,h);
        addRenderableWidget(btn);
        return btn;
    }

    private void addDestination(int index,boolean column,int w,int h,int gap,CommandArt icon,String title,String help,int accent,KeyMapping key,Runnable navigate){
        int x=left+7+(column?0:index*(w+gap)),y=top+42+(column?index*(h+3):0);
        var tile=new Button(x,y,w,h,CommandDesk.txt(title),b->navigate.run(),fallback->fallback.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
                g.pose().pushPose();
                try{g.pose().scale(boardScale,boardScale,1);drawTile(g);}
                finally{g.pose().popPose();}
            }
            private void drawTile(GuiGraphics g){
                int base=switch(icon){case PROTOTYPE->0xec37141f;case HQ->0xe91f382e;default->0xe91d3540;};
                active=icon!=CommandArt.HQ||(minecraft!=null&&minecraft.player!=null&&com.codex.blacklight.city.CommandAccess.wearingOfficer(minecraft.player));
                int ink=active?accent:0xffa09c91;
                int opacity=isHoveredOrFocused()&&active?0xf4:0xde;
                g.fill(x+2,y+2,x+w-2,y+h-2,active?(base&0x00ffffff)|(opacity<<24):0xd41c1b1f);
                g.fill(x+2,y+2,x+w-2,y+4,ink);
                g.fill(x+2,y+4,x+4,y+h-2,ink);
                int notch=Math.min(11,Math.min(w/5,h/4));
                g.hLine(x,x+notch,y,accent);g.vLine(x,y,y+notch,accent);
                g.hLine(x+w-notch,x+w-1,y,accent);g.vLine(x+w-1,y,y+notch,accent);
                g.hLine(x,x+notch,y+h-1,0xff766459);g.vLine(x,y+h-notch,y+h-1,0xff766459);
                g.hLine(x+w-notch,x+w-1,y+h-1,0xff766459);g.vLine(x+w-1,y+h-notch,y+h-1,0xff766459);
                boolean tight=!column&&w<176;
                int size=column?Math.min(32,h-10):tight?20:Math.min(32,h-24);
                int iconX=column?x+8:tight?x+6:x+9,iconY=column?y+(h-size)/2:y+8;
                icon.draw(g,iconX,iconY,size,ink);
                int textX=column?x+size+15:tight?x+size+10:x+size+16;
                int textY=y+(column?8:tight?10:13);
                String rawKey=key.isUnbound()?null:key.getTranslatedKeyMessage().getString();
                String cap=active&&rawKey!=null?("[".equals(rawKey)||"]".equals(rawKey)?"「"+rawKey+"」":"["+rawKey+"]"):null;
                int cw=cap==null?0:font.width(cap)+4;
                boolean showCap=cap!=null&&cw<w-28;
                int badgeReserve=showCap&&textY+2<y+18?cw+4:0;
                int room=Math.max(12,x+w-textX-(active?5:15)-badgeReserve);
                g.fill(textX,textY-3,textX+Math.min(room,18),textY-1,accent);
                CommandDesk.fitted(g,font,getMessage().getString(),textX,textY+2,room,0xfffff1df);
                String lock=active||minecraft==null||minecraft.player==null?"":com.codex.blacklight.city.CommandAccess.lockReason(minecraft.player);
                String desc=CommandDesk.txt(!active?lock:icon==CommandArt.ATLAS&&ClientSwarmCommands.cityDesk(minecraft)==SwarmReservePanel.Desk.MILITARY_CITY?"menu_staff_atlas":help).getString();
                int yy=column||tight?y+size+10:textY+18;
                int descX=column||tight?x+8:textX;
                int descW=column||tight?w-16:Math.max(20,x+w-descX-8);
                int descLines=0;
                for(var line:font.split(Component.literal(desc),descW)){
                    if(yy+font.lineHeight>y+h-8||descLines>=2)break;
                    g.drawString(font,line,descX,yy,active?0xffd4c6b9:0xff99908b,false);
                    yy+=font.lineHeight+1;
                    descLines++;
                }

                // Live Telemetry / Checklist Body (fills the previously empty lower void cleanly!)
                if(!column&&h>=96){
                    int divY=Math.max(yy+4,y+size+34);
                    if(divY+40<=y+h-6){
                        g.hLine(x+8,x+w-8,divY,(ink&0x00ffffff)|0x55000000);
                        drawCardTelemetry(g,icon,active,x+8,divY+5,w-16,y+h-8,accent);
                    }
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

    private void drawCardTelemetry(GuiGraphics g,CommandArt icon,boolean active,int x,int y,int w,int maxY,int accent){
        if(icon==CommandArt.PROTOTYPE){
            boolean proto=minecraft!=null&&minecraft.player!=null&&PrototypeModeSystem.isActive(minecraft.player);
            y=drawStatusPill(g,x,y,w,CommandDesk.txt(proto?"menu_proto_on":"menu_proto_off").getString(),
                    proto?0xff5ce8b0:0xffc2928e,proto?0xcc122b23:0xcc2d171c);
            SwarmStatePayload st=ClientSwarmCommands.lastState();
            if(st!=null){
                y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_swarm_units",st.ownedCount(),st.capacity()).getString(),0xfff0ded5);
                y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_swarm_tier",Math.max(1,st.tier())).getString(),0xfff4b98d);
            }else{
                y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_swarm_ready").getString(),0xffe6d2c9);
            }
            drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_swarm_hint").getString(),0xffbfa8a0);
            return;
        }
        if(icon==CommandArt.HQ){
            if(!active){
                String lock=minecraft==null||minecraft.player==null?"office_collect":com.codex.blacklight.city.CommandAccess.lockReason(minecraft.player);
                if("office_exposed".equals(lock)){
                    y=drawStatusPill(g,x,y,w,CommandDesk.txt("menu_officer_exposed").getString(),0xffff7d70,0xcc33171a);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_exposed_step1").getString(),0xfff0d0cc);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_exposed_step2").getString(),0xfff0d0cc);
                    drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_exposed_step3").getString(),0xffe6c596);
                }else if("office_change".equals(lock)){
                    y=drawStatusPill(g,x,y,w,CommandDesk.txt("menu_officer_ready_switch").getString(),0xff86e2c2,0xcc152c26);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_step_proto","✓").getString(),0xff7ae8b8);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_step_switch").getString(),0xffe9dcbe);
                    drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_army_rts_note").getString(),0xffb9dec8);
                }else{
                    boolean proto=minecraft!=null&&minecraft.player!=null&&PrototypeModeSystem.isActive(minecraft.player);
                    y=drawStatusPill(g,x,y,w,CommandDesk.txt("menu_officer_locked").getString(),0xffe9c27a,0xcc2a2419);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_step_proto",proto?"✓":"○").getString(),proto?0xff7ae8b8:0xffcbc3b8);
                    y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_step_find").getString(),0xffcbc3b8);
                    drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_step_consume").getString(),0xffcbc3b8);
                }
            }else{
                y=drawStatusPill(g,x,y,w,CommandDesk.txt("menu_officer_ok").getString(),0xff7ae8b8,0xcc122d24);
                y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_army_branches").getString(),0xfff0e6d2);
                y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_army_joint").getString(),0xffb9dec8);
                drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_army_rts_note").getString(),0xffe6cf96);
            }
            return;
        }
        // ATLAS / City Intel
        LogisticsMapOverlayPayload logi=(minecraft!=null&&minecraft.level!=null)
                ?ClientLogisticsOverlay.current(minecraft.level.dimension().location()):null;
        if(logi!=null){
            int outCount=0;
            if(logi.districtPower()!=null){
                for(byte s:logi.districtPower())if(s>0)outCount++;
            }
            String pLabel=outCount==0?CommandDesk.txt("menu_power_normal").getString()
                    :outCount>=10?CommandDesk.txt("menu_power_blackout").getString()
                    :CommandDesk.txt("menu_power_partial",outCount).getString();
            int pInk=outCount==0?0xff7ae8b8:outCount>=10?0xffff7d70:0xfff2c46d;
            int pBg=outCount==0?0xcc112b26:outCount>=10?0xcc331618:0xcc2d2515;
            y=drawStatusPill(g,x,y,w,pLabel,pInk,pBg);
            y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_city_logi",logi.nodes().size(),logi.shipments().size()).getString(),0xffd9eef2);
            y=drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_city_casualty",logi.totalCasevac(),logi.totalWrecks()).getString(),0xffc0dbe0);
            drawTelemetryRow(g,x,y,w,maxY,CommandDesk.txt("menu_city_hordes",logi.macroHordes().size()).getString(),0xfff0a3c0);
        }else{
            y=drawStatusPill(g,x,y,w,CommandDesk.txt("menu_power_wait").getString(),accent,0xcc12262e);
            for(var line:font.split(CommandDesk.txt("menu_city_wait_desc"),Math.max(24,w))){
                if(y+font.lineHeight>maxY)break;
                g.drawString(font,line,x,y,0xffb7cfd6,false);
                y+=font.lineHeight+2;
            }
        }
    }

    private int drawStatusPill(GuiGraphics g,int x,int y,int w,String text,int ink,int bg){
        g.fill(x,y,x+w,y+13,bg);
        g.fill(x,y,x+2,y+13,ink);
        CommandDesk.clipped(g,font,text,x+6,y+2,Math.max(12,w-8),ink);
        return y+17;
    }

    private int drawTelemetryRow(GuiGraphics g,int x,int y,int w,int maxY,String text,int ink){
        if(y+font.lineHeight>maxY)return y;
        CommandDesk.clipped(g,font,text,x+2,y,Math.max(12,w-4),ink);
        return y+font.lineHeight+4;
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
        g.hLine(left-3,left+18,top+panelHeight,0xff6f4447);g.vLine(left-3,top+panelHeight-18,top+panelHeight,0xff6f4447);
        g.hLine(left+panelWidth-18,left+panelWidth+2,top+panelHeight,0xff6f4447);g.vLine(left+panelWidth+2,top+panelHeight-18,top+panelHeight,0xff6f4447);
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
