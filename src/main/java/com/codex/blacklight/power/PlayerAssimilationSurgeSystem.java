package com.codex.blacklight.power;

import com.codex.blacklight.BlacklightNeoMod;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import com.codex.blacklight.combat.MultiplayerRules;
import com.codex.blacklight.config.MultiplayerConfig;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

/** Grants EP stealing and time-limited combat/mobility surge when consuming another player. */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID)
public final class PlayerAssimilationSurgeSystem {
    private static final ResourceLocation SURGE_DAMAGE_ID = new ResourceLocation("blacklight", "pvp_surge_damage");
    private static final ResourceLocation SURGE_SPEED_ID = new ResourceLocation("blacklight", "pvp_surge_speed");
    private static final ResourceLocation SURGE_HEALTH_ID = new ResourceLocation("blacklight", "pvp_surge_health");
    private static final ResourceLocation SURGE_ARMOR_ID = new ResourceLocation("blacklight", "pvp_surge_armor");
    private record Pair(UUID consumer, UUID victim) {}
    private static final Map<Pair, Long> PAIR_REWARD_COOLDOWN_UNTIL = new ConcurrentHashMap<>();
    private static long nextPrune;

    /** The victim must be debited before death/clone hooks. A reservation can finish only once. */
    public static final class PendingConsume {
        private final Pair pair;
        private final int stolenEp, victimLostEp;
        private final boolean onCooldown;
        private boolean finished;

        private PendingConsume(Pair pair, int credit, int debit, boolean cooling) {
            this.pair = pair;
            stolenEp = credit;
            victimLostEp = debit;
            onCooldown = cooling;
        }
        public int stolenEp() { return stolenEp; }
        public int victimLostEp() { return victimLostEp; }
        public boolean onCooldown() { return onCooldown; }

        private boolean claim(Pair expected) {
            if (finished || !pair.equals(expected)) return false;
            finished = true;
            return true;
        }
    }
    public record PvpConsumeOutcome(int stolenEp, int victimLostEp, int biomass, float healing,
                                    int tier, int durationTicks, boolean sameTargetCooldown) {
        public int grantedEp() { return stolenEp - victimLostEp; }
    }

    private PlayerAssimilationSurgeSystem() {}

    public static PendingConsume preDeductVictimEp(ServerPlayer consumer, ServerPlayer victim) {
        long now = consumer.level().getGameTime();
        Pair pairKey = new Pair(consumer.getUUID(), victim.getUUID());
        if (now >= nextPrune) {
            PAIR_REWARD_COOLDOWN_UNTIL.values().removeIf(until -> until <= now);
            nextPrune = now + 1200;
        }
        Long until = PAIR_REWARD_COOLDOWN_UNTIL.get(pairKey);
        boolean onCooldown = MultiplayerConfig.pvpConsumeSameTargetCooldownTicks() > 0 && until != null && now < until;

        BlacklightState victimState = ModAttachments.getData(victim, ModAttachments.PLAYER_STATE);
        int victimEp = victimState.getEvolutionPoints();
        int gainedEp = MultiplayerRules.computeStolenEp(
                victimEp,
                onCooldown,
                MultiplayerConfig.pvpConsumeEpStealFraction(),
                MultiplayerConfig.pvpConsumeEpMin(),
                MultiplayerConfig.pvpConsumeEpMax(),
                MultiplayerConfig.pvpConsumeEpDuringCooldown());
        var plan = MultiplayerRules.planTransfer(gainedEp, ModAttachments.getData(consumer, ModAttachments.PLAYER_STATE).getEvolutionPoints(),
                victimEp, MultiplayerConfig.pvpConsumeVictimLosesEp());
        int victimLost = 0;
        if (plan.debit() > 0) {
            victimLost = victimState.spendEvolutionPoints(plan.debit());
            if (victimLost > 0) {
                ModAttachments.setData(victim, ModAttachments.PLAYER_STATE, victimState);
                ModAttachments.syncData(victim, ModAttachments.PLAYER_STATE);
            }
        }
        return new PendingConsume(pairKey, plan.credit(), victimLost, onCooldown);
    }

    public static void cancelPlayerConsume(ServerPlayer consumer, ServerPlayer victim, PendingConsume pending) {
        if (pending != null && pending.claim(new Pair(consumer.getUUID(), victim.getUUID())))
            refundVictimEp(victim, pending.victimLostEp());
    }

    public static void refundVictimEp(ServerPlayer victim, int amount) {
        if (victim == null || amount <= 0 || !ModAttachments.available(victim)) return;
        BlacklightState victimState = ModAttachments.getData(victim, ModAttachments.PLAYER_STATE);
        victimState.addEvolutionPoints(amount);
        ModAttachments.setData(victim, ModAttachments.PLAYER_STATE, victimState);
        ModAttachments.syncData(victim, ModAttachments.PLAYER_STATE);
    }

    public static PvpConsumeOutcome settlePlayerConsume(ServerPlayer consumer, ServerPlayer victim) {
        return settlePlayerConsume(consumer, victim, preDeductVictimEp(consumer, victim));
    }

    public static PvpConsumeOutcome settlePlayerConsume(ServerPlayer consumer, ServerPlayer victim, PendingConsume pending) {
        long now = consumer.level().getGameTime();
        Pair pairKey = new Pair(consumer.getUUID(), victim.getUUID());
        if (pending == null) {
            pending = preDeductVictimEp(consumer, victim);
        }
        if (!pending.claim(pairKey)) return new PvpConsumeOutcome(0, 0, 0, 0, 0, 0, pending.onCooldown());
        boolean onCooldown = pending.onCooldown();
        BlacklightState consumerState = ModAttachments.getData(consumer, ModAttachments.PLAYER_STATE);
        // Death callbacks may have added EP to the consumer after the reservation.
        var plan = MultiplayerRules.planTransfer(pending.stolenEp(), consumerState.getEvolutionPoints(),
                pending.victimLostEp(), true);
        int gainedEp = plan.credit();
        int victimLost = plan.debit();
        refundVictimEp(victim, pending.victimLostEp() - victimLost);
        int cooldownTicks = MultiplayerConfig.pvpConsumeSameTargetCooldownTicks();
        if (!onCooldown && cooldownTicks > 0) {
            PAIR_REWARD_COOLDOWN_UNTIL.put(pairKey, now + cooldownTicks);
        }

        BlacklightState victimState = ModAttachments.getData(victim, ModAttachments.PLAYER_STATE);
        int unlockedPowers = 0;
        for (PowerForm pf : PowerForm.values()) {
            if (pf != PowerForm.NONE && victimState.hasUnlocked(pf)) unlockedPowers++;
        }
        int tier = onCooldown ? 0 : MultiplayerRules.computeSurgeTier(victimState.isInfected(), unlockedPowers, gainedEp);
        int biomass = onCooldown ? 0 : (60 + 20 * tier);
        float healUnits = onCooldown ? 0.0F : (4.0F + 2.0F * tier);

        if (biomass > 0) {
            int before = consumerState.getBiomass();
            consumerState.addBiomass(biomass);
            biomass = consumerState.getBiomass() - before;
        }
        if (gainedEp > 0) consumerState.addEvolutionPoints(gainedEp);
        ModAttachments.setData(consumer, ModAttachments.PLAYER_STATE, consumerState);
        ModAttachments.syncData(consumer, ModAttachments.PLAYER_STATE);
        if (healUnits > 0.0F) {
            CriticalMassSystem.healFromConsume(consumer, healUnits);
        }

        int durationTicks = onCooldown ? 0 : MultiplayerConfig.pvpConsumeSurgeDurationTicks();
        if (!onCooldown && durationTicks > 0 && tier > 0) {
            String victimName = victim.getGameProfile().getName();
            PlayerAssimilationSurge next = new PlayerAssimilationSurge(now + durationTicks, tier, gainedEp, victimName);
            ModAttachments.setData(consumer, ModAttachments.PLAYER_ASSIMILATION_SURGE, next);
            ModAttachments.syncData(consumer, ModAttachments.PLAYER_ASSIMILATION_SURGE);
            applyModifiers(consumer, next, now);
        }
        return new PvpConsumeOutcome(gainedEp, victimLost, biomass, healUnits, tier, durationTicks, onCooldown);
    }

    private static void applyModifiers(ServerPlayer player, PlayerAssimilationSurge surge, long now) {
        boolean active = surge != null && surge.active(now);
        float prevMax = player.getMaxHealth();
        float prevHp = player.getHealth();
        CombatScale.modifier(player.getAttribute(Attributes.ATTACK_DAMAGE), SURGE_DAMAGE_ID,
                active ? surge.damageBonus() : 0.0D, AttributeModifier.Operation.MULTIPLY_TOTAL);
        CombatScale.modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), SURGE_SPEED_ID,
                active ? surge.speedBonus() : 0.0D, AttributeModifier.Operation.MULTIPLY_TOTAL);
        double healthDelta = active ? surge.baseHealthBonus() * CombatScale.units(player) : 0.0D;
        CombatScale.modifier(player.getAttribute(Attributes.MAX_HEALTH), SURGE_HEALTH_ID,
                healthDelta, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.ARMOR), SURGE_ARMOR_ID,
                active ? surge.armorBonus() : 0.0D, AttributeModifier.Operation.ADDITION);
        if (player.getMaxHealth() != prevMax) {
            CombatScale.preserveHealthFraction(player, prevMax, prevHp);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer player) || !player.isAlive() || !ModAttachments.available(player)) {
            return;
        }
        PlayerAssimilationSurge surge = ModAttachments.getData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE);
        long now = player.level().getGameTime();
        if (surge.tier() <= 0) return;
        if (!surge.active(now)) {
            ModAttachments.setData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE, PlayerAssimilationSurge.EMPTY);
            ModAttachments.syncData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE);
            applyModifiers(player, PlayerAssimilationSurge.EMPTY, now);
            return;
        }
        if (player.tickCount % 20 == 0) {
            applyModifiers(player, surge, now);
            float regen = 0.15F * surge.tier() * CombatScale.units(player);
            if (player.getHealth() < player.getMaxHealth()) {
                player.heal(regen);
            }
        }
        if (player.tickCount % 6 == 0 && player.level() instanceof ServerLevel level) {
            boolean crimson = (player.tickCount & 8) == 0;
            level.sendParticles(
                    new DustParticleOptions(new Vector3f(crimson ? 0.72F : 0.92F, crimson ? 0.05F : 0.45F, 0.08F), 1.05F),
                    player.getX(), player.getY() + player.getBbHeight() * 0.55D, player.getZ(),
                    3, 0.35D, 0.45D, 0.35D, 0.02D);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ModAttachments.available(player)) {
            PlayerAssimilationSurge surge = ModAttachments.getData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE);
            long now = player.level().getGameTime();
            if (surge.active(now)) {
                applyModifiers(player, surge, now);
            } else if (surge.tier() > 0) {
                ModAttachments.setData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE, PlayerAssimilationSurge.EMPTY);
                ModAttachments.syncData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE);
                applyModifiers(player, PlayerAssimilationSurge.EMPTY, now);
            }
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ModAttachments.available(player)) {
            if (ModAttachments.getData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE).tier() > 0) {
                ModAttachments.setData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE, PlayerAssimilationSurge.EMPTY);
                ModAttachments.syncData(player, ModAttachments.PLAYER_ASSIMILATION_SURGE);
                applyModifiers(player, PlayerAssimilationSurge.EMPTY, player.level().getGameTime());
            }
        }
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        PAIR_REWARD_COOLDOWN_UNTIL.clear();
        nextPrune = 0;
        MultiplayerRules.clearRuntimeState();
    }
}
