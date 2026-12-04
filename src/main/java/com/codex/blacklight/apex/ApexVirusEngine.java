package com.codex.blacklight.apex;

import com.codex.blacklight.combat.CrossModDamageRules;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.power.PrototypeMetabolism;
import com.codex.blacklight.registry.ModAttachments;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * 5-Stage Apex Virus Engine:
 * - Stage I: Native/External evolution unlock + restrained native scaling & external parasite suppression
 * - Stage II: Plunder Growth + Sun Eclipse protection + Consume biomass burst
 * - Stage III: Consume-granted timed native adaptation (max 35%) + external reverse adaptation
 * - Stage IV: Apex Necrosis delegation
 * - Stage V: External lethal & tamper retaliation (30s cooldown) + Domain Pulse + unrestricted morphing
 */
@EventBusSubscriber(modid = "blacklight")
public final class ApexVirusEngine {
    public static final long RETALIATION_COOLDOWN_TICKS = 600L;
    public static final long TIMED_ADAPTATION_TICKS = 2400L;
    private static final String BOSS_RETALIATE_CD_TAG = "BlacklightApexRetaliateCd";
    private static final String AWARDED_TAG = "BlacklightApexAwarded";
    private static final int MAX_BOSS_ADAPT_ENTRIES = 16;

    private static final ResourceLocation PLUNDER_HP_ID =
            ResourceLocation.fromNamespaceAndPath("blacklight", "apex_plunder_health");
    private static final ResourceLocation PLUNDER_ATK_ID =
            ResourceLocation.fromNamespaceAndPath("blacklight", "apex_plunder_attack");
    private static final ResourceLocation SHIELD_CAP_ID =
            ResourceLocation.fromNamespaceAndPath("blacklight", "apex_shield_cap");

    private static final Map<LivingEntity, LinkedHashMap<String, Integer>> BOSS_ADAPTATION =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<UUID, Map<String, long[]>> TIMED_NATIVE_ADAPTATION = new ConcurrentHashMap<>();
    private static final ThreadLocal<Boolean> RETALIATING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private ApexVirusEngine() {}

    public static int effectiveStage(LivingEntity entity) {
        if (entity == null || entity.level() == null || entity.level().isClientSide
                || !(entity.level() instanceof ServerLevel sl)) {
            return 0;
        }
        ApexWorldData world = ApexWorldData.get(sl);
        if (!world.active()) return 0;

        if (entity instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION);
            int base = Math.max(world.stage(), evo.stage());
            return Math.max(base, PrototypeMetabolism.active(sp) ? 1 : base);
        }
        if (ParasiteSupremacy.isBlacklightBoss(entity)) {
            return Math.max(1, world.stage());
        }
        return 0;
    }

    /** Stage-scaled offense multiplier (restrained for vanilla/native; full anti-parasite multiplier for external mods). */
    public static double offenseMultiplier(LivingEntity attacker, LivingEntity target) {
        int stage = effectiveStage(attacker);
        if (stage <= 0) {
            return ParasiteSupremacy.apexMultiplier();
        }
        if (target != null && !CrossModDamageRules.externalNamespace(ParasiteSupremacy.entityNamespace(target))
                && !ParasiteSupremacy.isParasiteEntity(target)) {
            return nativeOffenseBase(stage);
        }
        double base = stageOffenseBase(stage);
        if (stage >= 3 && target != null) {
            int rank = adaptationRank(attacker, speciesKey(target));
            base += rank * 0.35D;
        }
        return Math.min(10.0D, base);
    }

    public static double nativeOffenseBase(int stage) {
        return switch (Mth.clamp(stage, 0, ApexWorldData.MAX_STAGE)) {
            case 1 -> 1.15D;
            case 2 -> 1.30D;
            case 3 -> 1.45D;
            case 4 -> 1.60D;
            case 5 -> 1.80D;
            default -> 1.0D;
        };
    }

    public static double stageOffenseBase(int stage) {
        return switch (Mth.clamp(stage, 0, ApexWorldData.MAX_STAGE)) {
            case 1 -> 2.5D;
            case 2 -> 3.5D;
            case 3 -> 4.8D;
            case 4 -> 6.0D;
            case 5 -> 7.5D;
            default -> 1.0D;
        };
    }

    public static float adaptationReduction(int rank, boolean bossDefender) {
        if (rank <= 0) return 0.0F;
        if (bossDefender) {
            return Math.min(0.95F, rank * 0.095F);
        }
        return Math.min(0.90F, rank * 0.09F);
    }

    public static int stageForTotals(int stacks, int geneMass, int eliteKills, int bossKills) {
        if (stacks >= 50 || bossKills >= 3) return 5;
        if (stacks >= 30 || eliteKills >= 6 || bossKills >= 2) return 4;
        if (stacks >= 15 || eliteKills >= 3 || bossKills >= 1) return 3;
        if (stacks >= 5 || geneMass >= 400 || eliteKills >= 1) return 2;
        return 1;
    }

    public static int stageForGeneMass(int geneMass, boolean hasEliteOrBossKill) {
        int raw = geneMass >= 9000 ? 5
                : geneMass >= 4500 ? 4
                : geneMass >= 1800 ? 3
                : geneMass >= 500 ? 2 : 1;
        return hasEliteOrBossKill ? raw : Math.min(2, raw);
    }

    public static int evolutionMassForMaxHp(float victimMaxHp, boolean externalMod, boolean vanillaBoss, boolean consumed) {
        float hp = Math.max(1.0F, victimMaxHp);
        int base;
        if (hp >= 9000.0F) {
            base = 1200;
        } else if (hp >= 2000.0F || (externalMod && hp >= 200.0F)) {
            base = 450;
        } else if (hp >= 300.0F || vanillaBoss || (externalMod && hp >= 60.0F)) {
            base = 120;
        } else {
            base = 10;
        }
        return consumed ? base * 2 : base;
    }

    public static String speciesKey(Entity entity) {
        if (entity == null) return "unknown";
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id == null ? "unknown" : id.toString();
    }

    public static int adaptationRank(LivingEntity defender, String key) {
        if (defender == null || key == null || key.isEmpty()) return 0;
        if (defender instanceof ServerPlayer sp) {
            return sp.getData(ModAttachments.APEX_EVOLUTION).adaptationRank(key);
        }
        Map<String, Integer> map = BOSS_ADAPTATION.get(defender);
        return map == null ? 0 : map.getOrDefault(key, 0);
    }

    private static int recordAdaptation(LivingEntity defender, String key) {
        if (defender instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            int next = evo.recordAdaptation(key, 1);
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
            return next;
        }
        LinkedHashMap<String, Integer> map = BOSS_ADAPTATION.computeIfAbsent(defender, k -> new LinkedHashMap<>());
        int next = Math.min(ApexEvolutionState.MAX_ADAPTATION_RANK, map.getOrDefault(key, 0) + 1);
        map.remove(key);
        map.put(key, next);
        while (map.size() > MAX_BOSS_ADAPT_ENTRIES) {
            var it = map.keySet().iterator();
            if (it.hasNext()) map.remove(it.next());
        }
        return next;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide || RETALIATING.get()) return;
        int stage = effectiveStage(victim);
        if (stage < 3) return;

        Entity rawAttacker = event.getSource().getEntity();
        if (rawAttacker == null) rawAttacker = event.getSource().getDirectEntity();
        if (rawAttacker == null || rawAttacker == victim) return;
        String ns = ParasiteSupremacy.entityNamespace(rawAttacker);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(rawAttacker);
        if (!external) {
            if (victim instanceof ServerPlayer sp) {
                float nativeDr = timedNativeAdaptationDr(sp, speciesKey(rawAttacker), victim.level().getGameTime());
                if (nativeDr > 0.0F) {
                    event.setAmount(event.getAmount() * (1.0F - nativeDr));
                }
            }
            return;
        }

        // Stage III: Reverse Adaptation against external parasites/mods
        boolean isBoss = ParasiteSupremacy.isBlacklightBoss(victim);
        int rank = recordAdaptation(victim, speciesKey(rawAttacker));
        float dr = adaptationReduction(rank, isBoss);
        float reducedAmount = event.getAmount() * (1.0F - dr);
        event.setAmount(reducedAmount);

        // Stage V-1: Lethal Strike Retaliation against external parasites/tamper
        float pool = Math.max(0.0F, victim.getHealth()) + Math.max(0.0F, victim.getAbsorptionAmount());
        if (stage >= 5 && reducedAmount >= pool && rawAttacker instanceof LivingEntity attacker && isRetaliationReady(victim)) {
            event.setCanceled(true);
            triggerLethalRetaliation(victim, attacker, reducedAmount);
        }
    }

    private static float timedNativeAdaptationDr(ServerPlayer player, String key, long now) {
        Map<String, long[]> map = TIMED_NATIVE_ADAPTATION.get(player.getUUID());
        if (map == null || key == null || key.isEmpty()) return 0.0F;
        long[] entry = map.get(key);
        if (entry == null) return 0.0F;
        if (now > entry[1]) {
            map.remove(key);
            return 0.0F;
        }
        return Math.min(0.35F, (float) entry[0] * 0.07F);
    }

    private static void grantConsumeAdaptation(ServerPlayer player, LivingEntity victim) {
        String key = speciesKey(victim);
        if (key.isEmpty() || "unknown".equals(key)) return;
        String ns = ParasiteSupremacy.entityNamespace(victim);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(victim);
        if (external) {
            ApexEvolutionState evo = player.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.recordAdaptation(key, 3);
            player.setData(ModAttachments.APEX_EVOLUTION, evo);
            if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null) {
                player.syncData(ModAttachments.APEX_EVOLUTION);
            }
        } else {
            long until = player.level().getGameTime() + TIMED_ADAPTATION_TICKS;
            Map<String, long[]> map = TIMED_NATIVE_ADAPTATION.computeIfAbsent(player.getUUID(), ignored -> new ConcurrentHashMap<>());
            long[] cur = map.get(key);
            long nextRank = cur != null && player.level().getGameTime() <= cur[1] ? Math.min(5L, cur[0] + 2L) : 3L;
            if (map.size() >= 32 && cur == null) {
                var first = map.keySet().iterator();
                if (first.hasNext()) map.remove(first.next());
            }
            map.put(key, new long[]{nextRank, until});
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide || victim instanceof Player) return;
        if (victim.getPersistentData().getBoolean("BlacklightMorphBody")
                || victim.getPersistentData().getBoolean("BlacklightMorphAimTarget")) {
            return;
        }
        Entity rawKiller = event.getSource().getEntity();
        if (!(rawKiller instanceof LivingEntity killer) || killer.level().isClientSide || !killer.isAlive()) return;
        awardKillOrConsume(killer, victim, false);
    }

    public static void awardEvolutionProgress(ServerPlayer player, LivingEntity victim, boolean consumed) {
        if (player == null || victim == null || player.level().isClientSide) return;
        awardKillOrConsume(player, victim, consumed);
    }

    public static void awardColonyAssimilation(ServerLevel level, int bonusMass) {
        if (level == null || level.isClientSide || bonusMass <= 0) return;
        ApexWorldData world = ApexWorldData.get(level);
        if (!world.active()) return;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.addPlunder(0, bonusMass, false, false);
            boolean hasEliteOrBoss = evo.externalEliteKills() > 0 || evo.externalBossKills() > 0;
            int massStage = stageForGeneMass(evo.absorbedGeneMass(), hasEliteOrBoss);
            int totalsStage = stageForTotals(evo.plunderStacks(), evo.absorbedGeneMass(), evo.externalEliteKills(), evo.externalBossKills());
            if (!hasEliteOrBoss) {
                massStage = Math.min(2, massStage);
                totalsStage = Math.min(2, totalsStage);
            }
            int targetStage = Math.max(evo.stage(), Math.max(massStage, totalsStage));
            if (targetStage > evo.stage()) {
                evo.setStage(targetStage);
                if (targetStage > world.stage()) {
                    world.setStage(targetStage, level.getServer().overworld().getGameTime());
                    ApexService.broadcastWorld(level.getServer(), true, false);
                }
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", targetStage), false);
            }
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
            if (!(sp instanceof net.neoforged.neoforge.common.util.FakePlayer) && sp.connection != null) {
                sp.syncData(ModAttachments.APEX_EVOLUTION);
            }
        }
    }

    private static void awardKillOrConsume(LivingEntity killer, LivingEntity victim, boolean consumed) {
        int stage = effectiveStage(killer);
        if (stage < 1) return;
        if (!(victim instanceof Mob) || (victim instanceof Animal && !(victim instanceof Enemy))) {
            return;
        }
        String ns = ParasiteSupremacy.entityNamespace(victim);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(victim);
        if (!external && ParasiteSupremacy.isBlacklightUnit(victim)
                && !ParasiteSupremacy.isBlacklightBoss(victim)
                && !(victim instanceof BlacklightHunter)
                && (!(victim instanceof Mob vm) || vm.getTarget() != killer)) {
            return;
        }
        if (victim.getPersistentData().getBoolean(AWARDED_TAG)) {
            if (consumed && killer instanceof ServerPlayer sp) {
                grantConsumeAdaptation(sp, victim);
            }
            return;
        }
        victim.getPersistentData().putBoolean(AWARDED_TAG, true);

        float victimMax = Math.max(1.0F, victim.getMaxHealth());
        boolean vanillaBoss = victim instanceof EnderDragon || victim instanceof WitherBoss;
        boolean boss = victimMax >= 2000.0F || (external && victimMax >= 200.0F);
        boolean elite = !boss && (victimMax >= 300.0F || vanillaBoss || (external && victimMax >= 60.0F));

        if (!consumed) {
            float units = Math.max(1.0F, CombatScale.units(killer));
            float killerMax = Math.max(1.0F, killer.getMaxHealth());
            boolean isBossMob = !(killer instanceof Player) && ParasiteSupremacy.isBlacklightBoss(killer);
            float actualHeal;
            float shieldGain;
            float shieldCap;
            if (isBossMob) {
                float bossHealRatio = boss ? 0.04F : elite ? 0.02F : 0.005F;
                actualHeal = Math.min(killerMax * bossHealRatio, victimMax * 0.5F);
                shieldGain = Math.min(killerMax * 0.05F, victimMax * 0.5F);
                shieldCap = killerMax * 0.08F;
            } else {
                float healRatio = boss ? 0.25F : elite ? 0.16F : 0.08F;
                float shieldRatio = boss ? 0.30F : elite ? 0.18F : 0.08F;
                actualHeal = killerMax * healRatio;
                shieldGain = killerMax * shieldRatio;
                shieldCap = killerMax;
            }
            if (actualHeal > 0.01F) {
                killer.heal(actualHeal / units);
            }
            ensureShieldCap(killer, shieldCap);
            float nextShield = Math.min(shieldCap, killer.getAbsorptionAmount() + shieldGain);
            killer.setAbsorptionAmount(nextShield);
        }

        if (killer instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            int stacksGain = boss ? (victimMax >= 9000.0F ? 12 : 6) : elite ? 3 : 1;
            int massGain = evolutionMassForMaxHp(victimMax, external, vanillaBoss, consumed);
            evo.addPlunder(stacksGain, massGain, elite, boss);
            applyPlunderAttributes(sp, evo);

            if (consumed) {
                grantConsumeAdaptation(sp, victim);
                if (stage >= 2 && (elite || boss) && killer.level() instanceof ServerLevel sl) {
                    ApexTerrainSpread.seedWave(sl, victim.blockPosition());
                    ApexTerrainSpread.stepWave(sl, 18, true);
                }
            }

            boolean hasEliteOrBoss = evo.externalEliteKills() > 0 || evo.externalBossKills() > 0 || elite || boss;
            int massStage = stageForGeneMass(evo.absorbedGeneMass(), hasEliteOrBoss);
            int totalsStage = stageForTotals(evo.plunderStacks(), evo.absorbedGeneMass(), evo.externalEliteKills(), evo.externalBossKills());
            if (!hasEliteOrBoss) {
                massStage = Math.min(2, massStage);
                totalsStage = Math.min(2, totalsStage);
            }
            int targetStage = Math.max(evo.stage(), Math.max(massStage, totalsStage));
            if (targetStage > evo.stage()) {
                evo.setStage(targetStage);
                ApexWorldData world = ApexWorldData.get(sp.server);
                if (targetStage > world.stage()) {
                    world.setStage(targetStage, sp.server.overworld().getGameTime());
                    ApexService.broadcastWorld(sp.server, true, false);
                }
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", targetStage), false);
            }
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
            if (!(sp instanceof net.neoforged.neoforge.common.util.FakePlayer) && sp.connection != null) {
                sp.syncData(ModAttachments.APEX_EVOLUTION);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            TIMED_NATIVE_ADAPTATION.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        TIMED_NATIVE_ADAPTATION.clear();
    }

    private static void ensureShieldCap(LivingEntity killer, float killerMax) {
        CombatScale.modifier(
                killer.getAttribute(Attributes.MAX_ABSORPTION),
                SHRED_CAP_SAFE(killerMax),
                killerMax,
                AttributeModifier.Operation.ADD_VALUE);
    }

    private static ResourceLocation SHRED_CAP_SAFE(float unused) {
        return SHIELD_CAP_ID;
    }

    public static void applyPlunderAttributes(ServerPlayer player, ApexEvolutionState evo) {
        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();
        int stacks = evo.plunderStacks();
        CombatScale.modifier(
                player.getAttribute(Attributes.MAX_HEALTH),
                PLUNDER_HP_ID,
                stacks * 0.02D,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.modifier(
                player.getAttribute(Attributes.ATTACK_DAMAGE),
                PLUNDER_ATK_ID,
                stacks * 0.015D,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
    }

    public static boolean isRetaliationReady(LivingEntity entity) {
        long now = entity.level().getGameTime();
        if (entity instanceof ServerPlayer sp) {
            return now >= sp.getData(ModAttachments.APEX_EVOLUTION).retaliationCooldownUntil();
        }
        return now >= entity.getPersistentData().getLong(BOSS_RETALIATE_CD_TAG);
    }

    private static void markRetaliationUsed(LivingEntity entity) {
        long until = entity.level().getGameTime() + RETALIATION_COOLDOWN_TICKS;
        if (entity instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.setRetaliationCooldownUntil(until);
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
            sp.syncData(ModAttachments.APEX_EVOLUTION);
        } else {
            entity.getPersistentData().putLong(BOSS_RETALIATE_CD_TAG, until);
        }
    }

    public static void triggerExternalTamperRetaliation(LivingEntity defender) {
        if (defender == null || defender.level().isClientSide || RETALIATING.get()
                || !(defender.level() instanceof ServerLevel sl) || effectiveStage(defender) < 5
                || !isRetaliationReady(defender)) {
            return;
        }
        LivingEntity nearest = sl.getEntitiesOfClass(LivingEntity.class, defender.getBoundingBox().inflate(16.0D),
                        e -> e != defender && e.isAlive() && !(e instanceof Player)
                                && !ParasiteSupremacy.isBlacklightUnit(e)
                                && (CrossModDamageRules.externalNamespace(ParasiteSupremacy.entityNamespace(e))
                                || ParasiteSupremacy.isParasiteEntity(e)))
                .stream()
                .min(Comparator.comparingDouble(defender::distanceToSqr))
                .orElse(null);
        triggerLethalRetaliation(defender, nearest, defender.getMaxHealth() * 0.5F);
    }

    public static void triggerLethalRetaliation(LivingEntity defender, LivingEntity attacker, float incoming) {
        if (defender == null || defender.level().isClientSide || RETALIATING.get()
                || !(defender.level() instanceof ServerLevel sl)) {
            return;
        }
        RETALIATING.set(Boolean.TRUE);
        try {
            markRetaliationUsed(defender);
            float maxHp = Math.max(1.0F, defender.getMaxHealth());
            float minSafe = maxHp * 0.25F;
            float units = Math.max(1.0F, CombatScale.units(defender));
            float healAmt = (!(defender instanceof Player) && ParasiteSupremacy.isBlacklightBoss(defender))
                    ? maxHp * 0.10F
                    : minSafe;
            if (defender.getHealth() < minSafe) {
                defender.setHealth(minSafe);
            } else {
                defender.heal(healAmt / units);
            }

            sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                    defender.getX(), defender.getY() + defender.getBbHeight() * 0.5D, defender.getZ(),
                    40, 1.5D, 1.0D, 1.5D, 0.08D);
            sl.playSound(null, defender.blockPosition(), SoundEvents.WITHER_HURT, SoundSource.HOSTILE, 0.9F, 0.65F);

            if (defender instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.retaliation"), true);
            }

            if (attacker != null && attacker.isAlive() && !(attacker instanceof Player)) {
                float atkMax = Math.max(1.0F, attacker.getMaxHealth());
                float reflect = Math.min(atkMax * 0.65F, Math.max(incoming * 2.5F, atkMax * 0.35F));
                var dmgSrc = defender instanceof Player p
                        ? sl.damageSources().playerAttack(p)
                        : sl.damageSources().mobAttack(defender);
                ParasiteSupremacy.hurt(attacker, dmgSrc, reflect);
                ApexNecrosisHandler.applyHit(attacker, defender, 5, reflect);
            }
        } finally {
            RETALIATING.set(Boolean.FALSE);
        }
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity e = event.getEntity();
        if (e.level().isClientSide || !(e instanceof LivingEntity living)) return;
        if ((living.tickCount % 20) != 0) return;

        ApexNecrosisHandler.cleanupExpired(living);

        if (living instanceof Mob boss && ParasiteSupremacy.isBlacklightBoss(boss)
                && boss.getTarget() != null && effectiveStage(boss) >= 5) {
            ApexDomainPulse.trigger(boss, false);
        }
    }
}
