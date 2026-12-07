package com.codex.blacklight.power;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;

@EventBusSubscriber(modid="blacklight")
public final class AdaptivePassiveSystem {
    private AdaptivePassiveSystem() {}
    public static AdaptivePassiveState state(Player p) { return ModAttachments.getData(p, ModAttachments.ADAPTIVE_PASSIVES); }
    public static boolean active(Player p, int flag) {
        if (IndependentPassives.owns(p, flag)) return false;
        var powers = com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        var skill=flag==AdaptivePassiveState.ADAPTATION?CombatSkill.ADAPTATION:CombatSkill.TISSUE_REGENERATION;
        return powers.isInfected()&&powers.isPrototypeMode()&&powers.hasCombatSkill(skill)&&EvolutionProgression.mayActivate(p,skill);
    }
    public static boolean percentBased(Player p) {
        return active(p, AdaptivePassiveState.ADAPTATION) && com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).hasCombatSkill(CombatSkill.ADAPTATION_PERCENT)
                &&EvolutionProgression.mayActivate(p,CombatSkill.ADAPTATION_PERCENT);
    }
    public static boolean percentRegeneration(Player p) {
        return active(p,AdaptivePassiveState.REGENERATION)
                &&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).hasCombatSkill(CombatSkill.TISSUE_REGENERATION_PERCENT)
                &&EvolutionProgression.mayActivate(p,CombatSkill.TISSUE_REGENERATION_PERCENT);
    }
    private static void publish(ServerPlayer p, AdaptivePassiveState data) {
        if (data.equals(state(p))) return;
        ModAttachments.setData(p, ModAttachments.ADAPTIVE_PASSIVES, data);
    }
    public static boolean grant(ServerPlayer p, int flag) {
        return IndependentPassives.grant(p, flag);
    }
    /** Called exactly once after armor, scale conversion, absorption and critical reserve, before HP loss. */
    public static float finalDamage(LivingEntity entity, DamageSource source, float damage) {
        if (!(entity instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                || !Float.isFinite(damage) || damage <= 0 || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return damage;
        boolean adaptive = active(p, AdaptivePassiveState.ADAPTATION), regen = active(p, AdaptivePassiveState.REGENERATION);
        if (!adaptive && !regen) return IndependentPassives.damage(p, source, damage);
        var before = state(p);
        float reduced = adaptive&&!com.codex.blacklight.combat.DevastatorDamage.isTrueDamage(source) ? (float)(damage * AdaptivePassiveRules.remainingFraction(before.adaptation(),
                p.getHealth(), p.getMaxHealth(), percentBased(p))) : damage;
        // A potion may own Adaptation while the native skill owns regeneration.
        // Both regeneration paths must use damage after the owning Adaptation pass.
        float actual=IndependentPassives.damage(p,source,reduced);
        int layers = adaptive ? AdaptivePassiveRules.adaptationAfterHit(before.adaptation(), actual, damage - (double)actual) : before.adaptation();
        int tissue = regen ? AdaptivePassiveRules.regenerationAfterHit(before.regeneration(), actual) : before.regeneration();
        long next = before.nextHealAt();
        if (regen && tissue > 0 && (before.regeneration() == 0 || next == 0)) next = p.level().getGameTime() + 20;
        publish(p, new AdaptivePassiveState(before.permanentMask(), layers, tissue, next));
        return actual;
    }
    private static void refreshEffects(ServerPlayer p) {
        if (active(p, AdaptivePassiveState.ADAPTATION)) {
            int tier=percentBased(p)?1:0;var effect=p.getEffect(ModEffects.ADAPTATION.get());
            if (effect==null||effect.getAmplifier()!=tier||effect.showIcon()) {
                p.removeEffect(ModEffects.ADAPTATION.get());
                p.addEffect(new MobEffectInstance(ModEffects.ADAPTATION.get(), -1, tier, false, false, false));
            }
        } else p.removeEffect(ModEffects.ADAPTATION.get());
        if (active(p, AdaptivePassiveState.REGENERATION)) {
            int tier=percentRegeneration(p)?1:0;var effect=p.getEffect(ModEffects.TISSUE_REGENERATION.get());
            if (effect==null||effect.getAmplifier()!=tier||effect.showIcon()) {
                p.removeEffect(ModEffects.TISSUE_REGENERATION.get());
                p.addEffect(new MobEffectInstance(ModEffects.TISSUE_REGENERATION.get(), -1, tier, false, false, false));
            }
        } else p.removeEffect(ModEffects.TISSUE_REGENERATION.get());
    }
    @SubscribeEvent public static void tick(PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !ModAttachments.available(event.player)) return;
        if (!(event.player instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()) return;
        var legacy = state(p);
        if (IndependentPassives.migrate(p, legacy))
            publish(p, new AdaptivePassiveState(0, legacy.adaptation(), legacy.regeneration(), legacy.nextHealAt()));
        if (p.tickCount % 5 == 0) refreshEffects(p);
        var before = state(p);
        if (!active(p, AdaptivePassiveState.REGENERATION) || before.regeneration() <= 0) return;
        long now = p.level().getGameTime();
        // No offline catch-up burst; tolerate clocks changed by world transfer / restoring a save.
        if (before.nextHealAt() == 0 || before.nextHealAt() > now + 20) {
            publish(p, new AdaptivePassiveState(before.permanentMask(), before.adaptation(), before.regeneration(), now + 20)); return;
        }
        if (now < before.nextHealAt()) return;
        int count = before.regeneration();
        // Reserve this pulse before callbacks can reenter the tick/damage path.
        publish(p, new AdaptivePassiveState(before.permanentMask(), before.adaptation(), count, now + 20));
        float previousHealth=p.getHealth();
        float amount=AdaptivePassiveRules.healing(count,previousHealth,p.getMaxHealth(),percentRegeneration(p));
        // CombatScale's heal listener converts units once. Do not turn 20 HP into 100 HP in Prototype mode.
        if(amount>0)p.heal(amount / CombatScale.units(p));
        var latest=state(p);
        // Preserve layers/flags gained in a synchronous heal callback rather than
        // overwriting the entire attachment with the pre-heal snapshot.
        publish(p,new AdaptivePassiveState(latest.permanentMask(),latest.adaptation(),
                AdaptivePassiveRules.regenerationAfterPulse(latest.regeneration(),Math.max(0,p.getHealth()-previousHealth)),latest.nextHealAt()));
    }
}
