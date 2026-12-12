package com.codex.blacklight.power;

import com.codex.blacklight.BlacklightNeoMod;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import com.codex.blacklight.combat.MultiplayerRules;
import com.codex.blacklight.config.MultiplayerConfig;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.BlacklightState;
import java.util.Map;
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
    private static final Map<String, Long> PAIR_REWARD_COOLDOWN_UNTIL = new ConcurrentHashMap<>();

    public record PendingConsume(int stolenEp, int victimLostEp, boolean onCooldown) {}
    public record PvpConsumeOutcome(int stolenEp, int victimLostEp, int biomass, float healing,
                                    int tier, int durationTicks, boolean sameTargetCooldown) {}

    private PlayerAssimilationSurgeSystem() {}

    public static PendingConsume preDeductVictimEp(ServerPlayer consumer, ServerPlayer victim) {
        long now = consumer.level().getGameTime();
        String pairKey = consumer.getUUID() + "|" + victim.getUUID();
        Long until = PAIR_REWARD_COOLDOWN_UNTIL.get(pairKey);
        boolean onCooldown = until != null && now < until;

        BlacklightState victimState = ModAttachments.getData(victim, ModAttachments.PLAYER_STATE);
        int victimEp = victimState.getEvolutionPoints();
        int gainedEp = MultiplayerRules.computeStolenEp(
                victimEp,
                onCooldown,
                MultiplayerConfig.pvpConsumeEpStealFraction(),
                MultiplayerConfig.pvpConsumeEpMin(),
                MultiplayerConfig.pvpConsumeEpMax());
        int victimLost = 0;
        if (MultiplayerConfig.pvpConsumeVictimLosesEp() && victimEp > 0 && gainedEp > 0) {
            victimLost = victimState.spendEvolutionPoints(Math.min(victimEp, gainedEp));
            if (victimLost > 0) {
                ModAttachments.setData(victim, ModAttachments.PLAYER_STATE, victimState);
                ModAttachments.syncData(victim, ModAttachments.PLAYER_STATE);
            }
        }
        return new PendingConsume(gainedEp, victimLost, onCooldown);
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
        String pairKey = consumer.getUUID() + "|" + victim.getUUID();
        if (pending == null) {
            pending = preDeductVictimEp(consumer, victim);
        }
        boolean onCooldown = pending.onCooldown();
        int gainedEp = pending.stolenEp();
        int victimLost = pending.victimLostEp();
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

        BlacklightState consumerState = ModAttachments.getData(consumer, ModAttachments.PLAYER_STATE);
        if (biomass > 0) consumerState.addBiomass(biomass);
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
        MultiplayerRules.clearRuntimeState();
    }
}
