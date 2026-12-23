package com.codex.blacklight.disguise;

import com.codex.blacklight.combat.SpiderFoley;
import com.codex.blacklight.network.MorphPayloads;
import com.codex.blacklight.network.PhysicalFeedbackPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModParticles;
import com.codex.blacklight.world.FieldNotes;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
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
    private static final Map<UUID, MorphCooldowns> ABILITIES = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> DISPLAYED_SLOTS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, long[]> LAST_TRIGGER_TICK = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Map<String, List<java.lang.reflect.Method>>> METHOD_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, java.util.Optional<java.lang.reflect.Method>> MCREATOR_EXEC_CACHE = new ConcurrentHashMap<>();

    private MorphSkillExecutor() {}

    static long[] newTickArray() {
        long[] arr = new long[MorphProfile.MAX_SKILLS];
        java.util.Arrays.fill(arr, -1L);
        return arr;
    }

    static long elapsedChargeTicks(long[] ticks, int slotIndex, long now) {
        if (ticks == null || slotIndex < 0 || slotIndex >= ticks.length || ticks[slotIndex] < 0L) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, now - ticks[slotIndex]);
    }

    public static void clearCooldowns(UUID playerId) {
        if (playerId != null) {
            ABILITIES.remove(playerId);
            DISPLAYED_SLOTS.remove(playerId);
            LAST_TRIGGER_TICK.remove(playerId);
        }
    }

    public static boolean hasAnyCooldown(ServerPlayer player) {
        if (player == null) return false;
        return DISPLAYED_SLOTS.contains(player.getUUID())
                || LAST_TRIGGER_TICK.containsKey(player.getUUID())
                || ModAttachments.peekData(player, ModAttachments.SPECIES_READY_AT, 0L) != 0L;
    }

    public static void clearCooldowns(ServerPlayer player) {
        if (player == null) return;
        ABILITIES.remove(player.getUUID());
        clearSlots(player);
    }

    static void clearSlots(ServerPlayer player) {
        boolean hadMap = DISPLAYED_SLOTS.contains(player.getUUID())
                || LAST_TRIGGER_TICK.containsKey(player.getUUID());
        long prevReady = ModAttachments.peekData(player, ModAttachments.SPECIES_READY_AT, 0L);
        DISPLAYED_SLOTS.remove(player.getUUID());
        LAST_TRIGGER_TICK.remove(player.getUUID());
        if (DisguiseSystem.canSync(player) && (hadMap || prevReady != 0L)) {
            if (prevReady != 0L) {
                player.setData(ModAttachments.SPECIES_READY_AT, 0L);
            }
            PacketDistributor.sendToPlayer(player, new MorphPayloads.MorphCooldownSyncPayload(-1, 0L, 0));
        }
    }

    private static MorphCooldowns.Window cooldown(ServerPlayer player,DisguiseIdentity identity,CapturedSkill skill,long now){
        var book=ABILITIES.get(player.getUUID());
        var current=book==null?null:book.read(identity,skill,now);
        if(current==null && skill.skillId().startsWith("organ:")){
            // The organ cast itself also persists its deadline on the player through reconnects.
            long until=player.getPersistentData().getLong("BlacklightOrganReady_"+skill.skillId().substring(6));
            var saved=new MorphCooldowns.Window(until,skill.cooldownTicks());
            if(saved.active(now))return saved;
        }
        return current;
    }

    static void restoreSlots(ServerPlayer player,DisguiseIdentity identity){
        long now=player.level().getGameTime();
        var skills=identity.activeSkills();
        for(int i=0;i<skills.size();i++){
            var skill=skills.get(i);
            var timer=cooldown(player,identity,skill,now);
            if(timer==null)continue;
            DISPLAYED_SLOTS.add(player.getUUID());
            if(skill.kind()==CapturedSkill.SkillKind.SPECIES_TRAIT)
                player.setData(ModAttachments.SPECIES_READY_AT,timer.readyAt());
            if(DisguiseSystem.canSync(player))
                PacketDistributor.sendToPlayer(player,new MorphPayloads.MorphCooldownSyncPayload(i,timer.readyAt(),timer.duration()));
        }
    }

    public static void syncSpeciesTraitCooldown(ServerPlayer player, long readyAt, int durationTicks) {
        if (player == null || player.level().isClientSide) return;
        DisguiseIdentity identity = ModAttachments.peekData(player, ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        List<CapturedSkill> skills = identity.activeSkills();
        if (skills.isEmpty()) return;

        for (int i = 0; i < Math.min(skills.size(), MorphProfile.MAX_SKILLS); i++) {
            if (skills.get(i).kind() == CapturedSkill.SkillKind.SPECIES_TRAIT) {
                DISPLAYED_SLOTS.add(player.getUUID());
                ABILITIES.computeIfAbsent(player.getUUID(),ignored->new MorphCooldowns())
                        .start(identity,skills.get(i),player.level().getGameTime(),readyAt,durationTicks);
                if (DisguiseSystem.canSync(player)) {
                    PacketDistributor.sendToPlayer(player,
                            new MorphPayloads.MorphCooldownSyncPayload(i, readyAt, Math.max(1, durationTicks)));
                }
                break;
            }
        }
    }

    public static void clearAllCooldowns() {
        ABILITIES.clear();
        DISPLAYED_SLOTS.clear();
        LAST_TRIGGER_TICK.clear();
    }

    static float validateCharge(float rawCharge, boolean chargeableSlot, long elapsedTicks) {
        if (!chargeableSlot || !Float.isFinite(rawCharge)) return 0.0F;
        float clamped = net.minecraft.util.Mth.clamp(rawCharge, 0.0F, 1.0F);
        if (elapsedTicks == Long.MAX_VALUE) return clamped;
        float maxAllowed = net.minecraft.util.Mth.clamp((Math.max(0L, elapsedTicks) - 2L) / 14.0F, 0.0F, 1.0F);
        return Math.min(clamped, maxAllowed);
    }

    static boolean canMorphGriefBlocks(ServerPlayer player, ServerLevel level) {
        return player != null && level != null && player.mayBuild()
                && level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING);
    }

    static boolean isValidSkillTarget(ServerPlayer caster, LivingEntity target) {
        if (caster == null || target == null || !target.isAlive() || target == caster
                || target.isSpectator() || !target.isAttackable()
                || MorphBodyManager.isMorphBody(target) || MorphBodyManager.isAimAnchor(target)) {
            return false;
        }
        if (target instanceof net.minecraft.world.entity.player.Player tp
                && !com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(caster, tp)) {
            return false;
        }
        if (com.codex.blacklight.combat.MultiplayerRules.areAllies(caster, target)
                || caster.getUUID().equals(MorphBodyManager.ownerOf(target))) {
            return false;
        }
        if (target instanceof net.minecraft.world.entity.OwnableEntity ownable
                && caster.getUUID().equals(ownable.getOwnerUUID())) {
            return false;
        }
        if (target instanceof net.minecraft.world.entity.monster.Vex vex) {
            Entity vexOwner = vex.getOwner();
            if (vexOwner == caster
                    || (vexOwner != null && caster.getUUID().equals(MorphBodyManager.ownerOf(vexOwner)))
                    || caster.getUUID().equals(MorphBodyManager.ownerOf(vex))) {
                return false;
            }
        }
        return true;
    }

    public static boolean triggerSlot(ServerPlayer player, int slotIndex) {
        return triggerSlot(player, slotIndex, 0.0F);
    }

    public static boolean triggerSlot(ServerPlayer player, int slotIndex, float rawCharge) {
        if (player == null || player.level().isClientSide || !DisguiseSystem.active(player)
                || DisguiseSystem.busy(player) || player.isSpectator()
                || slotIndex < 0 || slotIndex >= MorphProfile.MAX_SKILLS) {
            return false;
        }
        var world = com.codex.blacklight.apex.ApexWorldData.get(player.server);
        int stage = com.codex.blacklight.apex.ApexVirusEngine.effectiveMorphStage(player);
        var limits = com.codex.blacklight.apex.ApexMorphLimits.forStage(stage, world.active());
        if (slotIndex >= limits.maxSkillSlots()) {
            int reqStage = com.codex.blacklight.apex.ApexMorphLimits.requiredStageForSlot(slotIndex);
            Component msg = Component.literal("需要上位基因阶段 " + reqStage + " 才可使用第 " + (slotIndex + 1) + " 个技能槽");
            player.displayClientMessage(msg, true);
            FieldNotes.record(player, msg);
            return false;
        }
        DisguiseIdentity identity = player.getData(ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.activeSkills();
        if (slotIndex >= skills.size()) return false;

        Mob body = MorphBodyManager.activeBody(player);
        CapturedSkill skill = skills.get(slotIndex);
        if (body == null && !identity.isPlayerDisguise() && skill.kind()!=CapturedSkill.SkillKind.SPECIES_TRAIT) {
            MorphBodyManager.ensureAndTickBody(player);
            body = MorphBodyManager.activeBody(player);
        }

        long now = player.level().getGameTime();
        long[] lastTicks = LAST_TRIGGER_TICK.get(player.getUUID());
        long elapsedTicks = elapsedChargeTicks(lastTicks, slotIndex, now);
        boolean chargeableSlot = skill.boundKeyCode() == MorphKeyPool.MOUSE_LEFT
                || skill.boundKeyCode() == MorphKeyPool.MOUSE_RIGHT;
        float charge = validateCharge(rawCharge, chargeableSlot, elapsedTicks);

        var timer=cooldown(player,identity,skill,now);
        if (timer!=null) {
            long sec = Math.max(1L, (timer.readyAt() - now + 19L) / 20L);
            Component msg = Component.translatable("message.blacklight.species_cooldown", sec);
            player.displayClientMessage(msg, true);
            FieldNotes.record(player, msg);
            return false;
        }

        if (MorphBodyManager.impactCommitted(player)) return false;
        boolean executed = false;
        try {
            if (skill.skillId().startsWith("organ:")) {
                int cost=MorphOrgans.cost(skill);
                var state=ModAttachments.peekData(player,ModAttachments.PLAYER_STATE,null);
                if(state==null || state.getBiomass()<cost){
                    player.displayClientMessage(Component.literal("生物质不足 · 需要 "+cost+" 点"),true);
                    return false;
                }
                executed = MorphBodyManager.beginOrgan(player, body, skill, charge);
            } else if (MorphIntrinsicSkills.handles(skill.skillId())) {
                executed = MorphIntrinsicSkills.execute(player, body, skill, charge);
            } else if (skill.skillId().startsWith("preset:")) {
                executed = executePreset(player, body, skill, charge);
            } else {
                executed = switch (skill.kind()) {
                    case PRESET_BOSS -> executePreset(player, body, skill, charge);
                    case RANGED_MOB -> executeRanged(player, body, charge);
                    case AI_GOAL -> executeAiGoal(player, body, skill, charge);
                    case ANIM_ACTION -> executeAnimOrMethod(player, body, skill, charge);
                    case NATIVE_MELEE -> executeNativeMelee(player, body, charge);
                    case SPECIES_TRAIT -> SpeciesAbilities.activate(player);
                };
            }
        } catch (RuntimeException | LinkageError failure) {
            com.codex.blacklight.BlacklightNeoMod.LOGGER.debug("Unable to execute morph skill {}", skill.skillId(), failure);
            player.displayClientMessage(Component.translatable("message.blacklight.morph_cast_failed", MorphOrgans.skillComponent(skill)), true);
            return false;
        }

        if (!executed) {
            if (skill.kind()!=CapturedSkill.SkillKind.SPECIES_TRAIT)
                player.displayClientMessage(Component.translatable("message.blacklight.morph_no_effect", MorphOrgans.skillComponent(skill)), true);
            return false;
        }

        if (body != null && !skill.skillId().startsWith("organ:")) {
            long castWindow = (skill.kind() == CapturedSkill.SkillKind.ANIM_ACTION
                    || skill.kind() == CapturedSkill.SkillKind.AI_GOAL)
                    ? (85L + Math.round(charge * 20L))
                    : 45L;
            MorphBodyManager.markCastWindow(player, castWindow);
        }
        player.swing(InteractionHand.MAIN_HAND, true);
        if (body != null
                && !skill.skillId().startsWith("organ:")
                && skill.kind() != CapturedSkill.SkillKind.AI_GOAL
                && skill.kind() != CapturedSkill.SkillKind.ANIM_ACTION) {
            MorphBodyManager.triggerBodyAttackAnimation(player, body, skill, charge);
        }

        LAST_TRIGGER_TICK.computeIfAbsent(player.getUUID(), ignored -> newTickArray())[slotIndex] = now;
        int cooldownTicks = switch (skill.kind()) {
            case NATIVE_MELEE -> charge < 0.15F ? Math.min(skill.cooldownTicks(), 8) : Math.max(skill.cooldownTicks(), 18);
            case RANGED_MOB -> Math.min(skill.cooldownTicks(), 20);
            case AI_GOAL -> Math.max(30, Math.min(skill.cooldownTicks(), 60));
            case ANIM_ACTION -> Math.max(25, Math.min(skill.cooldownTicks(), 45));
            default -> skill.cooldownTicks();
        };
        long readyAt = now + cooldownTicks;
        ABILITIES.computeIfAbsent(player.getUUID(),ignored->new MorphCooldowns())
                .start(identity,skill,now,readyAt,cooldownTicks);
        DISPLAYED_SLOTS.add(player.getUUID());
        if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new MorphPayloads.MorphCooldownSyncPayload(slotIndex, readyAt, cooldownTicks));
        }
        if (skill.kind() != CapturedSkill.SkillKind.SPECIES_TRAIT) {
            DisguiseSystem.speciesAttack(player);
        }
        return true;
    }

    public static void mirrorLeftClick(ServerPlayer player, Entity target) {
        Mob body = MorphBodyManager.activeBody(player);
        if (body == null) return;
        body.swing(InteractionHand.MAIN_HAND);
        player.serverLevel().broadcastEntityEvent(body, (byte) 4);
    }

    private static void syncBodyTransform(ServerPlayer player, Mob body) {
        if (player == null || body == null) return;
        body.setPos(player.getX(), player.getY(), player.getZ());
        body.setYRot(player.getYRot());
        body.setXRot(player.getXRot());
        body.yBodyRot = player.yBodyRot;
        body.yHeadRot = player.yHeadRot;
    }

    private static boolean executeRanged(ServerPlayer player, Mob body, float charge) {
        LivingEntity aimTarget = resolveAimTarget(player, 24.0D);
        if (aimTarget == null) return false;
        if (body instanceof RangedAttackMob ranged && !(body instanceof net.minecraft.world.entity.monster.CrossbowAttackMob && body.getMainHandItem().isEmpty())) {
            int spawnsBefore = MorphBodyManager.castSpawnCount(player.getUUID());
            syncBodyTransform(player, body);
            MorphBodyManager.setMorphTarget(body, aimTarget);
            body.getLookControl().setLookAt(aimTarget);
            MorphBodyManager.runWithCastOwner(player.getUUID(), () -> {
                ranged.performRangedAttack(aimTarget, Math.max(0.65F, charge));
                if (charge >= 0.6F) {
                    ranged.performRangedAttack(aimTarget, 1.0F);
                }
            });
            boolean spawned = MorphBodyManager.castSpawnCount(player.getUUID()) > spawnsBefore;
            if (spawned) {
                if (charge >= 0.6F) {
                    player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.85F, 1.1F);
                }
                return true;
            }
        }
        var arrow = EntityType.ARROW.create(player.serverLevel());
        if (arrow != null) {
            arrow.setOwner(player);
            arrow.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
            arrow.setPos(player.getX(), player.getEyeY() - 0.12D, player.getZ());
            arrow.setBaseDamage(4.0D + charge * 3.0D);
            arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
            arrow.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 2.4F + charge * 0.6F, 1.0F);
            if (!player.serverLevel().addFreshEntity(arrow)) return false;
            player.level().playSound(null, player.blockPosition(), SoundEvents.SKELETON_SHOOT, SoundSource.PLAYERS, 0.85F, 1.0F);
            return true;
        }
        return false;
    }

    private static String skillTokenText(CapturedSkill skill) {
        String rawMeta = skill.meta() == null ? "" : skill.meta();
        String noGecko = rawMeta.endsWith(";gecko") ? rawMeta.substring(0, rawMeta.length() - ";gecko".length()) : rawMeta;
        String token;
        if (noGecko.startsWith("method:") || noGecko.startsWith("proc:") || noGecko.startsWith("brain:")) {
            int colon = noGecko.indexOf(':');
            token = MorphSkillExtractor.innermostNamedClass(noGecko.substring(colon + 1));
        } else {
            String baseCls = MorphSkillExtractor.innermostNamedClass(MorphSkillExtractor.stripGoalDiscriminator(noGecko));
            int atAnim = noGecko.indexOf("@anim=");
            String animSuffix = atAnim > 0 ? " " + noGecko.substring(atAnim + "@anim=".length()) : "";
            token = baseCls + animSuffix;
        }
        return (skill.skillId() + " " + skill.displayName() + " " + token).toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean isRangedOrSpellGoal(CapturedSkill skill) {
        String n = skillTokenText(skill);
        return n.contains("shoot") || n.contains("ranged") || n.contains("spell") || n.contains("cast")
                || n.contains("spit") || n.contains("breath") || n.contains("spray") || n.contains("orb")
                || n.contains("laser") || n.contains("beam") || n.contains("acid") || n.contains("fire")
                || n.contains("flame") || n.contains("blaze") || n.contains("burn")
                || n.contains("sonic") || n.contains("roar") || n.contains("shriek") || n.contains("howl")
                || n.contains("bile") || n.contains("venom") || n.contains("poison")
                || n.contains("scatter") || n.contains("volley")
                || n.contains("plasma") || n.contains("spike") || n.contains("dart") || n.contains("shot")
                || n.contains("bomb") || n.contains("bolt") || n.contains("missile")
                || n.contains("projectile") || n.contains("throw") || n.contains("hurl");
    }

    private static boolean executeAiGoal(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (body == null) return false;
        Goal goal = MorphBodyManager.findSkillGoal(player, skill.meta());
        boolean rangedOrSpell = isRangedOrSpellGoal(skill);
        double anchorRange = rangedOrSpell ? 14.0D : 5.5D;
        LivingEntity aimTarget = resolveAimTarget(player, body, anchorRange, !rangedOrSpell);
        if (goal != null && aimTarget != null) {
            syncBodyTransform(player, body);
            int spawnsBefore = MorphBodyManager.castSpawnCount(player.getUUID());
            float hpBefore = (!MorphBodyManager.isAimAnchor(aimTarget)) ? aimTarget.getHealth() : -1.0F;
            return MorphBodyManager.runGoalWithFallback(player, body, goal, aimTarget, 65 + Math.round(charge * 20),
                    spawnsBefore, hpBefore, recovery(player,body,skill,charge,rangedOrSpell));
        }
        return false;
    }

    private static Runnable recovery(ServerPlayer player, Mob body, CapturedSkill skill, float charge, boolean rangedOrSpell) {
        ServerLevel boundLevel = player.serverLevel();
        return () -> {
            if (!player.isAlive() || player.isRemoved() || player.serverLevel() != boundLevel || !DisguiseSystem.active(player) || MorphBodyManager.activeBody(player) != body) {
                return;
            }
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            float powerScale = 1.0F + charge * 0.65F;
            double speedScale = 1.0D + charge * 0.3D;
            if (rangedOrSpell) {
                String lower = skillTokenText(skill);
                if (lower.contains("acid") || lower.contains("spit") || lower.contains("bile")
                        || lower.contains("venom") || lower.contains("poison")) {
                    fireAcidSpit(boundLevel, player, eye, look, charge, powerScale, speedScale);
                } else if (lower.contains("fire") || lower.contains("flame") || lower.contains("blaze")
                        || lower.contains("burn")) {
                    fireBlazeVolley(boundLevel, player, eye, look, charge, speedScale);
                } else if (lower.contains("sonic") || lower.contains("roar") || lower.contains("shriek")
                        || lower.contains("howl")) {
                    fireSonicShriek(boundLevel, player, eye, look, powerScale, speedScale);
                } else {
                    fireSpineVolley(boundLevel, player, eye, look, charge, speedScale);
                }
            } else {
                float atk = (float) Math.max(5.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
                float strikeDmg = atk * (0.95F + charge * 0.65F);
                player.setDeltaMovement(look.x * (0.55D + charge * 0.35D), Math.max(0.16D, player.getDeltaMovement().y), look.z * (0.55D + charge * 0.35D));
                player.hurtMarked = true;
                LivingEntity hit = findConeTarget(boundLevel, player, eye, look, 5.0D);
                if (hit != null && hit.hurt(boundLevel.damageSources().playerAttack(player), strikeDmg)) {
                    hit.push(look.x * 0.75D * speedScale, 0.28D, look.z * 0.75D * speedScale);
                    boundLevel.sendParticles(ParticleTypes.CRIT, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 12, 0.3D, 0.3D, 0.3D, 0.1D);
                }
                boundLevel.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 0.95F);
            }
        };
    }

    private static boolean executeAnimOrMethod(ServerPlayer player, Mob body, CapturedSkill skill, float charge) {
        if (body == null) return false;
        String rawMeta = skill.meta();
        String meta = rawMeta.endsWith(";gecko") ? rawMeta.substring(0, rawMeta.length() - ";gecko".length()) : rawMeta;
        boolean rangedOrSpell = isRangedOrSpellGoal(skill);
        double anchorRange = rangedOrSpell ? 14.0D : 5.5D;
        LivingEntity aimTarget = resolveAimTarget(player, body, anchorRange, !rangedOrSpell);
        if (aimTarget == null) return false;
        syncBodyTransform(player, body);
        Runnable fallback = recovery(player,body,skill,charge,rangedOrSpell);
        if (meta.startsWith("spellcaster")) {
            Goal goal = MorphBodyManager.findSkillGoal(player, "Spell");
            return goal!=null && MorphBodyManager.runGoalWithFallback(player,body,goal,aimTarget,40,
                    MorphBodyManager.castSpawnCount(player.getUUID()),aimTarget.getHealth(),fallback);
        }
        return MorphBodyManager.runActionWithFallback(player,body,aimTarget,40+Math.round(charge*20),
                () -> invokeAction(player,body,meta,aimTarget,charge),fallback);
    }

    private static boolean invokeAction(ServerPlayer player, Mob body, String meta, LivingEntity aimTarget, float charge) {
        if (meta.startsWith("brain:") && aimTarget != null) {
            if (MorphBodyManager.runBrainBehavior(player, body, meta.substring("brain:".length()), aimTarget, 40 + Math.round(charge * 20))) {
                return true;
            }
        } else if (meta.startsWith("method:")) {
            String methodName = meta.substring("method:".length());
            try {
                MorphBodyManager.setMorphTarget(body, aimTarget);
                if (aimTarget != null) body.getLookControl().setLookAt(aimTarget);
                List<java.lang.reflect.Method> candidates = METHOD_CACHE
                        .computeIfAbsent(body.getClass(), MorphSkillExecutor::indexInvokerMethods)
                        .getOrDefault(methodName, List.of());
                for (java.lang.reflect.Method m : candidates) {
                    if (m.getParameterCount() == 0) {
                        boolean[] ok = new boolean[1];
                        MorphBodyManager.runWithCastOwner(player.getUUID(), () -> {
                            try {
                                Object ret = m.invoke(body);
                                ok[0] = !(ret instanceof Boolean b) || b;
                            } catch (Throwable ignored) {}
                        });
                        if (ok[0]) return true;
                    } else if (aimTarget != null && m.getParameterTypes()[0].isInstance(aimTarget)) {
                        boolean[] ok = new boolean[1];
                        MorphBodyManager.runWithCastOwner(player.getUUID(), () -> {
                            try {
                                Object ret = m.invoke(body, aimTarget);
                                ok[0] = !(ret instanceof Boolean b) || b;
                            } catch (Throwable ignored) {}
                        });
                        if (ok[0]) return true;
                    }
                }
            } catch (Throwable ignored) {
            }
        } else if (meta.startsWith("proc:")) {
            String procFqcn = meta.substring("proc:".length());
            if (executeMCreatorProcedure(player, body, procFqcn, aimTarget, charge)) {
                return true;
            }
        }
        return false;
    }

    private static boolean executeMCreatorProcedure(ServerPlayer player, Mob body, String procFqcn,
                                                    LivingEntity aimTarget, float charge) {
        if (player == null || body == null || procFqcn == null || procFqcn.isEmpty()) return false;
        try {
            var optExec = MCREATOR_EXEC_CACHE.computeIfAbsent(procFqcn, fqcn -> {
                try {
                    Class<?> cls = Class.forName(fqcn, false, body.getClass().getClassLoader());
                    return java.util.Optional.ofNullable(MorphSkillExtractor.resolveMCreatorExecuteMethod(cls));
                } catch (Throwable ignored) {
                    return java.util.Optional.empty();
                }
            });
            if (optExec.isEmpty()) return false;
            java.lang.reflect.Method exec = optExec.get();
            Class<?>[] params = exec.getParameterTypes();
            ServerLevel level = player.serverLevel();
            LivingEntity targetEntity = aimTarget != null ? aimTarget : body;
            boolean realEnemy = aimTarget != null && !MorphBodyManager.isAimAnchor(aimTarget) && aimTarget != body;
            int spawnsBefore = MorphBodyManager.castSpawnCount(player.getUUID());
            float hpBefore = realEnemy ? aimTarget.getHealth() : -1.0F;

            body.setPos(player.getX(), player.getY(), player.getZ());
            body.setYRot(player.getYRot());
            body.setXRot(player.getXRot());
            body.yBodyRot = player.yBodyRot;
            body.yHeadRot = player.yHeadRot;
            MorphBodyManager.setMorphTarget(body, aimTarget);
            if (aimTarget != null) body.getLookControl().setLookAt(aimTarget);

            Object[] args = switch (params.length) {
                case 6 -> new Object[]{level, targetEntity.getX(), targetEntity.getY(), targetEntity.getZ(), targetEntity, body};
                case 5 -> new Object[]{level, body.getX(), body.getY(), body.getZ(), body};
                case 3 -> new Object[]{level, targetEntity, body};
                case 2 -> net.minecraft.world.level.LevelAccessor.class.isAssignableFrom(params[0])
                        ? new Object[]{level, body}
                        : new Object[]{targetEntity, body};
                case 1 -> new Object[]{body};
                default -> null;
            };
            if (args == null) return false;

            boolean[] ok = new boolean[1];
            MorphBodyManager.runWithCastOwner(player.getUUID(), () -> {
                try {
                    exec.invoke(null, args);
                    ok[0] = true;
                } catch (Throwable ignored) {}
            });
            if (!ok[0]) return false;

            if (realEnemy && aimTarget.isAlive()
                    && aimTarget.getHealth() >= hpBefore - 0.01F
                    && MorphBodyManager.castSpawnCount(player.getUUID()) == spawnsBefore) {
                aimTarget.setLastHurtByPlayer(player);
                float atk = (float) Math.max(5.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
                aimTarget.hurt(level.damageSources().playerAttack(player), atk * (1.0F + charge * 0.65F));
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Map<String, List<java.lang.reflect.Method>> indexInvokerMethods(Class<?> cls) {
        Map<String, List<java.lang.reflect.Method>> byName = new java.util.HashMap<>();
        try {
            for (java.lang.reflect.Method m : cls.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getParameterCount() > 1) continue;
                Class<?> ret = m.getReturnType();
                if (m.getParameterCount() == 0 && ret != void.class && ret != boolean.class) continue;
                try { m.setAccessible(true); } catch (Throwable ignored) {}
                byName.computeIfAbsent(m.getName(), ignored -> new java.util.ArrayList<>()).add(m);
            }
        } catch (Throwable ignored) {}
        return byName;
    }

    private static boolean executeNativeMelee(ServerPlayer player, Mob body, float charge) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        boolean charged = charge >= 0.15F;
        double reach = (body != null ? Math.max(4.0D, Math.max(body.getBbWidth() * 2.2D, body.getBbHeight() * 1.15D)) : 4.0D) + (charged ? charge * 1.6D : 0D);
        float dmg = (float) Math.max(4.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) * (1.0F + charge * 1.15F);
        LivingEntity hit = MorphContact.find(level, player, eye, look, reach, true);
        if (hit != null) {
            if (body != null) {
                syncBodyTransform(player, body);
                MorphBodyManager.setMorphTarget(body, hit);
            }
            // Let vanilla species deliver their own on-hit effects. Never strike twice or
            // use a player-damage fallback to circumvent a refused native hit.
            boolean nativeContact = !charged && body != null && !(hit instanceof net.minecraft.world.entity.player.Player)
                    && body.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)!=null
                    && body.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)>0
                    && "minecraft".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(body.getType()).getNamespace());
            boolean landed;
            if (nativeContact) {
                boolean[] result={false};
                MorphBodyManager.runWithCastOwner(player.getUUID(), () -> result[0]=body.doHurtTarget(hit));
                landed=result[0];
            } else {
                landed=hit.hurt(level.damageSources().playerAttack(player), dmg);
            }
            if (!landed) return false;
            hit.setLastHurtByPlayer(player);
            if (charged) {
                hit.push(look.x * (0.45D + charge * 0.75D), 0.20D + charge * 0.30D, look.z * (0.45D + charge * 0.75D));
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 18, 0.35D, 0.35D, 0.35D, 0.12D);
                level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.95F, 0.95F);
                if (charge >= 0.5F) {
                    for (LivingEntity cleave : level.getEntitiesOfClass(LivingEntity.class, hit.getBoundingBox().inflate(3.2D),
                            e -> e != hit && isValidSkillTarget(player, e) && MorphContact.clear(level,player,eye,MorphContact.closest(e.getBoundingBox(),eye)))) {
                        cleave.hurt(level.damageSources().playerAttack(player), dmg * 0.7F);
                    }
                }
            } else {
                level.sendParticles(ParticleTypes.CRIT, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 10, 0.3D, 0.3D, 0.3D, 0.1D);
                level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.75F, 1.0F);
            }
            return true;
        }
        if (charged) {
            Vec3 leap = new Vec3(look.x * (0.55D + 0.55D * charge), Math.max(0.18D, look.y * 0.35D), look.z * (0.55D + 0.55D * charge));
            player.setDeltaMovement(leap);
            player.hurtMarked = true;
            for (LivingEntity cleave : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().expandTowards(look.scale(3.0D)).inflate(1.5D),
                    e -> isValidSkillTarget(player, e) && MorphContact.clear(level,player,eye,MorphContact.closest(e.getBoundingBox(),eye)))) {
                if (cleave.hurt(level.damageSources().playerAttack(player), dmg)) {
                    cleave.push(look.x * 0.65D, 0.30D, look.z * 0.65D);
                }
            }
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9F, 0.9F);
            return true;
        }
        return false;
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
                    if (target.hurt(level.damageSources().sonicBoom(player), 28.0F * powerScale)) {
                        target.push(look.x * 1.6D * speedScale, 0.55D, look.z * 1.6D * speedScale);
                    }
                }
                yield true;
            }
            case "preset:wither_skull" -> {
                boolean canGrief = canMorphGriefBlocks(player, level);
                for (int i = -1; i <= 1; i++) {
                    Vec3 dir = look.yRot(i * 0.12F);
                    WitherSkull skull = canGrief
                            ? new WitherSkull(level, player, dir)
                            : new WitherSkull(level, player, dir) {
                                @Override
                                protected void onHit(HitResult result) {
                                    if (result.getType() == HitResult.Type.ENTITY) {
                                        this.onHitEntity((net.minecraft.world.phys.EntityHitResult) result);
                                    }
                                    if (!this.level().isClientSide) {
                                        this.level().explode(this, this.getX(), this.getY(), this.getZ(),
                                                1.0F, false, Level.ExplosionInteraction.NONE);
                                        this.discard();
                                    }
                                }
                            };
                    skull.setOwner(player);
                    skull.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                    skull.setPos(eye.add(dir.scale(1.1D)));
                    skull.setDeltaMovement(dir.scale(1.4D * speedScale));
                    if (canGrief && (i == 0 || charge >= 0.5F)) skull.setDangerous(true);
                    level.addFreshEntity(skull);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:dragon_breath" -> {
                DragonFireball fireball = new DragonFireball(level, player, look);
                fireball.setOwner(player);
                fireball.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                double mouthOffset = body instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon ? 3.2D : 1.5D;
                fireball.setPos(eye.add(look.scale(mouthOffset)));
                fireball.setDeltaMovement(look.scale(1.85D * speedScale));
                level.addFreshEntity(fireball);
                level.playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_SHOOT, SoundSource.PLAYERS, 1.0F, 1.0F);
                yield true;
            }
            case "preset:hunter_pounce" -> MorphBodyManager.beginImpact(player, body, MorphImpact.Move.LEAP, charge);
            case "preset:hunter_slam" -> MorphBodyManager.beginImpact(player, body, MorphImpact.Move.SLAM, charge);
            case "preset:evolved_surge" -> MorphBodyManager.beginImpact(player, body, MorphImpact.Move.SURGE, charge);
            case "preset:dragon_dive", "preset:goliath_charge", "preset:juggernaut_charge", "preset:supreme_charge" -> {
                boolean isDragonDive = "preset:dragon_dive".equals(id);
                double dashSpeed = isDragonDive ? 1.85D : 1.45D;
                double dashY = isDragonDive && look.y < -0.15D
                        ? look.y * 1.35D
                        : Math.max(isDragonDive ? 0.32D : 0.28D, look.y * (isDragonDive ? 0.90D : 0.70D));
                player.setDeltaMovement(look.x * dashSpeed * speedScale, dashY, look.z * dashSpeed * speedScale);
                if (isDragonDive) player.resetFallDistance();
                player.hurtMarked = true;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(4.5D),
                        e -> isValidSkillTarget(player, e))) {
                    float dmg = (float) Math.max(14.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.15D) * powerScale;
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.push(look.x * 1.2D * speedScale, 0.45D, look.z * 1.2D * speedScale);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 0.9F, 1.1F);
                yield true;
            }
            case "preset:evoker_fangs" -> {
                Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
                if (horiz.lengthSqr() < 1.0E-4D) {
                    horiz = Vec3.directionFromRotation(0.0F, player.getYRot());
                } else {
                    horiz = horiz.normalize();
                }
                int fangs = 10 + Math.round(charge * 4);
                for (int i = 1; i <= fangs; i++) {
                    double fx = player.getX() + horiz.x * (i * 1.35D);
                    double fz = player.getZ() + horiz.z * (i * 1.35D);
                    double fy = snapSurfaceY(level, fx, player.getY(), fz);
                    EvokerFangs fang = new EvokerFangs(level, fx, fy, fz, player.getYRot() * 0.017453292F, i * 2, player);
                    fang.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                    level.addFreshEntity(fang);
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
                        vex.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                        vex.setPos(player.getX() + (i - 1), player.getY() + 1.2D, player.getZ());
                        vex.setLimitedLife(240);
                        vex.targetSelector.getAvailableGoals().stream()
                                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal)
                                .filter(g -> g instanceof net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<?>)
                                .toList()
                                .forEach(vex.targetSelector::removeGoal);
                        if (target != null && isValidSkillTarget(player, target)) vex.setTarget(target);
                        level.addFreshEntity(vex);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 0.9F, 1.2F);
                yield true;
            }
            case "preset:creeper_blast", "preset:supreme_spike", "preset:supreme_devastator",
                 "preset:goliath_eruption", "preset:greene_howl", "preset:juggernaut_hammer", "preset:ravager_roar" -> {
                float radius = (id.contains("supreme") || id.contains("goliath") || id.contains("greene") ? 9.0F : 5.5F) * (1.0F + charge * 0.25F);
                float power = (id.contains("supreme") || id.contains("goliath") ? 45.0F : 24.0F) * powerScale;
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.5D, player.getZ(), 2, 0.8D, 0.4D, 0.8D, 0.0D);
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0F, 0.95F);
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, player.getX(), player.getY() + 0.8D, player.getZ(), 70, 3.0D, 1.0D, 3.0D, 0.12D);
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), power)) {
                        Vec3 away = t.position().subtract(player.position()).normalize();
                        t.push(away.x * 1.1D * speedScale, 0.5D, away.z * 1.1D * speedScale);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.9F, 0.75F);
                yield true;
            }
            case "preset:blaze_volley" -> {
                fireBlazeVolley(level, player, eye, look, charge, speedScale);
                yield true;
            }
            case "preset:ghast_fireball", "preset:supreme_throw" -> {
                int blastPower = charge >= 0.6F ? 3 : 2;
                boolean canGrief = canMorphGriefBlocks(player, level);
                LargeFireball fb = canGrief
                        ? new LargeFireball(level, player, look, blastPower)
                        : new LargeFireball(level, player, look, blastPower) {
                            @Override
                            protected void onHit(HitResult result) {
                                if (result.getType() == HitResult.Type.ENTITY) {
                                    this.onHitEntity((net.minecraft.world.phys.EntityHitResult) result);
                                }
                                if (!this.level().isClientSide) {
                                    this.level().explode(this, this.getX(), this.getY(), this.getZ(),
                                            (float) blastPower, false, Level.ExplosionInteraction.NONE);
                                    this.discard();
                                }
                            }
                        };
                fb.setOwner(player);
                fb.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                fb.setPos(eye.add(look.scale(1.2D)));
                fb.setDeltaMovement(look.scale(1.3D * speedScale));
                level.addFreshEntity(fb);
                level.playSound(null, player.blockPosition(), SoundEvents.GHAST_SHOOT, SoundSource.PLAYERS, 0.9F, 0.85F);
                yield true;
            }
            case "preset:golem_uppercut", "preset:hydra_lash" -> {
                LivingEntity hit = findConeTarget(level, player, eye, look, 5.5D + charge * 1.5D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), 24.0F * powerScale)) {
                    hit.setDeltaMovement(hit.getDeltaMovement().add(look.x * 0.6D * speedScale, 0.95D * speedScale, look.z * 0.6D * speedScale));
                    hit.hurtMarked = true;
                }
                level.playSound(null, player.blockPosition(), SoundEvents.IRON_GOLEM_ATTACK, SoundSource.PLAYERS, 1.0F, 0.9F);
                yield true;
            }
            case "preset:enderman_blink" -> {
                double maxRange = 12.0D * speedScale;
                HitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(maxRange)),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                double distance = Math.min(maxRange, eye.distanceTo(hit.getLocation()) - 0.7D);
                boolean blinked = false;
                for (double d = distance; d >= 1.5D; d -= 0.5D) {
                    Vec3 dest = player.position().add(look.scale(d));
                    net.minecraft.world.phys.AABB box = player.getBoundingBox().move(dest.subtract(player.position()));
                    if (dest.y < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
                            || !level.hasChunksAt(net.minecraft.core.BlockPos.containing(box.minX, box.minY, box.minZ),
                                    net.minecraft.core.BlockPos.containing(box.maxX, box.maxY, box.maxZ))
                            || !level.getWorldBorder().isWithinBounds(box)
                            || !level.noCollision(player, box)) {
                        continue;
                    }
                    if (player.connection != null) {
                        player.connection.teleport(dest.x, dest.y, dest.z, player.getYRot(), player.getXRot());
                    } else {
                        player.teleportTo(dest.x, dest.y, dest.z);
                    }
                    player.setDeltaMovement(Vec3.ZERO);
                    player.resetFallDistance();
                    player.hurtMarked = true;
                    level.sendParticles(ParticleTypes.PORTAL, eye.x, player.getY() + 0.7D, eye.z, 20, 0.3D, 0.5D, 0.3D, 0.08D);
                    level.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + 0.7D, dest.z, 20, 0.3D, 0.5D, 0.3D, 0.08D);
                    level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.9F, 1.0F);
                    blinked = true;
                    break;
                }
                yield blinked;
            }
            case "preset:horse_kick" -> {
                if (body instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse) {
                    horse.setStanding(true);
                }
                double reach = (body != null ? Math.max(4.0D, body.getBbWidth() * 2.3D) : 4.2D) + charge * 1.2D;
                float dmg = (float) Math.max(6.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.15D) * powerScale;
                LivingEntity hit = findConeTarget(level, player, eye, look, reach);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), dmg)) {
                    hit.push(look.x * (0.75D + charge * 0.65D), 0.28D + charge * 0.25D, look.z * (0.75D + charge * 0.65D));
                    level.sendParticles(ParticleTypes.CRIT, hit.getX(), hit.getY() + hit.getBbHeight() * 0.5D, hit.getZ(), 12, 0.3D, 0.3D, 0.3D, 0.1D);
                } else yield false;
                level.playSound(null, player.blockPosition(), SoundEvents.HORSE_ANGRY, SoundSource.PLAYERS, 0.75F, 1.05F);
                yield true;
            }
            case "preset:horse_charge" -> {
                if (body instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse) {
                    horse.setStanding(true);
                }
                Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
                if (horiz.lengthSqr() > 1e-4D) horiz = horiz.normalize();
                player.setDeltaMovement(horiz.x * 1.25D * speedScale, Math.max(0.18D, player.getDeltaMovement().y), horiz.z * 1.25D * speedScale);
                player.hurtMarked = true;
                float dmg = (float) Math.max(8.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.35D) * powerScale;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(3.5D),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.push(horiz.x * 1.1D * speedScale, 0.38D, horiz.z * 1.1D * speedScale);
                    }
                }
                level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.2D, player.getZ(), 12, 0.45D, 0.1D, 0.45D, 0.06D);
                level.playSound(null, player.blockPosition(), SoundEvents.HORSE_GALLOP, SoundSource.PLAYERS, 0.95F, 0.95F);
                yield true;
            }
            case "preset:spider_web_leap" -> {
                player.setDeltaMovement(look.x * 1.15D * speedScale, Math.max(0.32D, look.y * 0.65D + 0.15D), look.z * 1.15D * speedScale);
                player.hurtMarked = true;
                float dmg = (float) Math.max(6.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) * powerScale;
                boolean cave = body instanceof net.minecraft.world.entity.monster.CaveSpider
                        || body instanceof com.codex.blacklight.entity.BlacklightInfectedHost host
                        && "minecraft:cave_spider".equals(host.speciesId());
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().expandTowards(look.scale(3.0D)).inflate(1.8D),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
                        if (cave) t.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 1));
                    }
                }
                level.sendParticles(ParticleTypes.ITEM_SNOWBALL, player.getX(), player.getY() + 0.6D, player.getZ(), 14, 0.4D, 0.25D, 0.4D, 0.1D);
                level.playSound(null, player.blockPosition(), SoundEvents.SPIDER_AMBIENT, SoundSource.PLAYERS, 0.85F, 1.1F);
                yield true;
            }
            case "preset:beast_pounce", "preset:beast_gore", "preset:goat_ram" -> {
                double burst = "preset:goat_ram".equals(id) ? 1.45D : 1.08D;
                player.setDeltaMovement(look.x * burst * speedScale, Math.max(0.24D, look.y * 0.55D), look.z * burst * speedScale);
                player.hurtMarked = true;
                float dmg = (float) Math.max(7.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.25D) * powerScale;
                LivingEntity hit = findConeTarget(level, player, eye, look, 4.5D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), dmg)) {
                    double up = "preset:beast_gore".equals(id) ? 0.72D : 0.35D;
                    double push = "preset:goat_ram".equals(id) ? 2.1D : 0.95D;
                    hit.push(look.x * push * speedScale, up, look.z * push * speedScale);
                }
                level.playSound(null, player.blockPosition(),
                        "preset:goat_ram".equals(id) ? SoundEvents.GOAT_RAM_IMPACT
                                : "preset:beast_gore".equals(id) ? SoundEvents.HOGLIN_ATTACK : SoundEvents.WOLF_GROWL,
                        SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:llama_spit" -> {
                var spit = EntityType.LLAMA_SPIT.create(level);
                if (spit != null) {
                    spit.setOwner(player);
                    spit.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                    spit.setPos(eye.x + look.x * 0.8D, eye.y - 0.1D, eye.z + look.z * 0.8D);
                    spit.shoot(look.x, look.y, look.z, (float) (1.55D * speedScale), 1.0F);
                    level.addFreshEntity(spit);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.LLAMA_SPIT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:guardian_beam" -> {
                level.playSound(null, player.blockPosition(), SoundEvents.GUARDIAN_ATTACK, SoundSource.PLAYERS, 1.0F, 1.1F);
                for (int i = 1; i <= 16; i++) {
                    Vec3 pt = eye.add(look.scale(i * 1.1D));
                    level.sendParticles(ParticleTypes.BUBBLE, pt.x, pt.y, pt.z, 2, 0.08D, 0.08D, 0.08D, 0.02D);
                }
                for (LivingEntity target : lineTargets(level, player, eye, look, 18.0D, 1.6D)) {
                    target.hurt(level.damageSources().indirectMagic(player, player), 14.0F * powerScale);
                }
                yield true;
            }
            case "preset:squid_ink" -> {
                level.sendParticles(ParticleTypes.SQUID_INK, player.getX(), player.getY() + 0.6D, player.getZ(), 28, 1.2D, 0.6D, 1.2D, 0.08D);
                for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(5.5D),
                        e -> isValidSkillTarget(player, e))) {
                    if (target.hurt(level.damageSources().playerAttack(player), 5.0F * powerScale)) {
                        target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 70, 0));
                    }
                }
                player.setDeltaMovement(-look.x * 0.85D, Math.max(0.15D, -look.y * 0.4D), -look.z * 0.85D);
                player.hurtMarked = true;
                level.playSound(null, player.blockPosition(), SoundEvents.SQUID_SQUIRT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:dolphin_dash" -> {
                double burst = player.isInWater() ? 1.35D : 0.95D;
                player.setDeltaMovement(look.scale(burst * speedScale));
                player.hurtMarked = true;
                LivingEntity hit = findConeTarget(level, player, eye, look, 4.5D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), 9.0F * powerScale)) {
                    hit.push(look.x * 0.9D, 0.25D, look.z * 0.9D);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.DOLPHIN_SWIM, SoundSource.PLAYERS, 0.9F, 1.05F);
                yield true;
            }
            case "preset:shulker_bullet" -> {
                LivingEntity target = findConeTarget(level, player, eye, look, 24.0D);
                ShulkerBullet bullet = new ShulkerBullet(level, player, target, player.getDirection().getAxis());
                bullet.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                bullet.setPos(eye.x + look.x * 0.9D, eye.y - 0.1D, eye.z + look.z * 0.9D);
                if (target == null) {
                    bullet.setDeltaMovement(look.scale(1.1D));
                }
                level.addFreshEntity(bullet);
                level.playSound(null, player.blockPosition(), SoundEvents.SHULKER_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:witch_potion" -> {
                ThrownPotion potion = new ThrownPotion(level, player);
                potion.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                potion.setItem(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HARMING));
                potion.shootFromRotation(player, player.getXRot(), player.getYRot(), -15.0F, (float) (0.85F * speedScale), 1.0F);
                level.addFreshEntity(potion);
                level.playSound(null, player.blockPosition(), SoundEvents.WITCH_THROW, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:bee_sting" -> {
                player.setDeltaMovement(look.scale(0.95D * speedScale));
                player.hurtMarked = true;
                LivingEntity hit = findConeTarget(level, player, eye, look, 4.2D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), 7.0F * powerScale)) {
                    hit.addEffect(new MobEffectInstance(MobEffects.POISON, 80, 1));
                }
                level.playSound(null, player.blockPosition(), SoundEvents.BEE_STING, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:phantom_swoop" -> {
                player.setDeltaMovement(look.scale(1.30D * speedScale));
                player.hurtMarked = true;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().expandTowards(look.scale(3.5D)).inflate(1.6D),
                        e -> isValidSkillTarget(player, e))) {
                    t.hurt(level.damageSources().playerAttack(player), 10.0F * powerScale);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.PHANTOM_BITE, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:snowball_volley" -> {
                int count = charge >= 0.5F ? 5 : 3;
                for (int i = 0; i < count; i++) {
                    Snowball sb = new Snowball(level, player);
                    sb.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                    sb.setPos(eye.x + look.x * 0.7D, eye.y - 0.1D, eye.z + look.z * 0.7D);
                    Vec3 dir = look.yRot((i - count / 2) * 0.08F);
                    sb.shoot(dir.x, dir.y, dir.z, (float) (1.6F * speedScale), 1.5F);
                    level.addFreshEntity(sb);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.SNOW_GOLEM_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
                yield true;
            }
            case "preset:breeze_wind" -> {
                var wc = EntityType.WIND_CHARGE.create(level);
                if (wc != null) {
                    wc.setOwner(player);
                    wc.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                    wc.setPos(eye.x + look.x * 0.9D, eye.y - 0.1D, eye.z + look.z * 0.9D);
                    wc.shoot(look.x, look.y, look.z, (float) (1.5F * speedScale), 1.0F);
                    level.addFreshEntity(wc);
                }
                level.playSound(null, player.blockPosition(), SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.95F, 1.0F);
                yield true;
            }
            case "preset:mod_acid_spit" -> {
                fireAcidSpit(level, player, eye, look, charge, powerScale, speedScale);
                yield true;
            }
            case "preset:mod_sonic_shriek" -> {
                fireSonicShriek(level, player, eye, look, powerScale, speedScale);
                yield true;
            }
            case "preset:mod_colossus_slam" -> {
                fireColossusSlam(level, player, charge, powerScale, speedScale);
                yield true;
            }
            case "preset:mod_spine_volley" -> {
                fireSpineVolley(level, player, eye, look, charge, speedScale);
                yield true;
            }
            case "preset:greene_tendril_sweep", "preset:greene_orbs", "preset:greene_boulder_barrage",
                 "preset:greene_feeding_roots", "preset:greene_brood_call",
                 "preset:spider_pincer_scissors", "preset:spider_pain_beam", "preset:spider_leg_spikes",
                 "preset:spider_flesh_volley", "preset:spider_heavy_stamp", "preset:spider_devour_swallow",
                 "preset:goddess_palm_combo", "preset:goddess_gaze_vacuole", "preset:goddess_needle_rain",
                 "preset:goddess_blood_surf", "preset:goddess_spike_field", "preset:goddess_sonic_cry" -> {
                yield executeGreenePreset(id, level, player, body, eye, look, charge, powerScale, speedScale);
            }
            case "preset:reaver_cross_slash", "preset:reaver_pounce",
                 "preset:broodmother_spore_burst", "preset:broodmother_cocoon_toss",
                 "preset:amalgam_seismic_slam", "preset:amalgam_tendril_yank",
                 "preset:swarmer_leap" -> {
                yield executeBioHorrorPreset(id, level, player, body, eye, look, charge, powerScale, speedScale);
            }
            default -> false;
        };
    }

    private static void sendSkillFeedback(ServerPlayer player, PhysicalFeedbackPayload.Effect effect, float intensity) {
        if (!(player instanceof FakePlayer) && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new PhysicalFeedbackPayload(effect, intensity));
        }
    }

    private static boolean executeBioHorrorPreset(String id, ServerLevel level, ServerPlayer player, Mob body,
                                                  Vec3 eye, Vec3 look, float charge, float powerScale, double speedScale) {
        Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
        horiz = horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : Vec3.directionFromRotation(0.0F, player.getYRot());
        var redSpore = new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.88F, 0.14F, 0.18F), 1.35F);
        boolean heavy = "preset:reaver_pounce".equals(id) || "preset:broodmother_spore_burst".equals(id) || "preset:amalgam_tendril_yank".equals(id);
        if (body instanceof com.codex.blacklight.entity.BlacklightBioHorror horror) {
            horror.triggerMorphVisual("preset:reaver_pounce".equals(id) || "preset:broodmother_spore_burst".equals(id) || "preset:amalgam_tendril_yank".equals(id));
        }
        return switch (id) {
            case "preset:reaver_cross_slash" -> {
                float dmg = (15.0F + charge * 6.0F) * powerScale;
                Vec3 center = eye.add(look.scale(2.1D));
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(center, center).inflate(2.6D, 1.5D, 2.6D), e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
                        t.knockback(0.55D, -horiz.x, -horiz.z);
                    }
                }
                level.sendParticles(redSpore, center.x, center.y, center.z, 18, 0.9, 0.35, 0.9, 0.06);
                level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.1F, 0.72F);
                yield true;
            }
            case "preset:reaver_pounce" -> {
                player.setDeltaMovement(horiz.x * (1.25D + charge * 0.45D) * speedScale, 0.48D, horiz.z * (1.25D + charge * 0.45D) * speedScale);
                player.hurtMarked = true;
                float dmg = (14.0F + charge * 5.0F) * powerScale;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().expandTowards(horiz.scale(3.6D)).inflate(1.8D), e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
                    }
                }
                level.sendParticles(redSpore, player.getX(), player.getY() + 1.0D, player.getZ(), 20, 0.7, 0.5, 0.7, 0.08);
                level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.PLAYERS, 1.0F, 1.25F);
                yield true;
            }
            case "preset:broodmother_spore_burst" -> {
                float dmg = (12.0F + charge * 5.0F) * powerScale;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(5.2D, 2.5D, 5.2D), e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        t.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1));
                        t.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0));
                    }
                }
                level.sendParticles(redSpore, player.getX(), player.getY() + 1.0D, player.getZ(), 32, 2.0, 0.5, 2.0, 0.08);
                level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 1.15F, 0.7F);
                yield true;
            }
            case "preset:broodmother_cocoon_toss" -> {
                var pod = new com.codex.blacklight.entity.BlacklightSporePod(level, player);
                pod.setPos(eye.add(look.scale(1.1D)));
                pod.shoot(look.x, look.y + 0.12D, look.z, (float) (1.25D * speedScale), 2.0F);
                level.addFreshEntity(pod);
                level.playSound(null, player.blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.1F, 0.6F);
                yield true;
            }
            case "preset:amalgam_seismic_slam" -> {
                float dmg = (19.0F + charge * 7.0F) * powerScale;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(4.8D, 2.2D, 4.8D), e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        Vec3 away = t.position().subtract(player.position()).multiply(1, 0, 1);
                        away = away.lengthSqr() > 1e-4 ? away.normalize() : horiz;
                        t.setDeltaMovement(t.getDeltaMovement().add(away.x * 0.7D, 0.62D, away.z * 0.7D));
                        t.hurtMarked = true;
                    }
                }
                level.sendParticles(redSpore, player.getX(), player.getY() + 0.5D, player.getZ(), 36, 2.2, 0.4, 2.2, 0.1);
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2F, 0.75F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.HEAVY_LANDING, 0.9F);
                yield true;
            }
            case "preset:amalgam_tendril_yank" -> {
                LivingEntity hit = findConeTarget(level, player, eye, look, 13.0D + charge * 2.5D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), 10.0F * powerScale)) {
                    Vec3 pull = eye.subtract(hit.getBoundingBox().getCenter()).normalize().scale(1.15D).add(0, 0.3D, 0);
                    hit.setDeltaMovement(pull);
                    hit.hurtMarked = true;
                    hit.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
                }
                level.sendParticles(redSpore, eye.x + look.x * 3.0D, eye.y + look.y * 3.0D, eye.z + look.z * 3.0D, 16, 0.4, 0.4, 0.4, 0.05);
                level.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.PLAYERS, 1.2F, 0.55F);
                yield true;
            }
            case "preset:swarmer_leap" -> {
                player.setDeltaMovement(horiz.x * 0.95D * speedScale, 0.36D, horiz.z * 0.95D * speedScale);
                player.hurtMarked = true;
                LivingEntity hit = findConeTarget(level, player, eye, look, 3.8D + charge * 1.2D);
                if (hit != null && hit.hurt(level.damageSources().playerAttack(player), 8.0F * powerScale)) {
                    hit.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
                }
                level.playSound(null, player.blockPosition(), SoundEvents.SILVERFISH_AMBIENT, SoundSource.PLAYERS, 1.0F, 1.35F);
                yield true;
            }
            default -> false;
        };
    }

    private static void spawnFanProjectiles(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                            int count, float spreadRad, int blastPower, double speed) {
        boolean canGrief = canMorphGriefBlocks(player, level);
        int half = count / 2;
        for (int i = -half; i <= half; i++) {
            Vec3 dir = look.yRot(i * spreadRad);
            LargeFireball fb = canGrief
                    ? new LargeFireball(level, player, dir, blastPower)
                    : new LargeFireball(level, player, dir, blastPower) {
                        @Override
                        protected void onHit(HitResult result) {
                            if (result.getType() == HitResult.Type.ENTITY) {
                                this.onHitEntity((net.minecraft.world.phys.EntityHitResult) result);
                            }
                            if (!this.level().isClientSide) {
                                this.level().explode(this, this.getX(), this.getY(), this.getZ(),
                                        (float) blastPower, false, Level.ExplosionInteraction.NONE);
                                this.discard();
                            }
                        }
                    };
            fb.setOwner(player);
            fb.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
            fb.setPos(eye.add(dir.scale(1.15D)));
            fb.setDeltaMovement(dir.scale(speed));
            level.addFreshEntity(fb);
        }
    }

    private static void spawnFangFan(ServerLevel level, ServerPlayer player, Vec3 base, Vec3 horiz,
                                     int rows, int lanes, float spacing, float laneOffset) {
        float yawRad = player.getYRot() * 0.017453292F;
        Vec3 right = new Vec3(-horiz.z, 0.0D, horiz.x);
        int half = lanes / 2;
        for (int lane = -half; lane <= half; lane++) {
            for (int r = 1; r <= rows; r++) {
                double fx = base.x + horiz.x * (r * spacing) + right.x * (lane * laneOffset);
                double fz = base.z + horiz.z * (r * spacing) + right.z * (lane * laneOffset);
                double fy = snapSurfaceY(level, fx, base.y, fz);
                EvokerFangs fang = new EvokerFangs(level, fx, fy, fz, yawRad, r * 2, player);
                fang.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                level.addFreshEntity(fang);
            }
        }
    }

    private static boolean executeGreenePreset(String id, ServerLevel level, ServerPlayer player, Mob body,
                                               Vec3 eye, Vec3 look, float charge, float powerScale, double speedScale) {
        Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
        horiz = horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : Vec3.directionFromRotation(0.0F, player.getYRot());
        switch (id) {
            case "preset:greene_tendril_sweep", "preset:spider_pincer_scissors", "preset:goddess_palm_combo" -> {
                boolean isSpider = "preset:spider_pincer_scissors".equals(id);
                boolean isGoddess = "preset:goddess_palm_combo".equals(id);
                double range = (isGoddess ? 6.4D : isSpider ? 5.8D : 5.4D) + charge * 1.6D;
                double atk = Math.max(8.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
                float dmg = (float) Math.max(isGoddess ? 22.0D : isSpider ? 20.0D : 16.0D,
                        atk * (isGoddess ? 1.45D : isSpider ? 1.35D : 1.25D)) * powerScale * (1.0F + 0.35F * charge);
                int hits = 0;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class,
                        player.getBoundingBox().expandTowards(look.scale(range)).inflate(2.2D),
                        e -> isValidSkillTarget(player, e))) {
                    Vec3 delta = t.getBoundingBox().getCenter().subtract(eye);
                    double dist = delta.length();
                    if (dist > range || (dist > 0.2D && delta.normalize().dot(look) < 0.35D)) continue;
                    if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                        hits++;
                        if (isSpider) {
                            t.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0));
                            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
                            Vec3 pull = player.position().subtract(t.position()).normalize();
                            t.push(pull.x * 0.45D, 0.22D, pull.z * 0.45D);
                        } else {
                            t.push(look.x * (isGoddess ? 1.25D : 0.90D) * speedScale, isGoddess ? 0.45D : 0.25D,
                                    look.z * (isGoddess ? 1.25D : 0.90D) * speedScale);
                        }
                    }
                }
                Vec3 arc = eye.add(look.scale(2.4D));
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(), arc.x, arc.y, arc.z, 10, 0.8D, 0.35D, 0.8D, 0.08D);
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, arc.x, arc.y, arc.z, isGoddess ? 3 : 2, 0.5D, 0.2D, 0.5D, 0.0D);
                SpiderFoley.play(player, arc, isSpider ? SpiderFoley.Cue.FRACTURE : SpiderFoley.Cue.TEAR, 1.4F);
                sendSkillFeedback(player, isGoddess ? PhysicalFeedbackPayload.Effect.HAMMER_IMPACT : PhysicalFeedbackPayload.Effect.CLAW_HEAVY, 0.85F + 0.35F * charge);
                if (hits > 0 && isSpider) player.heal(Math.min(8.0F, hits * 2.0F));
                return true;
            }
            case "preset:greene_orbs" -> {
                int count = charge >= 0.5F ? 3 : 1;
                spawnFanProjectiles(level, player, eye, look, count, 0.14F, charge >= 0.5F ? 3 : 2, 1.35D * speedScale);
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, eye.x + look.x, eye.y + look.y, eye.z + look.z, 24, 0.4D, 0.4D, 0.4D, 0.08D);
                SpiderFoley.play(player, eye, SpiderFoley.Cue.INHALE, 1.35F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.SPINE_VOLLEY, 0.78F);
                return true;
            }
            case "preset:greene_boulder_barrage" -> {
                Vec3 impact = eye.add(look.scale(8.5D));
                for (int s = 1; s <= 12; s++) {
                    Vec3 pt = eye.add(look.scale(s * 1.3D));
                    if (level.clip(new ClipContext(eye, pt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) {
                        impact = pt;
                        break;
                    }
                    impact = pt;
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLESTONE.defaultBlockState()),
                            pt.x, pt.y, pt.z, 4, 0.35D, 0.35D, 0.35D, 0.08D);
                }
                level.sendParticles(ModParticles.DESTRUCTION_BURST.get(), impact.x, impact.y, impact.z, 6, 0.6D, 0.4D, 0.6D, 0.08D);
                level.sendParticles(ModParticles.IMPACT_SMOKE.get(), impact.x, impact.y, impact.z, 12, 0.8D, 0.5D, 0.8D, 0.05D);
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, new AABB(impact, impact).inflate(4.2D + charge * 1.5D),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), 22.0F * powerScale)) {
                        t.push(look.x * 1.15D * speedScale, 0.55D, look.z * 1.15D * speedScale);
                    }
                }
                level.playSound(null, player.blockPosition(), SoundEvents.STONE_BREAK, SoundSource.PLAYERS, 1.2F, 0.65F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.HAMMER_IMPACT, 0.92F);
                return true;
            }
            case "preset:greene_feeding_roots" -> {
                spawnFangFan(level, player, player.position(), horiz, 7, 3, 1.6F, 1.2F);
                float healTotal = 0.0F;
                for (LivingEntity t : lineTargets(level, player, eye, horiz, 12.0D, 2.5D)) {
                    if (t.hurt(level.damageSources().indirectMagic(player, player), 14.0F * powerScale)) {
                        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 90, 2));
                        healTotal += 3.0F;
                    }
                }
                if (healTotal > 0.0F) player.heal(Math.min(12.0F, healTotal));
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(), player.getX() + horiz.x * 4.0D, player.getY() + 0.4D, player.getZ() + horiz.z * 4.0D,
                        18, 1.8D, 0.35D, 1.8D, 0.06D);
                SpiderFoley.play(player, player.position(), SpiderFoley.Cue.GULP, 1.45F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.CHARGE_SURGE, 0.85F);
                return true;
            }
            case "preset:greene_brood_call" -> {
                LivingEntity target = findConeTarget(level, player, eye, look, 22.0D);
                int count = charge >= 0.5F ? 3 : 2;
                for (int i = 0; i < count; i++) {
                    Mob minion = i == 0 ? ModEntities.BLACKLIGHT_HUNTER.get().create(level) : ModEntities.BLACKLIGHT_STALKER.get().create(level);
                    if (minion != null) {
                        minion.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                        minion.setPos(player.getX() + (i - 1) * 1.6D, player.getY() + 0.4D, player.getZ() + horiz.z * 1.5D);
                        minion.targetSelector.getAvailableGoals().stream()
                                .map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal)
                                .filter(g -> g instanceof net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<?>)
                                .toList()
                                .forEach(minion.targetSelector::removeGoal);
                        if (target != null && isValidSkillTarget(player, target)) minion.setTarget(target);
                        level.addFreshEntity(minion);
                    }
                }
                level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(), player.getX(), player.getY() + 0.5D, player.getZ(), 2, 0.4D, 0.2D, 0.4D, 0.02D);
                level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 1.0F, 0.72F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.BOSS_WEAK, 0.80F);
                return true;
            }
            case "preset:spider_pain_beam" -> {
                SpiderFoley.play(player, eye, SpiderFoley.Cue.NEEDLE, 1.5F);
                level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.9F, 1.25F);
                for (int s = 1; s <= 20; s++) {
                    Vec3 pt = eye.add(look.scale(s * 1.1D));
                    level.sendParticles(ParticleTypes.CRIMSON_SPORE, pt.x, pt.y, pt.z, 3, 0.14D, 0.14D, 0.14D, 0.02D);
                    if ((s & 1) == 0) level.sendParticles(ModParticles.BIOMASS_SLASH.get(), pt.x, pt.y, pt.z, 2, 0.15D, 0.15D, 0.15D, 0.04D);
                }
                for (LivingEntity t : lineTargets(level, player, eye, look, 22.0D, 2.0D)) {
                    if (t.hurt(level.damageSources().indirectMagic(player, player), 26.0F * powerScale)) {
                        t.setRemainingFireTicks(Math.max(t.getRemainingFireTicks(), 80));
                        t.push(look.x * 0.95D * speedScale, 0.30D, look.z * 0.95D * speedScale);
                    }
                }
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.BOSS_BREAK, 0.98F);
                return true;
            }
            case "preset:spider_leg_spikes", "preset:goddess_spike_field" -> {
                boolean isGoddess = "preset:goddess_spike_field".equals(id);
                spawnFangFan(level, player, player.position(), horiz, isGoddess ? 8 : 6, isGoddess ? 5 : 3, 1.55F, 1.45F);
                double rad = isGoddess ? 10.5D : 8.5D;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(rad),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.distanceToSqr(player) <= rad * rad
                            && t.hurt(level.damageSources().playerAttack(player), (isGoddess ? 26.0F : 20.0F) * powerScale)) {
                        t.push(0.0D, isGoddess ? 0.72D : 0.55D, 0.0D);
                    }
                }
                SpiderFoley.play(player, player.position(), SpiderFoley.Cue.RUPTURE, 1.65F);
                level.sendParticles(ModParticles.DESTRUCTION_BURST.get(), player.getX(), player.getY() + 0.4D, player.getZ(), 8, 2.5D, 0.4D, 2.5D, 0.08D);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.GROUND_SPIKE, isGoddess ? 1.15F : 0.96F);
                return true;
            }
            case "preset:spider_flesh_volley" -> {
                spawnFanProjectiles(level, player, eye, look, 5, 0.16F, 2, 1.45D * speedScale);
                SpiderFoley.play(player, eye, SpiderFoley.Cue.RUPTURE, 1.45F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.SPINE_VOLLEY, 0.88F);
                return true;
            }
            case "preset:spider_heavy_stamp" -> {
                float radius = 8.5F * (1.0F + charge * 0.2F);
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 0.4D, player.getZ(), 2, 1.0D, 0.3D, 1.0D, 0.0D);
                level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(), player.getX(), player.getY() + 0.25D, player.getZ(), 3, 0.6D, 0.1D, 0.6D, 0.05D);
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1F, 0.62F);
                SpiderFoley.play(player, player.position(), SpiderFoley.Cue.BRACE, 1.7F);
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), 28.0F * powerScale)) {
                        Vec3 away = t.position().subtract(player.position());
                        Vec3 dir = away.horizontalDistanceSqr() > 1e-4 ? new Vec3(away.x, 0, away.z).normalize() : Vec3.ZERO;
                        t.push(dir.x * 1.25D * speedScale, 0.82D, dir.z * 1.25D * speedScale);
                    }
                }
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.HAMMER_SLAM, 1.18F);
                return true;
            }
            case "preset:spider_devour_swallow" -> {
                LivingEntity prey = findConeTarget(level, player, eye, look, 14.0D);
                if (prey != null) {
                    Vec3 pull = player.position().add(horiz.scale(1.6D)).subtract(prey.position());
                    prey.setDeltaMovement(pull.scale(0.55D).add(0.0D, 0.32D, 0.0D));
                    prey.hurtMarked = true;
                    float executeBonus = prey.getHealth() < prey.getMaxHealth() * 0.45F ? 1.55F : 1.0F;
                    if (prey.hurt(level.damageSources().playerAttack(player), 26.0F * powerScale * executeBonus)) {
                        player.heal(10.0F);
                    }
                    Vec3 c = prey.getBoundingBox().getCenter();
                    SpiderFoley.strands(player, c, eye.subtract(c), 14);
                    level.sendParticles(ModParticles.DESTRUCTION_BURST.get(), c.x, c.y, c.z, 5, 0.3D, 0.3D, 0.3D, 0.06D);
                }
                SpiderFoley.play(player, eye, SpiderFoley.Cue.FRACTURE, 1.6F);
                SpiderFoley.play(player, eye, SpiderFoley.Cue.GULP, 1.6F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.BOSS_BREAK, 1.08F);
                return true;
            }
            case "preset:goddess_gaze_vacuole" -> {
                HitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(20.0D)),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                Vec3 center = hit.getType() == HitResult.Type.MISS ? eye.add(look.scale(16.0D)) : hit.getLocation();
                var victims = level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(8.5D),
                        e -> isValidSkillTarget(player, e));
                for (LivingEntity t : victims) {
                    Vec3 pull = center.subtract(t.getBoundingBox().getCenter());
                    t.setDeltaMovement(pull.scale(0.45D).add(0.0D, 0.35D, 0.0D));
                    t.hurtMarked = true;
                    t.hurt(level.damageSources().sonicBoom(player), 36.0F * powerScale);
                }
                level.sendParticles(ParticleTypes.SONIC_BOOM, center.x, center.y, center.z, 2, 0.4D, 0.4D, 0.4D, 0.0D);
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 2, 0.6D, 0.6D, 0.6D, 0.0D);
                level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(), center.x, center.y, center.z, 3, 0.4D, 0.4D, 0.4D, 0.04D);
                level.sendParticles(ModParticles.DESTRUCTION_BURST.get(), center.x, center.y, center.z, 8, 1.2D, 0.8D, 1.2D, 0.1D);
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.15F, 0.55F);
                SpiderFoley.play(player, center, SpiderFoley.Cue.RUPTURE, 1.8F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.BOSS_BREAK, 1.25F);
                return true;
            }
            case "preset:goddess_needle_rain" -> {
                for (int i = -3; i <= 3; i++) {
                    var arrow = EntityType.ARROW.create(level);
                    if (arrow != null) {
                        arrow.setOwner(player);
                        arrow.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                        arrow.setPos(eye.x + look.x * 0.8D, eye.y - 0.05D, eye.z + look.z * 0.8D);
                        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
                        arrow.setCritArrow(true);
                        arrow.setBaseDamage(8.5D + charge * 4.5D);
                        arrow.shootFromRotation(player, player.getXRot(), player.getYRot() + i * 5.0F, 0.0F,
                                (float) (3.1F * speedScale), 0.4F);
                        level.addFreshEntity(arrow);
                    }
                }
                SpiderFoley.play(player, eye, SpiderFoley.Cue.NEEDLE, 1.5F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.SPINE_VOLLEY, 0.90F);
                return true;
            }
            case "preset:goddess_blood_surf" -> {
                player.setDeltaMovement(look.x * 1.45D * speedScale, Math.max(0.28D, look.y * 0.85D + 0.18D), look.z * 1.45D * speedScale);
                player.hurtMarked = true;
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class,
                        player.getBoundingBox().expandTowards(look.scale(7.5D)).inflate(2.5D),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().playerAttack(player), 24.0F * powerScale)) {
                        t.push(look.x * 1.35D * speedScale, 0.65D, look.z * 1.35D * speedScale);
                    }
                }
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, player.getX(), player.getY() + 0.6D, player.getZ(), 48, 2.0D, 0.6D, 2.0D, 0.14D);
                level.sendParticles(ModParticles.BIOMASS_SLASH.get(), player.getX() + look.x * 2.5D, player.getY() + 1.0D, player.getZ() + look.z * 2.5D,
                        16, 1.4D, 0.6D, 1.4D, 0.12D);
                SpiderFoley.play(player, player.position(), SpiderFoley.Cue.TEAR, 1.6F);
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.UPPERCUT_LAUNCH, 1.02F);
                return true;
            }
            case "preset:goddess_sonic_cry" -> {
                float radius = 11.0F * (1.0F + charge * 0.25F);
                level.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1.2D, player.getZ(), 3, 1.2D, 0.5D, 1.2D, 0.0D);
                level.sendParticles(ModParticles.SPRINT_SHOCKWAVE.get(), player.getX(), player.getY() + 0.5D, player.getZ(), 4, 0.8D, 0.3D, 0.8D, 0.06D);
                level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.2F, 0.68F);
                level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.1F, 0.72F);
                for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                        e -> isValidSkillTarget(player, e))) {
                    if (t.hurt(level.damageSources().sonicBoom(player), 32.0F * powerScale)) {
                        Vec3 away = t.position().subtract(player.position()).normalize();
                        t.push(away.x * 1.45D * speedScale, 0.62D, away.z * 1.45D * speedScale);
                        t.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0));
                        t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1));
                    }
                }
                sendSkillFeedback(player, PhysicalFeedbackPayload.Effect.BOSS_BREAK, 1.22F);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static void fireBlazeVolley(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                        float charge, double speedScale) {
        int half = charge >= 0.6F ? 2 : 1;
        boolean canGrief = canMorphGriefBlocks(player, level);
        for (int i = -half; i <= half; i++) {
            Vec3 dir = look.yRot(i * 0.15F);
            SmallFireball fb = canGrief
                    ? new SmallFireball(level, player, dir)
                    : new SmallFireball(level, player, dir) {
                        @Override
                        protected void onHitBlock(net.minecraft.world.phys.BlockHitResult result) {
                            if (!this.level().isClientSide) this.discard();
                        }
                    };
            fb.setOwner(player);
            fb.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
            fb.setPos(eye.add(dir.scale(0.8D)));
            fb.setDeltaMovement(dir.scale(1.1D * speedScale));
            level.addFreshEntity(fb);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.9F, 1.0F);
    }

    private static void fireAcidSpit(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                     float charge, float powerScale, double speedScale) {
        int count = charge >= 0.5F ? 5 : 3;
        int half = count / 2;
        for (int i = -half; i <= half; i++) {
            Vec3 dir = look.yRot(i * 0.10F);
            var spit = EntityType.LLAMA_SPIT.create(level);
            if (spit != null) {
                spit.setOwner(player);
                spit.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                spit.setPos(eye.x + dir.x * 0.8D, eye.y - 0.1D, eye.z + dir.z * 0.8D);
                spit.shoot(dir.x, dir.y, dir.z, (float) (1.75D * speedScale), 0.8F);
                level.addFreshEntity(spit);
            }
        }
        for (int s = 1; s <= 12; s++) {
            Vec3 pt = eye.add(look.scale(s * 1.2D));
            level.sendParticles(ParticleTypes.SNEEZE, pt.x, pt.y, pt.z, 2, 0.12D, 0.12D, 0.12D, 0.02D);
            level.sendParticles(ParticleTypes.ITEM_SLIME, pt.x, pt.y, pt.z, 1, 0.1D, 0.1D, 0.1D, 0.01D);
        }
        for (LivingEntity t : lineTargets(level, player, eye, look, 18.0D, 1.4D)) {
            if (t.hurt(level.damageSources().indirectMagic(player, player), 10.0F * powerScale)) {
                t.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1));
                t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0));
            }
        }
        level.playSound(null, player.blockPosition(), SoundEvents.LLAMA_SPIT, SoundSource.PLAYERS, 0.9F, 0.85F);
        level.playSound(null, player.blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.75F, 1.1F);
    }

    private static void fireSonicShriek(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                        float powerScale, double speedScale) {
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 1.1F, 1.15F);
        for (int s = 2; s <= 16; s += 2) {
            Vec3 pt = eye.add(look.scale(s));
            level.sendParticles(ParticleTypes.SONIC_BOOM, pt.x, pt.y, pt.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.sendParticles(ParticleTypes.SCULK_SOUL, pt.x, pt.y, pt.z, 3, 0.25D, 0.25D, 0.25D, 0.03D);
        }
        for (LivingEntity t : lineTargets(level, player, eye, look, 16.0D, 2.6D)) {
            if (t.hurt(level.damageSources().sonicBoom(player), 16.0F * powerScale)) {
                t.push(look.x * 1.3D * speedScale, 0.42D, look.z * 1.3D * speedScale);
                t.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 80, 0));
            }
        }
    }

    private static void fireColossusSlam(ServerLevel level, ServerPlayer player, float charge,
                                         float powerScale, double speedScale) {
        float radius = 5.5F + charge * 2.5F;
        double atk = Math.max(6.0D, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
        float dmg = (float) Math.max(16.0D, atk * 1.4D) * powerScale;
        level.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 0.3D, player.getZ(), 8, radius * 0.4D, 0.25D, radius * 0.4D, 0.02D);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.2D, player.getZ(), 28, radius * 0.45D, 0.15D, radius * 0.45D, 0.08D);
        level.playSound(null, player.blockPosition(), SoundEvents.IRON_GOLEM_ATTACK, SoundSource.PLAYERS, 1.0F, 0.85F);
        level.playSound(null, player.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 0.85F, 0.75F);
        for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius),
                e -> isValidSkillTarget(player, e))) {
            if (t.hurt(level.damageSources().playerAttack(player), dmg)) {
                Vec3 away = t.position().subtract(player.position());
                Vec3 dir = away.horizontalDistanceSqr() > 1.0E-4D ? new Vec3(away.x, 0.0D, away.z).normalize() : Vec3.ZERO;
                t.push(dir.x * 1.05D * speedScale, 0.65D, dir.z * 1.05D * speedScale);
            }
        }
    }

    private static void fireSpineVolley(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                        float charge, double speedScale) {
        int count = charge >= 0.5F ? 5 : 3;
        int half = count / 2;
        for (int i = -half; i <= half; i++) {
            var arrow = EntityType.ARROW.create(level);
            if (arrow != null) {
                arrow.setOwner(player);
                arrow.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG, player.getUUID());
                arrow.setPos(eye.x + look.x * 0.7D, eye.y - 0.1D, eye.z + look.z * 0.7D);
                arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
                arrow.setCritArrow(true);
                arrow.setBaseDamage(5.5D + charge * 3.5D);
                arrow.shootFromRotation(player, player.getXRot(), player.getYRot() + i * 6.0F, 0.0F,
                        (float) (2.5F * speedScale), 0.6F);
                level.addFreshEntity(arrow);
            }
        }
        level.sendParticles(ParticleTypes.CRIT, eye.x + look.x * 1.1D, eye.y + look.y * 1.1D, eye.z + look.z * 1.1D,
                10, 0.15D, 0.15D, 0.15D, 0.08D);
        level.playSound(null, player.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 0.9F, 1.05F);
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
        Vec3 pos = hit.getType() == HitResult.Type.MISS
                ? eye.add(look.scale(Math.min(range, 16.0D)))
                : hit.getLocation().subtract(look.scale(0.25D));
        return MorphBodyManager.getOrCreateAimTarget(player, pos);
    }

    private static double snapSurfaceY(ServerLevel level, double x, double baseY, double z) {
        int top = (int) Math.floor(baseY) + 3;
        int bottom = (int) Math.floor(baseY) - 2;
        for (int y = top; y >= bottom; y--) {
            net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(x, y, z);
            net.minecraft.core.BlockPos above = pos.above();
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                    && level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
                return y + 1.0D;
            }
        }
        return baseY;
    }

    private static LivingEntity findConeTarget(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look, double range) {
        return MorphContact.find(level,player,eye,look,range,range<=6.5D);
    }

    private static List<LivingEntity> lineTargets(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look,
                                                  double range, double radius) {
        AABB box = player.getBoundingBox().expandTowards(look.scale(range)).inflate(radius);
        return level.getEntitiesOfClass(LivingEntity.class, box, e -> {
            if (!isValidSkillTarget(player, e)) return false;
            Vec3 rel = e.getBoundingBox().getCenter().subtract(eye);
            double proj = rel.dot(look);
            if (proj < 0 || proj > range) return false;
            Vec3 closest = eye.add(look.scale(proj));
            Vec3 point=MorphContact.closest(e.getBoundingBox(),closest);
            return closest.distanceToSqr(point) <= radius * radius && MorphContact.clear(level,player,eye,point);
        });
    }
}
