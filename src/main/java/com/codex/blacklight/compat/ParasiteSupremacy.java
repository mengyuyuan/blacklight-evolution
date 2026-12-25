package com.codex.blacklight.compat;

import com.codex.blacklight.combat.ConsumeContactDamage;
import com.codex.blacklight.combat.CrossModCombat;
import com.codex.blacklight.combat.CrossModDamageRules;
import com.codex.blacklight.combat.QuillHarvest;
import com.codex.blacklight.config.CrossModCombatConfig;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlacklightHydra;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlacklightSupremeHunter;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.GoddessEmplacement;
import com.codex.blacklight.entity.GreeneTendrilPod;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeInfection;
import com.codex.blacklight.infection.TissueCompetition;
import com.codex.blacklight.mixin.LivingDeathAccess;
import com.codex.blacklight.power.PrototypeMetabolism;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Cross-mod parasite immunity, forced-conversion prevention, and 6x apex offense/cap piercing.
 * Pure registry/stack checks require no hard dependency on any external parasite mod.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ParasiteSupremacy {
    @FunctionalInterface
    public interface HurtInvocation {
        boolean invoke(DamageSource source, float amount);
    }

    private static final ThreadLocal<java.util.Set<LivingEntity>> ACTIVE_HURT_TARGETS =
            ThreadLocal.withInitial(() -> java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
    private static final ThreadLocal<LivingEntity> HEALTH_WRITE_TARGET = new ThreadLocal<>();
    private record PendingApexHit(LivingEntity target, float boostedAmount) {}
    private static final ThreadLocal<PendingApexHit> PENDING_APEX = new ThreadLocal<>();

    private static final String[] PARASITE_NAMESPACES = {
        "srparasites", "srpc", "srp", "srpsystem", "parasite", "surviveandrun",
        "spore", "phayriosis", "sculkhorde", "sculk_horde", "sculk",
        "epca", "end_parasitize", "mutationcraft",
        "fromanotherworld", "flesh", "prion", "fungal", "coth", "hive"
    };

    private static final String[] BLOCKED_EFFECT_KEYWORDS = {
        "coth", "call_of_the_hive", "call_ofthe_hive", "hive", "parasit", "para_curse",
        "infect", "mycel", "spore", "sculk", "viral", "assimil", "convert",
        "flesh", "prion", "infest", "corrupt", "plague", "blight", "marker",
        "leech", "larva", "worm", "host", "swarm", "mutat", "mutagen",
        "symbiosis", "erosion", "diseased", "reborn", "boom", "nude",
        "寄群", "寄生", "虫咒", "归寄", "诱变", "共生", "菌群", "侵蚀"
    };

    private static final StackWalker WALKER = StackWalker.getInstance();
    private static final java.util.Map<net.minecraft.world.entity.EntityType<?>, String> ENTITY_NS_CACHE = new ConcurrentHashMap<>();
    private static final java.util.Map<net.minecraft.world.entity.EntityType<?>, Boolean> PARASITE_TYPE_CACHE = new ConcurrentHashMap<>();
    private static final java.util.Map<MobEffect, Boolean> BLOCKED_EFFECT_NORMAL = new ConcurrentHashMap<>();
    private static final java.util.Map<MobEffect, Boolean> BLOCKED_EFFECT_BOSS = new ConcurrentHashMap<>();

    private ParasiteSupremacy() {}

    public static String entityNamespace(Entity entity) {
        if (entity == null) return "minecraft";
        var type = entity.getType();
        String cached = ENTITY_NS_CACHE.get(type);
        if (cached != null) return cached;
        String ns = BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace();
        ENTITY_NS_CACHE.putIfAbsent(type, ns);
        return ns;
    }

    public static boolean isParasiteNamespace(String namespace) {
        if (namespace == null || namespace.isEmpty()
                || namespace.equals("minecraft") || namespace.equals("blacklight")) {
            return false;
        }
        String lower = namespace.toLowerCase(Locale.ROOT);
        for (String marker : PARASITE_NAMESPACES) {
            if (lower.contains(marker)) return true;
        }
        return false;
    }

    public static boolean isParasiteEntity(Entity entity) {
        if (entity == null) return false;
        var type = entity.getType();
        Boolean cached = PARASITE_TYPE_CACHE.get(type);
        if (cached != null) return cached;
        boolean result = isParasiteNamespace(entityNamespace(entity));
        PARASITE_TYPE_CACHE.putIfAbsent(type, result);
        return result;
    }

    public static boolean isBlacklightBoss(Entity entity) {
        if (entity instanceof EncounterMob
                || entity instanceof BlacklightSupremeHunter
                || entity instanceof BlacklightHydra
                || entity instanceof BlacklightHive
                || entity instanceof GoddessEmplacement
                || entity instanceof GreeneTendrilPod) {
            return true;
        }
        if (entity instanceof BlacklightInfectedHost host) {
            return host.hasMultipartBody() || host.isEvolved() || host.devourerIdentity() || host.bossProfile() != null;
        }
        return false;
    }

    public static boolean isBlacklightUnit(Entity entity) {
        if (!(entity instanceof LivingEntity living)) return false;
        if (entityNamespace(living).equals("blacklight")) return true;
        if (living instanceof Player player && PrototypeMetabolism.active(player)) return true;
        return NativeInfection.active(living);
    }

    public static boolean isBlockedEffectId(ResourceLocation id, String descriptionId,
                                            MobEffectCategory category, boolean isBoss) {
        String ns = id == null ? "" : id.getNamespace();
        if (ns.equals("minecraft") || ns.equals("blacklight")) {
            return false;
        }
        if (isBoss && category == MobEffectCategory.HARMFUL) {
            return true;
        }
        if (category == MobEffectCategory.BENEFICIAL) {
            return false;
        }
        if (isParasiteNamespace(ns)) {
            return true;
        }
        String combined = ((id == null ? "" : id.toString()) + " " + (descriptionId == null ? "" : descriptionId))
                .toLowerCase(Locale.ROOT);
        for (String keyword : BLOCKED_EFFECT_KEYWORDS) {
            if (combined.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    public static boolean blockedExternalEffect(LivingEntity target, MobEffectInstance instance) {
        if (target == null || instance == null || !CrossModCombatConfig.value(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION)) {
            return false;
        }
        if (!isBlacklightUnit(target)) return false;
        MobEffect effect = instance.getEffect().value();
        boolean boss = isBlacklightBoss(target);
        var cache = boss ? BLOCKED_EFFECT_BOSS : BLOCKED_EFFECT_NORMAL;
        Boolean cached = cache.get(effect);
        if (cached != null) return cached;
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
        boolean result = isBlockedEffectId(id, effect.getDescriptionId(), effect.getCategory(), boss);
        cache.putIfAbsent(effect, result);
        return result;
    }

    public static void purgeBlockedEffects(LivingEntity target) {
        if (target == null || target.level().isClientSide) return;
        var active = target.getActiveEffects();
        if (active.isEmpty() || !CrossModCombatConfig.value(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION)
                || !isBlacklightUnit(target)) {
            return;
        }
        boolean boss = isBlacklightBoss(target);
        var cache = boss ? BLOCKED_EFFECT_BOSS : BLOCKED_EFFECT_NORMAL;
        List<net.minecraft.core.Holder<MobEffect>> toRemove = null;
        for (MobEffectInstance inst : active) {
            MobEffect effect = inst.getEffect().value();
            Boolean blocked = cache.get(effect);
            if (blocked == null) {
                ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
                blocked = isBlockedEffectId(id, effect.getDescriptionId(), effect.getCategory(), boss);
                cache.putIfAbsent(effect, blocked);
            }
            if (blocked) {
                if (toRemove == null) toRemove = new ArrayList<>(4);
                toRemove.add(inst.getEffect());
            }
        }
        if (toRemove != null) {
            for (var eff : toRemove) target.removeEffect(eff);
        }
    }

    // Some modded mobs override remove/setHealth for local cleanup. Only walk past
    // that exact receiver hierarchy, then still check who actually requested the write.
    static boolean isEntityForwarder(Class<? extends Entity> target, String owner, String method, boolean healthWrite) {
        if (healthWrite ? !(method.equals("setHealth") || method.equals("m_21153_"))
                : !(method.equals("remove") || method.equals("m_142687_")
                        || method.equals("discard") || method.equals("m_146870_"))) return false;
        for (Class<?> type = target; type != null && type != Entity.class; type = type.getSuperclass()) {
            if (type.getName().equals(owner)) return true;
        }
        return false;
    }

    private static int classifyFrame(String cls, String method, boolean allowActuallyHurt, Class<? extends Entity> target) {
        if (cls.equals(ParasiteSupremacy.class.getName())
                || cls.startsWith("com.codex.blacklight.mixin.")
                || method.startsWith("handler$") || method.startsWith("redirect$") || method.startsWith("modify$")) {
            return 0; // continue
        }
        if ((cls.startsWith("net.minecraft.world.entity.") || cls.startsWith("com.codex.blacklight.entity."))
                && (method.equals("remove") || method.equals("m_142687_")
                        || method.equals("discard") || method.equals("m_146870_")
                        || method.equals("setHealth") || method.equals("m_21153_"))) {
            return 0; // continue
        }
        if (cls.startsWith("com.codex.blacklight.")) {
            return -1; // false
        }
        if (allowActuallyHurt) {
            // This exact player write belongs to an attack with its own totem/death
            // checks. Treating it as a conversion fires retaliation before those checks.
            if (cls.equals("com.mega.revelationfix.util.entity.EntityActuallyHurt")
                    && method.equals("actuallyHurt0") && (target == null || Player.class.isAssignableFrom(target))) {
                return -1;
            }
            if (cls.equals("net.minecraft.world.entity.LivingEntity")
                    && (method.equals("actuallyHurt") || method.equals("m_6475_") || method.equals("die") || method.equals("m_6667_") || method.equals("readAdditionalSaveData") || method.equals("m_7378_"))) {
                return -1;
            }
            if (cls.equals("net.minecraft.world.entity.Mob") && (method.equals("readAdditionalSaveData") || method.equals("m_7378_"))) {
                return -1;
            }
            if (cls.equals("net.minecraft.world.entity.Entity") && (method.equals("load") || method.equals("m_20258_") || method.equals("kill") || method.equals("m_6074_"))) {
                return -1;
            }
            if (cls.startsWith("net.minecraft.server.commands.")) {
                return -1;
            }
        } else {
            if (cls.equals("net.minecraft.world.entity.Mob") && (method.equals("checkDespawn") || method.equals("m_6043_"))) {
                return -1;
            }
            if (cls.equals("net.minecraft.world.entity.Entity") && (method.equals("kill") || method.equals("m_6074_"))) {
                return -1;
            }
            if (cls.startsWith("net.minecraft.server.commands.")
                    || cls.startsWith("net.minecraft.server.level.ServerChunkCache")
                    || cls.startsWith("net.minecraft.server.level.ChunkMap")) {
                return -1;
            }
        }
        if (cls.startsWith("net.minecraft.server.") && !cls.startsWith("net.minecraft.server.level.ServerLevel")) {
            return -1;
        }
        if (cls.startsWith("net.neoforged.bus.") || cls.startsWith("net.minecraftforge.eventbus.") || cls.equals("java.lang.Thread")) {
            return -1;
        }
        boolean knownSystem = cls.startsWith("net.minecraft.") || cls.startsWith("com.mojang.")
                || cls.startsWith("java.") || cls.startsWith("javax.") || cls.startsWith("jdk.") || cls.startsWith("sun.")
                || cls.startsWith("org.spongepowered.") || cls.startsWith("com.llamalad7.")
                || cls.startsWith("net.neoforged.") || cls.startsWith("net.minecraftforge.")
                || cls.startsWith("software.bernie.geckolib.");
        if (knownSystem || isEntityForwarder(target, cls, method, allowActuallyHurt)) return 0;
        return 1; // external tamper
    }

    public static boolean isExternalConversionCaller(List<String> frames, boolean allowActuallyHurt) {
        if (frames == null || frames.isEmpty()) return false;
        for (String frame : frames) {
            int sep = frame.indexOf('#');
            String cls = sep >= 0 ? frame.substring(0, sep) : frame;
            String method = sep >= 0 ? frame.substring(sep + 1) : "";
            int verdict = classifyFrame(cls, method, allowActuallyHurt, null);
            if (verdict != 0) return verdict > 0;
        }
        return false;
    }

    private static boolean isExternalConversionCallerLive(LivingEntity target, boolean allowActuallyHurt) {
        return WALKER.walk(stream -> {
            var it = stream.limit(28).iterator();
            while (it.hasNext()) {
                var f = it.next();
                int verdict = classifyFrame(f.getClassName(), f.getMethodName(), allowActuallyHurt, target.getClass());
                if (verdict != 0) return verdict > 0;
            }
            return false;
        });
    }

    public static boolean blockExternalDiscard(Entity entity, Entity.RemovalReason reason) {
        if (reason != Entity.RemovalReason.DISCARDED || !(entity instanceof LivingEntity living)) return false;
        if (living.level() == null || living.level().isClientSide || !living.isAlive() || living.getHealth() <= 0F) return false;
        if (!CrossModCombatConfig.value(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION) || !isBlacklightUnit(living)) return false;
        if (isExternalConversionCallerLive(living, false)) {
            com.codex.blacklight.apex.ApexVirusEngine.triggerExternalTamperRetaliation(living);
            return true;
        }
        return false;
    }

    public static boolean blockExternalLethalHealthWrite(LivingEntity entity, float nextHealth) {
        if (nextHealth > 0F || HEALTH_WRITE_TARGET.get() == entity) return false;
        if (entity.level() == null || entity.level().isClientSide || !entity.isAlive() || entity.getHealth() <= 0F) return false;
        if (!CrossModCombatConfig.value(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION) || !isBlacklightUnit(entity)) return false;
        if (isExternalConversionCallerLive(entity, true)) {
            // Some conversion helpers call die() even if this write was denied.
            com.codex.blacklight.power.DeathProtection.confirmSurvival(entity);
            com.codex.blacklight.apex.ApexVirusEngine.triggerExternalTamperRetaliation(entity);
            return true;
        }
        return false;
    }

    public static void executeBypassingFakeDeath(LivingEntity target, LivingEntity attacker) {
        if (target == null || target.level() == null || target.level().isClientSide || target instanceof Player || target.isRemoved()) return;
        LivingEntity prevWrite = HEALTH_WRITE_TARGET.get();
        HEALTH_WRITE_TARGET.set(target);
        try {
            target.setAbsorptionAmount(0F);
            target.setHealth(0F);
        } finally {
            if (prevWrite == null) HEALTH_WRITE_TARGET.remove();
            else HEALTH_WRITE_TARGET.set(prevWrite);
        }
        DamageSource src = attacker != null
                ? (attacker instanceof Player p ? target.level().damageSources().playerAttack(p) : target.level().damageSources().mobAttack(attacker))
                : target.level().damageSources().genericKill();
        target.die(new ApexAttackSource(src));
        if (target.isAlive() && !target.isRemoved()) {
            prevWrite = HEALTH_WRITE_TARGET.get();
            HEALTH_WRITE_TARGET.set(target);
            try {
                target.setAbsorptionAmount(0F);
                target.setHealth(0F);
            } finally {
                if (prevWrite == null) HEALTH_WRITE_TARGET.remove();
                else HEALTH_WRITE_TARGET.set(prevWrite);
            }
            target.remove(Entity.RemovalReason.KILLED);
        }
    }

    private static boolean isApexEntity(Entity entity) {
        if (entity == null) return false;
        return isBlacklightBoss(entity) || entity instanceof Player p && PrototypeMetabolism.active(p);
    }

    public static boolean apexAttacker(DamageSource source) {
        if (source == null || CrossModCombat.administrative(source)
                || source.is(QuillHarvest.DRAIN) || source.is(ConsumeContactDamage.TYPE)) {
            return false;
        }
        return isApexEntity(source.getEntity()) || isApexEntity(source.getDirectEntity());
    }

    public static boolean shouldBoostApexHit(LivingEntity target, DamageSource source) {
        return target != null && !target.level().isClientSide && !(target instanceof Player)
                && CrossModDamageRules.externalNamespace(entityNamespace(target))
                && apexAttacker(source)
                && !com.codex.blacklight.combat.BossSkillDamage.useBossRules(target, source);
    }

    public static double apexMultiplier() {
        return CrossModCombatConfig.value(CrossModCombatConfig.APEX_EXTERNAL_DAMAGE_MULTIPLIER);
    }

    private static DamageSource wrapApexSource(DamageSource source) {
        if (source instanceof CrossModCombat.NativeAttackSource) {
            return source;
        }
        // Bosses & Prototypes should pierce external armor/effects/shields on 6x hits even if externalTrueDamage is false.
        if (CrossModCombatConfig.value(CrossModCombatConfig.APEX_PIERCE_DAMAGE_CAPS)) {
            return new ApexAttackSource(source);
        }
        return CrossModCombat.offensiveSource(source);
    }

    private static final Set<String> LOGGED_FOREIGN_HURT_NPES = ConcurrentHashMap.newKeySet();

    private static boolean invokeHurtSafely(HurtInvocation directCall, DamageSource source, float amount) {
        try {
            return directCall.invoke(source, amount);
        } catch (NullPointerException npe) {
            StackTraceElement[] trace = npe.getStackTrace();
            if (trace != null && trace.length > 0) {
                String cls = trace[0].getClassName();
                if (!cls.startsWith("com.codex.blacklight.")
                        && !cls.startsWith("net.minecraft.")
                        && !cls.startsWith("net.neoforged.")
                        && !cls.startsWith("net.minecraftforge.")) {
                    String key = cls + "#" + trace[0].getMethodName() + ":" + trace[0].getLineNumber();
                    if (LOGGED_FOREIGN_HURT_NPES.add(key)) {
                        com.codex.blacklight.BlacklightNeoMod.LOGGER.warn(
                                "Suppressed third-party NullPointerException during Mob hurt dispatch at {} to prevent server crash",
                                key, npe);
                    }
                    return false;
                }
            }
            throw npe;
        }
    }

    /** Dispatches an attack from an Apex attacker so 6x scaling and cap-bypassing apply before foreign Entity.hurt overrides. */
    public static boolean hurt(Entity target, DamageSource source, float amount) {
        return target != null && dispatchApexHurt(target, source, amount, target::hurt);
    }

    public static boolean dispatchApexHurt(Entity rawTarget, DamageSource source, float rawAmount, HurtInvocation directCall) {
        if (!(rawTarget instanceof LivingEntity living) || ACTIVE_HURT_TARGETS.get().contains(living) || !shouldBoostApexHit(living, source)) {
            return invokeHurtSafely(directCall, source, rawAmount);
        }
        LivingEntity atk = source.getEntity() instanceof LivingEntity le ? le
                : (source.getDirectEntity() instanceof LivingEntity de ? de : null);
        float boosted = CrossModDamageRules.multiply(rawAmount, com.codex.blacklight.apex.ApexVirusEngine.offenseMultiplier(atk, living));
        DamageSource wrapped = wrapApexSource(source);
        float beforePool = Math.max(0F, living.getHealth()) + Math.max(0F, living.getAbsorptionAmount());
        int beforeInvuln = living.invulnerableTime;
        boolean wasAwaitingFinisher = com.codex.blacklight.combat.ConsumeLastChance.awaitingFinisher(living);
        PendingApexHit previous = PENDING_APEX.get();
        PendingApexHit token = new PendingApexHit(living, boosted);
        PENDING_APEX.set(token);
        boolean accepted;
        try {
            accepted = invokeHurtSafely(directCall, wrapped, boosted);
        } finally {
            if (previous == null) {
                PENDING_APEX.remove();
            } else {
                PENDING_APEX.set(previous);
            }
        }
        // Fallback when a foreign subclass overrides hurt() and skips super.hurt() entirely without consuming the token.
        if (!accepted && !living.isRemoved() && living.isAlive() && isParasiteEntity(living)
                && living.getHealth() + living.getAbsorptionAmount() >= beforePool - 0.5F
                && CrossModCombatConfig.value(CrossModCombatConfig.APEX_PIERCE_DAMAGE_CAPS)
                && !com.codex.blacklight.combat.ConsumeLastChance.isBlockedSameAttack(living, wrapped)) {
            accepted = pierceAndInfect(living, wrapped, boosted, beforePool, beforeInvuln, false, wasAwaitingFinisher);
        }
        return accepted;
    }

    public static boolean applyApexHit(LivingEntity target, DamageSource source, float amount, HurtInvocation originalHurt) {
        if (ACTIVE_HURT_TARGETS.get().contains(target)) {
            return originalHurt.invoke(source, amount);
        }
        PendingApexHit pending = PENDING_APEX.get();
        float boosted;
        if (pending != null && pending.target() == target) {
            PENDING_APEX.remove();
            boosted = pending.boostedAmount();
        } else {
            LivingEntity atk = source.getEntity() instanceof LivingEntity le ? le
                    : (source.getDirectEntity() instanceof LivingEntity de ? de : null);
            boosted = CrossModDamageRules.multiply(amount, com.codex.blacklight.apex.ApexVirusEngine.offenseMultiplier(atk, target));
        }
        DamageSource wrapped = wrapApexSource(source);
        float beforePool = Math.max(0F, target.getHealth()) + Math.max(0F, target.getAbsorptionAmount());
        int beforeInvuln = target.invulnerableTime;
        boolean wasAwaitingFinisher = com.codex.blacklight.combat.ConsumeLastChance.awaitingFinisher(target);
        var active = ACTIVE_HURT_TARGETS.get();
        boolean added = active.add(target);
        boolean accepted;
        try {
            accepted = originalHurt.invoke(wrapped, boosted);
        } finally {
            if (added) active.remove(target);
        }
        return pierceAndInfect(target, wrapped, boosted, beforePool, beforeInvuln, accepted, wasAwaitingFinisher);
    }

    private static boolean pierceAndInfect(LivingEntity target, DamageSource wrapped, float boosted, float beforePool, int beforeInvuln, boolean accepted, boolean wasAwaitingFinisher) {
        if (!wasAwaitingFinisher && com.codex.blacklight.combat.ConsumeLastChance.awaitingFinisher(target)) {
            return true;
        }
        if (com.codex.blacklight.combat.ConsumeLastChance.isBlockedSameAttack(target, wrapped)) {
            return false;
        }
        if (boosted <= 0F || target.isRemoved() || !target.isAlive()
                || target.isInvulnerableTo(wrapped)) {
            return accepted;
        }
        float afterPool = Math.max(0F, target.getHealth()) + Math.max(0F, target.getAbsorptionAmount());
        float actualDealt = Math.max(0F, beforePool - afterPool);
        if (CrossModCombatConfig.value(CrossModCombatConfig.APEX_PIERCE_DAMAGE_CAPS)) {
            if (beforeInvuln > 10 && !accepted && ((LivingDeathAccess)target).blacklight$lastHurt() >= boosted) {
                return false;
            }
            if (!accepted && !isParasiteEntity(target)) {
                return false;
            }
            float missing = boosted - actualDealt;
            if (missing > 0.5F) {
                float absorb = Math.max(0F, target.getAbsorptionAmount());
                if (absorb > 0F) {
                    float usedAbsorb = Math.min(absorb, missing);
                    target.setAbsorptionAmount(absorb - usedAbsorb);
                    missing -= usedAbsorb;
                }
                if (missing > 0F) {
                    float nextHp = Math.max(0F, target.getHealth() - missing);
                    if (nextHp <= 0F && !wasAwaitingFinisher
                            && com.codex.blacklight.combat.ConsumeLastChance.tryInterceptLethalBypass(target, wrapped)) {
                        target.invulnerableTime = Math.max(target.invulnerableTime, 10);
                        return true;
                    }
                    LivingEntity prevWrite = HEALTH_WRITE_TARGET.get();
                    HEALTH_WRITE_TARGET.set(target);
                    try {
                        target.setHealth(nextHp);
                    } finally {
                        if (prevWrite == null) HEALTH_WRITE_TARGET.remove();
                        else HEALTH_WRITE_TARGET.set(prevWrite);
                    }
                    if (nextHp <= 0F && !target.isRemoved() && !((LivingDeathAccess) target).blacklight$deathAccepted()) {
                        target.die(wrapped);
                    }
                }
                target.invulnerableTime = Math.max(target.invulnerableTime, 10);
                accepted = true;
            }
        }
        if (accepted && target.isAlive()) {
            LivingEntity atk = wrapped.getEntity() instanceof LivingEntity le ? le
                    : (wrapped.getDirectEntity() instanceof LivingEntity de ? de : null);
            int stage = com.codex.blacklight.apex.ApexVirusEngine.effectiveStage(atk);
            if (stage >= 4) {
                com.codex.blacklight.apex.ApexNecrosisHandler.applyHit(target, atk, wrapped, stage, Math.max(actualDealt, boosted));
            }
        }
        if (accepted && target.isAlive() && isParasiteEntity(target)
                && target.getHealth() + target.getAbsorptionAmount() < beforePool) {
            BlacklightInfectionSystem.tryContact(target, wrapped);
        }
        return accepted;
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide || !(entity instanceof LivingEntity living) || !living.isAlive()) return;
        if ((living.tickCount & 7) == 0 && CrossModCombatConfig.value(CrossModCombatConfig.IMMUNE_EXTERNAL_CONVERSION)
                && !living.getActiveEffects().isEmpty() && isBlacklightUnit(living)) {
            purgeBlockedEffects(living);
        }
        if (living instanceof Mob mob && NativeInfection.active(mob) && mob.level() instanceof ServerLevel) {
            LivingEntity current = mob.getTarget();
            if (current != null && BlacklightInfectionSystem.isInfected(current) && !TissueCompetition.contender(mob, current)) {
                mob.setTarget(null);
                current = null;
            }
            // A horde can arrive on the same tick. Distribute the once-per-second
            // fallback search while keeping the original 20-block area and nearest prey.
            if (current == null && !mob.isNoAi() && (mob.tickCount + mob.getId()) % 20 == 0 && isParasiteEntity(mob)) {
                Mob prey = null;
                double best = Double.POSITIVE_INFINITY;
                for (Mob candidate : mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(20.0D),
                        cand -> cand != mob && cand.isAlive() && (cand instanceof Enemy || isParasiteEntity(cand)))) {
                    double distance = mob.distanceToSqr(candidate);
                    if (distance < best && !BlacklightInfectionSystem.isInfected(candidate) && mob.canAttack(candidate)) {
                        best = distance;
                        prey = candidate;
                    }
                }
                if (prey != null) mob.setTarget(prey);
            }
        }
    }

    @SubscribeEvent
    public static void onTargetChange(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) return;
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next != null && NativeInfection.active(mob) && BlacklightInfectionSystem.isInfected(next)
                && !TissueCompetition.contender(mob, next)) {
            event.setNewAboutToBeSetTarget(null);
        }
    }

    private static final class ApexAttackSource extends CrossModCombat.NativeAttackSource {
        ApexAttackSource(DamageSource original) {
            super(original, true);
        }
    }
}
