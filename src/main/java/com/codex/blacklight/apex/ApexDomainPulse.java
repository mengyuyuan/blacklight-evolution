package com.codex.blacklight.apex;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.registry.ModAttachments;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Stage V-2 Apex Domain Pulse:
 * 24-block supremacy shockwave stripping BENEFICIAL buffs, dealing 8% max-HP true damage + Necrosis,
 * and hijacking weakened non-boss external parasites into Blacklight's NativeInfection allegiance.
 */
public final class ApexDomainPulse {
    public static final double RADIUS = 24.0D;
    public static final long PLAYER_COOLDOWN_TICKS = 240L;
    public static final long BOSS_COOLDOWN_TICKS = 320L;
    public static final long TITAN_COOLDOWN_TICKS = 600L;
    private static final String BOSS_DOMAIN_CD_TAG = "BlacklightApexDomainCd";

    private ApexDomainPulse() {}

    public static int trigger(LivingEntity caster, boolean ignoreStageCheck) {
        if (caster == null || caster instanceof net.neoforged.neoforge.common.util.FakePlayer
                || caster.level().isClientSide || !caster.isAlive()
                || !(caster.level() instanceof ServerLevel sl)) {
            return 0;
        }
        if (caster instanceof ServerPlayer sp && !ignoreStageCheck
                && com.codex.blacklight.disguise.DisguiseSystem.active(sp)) {
            return 0;
        }
        if (!ignoreStageCheck && ApexVirusEngine.effectiveStage(caster) < 5) {
            if (caster instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.domain_locked"), true);
            }
            return 0;
        }

        long now = sl.getServer().overworld().getGameTime();
        long cdUntil = domainCooldownUntil(caster);
        if (now < cdUntil) {
            if (caster instanceof ServerPlayer sp && ignoreStageCheck) {
                // Command bypasses cooldown check only if explicitly forced; normal keybind/boss wait cooldown.
            } else {
                if (caster instanceof ServerPlayer sp) {
                    long sec = Math.max(1L, (cdUntil - now + 19L) / 20L);
                    sp.displayClientMessage(Component.translatable("message.blacklight.apex.domain_cooldown", sec), true);
                }
                return 0;
            }
        }

        long cd = caster instanceof Player ? PLAYER_COOLDOWN_TICKS
                : ParasiteSupremacy.isBlacklightBoss(caster) ? BOSS_COOLDOWN_TICKS : TITAN_COOLDOWN_TICKS;
        markDomainUsed(caster, now + cd);

        sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                caster.getX(), caster.getY() + 1.0D, caster.getZ(),
                120, 6.0D, 2.5D, 6.0D, 0.14D);
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                caster.getX(), caster.getY() + 0.8D, caster.getZ(),
                36, 4.0D, 1.2D, 4.0D, 0.08D);
        sl.playSound(null, caster.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 0.9F, 0.65F);
        sl.playSound(null, caster.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.5F, 0.55F);

        int affected = 0;
        var dmgSrc = caster instanceof Player p
                ? sl.damageSources().playerAttack(p)
                : sl.damageSources().mobAttack(caster);

        List<LivingEntity> candidates = sl.getEntitiesOfClass(
                LivingEntity.class,
                new AABB(caster.blockPosition()).inflate(RADIUS),
                e -> e != caster && e.isAlive() && !(e instanceof Player)
                        && !(e instanceof OwnableEntity own && own.getOwnerUUID() != null)
                        && !ParasiteSupremacy.isBlacklightUnit(e)
                        && !BlacklightInfectionSystem.isInfected(e));

        for (LivingEntity target : candidates) {
            if (!ParasiteSupremacy.isParasiteEntity(target) && !(target instanceof Enemy)) {
                continue;
            }

            affected++;
            // 1. Strip all BENEFICIAL buffs
            for (MobEffectInstance inst : List.copyOf(target.getActiveEffects())) {
                if (inst.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL) {
                    target.removeEffect(inst.getEffect());
                }
            }

            // 2. 8% max-HP true damage + Stage V Necrosis
            float pulseDmg = Math.max(12.0F, Math.max(1.0F, target.getMaxHealth()) * 0.08F);
            boolean hurtAccepted = ParasiteSupremacy.hurt(target, dmgSrc, pulseDmg);
            if (target.isAlive() && !com.codex.blacklight.combat.ConsumeLastChance.awaitingFinisher(target)
                    && (!hurtAccepted || !ParasiteSupremacy.shouldBoostApexHit(target, dmgSrc))) {
                ApexNecrosisHandler.applyHit(target, caster, dmgSrc, 5, pulseDmg);
            }

            // 3. Force <50% HP non-boss external parasites into Blacklight allegiance
            if (target.isAlive() && target instanceof Mob mob
                    && ParasiteSupremacy.isParasiteEntity(mob)
                    && mob.getMaxHealth() < 200.0F
                    && !mob.hasCustomName()
                    && !(mob instanceof OwnableEntity own && own.getOwnerUUID() != null)
                    && mob.getHealth() <= mob.getMaxHealth() * 0.50F) {
                if (BlacklightInfectionSystem.infect(mob, caster)) {
                    mob.setTarget(null);
                }
            }
        }

        if (caster instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.translatable("message.blacklight.apex.domain_pulse", affected), true);
        }
        return affected;
    }

    private static long domainCooldownUntil(LivingEntity caster) {
        if (caster instanceof ServerPlayer sp) {
            return sp.getData(ModAttachments.APEX_EVOLUTION).domainCooldownUntil();
        }
        return caster.getPersistentData().getLong(BOSS_DOMAIN_CD_TAG);
    }

    private static void markDomainUsed(LivingEntity caster, long until) {
        if (caster instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.setDomainCooldownUntil(until);
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
        } else {
            caster.getPersistentData().putLong(BOSS_DOMAIN_CD_TAG, until);
        }
    }
}
