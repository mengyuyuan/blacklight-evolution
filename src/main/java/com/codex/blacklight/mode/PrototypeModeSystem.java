package com.codex.blacklight.mode;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.combat.ClawCombatSystem;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.animation.PlayerActions;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.power.PowerFormSystem;
import com.codex.blacklight.power.ParasiteSystem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;

/** Server authority for switching the player between vanilla and Prototype rules. */
public final class PrototypeModeSystem {
    private static final java.util.Map<ServerPlayer, Long> LAST_MODE_TOGGLE = new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerPlayer, Long> LAST_MODE_RESYNC = new java.util.WeakHashMap<>();

    private PrototypeModeSystem() {
    }

    public static void handle(ServerPlayer player, boolean enabled) {
        if(com.codex.blacklight.power.BiomassSystem.active(player)
                ||com.codex.blacklight.combat.GoddessStruggle.controlling(player)
                ||com.codex.blacklight.city.HydraTransport.active(player))return;
        long now=player.level().getGameTime();
        BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        if (!state.isInfected()) {
            FieldNotes.record(player, Component.translatable(
                    "message.blacklight.prototype_mode_requires_infection"));
            return;
        }
        if (!enabled) DisguiseSystem.endForModeExit(player);
        if (state.isPrototypeMode() == enabled) {
            // A client still displaying the old disguise can repeat its exit request.
            if (!enabled) {
                Long lastResync=LAST_MODE_RESYNC.get(player);
                if(lastResync==null||now-lastResync>=20){
                    LAST_MODE_RESYNC.put(player,now);
                    ModAttachments.syncData(player, ModAttachments.DISGUISE_MORPH);
                    ModAttachments.syncData(player, ModAttachments.PLAYER_STATE);
                }
            }
            return;
        }
        Long lastToggle=LAST_MODE_TOGGLE.get(player);
        if(lastToggle!=null&&now-lastToggle<10)return;
        LAST_MODE_TOGGLE.put(player,now);

        com.codex.blacklight.combat.WeaponCombatSystem.cancel(player);
        PowerForm previous=state.getActivePower();
        state.setPrototypeMode(enabled);
        if(enabled && !ParasiteSystem.allows(player,state.getActivePower()))state.activate(PowerForm.CLAWS);
        com.codex.blacklight.registry.ModAttachments.setData(player, ModAttachments.PLAYER_STATE, state);
        com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.MOVEMENT_STATE).resetForModeToggle();
        player.stopUsingItem();
        if (enabled) {
            player.closeContainer();
        } else {
            var velocity = player.getDeltaMovement();
            var horizontal = velocity.multiply(1.0D, 0.0D, 1.0D);
            if (horizontal.length() > 0.35D) horizontal = horizontal.normalize().scale(0.35D);
            player.setDeltaMovement(horizontal.x, velocity.y, horizontal.z);
            player.hurtMarked = true;
        }
        synchronizeMode(player, enabled);
        PowerForm weapon=enabled ? state.getActivePower() : previous;
        if(weapon==PowerForm.CLAWS)ClawCombatSystem.playPrototypeTransition(player, enabled);
        else {
            ModAttachments.getData(player,ModAttachments.CLAW_COMBAT).reset();
            if(weapon!=PowerForm.NONE)PowerFormSystem.playWeaponMorph(player,weapon,enabled);
        }
        FieldNotes.record(player, Component.translatable(enabled
                ? "message.blacklight.prototype_mode_enabled"
                : "message.blacklight.prototype_mode_disabled"));
    }

    public static boolean isActive(net.minecraft.world.entity.player.Player player) {
        if (player == null || !player.isAlive() || !ModAttachments.available(player)) return false;
        BlacklightState state = com.codex.blacklight.registry.ModAttachments.peekData(player, ModAttachments.PLAYER_STATE);
        return state.isInfected() && state.isPrototypeMode();
    }

    /** Keeps the presentation engine aligned so B is the only authoritative mode switch. */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent event) {
        if (!com.codex.blacklight.registry.ModAttachments.available(event.player)) { return; }
        if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;
        if (!(event.player instanceof ServerPlayer player)) return;
        BlacklightState state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        synchronizeMode(player, state.isInfected() && state.isPrototypeMode());
    }

    private static void synchronizeMode(ServerPlayer player, boolean prototypeMode) {
        PlayerActions.get().synchronizeMode(player, prototypeMode);
        updateBenefits(player, prototypeMode && player.isAlive() && !player.isSpectator());
    }

    // Server-side ownership only. Use vanilla effects on the wire, with no particle cloud.
    // A finite duration also bounds the lifetime if a save is recovered after a crash.
    private static final class ModeBenefit extends MobEffectInstance {
        ModeBenefit(MobEffect effect) {
            super(effect, 600, 0, true, false, true);
        }
    }

    private static void updateBenefits(ServerPlayer player, boolean enabled) {
        maintain(player, MobEffects.NIGHT_VISION, enabled);
        maintain(player, MobEffects.DIG_SPEED, enabled);
    }

    private static void maintain(ServerPlayer player, MobEffect effect, boolean enabled) {
        var current = player.getEffect(effect);
        if (!enabled) {
            if (current instanceof ModeBenefit) player.removeEffect(effect);
        } else if (current == null || (current instanceof ModeBenefit && current.getDuration() <= 240)) {
            // Renew before the last 200 ticks, when vanilla night vision starts flashing.
            player.addEffect(new ModeBenefit(effect));
        }
    }

    // Vanilla merges into the existing object. Yield before that merge so even a
    // shorter beacon or potion effect keeps its own duration when the mode ends.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void yieldToExternalEffect(MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getResult() == net.minecraftforge.eventbus.api.Event.Result.DENY) return;
        var incoming = event.getEffectInstance();
        if (incoming instanceof ModeBenefit) return;
        var effect = incoming.getEffect();
        if (player.getEffect(effect) instanceof ModeBenefit) player.removeEffect(effect);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) updateBenefits(player, false);
    }
}
