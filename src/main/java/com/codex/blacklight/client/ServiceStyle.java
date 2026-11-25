package com.codex.blacklight.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Branch colors always accompany a unique badge and a written name. */
enum ServiceStyle {
    ARMY("army",0xff293b31,0xffdce2d2,0xffb9c8ae,0xffe0be79),
    NAVY("navy",0xff123449,0xffdde9ec,0xffacc4cf,0xff84ddda),
    AIR("air",0xff203955,0xffe2eaf0,0xffb8cadb,0xffedb98a),
    MARINES("marines",0xff513c32,0xffeae1cf,0xffd2bc9a,0xfff5bc86),
    WATCH("watch",0xff322d3d,0xffe0dce3,0xffbfb2c7,0xfff5a782);

    private static final ResourceLocation MARKS=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/branch_insignia.png");
    final String key;
    final int ink,paper,panel,accent;
    ServiceStyle(String key,int ink,int paper,int panel,int accent){this.key=key;this.ink=ink;this.paper=paper;this.panel=panel;this.accent=accent;}
    void badge(GuiGraphics g,int x,int y,int size){
        g.setColor((accent>>16&255)/255f,(accent>>8&255)/255f,(accent&255)/255f,1);
        g.blit(MARKS,x,y,size,size,ordinal()*32f,0f,32,32,160,32);g.setColor(1,1,1,1);
    }
    void heading(GuiGraphics g,Font f,int x,int y,int width,String title,String subtitle){
        g.fill(x,y,x+width,y+34,ink);badge(g,x+6,y+3,28);
        CommandDesk.clipped(g,f,title,x+40,y+6,width-48,0xfffaf7ed);
        CommandDesk.clipped(g,f,subtitle,x+40,y+20,width-48,accent);
    }
}
