package com.codex.blacklight.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Map surrounds and command tree. Layout coordinates are Minecraft GUI pixels. */
final class CommandDesk {
    static final int GRAPHITE=0xff182427,PANEL=0xff223237,LINE=0xff476365,INK=0xfff2f0e6,
            MUTED=0xffa4bcba,PAPER=0xffdedbc5,INK_ON_PAPER=0xff283c3c,AMBER=0xfff0b55d,JADE=0xff75c8b4;
    private CommandDesk(){}
    static Component txt(String key,Object... args){return Component.translatable("desk.blacklight."+key,args);}
    static void clipped(GuiGraphics g,Font f,String s,int x,int y,int width,int color){
        if(width<3)return;g.drawString(f,f.width(s)>width?f.plainSubstrByWidth(s,Math.max(0,width-f.width("…")))+"…":s,x,y,color,false);
    }
    static void fitted(GuiGraphics g,Font f,String s,int x,int y,int width,int color){
        if(width<3)return;
        int sw=f.width(s);
        if(sw<=width){g.drawString(f,s,x,y,color,false);return;}
        if(sw<=width*1.4f){
            float sc=(float)width/sw;
            float dy=(f.lineHeight*(1f-sc))*0.5f;
            g.pose().pushPose();
            g.pose().translate(x,y+dy,0);
            g.pose().scale(sc,sc,1f);
            g.drawString(f,s,0,0,color,false);
            g.pose().popPose();
            return;
        }
        clipped(g,f,s,x,y,width,color);
    }
    static void shell(GuiGraphics g,Font f,int x,int y,int w,int h,int sidebar,SwarmReservePanel.Desk desk,com.codex.blacklight.network.CityFrontView board,ServiceStyle service){
        int right=x+w-10-sidebar;
        boolean army=desk==SwarmReservePanel.Desk.ARMY,hive=desk==SwarmReservePanel.Desk.HIVE;
        boolean municipal=desk==SwarmReservePanel.Desk.MILITARY_CITY;
        boolean prototype=desk==SwarmReservePanel.Desk.CITY&&board.theater().atlas().lens()==com.codex.blacklight.network.CensusAtlas.Lens.PROTOTYPE;
        boolean red=hive||prototype,staff=army||municipal;
        int dark=staff?0xdf111b18:red?0xe3150b12:0xdd10191f,band=staff?0xf02a3b32:red?0xec401522:0xe91d3b47;
        int accent=staff?0xffffc879:red?0xffff705e:0xff85e3e8;
        if(service!=null){band=service.ink;accent=service.accent;}
        g.fill(x+3,y+3,x+w-3,y+h-3,dark);
        g.fill(x+3,y+3,x+w-3,y+29,band);
        g.fill(x+3,y+3,x+w-3,y+5,accent);
        g.fill(x+3,y+5,x+5,y+h-4,accent);
        g.fill(x+5,y+h-5,x+w-4,y+h-3,0xff20282a);
        int notch=Math.min(18,Math.min(w/6,h/4));
        g.hLine(x,x+notch,y,accent);g.vLine(x,y,y+notch,accent);
        g.hLine(x+w-notch,x+w-1,y,accent);g.vLine(x+w-1,y,y+notch,accent);
        g.hLine(x,x+notch,y+h-1,0xff58615c);g.vLine(x,y+h-notch,y+h-1,0xff58615c);
        g.hLine(x+w-notch,x+w-1,y+h-1,0xff58615c);g.vLine(x+w-1,y+h-notch,y+h-1,0xff58615c);
        var emblem=army?CommandArt.HQ:red?CommandArt.PROTOTYPE:CommandArt.ATLAS;
        if(service!=null)service.badge(g,x+10,y+4,24);else emblem.draw(g,x+9,y+4,23,accent);
        String heading=txt(army?"army_room":hive?"horde_board":municipal?"military_city":
                prototype?"prototype_city":"personal_city").getString();
        if(municipal)heading+=" · "+txt(board.theater().atlas().lens()==com.codex.blacklight.network.CensusAtlas.Lens.WATCH?"watch":"army").getString();
        if(service!=null)heading=txt("org_"+service.key).getString()+"   /   "+heading;
        clipped(g,f,heading,x+39,y+10,w-120,INK);
        if(w>=420){
            int hx=x+48+f.width(heading);g.vLine(hx,y+8,y+23,accent);
            var total=army?txt("station_count",board.theater().posts().size()):hive?txt("operation_count",board.forces().size()):txt("survey_count",board.theater().atlas().cells().size());
            clipped(g,f,total.getString(),hx+8,y+11,x+w-hx-84,MUTED);
        }
        if(sidebar<=0){
            g.fill(x+7,y+37,x+w-7,y+h-26,staff?0xcc1b2a24:red?0xcc33161e:0xcc1a3039);
        }else{
            g.fill(x+7,y+37,right-5,y+h-26,staff?0xcc1b2a24:red?0xcc33161e:0xcc1a3039);
            g.fill(right-2,y+37,x+w-7,y+h-26,service!=null?service.ink:staff?0xef1b2a25:red?0xef321620:0xef192f38);
            g.fill(right-5,y+37,right-2,y+h-26,accent);
            g.fill(right+4,y+40,right+6,y+50,accent);
            g.fill(right+4,y+58,right+6,y+63,0xffe8c07a);
        }
        int locatorX=x+10,locatorY=y+h-14;
        g.fill(locatorX,locatorY,locatorX+12,locatorY+2,accent);
        g.fill(locatorX+5,locatorY-2,locatorX+7,locatorY+4,accent);
    }
    static void meter(GuiGraphics g,int x,int y,int w,int hp,int max,int ink){
        g.fill(x,y,x+w,y+4,0xff4a4241);
        if(max>0&&hp>0)g.fill(x,y,x+Math.max(1,Math.min(w,(int)((long)w*hp/max))),y+4,ink);
        for(int i=1;i<8;i++){int at=x+w*i/8;g.vLine(at,y,y+3,0xff282b29);}
    }
    static void title(GuiGraphics g,Font f,int x,int y,int w,Component title,int tint){
        title(g,f,x,y,w,title,tint,8);
    }
    static void title(GuiGraphics g,Font f,int x,int y,int w,Component title,int tint,int sideInset){
        g.fill(x,y,x+w,y+19,0xff30474a);g.fill(x,y+18,x+w,y+19,LINE);
        int inset=Math.max(4,Math.min(sideInset,Math.max(4,(w-16)/2)));
        fitted(g,f,title.getString(),x+inset,y+5,Math.max(3,w-inset*2),tint);
    }
}
