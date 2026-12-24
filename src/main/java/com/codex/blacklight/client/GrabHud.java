package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.BioBombSystem;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderGuiEvent;

/** Keep the two available decisions visible for as long as a target is held. */
@EventBusSubscriber(modid=BlacklightNeoMod.MOD_ID,value=Dist.CLIENT)
public final class GrabHud {
    private GrabHud() {}
    private static void drawHint(net.minecraft.client.gui.GuiGraphics g,Minecraft mc,Component label,int x,int y,int color) {
        int width=mc.font.width(label);
        int available=Math.max(1,Math.min(x,mc.getWindow().getGuiScaledWidth()-x)*2-14);
        float scale=width>available?(float)available/width:1F;
        int half=(Math.min(width,available)+1)/2;
        PrototypeHealthHud.reserve(x-half-5,y-2,x+half+5,y+mc.font.lineHeight+2);
        g.fill(x-half-5,y-2,x+half+5,y+mc.font.lineHeight+2,0xB0120F15);
        if(scale==1F)g.drawCenteredString(mc.font,label,x,y,color);
        else {
            g.pose().pushPose();
            g.pose().translate(x,y,0);
            g.pose().scale(scale,scale,1);
            g.drawCenteredString(mc.font,label,0,0,color);
            g.pose().popPose();
        }
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.options.hideGui)return;
        var slime=com.codex.blacklight.power.BiomassSystem.state(mc.player);
        if(slime.active()){
            int x=mc.getWindow().getGuiScaledWidth()/2,y=mc.getWindow().getGuiScaledHeight()-110;
            var g=event.getGuiGraphics();float integrity=com.codex.blacklight.power.BiomassEvolution.integrity(mc.player);
            float amount=slime.phase()==com.codex.blacklight.power.BiomassState.ABSORBING?slime.progress(mc.level.getGameTime(),com.codex.blacklight.power.ConsumeProgression.absorbTicks(mc.player)):integrity;
            PrototypeHealthHud.reserve(x-50,y+12,x+50,y+16);
            g.fill(x-50,y+12,x+50,y+16,0xDF29252A);g.fill(x-50,y+12,x-50+(int)(100*amount),y+16,0xffa53142);
            int life=com.codex.blacklight.power.BiomassEvolution.lifetime(mc.player);
            drawHint(g,mc,Component.translatable(life<0?"hud.blacklight.slime_stable":"hud.blacklight.slime_decay",Math.max(0,(life-slime.age()+19)/20)),x,y+20,0xffc6b4b8);
            return;
        }
        var selected=ClientTerrainGrab.preview();
        if(!selected.isEmpty()){drawHint(event.getGuiGraphics(),mc,Component.translatable("hud.blacklight.terrain_select",selected.size()),mc.getWindow().getGuiScaledWidth()/2,mc.getWindow().getGuiScaledHeight()/2+42,0xffe5ddd7);}
        int stage=com.codex.blacklight.registry.ModAttachments.getData(mc.player,ModAttachments.GRAB_STAGE);
        if(stage!=ConsumeVisual.CAPTURE && !ConsumeVisual.holding(stage)){
            if(mc.player.isShiftKeyDown() && stage == ConsumeVisual.NONE){
                int x=mc.getWindow().getGuiScaledWidth()/2,y=mc.getWindow().getGuiScaledHeight()/2+42;
                int cooldown=BioBombSystem.remainingTicks(mc.player);
                if(cooldown>0)drawHint(event.getGuiGraphics(),mc,cooldownText(cooldown),x,y,0xFFFFB347);
                else if(DisguiseControls.hasStealthBioBombTarget(mc.player))
                    drawHint(event.getGuiGraphics(),mc,Component.translatable("hud.blacklight.bio_bomb_stealth_hint",SkillBindings.label("key.blacklight.disguise"),SkillBindings.label("key.sneak")),x,y,0xFFFF6B5E);
            }
            return;
        }
        var block=com.codex.blacklight.combat.BlockThrowSystem.held(mc.player);
        if(block!=null){
            int tier=com.codex.blacklight.combat.BlockThrowSystem.level(mc.player),charge=block.chargeTicks();
            int x=mc.getWindow().getGuiScaledWidth()/2,y=mc.getWindow().getGuiScaledHeight()/2+42;
            var g=event.getGuiGraphics();
            int cy=mc.getWindow().getGuiScaledHeight()/2;g.fill(x-4,cy,x+5,cy+1,0xffe5ddd7);g.fill(x,cy-4,x+1,cy+5,0xffe5ddd7);
            drawHint(g,mc,Component.translatable("hud.blacklight.block_throw",tier,charge*100/com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS),x,y,0xffe5ddd7);
            PrototypeHealthHud.reserve(x-45,y+12,x+45,y+16);
            g.fill(x-45,y+12,x+45,y+16,0xDF29252A);
            g.fill(x-45,y+12,x-45+90*charge/com.codex.blacklight.combat.BlockThrowTuning.MAX_CHARGE_TICKS,y+16,0xffc52c36);
            String mode=com.codex.blacklight.client.SkillBindings.down(mc.options.keyShift)?"manual":block.aimTarget()>=0?"locked":"aim";
            drawHint(g,mc,Component.translatable("hud.blacklight.throw_style",Component.translatable("hud.blacklight.throw_"+(block.twoHanded()?"two":"one")),Component.translatable("hud.blacklight.throw_"+mode)),x,y+20,0xffe5ddd7);
            return;
        }
        long chargeAt=com.codex.blacklight.registry.ModAttachments.getData(mc.player,ModAttachments.GRAB_THROW_CHARGE);
        if(chargeAt>=0&&(ConsumeVisual.carrying(stage)||stage==ConsumeVisual.CAPTURE)){
            int max=com.codex.blacklight.combat.ConsumeSystem.THROW_CHARGE_TICKS;
            int charge=(int)Math.max(0,Math.min(max,mc.level.getGameTime()-chargeAt));
            int x=mc.getWindow().getGuiScaledWidth()/2,y=mc.getWindow().getGuiScaledHeight()/2+42;var g=event.getGuiGraphics();
            drawHint(g,mc,Component.translatable("hud.blacklight.grab_throw_charge",charge*100/max),x,y,0xffe5ddd7);
            g.fill(x-45,y+12,x+45,y+16,0xDF29252A);
            g.fill(x-45,y+12,x-45+90*charge/max,y+16,charge>=max?0xffff5a4a:0xffc52c36);
            var locked=ClientTargetLock.entityTarget();
            int limit=com.codex.blacklight.combat.BodyThrowMotion.RANGE;
            if (locked!=null && ClientTargetLock.displayDistanceSquared(locked)<=limit*limit) {
                int distance=(int)Math.round(mc.player.getEyePosition().distanceTo(ClientTargetLock.focusPoint(locked)));
                drawHint(g,mc,Component.translatable("hud.blacklight.body_throw_lock",locked.getDisplayName(),distance),x,y+20,0xff9bebb6);
            }else{
                drawHint(g,mc,Component.translatable("hud.blacklight.body_throw_sight",SkillBindings.label("key.blacklight.target_lock")),x,y+20,0xffe5ddd7);
            }
            return;
        }
        if(ConsumeVisual.carrying(stage)){
            int x=mc.getWindow().getGuiScaledWidth()/2,y=mc.getWindow().getGuiScaledHeight()/2+40;
            var g=event.getGuiGraphics();
            drawHint(g,mc,Component.translatable("hud.blacklight.grab_carry_controls",SkillBindings.label("key.blacklight.grab"),SkillBindings.label("key.attack"),SkillBindings.label("key.use")),x,y,0xFFF2ECE6);
            var carried=carriedTarget(mc);
            if(carried==null)return;
            int cooldown=BioBombSystem.remainingTicks(mc.player);
            if(ModAttachments.peekData(carried, ModAttachments.BIO_BOMB_HOST, 0L)!=0L){
                drawHint(g,mc,Component.translatable("hud.blacklight.bio_bomb_armed_hint",SkillBindings.label("key.blacklight.grab"),SkillBindings.label("key.attack")),x,y+16,0xFFFFB347);
            }else if(cooldown>0){
                drawHint(g,mc,cooldownText(cooldown),x,y+16,0xFFFFB347);
            }else if(BioBombSystem.canImplant(mc.player,carried)){
                drawHint(g,mc,Component.translatable("hud.blacklight.bio_bomb_hint",SkillBindings.label("key.blacklight.disguise")),x,y+16,0xFFFF6B5E);
            }
        }
    }
    private static Component cooldownText(int ticks) {
        return Component.translatable("hud.blacklight.bio_bomb_cooldown",(ticks+19)/20);
    }
    private static net.minecraft.world.entity.LivingEntity carriedTarget(Minecraft mc) {
        int selfId = mc.player.getId();
        for (var e : mc.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, mc.player.getBoundingBox().inflate(5.0))) {
            var vis = com.codex.blacklight.registry.ModAttachments.peekData(e, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
            if (vis.consumerId() == selfId && ConsumeVisual.carrying(vis.stage())) return e;
        }
        return null;
    }
}
