package com.codex.blacklight.power;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.combat.ClawCombatState;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Selection is server-authoritative; unavailable and busy forms cannot be selected by packets. */
public final class PowerFormSystem {
    private static final PowerForm[] FORMS = {PowerForm.NONE, PowerForm.CLAWS, PowerForm.HAMMERFISTS, PowerForm.BLADE, PowerForm.WHIPFIST,PowerForm.MUSCLE_MASS,PowerForm.BACKSPINES,PowerForm.TENDRILS};
    private PowerFormSystem() {}
    public static boolean supported(PowerForm form) {
        if(form==PowerForm.BIOMASS||UtilityPowerSystem.supported(form))return true;
        for (var candidate : FORMS) if (form == candidate) return true;
        return false;
    }
    public static boolean select(ServerPlayer player, PowerForm form, boolean purchase) {
        return select(player,form,purchase,false);
    }
    public static boolean swapShield(ServerPlayer player) {
        return select(player,PowerForm.SHIELD,false,true);
    }
    private static boolean select(ServerPlayer player,PowerForm form,boolean purchase,boolean swap) {
        if(BiomassSystem.active(player)||com.codex.blacklight.city.HydraTransport.active(player)
                ||com.codex.blacklight.combat.GoddessStruggle.controlling(player))return false;
        if(ParasiteSystem.blocked(player,form))return false;
        if(form==PowerForm.BIOMASS)return BiomassSystem.begin(player,false);
        var state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
        var combat = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CLAW_COMBAT);
        if (!state.isInfected() || !state.isPrototypeMode() || com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.CONSUMING)
                || !supported(form)) return false;
        if(!player.isAlive() || player.isSpectator() || ModAttachments.getData(player,ModAttachments.GRAB_STAGE)!=0)return false;
        if (swap && (!state.hasUnlocked(PowerForm.SHIELD) || !state.hasCombatSkill(CombatSkill.HELLER_SHIELD_PARRY)))
            return false;
        boolean weapon=!UtilityPowerSystem.supported(form);
        // Selecting the current form is a no-op: it must not reset an attack or charge.
        if(weapon && state.getActivePower()==form)return true;
        if(weapon ? !com.codex.blacklight.combat.WeaponCombatSystem.canSwitchForm(player) || !combat.canSwitchWeapon(player.tickCount)
                : combat.action()!=ClawCombatState.Action.IDLE || !combat.canToggleTransform(player.tickCount))return false;
        // Validate the requested form before touching the current attack.
        if (form != PowerForm.NONE && !state.hasUnlocked(form) && !(purchase && state.buy(form))) {
            if(form==PowerForm.GAZE_VACUOLE){FieldNotes.record(player, Component.translatable("message.blacklight.gaze_source"));return false;}
            FieldNotes.record(player, Component.translatable("message.blacklight.form_locked", Component.translatable("power.blacklight." + form.id()), form.epCost()));
            return false;
        }
        if(weapon){
            com.codex.blacklight.combat.WeaponCombatSystem.prepareFormSwitch(player);
            ModAttachments.setData(player,ModAttachments.POWER_MORPH,PowerMorph.NONE);
        }
        boolean visible=UtilityPowerSystem.supported(form)
                ?(form==PowerForm.SHIELD||form==PowerForm.ARMOR)&&!UtilityPowerSystem.active(player,form)
                :form!=PowerForm.NONE;
        if(form==PowerForm.SOVEREIGN_WINGS)visible=true;
        if(visible)com.codex.blacklight.disguise.DisguiseSystem.visiblePower(player);
        if(swap) {
            var existing=ModAttachments.getData(player, ModAttachments.UTILITY_STATE);
            var next=existing.withGuard(existing.guard().swap());
            boolean raised=UtilityPowerSystem.active(player,PowerForm.SHIELD);
            ModAttachments.setData(player, ModAttachments.UTILITY_STATE,next);
            // Swapping while guarding changes only the shell. Re-raising is required for a new parry.
            if(!raised) UtilityPowerSystem.toggle(player,PowerForm.SHIELD);
            combat.markTransformToggled(player.tickCount);
            player.displayClientMessage(Component.translatable(ShieldGuard.dual(player)?
                    "hud.blacklight.guard_dual":"hud.blacklight.guard_single"),true);
            return true;
        }
        if(UtilityPowerSystem.supported(form))UtilityPowerSystem.toggle(player,form);
        else if (!state.activate(form)) return false;
        if(weapon)combat.markWeaponSwitched(player.tickCount);
        else combat.markTransformToggled(player.tickCount);
        if(weapon)playWeaponMorph(player,form,true);
        com.codex.blacklight.registry.ModAttachments.setData(player,ModAttachments.PLAYER_STATE, state);
        String message = UtilityPowerSystem.supported(form) && !UtilityPowerSystem.active(player, form)
                ? "message.blacklight.form_disabled" : "message.blacklight.form_selected";
        FieldNotes.record(player, Component.translatable(message, Component.translatable("power.blacklight." + form.id())));
        return true;
    }
    public static void playWeaponMorph(ServerPlayer player, PowerForm form, boolean deploying) {
        if(deploying && form==PowerForm.BACKSPINES)
            com.codex.blacklight.animation.PlayerActions.get().playVisual(player,"spines_scapula_deploy",0);
        com.codex.blacklight.registry.ModWeaponSounds.play(player,form,"morph",player.position(),.7F,1F);
    }
    public static void cycle(ServerPlayer player) {
        var state = com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE); int index = 0;
        for (int i = 0; i < FORMS.length; i++) if (FORMS[i] == state.getActivePower()) index = i;
        for (int i = 1; i <= FORMS.length; i++) {
            var next = FORMS[(index + i) % FORMS.length];
            if (next == PowerForm.NONE || state.hasUnlocked(next)) { select(player, next, false); return; }
        }
    }
}
