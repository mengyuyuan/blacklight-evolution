package com.codex.blacklight.disguise;

import com.codex.blacklight.apex.ApexMorphLimits;
import com.codex.blacklight.apex.ApexVirusEngine;
import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeTissue;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Live Symbiont Body Manager for Forge 1.20.1.
 */
@EventBusSubscriber(modid = "blacklight")
public final class MorphBodyManager {
    public static final String BODY_TAG = "BlacklightMorphBody";
    public static final String OWNER_TAG = "BlacklightMorphOwner";
    public static final String AIM_TAG = "BlacklightMorphAimTarget";

    private static final ResourceLocation MORPH_HP_ID = new ResourceLocation("blacklight", "morph_max_health");
    private static final ResourceLocation MORPH_ATK_ID = new ResourceLocation("blacklight", "morph_attack_damage");
    private static final ResourceLocation MORPH_ARMOR_ID = new ResourceLocation("blacklight", "morph_armor");
    private static final ResourceLocation MORPH_TOUGH_ID = new ResourceLocation("blacklight", "morph_armor_toughness");
    private static final ResourceLocation MORPH_SPEED_ID = new ResourceLocation("blacklight", "morph_movement_speed");
    private static final ResourceLocation MORPH_KB_ID = new ResourceLocation("blacklight", "morph_knockback_resistance");
    private static final ResourceLocation MORPH_STEP_ID = new ResourceLocation("blacklight", "morph_step_height");
    private static final ResourceLocation MORPH_ENTITY_REACH_ID = new ResourceLocation("blacklight", "morph_entity_reach");
    private static final ResourceLocation MORPH_BLOCK_REACH_ID = new ResourceLocation("blacklight", "morph_block_reach");

    private record BodyRecord(Mob body, DisguiseIdentity identity, Map<String, Goal> skillGoals,
                              MorphMovementProfile.Capabilities capabilities, MorphImpact impact) {}
    private record GoalFieldMeta(java.lang.reflect.Field field, boolean seeTime, boolean isLong) {}

    private static final List<java.lang.reflect.Field> BRAIN_MAP_FIELDS = computeBrainMapFields();
    private static final Map<Class<?>, List<GoalFieldMeta>> GOAL_COOLDOWN_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<java.lang.reflect.Method>> BODY_ANIM_METHODS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<java.lang.reflect.Field>> BODY_ANIM_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<java.lang.reflect.Method>> BODY_SET_ANIM_METHODS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> BODY_SET_ANIM_TICK_METHOD = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> BODY_GET_ANIM_TICK_METHOD = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> BODY_SET_STATE_METHOD = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> BODY_GET_STATE_METHOD = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> ANIM_PACKET_METHOD = new ConcurrentHashMap<>();

    private static final class ActiveGoalRun {
        final ServerPlayer player;
        final Mob body;
        final Goal goal;
        final LivingEntity target;
        int ticksLeft;
        int elapsed;

        ActiveGoalRun(ServerPlayer player, Mob body, Goal goal, LivingEntity target, int ticksLeft) {
            this.player = player;
            this.body = body;
            this.goal = goal;
            this.target = target;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class ActiveBehaviorRun {
        final ServerPlayer player;
        final Mob body;
        final net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity> behavior;
        final LivingEntity target;
        int ticksLeft;

        ActiveBehaviorRun(ServerPlayer player, Mob body, net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity> behavior,
                          LivingEntity target, int ticksLeft) {
            this.body = body;
            this.player = player;
            this.behavior = behavior;
            this.target = target;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class AimAnchorEntry {
        final LivingEntity dummy;
        long expiresAt;

        AimAnchorEntry(LivingEntity dummy, long expiresAt) {
            this.dummy = dummy;
            this.expiresAt = expiresAt;
        }
    }

    private static final Map<UUID, BodyRecord> ACTIVE_BODIES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> CAST_WINDOW_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, java.util.concurrent.atomic.AtomicInteger> CAST_SPAWN_COUNTS = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveGoalRun> ACTIVE_GOALS = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveBehaviorRun> ACTIVE_BEHAVIORS = new ConcurrentHashMap<>();
    private static final Map<UUID, AimAnchorEntry> AIM_ANCHORS = new ConcurrentHashMap<>();
    private static final Map<UUID, float[]> MORPH_HEALTH_SNAPSHOT = new ConcurrentHashMap<>();
    private static final Set<UUID> APPLIED_STATS = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGIN_REFRESH_NOOP_TYPES = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> INTERNAL_TARGET_SET = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Entity> SPAWNING_BODY = new ThreadLocal<>();
    private static final ThreadLocal<UUID> ACTIVE_CAST_OWNER = new ThreadLocal<>();
    private static final ThreadLocal<Player> STEP_SOUND_OWNER = new ThreadLocal<>();

    private static volatile java.util.function.Predicate<Entity> clientProxyCheck = e -> false;
    private static volatile java.util.function.Predicate<Entity> clientLocalBodyCheck = e -> false;
    private static volatile java.util.function.Function<Player, Mob> clientBodyLookup = p -> null;

    private MorphBodyManager() {}

    public static void registerClientChecks(java.util.function.Predicate<Entity> proxyCheck,
            java.util.function.Predicate<Entity> localBodyCheck) {
        clientProxyCheck = proxyCheck != null ? proxyCheck : e -> false;
        clientLocalBodyCheck = localBodyCheck != null ? localBodyCheck : e -> false;
    }

    public static void registerClientBodyLookup(java.util.function.Function<Player, Mob> lookup) {
        clientBodyLookup = lookup != null ? lookup : p -> null;
    }

    public static boolean isAnyMorphProxy(Entity e) {
        if (e == null) return false;
        if (e instanceof net.minecraftforge.entity.PartEntity<?> part && part.getParent() != null) {
            e = part.getParent();
        } else if (e instanceof net.minecraft.world.entity.boss.EnderDragonPart part && part.parentMob != null) {
            e = part.parentMob;
        }
        if (isMorphBody(e) || isAimAnchor(e)) return true;
        return e.level() != null && e.level().isClientSide && clientProxyCheck.test(e);
    }

    public static boolean isLocalClientMorphBody(Entity e) {
        return e != null && e.level() != null && e.level().isClientSide && clientLocalBodyCheck.test(e);
    }

    public static boolean isMorphBody(Entity e) {
        return e != null && e.getPersistentData().getBoolean(BODY_TAG);
    }

    public static boolean isAimAnchor(Entity e) {
        return e != null && e.getPersistentData().getBoolean(AIM_TAG);
    }

    public static UUID ownerOf(Entity e) {
        if (e == null) return null;
        CompoundTag data = e.getPersistentData();
        return data.hasUUID(OWNER_TAG) ? data.getUUID(OWNER_TAG) : null;
    }

    public static Mob activeBody(Player player) {
        if (player == null) return null;
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        return rec != null && rec.body().isAlive() && !rec.body().isRemoved() ? rec.body() : null;
    }

    public static Mob activeBodyAnySide(Player player) {
        if (player == null || player.level() == null) return null;
        return player.level().isClientSide ? clientBodyLookup.apply(player) : activeBody(player);
    }

    public static Goal findSkillGoal(ServerPlayer player, String skillMeta) {
        if (player == null || skillMeta == null || skillMeta.isEmpty()) return null;
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        if (rec == null) return null;
        String cleanClass = skillMeta.endsWith(";gecko")
                ? skillMeta.substring(0, skillMeta.length() - ";gecko".length())
                : skillMeta;
        if (cleanClass.isEmpty()) return null;
        Goal exact = rec.skillGoals().get(cleanClass);
        if (exact != null) return exact;
        if (cleanClass.length() >= 80) {
            for (var entry : rec.skillGoals().entrySet()) {
                if (entry.getKey().startsWith(cleanClass)) return entry.getValue();
            }
        }
        String plainClass = MorphSkillExtractor.stripGoalDiscriminator(cleanClass);
        if (!plainClass.equals(cleanClass)) {
            Goal byPlain = rec.skillGoals().get(plainClass);
            if (byPlain != null) return byPlain;
        }
        if (!plainClass.contains(".")) {
            String needle = plainClass.toLowerCase(java.util.Locale.ROOT);
            for (var entry : rec.skillGoals().entrySet()) {
                String clsName = MorphSkillExtractor.stripGoalDiscriminator(entry.getKey());
                String inner = MorphSkillExtractor.innermostNamedClass(clsName);
                if (MorphSkillExtractor.isIgnoredGoal(clsName, inner)) continue;
                String innerLow = inner.toLowerCase(java.util.Locale.ROOT);
                if (innerLow.contains("castingspell")) continue;
                if (innerLow.contains(needle)) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    public static void markCastWindow(ServerPlayer player, long durationTicks) {
        if (player == null) return;
        long until = player.level().getGameTime() + Math.max(5L, durationTicks);
        CAST_WINDOW_UNTIL.merge(player.getUUID(), until, Math::max);
    }

    public static boolean isCastWindowActive(UUID ownerId, long now) {
        if (ownerId == null) return false;
        Long until = CAST_WINDOW_UNTIL.get(ownerId);
        return until != null && until >= now;
    }

    public static int castSpawnCount(UUID ownerId) {
        if (ownerId == null) return 0;
        var count = CAST_SPAWN_COUNTS.get(ownerId);
        return count != null ? count.get() : 0;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void setMorphTarget(Mob body, LivingEntity target) {
        if (body == null) return;
        boolean prev = INTERNAL_TARGET_SET.get();
        INTERNAL_TARGET_SET.set(Boolean.TRUE);
        try {
            body.setTarget(target);
            var brain = body.getBrain();
            if (brain != null && brain.checkMemory(
                    net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET,
                    net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED)) {
                if (target != null) {
                    ((net.minecraft.world.entity.ai.Brain) brain).setMemory(
                            net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET, target);
                } else {
                    brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            INTERNAL_TARGET_SET.set(prev);
        }
    }

    public static Player stepSoundOwner() {
        return STEP_SOUND_OWNER.get();
    }

    public static void runWithStepSoundOwner(Player owner, Runnable action) {
        if (owner == null || action == null) return;
        Player prev = STEP_SOUND_OWNER.get();
        STEP_SOUND_OWNER.set(owner);
        try {
            action.run();
        } finally {
            if (prev == null) STEP_SOUND_OWNER.remove();
            else STEP_SOUND_OWNER.set(prev);
        }
    }

    public static void runWithCastOwner(UUID ownerId, Runnable action) {
        if (action == null) return;
        if (ownerId == null) {
            action.run();
            return;
        }
        UUID prev = ACTIVE_CAST_OWNER.get();
        ACTIVE_CAST_OWNER.set(ownerId);
        try {
            action.run();
        } finally {
            ACTIVE_CAST_OWNER.set(prev);
        }
    }

    public static void runGoal(ServerPlayer player, Mob body, Goal goal, LivingEntity target, int ticks) {
        runGoalWithFallback(player, body, goal, target, ticks, 0, -1.0F, null);
    }

    /** One authoritative cast per proxy. A new cast supersedes its predecessor without replaying it. */
    private static final Map<UUID, PendingCast> PENDING_CASTS = new ConcurrentHashMap<>();

    private static final ThreadLocal<PendingCast> CAST_CALLBACK = new ThreadLocal<>();

    private static final class PendingCast {
        final ServerPlayer player;
        final Mob body;
        final LivingEntity target;
        final Runnable fallback;
        final MorphCastWatch watch;
        boolean delivered;

        PendingCast(ServerPlayer player, Mob body, LivingEntity target, int ticks, Runnable fallback) {
            this.player = player;
            this.body = body;
            this.target = target;
            this.fallback = fallback;
            this.watch = new MorphCastWatch(ticks);
        }

        private static Map<Object, Integer> snapshot(LivingEntity entity) {
            if (entity == null || entity.getActiveEffects().isEmpty()) return Map.of();
            Map<Object, Integer> result = new HashMap<>();
            for (var effect : entity.getActiveEffects()) result.put(effect.getEffect(), effect.getAmplifier());
            return result;
        }

        private static boolean gainedEffect(LivingEntity entity, Map<Object, Integer> before) {
            if (entity == null) return false;
            for (var effect : entity.getActiveEffects()) {
                if (effect.getAmplifier() > before.getOrDefault(effect.getEffect(), -1)) return true;
            }
            return false;
        }

        void observe(Runnable callback) {
            Vec3 from = player.position(), initialVelocity = player.getDeltaMovement();
            float health = target == null ? -1 : target.getHealth() + target.getAbsorptionAmount();
            var targetEffects = snapshot(target);
            var playerEffects = snapshot(player);
            try {
                callback.run();
            } finally {
                // Measure changes only inside the matching callback. Walking, unrelated incoming
                // damage and a second skill from the same player must not confirm this cast.
                delivered |= player.position().distanceToSqr(from) > .01
                        || player.getDeltaMovement().distanceToSqr(initialVelocity) > .01
                        || gainedEffect(player, playerEffects) || gainedEffect(target, targetEffects)
                        || target != null && !isAimAnchor(target)
                        && target.getHealth() + target.getAbsorptionAmount() < health;
            }
        }
    }

    private static void runCastCallback(UUID owner, Runnable callback) {
        var cast = PENDING_CASTS.get(owner);
        if (cast == null || cast == CAST_CALLBACK.get()) {
            runWithCastOwner(owner, callback);
            return;
        }
        var previous = CAST_CALLBACK.get();
        CAST_CALLBACK.set(cast);
        try {
            cast.observe(() -> runWithCastOwner(owner, callback));
        } finally {
            if (previous == null) CAST_CALLBACK.remove();
            else CAST_CALLBACK.set(previous);
        }
    }

    static boolean impactCommitted(ServerPlayer player) {
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        return rec != null && (rec.impact().committed() || rec.impact().organ.committed());
    }

    static boolean beginOrgan(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        return rec != null && rec.body() == body && !rec.impact().active() && castAllowed(player, body, null)
                && rec.impact().organ.begin(player, body, rec.identity(), skill, charge);
    }

    static boolean beginImpact(ServerPlayer player, Mob body, MorphImpact.Move move, float charge) {
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        return rec != null && rec.body() == body && player.isAlive() && castAllowed(player, body, null)
                && rec.impact().begin(player, body, move, charge);
    }

    private static boolean castAllowed(ServerPlayer player, Mob body, LivingEntity target) {
        if (player == null || body == null || player.isRemoved() || player.isSpectator()
                || body.level() != player.level() || activeBody(player) != body
                || !DisguiseSystem.active(player) || DisguiseSystem.busy(player)
                || com.codex.blacklight.combat.ConsumeSystem.isHeldVictim(player)
                || com.codex.blacklight.combat.GoddessStruggle.controlling(player)) return false;
        if (target == null) return true;
        if (target.level() != player.level() || !target.isAlive() || target.isRemoved()) return false;
        if (isAimAnchor(target)) return player.getUUID().equals(ownerOf(target));
        return MorphSkillExecutor.isValidSkillTarget(player, target);
    }

    /** Track a reflected method, a spell, a behavior, or a goal through its actual server-side effect. */
    public static boolean runActionWithFallback(ServerPlayer player, Mob body, LivingEntity target, int ticks,
                                                 java.util.function.BooleanSupplier action, Runnable fallback) {
        if (action == null || !castAllowed(player, body, target)) return false;
        UUID owner = player.getUUID();
        PENDING_CASTS.remove(owner);
        stopControllers(owner);
        var cast = new PendingCast(player, body, target, ticks, fallback);
        PENDING_CASTS.put(owner, cast);
        boolean[] started = new boolean[1];
        try {
            runCastCallback(owner, () -> started[0] = action.getAsBoolean());
        } catch (RuntimeException | LinkageError failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Morph cast did not start", failure);
        }
        return checkCast(owner, cast, started[0], false);
    }

    private static boolean checkCast(UUID owner, PendingCast cast, boolean started, boolean advance) {
        if (PENDING_CASTS.get(owner) != cast) return false;
        boolean effective = cast.delivered;
        boolean valid = castAllowed(cast.player, cast.body, cast.target);
        boolean running = ACTIVE_GOALS.containsKey(owner) || ACTIVE_BEHAVIORS.containsKey(owner)
                || isModAnimationActive(cast.body);
        var decision = cast.watch.check(valid, effective, running, started, advance);
        if (decision == MorphCastWatch.Decision.WAIT) return true;
        if (decision == MorphCastWatch.Decision.CONFIRMED) return PENDING_CASTS.remove(owner, cast);
        // Stop the original driver before a replacement can deal damage. Recheck after stop()
        // because some third-party goals perform a final release from that callback.
        if (!valid) setMorphTarget(cast.body, null);
        stopControllers(owner);
        if (!PENDING_CASTS.remove(owner, cast)) return false;
        setMorphTarget(cast.body, null);
        if (cast.delivered) return true;
        if (decision != MorphCastWatch.Decision.FALLBACK || cast.fallback == null
                || !castAllowed(cast.player, cast.body, cast.target)) return false;
        try {
            cast.fallback.run();
            return true;
        } catch (RuntimeException | LinkageError failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Morph cast replacement failed", failure);
            return false;
        }
    }

    private static void stopControllers(UUID owner) {
        ActiveGoalRun goal = ACTIVE_GOALS.remove(owner);
        if (goal != null) {
            try { runCastCallback(owner, goal.goal::stop); } catch (Throwable ignored) {}
            clearGoalAttackStateIfMatches(goal.body, goal.goal);
        }
        ActiveBehaviorRun behavior = ACTIVE_BEHAVIORS.remove(owner);
        if (behavior != null && behavior.body.level() instanceof ServerLevel level) {
            try { runCastCallback(owner, () -> behavior.behavior.doStop(level, behavior.body, level.getGameTime())); }
            catch (Throwable ignored) {}
        }
    }

    /** A cosmetic display, a pickup, or a dummy target cannot prove that an attack fired. */
    private static void recordCastSpawn(UUID owner, Entity entity) {
        if (entity instanceof net.minecraft.world.entity.item.ItemEntity
                || entity instanceof net.minecraft.world.entity.ExperienceOrb
                || entity instanceof net.minecraft.world.entity.Display
                || isMorphBody(entity) || isAimAnchor(entity)) return;
        CAST_SPAWN_COUNTS.computeIfAbsent(owner, k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
        var cast = PENDING_CASTS.get(owner);
        if (cast != null && entity.level() == cast.body.level()
                && (cast == CAST_CALLBACK.get() || ACTIVE_CAST_OWNER.get() == null)) cast.delivered = true;
    }

    private static void confirmDamage(net.minecraft.world.damagesource.DamageSource source, LivingEntity victim) {
        if (PENDING_CASTS.isEmpty() || victim.level().isClientSide || isAnyMorphProxy(victim)) return;
        UUID owner = ACTIVE_CAST_OWNER.get();
        if (owner == null && isMorphBody(source.getEntity())) owner = ownerOf(source.getEntity());
        var cast = owner == null ? null : PENDING_CASTS.get(owner);
        if (cast != null && victim != cast.player && victim.level() == cast.body.level()
                && (cast == CAST_CALLBACK.get() || ACTIVE_CAST_OWNER.get() == null)) cast.delivered = true;
    }


    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMorphDamage(net.minecraftforge.event.entity.living.LivingDamageEvent event) {
        if (event.getAmount() > 0) confirmDamage(event.getSource(), event.getEntity());
    }

    public static boolean runGoalWithFallback(ServerPlayer player, Mob body, Goal goal, LivingEntity target, int ticks,
                                              int spawnsBefore, float hpBefore, Runnable fallbackAction) {
        if (player == null || body == null || goal == null) return false;
        // Older callers snapshot counts before dispatch. Observe only this invocation so unrelated
        // concurrent damage or projectiles cannot validate it on a later tick.
        if (fallbackAction != null) {
            return runActionWithFallback(player, body, target, ticks,
                    () -> startGoal(player, body, goal, target, ticks), fallbackAction);
        }
        return startGoal(player, body, goal, target, ticks);
    }

    private static boolean startGoal(ServerPlayer player, Mob body, Goal goal, LivingEntity target, int ticks) {
        if (!castAllowed(player, body, target)) return false;
        UUID owner = player.getUUID();
        stopControllers(owner);
        resetGoalCooldowns(goal);
        var next = new ActiveGoalRun(player, body, goal, target, Math.max(12, Math.min(85, ticks)));
        ACTIVE_GOALS.put(owner, next);
        try {
            setMorphTarget(body, target);
            if (target != null) body.getLookControl().setLookAt(target);
            runCastCallback(owner, () -> {
                // Initialize modded wind-ups without treating an attack state as a successful cast.
                primeGoalAnimationAndState(body, goal);
                safeCanUse(goal);
                goal.start();
                goal.tick();
            });
            return true;
        } catch (Throwable ignored) {
            if (ACTIVE_GOALS.get(owner) == next) stopControllers(owner);
            setMorphTarget(body, null);
            return false;
        }
    }


    private static boolean safeCanUse(Goal goal) {
        try {
            return goal.canUse();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public static boolean runBrainBehavior(ServerPlayer player, Mob body, String behaviorClassName, LivingEntity target, int ticks) {
        if (player == null || body == null || behaviorClassName == null || !(body.level() instanceof ServerLevel sl)) {
            return false;
        }
        String cleanClass = behaviorClassName.endsWith(";gecko")
                ? behaviorClassName.substring(0, behaviorClassName.length() - ";gecko".length())
                : behaviorClassName;
        var matched = findBrainBehavior(body, cleanClass);
        if (matched == null) return false;
        ActiveBehaviorRun prev = ACTIVE_BEHAVIORS.remove(player.getUUID());
        if (prev != null) {
            try { prev.behavior.doStop(sl, prev.body, sl.getGameTime()); } catch (Throwable ignored) {}
        }
        setMorphTarget(body, target);
        if (target != null) body.getLookControl().setLookAt(target);
        ActiveBehaviorRun run = new ActiveBehaviorRun(player, body, matched, target, Math.max(12, ticks));
        ACTIVE_BEHAVIORS.put(player.getUUID(), run);
        try {
            boolean[] started = new boolean[1];
            runCastCallback(player.getUUID(), () -> started[0] = matched.tryStart(sl, body, sl.getGameTime()));
            if (!started[0]) {
                ACTIVE_BEHAVIORS.remove(player.getUUID(), run);
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            ACTIVE_BEHAVIORS.remove(player.getUUID(), run);
            return false;
        }
    }

    public static List<String> discoverBrainBehaviorClasses(Mob mob) {
        if (mob == null) return List.of();
        Set<String> out = new java.util.LinkedHashSet<>();
        try {
            var brain = mob.getBrain();
            if (brain == null) return List.of();
            for (var b : collectBrainBehaviors(brain)) {
                out.add(b.getClass().getName());
            }
        } catch (Throwable ignored) {}
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity> findBrainBehavior(Mob mob, String className) {
        try {
            var brain = mob.getBrain();
            if (brain == null) return null;
            for (var b : collectBrainBehaviors(brain)) {
                if (b.getClass().getName().equals(className)) {
                    return (net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity>) b;
                }
            }
            if (className.length() >= 80) {
                for (var b : collectBrainBehaviors(brain)) {
                    if (b.getClass().getName().startsWith(className)) {
                        return (net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity>) b;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static List<java.lang.reflect.Field> computeBrainMapFields() {
        List<java.lang.reflect.Field> out = new ArrayList<>();
        try {
            for (java.lang.reflect.Field f : net.minecraft.world.entity.ai.Brain.class.getDeclaredFields()) {
                if (!Map.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    out.add(f);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return java.util.Collections.unmodifiableList(out);
    }

    private static List<net.minecraft.world.entity.ai.behavior.BehaviorControl<?>> collectBrainBehaviors(
            net.minecraft.world.entity.ai.Brain<?> brain) {
        List<net.minecraft.world.entity.ai.behavior.BehaviorControl<?>> out = new ArrayList<>();
        for (java.lang.reflect.Field f : BRAIN_MAP_FIELDS) {
            try {
                Object rawMap = f.get(brain);
                if (!(rawMap instanceof Map<?, ?> outer) || outer.isEmpty()) continue;
                for (Object val : outer.values()) {
                    if (val instanceof Map<?, ?> inner) {
                        for (Object innerVal : inner.values()) {
                            if (innerVal instanceof Set<?> set) {
                                for (Object item : set) {
                                    if (item instanceof net.minecraft.world.entity.ai.behavior.BehaviorControl<?> bc) {
                                        out.add(bc);
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return out;
    }

    private static List<GoalFieldMeta> collectGoalCooldownFields(Class<?> goalClass) {
        List<GoalFieldMeta> fields = new ArrayList<>();
        for (Class<?> cls = goalClass; cls != null && cls != Goal.class && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                    int mods = f.getModifiers();
                    if (java.lang.reflect.Modifier.isStatic(mods) || java.lang.reflect.Modifier.isFinal(mods)) continue;
                    Class<?> t = f.getType();
                    if (t != int.class && t != long.class) continue;
                    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                    boolean seeTime = t == int.class && (n.contains("seetime") || n.contains("sighttime") || n.contains("see_time"));
                    boolean cooldownField = !seeTime && (n.contains("cooldown") || n.contains("delay") || n.contains("timer")
                            || n.contains("attacktime") || n.contains("next") || n.contains("wait") || n.contains("tick"));
                    if (!seeTime && !cooldownField) continue;
                    try {
                        f.setAccessible(true);
                        fields.add(new GoalFieldMeta(f, seeTime, t == long.class));
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
        return fields.isEmpty() ? List.of() : List.copyOf(fields);
    }

    static void resetGoalCooldowns(Goal goal) {
        if (goal == null) return;
        for (GoalFieldMeta meta : GOAL_COOLDOWN_FIELDS.computeIfAbsent(goal.getClass(), MorphBodyManager::collectGoalCooldownFields)) {
            try {
                if (meta.seeTime()) {
                    if (meta.field().getInt(goal) < 30) {
                        meta.field().setInt(goal, 30);
                    }
                } else if (!meta.isLong()) {
                    if (meta.field().getInt(goal) > 0) {
                        meta.field().setInt(goal, 0);
                    }
                } else if (meta.field().getLong(goal) > 0L) {
                    meta.field().setLong(goal, 0L);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static boolean isBlacklightNativeMob(Mob body) {
        if (body == null) return false;
        ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(body.getType());
        return key != null && "blacklight".equals(key.getNamespace());
    }

    public static boolean hasActiveGoal(UUID playerId) {
        return playerId != null && (ACTIVE_GOALS.containsKey(playerId) || ACTIVE_BEHAVIORS.containsKey(playerId)
                || PENDING_CASTS.containsKey(playerId));
    }

    public static Goal findAnyMeleeGoal(ServerPlayer player) {
        if (player == null) return null;
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        if (rec == null) return null;
        for (var entry : rec.skillGoals().entrySet()) {
            Goal g = entry.getValue();
            String cls = MorphSkillExtractor.stripGoalDiscriminator(entry.getKey());
            String simple = MorphSkillExtractor.innermostNamedClass(cls);
            if (g instanceof net.minecraft.world.entity.ai.goal.MeleeAttackGoal
                    || MorphSkillExtractor.isPlainMeleeGoal(g, cls, simple)) {
                return g;
            }
        }
        return null;
    }

    public static void triggerBodyAttackAnimation(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (player == null || body == null) return;
        body.setAggressive(true);
        body.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        player.serverLevel().broadcastEntityEvent(body, (byte) 4);

        String sid = skill != null ? skill.skillId() : "";
        if (body instanceof net.minecraft.world.entity.monster.warden.Warden) {
            player.serverLevel().broadcastEntityEvent(body, sid.contains("sonic") ? (byte) 62 : (byte) 4);
        } else if (body instanceof net.minecraft.world.entity.monster.Ravager && sid.contains("roar")) {
            player.serverLevel().broadcastEntityEvent(body, (byte) 39);
        }

        if (body instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse) {
            if ("preset:horse_kick".equals(sid) || "preset:horse_charge".equals(sid) || charge >= 0.3F) {
                horse.setStanding(true);
            }
            return;
        }
        if (body instanceof com.codex.blacklight.entity.BlacklightSupremeHunter sh) {
            var move = switch (sid) {
                case "preset:supreme_devastator" -> com.codex.blacklight.combat.SupremeHunterMove.DEVASTATOR;
                case "preset:supreme_spike" -> com.codex.blacklight.combat.SupremeHunterMove.GROUNDSPIKE;
                case "preset:supreme_charge" -> com.codex.blacklight.combat.SupremeHunterMove.SHOULDER_CHARGE;
                case "preset:supreme_throw" -> com.codex.blacklight.combat.SupremeHunterMove.PICKUP_THROW;
                default -> charge >= 0.4F
                        ? com.codex.blacklight.combat.SupremeHunterMove.OVERHAND
                        : com.codex.blacklight.combat.SupremeHunterMove.CLAW_SLASH;
            };
            sh.triggerMorphVisual(move);
            return;
        }
        if (body instanceof com.codex.blacklight.entity.BlacklightHunter h) {
            var move = switch (sid) {
                case "preset:hunter_pounce" -> com.codex.blacklight.combat.CreatureAttack.LEAP;
                case "preset:hunter_slam" -> com.codex.blacklight.combat.CreatureAttack.SLAM;
                default -> charge >= 0.4F
                        ? com.codex.blacklight.combat.CreatureAttack.SLAM
                        : com.codex.blacklight.combat.CreatureAttack.SWIPE;
            };
            h.triggerMorphVisual(move);
            return;
        }
        if (body instanceof com.codex.blacklight.entity.BlacklightMutant m) {
            m.triggerMorphVisual(charge >= 0.4F);
            return;
        }
        if (body instanceof com.codex.blacklight.entity.EncounterMob em) {
            var move = switch (sid) {
                case "preset:goliath_eruption", "preset:spider_leg_spikes", "preset:goddess_spike_field" -> com.codex.blacklight.combat.EncounterMove.ERUPTION;
                case "preset:goliath_charge", "preset:juggernaut_charge" -> com.codex.blacklight.combat.EncounterMove.CHARGE;
                case "preset:juggernaut_hammer" -> com.codex.blacklight.combat.EncounterMove.HAMMER;
                case "preset:greene_howl", "preset:spider_pain_beam", "preset:goddess_sonic_cry" -> com.codex.blacklight.combat.EncounterMove.HOWL;
                case "preset:greene_orbs", "preset:greene_boulder_barrage", "preset:spider_flesh_volley", "preset:goddess_needle_rain" -> com.codex.blacklight.combat.EncounterMove.ORBS;
                case "preset:dragon_dive" -> com.codex.blacklight.combat.EncounterMove.DIVE;
                case "preset:greene_tendril_sweep", "preset:spider_pincer_scissors", "preset:goddess_palm_combo" -> com.codex.blacklight.combat.EncounterMove.CLAW;
                default -> charge >= 0.4F
                        ? com.codex.blacklight.combat.EncounterMove.SLAM
                        : com.codex.blacklight.combat.EncounterMove.CLAW;
            };
            em.triggerMorphVisual(move);
            return;
        }
        if (body instanceof com.codex.blacklight.entity.BlacklightHydra hydra) {
            hydra.triggerMorphVisual(charge >= 0.6F ? 10 : charge >= 0.25F ? 9 : 3);
            return;
        }

        if (!isBlacklightNativeMob(body)) {
            ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(body.getType());
            if (key != null && !"minecraft".equals(key.getNamespace())) {
                triggerGenericModdedAttackVisual(body, skill);
            }
        }
    }

    private static List<java.lang.reflect.Method> collectBodyAnimMethods(Class<?> bodyClass) {
        List<java.lang.reflect.Method> out = new ArrayList<>();
        try {
            for (java.lang.reflect.Method m : bodyClass.getMethods()) {
                if (m.getParameterCount() != 1) continue;
                String mName = m.getName();
                Class<?> p0 = m.getParameterTypes()[0];
                if ((p0 == boolean.class && ("setAttacking".equals(mName) || "setShoot".equals(mName) || "setShooting".equals(mName)))
                        || (p0 == String.class && "setAnimation".equals(mName))) {
                    out.add(m);
                }
            }
        } catch (Throwable ignored) {}
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    private static List<java.lang.reflect.Field> collectBodyAnimFields(Class<?> bodyClass) {
        List<java.lang.reflect.Field> out = new ArrayList<>();
        for (Class<?> cls = bodyClass; cls != null && !cls.getName().startsWith("net.minecraft.") && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                    if (n.equals("attackanimationtick") || n.equals("attackticks")
                            || n.equals("attacktick") || n.equals("attacktimer")) {
                        try {
                            f.setAccessible(true);
                            out.add(f);
                        } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    private static void triggerGenericModdedAttackVisual(Mob body, CapturedSkill skill) {
        String sLower = skill != null ? (skill.skillId() + " " + skill.meta()).toLowerCase(java.util.Locale.ROOT) : "";
        boolean isRanged = sLower.contains("shoot") || sLower.contains("ranged") || sLower.contains("spit")
                || sLower.contains("acid") || sLower.contains("volley") || sLower.contains("fire") || sLower.contains("orb");
        try {
            for (java.lang.reflect.Method m : BODY_ANIM_METHODS.computeIfAbsent(body.getClass(), MorphBodyManager::collectBodyAnimMethods)) {
                String mName = m.getName();
                Class<?> p0 = m.getParameterTypes()[0];
                if (p0 == boolean.class && ("setAttacking".equals(mName)
                        || (isRanged && ("setShoot".equals(mName) || "setShooting".equals(mName))))) {
                    m.invoke(body, true);
                } else if (p0 == String.class && "setAnimation".equals(mName)) {
                    m.invoke(body, isRanged ? "shoot" : "attack");
                }
            }
        } catch (Throwable ignored) {}
        for (java.lang.reflect.Field f : BODY_ANIM_FIELDS.computeIfAbsent(body.getClass(), MorphBodyManager::collectBodyAnimFields)) {
            try {
                if (f.getInt(body) == 0) {
                    f.setInt(body, 10);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static LivingEntity getOrCreateAimTarget(ServerPlayer player, Vec3 pos) {
        ServerLevel level = player.serverLevel();
        long now = level.getServer() != null ? level.getServer().overworld().getGameTime() : level.getGameTime();
        AimAnchorEntry entry = AIM_ANCHORS.get(player.getUUID());
        LivingEntity dummy = entry != null ? entry.dummy : null;
        if (dummy == null || !dummy.isAlive() || dummy.isRemoved() || dummy.level() != level) {
            var pig = EntityType.PIG.create(level);
            if (pig == null) return null;
            pig.getPersistentData().putBoolean(AIM_TAG, true);
            pig.getPersistentData().putUUID(OWNER_TAG, player.getUUID());
            pig.setBaby(true);
            pig.setNoAi(true);
            pig.setSilent(true);
            pig.setNoGravity(true);
            pig.noPhysics = true;
            dummy = pig;
        }
        dummy.setHealth(dummy.getMaxHealth());
        dummy.setPos(pos.x, pos.y, pos.z);
        dummy.xo = pos.x;
        dummy.yo = pos.y;
        dummy.zo = pos.z;
        AIM_ANCHORS.put(player.getUUID(), new AimAnchorEntry(dummy, now + 90L));
        return dummy;
    }

    public static boolean hasSpaceForMorph(ServerPlayer player, DisguiseIdentity identity) {
        if (player == null || identity == null || !identity.valid() || player.noPhysics) return true;
        MorphStatsSnapshot stats = identity.profile().stats();
        if (stats.isEmpty()) return true;
        float w = effectiveWidth(identity.type(), stats);
        float h = effectiveHeight(identity.type(), stats);
        if (w <= player.getBbWidth() + 0.12F && h <= player.getBbHeight() + 0.12F) {
            return true;
        }
        EntityDimensions dims = EntityDimensions.scalable(w, h);
        AABB box = dims.makeBoundingBox(player.position());
        return player.level().noCollision(player, box.deflate(0.02D));
    }

    public static void ensureAndTickBody(ServerPlayer player) {
        if (player == null || player.level().isClientSide || !(player.level() instanceof ServerLevel level)) return;
        if (!DisguiseSystem.active(player)) {
            removeBody(player, true);
            return;
        }
        DisguiseIdentity identity = ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY);
        if (!identity.valid() || identity.isPlayerDisguise()) {
            removeBody(player, true);
            return;
        }

        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        boolean needsRespawn = rec == null
                || !rec.body().isAlive()
                || rec.body().isRemoved()
                || rec.body().level() != level
                || !rec.identity().matchesAppearance(identity);

        if (needsRespawn) {
            boolean hadPrev = rec != null;
            discardBodyRecord(player.getUUID(), rec);
            rec = spawnBody(player, level, identity);
            if (rec != null) {
                ACTIVE_BODIES.put(player.getUUID(), rec);
                identity = maybeUpgradeCapturedSkills(player, rec.body(), rec.skillGoals().values(), identity);
                MorphMovementProfile.Capabilities caps = MorphMovementProfile.resolve(rec.body(), identity);
                rec = new BodyRecord(rec.body(), identity, rec.skillGoals(), caps, rec.impact());
                ACTIVE_BODIES.put(player.getUUID(), rec);
                if (!(player instanceof net.minecraftforge.common.util.FakePlayer) && player.connection != null) {
                    ModAttachments.syncData(player, ModAttachments.DISGUISE_IDENTITY);
                    ModAttachments.syncData(player, ModAttachments.PLAYER_STATE);
                }
                syncBodyId(player, rec.body().getId());
                MorphSkillExecutor.restoreSlots(player,identity);
                applyMorphStats(player, rec.body(), identity, false);
                player.refreshDimensions();
            } else {
                ACTIVE_BODIES.remove(player.getUUID());
                if (hadPrev && !(player instanceof FakePlayer) && player.connection != null) {
                    syncBodyId(player, -1);
                }
            }
        }
        if (rec == null) return;

        syncBodyTick(player, rec.body(), rec.capabilities());
        if (rec.impact().active()) rec.impact().tick(player, rec.body(), castAllowed(player, rec.body(), null));
        if (rec.impact().organ.active()) rec.impact().organ.tick(player, rec.body(), castAllowed(player, rec.body(), null));
        if ((player.tickCount % 20) == 0) {
            applyMorphStats(player, rec.body(), identity, true);
        }
    }

    private static DisguiseIdentity maybeUpgradeCapturedSkills(ServerPlayer player, Mob body,
                                                               java.util.Collection<Goal> savedGoals,
                                                               DisguiseIdentity identity) {
        var existingSkills = identity.profile().skills();
        boolean allExplicitlyUnbound = !existingSkills.isEmpty()
                && existingSkills.stream().allMatch(s -> s.boundKeyCode() == 0);
        boolean noValidBinds = !allExplicitlyUnbound && existingSkills.stream()
                .noneMatch(s -> s.boundKeyCode() != 0 && MorphKeyPool.isValidBind(s.boundKeyCode()));
        boolean hasForbidden = existingSkills.stream()
                .anyMatch(s -> s.boundKeyCode() != 0 && !MorphKeyPool.isValidBind(s.boundKeyCode()));
        boolean hasStaleMethodLabel = hasLegacyUnformattedMethodLabel(existingSkills);
        MorphStatsSnapshot baseStats = identity.profile().stats();
        boolean upgradedStats = !baseStats.fullCapture();
        MorphStatsSnapshot effectiveStats = upgradedStats ? baseStats.asFullCapture() : baseStats;
        long seed = body.getUUID().getMostSignificantBits() ^ player.getUUID().getLeastSignificantBits();
        var extracted = MorphOrgans.fresh(MorphSkillExtractor.extract(body, true, seed, savedGoals), identity.appearance());
        boolean hasNewPreset = extracted.stream().anyMatch(sk ->
                sk.skillId().startsWith("preset:")
                        && existingSkills.stream().noneMatch(e -> e.skillId().equals(sk.skillId())));
        boolean hasNewModSkill = extracted.stream().anyMatch(sk ->
                MorphSkillExtractor.isRealModSpecificSkill(sk)
                        && existingSkills.stream().noneMatch(e -> MorphSkillExtractor.stripIndexSuffix(e.skillId())
                                .equals(MorphSkillExtractor.stripIndexSuffix(sk.skillId()))));
        boolean hasLegacyPlainMelee = existingSkills.stream().anyMatch(MorphSkillExtractor::isLegacyPlainMeleeSkill);
        boolean needsRefresh = MorphSkillExtractor.needsSkillRefresh(existingSkills);
        if (!upgradedStats && extracted.size() <= existingSkills.size() && !noValidBinds && !hasForbidden
                && !hasStaleMethodLabel && !hasNewPreset && !hasNewModSkill && !hasLegacyPlainMelee && !needsRefresh) {
            return identity;
        }
        if (identity.type() != null && !identity.type().startsWith("minecraft:") && !identity.type().startsWith("blacklight:")) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Upgraded morph skills for {}: {}",
                    identity.type(), extracted.stream().map(CapturedSkill::skillId).toList());
        }
        var newProfile = new MorphProfile(effectiveStats, extracted, identity.profile().favorite())
                .mergePreservingPreferences(identity.profile());
        var updated = new DisguiseIdentity(identity.type(), identity.family(), identity.appearance(), newProfile).compact();
        if (updated.equals(identity)) {
            return identity;
        }
        if (player instanceof FakePlayer || player.connection == null) {
            return updated;
        }
        ModAttachments.setData(player, ModAttachments.DISGUISE_IDENTITY, updated);
        ModAttachments.syncData(player, ModAttachments.DISGUISE_IDENTITY);
        var lib = ModAttachments.getData(player, ModAttachments.DISGUISE_LIBRARY);
        var newLib = lib.replaceMatching(updated);
        if (newLib != lib) {
            ModAttachments.setData(player, ModAttachments.DISGUISE_LIBRARY, newLib);
            ModAttachments.syncData(player, ModAttachments.DISGUISE_LIBRARY);
        }
        return updated;
    }

    private static boolean hasLegacyUnformattedMethodLabel(List<CapturedSkill> skills) {
        if (skills == null) return false;
        for (CapturedSkill s : skills) {
            if (s != null && s.kind() == CapturedSkill.SkillKind.ANIM_ACTION
                    && s.meta() != null && s.meta().startsWith("method:")) {
                String raw = s.meta().substring("method:".length());
                if (raw.endsWith(";gecko")) raw = raw.substring(0, raw.length() - ";gecko".length());
                if (!raw.isEmpty() && !s.displayName().equals(MorphSkillExtractor.formatMethodName(raw))) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void refreshStaleModLibraryEntries(ServerPlayer player) {
        if (player == null || player instanceof FakePlayer || player.connection == null) {
            return;
        }
        var lib = ModAttachments.getData(player, ModAttachments.DISGUISE_LIBRARY);
        var activeId = ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY);
        if (lib.identities().isEmpty()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        DisguiseLibrary updatedLib = lib;
        DisguiseIdentity updatedActive = activeId;
        int inspected = 0;
        for (DisguiseIdentity entry : lib.identities()) {
            if (entry == null || !entry.valid() || entry.type().startsWith("minecraft:")) {
                continue;
            }
            boolean isGreene = "blacklight:elizabeth_greene".equals(entry.type());
            if (entry.type().startsWith("blacklight:") && !isGreene) {
                continue;
            }
            boolean staleGreene = isGreene && (entry.profile().skills().size() < MorphProfile.MAX_SKILLS
                    || entry.profile().skills().stream().noneMatch(sk ->
                            sk.skillId().startsWith("preset:greene_tendril_sweep")
                                    || sk.skillId().startsWith("preset:spider_pincer_scissors")
                                    || sk.skillId().startsWith("preset:goddess_palm_combo")));
            boolean staleSkills = MorphSkillExtractor.needsSkillRefresh(entry.profile().skills());
            boolean staleMethodLabel = hasLegacyUnformattedMethodLabel(entry.profile().skills());
            boolean noModSkills = !isGreene && entry.profile().skills().stream().noneMatch(MorphSkillExtractor::isRealModSpecificSkill);
            if (!staleGreene && !staleSkills && !staleMethodLabel && (!noModSkills || LOGIN_REFRESH_NOOP_TYPES.contains(entry.type()))) {
                continue;
            }
            if (++inspected > 32) {
                break;
            }
            if (entry.isPlayerDisguise()) continue;
            EntityType<?> et = entry.entityType();
            if (et == null) continue;
            Entity probe = null;
            try {
                probe = et.create(level);
                if (!(probe instanceof Mob mob)) {
                    continue;
                }
                if (mob instanceof com.codex.blacklight.entity.EncounterMob em
                        && em.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE) {
                    em.applyMorphGreeneForm(entry.greeneForm());
                }
                long seed = player.getUUID().getLeastSignificantBits() ^ entry.type().hashCode() ^ entry.greeneForm();
                var extracted = MorphOrgans.fresh(MorphSkillExtractor.extract(mob, true, seed),entry.appearance());
                boolean shouldUpgrade = staleGreene || staleSkills || staleMethodLabel
                        || DisguiseLibrary.hasBetterModSkills(entry.profile().skills(), extracted);
                if (shouldUpgrade && !extracted.isEmpty()) {
                    var newProfile = new MorphProfile(entry.profile().stats(), extracted, entry.profile().favorite())
                            .mergePreservingPreferences(entry.profile());
                    var refreshed = new DisguiseIdentity(entry.type(), entry.family(), entry.appearance(), newProfile).compact();
                    if (!refreshed.equals(entry)) {
                        com.codex.blacklight.BlacklightNeoMod.LOGGER.info("Refreshed library morph skills for {}: {}",
                                entry.type(), extracted.stream().map(CapturedSkill::skillId).toList());
                        updatedLib = updatedLib.replaceMatching(refreshed);
                        if (updatedActive.valid() && updatedActive.matchesAppearance(refreshed)) {
                            updatedActive = refreshed;
                        }
                    } else if (!staleSkills && !staleMethodLabel) {
                        LOGIN_REFRESH_NOOP_TYPES.add(entry.type());
                    }
                } else if (!staleSkills && !staleMethodLabel) {
                    LOGIN_REFRESH_NOOP_TYPES.add(entry.type());
                }
            } catch (Throwable ignored) {
            } finally {
                if (probe != null) {
                    try { probe.discard(); } catch (Throwable ignored) {}
                }
            }
        }
        if (updatedLib != lib) {
            ModAttachments.setData(player, ModAttachments.DISGUISE_LIBRARY, updatedLib);
            ModAttachments.syncData(player, ModAttachments.DISGUISE_LIBRARY);
        }
        if (!updatedActive.equals(activeId)) {
            ModAttachments.setData(player, ModAttachments.DISGUISE_IDENTITY, updatedActive);
            ModAttachments.syncData(player, ModAttachments.DISGUISE_IDENTITY);
        }
    }

    public static void resetRespawnStatsTracking(UUID playerId) {
        if (playerId == null) return;
        APPLIED_STATS.remove(playerId);
        MORPH_HEALTH_SNAPSHOT.remove(playerId);
    }

    public static void removeBody(ServerPlayer player, boolean clearModifiers) {
        if (player == null) return;
        UUID id = player.getUUID();
        BodyRecord rec = ACTIVE_BODIES.remove(id);
        discardBodyRecord(id, rec);
        ACTIVE_GOALS.remove(id);
        ACTIVE_BEHAVIORS.remove(id);
        CAST_WINDOW_UNTIL.remove(id);
        CAST_SPAWN_COUNTS.remove(id);
        AimAnchorEntry anchor = AIM_ANCHORS.remove(id);
        if (anchor != null && !anchor.dummy.isRemoved()) anchor.dummy.discard();
        boolean hadBody = rec != null;
        boolean clearedStats = clearModifiers && APPLIED_STATS.remove(id);
        if (!hadBody && !clearedStats) {
            if (clearModifiers) MORPH_HEALTH_SNAPSHOT.remove(id);
            return;
        }
        clearedStats = clearedStats || (clearModifiers && hasAnyMorphModifier(player));
        if (clearedStats) {
            clearMorphStats(player);
            player.refreshDimensions();
        } else if (clearModifiers) {
            MORPH_HEALTH_SNAPSHOT.remove(id);
        }
        if ((hadBody || clearedStats) && !(player instanceof FakePlayer) && player.connection != null) {
            syncBodyId(player, -1);
        }
    }

    static boolean primeGoalAnimationAndState(Mob body, Goal goal) {
        return primeGoalAnimationAndStateInternal(body, goal);
    }

    static boolean primeGoalAnimationAndStateInternal(Object body, Goal goal) {
        if (body == null || goal == null) return false;
        boolean primed = false;
        Object anim = MorphSkillExtractor.extractGoalAnimation(goal);
        if (anim != null) {
            try {
                for (java.lang.reflect.Method m : BODY_SET_ANIM_METHODS.computeIfAbsent(body.getClass(), cls -> {
                    List<java.lang.reflect.Method> list = new ArrayList<>();
                    try {
                        for (java.lang.reflect.Method cand : cls.getMethods()) {
                            if ("setAnimation".equals(cand.getName()) && cand.getParameterCount() == 1
                                    && cand.getParameterTypes()[0] != String.class) {
                                cand.setAccessible(true);
                                list.add(cand);
                            }
                        }
                    } catch (Throwable ignored) {}
                    return list.isEmpty() ? List.of() : List.copyOf(list);
                })) {
                    if (m.getParameterTypes()[0].isInstance(anim)) {
                        m.invoke(body, anim);
                        primed = true;
                        break;
                    }
                }
                if (primed) {
                    var setTick = BODY_SET_ANIM_TICK_METHOD.computeIfAbsent(body.getClass(), cls -> {
                        try {
                            var m = cls.getMethod("setAnimationTick", int.class);
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        } catch (Throwable ignored) {
                            return java.util.Optional.empty();
                        }
                    });
                    if (setTick.isPresent()) {
                        setTick.get().invoke(body, 0);
                    }
                    var pkt = ANIM_PACKET_METHOD.computeIfAbsent(body.getClass(), cls -> {
                        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                            for (Class<?> itf : c.getInterfaces()) {
                                try {
                                    for (java.lang.reflect.Method m : itf.getMethods()) {
                                        if ("sendAnimationPacket".equals(m.getName())
                                                && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                                                && m.getParameterCount() == 2
                                                && m.getParameterTypes()[0].isAssignableFrom(cls)) {
                                            m.setAccessible(true);
                                            return java.util.Optional.of(m);
                                        }
                                    }
                                } catch (Throwable ignored) {}
                            }
                        }
                        return java.util.Optional.empty();
                    });
                    if (pkt.isPresent() && pkt.get().getParameterTypes()[1].isInstance(anim)) {
                        try { pkt.get().invoke(null, body, anim); } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
        }
        int state = MorphSkillExtractor.extractGoalAttackState(goal);
        if (state > 0) {
            try {
                var setState = resolveSetStateMethod(body.getClass());
                if (setState.isPresent()) {
                    setState.get().invoke(body, state);
                    primed = true;
                }
            } catch (Throwable ignored) {}
        }
        return primed;
    }

    private static java.util.Optional<java.lang.reflect.Method> resolveSetStateMethod(Class<?> bodyClass) {
        return BODY_SET_STATE_METHOD.computeIfAbsent(bodyClass, cls -> {
            for (String mName : new String[]{"setAttackState", "setActionState"}) {
                try {
                    var m = cls.getMethod(mName, int.class);
                    m.setAccessible(true);
                    return java.util.Optional.of(m);
                } catch (Throwable ignored) {}
            }
            return java.util.Optional.empty();
        });
    }

    private static java.util.Optional<java.lang.reflect.Method> resolveGetStateMethod(Class<?> bodyClass) {
        return BODY_GET_STATE_METHOD.computeIfAbsent(bodyClass, cls -> {
            for (String mName : new String[]{"getAttackState", "getActionState"}) {
                try {
                    var m = cls.getMethod(mName);
                    if (m.getReturnType() == int.class) {
                        m.setAccessible(true);
                        return java.util.Optional.of(m);
                    }
                } catch (Throwable ignored) {}
            }
            return java.util.Optional.empty();
        });
    }

    static boolean isModAnimationActive(Mob body) {
        if (body == null) return false;
        String clsName = body.getClass().getName();
        if (clsName.startsWith("net.minecraft.") || clsName.startsWith("com.codex.blacklight.")) {
            return false;
        }
        return isModAnimationActiveInternal(body);
    }

    static boolean isModAnimationActiveInternal(Object body) {
        if (body == null) return false;
        Class<?> cls = body.getClass();
        try {
            var getTick = BODY_GET_ANIM_TICK_METHOD.computeIfAbsent(cls, c -> {
                try {
                    var m = c.getMethod("getAnimationTick");
                    if (m.getReturnType() == int.class) {
                        m.setAccessible(true);
                        return java.util.Optional.of(m);
                    }
                } catch (Throwable ignored) {}
                return java.util.Optional.empty();
            });
            if (getTick.isPresent() && ((int) getTick.get().invoke(body)) > 0) {
                return true;
            }
            var getState = resolveGetStateMethod(cls);
            if (getState.isPresent() && ((int) getState.get().invoke(body)) > 0) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void clearGoalAttackStateIfMatches(Mob body, Goal goal) {
        if (body == null || goal == null) return;
        int goalState = MorphSkillExtractor.extractGoalAttackState(goal);
        if (goalState <= 0) return;
        try {
            var getState = resolveGetStateMethod(body.getClass());
            var setState = resolveSetStateMethod(body.getClass());
            if (getState.isPresent() && setState.isPresent()) {
                int current = (int) getState.get().invoke(body);
                if (current == goalState) {
                    setState.get().invoke(body, 0);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void discardBodyRecord(UUID ownerId, BodyRecord rec) {
        PENDING_CASTS.remove(ownerId);
        if (rec == null) return;
        Mob body = rec.body();
        ActiveGoalRun gRun = ACTIVE_GOALS.remove(ownerId);
        if (gRun != null) {
            try { gRun.goal.stop(); } catch (Throwable ignored) {}
            clearGoalAttackStateIfMatches(gRun.body, gRun.goal);
        }
        ActiveBehaviorRun beh = ACTIVE_BEHAVIORS.remove(ownerId);
        if (beh != null && beh.body != null && beh.body.level() instanceof ServerLevel sl) {
            try { beh.behavior.doStop(sl, beh.body, sl.getGameTime()); } catch (Throwable ignored) {}
        }
        if (body != null && !body.isRemoved()) body.discard();
    }

    private static BodyRecord spawnBody(ServerPlayer player, ServerLevel level, DisguiseIdentity identity) {
        try {
            var created = identity.entityType().create(level);
            if (!(created instanceof Mob body)) return null;
            var preData = body.getPersistentData();
            preData.putBoolean(BODY_TAG, true);
            preData.putUUID(OWNER_TAG, player.getUUID());
            if (!identity.appearance().isEmpty()) {
                try { body.load(identity.bodyTag()); } catch (Throwable ignored) {}
            }
            if (body instanceof com.codex.blacklight.entity.EncounterMob encounter
                    && encounter.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE) {
                encounter.applyMorphGreeneForm(identity.greeneForm());
            }
            var data = body.getPersistentData();
            data.putBoolean(BODY_TAG, true);
            data.putUUID(OWNER_TAG, player.getUUID());

            body.setCanPickUpLoot(false);
            body.setCustomName(null);
            body.setCustomNameVisible(false);
            body.setInvisible(false);
            body.setPersistenceRequired();
            body.clearFire();
            body.setRemainingFireTicks(0);
            body.setAirSupply(body.getMaxAirSupply());
            body.setNoGravity(true);
            body.noPhysics = true;
            body.blocksBuilding = false;
            body.setPos(player.getX(), player.getY(), player.getZ());
            body.refreshDimensions();
            float bodyYaw = morphBodyYaw(body, player.getYRot());
            body.setYRot(bodyYaw);
            body.setXRot(body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon ? 0.0F : player.getXRot());
            body.yBodyRot = morphBodyYaw(body, player.yBodyRot);
            body.yHeadRot = morphBodyYaw(body, player.yHeadRot);

            Map<String, Goal> goalMap = indexAndStripAutonomousAi(body);

            boolean restoredNativeTissue = false;
            if (identity.profile().stats().nativeInfected()
                    && com.codex.blacklight.infection.NativeInfection.preserve(body)) {
                try {
                    CompoundTag tissue = new CompoundTag();
                    tissue.putInt("Schema", 1);
                    tissue.putLong("Age", Math.max(200L, identity.appearance().getLong("BlacklightNativeAge")));
                    String coreId = identity.appearance().getString("BlacklightNativeCore");
                    if (coreId.isBlank()) coreId = NativeTissue.coreId(body);
                    tissue.putString("Core", coreId);
                    identity.restoreNativeGenes(tissue);
                    tissue.putLong("SampledAt", level.getGameTime());
                    ModAttachments.setData(body, ModAttachments.NATIVE_TISSUE, tissue);

                    CompoundTag nativeData = body.getPersistentData().getCompound("BlacklightNativeInfection").copy();
                    if(tissue.contains("Genes",10))nativeData.put("Genes",tissue.getCompound("Genes").copy());
                    if(tissue.contains("MorphSeed",4))nativeData.putLong("MorphSeed",tissue.getLong("MorphSeed"));
                    nativeData.putString("Core", coreId);
                    nativeData.putLong("Age", tissue.getLong("Age"));
                    body.getPersistentData().put("BlacklightNativeInfection", nativeData);
                    restoredNativeTissue = true;
                } catch (Throwable ignored) {}
            }

            Entity prevSpawning = SPAWNING_BODY.get();
            SPAWNING_BODY.set(body);
            try {
                if (!level.addFreshEntity(body)) return null;
            } finally {
                if (prevSpawning == null) SPAWNING_BODY.remove();
                else SPAWNING_BODY.set(prevSpawning);
            }
            if (restoredNativeTissue) {
                ModAttachments.syncData(body, ModAttachments.NATIVE_TISSUE);
            }
            return new BodyRecord(body, identity, goalMap, MorphMovementProfile.resolve(body, identity), new MorphImpact());
        } catch (Throwable failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Failed spawning morph body {}", identity.type(), failure);
            return null;
        }
    }

    private static Map<String, Goal> indexAndStripAutonomousAi(Mob body) {
        Map<String, Goal> indexed = new java.util.LinkedHashMap<>();
        try {
            List<Goal> toRemove = new ArrayList<>();
            for (WrappedGoal wg : new ArrayList<>(body.goalSelector.getAvailableGoals())) {
                Goal g = wg.getGoal();
                if (g != null) {
                    indexed.putIfAbsent(MorphSkillExtractor.goalKey(body, g), g);
                    indexed.putIfAbsent(g.getClass().getName(), g);
                    toRemove.add(g);
                }
            }
            for (Goal g : MorphSkillExtractor.expandGoalTree(toRemove)) {
                indexed.putIfAbsent(MorphSkillExtractor.goalKey(body, g), g);
                indexed.putIfAbsent(g.getClass().getName(), g);
            }
            for (Goal g : toRemove) body.goalSelector.removeGoal(g);
            List<Goal> targetRemove = new ArrayList<>();
            for (WrappedGoal wg : new ArrayList<>(body.targetSelector.getAvailableGoals())) {
                if (wg.getGoal() != null) targetRemove.add(wg.getGoal());
            }
            for (Goal g : targetRemove) body.targetSelector.removeGoal(g);
        } catch (Throwable ignored) {}
        return indexed;
    }

    private static void syncBodyTick(ServerPlayer player, Mob body, MorphMovementProfile.Capabilities caps) {
        body.noPhysics = true;
        body.setNoGravity(true);
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.xo = player.xo;
        body.yo = player.yo;
        body.zo = player.zo;
        body.xOld = player.xOld;
        body.yOld = player.yOld;
        body.zOld = player.zOld;
        Vec3 vel = player.getDeltaMovement();
        body.setDeltaMovement(vel);
        body.setOnGround(player.onGround());
        body.setYRot(morphBodyYaw(body, player.getYRot()));
        body.yRotO = morphBodyYaw(body, player.yRotO);
        if (body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) {
            body.setXRot(0.0F);
            body.xRotO = 0.0F;
        } else {
            body.setXRot(player.getXRot());
            body.xRotO = player.xRotO;
        }
        body.yBodyRot = morphBodyYaw(body, player.yBodyRot);
        body.yBodyRotO = morphBodyYaw(body, player.yBodyRotO);
        body.yHeadRot = morphBodyYaw(body, player.yHeadRot);
        body.yHeadRotO = morphBodyYaw(body, player.yHeadRotO);
        body.setPose(player.getPose());
        body.setShiftKeyDown(player.isShiftKeyDown());
        body.setSprinting(player.isSprinting());
        body.setSwimming(player.isSwimming());
        body.attackAnim = player.attackAnim;
        body.oAttackAnim = player.oAttackAnim;
        body.swinging = player.swinging;
        body.swingTime = player.swingTime;
        body.hurtTime = player.hurtTime;
        body.hurtDuration = player.hurtDuration;
        body.fallDistance = 0F;
        body.setAirSupply(body.getMaxAirSupply());
        if (body instanceof net.minecraft.world.entity.animal.Dolphin dolphin) {
            dolphin.setMoisntessLevel(2400);
        }
        if (body.isOnFire() || body.getRemainingFireTicks() > 0) {
            body.clearFire();
            body.setRemainingFireTicks(0);
        }

        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        float dispSpeed = (float) Math.min(1.0D, Math.hypot(dx, dz) * 4.0D);
        float horizSpeed = Math.max(dispSpeed, (float) Math.min(1.0D, vel.horizontalDistance() * 4.0D));
        if (!player.onGround()) horizSpeed *= 0.35F;
        body.walkAnimation.update(horizSpeed, 0.5F);
        body.getNavigation().stop();

        boolean casting = isCastWindowActive(player.getUUID(), player.level().getGameTime());
        if (body instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse
                && !casting && horse.isStanding()) {
            horse.setStanding(false);
        }
        boolean runningSkill = ACTIVE_GOALS.containsKey(player.getUUID())
                || ACTIVE_BEHAVIORS.containsKey(player.getUUID())
                || casting
                || isModAnimationActive(body);
        body.setAggressive(runningSkill);
        if (!runningSkill && body.getTarget() != null) {
            setMorphTarget(body, null);
        }

        float pFrac = player.getMaxHealth() > 0F ? Mth.clamp(player.getHealth() / player.getMaxHealth(), 0.05F, 1.0F) : 1.0F;
        float bTargetHp = Math.max(1.0F, body.getMaxHealth() * pFrac);
        if (Math.abs(body.getHealth() - bTargetHp) > 0.5F) {
            body.setHealth(bTargetHp);
        }

        if (caps.wallClimber() && player.horizontalCollision) {
            player.fallDistance = 0F;
        }
        if ((caps.fullFlier() || caps.glider())
                && !player.getAbilities().flying && !player.onGround()
                && !player.isInWater() && !player.isInLava()) {
            player.fallDistance = 0F;
        }
        if (caps.breatheUnderwater() && (player.isUnderWater() || player.isInWater())) {
            player.setAirSupply(player.getMaxAirSupply());
        }
    }

    public static boolean allowsAuthorizedFlight(ServerPlayer player) {
        if (player == null || !DisguiseSystem.active(player)) return false;
        DisguiseIdentity id = ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY);
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        MorphMovementProfile.Capabilities caps = (rec != null && rec.body().isAlive() && !rec.body().isRemoved()
                && rec.body().level() == player.level() && rec.identity().matchesAppearance(id))
                ? rec.capabilities()
                : MorphMovementProfile.resolve(null, id);
        return caps.fullFlier() || caps.glider() || caps.wallClimber()
                || (rec!=null && rec.body().isAlive() && rec.body().level()==player.level()
                && rec.identity().matchesAppearance(id) && rec.impact().organ.gliding());
    }

    public static boolean allowsHighSpeedPacketBudget(ServerPlayer player) {
        if (player == null || !DisguiseSystem.active(player)) return false;
        return allowsAuthorizedFlight(player)
                || isCastWindowActive(player.getUUID(), player.level().getGameTime());
    }

    @SubscribeEvent
    public static void onLivingJump(net.minecraftforge.event.entity.living.LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof Player p) || p.level() == null
                || !ModAttachments.available(p) || !DisguiseSystem.active(p)) {
            return;
        }
        DisguiseIdentity identity = ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);
        if (!identity.valid()) return;
        Mob body = p.level().isClientSide ? clientBodyLookup.apply(p) : activeBody(p);
        double targetJump = MorphMovementProfile.jumpStrength(body, identity.profile().stats(), resolvedSpeciesType(identity));
        if (targetJump > 0.425D) {
            var jumpEff = p.getEffect(net.minecraft.world.effect.MobEffects.JUMP);
            if (jumpEff != null) {
                targetJump += 0.1D * (jumpEff.getAmplifier() + 1);
            }
            Vec3 vel = p.getDeltaMovement();
            if (vel.y < targetJump) {
                p.setDeltaMovement(vel.x, targetJump, vel.z);
            }
        }
    }

    public static boolean isFlyingMorph(Mob body) {
        if (body == null) return false;
        if (body instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
            return "air".equals(host.family());
        }
        if (body instanceof com.codex.blacklight.entity.EncounterMob encounter) {
            return encounter.kind() != null && (encounter.kind().flying
                    || (encounter.kind() == com.codex.blacklight.entity.EncounterKind.ELIZABETH_GREENE && encounter.goddess.active()));
        }
        if (body instanceof com.codex.blacklight.entity.MilitaryUav) {
            return true;
        }
        return body instanceof FlyingMob
                || body instanceof net.minecraft.world.entity.animal.FlyingAnimal
                || body instanceof EnderDragon
                || body instanceof WitherBoss
                || body instanceof Ghast
                || body instanceof Blaze
                || body instanceof net.minecraft.world.entity.monster.Vex
                || body instanceof net.minecraft.world.entity.ambient.Bat
                || body.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation
                || body.getMoveControl() instanceof net.minecraft.world.entity.ai.control.FlyingMoveControl
                || (body.getAttribute(Attributes.FLYING_SPEED) != null && body.getAttributeValue(Attributes.FLYING_SPEED) > 0.05D)
                || (body.getMoveControl() != null && body.getMoveControl().getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("fly"));
    }

    static float computeTargetMorphHealth(float capturedMaxHealth, float sourceUnits, float playerUnits, float stageLimitMaxHealth) {
        float src = Math.max(1.0F, sourceUnits);
        float dst = Math.max(1.0F, playerUnits);
        float scaledCaptured = Math.max(0.0F, capturedMaxHealth) * (dst / src);
        float minHp = 10.0F * dst;
        return Mth.clamp(Math.min(stageLimitMaxHealth, scaledCaptured), minHp, 1_000_000.0F);
    }

    static float computeRestoredHumanHealth(float humanMax, float savedHumanMax, float savedHumanHp,
                                              float morphMax, float initialMorphHp, float currentMorphHp) {
        if (!Float.isFinite(humanMax) || humanMax <= 0.0F) return 20.0F;
        if (!Float.isFinite(morphMax) || morphMax <= 0.0F || !Float.isFinite(currentMorphHp)) {
            return humanMax;
        }
        float fracHp = (Math.max(0.0F, currentMorphHp) / morphMax) * humanMax;
        if (morphMax < humanMax && Float.isFinite(savedHumanMax) && savedHumanMax > 0.0F && Float.isFinite(savedHumanHp)) {
            float baselineHumanHp = Mth.clamp(savedHumanHp * (humanMax / savedHumanMax), 0.0F, humanMax);
            if (Float.isFinite(initialMorphHp) && currentMorphHp > initialMorphHp) {
                return Mth.clamp(baselineHumanHp + (currentMorphHp - initialMorphHp), 0.0F, humanMax);
            }
            return Mth.clamp(Math.min(fracHp, baselineHumanHp), 0.0F, humanMax);
        }
        return Mth.clamp(fracHp, 0.0F, humanMax);
    }

    static void rescaleHealthSnapshot(float[] snap, float beforeMax, float newMax) {
        if (snap == null || snap.length < 4
                || !Float.isFinite(beforeMax) || beforeMax <= 0.0F
                || !Float.isFinite(newMax) || newMax <= 0.0F
                || Math.abs(newMax - beforeMax) <= 1.0E-4F) {
            return;
        }
        float ratio = newMax / beforeMax;
        snap[2] = newMax;
        snap[3] = Mth.clamp(snap[3] * ratio, 0.0F, newMax);
    }

    private static void applyMorphStats(ServerPlayer player, Mob body, DisguiseIdentity identity, boolean periodic) {
        MorphStatsSnapshot s = identity.profile().stats();
        if (s.isEmpty()) {
            if (APPLIED_STATS.remove(player.getUUID()) || hasAnyMorphModifier(player)) {
                clearMorphStats(player);
            }
            return;
        }

        ApexWorldData world = ApexWorldData.get(player.server);
        int stage = ApexVirusEngine.effectiveMorphStage(player);
        ApexMorphLimits.Limits limits = ApexMorphLimits.forStage(stage, world.active());

        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();
        boolean firstApply = !MORPH_HEALTH_SNAPSHOT.containsKey(player.getUUID());

        float capturedUnits = identity.appearance().getFloat("BlacklightCapturedUnits");
        float sourceUnits = Float.isFinite(capturedUnits) && capturedUnits >= 1.0F
                ? capturedUnits
                : CombatScale.expectedMobUnits(body, s.nativeInfected());
        float playerUnits = CombatScale.units(player);
        var traits=MorphPhysiology.resolve(identity);
        if(periodic && !DisguiseSystem.busy(player))traits.support(player);
        float targetHp = computeTargetMorphHealth(s.maxHealth()*traits.endurance(), sourceUnits, playerUnits, limits.maxHealth());
        float targetAtk = Mth.clamp(Math.min(limits.maxAttackDamage(), s.attackDamage()*traits.attack()), 1.0F, 100_000.0F);
        float targetArmor = Mth.clamp(s.armor()+traits.armor(), 0.0F, 100.0F);
        float targetTough = Mth.clamp(s.armorToughness()+traits.toughness(), 0.0F, 50.0F);
        float targetKb = Mth.clamp(s.knockbackResistance()+traits.stability(), 0.0F, 1.0F);

        applyTargetAttribute(player, Attributes.MAX_HEALTH, MORPH_HP_ID, targetHp);
        applyTargetAttribute(player, Attributes.ATTACK_DAMAGE, MORPH_ATK_ID, targetAtk);
        applyTargetAttribute(player, Attributes.ARMOR, MORPH_ARMOR_ID, targetArmor);
        applyTargetAttribute(player, Attributes.ARMOR_TOUGHNESS, MORPH_TOUGH_ID, targetTough);
        applyTargetAttribute(player, Attributes.KNOCKBACK_RESISTANCE, MORPH_KB_ID, targetKb);

        double speedDelta = MorphMovementProfile.speedModifier(body, s)
                + traits.speed(player.isInWater(), beforeHp<=beforeMax*.3F);
        CombatScale.modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), MORPH_SPEED_ID,
                speedDelta, AttributeModifier.Operation.MULTIPLY_TOTAL);

        double stepTarget = MorphMovementProfile.targetStepHeight(body, s);
        applyTargetAttribute(player, net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get(),
                MORPH_STEP_ID, Math.max(0.0D, stepTarget - 0.6D));

        double reachBonus = reachBonusFor(identity.type(), s);
        CombatScale.modifier(player.getAttribute(net.minecraftforge.common.ForgeMod.ENTITY_REACH.get()),
                MORPH_ENTITY_REACH_ID, reachBonus + traits.reach(), AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()),
                MORPH_BLOCK_REACH_ID, reachBonus, AttributeModifier.Operation.ADDITION);

        CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
        if (firstApply) {
            MORPH_HEALTH_SNAPSHOT.put(player.getUUID(), new float[]{beforeMax, beforeHp, player.getMaxHealth(), player.getHealth()});
        } else {
            rescaleHealthSnapshot(MORPH_HEALTH_SNAPSHOT.get(player.getUUID()), beforeMax, player.getMaxHealth());
        }
        APPLIED_STATS.add(player.getUUID());
    }

    private static void clearMorphStats(ServerPlayer player) {
        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();
        float[] snap = MORPH_HEALTH_SNAPSHOT.remove(player.getUUID());
        CombatScale.modifier(player.getAttribute(Attributes.MAX_HEALTH), MORPH_HP_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.ATTACK_DAMAGE), MORPH_ATK_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.ARMOR), MORPH_ARMOR_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.ARMOR_TOUGHNESS), MORPH_TOUGH_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), MORPH_KB_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), MORPH_SPEED_ID, 0, AttributeModifier.Operation.MULTIPLY_TOTAL);
        CombatScale.modifier(player.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()), MORPH_STEP_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(net.minecraftforge.common.ForgeMod.ENTITY_REACH.get()), MORPH_ENTITY_REACH_ID, 0, AttributeModifier.Operation.ADDITION);
        CombatScale.modifier(player.getAttribute(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()), MORPH_BLOCK_REACH_ID, 0, AttributeModifier.Operation.ADDITION);
        if (snap != null && snap.length == 4) {
            float restored = computeRestoredHumanHealth(player.getMaxHealth(), snap[0], snap[1], beforeMax, snap[3], beforeHp);
            player.setHealth(restored);
        } else {
            CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
        }
    }

    private static boolean hasAnyMorphModifier(ServerPlayer p) {
        return hasMod(p, Attributes.MAX_HEALTH, MORPH_HP_ID)
                || hasMod(p, Attributes.ATTACK_DAMAGE, MORPH_ATK_ID)
                || hasMod(p, Attributes.ARMOR, MORPH_ARMOR_ID)
                || hasMod(p, Attributes.ARMOR_TOUGHNESS, MORPH_TOUGH_ID)
                || hasMod(p, Attributes.KNOCKBACK_RESISTANCE, MORPH_KB_ID)
                || hasMod(p, Attributes.MOVEMENT_SPEED, MORPH_SPEED_ID)
                || hasMod(p, net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get(), MORPH_STEP_ID)
                || hasMod(p, net.minecraftforge.common.ForgeMod.ENTITY_REACH.get(), MORPH_ENTITY_REACH_ID)
                || hasMod(p, net.minecraftforge.common.ForgeMod.BLOCK_REACH.get(), MORPH_BLOCK_REACH_ID);
    }

    private static boolean hasMod(LivingEntity entity, Attribute attr, ResourceLocation id) {
        if (entity == null || attr == null || id == null) return false;
        var inst = entity.getAttribute(attr);
        return inst != null && inst.getModifier(CombatScale.modifierId(id)) != null;
    }

    private static void applyTargetAttribute(
            LivingEntity entity,
            Attribute attr,
            ResourceLocation id,
            double targetValue) {
        var inst = entity.getAttribute(attr);
        if (inst == null || !Double.isFinite(targetValue)) return;
        UUID targetUuid = CombatScale.modifierId(id);
        double otherAdd = 0D;
        double mulBaseSum = 0D;
        double mulTotalProd = 1.0D;
        for (AttributeModifier mod : inst.getModifiers()) {
            if (targetUuid.equals(mod.getId())) continue;
            switch (mod.getOperation()) {
                case ADDITION -> otherAdd += mod.getAmount();
                case MULTIPLY_BASE -> mulBaseSum += mod.getAmount();
                case MULTIPLY_TOTAL -> mulTotalProd *= (1.0D + mod.getAmount());
            }
        }
        double scale = Math.max(0.01D, (1.0D + mulBaseSum) * mulTotalProd);
        double neededAdd = (targetValue / scale) - (inst.getBaseValue() + otherAdd);
        CombatScale.modifier(inst, id, neededAdd, AttributeModifier.Operation.ADDITION);
    }

    private static void syncBodyId(ServerPlayer player, int bodyId) {
        if (player instanceof FakePlayer || player.connection == null) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new MorphPayloads.MorphBodySyncPayload(player.getUUID(), bodyId));
    }

    public static float morphBodyYaw(Entity body, float playerYaw) {
        if (body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) {
            return playerYaw + 180.0F;
        }
        return playerYaw;
    }

    public static boolean isColossalFlier(String typeId, MorphStatsSnapshot s) {
        if (MorphMovementProfile.isDragonType(typeId)) {
            return true;
        }
        return s != null && (s.width() > 3.5F || s.height() > 4.2F)
                && (MorphMovementProfile.isFullFlier(typeId) || s.flyingSpeed() > 0.05F);
    }

    public static double reachBonusFor(String typeId, MorphStatsSnapshot s) {
        if (s == null || s.isEmpty()) return 0.0D;
        double bonus = Math.max(0.0D, (effectiveWidth(typeId, s) - 0.60D) * 0.75D)
                + Math.max(0.0D, (effectiveEye(typeId, s) - 1.62D) * 0.65D);
        return Mth.clamp(bonus, 0.0D, 4.5D);
    }

    public static float poseAdjustedHeight(String typeId, MorphStatsSnapshot s, net.minecraft.world.entity.Pose pose) {
        float h = effectiveHeight(typeId, s);
        float w = effectiveWidth(typeId, s);
        if (pose == net.minecraft.world.entity.Pose.CROUCHING) {
            return Math.max(0.50F, h * 0.82F);
        }
        if (pose == net.minecraft.world.entity.Pose.SWIMMING || pose == net.minecraft.world.entity.Pose.FALL_FLYING) {
            return Math.min(h, Math.max(0.60F, w * 0.75F));
        }
        return h;
    }

    public static float poseAdjustedEye(String typeId, MorphStatsSnapshot s, net.minecraft.world.entity.Pose pose) {
        float eye = effectiveEye(typeId, s);
        if (pose == net.minecraft.world.entity.Pose.CROUCHING) {
            return Math.max(0.35F, eye * 0.82F);
        }
        if (pose == net.minecraft.world.entity.Pose.SWIMMING || pose == net.minecraft.world.entity.Pose.FALL_FLYING) {
            return Math.min(eye, poseAdjustedHeight(typeId, s, pose) * 0.65F);
        }
        return eye;
    }

    public static float effectiveWidth(String typeId, MorphStatsSnapshot s) {
        if (s == null || s.isEmpty()) return 0.6F;
        float clamped = clampedWidth(s);
        return isColossalFlier(typeId, s) ? Math.min(clamped, 1.65F) : clamped;
    }

    public static float effectiveHeight(String typeId, MorphStatsSnapshot s) {
        if (s == null || s.isEmpty()) return 1.8F;
        float clamped = clampedHeight(s);
        return isColossalFlier(typeId, s) ? Math.min(clamped, 2.15F) : clamped;
    }

    public static float effectiveEye(String typeId, MorphStatsSnapshot s) {
        if (s == null || s.isEmpty()) return 1.62F;
        float clamped = clampedEye(s);
        return isColossalFlier(typeId, s) ? Math.min(clamped, 1.75F) : clamped;
    }

    public static String resolvedSpeciesType(DisguiseIdentity identity) {
        if (identity == null || identity.type() == null || identity.type().isBlank()) return "";
        return resolvedSpeciesType(identity.type(), identity.appearance());
    }

    static String resolvedSpeciesType(String typeId, CompoundTag app) {
        if (typeId == null || typeId.isBlank()) return "";
        if (app != null && app.contains("BlacklightHost", 10)) {
            String hostType = app.getCompound("BlacklightHost").getString("Type");
            if (!hostType.isBlank()) return hostType;
        }
        return typeId;
    }

    public static double morphCameraExtraDistance(DisguiseIdentity identity) {
        if (identity == null || !identity.valid()) return 0.0D;
        return morphCameraExtraDistance(resolvedSpeciesType(identity), identity.profile().stats());
    }

    public static double morphCameraExtraDistance(String typeId, MorphStatsSnapshot morphStats) {
        if (morphStats == null || morphStats.isEmpty()) return 0.0D;
        float maxDim = Math.max(morphStats.width(), morphStats.height());
        if (maxDim <= 1.15F && morphStats.width() <= 0.85F) return 0.0D;
        float extra = Math.max(0.0F, (maxDim - 1.15F) * 0.95F)
                + Math.max(0.0F, (morphStats.width() - 0.80F) * 1.35F);
        if (MorphMovementProfile.isDragonType(typeId) || maxDim > 5.0F) {
            return Math.min(18.0D, Math.max(14.5D, extra));
        }
        return Math.min(8.0D, extra);
    }

    public static double morphCameraVerticalOffset(DisguiseIdentity identity) {
        if (identity == null || !identity.valid()) return 0.0D;
        return morphCameraVerticalOffset(resolvedSpeciesType(identity), identity.profile().stats());
    }

    public static double morphCameraVerticalOffset(String typeId, MorphStatsSnapshot morphStats) {
        if (morphStats == null || morphStats.isEmpty()) return 0.0D;
        if (MorphMovementProfile.isDragonType(typeId)) {
            return 2.6D;
        }
        float maxDim = Math.max(morphStats.width(), morphStats.height());
        return maxDim > 4.0F ? 1.8D : 0.0D;
    }

    private static float clampedWidth(MorphStatsSnapshot s) {
        return Mth.clamp(s.width(), 0.40F, 4.50F);
    }

    private static float clampedHeight(MorphStatsSnapshot s) {
        return Mth.clamp(s.height(), 0.50F, 5.50F);
    }

    private static float clampedEye(MorphStatsSnapshot s) {
        return Mth.clamp(s.eyeHeight(), 0.35F, 4.80F);
    }

    public static EntityDimensions morphDimensions(Player player, net.minecraft.world.entity.Pose pose) {
        if (player == null || player.level() == null || !ModAttachments.available(player)) {
            return null;
        }
        var ps = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE, null);
        if (ps == null || !ps.isInfected() || !ps.isPrototypeMode() || !ps.isDisguised()) return null;
        var identity = ModAttachments.peekData(player, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (!identity.valid()) return null;
        MorphStatsSnapshot s = identity.profile().stats();
        if (s.isEmpty()) return null;
        return EntityDimensions.scalable(effectiveWidth(identity.type(), s), poseAdjustedHeight(identity.type(), s, pose));
    }

    public static Float morphEyeHeight(Player player, net.minecraft.world.entity.Pose pose) {
        if (player == null || player.level() == null || !ModAttachments.available(player)) {
            return null;
        }
        var ps = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE, null);
        if (ps == null || !ps.isInfected() || !ps.isPrototypeMode() || !ps.isDisguised()) return null;
        var identity = ModAttachments.peekData(player, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (!identity.valid()) return null;
        MorphStatsSnapshot s = identity.profile().stats();
        if (s.isEmpty()) return null;
        return poseAdjustedEye(identity.type(), s, pose);
    }

    @SubscribeEvent
    public static void onEntitySize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        EntityDimensions dims = morphDimensions(player, event.getPose());
        Float eye = morphEyeHeight(player, event.getPose());
        if (dims != null && eye != null) {
            event.setNewSize(dims);
            event.setNewEyeHeight(eye);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        long now = server.overworld().getGameTime();
        for (var entry : ACTIVE_GOALS.entrySet()) {
            UUID ownerId = entry.getKey();
            ActiveGoalRun run = entry.getValue();
            boolean valid = castAllowed(run.player, run.body, run.target);
            boolean finished = !valid || run.ticksLeft <= 0
                    || run.elapsed >= 12 && !safeCanContinue(run.goal) && !isModAnimationActive(run.body);
            if (finished) {
                if (ACTIVE_GOALS.remove(ownerId, run)) {
                    if (!valid) setMorphTarget(run.body, null);
                    try { runCastCallback(ownerId, run.goal::stop); } catch (Throwable ignored) {}
                    clearGoalAttackStateIfMatches(run.body, run.goal);
                    if (!isModAnimationActive(run.body) && !isCastWindowActive(ownerId, now)) {
                        setMorphTarget(run.body, null);
                    }
                }
                continue;
            }
            try {
                if (run.target != null) {
                    setMorphTarget(run.body, run.target);
                    run.body.getLookControl().setLookAt(run.target);
                }
                runCastCallback(ownerId, run.goal::tick);
            } catch (Throwable ignored) {
                run.ticksLeft = 0;
            }
            run.elapsed++;
            run.ticksLeft--;
        }

        for (var entry : ACTIVE_BEHAVIORS.entrySet()) {
            UUID ownerId = entry.getKey();
            ActiveBehaviorRun run = entry.getValue();
            if (!castAllowed(run.player, run.body, run.target) || run.ticksLeft <= 0
                    || !(run.body.level() instanceof ServerLevel sl)) {
                if (ACTIVE_BEHAVIORS.remove(ownerId, run)) {
                    setMorphTarget(run.body, null);
                    if (run.body.level() instanceof ServerLevel level) {
                        try { runCastCallback(ownerId, () -> run.behavior.doStop(level, run.body, level.getGameTime())); }
                        catch (Throwable ignored) {}
                    }
                }
                continue;
            }
            try {
                if (run.target != null) {
                    setMorphTarget(run.body, run.target);
                    run.body.getLookControl().setLookAt(run.target);
                }
                runCastCallback(ownerId, () -> run.behavior.tickOrStop(sl, run.body, sl.getGameTime()));
                if (run.behavior.getStatus() == net.minecraft.world.entity.ai.behavior.Behavior.Status.STOPPED) {
                    if (ACTIVE_BEHAVIORS.remove(ownerId, run)) setMorphTarget(run.body, null);
                    continue;
                }
            } catch (Throwable ignored) {
                run.ticksLeft = 0;
            }
            run.ticksLeft--;
        }

        for (var entry : PENDING_CASTS.entrySet()) {
            checkCast(entry.getKey(), entry.getValue(), true, true);
        }


        Iterator<Map.Entry<UUID, AimAnchorEntry>> ait = AIM_ANCHORS.entrySet().iterator();
        while (ait.hasNext()) {
            AimAnchorEntry a = ait.next().getValue();
            if (a.dummy.isRemoved() || now >= a.expiresAt) {
                if (!a.dummy.isRemoved()) a.dummy.discard();
                ait.remove();
            }
        }
    }

    static boolean shouldBlockOwnedAttack(UUID atkOwner, UUID victimId, boolean victimMorphOrAnchor,
                                          UUID victimOwner, UUID victimOwnableOwner,
                                          boolean allied, boolean victimIsPlayer, boolean canHarmPlayer) {
        if (atkOwner == null || victimId == null) return false;
        if (atkOwner.equals(victimId) || victimMorphOrAnchor) return true;
        if (atkOwner.equals(victimOwner)) return true;
        if (atkOwner.equals(victimOwnableOwner)) return true;
        if (allied) return true;
        return victimIsPlayer && !canHarmPlayer;
    }

    static boolean shouldBlockOwnedAttack(UUID atkOwner, LivingEntity victim, ServerPlayer owner) {
        if (atkOwner == null || victim == null) return false;
        UUID ownableOwner = victim instanceof net.minecraft.world.entity.OwnableEntity ownable ? ownable.getOwnerUUID() : null;
        boolean allied = owner != null && com.codex.blacklight.combat.MultiplayerRules.areAllies(owner, victim);
        boolean victimIsPlayer = victim instanceof Player;
        boolean canHarmPlayer = !victimIsPlayer || owner != null
                && com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(owner, (Player) victim);
        return shouldBlockOwnedAttack(atkOwner, victim.getUUID(),
                isMorphBody(victim) || isAimAnchor(victim),
                ownerOf(victim), ownableOwner, allied, victimIsPlayer, canHarmPlayer);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide) return;

        if (isAimAnchor(victim)) {
            event.setCanceled(true);
            return;
        }

        Entity attacker = event.getSource().getEntity();
        Entity direct = event.getSource().getDirectEntity();

        UUID atkOwner = ownerOf(attacker);
        if (atkOwner == null) atkOwner = ownerOf(direct);
        if (atkOwner == null) atkOwner = ACTIVE_CAST_OWNER.get();
        if (atkOwner != null) {
            ServerPlayer owner = victim.level() instanceof ServerLevel sl
                    ? sl.getServer().getPlayerList().getPlayer(atkOwner)
                    : null;
            if (shouldBlockOwnedAttack(atkOwner, victim, owner)) {
                event.setCanceled(true);
                return;
            }
        } else if (direct instanceof net.minecraft.world.entity.AreaEffectCloud cloud
                && cloud.getOwner() == victim && victim instanceof Player vp && DisguiseSystem.active(vp)) {
            event.setCanceled(true);
            return;
        }

        if (isMorphBody(victim)) {
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMobGriefing(EntityMobGriefingEvent event) {
        Entity entity = event.getEntity();
        if (entity == null || !(entity.level() instanceof ServerLevel sl)) return;
        UUID ownerId = ownerOf(entity);
        if (ownerId == null && entity instanceof TraceableEntity te && te.getOwner() != null) {
            Entity teOwner = te.getOwner();
            ownerId = ownerOf(teOwner);
            if (ownerId == null && teOwner instanceof ServerPlayer sp && DisguiseSystem.active(sp)) {
                ownerId = sp.getUUID();
            }
        }
        if (ownerId == null) return;
        ServerPlayer owner = sl.getServer().getPlayerList().getPlayer(ownerId);
        if (!MorphSkillExecutor.canMorphGriefBlocks(owner, sl)) {
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Entity direct = event.getExplosion().getDirectSourceEntity();
        LivingEntity indirect = event.getExplosion().getIndirectSourceEntity();
        UUID resolvedOwner = ownerOf(direct);
        if (resolvedOwner == null) resolvedOwner = ownerOf(indirect);
        if (resolvedOwner == null && direct instanceof ServerPlayer sp && DisguiseSystem.active(sp)) {
            resolvedOwner = sp.getUUID();
        } else if (resolvedOwner == null && indirect instanceof ServerPlayer sp && DisguiseSystem.active(sp)) {
            resolvedOwner = sp.getUUID();
        }
        if (resolvedOwner == null) return;
        UUID ownerId = resolvedOwner;
        ServerPlayer owner = sl.getServer().getPlayerList().getPlayer(ownerId);
        if (!MorphSkillExecutor.canMorphGriefBlocks(owner, sl)) {
            event.getAffectedBlocks().clear();
        }
        event.getAffectedEntities().removeIf(e ->
                ownerId.equals(e.getUUID())
                        || isMorphBody(e)
                        || isAimAnchor(e)
                        || (e instanceof LivingEntity le && (owner == null
                            ? shouldBlockOwnedAttack(ownerId, le, null)
                            : !MorphSkillExecutor.isValidSkillTarget(owner, le))));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl) || !sl.getServer().isSameThread()) {
            return;
        }
        Entity spawned = event.getEntity();
        if (isAimAnchor(spawned)) {
            spawned.discard();
            event.setCanceled(true);
            return;
        }
        if (isMorphBody(spawned)) {
            if (event.loadedFromDisk() || SPAWNING_BODY.get() != spawned) {
                spawned.discard();
                event.setCanceled(true);
            }
            return;
        }
        if (event.isCanceled() || event.loadedFromDisk()) {
            return;
        }

        long now = sl.getGameTime();
        if (!(spawned instanceof Player)) {
            UUID castOwner = ACTIVE_CAST_OWNER.get();
            if (castOwner != null) {
                Player p = sl.getServer().getPlayerList().getPlayer(castOwner);
                reassignOwner(spawned, p);
                spawned.getPersistentData().putUUID(OWNER_TAG, castOwner);
                recordCastSpawn(castOwner, spawned);
                return;
            }
        }
        Entity existingOwner = spawned instanceof TraceableEntity te ? te.getOwner()
                : (spawned instanceof net.minecraft.world.entity.OwnableEntity own ? own.getOwner() : null);
        if (existingOwner != null && !(spawned instanceof Player)) {
            if (isMorphBody(existingOwner)) {
                UUID ownerId = ownerOf(existingOwner);
                if (ownerId != null) {
                    Player p = sl.getServer().getPlayerList().getPlayer(ownerId);
                    reassignOwner(spawned, p);
                    spawned.getPersistentData().putUUID(OWNER_TAG, ownerId);
                    recordCastSpawn(ownerId, spawned);
                }
                return;
            } else if ((spawned instanceof Projectile
                            || spawned instanceof net.minecraft.world.entity.AreaEffectCloud
                            || spawned instanceof net.minecraft.world.entity.projectile.EvokerFangs)
                    && existingOwner instanceof ServerPlayer sp && DisguiseSystem.active(sp)) {
                spawned.getPersistentData().putUUID(OWNER_TAG, sp.getUUID());
                return;
            }
        }
        if (spawned instanceof Projectile || spawned instanceof net.minecraft.world.entity.AreaEffectCloud
                || spawned instanceof net.minecraft.world.entity.projectile.EvokerFangs) {
            if (existingOwner == null) {
                for (var entry : ACTIVE_BODIES.entrySet()) {
                    Mob body = entry.getValue().body();
                    if (isCastWindowActive(entry.getKey(), now) && body.level() == sl && spawned.distanceToSqr(body) <= 20.25D) {
                        Player p = sl.getServer().getPlayerList().getPlayer(entry.getKey());
                        reassignOwner(spawned, p);
                        spawned.getPersistentData().putUUID(OWNER_TAG, entry.getKey());
                        recordCastSpawn(entry.getKey(), spawned);
                        break;
                    }
                }
            }
        }
    }

    private static void reassignOwner(Entity spawned, Player p) {
        if (p == null || spawned == null) return;
        if (spawned instanceof Projectile proj) {
            proj.setOwner(p);
            DisguiseAwareness.shot(proj, p);
        } else if (spawned instanceof net.minecraft.world.entity.AreaEffectCloud cloud) {
            cloud.setOwner(p);
        } else if (spawned instanceof net.minecraft.world.entity.projectile.EvokerFangs fangs) {
            fangs.setOwner(p);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (isMorphBody(event.getEntity()) || isAimAnchor(event.getEntity())) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onXpDrop(LivingExperienceDropEvent event) {
        if (isMorphBody(event.getEntity()) || isAimAnchor(event.getEntity())) {
            event.setDroppedExperience(0);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (isAimAnchor(entity)) {
            event.setCanceled(true);
            return;
        }
        if (isMorphBody(entity)) {
            event.setCanceled(true);
            entity.setHealth(Math.max(1.0F, entity.getMaxHealth() * 0.5F));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDeathFinal(LivingDeathEvent event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer sp && !sp.level().isClientSide) {
            removeBody(sp, true);
        }
    }

    private static boolean safeCanContinue(Goal goal) {
        try {
            return goal.canContinueToUse();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (isMorphBody(event.getNewTarget())) {
            event.setNewTarget(null);
            return;
        }
        if (isAimAnchor(event.getNewTarget())) {
            if (!(isMorphBody(event.getEntity()) && java.util.Objects.equals(ownerOf(event.getEntity()), ownerOf(event.getNewTarget())))) {
                event.setNewTarget(null);
                return;
            }
        }
        if (isMorphBody(event.getEntity())) {
            UUID ownerId = ownerOf(event.getEntity());
            if (!Boolean.TRUE.equals(INTERNAL_TARGET_SET.get())
                    && (ownerId == null
                        || (!ACTIVE_GOALS.containsKey(ownerId)
                            && !ACTIVE_BEHAVIORS.containsKey(ownerId)
                            && !isCastWindowActive(ownerId, event.getEntity().level().getGameTime())))) {
                event.setNewTarget(null);
            }
            return;
        }
        UUID minionOwner = ownerOf(event.getEntity());
        LivingEntity nextTarget = event.getNewTarget();
        if (minionOwner != null && nextTarget != null) {
            ServerPlayer owner = event.getEntity().level() instanceof ServerLevel sl
                    ? sl.getServer().getPlayerList().getPlayer(minionOwner)
                    : null;
            if (shouldBlockOwnedAttack(minionOwner, nextTarget, owner)
                    || (owner != null && !MorphSkillExecutor.isValidSkillTarget(owner, nextTarget))) {
                event.setNewTarget(null);
            }
        }
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp && DisguiseSystem.active(sp) && !sp.isSpectator()) {
            MorphSkillExecutor.mirrorLeftClick(sp, event.getTarget());
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer observer)
                || observer instanceof FakePlayer
                || observer.connection == null) {
            return;
        }
        if (event.getTarget() instanceof ServerPlayer target) {
            Mob body = activeBody(target);
            if (body != null) {
                PacketDistributor.sendToPlayer(observer,
                        new MorphPayloads.MorphBodySyncPayload(target.getUUID(), body.getId()));
            }
        } else if (event.getTarget() instanceof Mob mob && isMorphBody(mob)) {
            UUID ownerId = ownerOf(mob);
            if (ownerId != null) {
                PacketDistributor.sendToPlayer(observer,
                        new MorphPayloads.MorphBodySyncPayload(ownerId, mob.getId()));
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            removeBody(sp, true);
            MorphSkillExecutor.clearCooldowns(sp.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            removeBody(sp, false);
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        for (var it = ACTIVE_BODIES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue().body().level() == sl) {
                UUID ownerId = e.getKey();
                discardBodyRecord(ownerId, e.getValue());
                it.remove();
                CAST_WINDOW_UNTIL.remove(ownerId);
                CAST_SPAWN_COUNTS.remove(ownerId);
                AimAnchorEntry anchor = AIM_ANCHORS.remove(ownerId);
                if (anchor != null && !anchor.dummy.isRemoved()) anchor.dummy.discard();
                if (sl.getServer() != null) {
                    ServerPlayer owner = sl.getServer().getPlayerList().getPlayer(ownerId);
                    if (owner != null && !(owner instanceof FakePlayer) && owner.connection != null) {
                        syncBodyId(owner, -1);
                    }
                }
            }
        }
        for (var ait = AIM_ANCHORS.entrySet().iterator(); ait.hasNext(); ) {
            var ae = ait.next();
            if (ae.getValue().dummy.level() == sl) {
                if (!ae.getValue().dummy.isRemoved()) ae.getValue().dummy.discard();
                ait.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        if (event.getServer() != null) {
            for (ServerPlayer sp : event.getServer().getPlayerList().getPlayers()) {
                if (APPLIED_STATS.remove(sp.getUUID()) || hasAnyMorphModifier(sp)) {
                    clearMorphStats(sp);
                }
            }
        }
        for (var e : ACTIVE_BODIES.entrySet()) {
            discardBodyRecord(e.getKey(), e.getValue());
        }
        ACTIVE_BODIES.clear();
        PENDING_CASTS.clear();
        ACTIVE_GOALS.clear();
        ACTIVE_BEHAVIORS.clear();
        CAST_WINDOW_UNTIL.clear();
        CAST_SPAWN_COUNTS.clear();
        for (var a : AIM_ANCHORS.values()) {
            if (!a.dummy.isRemoved()) a.dummy.discard();
        }
        AIM_ANCHORS.clear();
        MORPH_HEALTH_SNAPSHOT.clear();
        APPLIED_STATS.clear();
        MorphSkillExecutor.clearAllCooldowns();
    }
}
