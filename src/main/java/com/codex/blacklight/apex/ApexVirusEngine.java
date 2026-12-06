package com.codex.blacklight.apex;

import com.codex.blacklight.combat.CrossModDamageRules;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.NativeTissue;
import com.codex.blacklight.infection.TissueChimera;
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
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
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

    public static int titanTier(LivingEntity entity) {
        if (entity instanceof BlacklightInfectedHost host && !host.isEvolved() && !host.hasMultipartBody()) {
            int tier = TissueChimera.apexTier(host.tissueInheritance());
            float s = host.tissueBodyScale();
            return s >= 7.0F ? Math.max(2, tier) : s >= 4.0F ? Math.max(1, tier) : tier;
        }
        if (entity instanceof Mob mob && !(mob instanceof BlacklightInfectedHost) && NativeInfection.active(mob)) {
            int tier = TissueChimera.apexTier(NativeTissue.inheritance(mob));
            float s = NativeInfection.bodyScale(mob);
            return s >= 7.0F ? Math.max(2, tier) : s >= 4.0F ? Math.max(1, tier) : tier;
        }
        return 0;
    }

    public static boolean isApexTitan(LivingEntity entity) {
        return titanTier(entity) >= 1;
    }

    private static boolean isFakePlayer(Entity entity) {
        return entity instanceof FakePlayer;
    }

    private static long worldClock(LivingEntity entity) {
        if (entity != null && entity.getServer() != null) {
            return entity.getServer().overworld().getGameTime();
        }
        return entity != null && entity.level() != null ? entity.level().getGameTime() : 0L;
    }

    public static int effectiveStage(LivingEntity entity) {
        if (entity == null || isFakePlayer(entity) || entity.level() == null || entity.level().isClientSide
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
        int tTier = titanTier(entity);
        if (tTier >= 1 && world.stage() >= 3) {
            return tTier >= 2 ? world.stage() : Math.min(3, world.stage());
        }
        return 0;
    }

    /** Morph slot/stat stage allowing /blacklight unlock_all (stage 5) without activating world Apex combat/terrain mechanics. */
    public static int effectiveMorphStage(ServerPlayer player) {
        if (player == null || isFakePlayer(player) || !(player.level() instanceof ServerLevel sl)) {
            return 0;
        }
        ApexEvolutionState evo = player.getData(ModAttachments.APEX_EVOLUTION);
        if (evo.stage() >= ApexWorldData.MAX_STAGE) {
            return ApexWorldData.MAX_STAGE;
        }
        ApexWorldData world = ApexWorldData.get(sl);
        return world.active() ? Math.max(effectiveStage(player), world.stage()) : 0;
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

    public static int classifyVictimTier(float victimMaxHp, boolean externalMod, boolean vanillaBoss) {
        float hp = Float.isFinite(victimMaxHp) ? Math.max(1.0F, victimMaxHp) : 1.0F;
        if (vanillaBoss || hp >= 2000.0F || (externalMod && hp >= 1000.0F)) return 2;
        if (hp >= 300.0F || (externalMod && hp >= 120.0F)) return 1;
        return 0;
    }

    public static int evaluateStage(int currentStage, int stacks, int geneMass, int eliteKills, int bossKills,
                                    int ecosystemMass, long ticksSinceLastStageUp) {
        int cur = Mth.clamp(currentStage, 1, ApexWorldData.MAX_STAGE);
        if (cur >= ApexWorldData.MAX_STAGE) return ApexWorldData.MAX_STAGE;
        if (ticksSinceLastStageUp >= 0L && ticksSinceLastStageUp < 600L) return cur;
        int combined = Math.max(0, geneMass) + Math.max(0, ecosystemMass);
        return switch (cur) {
            case 1 -> (stacks >= 5 || combined >= 500 || eliteKills >= 1 || bossKills >= 1) ? 2 : 1;
            case 2 -> ((combined >= 1800 && (eliteKills >= 2 || bossKills >= 1 || stacks >= 18)) || ecosystemMass >= 3000) ? 3 : 2;
            case 3 -> ((combined >= 4800 && (eliteKills >= 5 || bossKills >= 1 || stacks >= 35)) || ecosystemMass >= 7500) ? 4 : 3;
            case 4 -> ((combined >= 10000 && (bossKills >= 2 || eliteKills >= 10 || stacks >= 60)) || ecosystemMass >= 15000) ? 5 : 4;
            default -> cur;
        };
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
            if (isFakePlayer(sp)) return 0;
            ApexEvolutionState cur = sp.getData(ModAttachments.APEX_EVOLUTION);
            int prev = cur.adaptationRank(key);
            if (prev >= ApexEvolutionState.MAX_ADAPTATION_RANK) {
                return prev;
            }
            ApexEvolutionState evo = cur.copy();
            int next = evo.recordAdaptation(key, 1);
            if (next != prev) {
                sp.setData(ModAttachments.APEX_EVOLUTION, evo);
            }
            return next;
        }
        LinkedHashMap<String, Integer> map = BOSS_ADAPTATION.computeIfAbsent(defender, k -> new LinkedHashMap<>());
        int prev = map.getOrDefault(key, 0);
        if (prev >= ApexEvolutionState.MAX_ADAPTATION_RANK) {
            return prev;
        }
        int next = Math.min(ApexEvolutionState.MAX_ADAPTATION_RANK, prev + 1);
        map.remove(key);
        map.put(key, next);
        while (map.size() > MAX_BOSS_ADAPT_ENTRIES) {
            var it = map.keySet().iterator();
            if (it.hasNext()) map.remove(it.next());
        }
        return next;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingDamageEvent.Pre event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || isFakePlayer(victim) || victim.level().isClientSide || RETALIATING.get()) return;
        float amount = event.getNewDamage();
        if (!Float.isFinite(amount) || amount <= 0.0F) return;
        int stage = effectiveStage(victim);
        if (stage < 3) return;

        Entity rawAttacker = event.getSource().getEntity();
        if (rawAttacker == null) rawAttacker = event.getSource().getDirectEntity();
        if (rawAttacker == null || rawAttacker == victim) return;
        String ns = ParasiteSupremacy.entityNamespace(rawAttacker);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(rawAttacker);
        if (!external) {
            if (victim instanceof ServerPlayer sp) {
                float nativeDr = timedNativeAdaptationDr(sp, speciesKey(rawAttacker), worldClock(sp));
                if (nativeDr > 0.0F) {
                    event.setNewDamage(amount * (1.0F - nativeDr));
                }
            }
            return;
        }

        // Stage III: Reverse Adaptation against external parasites/mods
        boolean isBoss = ParasiteSupremacy.isBlacklightBoss(victim) || titanTier(victim) >= 2;
        int rank = recordAdaptation(victim, speciesKey(rawAttacker));
        float dr = adaptationReduction(rank, isBoss);
        event.setNewDamage(amount * (1.0F - dr));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onStage5LethalDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || isFakePlayer(victim) || victim.level().isClientSide || RETALIATING.get()) return;
        if (com.codex.blacklight.combat.CrossModCombat.administrative(event.getSource())) return;
        if (!(victim instanceof ServerPlayer) && !ParasiteSupremacy.isBlacklightBoss(victim) && titanTier(victim) < 2) return;
        if (effectiveStage(victim) < 5 || !isRetaliationReady(victim)) return;

        Entity rawAttacker = event.getSource().getEntity();
        if (rawAttacker == null) rawAttacker = event.getSource().getDirectEntity();
        if (!(rawAttacker instanceof LivingEntity attacker) || attacker == victim) return;
        String ns = ParasiteSupremacy.entityNamespace(attacker);
        if (!CrossModDamageRules.externalNamespace(ns) && !ParasiteSupremacy.isParasiteEntity(attacker)) return;

        event.setCanceled(true);
        triggerLethalRetaliation(victim, attacker, victim.getMaxHealth() * 0.5F);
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
        if (player == null || isFakePlayer(player)) return;
        String key = speciesKey(victim);
        if (key.isEmpty() || "unknown".equals(key)) return;
        String ns = ParasiteSupremacy.entityNamespace(victim);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(victim);
        if (external) {
            ApexEvolutionState cur = player.getData(ModAttachments.APEX_EVOLUTION);
            int prev = cur.adaptationRank(key);
            if (prev >= ApexEvolutionState.MAX_ADAPTATION_RANK) return;
            ApexEvolutionState evo = cur.copy();
            evo.recordAdaptation(key, 3);
            player.setData(ModAttachments.APEX_EVOLUTION, evo);
        } else {
            long clock = worldClock(player);
            long until = clock + TIMED_ADAPTATION_TICKS;
            Map<String, long[]> map = TIMED_NATIVE_ADAPTATION.computeIfAbsent(player.getUUID(), ignored -> new ConcurrentHashMap<>());
            long[] cur = map.get(key);
            long nextRank = cur != null && clock <= cur[1] ? Math.min(5L, cur[0] + 2L) : 3L;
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
        if (victim instanceof Mob mob && com.codex.blacklight.combat.ConsumeLastChance.executing(mob)) {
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

    public static void awardEcosystemEvolution(ServerLevel level, int bonusMass) {
        if (level == null || level.isClientSide || bonusMass <= 0) return;
        ApexWorldData world = ApexWorldData.get(level);
        if (!world.active()) return;
        int ecoMass = world.addEcosystemGeneMass(bonusMass);
        long now = level.getServer().overworld().getGameTime();
        long elapsed = now - world.lastStageUpAt();
        int promoted = evaluateStage(world.stage(), 0, 0, 0, 0, ecoMass, elapsed);
        if (promoted > world.stage()) {
            world.setStage(promoted, now);
            ApexService.broadcastWorld(level.getServer(), true, false);
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                if (isFakePlayer(sp) || sp.connection == null) continue;
                ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
                if (promoted > evo.stage()) {
                    evo.setStage(promoted);
                    sp.setData(ModAttachments.APEX_EVOLUTION, evo);
                }
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", promoted), false);
            }
        }
    }

    public static void awardColonyAssimilation(ServerLevel level, int bonusMass) {
        if (level == null || level.isClientSide || bonusMass <= 0) return;
        ApexWorldData world = ApexWorldData.get(level);
        if (!world.active()) return;
        awardEcosystemEvolution(level, bonusMass);
        long now = level.getServer().overworld().getGameTime();
        int ecoMass = world.ecosystemGeneMass();
        int initialWorldStage = world.stage();
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (isFakePlayer(sp) || sp.connection == null) continue;
            long elapsed = now - world.lastStageUpAt();
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.addPlunder(0, bonusMass, false, false);
            int curStage = Math.max(evo.stage(), world.stage());
            int targetStage = evaluateStage(curStage, evo.plunderStacks(), evo.absorbedGeneMass(),
                    evo.externalEliteKills(), evo.externalBossKills(), ecoMass, elapsed);
            if (targetStage > curStage) {
                evo.setStage(targetStage);
                if (targetStage > world.stage()) {
                    world.setStage(targetStage, now);
                    ApexService.broadcastWorld(level.getServer(), true, false);
                }
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", targetStage), false);
            } else if (world.stage() > evo.stage()) {
                evo.setStage(world.stage());
            }
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
        }
        if (world.stage() > initialWorldStage) {
            int finalStage = world.stage();
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                if (isFakePlayer(sp) || sp.connection == null) continue;
                ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION);
                if (evo.stage() < finalStage) {
                    ApexEvolutionState updated = evo.copy();
                    updated.setStage(finalStage);
                    sp.setData(ModAttachments.APEX_EVOLUTION, updated);
                    sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", finalStage), false);
                }
            }
        }
    }

    public static void awardHostEcosystemKill(ServerLevel server, LivingEntity killer, LivingEntity victim) {
        if (server == null || killer == null || victim == null
                || !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(killer)
                || victim instanceof Player || !(victim instanceof Mob)
                || (victim instanceof Animal && !(victim instanceof Enemy))) {
            return;
        }
        String ns = ParasiteSupremacy.entityNamespace(victim);
        boolean external = CrossModDamageRules.externalNamespace(ns) || ParasiteSupremacy.isParasiteEntity(victim);
        if (!external && ParasiteSupremacy.isBlacklightUnit(victim)) {
            return;
        }
        if (victim.getPersistentData().getBoolean(AWARDED_TAG)) {
            return;
        }
        victim.getPersistentData().putBoolean(AWARDED_TAG, true);
        float victimMax = Math.max(1.0F, victim.getMaxHealth());
        boolean vanillaBoss = victim instanceof EnderDragon || victim instanceof WitherBoss;
        int mass = evolutionMassForMaxHp(victimMax, external, vanillaBoss, false);
        awardEcosystemEvolution(server, Math.max(12, mass));
    }

    public static Component statusSummary(ServerPlayer sp) {
        ApexWorldData world = ApexWorldData.get(sp.server);
        if (!world.active()) {
            return Component.literal("[DX-1118 上位基因] 未激活（潜行+右键可重新打开协议终端）");
        }
        ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION);
        int st = Math.max(world.stage(), evo.stage());
        String nextHint = switch (st) {
            case 1 -> "下一阶(II): 基因质量≥500 或 掠夺≥5 或 击杀精英≥1";
            case 2 -> "下一阶(III 解封巨像上位抗性): 混合质量≥1800+(精英≥2/掠夺≥18) 或 生态质量≥3000";
            case 3 -> "下一阶(IV 巨像上位坏死+孢子催熟): 混合质量≥4800+(精英≥5/掠夺≥35) 或 生态质量≥7500";
            case 4 -> "下一阶(V 终末夺权+反杀): 混合质量≥10000+(Boss≥2/精英≥10/掠夺≥60) 或 生态质量≥15000";
            default -> "已达终极第 V 阶段 · 生态/巨像全解封";
        };
        return Component.literal(String.format(java.util.Locale.ROOT,
                "[DX-1118 上位基因 Stage %d/5] 生物进化加速=%.1fx · 菌毯/建筑=%.0fx · 个人[掠夺=%d 质量=%d 精英=%d Boss=%d] · 世界生态质量=%d | %s",
                st, world.tissueGrowthMultiplier(), (double) world.effectiveGrowthSpeed(),
                evo.plunderStacks(), evo.absorbedGeneMass(), evo.externalEliteKills(), evo.externalBossKills(),
                world.ecosystemGeneMass(), nextHint));
    }

    private static void awardKillOrConsume(LivingEntity killer, LivingEntity victim, boolean consumed) {
        if (isFakePlayer(killer)) return;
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
        int victimTier = classifyVictimTier(victimMax, external, vanillaBoss);
        boolean boss = victimTier == 2;
        boolean elite = victimTier == 1;

        if (!consumed) {
            float units = Math.max(1.0F, CombatScale.units(killer));
            float killerMax = Math.max(1.0F, killer.getMaxHealth());
            boolean isBossMob = !(killer instanceof Player) && (ParasiteSupremacy.isBlacklightBoss(killer) || titanTier(killer) >= 1);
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

            ApexWorldData world = ApexWorldData.get(sp.server);
            int curStage = Math.max(evo.stage(), world.stage());
            long now = sp.server.overworld().getGameTime();
            int targetStage = evaluateStage(curStage, evo.plunderStacks(), evo.absorbedGeneMass(),
                    evo.externalEliteKills(), evo.externalBossKills(), world.ecosystemGeneMass(),
                    now - world.lastStageUpAt());
            if (targetStage > curStage) {
                evo.setStage(targetStage);
                if (targetStage > world.stage()) {
                    world.setStage(targetStage, now);
                    ApexService.broadcastWorld(sp.server, true, false);
                }
                sp.displayClientMessage(Component.translatable("message.blacklight.apex.stage_up", targetStage), false);
            } else if (world.stage() > evo.stage()) {
                evo.setStage(world.stage());
            }
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
        } else if (isApexTitan(killer) && killer.level() instanceof ServerLevel sl) {
            awardEcosystemEvolution(sl, evolutionMassForMaxHp(victimMax, external, vanillaBoss, consumed));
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
        BOSS_ADAPTATION.clear();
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
        applyPlunderAttributes(player, evo != null ? evo.plunderStacks() : 0);
    }

    public static void applyPlunderAttributes(ServerPlayer player, int rawStacks) {
        if (player == null || isFakePlayer(player)) return;
        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();
        int stacks = Mth.clamp(rawStacks, 0, ApexEvolutionState.MAX_PLUNDER_STACKS);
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
        if (stacks <= 0) {
            CombatScale.modifier(
                    player.getAttribute(Attributes.MAX_ABSORPTION),
                    SHIELD_CAP_ID,
                    0.0D,
                    AttributeModifier.Operation.ADD_VALUE);
        }
        CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
    }

    public static boolean isRetaliationReady(LivingEntity entity) {
        if (entity == null || isFakePlayer(entity)) return false;
        long now = worldClock(entity);
        if (entity instanceof ServerPlayer sp) {
            return now >= sp.getData(ModAttachments.APEX_EVOLUTION).retaliationCooldownUntil();
        }
        return now >= entity.getPersistentData().getLong(BOSS_RETALIATE_CD_TAG);
    }

    private static void markRetaliationUsed(LivingEntity entity) {
        if (entity == null || isFakePlayer(entity)) return;
        long until = worldClock(entity) + RETALIATION_COOLDOWN_TICKS;
        if (entity instanceof ServerPlayer sp) {
            ApexEvolutionState evo = sp.getData(ModAttachments.APEX_EVOLUTION).copy();
            evo.setRetaliationCooldownUntil(until);
            sp.setData(ModAttachments.APEX_EVOLUTION, evo);
        } else {
            entity.getPersistentData().putLong(BOSS_RETALIATE_CD_TAG, until);
        }
    }

    public static void triggerExternalTamperRetaliation(LivingEntity defender) {
        if (defender == null || isFakePlayer(defender) || defender.level().isClientSide || RETALIATING.get()
                || !(defender.level() instanceof ServerLevel sl) || effectiveStage(defender) < 5
                || !isRetaliationReady(defender)) {
            return;
        }
        LivingEntity nearest = sl.getEntitiesOfClass(LivingEntity.class, defender.getBoundingBox().inflate(16.0D),
                        e -> e != defender && e.isAlive() && !(e instanceof Player)
                                && !(e instanceof net.minecraft.world.entity.OwnableEntity own && own.getOwnerUUID() != null)
                                && !(e instanceof Animal && !(e instanceof Enemy) && !ParasiteSupremacy.isParasiteEntity(e))
                                && !ParasiteSupremacy.isBlacklightUnit(e)
                                && (CrossModDamageRules.externalNamespace(ParasiteSupremacy.entityNamespace(e))
                                || ParasiteSupremacy.isParasiteEntity(e)))
                .stream()
                .min(Comparator.comparingDouble(defender::distanceToSqr))
                .orElse(null);
        if (nearest == null) {
            return;
        }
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
            float healAmt = (!(defender instanceof Player) && (ParasiteSupremacy.isBlacklightBoss(defender) || titanTier(defender) >= 1))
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
                boolean hurtAccepted = ParasiteSupremacy.hurt(attacker, dmgSrc, reflect);
                if (attacker.isAlive() && !com.codex.blacklight.combat.ConsumeLastChance.awaitingFinisher(attacker)
                        && (!hurtAccepted || !ParasiteSupremacy.shouldBoostApexHit(attacker, dmgSrc))) {
                    ApexNecrosisHandler.applyHit(attacker, defender, dmgSrc, 5, reflect);
                }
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

        if (living instanceof Mob boss && (ParasiteSupremacy.isBlacklightBoss(boss) || titanTier(boss) >= 2)
                && boss.getTarget() != null && effectiveStage(boss) >= 5) {
            ApexDomainPulse.trigger(boss, false);
        }
    }
}
