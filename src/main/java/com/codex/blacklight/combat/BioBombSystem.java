package com.codex.blacklight.combat;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.TendrilWebEntity;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.infection.InfectedAttackStyle;
import com.codex.blacklight.item.SymbioteCharm;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.power.CombatSkill;
import com.codex.blacklight.power.HellerWeaponRules;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModWeaponSounds;
import com.codex.blacklight.world.FieldNotes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Prototype 2 Bio-Bomb system (Forge 1.20.1): implant a biomass explosive into a held or stealth-grabbed host.
 * Supports thrown projectile detonation (1.75s or proximity impact -> 0.5s spike convulsion -> Level 5 12m Black Hole web)
 * and stealth covert implant (3.5s panicked stumble + AI diversion -> convulsion -> Black Hole web).
 */
@EventBusSubscriber(modid = "blacklight")
public final class BioBombSystem {
    private static final class ActiveBomb {
        final ServerLevel level;
        final UUID ownerUuid;
        final int victimId;
        long startTick;
        int fuseTicks;
        boolean held;
        boolean thrown;
        Vec3 panicDir;
        boolean convulsing;
        boolean detonating;
        boolean detonated;

        ActiveBomb(ServerLevel level, UUID ownerUuid, int victimId, long startTick, int fuseTicks, boolean held, boolean thrown, Vec3 panicDir) {
            this.level = level;
            this.ownerUuid = ownerUuid;
            this.victimId = victimId;
            this.startTick = startTick;
            this.fuseTicks = fuseTicks;
            this.held = held;
            this.thrown = thrown;
            this.panicDir = panicDir;
        }
    }

    private static final Map<UUID, ActiveBomb> ACTIVE = new HashMap<>();

    private BioBombSystem() {}

    public static boolean isArmed(LivingEntity entity) {
        return entity != null && ACTIVE.containsKey(entity.getUUID());
    }

    private static void startCooldown(ServerPlayer player, long now) {
        long until = now + HellerWeaponRules.bioBombCooldownTicks(ModAttachments.getData(player, ModAttachments.PLAYER_STATE));
        ModAttachments.setData(player, ModAttachments.BIO_BOMB_READY_AT, until);
    }

    public static int remainingTicks(Player player) {
        return remainingTicks(player.level().getGameTime(), ModAttachments.peekData(player, ModAttachments.BIO_BOMB_READY_AT, 0L));
    }

    static int remainingTicks(long now, long until) {
        return (int)Math.max(0L, Math.min(HellerWeaponRules.BIO_BOMB_COOLDOWN_TICKS, until - now));
    }

    static void reject(ServerPlayer player) {
        int remaining = remainingTicks(player);
        player.displayClientMessage(remaining > 0
                ? Component.translatable("hud.blacklight.bio_bomb_cooldown", (remaining + 19) / 20)
                : Component.translatable("message.blacklight.bio_bomb_unavailable"), true);
    }

    private static boolean ready(Player player) {
        return player != null && player.isAlive() && !player.isSpectator() && remainingTicks(player) == 0
                && HellerWeaponRules.canUseBioBomb(ModAttachments.getData(player, ModAttachments.PLAYER_STATE));
    }

    /** UI is a prediction. Every server entry checks current ownership, PvP rules and cooldown again. */
    public static boolean canImplant(Player player, LivingEntity victim) {
        return ready(player) && eligibleHost(player, victim);
    }

    private static boolean eligibleHost(Player player, LivingEntity victim) {
        if (victim == null || victim == player) return false;
        if (!victim.isAlive() || victim.isRemoved() || victim.level() != player.level()) return false;
        if (player.level().isClientSide ? ModAttachments.peekData(victim, ModAttachments.BIO_BOMB_HOST, 0L) != 0L
                : ACTIVE.containsKey(victim.getUUID())) return false;
        if (CombatTargeting.anchoredBody(victim) || (victim instanceof BlacklightInfectedHost host && host.giantBoss())) {
            return false;
        }
        if (!mayAffectHost(player, victim)) return false;
        var grip = ModAttachments.peekData(victim, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        return !grip.active() || (grip.consumerId() == player.getId() && ConsumeVisual.carrying(grip.stage()));
    }

    // CombatTargeting.damageable excludes all carried bodies, including our own held target.
    private static boolean mayAffectHost(Player owner, LivingEntity victim) {
        if (owner == null || owner.isRemoved() || owner.isSpectator() || owner.level() != victim.level()
                || victim.isSpectator() || victim.isInvulnerable()
                || com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(victim)) return false;
        return victim instanceof Player other ? MultiplayerRules.canPvpDamage(owner, other)
                : !MultiplayerRules.areAllies(owner, victim);
    }

    static void disarmHeld(ServerPlayer player, LivingEntity victim) {
        ActiveBomb bomb = ACTIVE.get(victim.getUUID());
        if (bomb != null && bomb.held && bomb.ownerUuid.equals(player.getUUID())) {
            ACTIVE.remove(victim.getUUID());
            if (!victim.isRemoved()) ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST, 0L);
        }
    }

    public static LivingEntity findStealthTarget(Player player) {
        if (!ready(player)) return null;
        double range = HellerWeaponRules.BIO_BOMB_STEALTH_RANGE;
        double maxSq = range * range;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        LivingEntity best = null;
        double bestDistSq = maxSq;
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range + 0.5))) {
            if (!eligibleHost(player, e) || ConsumeSystem.grappleProtected(e)) continue;
            Vec3 center = e.getBoundingBox().getCenter();
            Vec3 rel = center.subtract(eye);
            double dSq = rel.lengthSqr();
            if (dSq > bestDistSq || dSq < 1e-4) continue;
            if (rel.normalize().dot(look) < 0.45) continue;
            if (!player.hasLineOfSight(e)) continue;
            bestDistSq = dSq;
            best = e;
        }
        return best;
    }

    /** Prototype 2 held implant: infect the victim in hand while keeping the player in HOLD stance to aim & throw. */
    public static boolean implantInHand(ServerPlayer player, LivingEntity victim) {
        if (!(player.level() instanceof ServerLevel serverLevel) || !canImplant(player, victim)) {
            return false;
        }
        long now = serverLevel.getGameTime();
        Vec3 flatLook = new Vec3(player.getLookAngle().x, 0.0, player.getLookAngle().z);
        Vec3 panicDir = flatLook.lengthSqr() > 1e-4 ? flatLook.normalize() : new Vec3(0, 0, 1);
        int fuse = HellerWeaponRules.BIO_BOMB_HELD_MAX_TICKS;
        ACTIVE.put(victim.getUUID(), new ActiveBomb(serverLevel, player.getUUID(), victim.getId(), now,
                fuse, true, false, panicDir));
        startCooldown(player, now);
        ModAttachments.setData(player, ModAttachments.BIO_BOMB_CONTACT, (now << 32) | (victim.getId() & 0xffffffffL));

        ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                HellerWeaponRules.packBioBombHost(now, fuse, HellerWeaponRules.BIO_BOMB_STAGE_ARMED));

        Vec3 vc = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
        serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, vc.x, vc.y, vc.z, 8, .21, .24, .21, .045);
        ModWeaponSounds.spatial(player, "skill.tendril", vc, 0.90F, 1.12F);
        ModWeaponSounds.spatial(player, "consume.tear", vc, 0.65F, 1.05F);
        PacketDistributor.sendToPlayer(player, new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.WHIP_SNAP, 0.55F));
        FieldNotes.record(player, Component.translatable("message.blacklight.bio_bomb_implanted"));
        return true;
    }

    /** Transition an in-hand armed Bio-Bomb into thrown projectile mode (1.75s fuse from release). */
    public static void onHostThrown(ServerPlayer player, LivingEntity victim) {
        if (victim == null) return;
        ActiveBomb bomb = ACTIVE.get(victim.getUUID());
        if (bomb == null || bomb.detonated || !bomb.held || !bomb.ownerUuid.equals(player.getUUID())) return;
        bomb.held = false;
        bomb.thrown = true;
        long now = bomb.level.getGameTime();
        long implantedAt = bomb.startTick;
        bomb.startTick = now;
        bomb.fuseTicks = HellerWeaponRules.BIO_BOMB_FUSE_TICKS;
        if (!bomb.convulsing) {
            ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                    HellerWeaponRules.packBioBombHost(now, bomb.fuseTicks, HellerWeaponRules.BIO_BOMB_STAGE_ARMED, implantedAt));
        }
    }

    /** Transition an in-hand armed Bio-Bomb to released stumbling panic mode when set down with Grab/E. */
    public static void onHostReleased(ServerPlayer player, LivingEntity victim) {
        if (victim == null) return;
        ActiveBomb bomb = ACTIVE.get(victim.getUUID());
        if (bomb == null || bomb.detonated || !bomb.held || !bomb.ownerUuid.equals(player.getUUID())) return;
        if (victim.isRemoved() || !mayAffectHost(player, victim)) {
            disarmHeld(player, victim);
            return;
        }
        bomb.held = false;
        bomb.thrown = false;
        long now = bomb.level.getGameTime();
        long implantedAt = bomb.startTick;
        bomb.startTick = now;
        bomb.fuseTicks = HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS;
        if (!bomb.convulsing) {
            ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                    HellerWeaponRules.packBioBombHost(now, bomb.fuseTicks, HellerWeaponRules.BIO_BOMB_STAGE_ARMED, implantedAt));
        }
        if (player != null) {
            Vec3 flatLook = new Vec3(player.getLookAngle().x, 0.0, player.getLookAngle().z);
            if (flatLook.lengthSqr() > 1e-4) bomb.panicDir = flatLook.normalize();
        }
        Vec3 nudge = bomb.panicDir.scale(0.28D).add(0.0, 0.08D, 0.0);
        victim.setDeltaMovement(nudge);
        victim.hurtMarked = true;
    }

    /** Snap an armed thrown Bio-Bomb straight into 0.5s spike convulsion on landing/impact. */
    public static void triggerImpactConvulsion(LivingEntity victim) {
        if (victim == null) return;
        ActiveBomb bomb = ACTIVE.get(victim.getUUID());
        if (bomb == null || bomb.detonated || bomb.convulsing) return;
        long now = bomb.level.getGameTime();
        int elapsed = (int) Math.max(0L, now - bomb.startTick);
        bomb.fuseTicks = Math.min(bomb.fuseTicks, elapsed + HellerWeaponRules.BIO_BOMB_CONVULSE_TICKS);
    }

    public static boolean implantAndLaunch(ServerPlayer player, LivingEntity victim) {
        if (!(player.level() instanceof ServerLevel serverLevel) || !canImplant(player, victim)) {
            return false;
        }
        long now = serverLevel.getGameTime();
        Vec3 look = player.getLookAngle().normalize();
        ACTIVE.put(victim.getUUID(), new ActiveBomb(serverLevel, player.getUUID(), victim.getId(), now,
                HellerWeaponRules.BIO_BOMB_FUSE_TICKS, false, true, new Vec3(look.x, 0, look.z)));
        startCooldown(player, now);

        ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                HellerWeaponRules.packBioBombHost(now, HellerWeaponRules.BIO_BOMB_FUSE_TICKS, HellerWeaponRules.BIO_BOMB_STAGE_ARMED));
        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, HellerWeaponRules.BIO_BOMB_FUSE_TICKS, 1, false, false));

        Vec3 launch = new Vec3(
                look.x * HellerWeaponRules.BIO_BOMB_THROW_SPEED,
                Math.max(0.30D, look.y * HellerWeaponRules.BIO_BOMB_THROW_SPEED + 0.34D),
                look.z * HellerWeaponRules.BIO_BOMB_THROW_SPEED);
        victim.setOnGround(false);
        victim.setDeltaMovement(launch);
        victim.hurtMarked = true;

        Vec3 vc = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
        serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, vc.x, vc.y, vc.z, 8, .21, .24, .21, .045);
        ModWeaponSounds.spatial(player, "skill.tendril", vc, 0.90F, 1.12F);
        ModWeaponSounds.spatial(player, "consume.tear", vc, 0.65F, 1.05F);
        PacketDistributor.sendToPlayer(player, new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.WHIP_SNAP, 0.55F));
        FieldNotes.record(player, Component.translatable("message.blacklight.bio_bomb_implanted"));
        return true;
    }

    public static boolean implantStealth(ServerPlayer player, LivingEntity victim) {
        if (!(player.level() instanceof ServerLevel serverLevel) || !canImplant(player, victim)) {
            return false;
        }
        long now = serverLevel.getGameTime();
        Vec3 flatLook = new Vec3(player.getLookAngle().x, 0.0, player.getLookAngle().z);
        Vec3 panicDir = flatLook.lengthSqr() > 1e-4 ? flatLook.normalize() : new Vec3(0, 0, 1);
        ACTIVE.put(victim.getUUID(), new ActiveBomb(serverLevel, player.getUUID(), victim.getId(), now,
                HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS, false, false, panicDir));
        startCooldown(player, now);
        ModAttachments.setData(player, ModAttachments.BIO_BOMB_CONTACT, (now << 32) | (victim.getId() & 0xffffffffL));

        ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                HellerWeaponRules.packBioBombHost(now, HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS, HellerWeaponRules.BIO_BOMB_STAGE_ARMED));
        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, HellerWeaponRules.BIO_BOMB_STEALTH_FUSE_TICKS, 0, false, false));

        Vec3 nudge = panicDir.scale(0.25D).add(0.0, 0.08D, 0.0);
        victim.setDeltaMovement(victim.getDeltaMovement().scale(0.3).add(nudge));
        victim.hurtMarked = true;

        Vec3 vc = victim.position().add(0.0, victim.getBbHeight() * 0.5, 0.0);
        serverLevel.sendParticles(ParticleTypes.CRIMSON_SPORE, vc.x, vc.y, vc.z, 6, .17, .25, .17, .03);
        ModWeaponSounds.spatial(player, "consume.tear", vc, 0.55F, 0.85F);
        ModWeaponSounds.spatial(player, "skill.tendril", vc, 0.50F, 1.25F);
        FieldNotes.record(player, Component.translatable("message.blacklight.bio_bomb_stealth_implanted"));
        return true;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (ACTIVE.isEmpty()) return;
        List<UUID> remove = new ArrayList<>();
        for (var entry : new ArrayList<>(ACTIVE.entrySet())) {
            ActiveBomb bomb = entry.getValue();
            if (bomb.detonated) {
                remove.add(entry.getKey());
                continue;
            }
            Entity entity = bomb.level.getEntity(bomb.victimId);
            if (!(entity instanceof LivingEntity victim) || victim.isRemoved() || !entry.getKey().equals(victim.getUUID())) {
                remove.add(entry.getKey());
                continue;
            }
            // Teams, game modes and PvP permissions can change while the effect is active.
            Player source = bomb.level.getPlayerByUUID(bomb.ownerUuid);
            if (!mayAffectHost(source, victim)) {
                ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST, 0L);
                remove.add(entry.getKey());
                continue;
            }
            long now = bomb.level.getGameTime();
            int elapsed = (int) Math.max(0L, now - bomb.startTick);
            if (!victim.isAlive() || elapsed >= bomb.fuseTicks) {
                detonate(bomb, victim);
                remove.add(entry.getKey());
                continue;
            }

            if (!bomb.held && bomb.thrown && !bomb.convulsing && elapsed >= 4) {
                boolean collided = elapsed >= 6 && (victim.horizontalCollision || victim.verticalCollision || victim.onGround());
                if (!collided) {
                    double rSq = HellerWeaponRules.BIO_BOMB_IMPACT_TRIGGER_RADIUS * HellerWeaponRules.BIO_BOMB_IMPACT_TRIGGER_RADIUS;
                    AABB box = victim.getBoundingBox().inflate(HellerWeaponRules.BIO_BOMB_IMPACT_TRIGGER_RADIUS);
                    for (LivingEntity other : bomb.level.getEntitiesOfClass(LivingEntity.class, box)) {
                        if (other == victim || !CombatTargeting.damageable(source, other)) continue;
                        if (other.distanceToSqr(victim) <= rSq) {
                            collided = true;
                            break;
                        }
                    }
                }
                if (collided) {
                    bomb.fuseTicks = Math.min(bomb.fuseTicks, elapsed + HellerWeaponRules.BIO_BOMB_CONVULSE_TICKS);
                }
            }

            if (!bomb.held && !bomb.thrown && !bomb.convulsing) {
                if (elapsed % 4 == 0) {
                    double sway = Math.sin(elapsed * 0.45) * 0.08;
                    Vec3 side = new Vec3(-bomb.panicDir.z, 0.0, bomb.panicDir.x);
                    Vec3 stumble = bomb.panicDir.scale(0.18).add(side.scale(sway));
                    victim.setDeltaMovement(stumble.x, victim.getDeltaMovement().y, stumble.z);
                    victim.hurtMarked = true;
                }
                if (elapsed % 15 == 5) {
                    AABB lureBox = victim.getBoundingBox().inflate(10.0D);
                    for (Mob bystander : bomb.level.getEntitiesOfClass(Mob.class, lureBox)) {
                        if (bystander == victim || !bystander.isAlive() || bystander.getTarget() != null) continue;
                        if (CombatTargeting.anchoredBody(bystander) || !CombatTargeting.damageable(source, bystander)) continue;
                        bystander.getNavigation().moveTo(victim, 1.05D);
                    }
                }
            }

            int remaining = bomb.fuseTicks - elapsed;
            if (!bomb.convulsing && remaining <= HellerWeaponRules.BIO_BOMB_CONVULSE_TICKS) {
                bomb.convulsing = true;
                if (bomb.held) {
                    bomb.held = false;
                    ConsumeSystem.releaseForBioBomb(victim);
                }
                ConsumeSystem.cancelThrown(victim);
                victim.setDeltaMovement(0.0, Math.min(0.0, victim.getDeltaMovement().y), 0.0);
                victim.hurtMarked = true;
                ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST,
                        HellerWeaponRules.packBioBombHost(now, HellerWeaponRules.BIO_BOMB_CONVULSE_TICKS, HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE));
                Vec3 center = victim.position().add(0.0, victim.getBbHeight() * 0.55, 0.0);
                if (source instanceof ServerPlayer sp) {
                    ModWeaponSounds.spatial(sp, "skill.tendril", center, 0.95F, 1.35F);
                    ModWeaponSounds.spatial(sp, "consume.tear", center, 0.85F, 0.90F);
                }
            }

            Vec3 center = victim.position().add(0.0, victim.getBbHeight() * 0.55, 0.0);
            if (bomb.convulsing) {
                double jx = Math.sin(elapsed * 2.7) * 0.035;
                double jz = Math.cos(elapsed * 3.1) * 0.035;
                double vy = victim.onGround() ? 0.0D : Math.max(-0.35D, victim.getDeltaMovement().y - 0.08D);
                victim.setDeltaMovement(jx, vy, jz);
                victim.hurtMarked = true;
                if (elapsed % 2 == 0) {
                    bomb.level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z, 4, 0.24, 0.32, 0.24, 0.045);
                }
            } else {
                int pulseInterval = HellerWeaponRules.bioBombPulseInterval(elapsed, bomb.fuseTicks);
                if (elapsed > 0 && elapsed % pulseInterval == 0) {
                    float pitch = 0.78F + 0.72F * Math.min(1.0F, (float) elapsed / (float) Math.max(1, bomb.fuseTicks));
                    bomb.level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z, 3, 0.16, 0.24, 0.16, 0.025);
                    if (source instanceof ServerPlayer sp) {
                        ModWeaponSounds.spatial(sp, "consume.tear", center, 0.55F, pitch);
                    }
                }
            }
        }
        for (UUID key : remove) {
            ACTIVE.remove(key);
        }
    }

    /** Prototype 2 biobomb_invulnerable: keep armed host alive until detonation gib-explosion. */
    @SubscribeEvent
    public static void protectArmedHost(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) return;
        ActiveBomb bomb = ACTIVE.get(event.getEntity().getUUID());
        if (bomb != null && !bomb.detonating && !bomb.detonated) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void death(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        ActiveBomb bomb = ACTIVE.remove(event.getEntity().getUUID());
        if (bomb != null && !bomb.detonated) {
            detonate(bomb, event.getEntity());
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ACTIVE.clear();
    }

    private static void detonate(ActiveBomb bomb, LivingEntity victim) {
        if (bomb.held) {
            bomb.held = false;
            ConsumeSystem.releaseForBioBomb(victim);
        }
        ConsumeSystem.cancelThrown(victim);
        bomb.detonating = true;
        bomb.detonated = true;
        ModAttachments.setData(victim, ModAttachments.BIO_BOMB_HOST, 0L);

        double groundY = victim.getY();
        boolean hasGround = false;
        double scanStartY = Math.floor(victim.getY() + 0.15D);
        for (int dy = 0; dy <= 6; dy++) {
            BlockPos pos = BlockPos.containing(victim.getX(), scanStartY - dy, victim.getZ());
            if (pos.getY() < bomb.level.getMinBuildHeight() || !bomb.level.isLoaded(pos)) break;
            var shape = bomb.level.getBlockState(pos).getCollisionShape(bomb.level, pos);
            if (!shape.isEmpty()) {
                groundY = pos.getY() + shape.max(Direction.Axis.Y);
                hasGround = true;
                break;
            }
        }
        Vec3 center = new Vec3(victim.getX(), HellerWeaponRules.groundedBioBombY(victim.getY(), victim.getBbHeight(), groundY, hasGround), victim.getZ());
        Player ownerPlayer = bomb.level.getPlayerByUUID(bomb.ownerUuid);
        ServerPlayer owner = ownerPlayer instanceof ServerPlayer sp ? sp : null;

        if (!mayAffectHost(owner, victim)) return;
        TendrilWebEntity.createBioBomb(bomb.level, owner, center, victim.getId());

        boolean bossRules = BossSkillDamage.applies(victim);
        boolean bossHost = bossRules || CombatTargeting.anchoredBody(victim)
                || (victim instanceof BlacklightInfectedHost h && h.giantBoss())
                || victim instanceof Player;
        if (victim.isAlive()) {
            float rawHostDmg = HellerWeaponRules.BIO_BOMB_INITIAL_DAMAGE
                    * (owner != null ? HellerWeaponRules.bioBombDamageMultiplier(ModAttachments.getData(owner, ModAttachments.PLAYER_STATE)) : 1.0F);
            float hostDmg = CombatScale.weaponContact(victim,
                    owner != null ? SymbioteCharm.attackBase(owner, rawHostDmg) : rawHostDmg);
            if (!bossHost) {
                hostDmg = Math.max(hostDmg, victim.getHealth() + victim.getAbsorptionAmount() + 20.0F);
            }
            if (!bossRules) victim.invulnerableTime = 0;
            var dmgSrc = owner != null ? bomb.level.damageSources().playerAttack(owner) : bomb.level.damageSources().magic();
            victim.hurt(dmgSrc, hostDmg);
        }
        if (victim.isDeadOrDying()) {
            if (!bossHost && HeavyBlow.shatter(victim, Vec3.ZERO)) {
                // Disintegrate non-boss host into biomass flesh chunks at the web center
            } else if (RagdollImpact.supportedBody(victim)) {
                ModAttachments.setData(victim, ModAttachments.DISMEMBER,
                        ModAttachments.getData(victim, ModAttachments.DISMEMBER) | WeaponDismemberment.MESH_CUT);
            }
        }
        if (owner != null && PlayerHitEffects.fleshBody(victim)) {
            PlayerHitEffects.emit(owner, victim, InfectedAttackStyle.BURST, 1.80F, WeaponCutContact.Report.NONE);
        }

        // The client draws the rupture from the actual web origin. Keep the center legible.
        bomb.level.sendParticles(ParticleTypes.CRIMSON_SPORE, center.x, center.y, center.z, 18, .42, .38, .42, .12);
        if (owner != null) {
            ModWeaponSounds.spatial(owner, "skill.tendril", center, 1.0F, 0.72F);
            ModWeaponSounds.spatial(owner, "consume.crush", center, 0.95F, 0.78F);
            PacketDistributor.sendToPlayer(owner, new PhysicalFeedbackPayload(PhysicalFeedbackPayload.Effect.CLAW_HEAVY, 1.35F));
        }
    }
}
