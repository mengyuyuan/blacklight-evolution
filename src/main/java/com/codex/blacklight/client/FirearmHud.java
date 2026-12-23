package com.codex.blacklight.client;

import com.codex.blacklight.firearms.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;

/** Compact, inventory-derived gun status. No repeated firing messages across the viewport. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class FirearmHud {
    private FirearmHud(){}
    @SubscribeEvent public static void render(RenderGuiEvent.Post e){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.options.hideGui||mc.screen!=null||mc.player.isPassenger())return;
        var stack=mc.player.getMainHandItem();if(!(stack.getItem() instanceof FirearmItem))stack=mc.player.getOffhandItem();
        if(!(stack.getItem() instanceof FirearmItem gun))return;
        var ammo=FirearmItem.state(stack,0);long started=FirearmReloadSystem.started(stack),now=mc.level.getGameTime();
        boolean loading=started>=0&&now<ammo.readyAt();
        var label=loading?Component.translatable("hud.blacklight.firearm_reloading"):stack.getHoverName();
        var ammoLine=Component.literal(ammo.magazine()+" / "+gun.definition().capacity()+"  ·  "+gun.reserveAmmo(mc.player));
        var reach=Component.literal((int)gun.definition().range()+" m");
        int maxWidth=Math.min(148,mc.getWindow().getGuiScaledWidth()-20);
        int width=Math.min(maxWidth,Math.max(88,Math.max(mc.font.width(label),mc.font.width(ammoLine)+mc.font.width(reach)+11)));
        int x=mc.getWindow().getGuiScaledWidth()-width-9,y=mc.getWindow().getGuiScaledHeight()-79;
        var g=e.getGuiGraphics();
        BlacklightUi.hud(g,x-5,y-4,x+width+4,y+(loading?27:23),BlacklightUi.GOLD);
        g.drawString(mc.font,ammoLine,x,y,ammo.magazine()==0?0xFFFFAA77:0xFFE8EDD9,false);
        if(width>=mc.font.width(ammoLine)+mc.font.width(reach)+5)
            g.drawString(mc.font,reach,x+width-mc.font.width(reach),y,0xFFEAC17F,false);
        g.drawString(mc.font,mc.font.plainSubstrByWidth(label.getString(),width),x,y+11,0xFFB9C7CF,false);
        if(loading){g.fill(x,y+22,x+width,y+24,0xFF333A42);g.fill(x,y+22,x+(int)(width*com.codex.blacklight.forge.WingMath.clamp((now-started)/(double)gun.definition().reloadTicks(),0,1)),y+24,0xFFFFBD70);}
    }
}
