package com.codex.blacklight.client;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.SoldierFilePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;

public final class SoldierFileScreen extends Screen {
    private final SoldierFilePayload file;
    private SoldierFileScreen(SoldierFilePayload file){super(text("title"));this.file=file;}
    private static Component text(String key,Object... args){return Component.translatable("file.blacklight."+key,args);}
    public static void open(SoldierFilePayload file){
        var mc=Minecraft.getInstance();
        if(mc.player!=null&&mc.level!=null&&mc.level.getEntity(file.entity()) instanceof MilitarySoldier s
                &&s.getUUID().equals(file.subject())&&s.distanceToSqr(mc.player)<64)mc.setScreen(new SoldierFileScreen(file));
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override protected void init(){
        var close=SwarmHudVisuals.button(Component.translatable("gui.back"),b->onClose(),"");
        int w=Math.min(352,width-12);close.setX((width+w)/2-41);close.setY((height-190)/2+4);close.setWidth(37);close.setHeight(16);addRenderableWidget(close);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        if(minecraft.level==null||!(minecraft.level.getEntity(file.entity()) instanceof MilitarySoldier s)
                ||!s.getUUID().equals(file.subject())||!s.isAlive()||s.distanceToSqr(minecraft.player)>100){onClose();return;}
        int w=Math.min(352,width-12),x=(width-w)/2,y=(height-190)/2,cut=x+Math.min(98,w/3),right=x+w-8;
        g.fill(x,y,x+w,y+190,CommandDesk.GRAPHITE);g.fill(x,y,x+w,y+23,CommandDesk.PANEL);
        g.fill(x+5,y+5,x+8,y+18,CommandDesk.AMBER);g.drawString(font,getTitle(),x+13,y+8,CommandDesk.INK,false);
        g.fill(x+5,y+27,cut-4,y+155,0xff35474a);
        InventoryScreen.renderEntityInInventoryFollowsMouse(g,x+6,y+27,cut-5,y+151,41,.05F,mx,my,s);
        var origin=s instanceof com.codex.blacklight.entity.BlackwatchSoldier bw?text("watch_uniform"+bw.uniform()):Component.translatable(s.faction().labelKey());
        CommandDesk.clipped(g,font,origin.getString(),x+9,y+161,cut-x-14,CommandDesk.JADE);
        CommandDesk.clipped(g,font,"#"+file.subject().toString().substring(0,8),x+9,y+174,cut-x-12,CommandDesk.MUTED);
        int xx=cut+5,ww=right-xx;
        g.fill(xx,y+27,right,y+48,CommandDesk.PAPER);
        var title=Component.translatable(s.rank().labelKey()).append("  /  ").append(Component.translatable("role.blacklight."+s.commandRole().id()));
        CommandDesk.clipped(g,font,title.getString(),xx+5,y+34,ww-8,CommandDesk.INK_ON_PAPER);
        bar(g,xx,y+57,ww,"training",file.training(),CommandDesk.JADE);
        bar(g,xx,y+75,ww,"composure",file.composure(),CommandDesk.JADE);
        bar(g,xx,y+93,ww,"pressure",file.pressure(),file.shaken()?0xffee857a:CommandDesk.AMBER);
        g.hLine(xx,right,y+111,CommandDesk.LINE);
        CommandDesk.clipped(g,font,text("action",text(file.decision())).getString(),xx,y+119,ww,CommandDesk.INK);
        CommandDesk.clipped(g,font,text("intel"+file.intel(),Math.ceilDiv(file.age(),20)).getString(),xx,y+132,ww,CommandDesk.MUTED);
        CommandDesk.clipped(g,font,text("ammunition",file.rounds(),file.reserve(),text(file.reload()?"loading":"carried")).getString(),xx,y+145,ww,CommandDesk.INK);
        CommandDesk.clipped(g,font,text("condition",Math.round(s.getHealth()),Math.round(s.getMaxHealth()),file.companions()).getString(),xx,y+158,ww,CommandDesk.MUTED);
        CommandDesk.clipped(g,font,text(file.shaken()?"shaken":"steady").getString(),xx,y+174,ww,file.shaken()?0xffee857a:CommandDesk.JADE);
        super.render(g,mx,my,partial);
    }
    private void bar(GuiGraphics g,int x,int y,int width,String key,int n,int color){
        g.drawString(font,text(key),x,y,CommandDesk.MUTED,false);int start=x+Math.min(65,width/3),end=x+width-22;
        g.fill(start,y+3,end,y+6,CommandDesk.LINE);g.fill(start,y+3,start+(end-start)*n/100,y+6,color);
        g.drawString(font,Integer.toString(n),end+4,y,color,false);
    }
}
