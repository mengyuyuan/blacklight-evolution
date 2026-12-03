package com.codex.blacklight.client;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.DisguiseTogglePayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class DisguiseControls {
    // Tap to disguise; hold to choose a power. Uses the remapped binding everywhere.
    public static final KeyMapping SWITCH=new KeyMapping("key.blacklight.disguise",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_X,"key.categories.blacklight");
    public static final KeyMapping ABILITY=new KeyMapping("key.blacklight.species_ability",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_Y,"key.categories.blacklight");
    private static net.minecraft.client.player.LocalPlayer owner;
    private static boolean down,pending;
    private static int heldTicks;
    private static boolean jumpHeld;
    private DisguiseControls(){}
    @EventBusSubscriber(modid="blacklight", bus=EventBusSubscriber.Bus.MOD, value=Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent e){e.register(SWITCH);e.register(ABILITY);}
    }
    @SubscribeEvent public static void key(InputEvent.Key e){
        if(TacticalCameraController.ownsLiveInput())return;
        if(SWITCH.matches(e.getKey(),e.getScanCode())&&(e.getAction()==GLFW.GLFW_PRESS||e.getAction()==GLFW.GLFW_RELEASE))
            press(e.getAction()==GLFW.GLFW_PRESS);
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();if(mc.getWindow()==null)return;
        if(owner!=mc.player){owner=mc.player;down=physical();pending=false;heldTicks=0;}
        if(TacticalCameraController.ownsLiveInput()){pending=false;heldTicks=0;while(SWITCH.consumeClick()){}while(ABILITY.consumeClick()){}return;}
        boolean jump=mc.player!=null && mc.screen==null && SkillBindings.down(mc.options.keyJump);
        if(jump && !jumpHeld){
            var bosses=mc.level.getEntitiesOfClass(com.codex.blacklight.entity.EncounterMob.class,mc.player.getBoundingBox().inflate(46),
                b->b.spider.live() && b.spider.actions.move()==com.codex.blacklight.combat.SpiderActions.Move.SWALLOW && b.spiderData().getInt("ActionId")==mc.player.getId() && b.spiderData().getBoolean("Gripped"));
            if(!bosses.isEmpty())PacketDistributor.sendToServer(new com.codex.blacklight.network.ClawActionPayload(com.codex.blacklight.network.ClawActionPayload.Action.SPIDER_ESCAPE));
        }
        jumpHeld=jump;
        press(physical());
        if(pending){
            if(!valid()){pending=false;heldTicks=0;}
            else if(down&&++heldTicks>=7){pending=false;mc.setScreen(new com.codex.blacklight.client.screen.MorphWheelScreen(SWITCH));}
        }
        while(SWITCH.consumeClick()){}
        while(ABILITY.consumeClick())if(valid()&&DisguiseSystem.active(mc.player))PacketDistributor.sendToServer(new com.codex.blacklight.network.SpeciesAbilityPayload());
    }
    private static boolean physical(){return SkillBindings.down(SWITCH);}
    private static boolean valid(){
        var mc=Minecraft.getInstance();
        return mc.player!=null&&mc.getConnection()!=null&&mc.screen==null&&mc.isWindowActive()&&!TacticalCameraController.ownsLiveInput()
            &&mc.getCameraEntity()==mc.player&&com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)
            &&!mc.player.getData(ModAttachments.CONSUMING)
            &&!net.minecraft.client.gui.screens.Screen.hasControlDown();
    }
    private static void press(boolean current){
        boolean pressed=current&&!down,released=!current&&down;down=current;
        var mc=Minecraft.getInstance();
        if(pressed && mc.player!=null && mc.getConnection()!=null && mc.screen==null && mc.isWindowActive() && !TacticalCameraController.ownsLiveInput()
                && com.codex.blacklight.combat.ConsumeVisual.carrying(mc.player.getData(ModAttachments.GRAB_STAGE))){
            pending=false;heldTicks=0;
            PacketDistributor.sendToServer(new com.codex.blacklight.network.ClawActionPayload(com.codex.blacklight.network.ClawActionPayload.Action.IMPLANT_HELD));
            return;
        }
        if(pressed&&valid()){pending=true;heldTicks=0;}
        if(released){
            if(pending&&valid())PacketDistributor.sendToServer(new DisguiseTogglePayload());
            pending=false;heldTicks=0;
        }
    }
    @SubscribeEvent public static void hand(RenderHandEvent e){
        var p=Minecraft.getInstance().player;
        if(p!=null&&DisguiseSystem.active(p))e.setCanceled(true);
    }
    @SubscribeEvent public static void hud(RenderGuiEvent.Post e){
        GoddessStruggleHud.render(e.getGuiGraphics());
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.screen!=null||mc.options.hideGui||TacticalCameraController.ownsLiveInput()||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player))return;
        var id=mc.player.getData(ModAttachments.DISGUISE_IDENTITY);if(!id.valid())return;
        Component text=Component.translatable(DisguiseSystem.active(mc.player)?"hud.blacklight.disguise_active":"hud.blacklight.disguise_ready",
                id.entityType().getDescription(),SWITCH.getTranslatedKeyMessage());
        int x=Math.max(10,e.getGuiGraphics().guiWidth()-mc.font.width(text)-10);
        e.getGuiGraphics().drawString(mc.font,text,x,12,DisguiseSystem.active(mc.player)?0xFFCBD9C0:0xFFDCC9C6,true);
        if(DisguiseSystem.active(mc.player)){
            var trait=com.codex.blacklight.disguise.SpeciesAbilities.trait(mc.player);
            if(trait!=com.codex.blacklight.disguise.SpeciesTrait.NONE){
                long left=Math.max(0,mc.player.getData(ModAttachments.SPECIES_READY_AT)-mc.level.getGameTime());
                Component ability=Component.translatable("hud.blacklight.species",Component.translatable("species.blacklight."+trait.id()),ABILITY.getTranslatedKeyMessage(),(left+19)/20);
                e.getGuiGraphics().drawString(mc.font,ability,Math.max(10,e.getGuiGraphics().guiWidth()-mc.font.width(ability)-10),25,0xFFCEB5BA,true);
            }
        }
    }
}
