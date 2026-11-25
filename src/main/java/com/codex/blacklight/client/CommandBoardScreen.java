package com.codex.blacklight.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Draw the board in reading units; vanilla widgets keep their real mouse and focus rectangles. */
abstract class CommandBoardScreen extends Screen {
    protected float boardScale;
    protected int boardWidth,boardHeight;

    CommandBoardScreen(Component title){super(title);}

    static float readingScale(int width,int height,double guiScale){
        // Whole framebuffer pixels per font pixel, respecting an already larger vanilla GUI.
        int target=(int)Math.floor(Math.min(width*guiScale/640,height*guiScale/360));
        return (float)Math.max(1,target/guiScale);
    }
    @Override protected final void init(){
        boardScale=readingScale(width,height,minecraft.getWindow().getGuiScale());
        boardWidth=(int)(width/boardScale);boardHeight=(int)(height/boardScale);
        initBoard();
    }
    protected abstract void initBoard();
    protected abstract void drawBoard(GuiGraphics g);
    protected final void place(Button b,int x,int y,int w,int h){
        int l=Math.round(x*boardScale),t=Math.round(y*boardScale);
        b.setPosition(l,t);
        b.setSize(Math.round((x+w)*boardScale)-l,Math.round((y+h)*boardScale)-t);
        SwarmHudVisuals.readingScale(b,boardScale);
    }
    @Override public final void render(GuiGraphics g,int mx,int my,float partial){
        g.pose().pushPose();
        try{g.pose().scale(boardScale,boardScale,1);drawBoard(g);}
        finally{g.pose().popPose();}
        super.render(g,mx,my,partial);
    }
}
