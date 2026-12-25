package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Menu controls retain vanilla focus, narration, click and keyboard handling. */
final class TutorialButton extends Button {
    private final MenuMotion motion = new MenuMotion();

    @Override public void onPress() {
        motion.acknowledge();
        super.onPress();
    }

    TutorialButton(Builder builder){super(builder);}
    TutorialButton(int x,int y,int width,int height,Component label,OnPress action){super(x,y,width,height,label,action,DEFAULT_NARRATION);}
    @Override protected void renderWidget(GuiGraphics g,int mouseX,int mouseY,float partial){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight();
        boolean hover=active&&isHoveredOrFocused();
        motion.frame(hover);
        MenuSkin.button(g, x, y, w, h, active, hover, isFocused(), motion);
        renderScrollingString(g,Minecraft.getInstance().font,2,active?0xFFF0E8DF:0xFFAAA8A5);
    }
}
