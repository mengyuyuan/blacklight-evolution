package com.codex.blacklight.entity;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.InfectedSoundCue;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModInfectedSounds;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.registry.ModParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Multi-state Blacklight Bio-Horror predators (Reaver, Broodmother, Amalgam, Swarmer).
 */
public final class BlacklightBioHorror extends Monster implements GeoEntity {
    private static final EntityDataAccessor<Integer> ACTION =
            SynchedEntityData.defineId(BlacklightBioHorror.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> ACTION_START =
            SynchedEntityData.defineId(BlacklightBioHorror.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> ENRAGED =
            SynchedEntityData.defineId(BlacklightBioHorror.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> STACKS =
            SynchedEntityData.defineId(BlacklightBioHorror.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> SAC_FLASH =
            SynchedEntityData.defineId(BlacklightBioHorror.class, EntityDataSerializers.LONG);

    private static final DustParticleOptions SCARLET_SPORE =
            new DustParticleOptions(new Vector3f(0.86F, 0.11F, 0.16F), 1.4F);
    private static final DustParticleOptions EMBER_SPORE =
            new DustParticleOptions(new Vector3f(1.0F, 0.42F, 0.14F), 1.25F);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final BioHorrorKind kind;

    private int cooldown;
    private int specialCooldown;
    private int sequence;
    private int absorbCooldown = 100;
    private boolean actionExecuted;
    private boolean leapLaunched;
    private UUID committedTarget;
    private Vec3 aimDirection = new Vec3(0, 0, -1);

    public BlacklightBioHorror(EntityType<? extends BlacklightBioHorror> type, Level level, BioHorrorKind kind) {
        super(type, level);
        this.kind = kind;
        this.xpReward = kind.xpReward;
    }

    public BioHorrorKind kind() {
        return kind;
    }

    public String asset() {
        return kind.asset();
    }

    public int action() {
        return entityData.get(ACTION);
    }

    public boolean enraged() {
        return entityData.get(ENRAGED);
    }

    public int stacks() {
        return entityData.get(STACKS);
    }

    public float actionAge(float partial) {
        return Math.max(0.0F, level().getGameTime() - entityData.get(ACTION_START) + partial);
    }

    public float sacFlashWeight(float partial) {
        long at = entityData.get(SAC_FLASH);
        if (at <= 0L) return 0.0F;
        float dt = (level().getGameTime() - at) + partial;
        if (dt < 0.0F || dt > 16.0F) return 0.0F;
        return 1.0F - (dt / 16.0F);
    }

    public boolean committedAction() {
        return action() != BioHorrorRules.ACTION_NONE;
    }

    public static AttributeSupplier.Builder attributes(BioHorrorKind k) {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, k.maxHealth)
                .add(Attributes.ATTACK_DAMAGE, k.attackDamage)
                .add(Attributes.ARMOR, k.armor)
                .add(Attributes.MOVEMENT_SPEED, k.moveSpeed)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, k.kbResist)
                .add(Attributes.STEP_HEIGHT, k.stepHeight);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ACTION, BioHorrorRules.ACTION_NONE);
        builder.define(ACTION_START, 0L);
        builder.define(ENRAGED, false);
        builder.define(STACKS, 0);
        builder.define(SAC_FLASH, -100L);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STACKS.equals(key) && kind == BioHorrorKind.AMALGAM) {
            refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDefaultDimensions(Pose pose) {
        EntityDimensions base = super.getDefaultDimensions(pose);
        if (kind == BioHorrorKind.AMALGAM) {
            return base.scale(BioHorrorRules.amalgamScale(stacks()));
        }
        return base;
    }

    public boolean validTarget(LivingEntity target) {
        if (target == null || target == this || !target.isAlive() || target.level() != level() || isAlliedTo(target)) {
            return false;
        }
        if (target instanceof Player p) {
            return !p.isCreative() && !p.isSpectator() && !DisguiseSystem.fooled(this, p);
        }
        return target instanceof Mob && !BlacklightInfectionSystem.isInfected(target);
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return (other instanceof LivingEntity living && !(other instanceof Player) && BlacklightInfectionSystem.isInfected(living))
                || super.isAlliedTo(other);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MoveTowardsRestrictionGoal(this, 1.15D));
        goalSelector.addGoal(2, new BioHorrorAssaultGoal());
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.72D));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 14.0F));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, LivingEntity.class, 10, true, false, candidate->validTarget(candidate)&&com.codex.blacklight.infection.InfectedAirTargets.permits(this,candidate)));
    }

    private boolean restrained() {
        return ImpactControl.stunned(this)
                || ModAttachments.peekData(this, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()
                || com.codex.blacklight.power.BiomassSystem.claimant(this) != null;
    }

    public void triggerMorphVisual(boolean heavy) {
        if (level().isClientSide) return;
        entityData.set(ACTION, heavy ? BioHorrorRules.ACTION_SPECIAL : BioHorrorRules.ACTION_PRIMARY);
        entityData.set(ACTION_START, level().getGameTime());
        actionExecuted = true;
    }

    private boolean beginAction(int act, LivingEntity target) {
        if (level().isClientSide || !isAlive() || restrained() || committedAction()
                || level().getDifficulty() == Difficulty.PEACEFUL) {
            return false;
        }
        if (act == BioHorrorRules.ACTION_NONE) return false;
        if (target != null) {
            Vec3 flat = target.position().subtract(position()).multiply(1, 0, 1);
            aimDirection = flat.lengthSqr() > 1e-4 ? flat.normalize() : getLookAngle().multiply(1, 0, 1).normalize();
            committedTarget = target.getUUID();
        } else {
            aimDirection = getLookAngle().multiply(1, 0, 1).normalize();
            committedTarget = null;
        }
        actionExecuted = false;
        leapLaunched = false;
        entityData.set(ACTION, act);
        entityData.set(ACTION_START, level().getGameTime());
        getNavigation().stop();
        ModInfectedSounds.play(this, InfectedSoundCue.TENSION);
        return true;
    }

    private void endAction(int nextCooldown) {
        entityData.set(ACTION, BioHorrorRules.ACTION_NONE);
        cooldown = Math.max(cooldown, nextCooldown);
        actionExecuted = false;
        leapLaunched = false;
        committedTarget = null;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (!hurt || level().isClientSide || MorphBodyManager.isMorphBody(this)) return hurt;

        if (kind == BioHorrorKind.REAVER && !enraged() && BioHorrorRules.shouldBerserk(kind, getHealth(), getMaxHealth())) {
            entityData.set(ENRAGED, true);
            cooldown = 0;
            if (!committedAction()) {
                beginAction(BioHorrorRules.ACTION_ROAR, getTarget());
            }
            if (level() instanceof ServerLevel server) {
                server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.4D, getZ(), 28, 0.55, 0.65, 0.55, 0.08);
                server.playSound(null, blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.35F, 1.25F);
            }
        }

        if (kind == BioHorrorKind.BROODMOTHER && BioHorrorRules.sacRuptured(amount)) {
            entityData.set(SAC_FLASH, level().getGameTime());
            if (level() instanceof ServerLevel server) {
                server.sendParticles(EMBER_SPORE, getX(), getY() + 1.6D, getZ(), 32, 0.9, 0.45, 0.9, 0.09);
                server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.5D, getZ(), 24, 0.85, 0.4, 0.85, 0.06);
                server.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.6F, 0.55F);
                for (LivingEntity near : server.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(3.2D), this::validTarget)) {
                    near.addEffect(new MobEffectInstance(MobEffects.POISON, 80, 1));
                }
            }
        }
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (MorphBodyManager.isMorphBody(this)) {
            if (!level().isClientSide && committedAction()) {
                int len = BioHorrorRules.actionDuration(kind, action());
                if (actionAge(0) >= len) {
                    entityData.set(ACTION, BioHorrorRules.ACTION_NONE);
                }
            }
            return;
        }
        if (level().isClientSide || !isAlive()) return;

        if (cooldown > 0) cooldown--;
        if (specialCooldown > 0) specialCooldown--;

        // Ambient pulsing particles on glowing dorsal sacs / viral core
        if (level() instanceof ServerLevel server && tickCount % (enraged() ? 4 : 9) == 0) {
            if (kind == BioHorrorKind.REAVER && enraged()) {
                server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.6D, getZ(), 2, 0.35, 0.4, 0.35, 0.02);
            } else if (kind == BioHorrorKind.BROODMOTHER) {
                server.sendParticles(EMBER_SPORE, getX(), getY() + 1.5D, getZ(), 2, 0.65, 0.25, 0.65, 0.015);
            } else if (kind == BioHorrorKind.AMALGAM) {
                server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.85D, getZ(), 2, 0.35, 0.35, 0.35, 0.01);
            }
        }

        if (kind == BioHorrorKind.AMALGAM && !committedAction() && !restrained()) {
            if (absorbCooldown > 0) absorbCooldown--;
            else if (getHealth() < getMaxHealth() * 0.85F) {
                tryAmalgamAssimilate();
                absorbCooldown = 220;
            }
        }

        if (kind == BioHorrorKind.SWARMER && !committedAction() && tickCount % 15 == 0) {
            trySwarmerCocoon();
        }

        if (committedAction()) {
            if (restrained()) {
                endAction(12);
            } else {
                tickAction();
            }
        }
    }

    private void tickAction() {
        int act = action();
        int age = (int) Math.floor(actionAge(0));
        int duration = BioHorrorRules.actionDuration(kind, act);

        if (act == BioHorrorRules.ACTION_ROAR) {
            setDeltaMovement(0, getDeltaMovement().y, 0);
            if (age >= duration) endAction(8);
            return;
        }

        float atk = (float) getAttributeValue(Attributes.ATTACK_DAMAGE);
        ServerLevel server = (ServerLevel) level();

        switch (kind) {
            case REAVER -> {
                if (act == BioHorrorRules.ACTION_PRIMARY) {
                    if (!actionExecuted && age >= 9) {
                        actionExecuted = true;
                        executeReaverSlash(server, atk * (enraged() ? 1.45F : 1.25F));
                    }
                    if (age >= duration) endAction(enraged() ? 10 : 15);
                } else if (act == BioHorrorRules.ACTION_SPECIAL) {
                    if (!leapLaunched && age >= 6) {
                        leapLaunched = true;
                        Vec3 v = aimDirection.scale(0.95D).add(0, 0.42D, 0);
                        setDeltaMovement(v);
                        hurtMarked = true;
                        server.playSound(null, blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 1.1F, 1.3F);
                    }
                    if (!actionExecuted && age >= 14) {
                        actionExecuted = true;
                        executeReaverPounceLand(server, atk * 1.15F);
                    }
                    if (age >= duration) {
                        specialCooldown = enraged() ? 45 : 70;
                        endAction(12);
                    }
                }
            }
            case BROODMOTHER -> {
                if (act == BioHorrorRules.ACTION_PRIMARY) {
                    if (!actionExecuted && age >= 13) {
                        actionExecuted = true;
                        launchSporePod(server);
                    }
                    if (age >= duration) endAction(26);
                } else if (act == BioHorrorRules.ACTION_SPECIAL) {
                    if (!actionExecuted && age >= 14) {
                        actionExecuted = true;
                        executeBroodmotherSporeMist(server, atk);
                    }
                    if (age >= duration) {
                        specialCooldown = 80;
                        endAction(22);
                    }
                }
            }
            case AMALGAM -> {
                float scaledAtk = atk * BioHorrorRules.amalgamDamageMult(stacks());
                if (act == BioHorrorRules.ACTION_PRIMARY) {
                    if (!actionExecuted && age >= 15) {
                        actionExecuted = true;
                        executeAmalgamSlam(server, scaledAtk * 1.35F);
                    }
                    if (age >= duration) endAction(22);
                } else if (act == BioHorrorRules.ACTION_SPECIAL) {
                    if (!actionExecuted && age >= 11) {
                        actionExecuted = true;
                        executeAmalgamTendrilYank(server, scaledAtk * 0.8F);
                    }
                    if (age >= duration) {
                        specialCooldown = 65;
                        endAction(18);
                    }
                }
            }
            case SWARMER -> {
                if (!leapLaunched && age >= 4) {
                    leapLaunched = true;
                    setDeltaMovement(aimDirection.scale(0.68D).add(0, 0.28D, 0));
                    hurtMarked = true;
                }
                if (!actionExecuted && age >= 8) {
                    actionExecuted = true;
                    executeSwarmerBite(server, atk, act == BioHorrorRules.ACTION_SPECIAL);
                }
                if (age >= duration) {
                    if (act == BioHorrorRules.ACTION_SPECIAL) specialCooldown = 40;
                    endAction(10);
                }
            }
        }
    }

    private void executeReaverSlash(ServerLevel server, float damage) {
        Vec3 forward = aimDirection.lengthSqr() > 1e-4 ? aimDirection : getLookAngle().multiply(1, 0, 1).normalize();
        Vec3 center = position().add(forward.scale(1.8D)).add(0, 1.1D, 0);
        AABB area = new AABB(center, center).inflate(2.2D, 1.4D, 2.2D);
        for (LivingEntity v : server.getEntitiesOfClass(LivingEntity.class, area, this::validTarget)) {
            if (v.hurt(damageSources().mobAttack(this), damage)) {
                v.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
                v.knockback(0.55D, -forward.x, -forward.z);
                if (!v.isAlive()) {
                    rewardReaverKill(server);
                }
            }
        }
        for (int i = -4; i <= 4; i++) {
            double ang = Math.atan2(forward.z, forward.x) + i * 0.22D;
            server.sendParticles(ModParticles.BIOMASS_SLASH.get(),
                    getX() + Math.cos(ang) * 2.1D, getY() + 1.25D + i * 0.08D, getZ() + Math.sin(ang) * 2.1D,
                    1, 0.05, 0.05, 0.05, 0.02);
            server.sendParticles(SCARLET_SPORE,
                    getX() + Math.cos(ang) * 2.2D, getY() + 1.25D, getZ() + Math.sin(ang) * 2.2D,
                    2, 0.1, 0.1, 0.1, 0.03);
        }
        server.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.2F, 0.72F);
    }

    private void executeReaverPounceLand(ServerLevel server, float damage) {
        for (LivingEntity v : server.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(2.5D, 1.2D, 2.5D), this::validTarget)) {
            if (v.hurt(damageSources().mobAttack(this), damage)) {
                v.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
                if (!v.isAlive()) {
                    rewardReaverKill(server);
                }
            }
        }
        server.sendParticles(SCARLET_SPORE, getX(), getY() + 0.5D, getZ(), 24, 1.0, 0.3, 1.0, 0.08);
        server.playSound(null, blockPosition(), SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, SoundSource.HOSTILE, 0.9F, 0.7F);
    }

    private void rewardReaverKill(ServerLevel server) {
        heal(getMaxHealth() * 0.20F);
        int next = Math.min(BioHorrorRules.REAVER_MAX_STACKS, stacks() + 1);
        entityData.set(STACKS, next);
        server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.3D, getZ(), 22, 0.45, 0.6, 0.45, 0.06);
    }

    private void launchSporePod(ServerLevel server) {
        LivingEntity target = findTargetForAction();
        Vec3 launchPos = position().add(0, 1.5D, 0).add(aimDirection.scale(0.9D));
        Vec3 aimVec;
        if (target != null) {
            Vec3 to = target.getBoundingBox().getCenter().subtract(launchPos);
            double dist = Math.hypot(to.x, to.z);
            aimVec = new Vec3(to.x, to.y + dist * 0.18D, to.z).normalize();
        } else {
            aimVec = aimDirection.add(0, 0.2D, 0).normalize();
        }
        BlacklightSporePod pod = new BlacklightSporePod(server, this);
        pod.setPos(launchPos);
        pod.shoot(aimVec.x, aimVec.y, aimVec.z, 1.15F, 3.0F);
        server.addFreshEntity(pod);
        server.sendParticles(EMBER_SPORE, launchPos.x, launchPos.y, launchPos.z, 12, 0.25, 0.25, 0.25, 0.05);
        ModInfectedSounds.play(this, InfectedSoundCue.BURST);
    }

    private void executeBroodmotherSporeMist(ServerLevel server, float atk) {
        for (LivingEntity v : server.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(5.5D, 2.2D, 5.5D), this::validTarget)) {
            if (v.hurt(damageSources().mobAttack(this), atk)) {
                v.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1));
                v.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0));
            }
        }
        for (int i = 0; i < 16; i++) {
            double ang = (Math.PI * 2.0D * i) / 16.0D;
            double rad = 3.2D;
            server.sendParticles(EMBER_SPORE, getX() + Math.cos(ang) * rad, getY() + 0.8D, getZ() + Math.sin(ang) * rad,
                    4, 0.4, 0.35, 0.4, 0.04);
        }
        server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.4D, getZ(), 36, 1.8, 0.6, 1.8, 0.08);
        server.playSound(null, blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.25F, 0.65F);
    }

    private void executeAmalgamSlam(ServerLevel server, float damage) {
        AABB slamBox = getBoundingBox().inflate(4.6D, 2.0D, 4.6D);
        for (LivingEntity v : server.getEntitiesOfClass(LivingEntity.class, slamBox, this::validTarget)) {
            if (v.hurt(damageSources().mobAttack(this), damage)) {
                Vec3 away = v.position().subtract(position()).multiply(1, 0, 1);
                if (away.lengthSqr() > 1e-4) away = away.normalize();
                v.setDeltaMovement(v.getDeltaMovement().add(away.x * 0.75D, 0.62D, away.z * 0.75D));
                v.hurtMarked = true;
            }
        }
        server.sendParticles(ModParticles.DESTRUCTION_BURST.get(), getX(), getY() + 0.4D, getZ(), 6, 0.9, 0.25, 0.9, 0.05);
        server.sendParticles(SCARLET_SPORE, getX(), getY() + 0.5D, getZ(), 42, 2.3, 0.35, 2.3, 0.12);
        server.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.3F, 0.75F);
    }

    private void executeAmalgamTendrilYank(ServerLevel server, float damage) {
        LivingEntity target = findTargetForAction();
        if (target == null || !validTarget(target) || distanceToSqr(target) > 14.0D * 14.0D) return;
        Vec3 from = position().add(0, 1.9D, 0);
        Vec3 to = target.getBoundingBox().getCenter();
        for (int i = 1; i <= 10; i++) {
            double t = i / 11.0D;
            Vec3 pt = from.lerp(to, t);
            server.sendParticles(SCARLET_SPORE, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.01);
        }
        if (target.hurt(damageSources().mobAttack(this), damage)) {
            Vec3 pull = from.subtract(to).normalize().scale(1.15D).add(0, 0.32D, 0);
            target.setDeltaMovement(pull);
            target.hurtMarked = true;
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
        }
        server.playSound(null, blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.HOSTILE, 1.3F, 0.5F);
    }

    private void tryAmalgamAssimilate() {
        if (!(level() instanceof ServerLevel server) || level().getDifficulty() == Difficulty.PEACEFUL) return;
        List<Mob> prey = server.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(6.5D),
                m -> m.isAlive() && !m.isRemoved()
                        && !BlacklightInfectionSystem.isInfected(m) && m.getHealth() <= 30.0F);
        if (prey.isEmpty()) return;
        Mob meal = prey.getFirst();
        Vec3 from = position().add(0, 2.0D, 0);
        Vec3 to = meal.getBoundingBox().getCenter();
        for (int i = 1; i <= 8; i++) {
            Vec3 pt = from.lerp(to, i / 9.0D);
            server.sendParticles(SCARLET_SPORE, pt.x, pt.y, pt.z, 3, 0.1, 0.1, 0.1, 0.02);
        }
        meal.hurt(damageSources().mobAttack(this), 200.0F);
        heal(getMaxHealth() * 0.25F);
        int next = Math.min(BioHorrorRules.AMALGAM_MAX_STACKS, stacks() + 1);
        if (next != stacks()) {
            entityData.set(STACKS, next);
            refreshDimensions();
        }
        beginAction(BioHorrorRules.ACTION_ROAR, getTarget());
        server.playSound(null, blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.4F, 0.6F);
    }

    private void executeSwarmerBite(ServerLevel server, float damage, boolean venom) {
        LivingEntity target = findTargetForAction();
        Vec3 reach = position().add(aimDirection.scale(0.95D)).add(0, 0.5D, 0);
        for (LivingEntity v : server.getEntitiesOfClass(LivingEntity.class, new AABB(reach, reach).inflate(1.3D, 0.9D, 1.3D), this::validTarget)) {
            if (target != null && v != target && distanceToSqr(v) > 5.0D) continue;
            if (v.hurt(damageSources().mobAttack(this), damage)) {
                if (venom) {
                    v.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
                }
                int gain = !v.isAlive() ? 3 : 1;
                entityData.set(STACKS, stacks() + gain);
                server.sendParticles(EMBER_SPORE, v.getX(), v.getY() + 0.8D, v.getZ(), 8, 0.25, 0.25, 0.25, 0.04);
                break;
            }
        }
        server.playSound(null, blockPosition(), SoundEvents.SILVERFISH_AMBIENT, SoundSource.HOSTILE, 0.9F, 1.4F);
    }

    private void trySwarmerCocoon() {
        if (!(level() instanceof ServerLevel server)
                || !BioHorrorRules.swarmerReadyToCocoon(stacks())
                || isInWater() || !onGround()
                || !server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            return;
        }
        if (!server.getEntitiesOfClass(BlacklightCocoon.class, getBoundingBox().inflate(6.0D)).isEmpty()) {
            return;
        }
        BlacklightCocoon cocoon = ModEntities.BLACKLIGHT_COCOON.get().create(server);
        if (cocoon == null) return;
        cocoon.moveTo(getX(), getY(), getZ(), getYRot(), 0.0F);
        if (hasRestriction()) {
            cocoon.restrictTo(getRestrictCenter(), (int) getRestrictRadius());
        }
        if (server.addFreshEntity(cocoon)) {
            server.sendParticles(SCARLET_SPORE, getX(), getY() + 0.6D, getZ(), 26, 0.45, 0.5, 0.45, 0.06);
            server.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.2F, 0.5F);
            discard();
        }
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (kind == BioHorrorKind.AMALGAM && !level().isClientSide && level() instanceof ServerLevel server
                && server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            for (int i = 0; i < 2; i++) {
                BlacklightBioHorror swarmer = ModEntities.BLACKLIGHT_SWARMER.get().create(server);
                if (swarmer == null) continue;
                double ox = (i == 0 ? -0.9D : 0.9D);
                BlockPos at = BlockPos.containing(getX() + ox, getY(), getZ() + 0.4D);
                if (!server.hasChunkAt(at) || !server.getWorldBorder().isWithinBounds(at)) continue;
                swarmer.moveTo(getX() + ox, getY() + 0.2D, getZ() + 0.4D, random.nextFloat() * 360.0F, 0.0F);
                swarmer.setDeltaMovement(ox * 0.25D, 0.35D, 0.15D);
                if (getTarget() != null) swarmer.setTarget(getTarget());
                server.addFreshEntity(swarmer);
            }
            server.sendParticles(SCARLET_SPORE, getX(), getY() + 1.2D, getZ(), 32, 0.9, 0.6, 0.9, 0.1);
        }
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (kind == BioHorrorKind.REAVER) {
            spawnAtLocation(ModItems.BLACKLIGHT_SAMPLE.get(), 1);
        } else if (kind == BioHorrorKind.BROODMOTHER) {
            spawnAtLocation(ModItems.BLACKLIGHT_SAMPLE.get(), 2);
        } else if (kind == BioHorrorKind.AMALGAM) {
            spawnAtLocation(ModItems.BLACKLIGHT_SAMPLE.get(), 2);
            if (random.nextFloat() < 0.35F) {
                spawnAtLocation(ModItems.LIVING_HIVE_TISSUE.get());
            }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("BlacklightEnraged", enraged());
        tag.putInt("BlacklightStacks", stacks());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(ENRAGED, tag.getBoolean("BlacklightEnraged"));
        entityData.set(STACKS, tag.getInt("BlacklightStacks"));
    }

    private LivingEntity findTargetForAction() {
        if (committedTarget != null && level() instanceof ServerLevel server) {
            Entity e = server.getEntity(committedTarget);
            if (e instanceof LivingEntity l && l.isAlive()) return l;
        }
        return getTarget();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "body", 3, state -> {
            if (ModAttachments.peekData(this, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()) {
                return state.setAndContinue(RawAnimation.begin().thenLoop("consume"));
            }
            int act = action();
            if (act != BioHorrorRules.ACTION_NONE) {
                return state.setAndContinue(RawAnimation.begin().thenPlayAndHold(BioHorrorRules.actionClip(act)));
            }
            if (state.isMoving()) {
                return state.setAndContinue(RawAnimation.begin().thenLoop("run"));
            }
            return state.setAndContinue(RawAnimation.begin().thenLoop("idle"));
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    private final class BioHorrorAssaultGoal extends Goal {
        private int repathTicks;

        BioHorrorAssaultGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (committedAction()) return !restrained() && isWithinRestriction();
            return validTarget(getTarget()) && !restrained() && isWithinRestriction()
                    && isWithinRestriction(getTarget().blockPosition());
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null || committedAction()) return;
            getLookControl().setLookAt(target, 32.0F, 32.0F);
            double dist = distanceTo(target);
            int chosen = BioHorrorRules.chooseAction(kind, dist, specialCooldown <= 0, sequence);
            if (cooldown <= 0 && chosen != BioHorrorRules.ACTION_NONE && hasLineOfSight(target) && beginAction(chosen, target)) {
                sequence++;
                return;
            }
            double preferred = kind == BioHorrorKind.BROODMOTHER ? 10.0D : kind == BioHorrorKind.AMALGAM ? 2.6D : 1.8D;
            double speed = kind == BioHorrorKind.REAVER ? BioHorrorRules.reaverSpeedMult(enraged(), stacks()) : 1.1D;
            if (dist * dist > preferred * preferred || !hasLineOfSight(target)) {
                if (repathTicks <= 0 || getNavigation().isDone()) {
                    getNavigation().moveTo(target, speed);
                    repathTicks = dist > 10.0D ? 10 : 5;
                } else {
                    repathTicks--;
                }
            } else {
                repathTicks = 0;
                getNavigation().stop();
            }
        }

        @Override
        public void stop() {
            repathTicks = 0;
            if (committedAction() && !MorphBodyManager.isMorphBody(BlacklightBioHorror.this)) {
                endAction(10);
            }
        }
    }
}
