package com.codex.blacklight.disguise;

import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.world.FieldNotes;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Executes captured skills on the player's Live Symbiont Body across all 4 extraction layers,
 * syncing animations/events cleanly while respecting stage caps and per-slot cooldowns.
 */
public final class MorphSkillExecutor {
    private static final Map<UUID, long[]> PLAYER_COOLDOWNS = new ConcurrentHashMap<>();

    private MorphSkillExecutor() {}

    public static void clearCooldowns(UUID playerId) {
        if (playerId != null) PLAYER_COOLDOWNS.remove(playerId);
    }

    public static boolean triggerSlot(ServerPlayer player, int slotIndex) {
        return triggerSlot(player, slotIndex, 0.0F);
    }

    public static boolean triggerSlot(ServerPlayer player, int slotIndex, float rawCharge) {
        if (player == null || player.level().isClientSide || !DisguiseSystem.active(player)
                || player.isSpectator() || slotIndex < 0 || slotIndex >= MorphProfile.MAX_SKILLS) {
            return false;
        }
        float charge = Float.isFinite(rawCharge) ? net.minecraft.util.Mth.clamp(rawCharge, 0.0F, 1.0F) : 0.0F;
        DisguiseIdentity identity = player.getData(ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        if (slotIndex >= skills.size()) return false;

        Mob body = MorphBodyManager.activeBody(player);
        CapturedSkill skill = skills.get(slotIndex);

        long now = player.level().getGameTime();
        long[] cds = PLAYER_COOLDOWNS.computeIfAbsent(player.getUUID(), ignored -> new long[MorphProfile.MAX_SKILLS]);
        if (now < cds[slotIndex]) {
            long sec = Math.max(1L, (cds[slotIndex] - now + 19L) / 20L);
            Component msg = Component.translatable("message.blacklight.species_cooldown", sec);
            player.displayClientMessage(msg, true);
            FieldNotes.record(player, msg);
            return false;
        }

        boolean executed = false;
        player.swing(InteractionHand.MAIN_HAND, true);

        if (body != null) {
            MorphBodyManager.markCastWindow(player, 45L);
            MorphBodyManager.triggerBodyAttackAnimation(player, body, skill, charge);
        }

        try {
            executed = switch (skill.kind()) {
                case PRESET_BOSS -> executePreset(player, body, skill, charge);
                case RANGED_MOB -> executeRanged(player, body, charge);
                case AI_GOAL -> executeAiGoal(player, body, skill, charge);
                case ANIM_ACTION -> executeAnimOrMethod(player, body, skill, charge);
                case NATIVE_MELEE -> executeNativeMelee(player, body, charge);
                case SPECIES_TRAIT -> SpeciesAbilities.activate(player) || executeNativeMelee(player, body, charge);
            };
        } catch (Throwable failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Morph skill fallback for {}", skill.skillId(), failure);
            executed = executeNativeMelee(player, body, charge);
        }

        if (!executed) return false;

        int cooldownTicks = switch (skill.kind()) {
            case NATIVE_MELEE -> charge < 0.15F ? Math.min(skill.cooldownTicks(), 8) : Math.min(skill.cooldownTicks(), 18);
            case RANGED_MOB -> Math.min(skill.cooldownTicks(), 20);
            case AI_GOAL, ANIM_ACTION -> Math.min(skill.cooldownTicks(), 30);
            default -> skill.cooldownTicks();
        };
        long readyAt = now + cooldownTicks;
        cds[slotIndex] = readyAt;
        if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new MorphPayloads.MorphCooldownSyncPayload(slotIndex, readyAt));
        }
        DisguiseSystem.speciesAttack(player);
        return true;
    }

    public static void mirrorLeftClick(ServerPlayer player, Entity target) {
        Mob body = MorphBodyManager.activeBody(player);
        if (body == null) return;
        body.swing(InteractionHand.MAIN_HAND);
        player.serverLevel().broadcastEntityEvent(body, (byte) 4);
        if (target instanceof LivingEntity living && living.isAlive() && !living.getUUID().equals(player.getUUID())) {
            MorphBodyManager.markCastWindow(player, 15L);
            MorphBodyManager.setMorphTarget(body, living);
            try {
                body.doHurtTarget(living);
            } catch (Throwable ignored) {
            } finally {
                MorphBodyManager.setMorphTarget(body, null);
            }
        }
    }

    private static boolean executeRanged(ServerPlayer player, Mob body, float charge) {
        LivingEntity aimTarget = resolveAimTarget(player, 24.0D);
        if (aimTarget == null) return false;
        if (body instanceof RangedAttackMob ranged) {
            MorphBodyManager.setMorphTarget(body, aimTarget);
            body.getLookControl().setLookAt(aimTarget);
            ranged.performRangedAttack(aimTarget, Math.max(0.65F, charge));
            if (charge >= 0.6F) {
                ranged.performRangedAttack(aimTarget, 1.0F);
                player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.85F, 1.1F);
            }
            MorphBodyManager.setMorphTarget(body, null);
            return true;
        }
        return executeNativeMelee(player, body, charge);
    }

    private static boolean isRangedOrSpellGoal(CapturedSkill skill) {
        String n = (skill.skillId() + " " + skill.meta()).toLowerCase(java.util.Locale.ROOT);
        return n.contains("shoot") || n.contains("ranged") || n.contains("spell") || n.contains("cast")
                || n.contains("spit") || n.contains("breath") || n.contains("spray") || n.contains("orb")
                || n.contains("laser") || n.contains("beam") || n.contains("acid") || n.contains("fire")
                || n.contains("sonic") || n.contains("scatter") || n.contains("volley");
    }

    private static boolean executeAiGoal(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (body == null) return false;
        Goal goal = MorphBodyManager.findSkillGoal(player, skill.meta());
        double anchorRange = isRangedOrSpellGoal(skill) ? 14.0D : 5.5D;
        LivingEntity aimTarget = resolveAimTarget(player, body, anchorRange, !isRangedOrSpellGoal(skill));
        if (goal != null && aimTarget != null) {
            MorphBodyManager.runGoal(player, body, goal, aimTarget, 40 + Math.round(charge * 20));
            if (charge >= 0.5F && aimTarget.distanceToSqr(player) <= 36.0D) {
                float bonus = (float) Math.max(4.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) * (0.5F + charge * 0.6F);
                aimTarget.hurt(player.serverLevel().damageSources().playerAttack(player), bonus);
                player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 0.95F);
            }
            return true;
        }
        return executeNativeMelee(player, body, charge);
    }

    private static boolean executeAnimOrMethod(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (body == null) return executeNativeMelee(player, body, charge);
        String meta = skill.meta();
        double anchorRange = isRangedOrSpellGoal(skill) ? 14.0D : 5.5D;
        LivingEntity aimTarget = resolveAimTarget(player, body, anchorRange, !isRangedOrSpellGoal(skill));
        if (meta.startsWith("brain:") && aimTarget != null) {
            if (MorphBodyManager.runBrainBehavior(player, body, meta.substring("brain:".length()), aimTarget, 40 + Math.round(charge * 20))) {
                return true;
            }
        } else if (meta.startsWith("method:")) {
            String methodName = meta.substring("method:".length());
            try {
                MorphBodyManager.setMorphTarget(body, aimTarget);
                if (aimTarget != null) body.getLookControl().setLookAt(aimTarget);
                for (java.lang.reflect.Method m : body.getClass().getMethods()) {
                    if (!m.getName().equals(methodName) || m.getParameterCount() > 1) continue;
                    if (m.getParameterCount() == 0) {
                        m.invoke(body);
                        return true;
                    } else if (aimTarget != null && m.getParameterTypes()[0].isInstance(aimTarget)) {
                        m.invoke(body, aimTarget);
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                MorphBodyManager.setMorphTarget(body, null);
            }
        } else if (meta.startsWith("spellcaster")) {
            Goal goal = MorphBodyManager.findSkillGoal(player, "Spell");
            if (goal != null && aimTarget != null) {
                MorphBodyManager.runGoal(player, body, goal, aimTarget, 40);
                return true;
            }
        }
        return executeNativeMelee(player, body, charge);
    }

    private static boolean executeNativeMelee(ServerPlayer player, Mob body, float charge) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        boolean charged = charge >= 0.15F;
        double reach = (body != null ? Math.max(4.0D, body.getBbWidth() * 2.2D) : 4.0D) + (charged ? charge * 1.6D : 0D);
        float dmg = (float) Math.max(4.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) * (1.0F + charge * 1.15F);
        LivingEntity hit = findConeTarget(level, player, eye, look, reach);
        if (hit != null && body != null) {
            MorphBodyManager.setMorphTarget(body, hit);
            try {
                if (charged || !body.doHurtTarget(hit)) {
                    hit.hurt(level.damageSources().playerAttack(player), dmg);
                }
            } catch (Throwable ignored) {
                hit.hurt(level.damageSources().playerAttack(player), dmg);
            } finally {
                MorphBodyManager.setMorphTarget(body, null);
            }
            triggerModdedMeleeGoal(player, body, hit);
            if (charged) {
                hit.push(look.x * (0.45D + charge * 0.75D), 0.20D + charge * 0.30D, look.z * (0.45D + charge * 0.75D));
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 18, 0.35D, 0.35D, 0.35D, 0.12D);
                level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.95F, 0.95F);
                if (charge >= 0.5F) {
                    for (LivingEntity cleave : level.getEntitiesOfClass(LivingEntity.class, hit.getBoundingBox().inflate(3.2D),
                            e -> e.isAlive() && e != player && e != hit && !MorphBodyManager.isMorphBody(e) && !MorphBodyManager.isAimAnchor(e))) {
                        cleave.hurt(level.damageSources().playerAttack(player), dmg * 0.7F);
                    }
                }
            } else {
                level.sendParticles(ParticleTypes.CRIT, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 10, 0.3D, 0.3D, 0.3D, 0.1D);
                level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.75F, 1.0F);
            }
            return true;
        }
        triggerModdedMeleeGoal(player, body, null);
        if (charged) {
            Vec3 leap = new Vec3(look.x * (0.55D + 0.55D * charge), Math.max(0.18D, look.y * 0.35D), look.z * (0.55D + 0.55D * charge));
            player.setDeltaMovement(leap);
            player.hurtMarked = true;
            for (LivingEntity cleave : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().expandTowards(look.scale(3.0D)).inflate(1.5D),
                    e -> e.isAlive() && e != player && !MorphBodyManager.isMorphBody(e) && !MorphBodyManager.isAimAnchor(e))) {
                cleave.hurt(level.damageSources().playerAttack(player), dmg);
                cleave.push(look.x * 0.65D, 0.30D, look.z * 0.65D);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 0.9F);
        } else {
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.75F, 0.95F);
        }
        return true;
    }

    private static void triggerModdedMeleeGoal(ServerPlayer player, Mob body, LivingEntity hit) {
        if (body == null || MorphBodyManager.isBlacklightNativeMob(body) || MorphBodyManager.hasActiveGoal(player.getUUID())) {
            return;
        }
        Goal meleeGoal = MorphBodyManager.findAnyMeleeGoal(player);
        if (meleeGoal != null) {
            LivingEntity goalTarget = hit != null ? hit : resolveAimTarget(player, body, 3.0D, true);
            if (goalTarget != null) {
                MorphBodyManager.runGoal(player, body, meleeGoal, goalTarget, 16);
            }
        }
    }

    private static boolean executePreset(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        String id = skill.skillId();
        float powerScale = 1.0F + charge * 0.65F;
        double speedScale = 1.0D + charge * 0.3D;
        if (charge >= 0.5F) {
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.85F, 0.9F);
        }

        return switch (id) {
            case "preset:warden_sonic_boom" -> {
                level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.5F, 1.0F);
                for (int i = 1; i <= 18; i++) {
                    Vec3 p = eye.add(look.scale(i * 1.1D));
                    level.sendParticles(ParticleTypes.SONIC_BOOM, p.x, p.y, p.z, 1, 0D, 0D, 0D, 0D);
                }
                for (LivingEntity target : lineTargets(level, player, eye, look, 20.0D, 2.2D)) {
                    target.hurt(level.damageSources().sonicBoom(player), 28.0F * powerScale);
                    target.push(look.x * 1.6D * speedScale, 0.55D, look.z * 1.6D * speedScale);
                }
                yield true;
            }
            case "preset:wither_skull" -> {
                for (int i = -1; i <= 1; i++) {
                    Vec3 dir = look.yRot(i * 0.12F);
                    WitherSkull skull = new WitherSkull(level, player, dir);
                    skull.setOwner(player);
                    skull.setPos(eye.add(dir.scale(1.1D)));
                    skull.setDeltaMovement(dir.scale(1.4D * speedScale));
                    if (i == 0 || charge >= 0.5F) skull.setDangerous(true);
                    level.addFreshEntity(skull);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:dragon_breath" -> {
                DragonFireball fireball = new DragonFireball(level, player, look);
                fireball.setOwner(player);
                fireball.setPos(eye.add(look.scale(1.3D)));
                fireball.setDeltaMovement(look.scale(1.5D * speedScale));
                level.addFreshEntity(fireball);
                level.playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F);
                yield true;
            }
            case "preset:dragon_dive", "preset:hunter_pounce", "preset:goliath_charge", "preset:juggernaut_charge", "preset:supreme_charge" -> {
                player.setDeltaMovement(look.x * 1.45D * speedScale, Math.max(0.28D, look.y * 0.7D), look.z * 1.45D * speedScale);
                player.hurtMarked = true;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(4.5D),
                        e -> e.isAlive() && e != player && !MorphBodyManager.isMorphBody(e) && !MorphBodyManager.isAimAnchor(e))) {
                    float dmg = (float) Math.max(14.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.15D) * powerScale;
                    t.hurt(level.damageSources().playerAttack(player), dmg);
                    t.push(look.x * 1.2D * speedScale, 0.45D, look.z * 1.2D * speedScale);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 0.9F, 1.1F);
                yield true;
            }
            case "preset:evoker_fangs" -> {
                int fangs = 10 + Math.round(charge * 4);
                for (int i = 1; i <= fangs; i++) {
                    Vec3 p = player.position().add(look.x * (i * 1.35D), 0, look.z * (i * 1.35D));
                    level.addFreshEntity(new EvokerFangs(level, p.x, p.y, p.z, player.getYRot() * 0.017453292F, i * 2, player));
                }
                level.playSound(null, player.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:evoker_vex" -> {
                LivingEntity target = findConeTarget(level, player, eye, look, 20.0D);
                int count = charge >= 0.6F ? 3 : 2;
                for (int i = 0; i < count; i++) {
                    var vex = EntityType.VEX.create(level);
                    if (vex != null) {
                        vex.setPos(player.getX() + (i - 1), player.getY() + 1.2D, player.getZ());
                        vex.setLimitedLife(240);
                        if (target != null) vex.setTarget(target);
                        level.addFreshEntity(vex);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 0.9F, 1.2F);
                yield true;
            }
            case "preset:creeper_blast", "preset:hunter_slam", "preset:supreme_spike", "preset:supreme_devastator",
                 "preset:goliath_eruption", "preset:greene_howl", "preset:juggernaut_hammer", "preset:ravager_roar", "preset:evolved_surge" -> {
                float radius = (id.contains("supreme") || id.contains("goliath") || id.contains("greene") ? 9.0F : 5.5F) * (1.0F + charge * 0.25F);
                float power = (id.contains("supreme") || id.contains("goliath") ? 45.0F : 24.0F) * powerScale;
                level.explode(player, player.getX(), player.getY() + 0.5D, player.getZ(), 3.0F, Level.ExplosionInteraction.NONE);
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, player.getX(), player.getY() + 0.8D, player.getZ(), 70, 3.0D, 1.0D, 3.0D, 0.12D);
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                        e -> e.isAlive() && e != player && !MorphBodyManager.isMorphBody(e) && !MorphBodyManager.isAimAnchor(e))) {
                    t.hurt(level.damageSources().playerAttack(player), power);
                    Vec3 away = t.position().subtract(player.position()).normalize();
                    t.push(away.x * 1.1D * speedScale, 0.5D, away.z * 1.1D * speedScale);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.9F, 0.75F);
                yield true;
            }
            case "preset:blaze_volley" -> {
                int half = charge >= 0.6F ? 2 : 1;
                for (int i = -half; i <= half; i++) {
                    Vec3 dir = look.yRot(i * 0.15F);
                    SmallFireball fb = new SmallFireball(level, player, dir);
                    fb.setOwner(player);
                    fb.setPos(eye.add(dir.scale(0.8D)));
                    fb.setDeltaMovement(dir.scale(1.1D * speedScale));
                    level.addFreshEntity(fb);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:ghast_fireball", "preset:greene_orbs", "preset:supreme_throw" -> {
                LargeFireball fb = new LargeFireball(level, player, look, charge >= 0.6F ? 3 : 2);
                fb.setOwner(player);
                fb.setPos(eye.add(look.scale(1.2D)));
                fb.setDeltaMovement(look.scale(1.3D * speedScale));
                level.addFreshEntity(fb);
                level.playSound(null, player.blockPosition(), SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 0.9F, 0.85F);
                yield true;
            }
            case "preset:golem_uppercut", "preset:hydra_lash" -> {
                LivingEntity hit = findConeTarget(level, player, eye, look, 5.5D + charge * 1.5D);
                if (hit != null) {
                    hit.hurt(level.damageSources().playerAttack(player), 24.0F * powerScale);
                    hit.setDeltaMovement(hit.getDeltaMovement().add(look.x * 0.6D * speedScale, 0.95D * speedScale, look.z * 0.6D * speedScale));
                    hit.hurtMarked = true;
                }
                level.playSound(null, player.blockPosition(), SoundEvents.IRON_GOLEM_ATTACK, SoundSource.PLAYERS, 1.0F, 0.9F);
                yield true;
            }
            case "preset:enderman_blink" -> {
                HitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(12.0D * speedScale)),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                Vec3 dest = hit.getLocation().subtract(look.scale(0.8D));
                if (level.noCollision(player, player.getBoundingBox().move(dest.subtract(player.position())))) {
                    player.connection.teleport(dest.x, dest.y, dest.z, player.getYRot(), player.getXRot());
                    level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.9F, 1.0F);
                }
                yield true;
            }
            default -> executeNativeMelee(player, body, charge);
        };
    }

    private static LivingEntity resolveAimTarget(ServerPlayer player, double range) {
        return resolveAimTarget(player, MorphBodyManager.activeBody(player), range, false);
    }

    private static LivingEntity resolveAimTarget(ServerPlayer player, Mob body, double range, boolean closeMelee) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        LivingEntity entityHit = findConeTarget(level, player, eye, look, range);
        if (entityHit != null) return entityHit;

        if (closeMelee) {
            Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
            if (horiz.lengthSqr() < 1.0E-4D) horiz = new Vec3(0.0D, 0.0D, 1.0D);
            else horiz = horiz.normalize();
            double bodyWidth = body != null ? body.getBbWidth() : player.getBbWidth();
            Vec3 pos = player.position().add(horiz.scale(Math.max(1.3D, bodyWidth * 0.85D))).add(0.0D, 0.1D, 0.0D);
            return MorphBodyManager.getOrCreateAimTarget(player, pos);
        }

        HitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(range)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 pos = hit.getType() == HitResult.Type.MISS ? eye.add(look.scale(Math.min(range, 16.0D))) : hit.getLocation();
        return MorphBodyManager.getOrCreateAimTarget(player, pos);
    }

    private static LivingEntity findConeTarget(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look, double range) {
        AABB box = player.getBoundingBox().expandTowards(look.scale(range)).inflate(2.0D);
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                c -> c.isAlive() && c != player && !MorphBodyManager.isMorphBody(c) && !MorphBodyManager.isAimAnchor(c))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double dist = to.length();
            if (dist > range || dist < 0.01D) continue;
            double dot = to.scale(1.0D / dist).dot(look);
            if (dot < 0.70D) continue;
            double score = dist * (1.2D - dot);
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    private static List<LivingEntity> lineTargets(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                                  double range, double radius) {
        AABB box = player.getBoundingBox().expandTowards(look.scale(range)).inflate(radius);
        return level.getEntitiesOfClass(LivingEntity.class, box, e -> {
            if (!e.isAlive() || e == player || MorphBodyManager.isMorphBody(e) || MorphBodyManager.isAimAnchor(e)) return false;
            Vec3 rel = e.getBoundingBox().getCenter().subtract(eye);
            double proj = rel.dot(look);
            if (proj < 0 || proj > range) return false;
            Vec3 closest = eye.add(look.scale(proj));
            return closest.distanceToSqr(e.getBoundingBox().getCenter()) <= radius * radius;
        });
    }
}
