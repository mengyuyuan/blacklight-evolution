package com.codex.blacklight.entity;

import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.InfectedSoundCue;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.ModInfectedSounds;
import com.codex.blacklight.registry.ModParticles;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

/**
 * Live corrosive spore cocoon launched by the Broodmother (or morphed player); splashes poison and hatches a Swarmer.
 */
public final class BlacklightSporePod extends ThrowableItemProjectile {
    private static final DustParticleOptions TRAIL_SPORE =
            new DustParticleOptions(new Vector3f(0.95F, 0.34F, 0.14F), 1.1F);

    public BlacklightSporePod(EntityType<? extends BlacklightSporePod> type, Level level) {
        super(type, level);
    }

    public BlacklightSporePod(Level level, LivingEntity owner) {
        super(ModEntities.BLACKLIGHT_SPORE_POD.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.MAGMA_CREAM;
    }

    private boolean canDamage(LivingEntity target) {
        if (target == null || !target.isAlive() || target == getOwner()) return false;
        Entity owner = getOwner();
        if (owner instanceof BlacklightBioHorror horror) {
            return horror.validTarget(target);
        }
        if (owner instanceof Player) {
            return !(target instanceof Player p && (p.isCreative() || p.isSpectator())) && !owner.isAlliedTo(target);
        }
        return owner == null || (!owner.isAlliedTo(target) && !BlacklightInfectionSystem.isInfected(target));
    }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (level().isClientSide || isRemoved()) return;
        if (level() instanceof ServerLevel server) {
            Vec3 at = hit.getLocation();
            AABB splashBox = new AABB(at, at).inflate(3.2D, 2.2D, 3.2D);
            for (LivingEntity target : server.getEntitiesOfClass(LivingEntity.class, splashBox, this::canDamage)) {
                if (target.hurt(damageSources().thrown(this, getOwner()), 6.0F)) {
                    target.addEffect(new MobEffectInstance(MobEffects.POISON, 80, 1));
                    target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0));
                }
            }
            server.sendParticles(ModParticles.IMPACT_SMOKE.get(), at.x, at.y + 0.2D, at.z, 6, 0.4, 0.3, 0.4, 0.04);
            server.sendParticles(TRAIL_SPORE, at.x, at.y + 0.3D, at.z, 22, 0.75, 0.4, 0.75, 0.08);
            ModInfectedSounds.play(this, InfectedSoundCue.BURST, at);
            tryHatchSwarmer(server, at);
        }
        discard();
    }

    private void tryHatchSwarmer(ServerLevel server, Vec3 at) {
        if (!server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        Entity owner = getOwner();
        UUID ownerId = owner != null ? owner.getUUID() : null;
        if (ownerId != null) {
            List<BlacklightBioHorror> nearby = server.getEntitiesOfClass(
                    BlacklightBioHorror.class,
                    new AABB(at, at).inflate(32.0D),
                    m -> m.isAlive() && m.kind() == BioHorrorKind.SWARMER
                            && ownerId.equals(m.getPersistentData().hasUUID("BlacklightBroodOwner")
                            ? m.getPersistentData().getUUID("BlacklightBroodOwner") : null)
            );
            if (nearby.size() >= BioHorrorRules.BROODMOTHER_MAX_SWARMERS) {
                return;
            }
        }
        BlacklightBioHorror swarmer = ModEntities.BLACKLIGHT_SWARMER.get().create(server);
        if (swarmer == null) return;
        swarmer.moveTo(at.x, at.y + 0.2D, at.z, random.nextFloat() * 360.0F, 0.0F);
        if (ownerId != null) {
            swarmer.getPersistentData().putUUID("BlacklightBroodOwner", ownerId);
        }
        if (owner instanceof Mob ownerMob && ownerMob.getTarget() != null) {
            swarmer.setTarget(ownerMob.getTarget());
        }
        server.addFreshEntity(swarmer);
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel server && tickCount % 2 == 0) {
            server.sendParticles(TRAIL_SPORE, getX(), getY(), getZ(), 2, 0.08, 0.08, 0.08, 0.01);
        }
        if (!level().isClientSide && tickCount > 100) {
            discard();
        }
    }
}
