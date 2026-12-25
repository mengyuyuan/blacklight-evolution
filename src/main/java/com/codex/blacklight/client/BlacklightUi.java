package com.codex.blacklight.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Shared surfaces and information hierarchy for Blacklight's in-game menus and HUD. */
public final class BlacklightUi {
    public static final int INK=0xFF101116, PANEL=0xFF1D2026, LINE=0xFF41424A;
    public static final int TEXT=0xFFF0ECE5, MUTED=0xFFB6B0AF, RED=0xFFF16D61, GOLD=0xFFE8BF84;
    private BlacklightUi() {}

    public static void emblem(GuiGraphics g, com.codex.blacklight.power.PowerForm form, int x, int y, int size) {
        SkillArt.draw(g, form.id(), x, y, size, true);
    }

    public static void backdrop(GuiGraphics g,int w,int h) {
        g.fillGradient(0,0,w,h,0xFF1E1A20,0xFF0D0D12);
        g.fillGradient(0,0,w,37,0xFF311C25,0xFF18161E);
        MenuSkin.ribbon(g,0,0,Math.min(490,w),35,.84F);
        g.fill(0,35,w,36,0xFF72414B);
        g.fill(0,35,Math.min(w/5,96),36,RED);
        g.fill(0,36,w,38,0xFF090A0E);
    }
    public static void panel(GuiGraphics g,int x,int y,int right,int bottom) {
        if (x>=right || y>=bottom) return;
        g.fillGradient(x,y,right,bottom,0xFA24242B,0xFC15151C);
        g.fill(x,y,right,y+1,LINE);
        g.fill(x,bottom-1,right,bottom,0xFF101016);
    }
    public static void hud(GuiGraphics g,int x,int y,int right,int bottom,int accent) {
        PrototypeHealthHud.reserve(x,y,right,bottom);
        g.fillGradient(x,y,right,bottom,0xDE23242A,0xD2101116);
        g.fill(x,y,x+2,bottom,accent);
    }
    public static void title(GuiGraphics g,Font f,Component title,int x,int y) {
        MenuSkin.seal(g,x-2,y-7,23,0);
        g.drawString(f,title,x+25,y,TEXT,false);
    }
    public static String fit(Font f,String text,int width) {
        if(f.width(text)<=width)return text;
        String dots="…";
        return width<f.width(dots)?"":f.plainSubstrByWidth(text,width-f.width(dots))+dots;
    }
    public static void wheelHint(GuiGraphics g,Font f,Component hint,int cx,int y,int maxWidth) {
        var lines=f.split(hint,maxWidth);
        int width=0;
        for(var line:lines)width=Math.max(width,f.width(line));
        g.fill(cx-width/2-6,y-3,cx+(width+1)/2+6,y+lines.size()*10+1,0xE61C1A20);
        int edge = Math.max(8, width / 5);
        g.fill(cx-edge,y-3,cx+edge,y-2,RED);
        for(var line:lines){g.drawCenteredString(f,line,cx,y,TEXT);y+=10;}
    }
    public static void slider(GuiGraphics g,Font font,Component label,int x,int y,int w,int h,double value,boolean active,boolean focus) {
        MenuSkin.plate(g,x,y,w,h,focus?MenuSkin.SELECTED:MenuSkin.INACTIVE);
        g.fill(x,y,x+w,y+1,focus?0xFFBC776D:LINE);
        if(focus)g.fill(x,y,x+2,y+h,RED);
        g.fill(x+3,y+h-4,x+w-3,y+h-2,LINE);
        int end=x+3+(int)Math.round((w-6)*value);
        g.fill(x+3,y+h-4,end,y+h-2,RED);
        if (w >= 90) for(int i=1;i<10;i++){
            int tick=x+3+(w-6)*i/10;
            g.fill(tick,y+h-4,tick+1,y+h-2,0xAA12131C);
        }
        g.fill(Math.min(x+w-5,end),y+h-5,Math.min(x+w-5,end)+2,y+h-1,TEXT);
        g.drawCenteredString(font,fit(font,label.getString(),w-10),x+w/2,y+(h-font.lineHeight)/2-1,active?TEXT:MUTED);
    }
}
