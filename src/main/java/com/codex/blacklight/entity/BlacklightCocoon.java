package com.codex.blacklight.entity;

import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.registry.ModItems;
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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Pulsing Blacklight flesh chrysalis spawned by well-fed Swarmers; matures into an apex bio-horror.
 */
public final class BlacklightCocoon extends Monster implements GeoEntity {
    private static final EntityDataAccessor<Float> PROGRESS =
            SynchedEntityData.defineId(BlacklightCocoon.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> STRAIN =
            SynchedEntityData.defineId(BlacklightCocoon.class, EntityDataSerializers.INT);

    private static final DustParticleOptions CORE_SPORE =
            new DustParticleOptions(new Vector3f(1.0F, 0.36F, 0.14F), 1.35F);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int ageTicks;

    public BlacklightCocoon(EntityType<? extends BlacklightCocoon> type, Level level) {
        super(type, level);
        this.xpReward = 15;
    }

    public String asset() {
        return "blacklight_cocoon";
    }

    public float progress() {
        return entityData.get(PROGRESS);
    }

    public int ageTicks() {
        return ageTicks;
    }

    public BioHorrorKind targetStrain() {
        int s = entityData.get(STRAIN);
        return switch (s) {
            case 1 -> BioHorrorKind.BROODMOTHER;
            case 2 -> BioHorrorKind.AMALGAM;
            default -> BioHorrorKind.REAVER;
        };
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 45.0D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PROGRESS, 0.0F);
        builder.define(STRAIN, -1);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PROGRESS.equals(key)) {
            refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDefaultDimensions(Pose pose) {
        return super.getDefaultDimensions(pose).scale(BioHorrorRules.cocoonScale(progress()));
    }

    @Override
    protected void registerGoals() {
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || MorphBodyManager.isMorphBody(this) || !isAlive() || isRemoved()) {
            return;
        }
        ServerLevel server = (ServerLevel) level();
        if (entityData.get(STRAIN) < 0) {
            BioHorrorKind rolled = BioHorrorRules.rollCocoonStrain(random.nextInt(100));
            entityData.set(STRAIN, rolled == BioHorrorKind.BROODMOTHER ? 1 : rolled == BioHorrorKind.AMALGAM ? 2 : 0);
        }

        if (level().getDifficulty() == Difficulty.PEACEFUL || isNoAi()) {
            return;
        }

        ageTicks++;
        float nextProgress = BioHorrorRules.cocoonProgress(ageTicks);
        if (Math.abs(nextProgress - progress()) >= 0.02F || nextProgress >= 1.0F) {
            entityData.set(PROGRESS, nextProgress);
            refreshDimensions();
        }

        int beatInterval = nextProgress > 0.7F ? 12 : 26;
        if (ageTicks % beatInterval == 0) {
            server.sendParticles(CORE_SPORE, getX(), getY() + 0.9D, getZ(),
                    nextProgress > 0.7F ? 10 : 4, 0.45, 0.45, 0.45, 0.04);
            server.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE,
                    0.8F, 0.45F + nextProgress * 0.45F);
        }

        if (ageTicks >= BioHorrorRules.COCOON_INCUBATION_TICKS) {
            hatch(server);
        }
    }

    private void hatch(ServerLevel server) {
        if (!server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            discard();
            return;
        }
        BioHorrorKind strain = targetStrain();
        BlacklightBioHorror spawned = strain.entityType().create(server);
        if (spawned != null) {
            spawned.moveTo(getX(), getY(), getZ(), getYRot(), 0.0F);
            if (hasRestriction()) {
                spawned.restrictTo(getRestrictCenter(), (int) getRestrictRadius());
            }
            server.addFreshEntity(spawned);
        }
        server.sendParticles(CORE_SPORE, getX(), getY() + 1.0D, getZ(), 48, 0.9, 0.8, 0.9, 0.14);
        server.playSound(null, blockPosition(), SoundEvents.SNIFFER_EGG_HATCH, SoundSource.HOSTILE, 1.8F, 0.55F);
        server.playSound(null, blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.3F, 0.8F);
        discard();
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        spawnAtLocation(ModItems.BLACKLIGHT_SAMPLE.get(), 1);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("CocoonAge", ageTicks);
        tag.putInt("CocoonStrain", entityData.get(STRAIN));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ageTicks = Math.max(0, tag.getInt("CocoonAge"));
        if (tag.contains("CocoonStrain")) {
            entityData.set(STRAIN, tag.getInt("CocoonStrain"));
        }
        entityData.set(PROGRESS, BioHorrorRules.cocoonProgress(ageTicks));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "body", 3, state ->
                state.setAndContinue(RawAnimation.begin().thenLoop(progress() >= 0.70F ? "pulse" : "idle"))));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
