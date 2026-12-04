package com.codex.blacklight.disguise;

import com.codex.blacklight.apex.ApexMorphLimits;
import com.codex.blacklight.apex.ApexVirusEngine;
import com.codex.blacklight.apex.ApexWorldData;
import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.NativeTissue;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Live Symbiont Body Manager: spawns, pilots, and safeguards real Mob bodies for morphed players.
 * Zero chunk save persistence, zero drops/XP, full friendly-fire & projectile ownership routing,
 * dynamic hitbox scaling with safe-space checks, and clean teardown on every exit path.
 */
@EventBusSubscriber(modid = "blacklight")
public final class MorphBodyManager {
    public static final String BODY_TAG = "BlacklightMorphBody";
    public static final String OWNER_TAG = "BlacklightMorphOwner";
    public static final String AIM_TAG = "BlacklightMorphAimTarget";

    private static final ResourceLocation MORPH_HP_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_max_health");
    private static final ResourceLocation MORPH_ATK_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_attack_damage");
    private static final ResourceLocation MORPH_ARMOR_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_armor");
    private static final ResourceLocation MORPH_TOUGH_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_armor_toughness");
    private static final ResourceLocation MORPH_SPEED_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_movement_speed");
    private static final ResourceLocation MORPH_KB_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_knockback_resistance");
    private static final ResourceLocation MORPH_STEP_ID = ResourceLocation.fromNamespaceAndPath("blacklight", "morph_step_height");

    private record BodyRecord(Mob body, DisguiseIdentity identity, Map<String, Goal> skillGoals) {}

    private static final class ActiveGoalRun {
        final Mob body;
        final Goal goal;
        final LivingEntity target;
        int ticksLeft;
        int elapsed;

        ActiveGoalRun(Mob body, Goal goal, LivingEntity target, int ticksLeft) {
            this.body = body;
            this.goal = goal;
            this.target = target;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class ActiveBehaviorRun {
        final Mob body;
        final net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity> behavior;
        final LivingEntity target;
        int ticksLeft;

        ActiveBehaviorRun(Mob body, net.minecraft.world.entity.ai.behavior.BehaviorControl<LivingEntity> behavior,
                          LivingEntity target, int ticksLeft) {
            this.body = body;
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
    private static final Map<UUID, ActiveGoalRun> ACTIVE_GOALS = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveBehaviorRun> ACTIVE_BEHAVIORS = new ConcurrentHashMap<>();
    private static final Map<UUID, AimAnchorEntry> AIM_ANCHORS = new ConcurrentHashMap<>();
    private static final Set<UUID> APPLIED_STATS = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> INTERNAL_TARGET_SET = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static volatile java.util.function.Predicate<Entity> clientProxyCheck = e -> false;
    private static volatile java.util.function.Predicate<Entity> clientLocalBodyCheck = e -> false;

    private MorphBodyManager() {}

    public static void registerClientChecks(java.util.function.Predicate<Entity> proxyCheck,
            java.util.function.Predicate<Entity> localBodyCheck) {
        clientProxyCheck = proxyCheck != null ? proxyCheck : e -> false;
        clientLocalBodyCheck = localBodyCheck != null ? localBodyCheck : e -> false;
    }

    public static boolean isAnyMorphProxy(Entity e) {
        if (e == null) return false;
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

    public static Goal findSkillGoal(ServerPlayer player, String skillMeta) {
        if (player == null || skillMeta == null || skillMeta.isEmpty()) return null;
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        if (rec == null) return null;
        String cleanClass = skillMeta.endsWith(";gecko")
                ? skillMeta.substring(0, skillMeta.length() - ";gecko".length())
                : skillMeta;
        return rec.skillGoals().get(cleanClass);
    }

    public static void markCastWindow(ServerPlayer player, long durationTicks) {
        if (player == null) return;
        CAST_WINDOW_UNTIL.put(player.getUUID(), player.level().getGameTime() + Math.max(5L, durationTicks));
    }

    public static boolean isCastWindowActive(UUID ownerId, long now) {
        if (ownerId == null) return false;
        Long until = CAST_WINDOW_UNTIL.get(ownerId);
        return until != null && until >= now;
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

    public static void runGoal(ServerPlayer player, Mob body, Goal goal, LivingEntity target, int ticks) {
        if (player == null || body == null || goal == null) return;
        ActiveGoalRun existing = ACTIVE_GOALS.remove(player.getUUID());
        if (existing != null) {
            try { existing.goal.stop(); } catch (Throwable ignored) {}
        }
        resetGoalCooldowns(goal);
        ActiveGoalRun next = new ActiveGoalRun(body, goal, target, Math.max(12, ticks));
        ACTIVE_GOALS.put(player.getUUID(), next);
        try {
            setMorphTarget(body, target);
            if (target != null) {
                body.getLookControl().setLookAt(target);
            }
            goal.start();
        } catch (Throwable ignored) {
            ACTIVE_GOALS.remove(player.getUUID(), next);
            setMorphTarget(body, null);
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
        ActiveBehaviorRun run = new ActiveBehaviorRun(body, matched, target, Math.max(12, ticks));
        ACTIVE_BEHAVIORS.put(player.getUUID(), run);
        try {
            boolean started = matched.tryStart(sl, body, sl.getGameTime());
            if (!started) {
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
        List<String> out = new ArrayList<>();
        try {
            var brain = mob.getBrain();
            if (brain == null) return out;
            for (var b : collectBrainBehaviors(brain)) {
                out.add(b.getClass().getName());
            }
        } catch (Throwable ignored) {}
        return out;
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
        } catch (Throwable ignored) {}
        return null;
    }

    private static List<net.minecraft.world.entity.ai.behavior.BehaviorControl<?>> collectBrainBehaviors(
            net.minecraft.world.entity.ai.Brain<?> brain) {
        List<net.minecraft.world.entity.ai.behavior.BehaviorControl<?>> out = new ArrayList<>();
        for (java.lang.reflect.Field f : net.minecraft.world.entity.ai.Brain.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(f.getType())) continue;
            try {
                f.setAccessible(true);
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

    private static void resetGoalCooldowns(Goal goal) {
        for (Class<?> cls = goal.getClass(); cls != null && cls != Goal.class && cls != Object.class; cls = cls.getSuperclass()) {
            for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (t != int.class && t != long.class) continue;
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (n.contains("cooldown") || n.contains("delay") || n.contains("timer")
                        || n.contains("attacktime") || n.contains("next") || n.contains("wait") || n.contains("tick")) {
                    try {
                        f.setAccessible(true);
                        if (t == int.class && f.getInt(goal) > 0) {
                            f.setInt(goal, 0);
                        } else if (t == long.class && f.getLong(goal) > 0L) {
                            f.setLong(goal, 0L);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static boolean isBlacklightNativeMob(Mob body) {
        if (body == null) return false;
        ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(body.getType());
        return key != null && "blacklight".equals(key.getNamespace());
    }

    public static boolean hasActiveGoal(UUID playerId) {
        return playerId != null && ACTIVE_GOALS.containsKey(playerId);
    }

    public static Goal findAnyMeleeGoal(ServerPlayer player) {
        if (player == null) return null;
        BodyRecord rec = ACTIVE_BODIES.get(player.getUUID());
        if (rec == null) return null;
        for (var entry : rec.skillGoals().entrySet()) {
            String lower = entry.getKey().toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("melee") || lower.contains("attack") || lower.contains("bite")
                    || lower.contains("claw") || lower.contains("strike") || lower.contains("smash")) {
                return entry.getValue();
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
                case "preset:goliath_eruption" -> com.codex.blacklight.combat.EncounterMove.ERUPTION;
                case "preset:goliath_charge", "preset:juggernaut_charge" -> com.codex.blacklight.combat.EncounterMove.CHARGE;
                case "preset:juggernaut_hammer" -> com.codex.blacklight.combat.EncounterMove.HAMMER;
                case "preset:greene_howl" -> com.codex.blacklight.combat.EncounterMove.HOWL;
                case "preset:greene_orbs" -> com.codex.blacklight.combat.EncounterMove.ORBS;
                case "preset:dragon_dive" -> com.codex.blacklight.combat.EncounterMove.DIVE;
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
                triggerGenericModdedAttackVisual(body);
            }
        }
    }

    private static void triggerGenericModdedAttackVisual(Mob body) {
        try {
            for (java.lang.reflect.Method m : body.getClass().getMethods()) {
                if ("setAttacking".equals(m.getName()) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == boolean.class) {
                    m.invoke(body, true);
                    break;
                }
            }
        } catch (Throwable ignored) {}
        for (Class<?> cls = body.getClass(); cls != null && !cls.getName().startsWith("net.minecraft.") && cls != Object.class; cls = cls.getSuperclass()) {
            for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (n.equals("attackanimationtick") || n.equals("attackticks")
                        || n.equals("attacktick") || n.equals("attacktimer")) {
                    try {
                        f.setAccessible(true);
                        if (f.getInt(body) == 0) {
                            f.setInt(body, 10);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static LivingEntity getOrCreateAimTarget(ServerPlayer player, Vec3 pos) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        AimAnchorEntry entry = AIM_ANCHORS.get(player.getUUID());
        LivingEntity dummy = entry != null ? entry.dummy : null;
        if (dummy == null || !dummy.isAlive() || dummy.isRemoved() || dummy.level() != level) {
            if (dummy != null && !dummy.isRemoved()) dummy.discard();
            var pig = EntityType.PIG.create(level);
            if (pig == null) return null;
            pig.getPersistentData().putBoolean(AIM_TAG, true);
            pig.getPersistentData().putUUID(OWNER_TAG, player.getUUID());
            pig.setBaby(true);
            pig.setNoAi(true);
            pig.setInvisible(true);
            pig.setSilent(true);
            pig.setNoGravity(true);
            pig.noPhysics = true;
            pig.setPos(pos.x, pos.y, pos.z);
            level.addFreshEntity(pig);
            dummy = pig;
        } else {
            dummy.setPos(pos.x, pos.y, pos.z);
        }
        AIM_ANCHORS.put(player.getUUID(), new AimAnchorEntry(dummy, now + 40L));
        return dummy;
    }

    public static boolean hasSpaceForMorph(ServerPlayer player, DisguiseIdentity identity) {
        if (player == null || identity == null || !identity.valid() || player.noPhysics) return true;
        MorphStatsSnapshot stats = identity.profile().stats();
        if (stats.isEmpty()) return true;
        float w = clampedWidth(stats);
        float h = clampedHeight(stats);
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
        DisguiseIdentity identity = player.getData(ModAttachments.DISGUISE_IDENTITY);
        if (!identity.valid()) {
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
            discardBodyRecord(player.getUUID(), rec);
            rec = spawnBody(player, level, identity);
            if (rec != null) {
                ACTIVE_BODIES.put(player.getUUID(), rec);
                identity = maybeUpgradeCapturedSkills(player, rec.body(), identity);
                ACTIVE_BODIES.put(player.getUUID(), new BodyRecord(rec.body(), identity, rec.skillGoals()));
                syncBodyId(player, rec.body().getId());
                applyMorphStats(player, identity);
                player.refreshDimensions();
            }
        }
        if (rec == null) return;

        syncBodyTick(player, rec.body(), identity);
        if ((player.tickCount % 20) == 0) {
            applyMorphStats(player, identity);
        }
    }

    private static DisguiseIdentity maybeUpgradeCapturedSkills(ServerPlayer player, Mob body, DisguiseIdentity identity) {
        var existingSkills = identity.profile().skills();
        boolean missingMouse = existingSkills.stream()
                .noneMatch(s -> s.boundKeyCode() == MorphKeyPool.MOUSE_LEFT || s.boundKeyCode() == MorphKeyPool.MOUSE_RIGHT);
        long seed = body.getUUID().getMostSignificantBits() ^ player.getUUID().getLeastSignificantBits();
        var extracted = MorphSkillExtractor.extract(body, identity.profile().stats().fullCapture(), seed);
        if (extracted.size() <= existingSkills.size() && !missingMouse) {
            return identity;
        }
        var newProfile = new MorphProfile(identity.profile().stats(), extracted, identity.profile().favorite());
        var updated = new DisguiseIdentity(identity.type(), identity.family(), identity.appearance(), newProfile).compact();
        player.setData(ModAttachments.DISGUISE_IDENTITY, updated);
        player.syncData(ModAttachments.DISGUISE_IDENTITY);
        var lib = player.getData(ModAttachments.DISGUISE_LIBRARY);
        var newLib = lib.upsertCapture(updated);
        if (newLib != lib) {
            player.setData(ModAttachments.DISGUISE_LIBRARY, newLib);
            player.syncData(ModAttachments.DISGUISE_LIBRARY);
        }
        return updated;
    }

    public static void removeBody(ServerPlayer player, boolean clearModifiers) {
        if (player == null) return;
        UUID id = player.getUUID();
        BodyRecord rec = ACTIVE_BODIES.remove(id);
        discardBodyRecord(id, rec);
        ACTIVE_GOALS.remove(id);
        ACTIVE_BEHAVIORS.remove(id);
        CAST_WINDOW_UNTIL.remove(id);
        AimAnchorEntry anchor = AIM_ANCHORS.remove(id);
        if (anchor != null && !anchor.dummy.isRemoved()) anchor.dummy.discard();
        if (clearModifiers && APPLIED_STATS.remove(id)) {
            clearMorphStats(player);
            player.refreshDimensions();
        }
        if (player.connection != null) {
            syncBodyId(player, -1);
        }
    }

    private static void discardBodyRecord(UUID ownerId, BodyRecord rec) {
        if (rec == null) return;
        Mob body = rec.body();
        if (body != null && !body.isRemoved()) {
            body.discard();
        }
        ACTIVE_GOALS.remove(ownerId);
    }

    private static BodyRecord spawnBody(ServerPlayer player, ServerLevel level, DisguiseIdentity identity) {
        try {
            var created = identity.entityType().create(level);
            if (!(created instanceof Mob body)) return null;
            if (!identity.appearance().isEmpty()) {
                try { body.load(identity.appearance().copy()); } catch (Throwable ignored) {}
            }
            var data = body.getPersistentData();
            data.putBoolean(BODY_TAG, true);
            data.putUUID(OWNER_TAG, player.getUUID());

            body.setCustomName(null);
            body.setCustomNameVisible(false);
            body.setInvisible(false);
            body.setNoGravity(true);
            body.setPos(player.getX(), player.getY(), player.getZ());
            body.refreshDimensions();
            body.setYRot(player.getYRot());
            body.setXRot(player.getXRot());
            body.yBodyRot = player.yBodyRot;
            body.yHeadRot = player.yHeadRot;

            Map<String, Goal> goalMap = indexAndStripAutonomousAi(body);

            if (identity.profile().stats().nativeInfected()
                    && com.codex.blacklight.infection.NativeInfection.preserve(body)) {
                try {
                    CompoundTag tissue = new CompoundTag();
                    tissue.putInt("Schema", 1);
                    tissue.putLong("Age", Math.max(200L, identity.appearance().getLong("BlacklightNativeAge")));
                    String coreId = identity.appearance().getString("BlacklightNativeCore");
                    if (coreId.isBlank()) coreId = NativeTissue.coreId(body);
                    tissue.putString("Core", coreId);
                    tissue.putLong("SampledAt", level.getGameTime());
                    body.setData(ModAttachments.NATIVE_TISSUE, tissue);

                    CompoundTag nativeData = body.getPersistentData().getCompound("BlacklightNativeInfection").copy();
                    nativeData.putString("Core", coreId);
                    nativeData.putLong("Age", tissue.getLong("Age"));
                    body.getPersistentData().put("BlacklightNativeInfection", nativeData);
                } catch (Throwable ignored) {}
            }

            if (!level.addFreshEntity(body)) return null;
            return new BodyRecord(body, identity, goalMap);
        } catch (Throwable failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.warn("Failed spawning morph body {}", identity.type(), failure);
            return null;
        }
    }

    private static Map<String, Goal> indexAndStripAutonomousAi(Mob body) {
        Map<String, Goal> indexed = new HashMap<>();
        try {
            List<Goal> toRemove = new ArrayList<>();
            for (WrappedGoal wg : new ArrayList<>(body.goalSelector.getAvailableGoals())) {
                Goal g = wg.getGoal();
                if (g != null) {
                    indexed.putIfAbsent(g.getClass().getName(), g);
                    toRemove.add(g);
                }
            }
            for (Goal g : toRemove) {
                body.goalSelector.removeGoal(g);
            }
            List<Goal> targetRemove = new ArrayList<>();
            for (WrappedGoal wg : new ArrayList<>(body.targetSelector.getAvailableGoals())) {
                if (wg.getGoal() != null) targetRemove.add(wg.getGoal());
            }
            for (Goal g : targetRemove) {
                body.targetSelector.removeGoal(g);
            }
        } catch (Throwable ignored) {}
        return indexed;
    }

    private static void syncBodyTick(ServerPlayer player, Mob body, DisguiseIdentity identity) {
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.xo = player.xo;
        body.yo = player.yo;
        body.zo = player.zo;
        Vec3 vel = player.getDeltaMovement();
        body.setDeltaMovement(vel);
        body.setOnGround(player.onGround());
        body.setYRot(player.getYRot());
        body.yRotO = player.yRotO;
        body.setXRot(player.getXRot());
        body.xRotO = player.xRotO;
        body.yBodyRot = player.yBodyRot;
        body.yBodyRotO = player.yBodyRotO;
        body.yHeadRot = player.yHeadRot;
        body.yHeadRotO = player.yHeadRotO;
        body.setPose(player.getPose());
        body.setShiftKeyDown(player.isShiftKeyDown());
        body.setSprinting(player.isSprinting());
        body.setSwimming(player.isSwimming());
        body.fallDistance = 0F;

        float horizSpeed = (float) Math.min(1.0D, vel.horizontalDistance() * 4.0D);
        if (!player.onGround()) horizSpeed *= 0.35F;
        body.walkAnimation.update(horizSpeed, 0.5F);
        body.getNavigation().stop();

        boolean runningSkill = ACTIVE_GOALS.containsKey(player.getUUID())
                || ACTIVE_BEHAVIORS.containsKey(player.getUUID())
                || isCastWindowActive(player.getUUID(), player.level().getGameTime());
        body.setAggressive(runningSkill);
        if (!runningSkill && body.getTarget() != null) {
            setMorphTarget(body, null);
        }

        // Keep health synced proportionally and prevent body from independently dying
        float pFrac = player.getMaxHealth() > 0F ? Mth.clamp(player.getHealth() / player.getMaxHealth(), 0.05F, 1.0F) : 1.0F;
        float bTargetHp = Math.max(1.0F, body.getMaxHealth() * pFrac);
        if (Math.abs(body.getHealth() - bTargetHp) > 0.5F) {
            body.setHealth(bTargetHp);
        }

        // Smooth movement assist for flying & aquatic morphed forms
        if (isFlyingMorph(body) && !player.getAbilities().flying && !player.onGround()
                && !player.isInWater() && !player.isInLava()) {
            Vec3 next = player.getDeltaMovement();
            if (next.y < -0.10D) {
                next = new Vec3(next.x, -0.10D, next.z);
                player.setDeltaMovement(next);
                player.hurtMarked = true;
            }
            if (player.isSprinting()) {
                Vec3 look = player.getLookAngle();
                player.setDeltaMovement(look.scale(0.65D));
                player.hurtMarked = true;
            }
            player.fallDistance = 0F;
        }
        if ((body instanceof WaterAnimal || body.getType() == EntityType.GUARDIAN || body.getType() == EntityType.ELDER_GUARDIAN)
                && player.isUnderWater()) {
            player.setAirSupply(player.getMaxAirSupply());
        }
    }

    public static boolean isFlyingMorph(Mob body) {
        if (body == null) return false;
        if (body instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
            return "air".equals(host.family());
        }
        if (body instanceof com.codex.blacklight.entity.EncounterMob encounter) {
            return encounter.kind() != null && encounter.kind().flying;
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
                || body.getMoveControl() instanceof net.minecraft.world.entity.ai.control.FlyingMoveControl;
    }

    private static void applyMorphStats(ServerPlayer player, DisguiseIdentity identity) {
        MorphStatsSnapshot s = identity.profile().stats();
        if (s.isEmpty()) return;

        ApexWorldData world = ApexWorldData.get(player.server);
        int stage = ApexVirusEngine.effectiveStage(player);
        ApexMorphLimits.Limits limits = ApexMorphLimits.forStage(Math.max(stage, world.stage()), world.active());

        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();

        float targetHp = Mth.clamp(Math.min(limits.maxHealth(), s.maxHealth()), 10.0F, 1_000_000.0F);
        float targetAtk = Mth.clamp(Math.min(limits.maxAttackDamage(), s.attackDamage()), 1.0F, 100_000.0F);
        float targetArmor = Mth.clamp(s.armor(), 0.0F, 100.0F);
        float targetTough = Mth.clamp(s.armorToughness(), 0.0F, 50.0F);
        float targetKb = Mth.clamp(s.knockbackResistance(), 0.0F, 1.0F);

        applyTargetAttribute(player, Attributes.MAX_HEALTH, MORPH_HP_ID, targetHp);
        applyTargetAttribute(player, Attributes.ATTACK_DAMAGE, MORPH_ATK_ID, targetAtk);
        applyTargetAttribute(player, Attributes.ARMOR, MORPH_ARMOR_ID, targetArmor);
        applyTargetAttribute(player, Attributes.ARMOR_TOUGHNESS, MORPH_TOUGH_ID, targetTough);
        applyTargetAttribute(player, Attributes.KNOCKBACK_RESISTANCE, MORPH_KB_ID, targetKb);

        if (s.movementSpeed() > 0.05F) {
            double speedDelta = Mth.clamp((s.movementSpeed() - 0.25D) * 0.45D, -0.25D, 0.45D);
            CombatScale.modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), MORPH_SPEED_ID,
                    speedDelta, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        }
        CombatScale.modifier(player.getAttribute(Attributes.STEP_HEIGHT), MORPH_STEP_ID,
                clampedHeight(s) >= 1.8F ? 0.4D : 0D, AttributeModifier.Operation.ADD_VALUE);

        CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
        APPLIED_STATS.add(player.getUUID());
    }

    private static void clearMorphStats(ServerPlayer player) {
        float beforeMax = player.getMaxHealth();
        float beforeHp = player.getHealth();
        CombatScale.modifier(player.getAttribute(Attributes.MAX_HEALTH), MORPH_HP_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(player.getAttribute(Attributes.ATTACK_DAMAGE), MORPH_ATK_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(player.getAttribute(Attributes.ARMOR), MORPH_ARMOR_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(player.getAttribute(Attributes.ARMOR_TOUGHNESS), MORPH_TOUGH_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), MORPH_KB_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(player.getAttribute(Attributes.MOVEMENT_SPEED), MORPH_SPEED_ID, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.modifier(player.getAttribute(Attributes.STEP_HEIGHT), MORPH_STEP_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        CombatScale.preserveHealthFraction(player, beforeMax, beforeHp);
    }

    private static void applyTargetAttribute(
            LivingEntity entity,
            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr,
            ResourceLocation id,
            double targetValue) {
        var inst = entity.getAttribute(attr);
        if (inst == null || !Double.isFinite(targetValue)) return;
        double otherAdd = 0D;
        double mulBaseSum = 0D;
        double mulTotalProd = 1.0D;
        for (AttributeModifier mod : inst.getModifiers()) {
            if (id.equals(mod.id())) continue;
            switch (mod.operation()) {
                case ADD_VALUE -> otherAdd += mod.amount();
                case ADD_MULTIPLIED_BASE -> mulBaseSum += mod.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotalProd *= (1.0D + mod.amount());
            }
        }
        double scale = Math.max(0.01D, (1.0D + mulBaseSum) * mulTotalProd);
        double neededAdd = (targetValue / scale) - (inst.getBaseValue() + otherAdd);
        CombatScale.modifier(inst, id, neededAdd, AttributeModifier.Operation.ADD_VALUE);
    }

    private static void syncBodyId(ServerPlayer player, int bodyId) {
        if (player.connection == null) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new MorphPayloads.MorphBodySyncPayload(player.getUUID(), bodyId));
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

    @SubscribeEvent
    public static void onEntitySize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player player) || player.level() == null
                || !ModAttachments.available(player)) {
            return;
        }
        var ps = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE, null);
        if (ps == null || !ps.isInfected() || !ps.isPrototypeMode() || !ps.isDisguised()) return;
        var identity = ModAttachments.peekData(player, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        if (!identity.valid()) return;
        MorphStatsSnapshot s = identity.profile().stats();
        if (s.isEmpty()) return;
        event.setNewSize(EntityDimensions.scalable(clampedWidth(s), clampedHeight(s)).withEyeHeight(clampedEye(s)));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().overworld().getGameTime();
        Iterator<Map.Entry<UUID, ActiveGoalRun>> it = ACTIVE_GOALS.entrySet().iterator();
        while (it.hasNext()) {
            ActiveGoalRun run = it.next().getValue();
            if (run.body.isRemoved() || !run.body.isAlive() || run.ticksLeft <= 0
                    || (run.elapsed >= 12 && !safeCanContinue(run.goal))) {
                try { run.goal.stop(); } catch (Throwable ignored) {}
                setMorphTarget(run.body, null);
                it.remove();
                continue;
            }
            try {
                if (run.target != null && run.target.isAlive()) {
                    setMorphTarget(run.body, run.target);
                    run.body.getLookControl().setLookAt(run.target);
                }
                run.goal.tick();
            } catch (Throwable ignored) {
                run.ticksLeft = 0;
            }
            run.elapsed++;
            run.ticksLeft--;
        }

        Iterator<Map.Entry<UUID, ActiveBehaviorRun>> bit = ACTIVE_BEHAVIORS.entrySet().iterator();
        while (bit.hasNext()) {
            ActiveBehaviorRun run = bit.next().getValue();
            if (run.body.isRemoved() || !run.body.isAlive() || run.ticksLeft <= 0
                    || !(run.body.level() instanceof ServerLevel sl)) {
                if (run.body.level() instanceof ServerLevel sl) {
                    try { run.behavior.doStop(sl, run.body, now); } catch (Throwable ignored) {}
                }
                setMorphTarget(run.body, null);
                bit.remove();
                continue;
            }
            try {
                if (run.target != null && run.target.isAlive()) {
                    setMorphTarget(run.body, run.target);
                    run.body.getLookControl().setLookAt(run.target);
                }
                run.behavior.tickOrStop(sl, run.body, now);
            } catch (Throwable ignored) {
                run.ticksLeft = 0;
            }
            run.ticksLeft--;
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

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide) return;

        if (isAimAnchor(victim)) {
            event.setCanceled(true);
            return;
        }

        Entity attacker = event.getSource().getEntity();
        Entity direct = event.getSource().getDirectEntity();

        // Block any self-damage or friendly fire from our MorphBody / cast-window projectiles
        UUID atkOwner = ownerOf(attacker);
        if (atkOwner == null) atkOwner = ownerOf(direct);
        if (atkOwner != null) {
            if (atkOwner.equals(victim.getUUID()) || (ParasiteSupremacy.isBlacklightUnit(victim) && !(victim instanceof Player))) {
                event.setCanceled(true);
                return;
            }
        }

        if (isMorphBody(victim)) {
            event.setCanceled(true);
            UUID ownerId = ownerOf(victim);
            if (ownerId == null || !(victim.level() instanceof ServerLevel sl)) return;
            Player owner = sl.getServer().getPlayerList().getPlayer(ownerId);
            if (owner != null && owner.isAlive() && !ownerId.equals(attacker == null ? null : attacker.getUUID())) {
                if (atkOwner != null && atkOwner.equals(ownerId)) return;
                victim.hurtTime = 10;
                victim.hurtDuration = 10;
                owner.hurt(event.getSource(), event.getAmount());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl) || !sl.getServer().isSameThread()
                || event.isCanceled() || event.loadedFromDisk()) {
            return;
        }
        Entity spawned = event.getEntity();
        if (isMorphBody(spawned) || isAimAnchor(spawned)) return;

        long now = sl.getGameTime();
        if (spawned instanceof Projectile || spawned instanceof net.minecraft.world.entity.AreaEffectCloud
                || spawned instanceof net.minecraft.world.entity.projectile.EvokerFangs) {
            Entity existingOwner = spawned instanceof TraceableEntity te ? te.getOwner() : null;
            if (existingOwner != null && isMorphBody(existingOwner)) {
                UUID ownerId = ownerOf(existingOwner);
                if (ownerId != null) {
                    Player p = sl.getServer().getPlayerList().getPlayer(ownerId);
                    if (p != null && spawned instanceof Projectile proj) proj.setOwner(p);
                    spawned.getPersistentData().putUUID(OWNER_TAG, ownerId);
                }
                return;
            }
            for (var entry : ACTIVE_BODIES.entrySet()) {
                Mob body = entry.getValue().body();
                if (isCastWindowActive(entry.getKey(), now) && body.level() == sl && spawned.distanceToSqr(body) <= 64.0D) {
                    Player p = sl.getServer().getPlayerList().getPlayer(entry.getKey());
                    if (p != null && spawned instanceof Projectile proj) proj.setOwner(p);
                    spawned.getPersistentData().putUUID(OWNER_TAG, entry.getKey());
                    break;
                }
            }
        } else if (spawned instanceof LivingEntity && !(spawned instanceof Player)) {
            for (var entry : ACTIVE_BODIES.entrySet()) {
                Mob body = entry.getValue().body();
                if (isCastWindowActive(entry.getKey(), now) && body.level() == sl && spawned.distanceToSqr(body) <= 64.0D) {
                    spawned.getPersistentData().putUUID(OWNER_TAG, entry.getKey());
                    break;
                }
            }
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

    private static boolean safeCanContinue(Goal goal) {
        try {
            return goal.canContinueToUse();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (isMorphBody(event.getEntity())) {
            UUID ownerId = ownerOf(event.getEntity());
            if (!Boolean.TRUE.equals(INTERNAL_TARGET_SET.get())
                    && !ACTIVE_GOALS.containsKey(ownerId)
                    && !ACTIVE_BEHAVIORS.containsKey(ownerId)
                    && !isCastWindowActive(ownerId, event.getEntity().level().getGameTime())) {
                event.setNewAboutToBeSetTarget(null);
            }
            return;
        }
        if (isAimAnchor(event.getNewAboutToBeSetTarget())) {
            if (!(isMorphBody(event.getEntity()) && java.util.Objects.equals(ownerOf(event.getEntity()), ownerOf(event.getNewAboutToBeSetTarget())))) {
                event.setNewAboutToBeSetTarget(null);
            }
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer observer) {
            Mob body = activeBody(target);
            if (body != null) {
                PacketDistributor.sendToPlayer(observer,
                        new MorphPayloads.MorphBodySyncPayload(target.getUUID(), body.getId()));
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
                discardBodyRecord(e.getKey(), e.getValue());
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (var e : ACTIVE_BODIES.entrySet()) {
            discardBodyRecord(e.getKey(), e.getValue());
        }
        ACTIVE_BODIES.clear();
        ACTIVE_GOALS.clear();
        CAST_WINDOW_UNTIL.clear();
        for (var a : AIM_ANCHORS.values()) {
            if (!a.dummy.isRemoved()) a.dummy.discard();
        }
        AIM_ANCHORS.clear();
        APPLIED_STATS.clear();
    }
}
