package com.codex.blacklight.client;

import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** One editable row per actual inventory type; the server rechecks the complete draft atomically. */
final class MusterScreen extends LiveCommandScreen {
    private static final String[] IDS={"common_infected","blacklight_stalker","blacklight_spitter","spine_beast","blacklight_brute","lurker","choir_arbiter"};
    private final Screen parent;private final UUID post;private final EditBox[] counts=new EditBox[7];private int x,y;
    MusterScreen(Screen parent,UUID post){super(Component.translatable("desk.blacklight.draft"));this.parent=parent;this.post=post;}
    protected void init(){x=width/2-115;y=Math.max(2,(height-190)/2);
        for(int i=0;i<7;i++){
            String v=counts[i]==null?"0":counts[i].getValue();var label=Component.translatable("entity.blacklight."+IDS[i]);
            var box=counts[i]=new EditBox(font,x+133,y+23+19*i,77,16,label);box.setMaxLength(7);box.setFilter(s->s.matches("[0-9]{0,7}"));box.setValue(v);addRenderableWidget(box);
        }
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.translatable("desk.blacklight.draft_send"),b->{
            var cmd=new StringBuilder("blacklightcity crisis muster ").append(post);for(var input:counts)cmd.append(' ').append(input.getValue().isEmpty()?"0":input.getValue());
            minecraft.player.connection.sendCommand(cmd.toString());onClose();
        }).bounds(x+103,y+160,108,18).build());
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.translatable("gui.back"),b->onClose()).bounds(x+13,y+160,80,18).build());
    }
    public void onClose(){minecraft.setScreen(parent);}
    public boolean isPauseScreen(){return false;}
    public void render(GuiGraphics g,int mx,int my,float dt){g.fill(x,y,x+230,y+185,0xff291d26);
        g.drawString(font,title,x+12,y+7,0xffffd9cd,false);
        for(int i=0;i<7;i++)g.drawString(font,Component.translatable("entity.blacklight."+IDS[i]),x+13,y+26+i*19,0xffebccc3,false);
        super.render(g,mx,my,dt);}
}
