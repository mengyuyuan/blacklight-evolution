package com.codex.blacklight.apex;

import com.codex.blacklight.combat.CrossModDamageRules;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.power.CombatScale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

/**
 * Stage IV+ Apex Necrosis:
 * 6-second heal/regeneration lockout (event + direct upward setHealth block),
 * progressive max-HP cap shred, and fake-death / revive-bypass execution below 15% HP.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ApexNecrosisHandler {
    public static final String UNTIL_TAG = "BlacklightApexNecrosisUntil";
    public static final String SHRED_TAG = "BlacklightApexNecrosisShred";
    public static final long NECROSIS_TICKS = 120L; // 6 seconds
    private static final double MAX_SHRED = -0.80D;
    private static final ResourceLocation SHRED_ID =
            ResourceLocation.fromNamespaceAndPath("blacklight", "apex_necrosis_shred");
    private static final java.util.Map<LivingEntity, Long> NECROTIC =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static volatile boolean hasNecrotic;

    private ApexNecrosisHandler() {}

    public static void applyHit(LivingEntity target, LivingEntity attacker, int attackerStage, float dealtDamage) {
        applyHit(target, attacker, null, attackerStage, dealtDamage);
    }

    public static void applyHit(LivingEntity target, LivingEntity attacker,
                                net.minecraft.world.damagesource.DamageSource source,
                                int attackerStage, float dealtDamage) {
        if (attackerStage < 4 || target == null || target.level().isClientSide
                || target instanceof Player || target.isRemoved()) {
            return;
        }
        if (com.codex.blacklight.combat.BossSkillDamage.useBossRules(target, source)
                || ParasiteSupremacy.isBlacklightUnit(target)
                || com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(target)
                || (target instanceof net.minecraft.world.entity.OwnableEntity own && own.getOwnerUUID() != null)
                || target.isInvulnerable()
                || (source != null && target.isInvulnerableTo(source))) {
            return;
        }
        String ns = ParasiteSupremacy.entityNamespace(target);
        if (!CrossModDamageRules.externalNamespace(ns) && !ParasiteSupremacy.isParasiteEntity(target)) {
            return;
        }

        long now = target.level().getGameTime();
        long until = now + NECROSIS_TICKS;
        var data = target.getPersistentData();
        data.putLong(UNTIL_TAG, until);
        NECROTIC.put(target, until);
        hasNecrotic = true;

        double step = attackerStage >= 5 ? -0.10D : -0.06D;
        double currentShred = data.getDouble(SHRED_TAG);
        double nextShred = Math.max(MAX_SHRED, Math.min(0.0D, currentShred + step));
        data.putDouble(SHRED_TAG, nextShred);

        CombatScale.modifier(
                target.getAttribute(Attributes.MAX_HEALTH),
                SHRED_ID,
                nextShred,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

        float maxHp = target.getMaxHealth();
        if (maxHp > 0.0F && target.getHealth() > maxHp) {
            target.setHealth(maxHp);
        }

        // Execute below 15% remaining max HP or extreme cap shred, bypassing fake-death/revive overrides.
        if (target.isAlive() && maxHp > 0.0F && (target.getHealth() <= maxHp * 0.15F || nextShred <= -0.78D)) {
            net.minecraft.world.damagesource.DamageSource guardSrc = source != null ? source
                    : (attacker instanceof Player p ? target.level().damageSources().playerAttack(p)
                            : (attacker != null ? target.level().damageSources().mobAttack(attacker)
                                    : target.level().damageSources().genericKill()));
            if (com.codex.blacklight.combat.ConsumeLastChance.tryInterceptLethalBypass(target, guardSrc)) {
                return;
            }
            ParasiteSupremacy.executeBypassingFakeDeath(target, attacker);
        }
    }

    public static boolean isNecrotic(LivingEntity entity) {
        if (!hasNecrotic || entity == null || entity.level() == null || entity.level().isClientSide) return false;
        Long trackedUntil = NECROTIC.get(entity);
        long until = trackedUntil != null ? trackedUntil : entity.getPersistentData().getLong(UNTIL_TAG);
        return until > entity.level().getGameTime();
    }

    public static double currentShred(LivingEntity entity) {
        return !hasNecrotic || entity == null ? 0.0D : entity.getPersistentData().getDouble(SHRED_TAG);
    }

    public static boolean blockNecrosisHealWrite(LivingEntity entity, float nextHealth) {
        if (!hasNecrotic || entity == null || entity.tickCount <= 0 || entity instanceof Player) return false;
        if (!Float.isFinite(nextHealth) || nextHealth <= entity.getHealth() + 0.05F) return false;
        if (com.codex.blacklight.combat.ConsumeLastChance.isSettingFinisherHealth()) return false;
        return isNecrotic(entity);
    }

    public static void cleanupExpired(LivingEntity entity) {
        if (!hasNecrotic || entity == null || entity.level().isClientSide || !entity.isAlive()) return;
        Long trackedUntil = NECROTIC.get(entity);
        if (trackedUntil == null) return;
        if (entity.level().getGameTime() > trackedUntil + 100L) {
            NECROTIC.remove(entity);
            if (NECROTIC.isEmpty()) hasNecrotic = false;
            var data = entity.getPersistentData();
            data.remove(UNTIL_TAG);
            data.remove(SHRED_TAG);
            CombatScale.modifier(
                    entity.getAttribute(Attributes.MAX_HEALTH),
                    SHRED_ID,
                    0.0D,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHeal(LivingHealEvent event) {
        if (isNecrotic(event.getEntity())) {
            event.setAmount(0.0F);
            event.setCanceled(true);
        }
    }
}
