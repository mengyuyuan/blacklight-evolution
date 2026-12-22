package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.tuning.MercerAppearance;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class JacketScreen extends Screen {
    private final Screen parent;
    private final com.codex.blacklight.client.tuning.JacketPreference initial=MercerAppearance.preference();
    private int choice=initial.outfit(),motion;
    private boolean share=initial.share(),others=initial.showOthers(),failed;
    private float angle=198;
    private Button shareButton,poseButton;
    public JacketScreen(Screen parent){super(text(""));this.parent=parent;}
    private static Component text(String key){return Component.translatable("setting.blacklight.outfit"+key);}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}

    private boolean gearCoversOutfit(net.minecraft.client.player.AbstractClientPlayer player,float partial) {
        int cut=com.codex.blacklight.client.tuning.JacketPreference.jacketCut(choice);
        if(cut==0)return false;
        var armor=com.codex.blacklight.client.model.BlockArmorModel.get();
        var chest=player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        if((!chest.isEmpty() && !chest.is(net.minecraft.world.item.Items.ELYTRA))
                ||armor.covers(player,"torso",partial))return true;
        if(cut==1 && (!player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty()
                ||armor.regionGrowth(player,"head",partial)>.12F))return true;
        return (choice==4 || choice==5) && (
                !player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS).isEmpty()
                ||!player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty()
                ||armor.covers(player,"left_leg",partial)||armor.covers(player,"right_leg",partial));
    }
    private Component shareLabel(){return text(choice!=1&&choice!=2?".local":share?".public":".private");}
    private void select(int value){
        choice=value;
        shareButton.active=choice==1||choice==2;
        shareButton.setMessage(shareLabel());
    }
    private static final java.util.List<Integer> OUTFITS=java.util.List.of(0,4,5,1,2);
    private static int row(int choice){return Math.max(0,OUTFITS.indexOf(choice));}
    @Override protected void init(){
        int x=width/2+3,y=height/2-70;
        for(int index:OUTFITS){
            var button=Button.builder(MercerAppearance.option(index),b->select(index))
                    .bounds(x,y+20*row(index),132,19).build();
            addRenderableWidget(button);
        }
        shareButton=addRenderableWidget(Button.builder(shareLabel(),b->{share=!share;select(choice);}).bounds(x,y+104,132,15).build());
        select(choice);
        addRenderableWidget(Button.builder(text(others?".others.on":".others.off"),b->{
            others=!others;b.setMessage(text(others?".others.on":".others.off"));
        }).bounds(x,y+120,132,15).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->{
            if(MercerAppearance.save(new com.codex.blacklight.client.tuning.JacketPreference(choice,share,others)))onClose();
            else failed=true;
        }).bounds(x,y+137,65,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),b->onClose()).bounds(x+67,y+137,65,20).build());
        addRenderableWidget(Button.builder(Component.literal("‹"),b->angle-=35).bounds(x-140,y+137,24,20).build());
        addRenderableWidget(Button.builder(Component.literal("›"),b->angle+=35).bounds(x-35,y+137,24,20).build());
        poseButton=addRenderableWidget(Button.builder(text(".pose"+motion),b->{
            motion=(motion+1)%3;b.setMessage(text(".pose"+motion));
        }).bounds(x-114,y+137,77,20).build());
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        int cx=width/2,cy=height/2;
        g.fill(0,0,width,height,0x9702040a);
        g.fill(cx-146,cy-99,cx+144,cy+98,0xf512151e);
        g.fill(cx-145,cy-98,cx+143,cy-96,0xffc4424f);
        g.fill(cx-137,cy-70,cx-8,cy+59,0xff1e2530);
        g.drawString(font,title,cx-136,cy-87,0xfff1e9df);
        var selected=MercerAppearance.option(choice);
        g.drawString(font,selected,cx+133-font.width(selected),cy-87,0xffe09a86);
        g.fill(cx-1,cy-69+row(choice)*20,cx+1,cy-52+row(choice)*20,0xffff6557);
        var player=minecraft.player;
        var state=player==null?null:com.codex.blacklight.registry.ModAttachments.peekData(player,
                com.codex.blacklight.registry.ModAttachments.PLAYER_STATE,null);
        String notice=null;
        if(player==null || com.codex.blacklight.disguise.DisguiseSystem.active(player)
                ||com.codex.blacklight.disguise.DisguiseSystem.morphing(player)
                ||com.codex.blacklight.power.BiomassSystem.active(player))notice=".human";
        else if(!player.isAlive()||player.isInvisible()||player.isSpectator())notice=".invisible";
        else if(MercerAppearance.external(player))notice=".external";
        else if(state==null||!state.isPrototypeMode())notice=".mode";
        else if(state.isDisguised())notice=".human";
        else if(com.codex.blacklight.client.renderer.StandalonePlayerRendering.rendererFor(player)==null)notice=".not_ready";
        else if(com.codex.blacklight.client.tuning.JacketPreference.jacketCut(choice)!=0&&!MercerAppearance.fabricAvailable())notice=".missing";
        poseButton.active=notice==null;
        if(notice==null){
            boolean nativePreview;
            var dispatcher=minecraft.getEntityRenderDispatcher();
            var pose=g.pose();g.flush();pose.pushPose();
            g.enableScissor(cx-137,cy-70,cx-8,cy+59);
            try{
                pose.translate(cx-72,cy+31,80);
                pose.scale(49,49,-49);
                pose.mulPose(Axis.ZP.rotationDegrees(180));
                pose.mulPose(Axis.YP.rotationDegrees(com.codex.blacklight.client.animation.BlacklightRenderPose.facing(player,partial)+angle));
                Lighting.setupForEntityInInventory();
                dispatcher.setRenderShadow(false);
                MercerAppearance.preview(choice,motion,(player.tickCount+partial)/20F);
                dispatcher.render(player,0,0,0,player.getYRot(),partial,pose,g.bufferSource(),15728880);
                g.flush();
                nativePreview=MercerAppearance.nativePreview();
            }finally{
                MercerAppearance.preview(-1);
                dispatcher.setRenderShadow(true);
                Lighting.setupFor3DItems();
                pose.popPose();
                g.disableScissor();
            }
            // Replacement renderers can write depth in front of normal GUI text.
            boolean replaced=choice!=0 && !nativePreview;
            if(replaced || gearCoversOutfit(player,partial)){
                pose.pushPose();
                try{
                    pose.translate(0,0,300);
                    g.fill(cx-137,cy+(replaced?32:45),cx-8,cy+59,0xf510131c);
                    if(replaced){
                        boolean ysm=net.neoforged.fml.ModList.get().isLoaded("yes_steve_model");
                        g.drawCenteredString(font,text(".replaced"),cx-72,cy+36,0xffffd391);
                        g.drawCenteredString(font,text(ysm?".ysm_hint":".native_hint"),cx-72,cy+48,0xfff1e9df);
                    }else g.drawCenteredString(font,text(".covered"),cx-72,cy+48,0xffffd391);
                }finally{
                    pose.popPose();
                }
            }
        }else g.drawWordWrap(font,text(notice),cx-131,cy-15,116,0xffc9c4be);
        if(failed)g.drawCenteredString(font,text(".failed"),cx,cy+101,0xffff6666);
        super.render(g,mx,my,partial);
    }
}
