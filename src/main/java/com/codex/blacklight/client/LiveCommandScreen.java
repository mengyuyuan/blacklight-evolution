package com.codex.blacklight.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Maps, world projection, tooltips and native mouse hits all use the same reading scale. */
abstract class LiveCommandScreen extends Screen {
    LiveCommandScreen(Component title){super(title);}

    private void fit(Minecraft mc){
        var window=mc.getWindow();
        int originalScale=window.calculateScale(mc.options.guiScale().get(),mc.isEnforceUnicode());
        int readable=Math.min(window.getWidth()/640,window.getHeight()/360);
        window.setGuiScale(Math.max(originalScale,readable));
    }
    @Override public void added(){
        super.added();
        fit(Minecraft.getInstance());
    }
    @Override public void resize(Minecraft mc,int width,int height){
        // resizeDisplay has just reapplied the player's current vanilla scale.
        fit(mc);
        super.resize(mc,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight());
    }
    @Override public void removed(){
        var mc=Minecraft.getInstance();var window=mc.getWindow();
        window.setGuiScale(window.calculateScale(mc.options.guiScale().get(),mc.isEnforceUnicode()));
        super.removed();
    }
}
