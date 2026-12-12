package com.codex.blacklight.client;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.DisguiseTogglePayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.*;
import com.codex.blacklight.forge.PacketDistributor;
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
    public static void keys(RegisterKeyMappingsEvent e){e.register(SWITCH);e.register(ABILITY);}
    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent e){DisguiseControls.keys(e);}
    }
    public static void onIsolatedSwitchKey(int action) {
        if (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_RELEASE) {
            press(action == GLFW.GLFW_PRESS);
        }
    }

    @SubscribeEvent public static void key(InputEvent.Key e){
        if(SWITCH.matches(e.getKey(),e.getScanCode())
                && (e.getAction()==GLFW.GLFW_RELEASE
                    || (e.getAction()==GLFW.GLFW_PRESS && SWITCH.getKeyModifier().isActive(SWITCH.getKeyConflictContext()))))
            press(e.getAction()==GLFW.GLFW_PRESS);
    }
    @SubscribeEvent public static void mouse(InputEvent.MouseButton.Pre e){
        var sw=SWITCH.getKey();
        if(sw.getType()==InputConstants.Type.MOUSE&&sw.getValue()==e.getButton()
                &&(e.getAction()==GLFW.GLFW_RELEASE
                    ||(e.getAction()==GLFW.GLFW_PRESS&&SWITCH.getKeyModifier().isActive(SWITCH.getKeyConflictContext()))))
            press(e.getAction()==GLFW.GLFW_PRESS);
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent e){if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();if(mc.getWindow()==null)return;
        if(owner!=mc.player){owner=mc.player;down=physical();pending=false;heldTicks=0;}
        boolean jump=mc.player!=null && mc.level!=null && mc.screen==null && SkillBindings.down(mc.options.keyJump);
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
        while(ABILITY.consumeClick())if(valid()&&DisguiseSystem.active(mc.player)&&!MorphKeyRouter.claimsMapping(ABILITY))PacketDistributor.sendToServer(new com.codex.blacklight.network.SpeciesAbilityPayload());
    }
    private static boolean physical(){return SkillBindings.down(SWITCH);}
    private static boolean valid(){
        var mc=Minecraft.getInstance();
        return mc.player!=null&&mc.getConnection()!=null&&mc.screen==null&&mc.isWindowActive()
            &&mc.getCameraEntity()==mc.player&&com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player)
            &&!ModAttachments.getData(mc.player,ModAttachments.CONSUMING);
    }
    private static void press(boolean current){
        boolean pressed=current&&!down,released=!current&&down;down=current;
        var mc=Minecraft.getInstance();
        if(pressed && mc.player!=null && mc.getConnection()!=null && mc.screen==null && mc.isWindowActive()
                && com.codex.blacklight.combat.ConsumeVisual.carrying(ModAttachments.getData(mc.player,ModAttachments.GRAB_STAGE))){
            pending=false;heldTicks=0;
            PacketDistributor.sendToServer(new com.codex.blacklight.network.ClawActionPayload(com.codex.blacklight.network.ClawActionPayload.Action.IMPLANT_HELD));
            return;
        }
        if(pressed && valid() && mc.player.isShiftKeyDown() && hasStealthBioBombTarget(mc.player)){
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
    public static boolean hasStealthBioBombTarget(net.minecraft.world.entity.player.Player player) {
        if (player == null || player.level() == null || com.codex.blacklight.combat.ConsumeVisual.holding(ModAttachments.getData(player, ModAttachments.GRAB_STAGE))) return false;
        var state = ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if (!com.codex.blacklight.power.HellerWeaponRules.canUseBioBomb(state)) return false;
        double range = com.codex.blacklight.power.HellerWeaponRules.BIO_BOMB_STEALTH_RANGE;
        double maxSq = range * range;
        var eye = player.getEyePosition();
        var look = player.getLookAngle().normalize();
        for (var e : player.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, player.getBoundingBox().inflate(range + 0.5))) {
            if (e == player || !e.isAlive() || e.isSpectator()) continue;
            if (e instanceof net.minecraft.world.entity.player.Player other && !player.canHarmPlayer(other)) continue;
            var rel = e.getBoundingBox().getCenter().subtract(eye);
            double dSq = rel.lengthSqr();
            if (dSq <= maxSq && dSq > 1e-4 && rel.normalize().dot(look) >= 0.45 && player.hasLineOfSight(e)) return true;
        }
        return false;
    }

    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST) public static void hand(RenderHandEvent e){
        var p=Minecraft.getInstance().player;
        if(p!=null&&DisguiseSystem.active(p))e.setCanceled(true);
    }
    public static int activeEffectsBottom(net.minecraft.world.entity.player.Player player) {
        if (player == null) return 10;
        boolean hasBeneficial = false;
        boolean hasHarmful = false;
        for (var eff : player.getActiveEffects()) {
            if (!eff.showIcon()) continue;
            if (eff.getEffect().isBeneficial()) {
                hasBeneficial = true;
            } else {
                hasHarmful = true;
            }
        }
        if (hasHarmful) return 52;
        if (hasBeneficial) return 26;
        return 10;
    }

    public static int hudBottom(net.minecraft.world.entity.player.Player player) {
        int effectsBottom = activeEffectsBottom(player);
        if (player == null || !com.codex.blacklight.mode.PrototypeModeSystem.isActive(player)) {
            return effectsBottom;
        }
        var id = ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY);
        if (!id.valid()) return effectsBottom;
        int baseY = Math.max(12, effectsBottom + 2);
        boolean active = DisguiseSystem.active(player);
        boolean showsAbility = false;
        if (active) {
            var trait = com.codex.blacklight.disguise.SpeciesAbilities.trait(player);
            boolean skillAlreadyListed = id.profile().skills().stream()
                    .anyMatch(s -> s.kind() == com.codex.blacklight.disguise.CapturedSkill.SkillKind.SPECIES_TRAIT);
            showsAbility = trait != com.codex.blacklight.disguise.SpeciesTrait.NONE
                    && !skillAlreadyListed
                    && !MorphKeyRouter.claimsMapping(ABILITY);
        }
        return baseY + (showsAbility ? 24 : 11);
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post e){
        GoddessStruggleHud.render(e.getGuiGraphics());
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.options.hideGui||!com.codex.blacklight.mode.PrototypeModeSystem.isActive(mc.player))return;
        var id=ModAttachments.getData(mc.player,ModAttachments.DISGUISE_IDENTITY);if(!id.valid())return;
        int sw=e.getGuiGraphics().guiWidth();
        int baseY=Math.max(12,activeEffectsBottom(mc.player)+2);
        Component text=Component.translatable(DisguiseSystem.active(mc.player)?"hud.blacklight.disguise_active":"hud.blacklight.disguise_ready",
                id.displayName(),SWITCH.getTranslatedKeyMessage());
        String fittedText=BlacklightUi.fit(mc.font,text.getString(),Math.max(60,sw-20));
        int x=Math.max(10,sw-mc.font.width(fittedText)-10);
        e.getGuiGraphics().drawString(mc.font,fittedText,x,baseY,DisguiseSystem.active(mc.player)?0xFFCBD9C0:0xFFDCC9C6,true);
        int minLeft=x;
        int bottomY=baseY+11;
        if(DisguiseSystem.active(mc.player)){
            var trait=com.codex.blacklight.disguise.SpeciesAbilities.trait(mc.player);
            boolean skillAlreadyListed=id.profile().skills().stream()
                    .anyMatch(s->s.kind()==com.codex.blacklight.disguise.CapturedSkill.SkillKind.SPECIES_TRAIT);
            if(trait!=com.codex.blacklight.disguise.SpeciesTrait.NONE&&!skillAlreadyListed&&!MorphKeyRouter.claimsMapping(ABILITY)){
                long left=Math.max(0,ModAttachments.getData(mc.player,ModAttachments.SPECIES_READY_AT)-mc.level.getGameTime());
                Component ability=Component.translatable("hud.blacklight.species",Component.translatable("species.blacklight."+trait.id()),ABILITY.getTranslatedKeyMessage(),(left+19)/20);
                String fittedAbility=BlacklightUi.fit(mc.font,ability.getString(),Math.max(60,sw-20));
                int ax=Math.max(10,sw-mc.font.width(fittedAbility)-10);
                e.getGuiGraphics().drawString(mc.font,fittedAbility,ax,baseY+13,0xFFCEB5BA,true);
                minLeft=Math.min(minLeft,ax);
                bottomY=baseY+24;
            }
        }
        PrototypeHealthHud.reserve(minLeft-4,baseY-2,sw-6,bottomY+2);
    }
}
